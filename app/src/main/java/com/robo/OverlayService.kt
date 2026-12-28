package com.robo.roleta

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.*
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
    lateinit var txtUlt: TextView
    lateinit var txtStats: TextView
    lateinit var btnLeitura: Button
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
    var ultimoOcr = ""
    var ultimoVencedor = -1
    var bmpAtual: Bitmap? = null
    val handler = Handler(Looper.getMainLooper())

    val vermelhos = setOf(1,3,5,7,9,12,14,16,18,19,21,23,25,27,30,32,34,36)
    fun corNumero(n: Int): Int {
        return when {
            n == 0 -> Color.parseColor("#00E676")
            n in vermelhos -> Color.parseColor("#FF1744")
            else -> Color.parseColor("#FFFFFF")
        }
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
                iniciarCaptura()
            }
        } catch (e: Exception) { e.printStackTrace() }
        return START_NOT_STICKY
    }

    fun criarOverlay() {
        try {
            wm = getSystemService(WINDOW_SERVICE) as WindowManager
            view = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#F20B0B1A")); setPadding(10, 6, 10, 6) }
            val lbl = TextView(this).apply { text = "RAFIGASP"; setTextColor(Color.WHITE); textSize = 13f; gravity = Gravity.CENTER }
            view.addView(lbl)
            val linhaBtn = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            btnLeitura = botaoGrande("▶ LER")
            btnLeitura.setOnClickListener {
                leituraAtiva = !leituraAtiva
                btnLeitura.text = if (leituraAtiva) "⏸ PAUSAR" else "▶ LER"
                if (leituraAtiva) { historico.clear(); grupoAnterior.clear(); marcaAnterior.clear(); grupoAtual.clear(); entradaColunas = null; entradaNumero = -1; aguardandoErro = false; precisa2Erros = true; ultimoVencedor = -1; txtUlt.text = "ESPERANDO VENCEDOR..." }
                else txtUlt.text = "PAUSADO"
            }
            val btnLimpar = botaoGrande("LIMPA")
            btnLimpar.setOnClickListener { historico.clear(); grupoAnterior.clear(); marcaAnterior.clear(); grupoAtual.clear(); green = 0; red = 0; redSeq = 0; redMax = 0; g1 = 0; g2 = 0; g3 = 0; entradaColunas = null; entradaNumero = -1; posEntrada = -1; aguardandoErro = false; precisa2Erros = true; ultimoVencedor = -1; atualizar() }
            val btnSair = botaoGrande("SAIR")
            btnSair.setOnClickListener { stopSelf() }
            linhaBtn.addView(btnLeitura); linhaBtn.addView(btnLimpar); linhaBtn.addView(btnSair)
            view.addView(linhaBtn)
            txtUlt = TextView(this).apply { text = "HIS: ---"; setTextColor(Color.WHITE); textSize = 14f }
            txtStats = TextView(this).apply { text = "GREEN 0 RED 0 0% | ENT: ---"; setTextColor(Color.WHITE); textSize = 12f }
            view.addView(txtUlt); view.addView(txtStats)
            val params = WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; x = 0; y = 0 }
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
            }, 2000)
        } catch (e: Exception) { try { txtUlt.text = "ERRO: " + e.message } catch (_: Exception) {} }
    }

    fun lerTela() {
        if (processando) return
        val img = reader?.acquireLatestImage() ?: return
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
            bmpAtual = bmpFull
            // PROCURA "VENCEDOR" NA TELA TODA - ONDE ESTIVER, SEM CORTE FIXO
            val bmpPequeno = Bitmap.createScaledBitmap(bmpFull, bmpFull.width / 2, bmpFull.height / 2, true)
            val input = InputImage.fromBitmap(bmpPequeno, 0)
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(input)
                .addOnSuccessListener { vt ->
                    var achouY = -1
                    var txtTela = ""
                    for (block in vt.textBlocks) {
                        for (line in block.lines) {
                            txtTela += line.text + " | "
                            val t = line.text.lowercase()
                            if (t.contains("vencedor") || t.contains("vencedo") || t.contains("encedor") || t.contains("venced")) {
                                achouY = (line.boundingBox?.centerY() ?: 0) * 2
                            }
                        }
                    }
                    if (achouY == -1) {
                        ultimoOcr = "AGUARDANDO VENCEDOR..."
                        atualizar()
                        processando = false
                        return@addOnSuccessListener
                    }
                    // ACHOU! O NÚMERO GIGANTE TÁ LOGO ABAIXO DA PALAVRA
                    lerNumeroAbaixo(bmpFull, achouY)
                }.addOnFailureListener { processando = false }
        } catch (e: Exception) { processando = false; try { img.close() } catch (_: Exception) {} }
    }

    fun lerNumeroAbaixo(bmpFull: Bitmap, yVencedor: Int) {
        try {
            // Pega a faixa logo abaixo da palavra "Numero vencedor"
            val y0 = (yVencedor + bmpFull.height * 0.01).toInt().coerceAtLeast(0)
            val h = (bmpFull.height * 0.10).toInt()
            val y0c = y0.coerceAtMost(bmpFull.height - h - 1)
            val x0 = (bmpFull.width * 0.25).toInt()
            val w = (bmpFull.width * 0.50).toInt()
            val bmpNum = Bitmap.createBitmap(bmpFull, x0, y0c, w, h)
            val bmpZoom = Bitmap.createScaledBitmap(bmpNum, bmpNum.width * 3, bmpNum.height * 3, true)
            val input = InputImage.fromBitmap(bmpZoom, 0)
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(input)
                .addOnSuccessListener { vt ->
                    val nums = extrairNumerosCentro(vt.text)
                    ultimoOcr = "VENCEDOR TXT [${vt.text.trim().replace("\n", ",")}]"
                    // 24 | 16 | 33 -> o do meio é o vencedor
                    val vencedor = if (nums.size >= 3) nums[1] else if (nums.size == 1) nums[0] else if (nums.size == 2) nums[0] else null
                    if (vencedor == null || vencedor == ultimoVencedor) { processando = false; return@addOnSuccessListener }
                    if (historico.isEmpty()) {
                        lerColunaLimpa(bmpFull, vencedor)
                    } else {
                        ultimoVencedor = vencedor
                        historico.add(vencedor)
                        processarAba3(vencedor)
                        ultimoOcr = "VENCEDOR $vencedor"
                        atualizar()
                        processando = false
                    }
                }.addOnFailureListener { processando = false }
        } catch (e: Exception) { processando = false }
    }

    fun lerColunaLimpa(bmpFull: Bitmap, vencedor: Int) {
        try {
            val y0 = (bmpFull.height * 0.30).toInt()
            val hCrop = (bmpFull.height * 0.52).toInt()
            val wCrop = (bmpFull.width * 0.10).toInt()
            val bmpHist = Bitmap.createBitmap(bmpFull, 0, y0, wCrop, hCrop)
            val bmpZoom = Bitmap.createScaledBitmap(bmpHist, bmpHist.width * 3, bmpHist.height * 3, true)
            val input = InputImage.fromBitmap(bmpZoom, 0)
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(input)
                .addOnSuccessListener { vt ->
                    val lista = extrairPorLinha(vt)
                    if (lista.isNotEmpty() && lista[0] == vencedor) {
                        for (n in lista.reversed()) { historico.add(n); processarAba3(n) }
                        ultimoVencedor = vencedor
                        ultimoOcr = "VENCEDOR $vencedor | COL ${lista.joinToString(",")}"
                    } else {
                        historico.add(vencedor)
                        processarAba3(vencedor)
                        ultimoVencedor = vencedor
                        ultimoOcr = "VENCEDOR $vencedor (só gigante)"
                    }
                    atualizar()
                    processando = false
                }.addOnFailureListener {
                    historico.add(vencedor); processarAba3(vencedor); ultimoVencedor = vencedor; atualizar(); processando = false
                }
        } catch (e: Exception) {
            historico.add(vencedor); processarAba3(vencedor); ultimoVencedor = vencedor; atualizar(); processando = false
        }
    }

    fun extrairNumerosCentro(texto: String): List<Int> {
        val out = mutableListOf<Int>()
        var t = texto.uppercase().replace("O", "0").replace("Q", "0")
        t = t.replace(Regex("[^0-9 ]"), " ")
        for (p in t.split(Regex("\\s+")).filter { it.isNotEmpty() }) {
            if (p.length <= 2) { val n = p.toIntOrNull() ?: continue; if (n in 0..36) out.add(n) }
        }
        return out
    }

    fun extrairPorLinha(vt: Text): List<Int> {
        val linhas = mutableListOf<Pair<Int, Int>>()
        for (block in vt.textBlocks) {
            for (line in block.lines) {
                val top = line.boundingBox?.top ?: 0
                var txt = line.text.trim().uppercase().replace("O", "0").replace("Q", "0")
                txt = txt.replace(Regex("[^0-9]"), "")
                if (txt.isEmpty()) continue
                if (txt.length > 2) continue
                val n = txt.toIntOrNull() ?: continue
                if (n in 0..36) linhas.add(Pair(top, n))
            }
        }
        linhas.sortBy { it.first }
        val out = mutableListOf<Int>()
        var ultimoTop = -1000
        for ((top, n) in linhas) {
            if (top - ultimoTop < 10 && out.isNotEmpty() && out.last() == n) continue
            out.add(n); ultimoTop = top
        }
        return out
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
            val ultimos = historico.takeLast(15).reversed()
            val total = green + red
            val acerto = if (total > 0) green * 100 / total else 0
            txtUlt.text = numerosColoridos("HIS: ", ultimos)
            val entTxt = if (entradaColunas != null) "COL " + entradaColunas!!.joinToString(" e ") + " (erro $entradaNumero)" else "---"
            txtStats.text = "GREEN $green RED $red $acerto% | ENT: $entTxt\n$ultimoOcr"
        } catch (e: Exception) {}
    }

    override fun onDestroy() {
        try { if (::wm.isInitialized && ::view.isInitialized) wm.removeView(view) } catch (e: Exception) {}
        try { vdisplay?.release() } catch (e: Exception) {}
        try { reader?.close() } catch (e: Exception) {}
        try { projection?.stop() } catch (e: Exception) {}
        super.onDestroy()
    }
}
