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
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

class OverlayService : Service() {
    lateinit var wm: WindowManager
    lateinit var view: LinearLayout
    lateinit var layoutUlt: LinearLayout
    lateinit var scrollHist: HorizontalScrollView
    lateinit var txtStats: TextView
    lateinit var txtEntrada: TextView
    lateinit var gridNumeros: GridLayout
    lateinit var scrollPasta: ScrollView
    lateinit var btnLeitura: Button
    lateinit var btnPasta: Button
    lateinit var btnCalibrar: Button
    lateinit var paramsOverlay: WindowManager.LayoutParams
    var pastaAberta = false
    var leituraAtiva = false
    var estavaLendoAntesPasta = false
    var calibrando = false
    var quadradoTravado = false
    var quadradoSelecionado = 0
    // SO 2 QUADRADOS: 0 = AMARELO (ganhador), 1 = NUMEROS
    var nomesQuadrados = listOf("AMARELO", "NUMEROS")
    var cropXs = mutableListOf(0.30f, 0.01f)
    var cropYs = mutableListOf(0.25f, 0.28f)
    var cropWs = mutableListOf(0.35f, 0.11f)
    var cropHs = mutableListOf(0.06f, 0.45f)
    var calibViews = mutableListOf<FrameLayout>()
    var paramsCalibs = mutableListOf<WindowManager.LayoutParams>()
    lateinit var calibControles: LinearLayout
    lateinit var paramsControles: WindowManager.LayoutParams
    lateinit var btnTravar: Button
    lateinit var txtQualQuadrado: TextView
    lateinit var txtQtd: TextView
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
    var erroJaApitouPos = -1
    var piscando = false
    var projection: MediaProjection? = null
    var reader: ImageReader? = null
    var vdisplay: VirtualDisplay? = null
    var processando = false
    var esperandoAmareloSumir = false
    var ultimoNomeAmarelo = ""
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
    fun botaoCalib(txt: String): Button {
        return Button(this).apply { text = txt; textSize = 13f; setTypeface(null, Typeface.BOLD); setPadding(4, 4, 4, 4); layoutParams = LinearLayout.LayoutParams(0, 95, 1f) }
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
            val fundo = GradientDrawable().apply { shape = GradientDrawable.RECTANGLE; cornerRadius = 24f; setColor(Color.parseColor("#F20B0B1A")) }
            view = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = fundo; setPadding(14, 10, 14, 10); gravity = Gravity.CENTER_HORIZONTAL }
            val linhaBtn = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            btnLeitura = botaoGrande("▶ LER")
            btnLeitura.setOnClickListener {
                leituraAtiva = !leituraAtiva
                btnLeitura.text = if (leituraAtiva) "⏸ PAUSAR" else "▶ LER"
                if (leituraAtiva) { historico.clear(); grupoAnterior.clear(); marcaAnterior.clear(); grupoAtual.clear(); entradaColunas = null; entradaNumero = -1; aguardandoErro = false; erroJaApitouPos = -1; esperandoAmareloSumir = false; ultimoNomeAmarelo = ""; layoutUlt.removeAllViews(); txtEntrada.text = "ESPERANDO AMARELO..."; txtEntrada.setTextColor(Color.YELLOW) }
            }
            val btnDesfazer = botaoGrande("DESFAZER")
            btnDesfazer.setOnClickListener {
                if (historico.isNotEmpty()) {
                    historico.removeAt(historico.size - 1)
                    if (grupoAtual.isNotEmpty()) grupoAtual.removeAt(grupoAtual.size - 1)
                    atualizar()
                }
            }
            val btnLimpar = botaoGrande("LIMPA")
            btnLimpar.setOnClickListener { historico.clear(); grupoAnterior.clear(); marcaAnterior.clear(); grupoAtual.clear(); green = 0; red = 0; redSeq = 0; redMax = 0; g1 = 0; g2 = 0; g3 = 0; entradaColunas = null; entradaNumero = -1; posEntrada = -1; aguardandoErro = false; erroJaApitouPos = -1; esperandoAmareloSumir = false; atualizar() }
            btnPasta = botaoGrande("📁 PASTA")
            btnPasta.setOnClickListener {
                pastaAberta = !pastaAberta
                scrollPasta.visibility = if (pastaAberta) View.VISIBLE else View.GONE
                btnPasta.text = if (pastaAberta) "📂 FECHAR" else "📁 PASTA"
                if (pastaAberta) {
                    estavaLendoAntesPasta = leituraAtiva
                    leituraAtiva = false
                    btnLeitura.text = "▶ LER"
                } else {
                    leituraAtiva = estavaLendoAntesPasta
                    btnLeitura.text = if (leituraAtiva) "⏸ PAUSAR" else "▶ LER"
                    atualizar()
                }
            }
            btnCalibrar = botaoGrande("🎯 CALIBRAR")
            btnCalibrar.setOnClickListener {
                calibrando = !calibrando
                if (calibrando) {
                    btnCalibrar.text = "✅ SALVAR"
                    leituraAtiva = false; btnLeitura.text = "▶ LER"
                    quadradoTravado = false
                    mostrarCalib()
                    mostrarControlesCalib()
                    iniciarTesteCalib()
                } else {
                    btnCalibrar.text = "🎯 CALIBRAR"
                    esconderCalib()
                }
            }
            val btnSair = botaoGrande("SAIR")
            btnSair.setOnClickListener { stopSelf() }
            linhaBtn.addView(btnLeitura); linhaBtn.addView(btnDesfazer); linhaBtn.addView(btnLimpar); linhaBtn.addView(btnPasta); linhaBtn.addView(btnCalibrar); linhaBtn.addView(btnSair)
            view.addView(linhaBtn)
            val linhaUlt = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            }
            val lblUlt = TextView(this).apply {
                text = "HIST: "; setTextColor(Color.WHITE); textSize = 14f; setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(0, 0, 10, 0) }
            }
            linhaUlt.addView(lblUlt)
            layoutUlt = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(6, 0, 0, 0) }
            scrollHist = HorizontalScrollView(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                isHorizontalScrollBarEnabled = false
                setPadding(6, 0, 0, 0)
                addView(layoutUlt)
            }
            linhaUlt.addView(scrollHist)
            view.addView(linhaUlt)
            txtEntrada = TextView(this).apply { text = "ESPERANDO AMARELO..."; setTextColor(Color.YELLOW); textSize = 18f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER }
            txtStats = TextView(this).apply { text = "GREEN 0 RED 0 0%"; setTextColor(Color.WHITE); textSize = 13f; gravity = Gravity.CENTER }
            gridNumeros = GridLayout(this).apply { columnCount = 10; layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT) }
            scrollPasta = ScrollView(this).apply {
                visibility = View.GONE
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 600)
                addView(gridNumeros)
            }
            view.addView(txtEntrada)
            view.addView(txtStats)
            view.addView(scrollPasta)
            val largura = (resources.displayMetrics.widthPixels * 0.94).toInt()
            paramsOverlay = WindowManager.LayoutParams(largura, WindowManager.LayoutParams.WRAP_CONTENT, if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; x = 0; y = 12 }
            wm.addView(view, paramsOverlay)
        } catch (e: Exception) { e.printStackTrace() }
    }
    fun criarUmQuadrado(idx: Int) {
        try {
            val metrics = resources.displayMetrics
            // AMARELO = amarelo, NUMEROS = verde
            val corBorda = if (idx == 0) Color.parseColor("#FFEB3B") else Color.parseColor("#00E676")
            val corFundo = if (idx == 0) "#33FFEB3B" else "#2200E676"
            val borda = GradientDrawable().apply { shape = GradientDrawable.RECTANGLE; setStroke(5, corBorda); setColor(Color.parseColor(corFundo)); cornerRadius = 8f }
            val v = FrameLayout(this).apply { background = borda }
            val lbl = TextView(this).apply {
                text = nomesQuadrados.getOrElse(idx) { "Q${idx+1}" }; textSize = 14f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
                setBackgroundColor(Color.parseColor("#AA000000"))
                layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, 56, Gravity.TOP or Gravity.START).apply { setMargins(4,4,4,4) }
                setPadding(10, 4, 10, 4)
            }
            v.addView(lbl)
            val alca = TextView(this).apply {
                text = "↘"; textSize = 20f; setTextColor(corBorda); setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
                setBackgroundColor(Color.parseColor("#AA000000"))
                layoutParams = FrameLayout.LayoutParams(80, 80, Gravity.BOTTOM or Gravity.END)
            }
            v.addView(alca)
            var modoResize = false
            var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var startW = 0; var startH = 0
            v.setOnTouchListener { _, ev ->
                if (quadradoTravado) return@setOnTouchListener true
                quadradoSelecionado = idx
                atualizarTextoSelecionado()
                when (ev.action) {
                    MotionEvent.ACTION_DOWN -> {
                        val lx = ev.x; val ly = ev.y
                        modoResize = lx > v.width - 110 && ly > v.height - 110
                        downX = ev.rawX; downY = ev.rawY; startX = paramsCalibs[idx].x; startY = paramsCalibs[idx].y; startW = paramsCalibs[idx].width; startH = paramsCalibs[idx].height
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (modoResize) {
                            val novoW = (startW + (ev.rawX - downX)).toInt().coerceIn(60, metrics.widthPixels)
                            val novoH = (startH + (ev.rawY - downY)).toInt().coerceIn(50, metrics.heightPixels)
                            paramsCalibs[idx].width = novoW; paramsCalibs[idx].height = novoH
                            cropWs[idx] = novoW.toFloat() / metrics.widthPixels
                            cropHs[idx] = novoH.toFloat() / metrics.heightPixels
                        } else {
                            paramsCalibs[idx].x = (startX + (ev.rawX - downX)).toInt()
                            paramsCalibs[idx].y = (startY + (ev.rawY - downY)).toInt()
                            cropXs[idx] = paramsCalibs[idx].x.toFloat() / metrics.widthPixels
                            cropYs[idx] = paramsCalibs[idx].y.toFloat() / metrics.heightPixels
                        }
                        try { wm.updateViewLayout(v, paramsCalibs[idx]) } catch (_: Exception) {}
                        true
                    }
                    else -> true
                }
            }
            val p = WindowManager.LayoutParams((metrics.widthPixels * cropWs[idx]).toInt(), (metrics.heightPixels * cropHs[idx]).toInt(), if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; x = (metrics.widthPixels * cropXs[idx]).toInt(); y = (metrics.heightPixels * cropYs[idx]).toInt() }
            paramsCalibs.add(p)
            calibViews.add(v)
            wm.addView(v, p)
        } catch (e: Exception) { }
    }
    fun mostrarCalib() {
        try {
            for (v in calibViews) { try { wm.removeView(v) } catch (_: Exception) {} }
            calibViews.clear(); paramsCalibs.clear()
            for (i in cropXs.indices) criarUmQuadrado(i)
        } catch (e: Exception) { }
    }
    fun adicionarQuadrado() {
        if (cropXs.size >= 5) return
        cropXs.add(0.01f); cropYs.add(0.50f); cropWs.add(0.20f); cropHs.add(0.08f)
        nomesQuadrados = nomesQuadrados + "EXTRA ${cropXs.size}"
        criarUmQuadrado(cropXs.size - 1)
        quadradoSelecionado = cropXs.size - 1
        atualizarTextoSelecionado(); atualizarTextoQtd()
    }
    fun removerQuadrado() {
        if (cropXs.size <= 2) return
        val idx = cropXs.size - 1
        try { wm.removeView(calibViews[idx]) } catch (_: Exception) {}
        calibViews.removeAt(idx); paramsCalibs.removeAt(idx)
        cropXs.removeAt(idx); cropYs.removeAt(idx); cropWs.removeAt(idx); cropHs.removeAt(idx)
        quadradoSelecionado = (quadradoSelecionado).coerceIn(0, cropXs.size - 1)
        atualizarTextoSelecionado(); atualizarTextoQtd()
    }
    fun atualizarTextoSelecionado() {
        try { if (::txtQualQuadrado.isInitialized) txtQualQuadrado.text = "${nomesQuadrados.getOrElse(quadradoSelecionado){"Q${quadradoSelecionado+1}"}} selecionado - arraste, puxe ↘ p/ tamanho" } catch (_: Exception) {}
    }
    fun atualizarTextoQtd() {
        try { if (::txtQtd.isInitialized) txtQtd.text = "${cropXs.size} QUADRADOS" } catch (_: Exception) {}
    }
    fun mostrarControlesCalib() {
        try {
            val metrics = resources.displayMetrics
            calibControles = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Color.parseColor("#E6000000"))
                setPadding(8, 6, 8, 6)
            }
            txtQualQuadrado = TextView(this).apply { text = "AMARELO selecionado - arraste, puxe ↘ p/ tamanho"; setTextColor(Color.YELLOW); textSize = 12f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER }
            calibControles.addView(txtQualQuadrado)
            val linhaQtd = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            val bMenosQ = botaoCalib("- Q"); bMenosQ.setOnClickListener { removerQuadrado() }
            txtQtd = TextView(this).apply { text = "${cropXs.size} QUADRADOS"; setTextColor(Color.WHITE); textSize = 13f; setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER; layoutParams = LinearLayout.LayoutParams(0, 95, 1f) }
            val bMaisQ = botaoCalib("+ Q"); bMaisQ.setOnClickListener { adicionarQuadrado() }
            linhaQtd.addView(bMenosQ); linhaQtd.addView(txtQtd); linhaQtd.addView(bMaisQ)
            calibControles.addView(linhaQtd)
            val linha1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val bEsq = botaoCalib("◀"); bEsq.setOnClickListener { moverCalib(-3, 0) }
            val bDir = botaoCalib("▶"); bDir.setOnClickListener { moverCalib(3, 0) }
            val bCima = botaoCalib("▲"); bCima.setOnClickListener { moverCalib(0, -3) }
            val bBaixo = botaoCalib("▼"); bBaixo.setOnClickListener { moverCalib(0, 3) }
            linha1.addView(bEsq); linha1.addView(bDir); linha1.addView(bCima); linha1.addView(bBaixo)
            val linha2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val bMenos = botaoCalib("- TAM"); bMenos.setOnClickListener { tamanhoCalib(-6) }
            val bMais = botaoCalib("+ TAM"); bMais.setOnClickListener { tamanhoCalib(6) }
            btnTravar = botaoCalib("🔒 TRAVAR")
            btnTravar.setOnClickListener {
                quadradoTravado = !quadradoTravado
                btnTravar.text = if (quadradoTravado) "🔓 DESTRAVAR" else "🔒 TRAVAR"
            }
            linha2.addView(bMenos); linha2.addView(bMais); linha2.addView(btnTravar)
            calibControles.addView(linha1); calibControles.addView(linha2)
            paramsControles = WindowManager.LayoutParams((metrics.widthPixels * 0.94).toInt(), WindowManager.LayoutParams.WRAP_CONTENT, if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL; x = 0; y = 20 }
            wm.addView(calibControles, paramsControles)
        } catch (e: Exception) { }
    }
    fun moverCalib(dx: Int, dy: Int) {
        if (quadradoTravado) return
        try {
            val metrics = resources.displayMetrics
            val i = quadradoSelecionado
            paramsCalibs[i].x += dx; paramsCalibs[i].y += dy
            cropXs[i] = paramsCalibs[i].x.toFloat() / metrics.widthPixels
            cropYs[i] = paramsCalibs[i].y.toFloat() / metrics.heightPixels
            wm.updateViewLayout(calibViews[i], paramsCalibs[i])
        } catch (e: Exception) { }
    }
    fun tamanhoCalib(delta: Int) {
        if (quadradoTravado) return
        try {
            val metrics = resources.displayMetrics
            val i = quadradoSelecionado
            paramsCalibs[i].width = (paramsCalibs[i].width + delta).coerceIn(60, metrics.widthPixels)
            paramsCalibs[i].height = (paramsCalibs[i].height + delta).coerceIn(50, metrics.heightPixels)
            cropWs[i] = paramsCalibs[i].width.toFloat() / metrics.widthPixels
            cropHs[i] = paramsCalibs[i].height.toFloat() / metrics.heightPixels
            wm.updateViewLayout(calibViews[i], paramsCalibs[i])
        } catch (e: Exception) { }
    }
    fun lerQuadradoTexto(idx: Int, bmpFull: Bitmap, callback: (String) -> Unit) {
        try {
            val x0 = (bmpFull.width * cropXs[idx]).toInt().coerceIn(0, bmpFull.width - 10)
            val y0 = (bmpFull.height * cropYs[idx]).toInt().coerceIn(0, bmpFull.height - 10)
            val wCrop = (bmpFull.width * cropWs[idx]).toInt()
            val hCrop = (bmpFull.height * cropHs[idx]).toInt()
            val bmp = Bitmap.createBitmap(bmpFull, x0, y0, wCrop.coerceAtMost(bmpFull.width - x0), hCrop.coerceAtMost(bmpFull.height - y0))
            val bmpZoom = Bitmap.createScaledBitmap(bmp, bmp.width * 3, bmp.height * 3, true)
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(InputImage.fromBitmap(bmpZoom, 0))
                .addOnSuccessListener { vt -> callback(vt.text.trim()) }
                .addOnFailureListener { callback("") }
        } catch (e: Exception) { callback("") }
    }
    fun iniciarTesteCalib() {
        handler.postDelayed(object : Runnable {
            override fun run() {
                if (!calibrando) return
                lerTesteCalib()
                handler.postDelayed(this, 1500)
            }
        }, 500)
    }
    fun lerTesteCalib() {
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
            lerQuadradoTexto(0, bmpFull) { txtAmarelo ->
                lerQuadradoTexto(1, bmpFull) { txtNumeros ->
                    val numeros = Regex("\\b(0|[1-9]|[12][0-9]|3[0-6])\\b").findAll(txtNumeros.replace("\n"," ")).mapNotNull { it.value.toIntOrNull() }.filter { it in 0..36 }.take(15)
                    txtEntrada.text = "AMARELO: [$txtAmarelo] | NUMEROS: ${numeros.joinToString(" ")}"
                    txtEntrada.setTextColor(if (txtAmarelo.isNotEmpty()) Color.parseColor("#FFEB3B") else Color.WHITE)
                    processando = false
                }
            }
        } catch (e: Exception) {
            processando = false
            try { img.close() } catch (_: Exception) {}
        }
    }
    fun esconderCalib() {
        try {
            val metrics = resources.displayMetrics
            for (i in cropXs.indices) {
                cropXs[i] = paramsCalibs[i].x.toFloat() / metrics.widthPixels
                cropYs[i] = paramsCalibs[i].y.toFloat() / metrics.heightPixels
                cropWs[i] = paramsCalibs[i].width.toFloat() / metrics.widthPixels
                cropHs[i] = paramsCalibs[i].height.toFloat() / metrics.heightPixels
            }
            for (v in calibViews) wm.removeView(v)
            calibViews.clear(); paramsCalibs.clear()
            if (::calibControles.isInitialized) wm.removeView(calibControles)
            txtEntrada.text = "ESPERANDO AMARELO..."
            txtEntrada.setTextColor(Color.YELLOW)
        } catch (e: Exception) { }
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
            // 1 - LE O QUADRADO AMARELO PRIMEIRO
            lerQuadradoTexto(0, bmpFull) { txtAmarelo ->
                val temAmarelo = txtAmarelo.length >= 2
                if (!temAmarelo) {
                    // Amarelo sumiu, libera pra pegar o proximo
                    esperandoAmareloSumir = false
                    processando = false
                    return@lerQuadradoTexto
                }
                if (esperandoAmareloSumir) {
                    // Ja pegou esse ganhador, espera ele sumir
                    processando = false
                    return@lerQuadradoTexto
                }
                if (txtAmarelo == ultimoNomeAmarelo) {
                    processando = false
                    return@lerQuadradoTexto
                }
                // 2 - AMARELO APARECEU = NUMERO NOVO! LE OS NUMEROS AGORA
                ultimoNomeAmarelo = txtAmarelo
                esperandoAmareloSumir = true
                lerQuadradoTexto(1, bmpFull) { txtNumeros ->
                    val listaTopoPraBaixo = Regex("\\b(0|[1-9]|[12][0-9]|3[0-6])\\b").findAll(txtNumeros.replace("\n"," ")).mapNotNull { it.value.toIntOrNull() }.filter { it in 0..36 }.take(15)
                    if (listaTopoPraBaixo.isNotEmpty()) {
                        // Topo = mais novo, inverte pra cronologico
                        val listaCronologica = listaTopoPraBaixo.reversed()
                        if (historico.isEmpty()) {
                            historico.addAll(listaCronologica)
                            for (n in listaCronologica) processarAba3(n)
                            atualizar()
                        } else {
                            var novos: List<Int>? = null
                            if (listaCronologica.size >= historico.size && listaCronologica.subList(0, historico.size) == historico) {
                                novos = listaCronologica.subList(historico.size, listaCronologica.size)
                            } else {
                                val ultimo = historico.last()
                                val idx2 = listaCronologica.lastIndexOf(ultimo)
                                if (idx2 >= 0 && idx2 < listaCronologica.size - 1) novos = listaCronologica.subList(idx2 + 1, listaCronologica.size)
                            }
                            if (novos != null && novos.isNotEmpty()) {
                                for (n in novos) { historico.add(n); processarAba3(n) }
                                atualizar()
                            } else {
                                // Se nao achou por comparacao, pega so o primeiro da lista (o mais novo)
                                val maisNovo = listaTopoPraBaixo.first()
                                if (historico.lastOrNull() != maisNovo) {
                                    historico.add(maisNovo); processarAba3(maisNovo); atualizar()
                                }
                            }
                        }
                        txtEntrada.text = "GANHADOR: $txtAmarelo - NOVO: ${listaTopoPraBaixo.first()}"
                        txtEntrada.setTextColor(Color.parseColor("#FFEB3B"))
                    }
                    processando = false
                }
            }
        } catch (e: Exception) {
            processando = false
            try { img.close() } catch (_: Exception) {}
        }
    }
    fun processarAba3(novo: Int) {
        if (aguardandoErro && entradaColunas != null) {
            val acertou = novo == 0 || colunaPadrao(novo) in entradaColunas!!
            if (acertou) { green++; g1++; redSeq = 0 } else { red++; redSeq++; if (redSeq > redMax) redMax = redSeq }
            aguardandoErro = false; entradaColunas = null; entradaNumero = -1
        }
        grupoAtual.add(novo)
        if (grupoAtual.size >= 10) {
            if (grupoAnterior.size == 10) marcaAnterior = grupoAtual.mapIndexed { i, v -> v == grupoAnterior[i] }.toMutableList() else marcaAnterior = MutableList(10) { true }
            grupoAnterior = grupoAtual.toMutableList()
            grupoAtual.clear()
            erroJaApitouPos = -1
            return
        }
        if (grupoAnterior.size == 10 && !aguardandoErro) {
            for (p in grupoAtual.indices) {
                if (p == erroJaApitouPos) continue
                if (p + 2 >= grupoAtual.size) continue
                val numErro = grupoAtual[p]
                if (numErro == 0) continue
                val colErro = colunaPadrao(numErro)
                val colAnterior = colunaPadrao(grupoAnterior[p])
                if (colErro != colAnterior) continue
                val col1 = colunaPadrao(grupoAtual[p + 1])
                val col2 = colunaPadrao(grupoAtual[p + 2])
                if (col1 == colErro && col2 == colErro) {
                    entradaNumero = numErro
                    entradaColunas = (1..3).filter { it != colErro }
                    posEntrada = p
                    erroJaApitouPos = p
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
            val ultimos = historico.reversed().take(15)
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
            try { scrollHist.post { scrollHist.fullScroll(View.FOCUS_LEFT) } } catch (_: Exception) {}
            val total = green + red
            val acerto = if (total > 0) green * 100 / total else 0
            if (entradaColunas != null) {
                txtEntrada.text = "👉 JOGAR COL " + entradaColunas!!.joinToString(" e ") + " (erro $entradaNumero)"
                txtEntrada.setTextColor(Color.parseColor("#00E676"))
            } else {
                // Mantem o texto do ganhador se tiver, senao aguardando
                if (!txtEntrada.text.startsWith("GANHADOR")) {
                    txtEntrada.text = "ESPERANDO AMARELO..."
                    txtEntrada.setTextColor(Color.YELLOW)
                }
            }
            txtStats.text = "GREEN $green RED $red $acerto%"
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
        try { for (v in calibViews) wm.removeView(v) } catch (e: Exception) {}
        try { if (::calibControles.isInitialized) wm.removeView(calibControles) } catch (e: Exception) {}
        try { vdisplay?.release() } catch (e: Exception) {}
        try { reader?.close() } catch (e: Exception) {}
        try { projection?.stop() } catch (e: Exception) {}
        super.onDestroy()
    }
}
