package com.robo.roleta

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.RingtoneManager
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.*
import android.widget.*
import androidx.core.app.NotificationCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

class OverlayService : Service() {
    lateinit var wm: WindowManager
    lateinit var view: LinearLayout
    lateinit var layoutUlt: LinearLayout
    lateinit var txtStats: TextView
    lateinit var txtDebug: TextView
    lateinit var gridNumeros: GridLayout
    lateinit var btnLeitura: Button
    lateinit var debugView: View
    var leituraAtiva = false
    var historico = mutableListOf<Int>()
    var green = 0; var red = 0; var redMax = 0; var redSeq = 0
    var g1 = 0; var g2 = 0; var g3 = 0
    var grupoAnterior = mutableListOf<Int>()
    var marcaAnterior = mutableListOf<Boolean>()
    var grupoAtual = mutableListOf<Int>()
    var entradaColunas: List<Int>? = null
    var entradaNumero = -1
    var posEntrada = -1
    var aguardandoErro = false
    var precisa2Erros = true
    var piscando = false
    var projection: MediaProjection? = null
    var reader: ImageReader? = null
    var vdisplay: VirtualDisplay? = null
    var processando = false
    var leuAnterior = -1
    var contadorConfirmacao = 0
    var ultimoDebug = "aguardando..."
    val handler = Handler(Looper.getMainLooper())
    val vermelhos = setOf(1,3,5,7,9,12,14,16,18,19,21,23,25,27,30,32,34,36)
    fun corNumero(n: Int): Int {
        return when {
            n == 0 -> Color.parseColor("#00E676")
            n in vermelhos -> Color.parseColor("#FF1744")
            else -> Color.parseColor("#FFFFFF")
        }
    }
    fun corFundoNumero(n: Int): Int {
        return when {
            n == 0 -> Color.parseColor("#2E7D32")
            n in vermelhos -> Color.parseColor("#D32F2F")
            else -> Color.parseColor("#2A2A2A")
        }
    }
    fun bolaFundo(n: Int): GradientDrawable {
        val d = GradientDrawable()
        d.shape = GradientDrawable.OVAL
        d.setColor(corFundoNumero(n))
        return d
    }
    fun numerosColoridos(prefixo: String, lista: List<Int>): SpannableStringBuilder {
        val sb = SpannableStringBuilder(prefixo)
        for (n in lista) {
            val ini = sb.length
            sb.append("$n ")
            sb.setSpan(ForegroundColorSpan(corNumero(n)), ini, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return sb
    }
    fun colunaPadrao(n: Int): Int {
        if (n == 0) return 0
        return ((n - 1) % 3) + 1
    }
    fun botaoGrande(txt: String): Button {
        return Button(this).apply { text = txt; textSize = 11f; setPadding(2, 2, 2, 2); layoutParams = LinearLayout.LayoutParams(0, 90, 1f) }
    }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val ch = NotificationChannel("robo", "Robo", NotificationManager.IMPORTANCE_LOW)
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(ch)
            val notif = NotificationCompat.Builder(this, "robo").setContentTitle("Robô ativo").setContentText("Lendo a tela").setSmallIcon(android.R.drawable.ic_menu_info_details).build()
            if (Build.VERSION.SDK_INT >= 29) startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) else startForeground(1, notif)
            val code = intent?.getIntExtra("code", -1) ?: -1
            val data = if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra("data", Intent::class.java) else intent?.getParcelableExtra("data")
            if (data != null) {
                val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                projection = mpm.getMediaProjection(code, data)
                criarOverlay()
                criarQuadroAmarelo()
                iniciarCaptura()
            }
        } catch (e: Exception) { e.printStackTrace() }
        return START_NOT_STICKY
    }
    fun criarQuadroAmarelo() {
        try {
            val metrics = resources.displayMetrics
            val x0 = (metrics.widthPixels * 0.06).toInt()
            val y0 = (metrics.heightPixels * 0.335).toInt()
            val wCrop = (metrics.widthPixels * 0.075).toInt()
            val hCrop = (metrics.heightPixels * 0.06).toInt()
            debugView = View(this).apply {
                val d = GradientDrawable()
                d.setColor(Color.TRANSPARENT)
                d.setStroke(6, Color.YELLOW)
                background = d
            }
            val params = WindowManager.LayoutParams(wCrop, hCrop, if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; x = x0; y = y0 }
            wm.addView(debugView, params)
        } catch (e: Exception) { e.printStackTrace() }
    }
    fun criarOverlay() {
        try {
            wm = getSystemService(WINDOW_SERVICE) as WindowManager
            view = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#F20B0B1A")); setPadding(10, 6, 10, 6) }
            val linhaBtn = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            btnLeitura = botaoGrande("▶ LER")
            btnLeitura.setOnClickListener {
                leituraAtiva = !leituraAtiva
                btnLeitura.text = if (leituraAtiva) "⏸ PAUSAR" else "▶ LER"
                if (leituraAtiva) { historico.clear(); grupoAnterior.clear(); marcaAnterior.clear(); grupoAtual.clear(); entradaColunas = null; entradaNumero = -1; aguardandoErro = false; precisa2Erros = true; leuAnterior = -1; contadorConfirmacao = 0; layoutUlt.removeAllViews() }
            }
            val btnDesfazer = botaoGrande("DESFAZER")
            btnDesfazer.setOnClickListener {
                if (historico.isNotEmpty()) {
                    historico.removeAt(historico.size - 1)
                    if (grupoAtual.isNotEmpty()) grupoAtual.removeAt(grupoAtual.size - 1)
                    leuAnterior = -1; contadorConfirmacao = 0
                    atualizar()
                }
            }
            val btnLimpar = botaoGrande("LIMPA")
            btnLimpar.setOnClickListener { historico.clear(); grupoAnterior.clear(); marcaAnterior.clear(); grupoAtual.clear(); green = 0; red = 0; redSeq = 0; redMax = 0; g1 = 0; g2 = 0; g3 = 0; entradaColunas = null; entradaNumero = -1; posEntrada = -1; aguardandoErro = false; precisa2Erros = true; leuAnterior = -1; contadorConfirmacao = 0; atualizar() }
            val btnSair = botaoGrande("SAIR")
            btnSair.setOnClickListener { stopSelf() }
            linhaBtn.addView(btnLeitura); linhaBtn.addView(btnDesfazer); linhaBtn.addView(btnLimpar); linhaBtn.addView(btnSair)
            view.addView(linhaBtn)
            val linhaUlt = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val lblUlt = TextView(this).apply { text = "HIST: "; setTextColor(Color.WHITE); textSize = 14f; setTypeface(null, Typeface.BOLD) }
            linhaUlt.addView(lblUlt)
            layoutUlt = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            linhaUlt.addView(layoutUlt)
            view.addView(linhaUlt)
            txtStats = TextView(this).apply { text = "GREEN 0 RED 0 0% | ENT: ---"; setTextColor(Color.WHITE); textSize = 12f }
            txtDebug = TextView(this).apply { text = "DEBUG: aguardando..."; setTextColor(Color.YELLOW); textSize = 12f; setTypeface(null, Typeface.BOLD) }
            gridNumeros = GridLayout(this).apply { columnCount = 10; layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT) }
            view.addView(gridNumeros)
            view.addView(txtStats)
            view.addView(txtDebug)
            val params = WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT, if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; x = 0; y = 0 }
            wm.addView(view, params)
        } catch (e: Exception) { e.printStackTrace() }
    }
    fun iniciarCaptura() {
        try {
            val metrics = resources.displayMetrics
            val w = metrics.widthPixels; val h = metrics.heightPixels
            reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { try { stopSelf() } catch (_: Exception) {} }
            }, handler)
            vdisplay = projection?.createVirtualDisplay("robo", w, h, metrics.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader?.surface, null, null)
            handler.postDelayed(object : Runnable {
                override fun run() { try { if (leituraAtiva) lerTela() } catch (e: Exception) {}; handler.postDelayed(this, 800) }
            }, 800)
        } catch (e: Exception) { }
    }
    fun lerTela() {
        if (processando) return
        try { if (::debugView.isInitialized) debugView.visibility = View.INVISIBLE } catch (_: Exception) {}
        handler.postDelayed({ lerTelaDepoisDeEsconder() }, 80)
    }
    fun lerTelaDepoisDeEsconder() {
        val img = reader?.acquireLatestImage() ?: run {
            try { if (::debugView.isInitialized) debugView.visibility = View.VISIBLE } catch (_: Exception) {}
            return
        }
        processando = true
        try {
            val planes = img.planes
            val buffer = planes[0].buffer
            val pixelStride = planes[0].pixelStride
            val rowStride = planes[0].rowStride
            val rowPadding = rowStride - pixelStride * img.width
            val bmpFull = Bitmap.createBitmap(img.width + rowPadding / pixelStride, img.height, Bitmap.Config.ARGB_8888)
            bmpFull.copyPixelsFromBuffer(buffer)
            img.close()
            val x0 = (bmpFull.width * 0.06).toInt()
            val y0 = (bmpFull.height * 0.335).toInt()
            val wCrop = (bmpFull.width * 0.075).toInt()
            val hCrop = (bmpFull.height * 0.06).toInt()
            val bmpHist = Bitmap.createBitmap(bmpFull, x0, y0, wCrop, hCrop)
            val bmpZoom = Bitmap.createScaledBitmap(bmpHist, bmpHist.width * 4, bmpHist.height * 4, true)
            val input = InputImage.fromBitmap(bmpZoom, 0)
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(input)
                .addOnSuccessListener { vt ->
                    try { if (::debugView.isInitialized) debugView.visibility = View.VISIBLE } catch (_: Exception) {}
                    val txtBruto = vt.text.trim()
                    val lista = extrairDoisNumeros(vt)
                    if (lista.isEmpty()) {
                        ultimoDebug = "OCR bruto: [$txtBruto] -> VAZIO"
                        try { txtDebug.text = "DEBUG: $ultimoDebug" } catch (_: Exception) {}
                        processando = false; return@addOnSuccessListener
                    }
                    val novo = lista[0]
                    ultimoDebug = "OCR bruto: [$txtBruto] -> $lista"
                    try { txtDebug.text = "DEBUG: $ultimoDebug" } catch (_: Exception) {}
                    if (historico.isNotEmpty() && historico.last() == novo) {
                        leuAnterior = novo; contadorConfirmacao = 0
                        processando = false; return@addOnSuccessListener
                    }
                    if (historico.isEmpty() && lista.size >= 2) {
                        historico.add(lista[1])
                        historico.add(lista[0])
                        processarAba3(lista[1])
                        processarAba3(lista[0])
                        atualizar(); processando = false; return@addOnSuccessListener
                    }
                    if (novo != leuAnterior) {
                        leuAnterior = novo; contadorConfirmacao = 1
                        processando = false; return@addOnSuccessListener
                    }
                    contadorConfirmacao++
                    if (contadorConfirmacao < 2) { processando = false; return@addOnSuccessListener }
                    historico.add(novo)
                    processarAba3(novo)
                    leuAnterior = -1; contadorConfirmacao = 0
                    atualizar(); processando = false
                }.addOnFailureListener {
                    try { if (::debugView.isInitialized) debugView.visibility = View.VISIBLE } catch (_: Exception) {}
                    ultimoDebug = "OCR FALHOU"
                    try { txtDebug.text = "DEBUG: $ultimoDebug" } catch (_: Exception) {}
                    processando = false
                }
        } catch (e: Exception) {
            processando = false
            try { if (::debugView.isInitialized) debugView.visibility = View.VISIBLE } catch (_: Exception) {}
            try { img.close() } catch (_: Exception) {}
        }
    }
    fun extrairDoisNumeros(vt: Text): List<Int> {
        val linhas = mutableListOf<Pair<Int, String>>()
        for (block in vt.textBlocks) {
            for (line in block.lines) {
                val box = line.boundingBox
                if (box == null) {
                } else {
                    var txt = line.text.trim().uppercase().replace("O", "0").replace("Q", "0").replace("D", "0")
                    txt = txt.replace(Regex("[^0-9]"), "")
                    if (txt.isNotEmpty()) {
                        linhas.add(Pair(box.top, txt))
                    }
                }
            }
        }
        if (linhas.isEmpty()) return emptyList()
        linhas.sortBy { it.first }
        val resultado = mutableListOf<Int>()
        var topAtual = -1000
        var junto = ""
        for (item in linhas) {
            if (item.first - topAtual > 30) {
                if (junto.isNotEmpty()) {
                    val n = junto.toIntOrNull()
                    if (n != null && n in 0..36 && junto.length <= 2) resultado.add(n)
                    if (resultado.size >= 2) break
                }
                junto = item.second
                topAtual = item.first
            } else {
                junto += item.second
            }
        }
        if (junto.isNotEmpty() && resultado.size < 2) {
            val n = junto.toIntOrNull()
            if (n != null && n in 0..36 && junto.length <= 2) resultado.add(n)
        }
        return resultado
    }
    fun processarAba3(novo: Int) {
        if (aguardandoErro && entradaColunas != null) {
            val acertou = novo == 0 || colunaPadrao(novo) in entradaColunas!!
            if (acertou) { green++; g1++; redSeq = 0; precisa2Erros = true } else { red++; redSeq++; if (redSeq > redMax) redMax = redSeq; precisa2Erros = false }
            aguardandoErro = false; entradaColunas = null; entradaNumero = -1
        }
        grupoAtual.add(novo)
        if (grupoAtual.size >= 10) {
            if (grupoAnterior.size == 10) marcaAnterior = grupoAtual.mapIndexed { i, v -> v == grupoAnterior[i] }.toMutableList() else marcaAnterior = MutableList(10) { true }
            grupoAnterior = grupoAtual.toMutableList()
            grupoAtual.clear()
            return
        }
        val errosAtual = if (grupoAnterior.size == 10) grupoAtual.mapIndexed { i, v -> v != grupoAnterior[i] }.count { it } else 0
        val podePiscar = if (precisa2Erros) errosAtual >= 2 else true
        if (podePiscar && grupoAnterior.size == 10 && marcaAnterior.size == 10 && !aguardandoErro) {
            val proxPos = grupoAtual.size
            for (p in proxPos until 10) {
                if (!marcaAnterior[p]) {
                    entradaNumero = grupoAnterior[p]
                    val colErro = colunaPadrao(entradaNumero)
                    entradaColunas = (1..3).filter { it != colErro }
                    posEntrada = p
                    aguardandoErro = true
                    tocarSirene()
                    break
                }
            }
        }
    }
    fun tocarSirene() {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            val ring = RingtoneManager.getRingtone(this, uri)
            ring?.play()
            handler.postDelayed({ try { ring?.stop() } catch (_: Exception) {} }, 3000)
            val vib = if (Build.VERSION.SDK_INT >= 31) (getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator else getSystemService(VIBRATOR_SERVICE) as Vibrator
            if (Build.VERSION.SDK_INT >= 26) vib.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 400, 200, 400, 200, 400), -1)) else vib.vibrate(1200)
            piscando = true
            for (i in 0..7) {
                handler.postDelayed({
                    try { view.setBackgroundColor(if (piscando) Color.parseColor("#E6FF0000") else Color.parseColor("#F20B0B1A")); piscando = !piscando } catch (_: Exception) {}
                }, (i * 250).toLong())
            }
        } catch (e: Exception) {}
    }
    fun atualizar() {
        try {
            layoutUlt.removeAllViews()
            val ultimos = historico.takeLast(15).reversed()
            for (n in ultimos) {
                val caixa = TextView(this).apply {
                    text = "$n"; setTextColor(Color.WHITE); textSize = 12f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
                    setBackgroundColor(corFundoNumero(n))
                    setPadding(8, 4, 8, 4)
                    val p = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    p.setMargins(2, 0, 2, 0); layoutParams = p
                }
                layoutUlt.addView(caixa)
            }
            val total = green + red
            val acerto = if (total > 0) green * 100 / total else 0
            val entTxt = if (entradaColunas != null) "COL " + entradaColunas!!.joinToString(" e ") + " (erro $entradaNumero)" else "---"
            txtStats.text = "GREEN $green RED $red $acerto% | ENT: $entTxt"
            try { txtDebug.text = "DEBUG: $ultimoDebug" } catch (_: Exception) {}
            gridNumeros.removeAllViews()
            val blocos = historico.chunked(10)
            val blocosParaMostrar = blocos.reversed()
            for ((posExibicao, bloco) in blocosParaMostrar.withIndex()) {
                val indiceOriginal = blocos.size - 1 - posExibicao
                for ((posNaFileira, n) in bloco.withIndex()) {
                    val quadro = FrameLayout(this).apply {
                        layoutParams = GridLayout.LayoutParams(
                            GridLayout.spec(posExibicao, 1f),
                            GridLayout.spec(posNaFileira, 1f)
                        ).apply { width = 0; height = GridLayout.LayoutParams.WRAP_CONTENT; setMargins(1, 4, 1, 4) }
                    }
                    val bola = TextView(this).apply {
                        text = "$n"; setTextColor(Color.WHITE); textSize = 14f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
                        background = bolaFundo(n)
                        layoutParams = FrameLayout.LayoutParams(78, 78, Gravity.CENTER)
                    }
                    quadro.addView(bola)
                    if (indiceOriginal > 0) {
                        val numeroDeBaixo = blocos[indiceOriginal - 1].getOrNull(posNaFileira)
                        val acertou = if (numeroDeBaixo == null) true else colunaPadrao(n) != colunaPadrao(numeroDeBaixo)
                        val marca = TextView(this).apply {
                            text = if (acertou) "✓" else "✗"
                            setTextColor(if (acertou) Color.parseColor("#00E676") else Color.parseColor("#FF1744"))
                            textSize = 13f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
                            setShadowLayer(4f, 0f, 0f, Color.BLACK)
                            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END)
                        }
                        quadro.addView(marca)
                    }
                    gridNumeros.addView(quadro)
                }
            }
        } catch (e: Exception) {}
    }
    override fun onDestroy() {
        try { if (::wm.isInitialized && ::view.isInitialized) wm.removeView(view) } catch (e: Exception) {}
        try { if (::debugView.isInitialized) wm.removeView(debugView) } catch (e: Exception) {}
        try { vdisplay?.release() } catch (e: Exception) {}
        try { reader?.close() } catch (e: Exception) {}
        try { projection?.stop() } catch (e: Exception) {}
        super.onDestroy()
    }
}
