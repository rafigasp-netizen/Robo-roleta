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
import android.view.*
import android.widget.*
import androidx.core.app.NotificationCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

class OverlayService : Service() {
    lateinit var wm: WindowManager
    lateinit var view: LinearLayout
    lateinit var txtUlt: TextView
    lateinit var txtStats: TextView
    lateinit var txtTabela: TextView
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
    val handler = Handler(Looper.getMainLooper())

    fun colunaPadrao(n: Int): Int {
        if (n == 0) return 0
        return ((n - 1) % 3) + 1
    }
    fun numerosDasColunas(cols: List<Int>): List<Int> {
        return (1..36).filter { colunaPadrao(it) in cols }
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
            view = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#E60B0B1A")); setPadding(16, 16, 16, 16) }
            val lbl = TextView(this).apply { text = "ROBÔ | ABA 3 - COL 1 e 3"; setTextColor(Color.WHITE); textSize = 16f }
            btnLeitura = Button(this).apply { text = "▶ INICIAR LEITURA" }
            btnLeitura.setOnClickListener {
                leituraAtiva = !leituraAtiva
                btnLeitura.text = if (leituraAtiva) "⏸ PAUSAR LEITURA" else "▶ INICIAR LEITURA"
                if (leituraAtiva) { historico.clear(); grupoAnterior.clear(); marcaAnterior.clear(); grupoAtual.clear(); entradaColunas = null; entradaNumero = -1; aguardandoErro = false; precisa2Erros = true; txtUlt.text = "LEITURA INICIADA..." }
                else txtUlt.text = "LEITURA PAUSADA"
            }
            val btnSair = Button(this).apply { text = "Sair" }
            btnSair.setOnClickListener { stopSelf() }
            val btnLimpar = Button(this).apply { text = "Limpar" }
            btnLimpar.setOnClickListener { historico.clear(); grupoAnterior.clear(); marcaAnterior.clear(); grupoAtual.clear(); green = 0; red = 0; redSeq = 0; redMax = 0; g1 = 0; g2 = 0; g3 = 0; entradaColunas = null; entradaNumero = -1; posEntrada = -1; aguardandoErro = false; precisa2Erros = true; atualizar() }
            view.addView(lbl); view.addView(btnLeitura); view.addView(btnSair); view.addView(btnLimpar)
            txtUlt = TextView(this).apply { text = "APERTE INICIAR LEITURA"; setTextColor(Color.WHITE); textSize = 18f }
            txtStats = TextView(this).apply { text = "GREEN 0 RED 0 ACERTO 0%\nG1 0 G2 0 G3 0\nTEND: ---\nENT: ---"; setTextColor(Color.WHITE); textSize = 14f }
            txtTabela = TextView(this).apply { text = "CIMA: ---\nBAIXO: ---\nMARC: ---"; setTextColor(Color.WHITE); textSize = 14f }
            view.addView(txtUlt); view.addView(txtStats); view.addView(txtTabela)
            val params = WindowManager.LayoutParams(750, WindowManager.LayoutParams.WRAP_CONTENT,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; x = 10; y = 10 }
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
                override fun run() { try { if (leituraAtiva) lerTela() } catch (e: Exception) {}; handler.postDelayed(this, 2000) }
            }, 2000)
        } catch (e: Exception) { try { txtUlt.text = "ERRO CAPTURA: " + e.message } catch (_: Exception) {} }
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
            val y0 = (bmpFull.height * 0.28).toInt()
            val hCrop = (bmpFull.height * 0.40).toInt()
            val wCrop = (bmpFull.width * 0.12).toInt()
            val bmpHist = Bitmap.createBitmap(bmpFull, 0, y0, wCrop, hCrop)
            val bmpZoom = Bitmap.createScaledBitmap(bmpHist, bmpHist.width * 4, bmpHist.height * 3, true)
            val input = InputImage.fromBitmap(bmpZoom, 0)
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(input)
                .addOnSuccessListener { vt ->
                    val lista = extrairNumeros(vt.text)
                    if (lista.isNotEmpty()) {
                        val novo = lista[0]
                        if (historico.isEmpty() || historico.last() != novo) {
                            historico.add(novo)
                            processarAba3(novo)
                            atualizar()
                        }
                    }
                    processando = false
                }.addOnFailureListener { processando = false }
        } catch (e: Exception) { processando = false; try { img.close() } catch (_: Exception) {} }
    }

    fun processarAba3(novo: Int) {
        if (aguardandoErro && entradaColunas != null) {
            val acertou = novo != 0 && colunaPadrao(novo) in entradaColunas!!
            if (acertou) {
                green++; g1++; redSeq = 0
                precisa2Erros = true
            } else {
                red++; redSeq++; if (redSeq > redMax) redMax = redSeq
                precisa2Erros = false
            }
            aguardandoErro = false; entradaColunas = null; entradaNumero = -1
        }
        grupoAtual.add(novo)
        if (grupoAtual.size >= 10) {
            if (grupoAnterior.size == 10) {
                marcaAnterior = grupoAtual.mapIndexed { i, v -> v == grupoAnterior[i] }.toMutableList()
            } else {
                marcaAnterior = MutableList(10) { true }
            }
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
                    try { view.setBackgroundColor(if (piscando) Color.parseColor("#E6FF0000") else Color.parseColor("#E60B0B1A")); piscando = !piscando } catch (_: Exception) {}
                }, (i * 250).toLong())
            }
        } catch (e: Exception) {}
    }

    fun atualizar() {
        try {
            val ultimos = historico.takeLast(15).reversed()
            val total = green + red
            val acerto = if (total > 0) green * 100 / total else 0
            var marc = ""
            if (grupoAnterior.size == 10 && marcaAnterior.size == 10) { for (i in 0..9) marc += if (marcaAnterior[i]) "✓ " else "✕ " }
            txtUlt.text = "ULT: " + ultimos.joinToString(" ")
            val entTxt = if (entradaColunas != null) "COLUNAS " + entradaColunas!!.joinToString(" e ") + " (erro $entradaNumero col " + colunaPadrao(entradaNumero) + ") -> " + numerosDasColunas(entradaColunas!!).joinToString(" ") else "--- (esperando 2 erros)"
            txtStats.text = "GREEN $green RED $red ACERTO $acerto% REDMAX $redMax\nG1 $g1 G2 $g2 G3 $g3\nTEND: ABA3\nENT: $entTxt"
            txtTabela.text = "BAIXO (ant): " + grupoAnterior.joinToString(" ") +
                "\nATUAL: " + grupoAtual.joinToString(" ") +
                "\nMARC: " + marc
        } catch (e: Exception) {}
    }

    fun extrairNumeros(texto: String): List<Int> {
        val out = mutableListOf<Int>()
        val limpo = texto.replace(Regex("[^0-9]"), " ")
        for (t in limpo.split(Regex("\\s+")).filter { it.isNotEmpty() }) {
            if (t.length <= 2) { val n = t.toIntOrNull() ?: continue; if (n in 0..36) out.add(n) }
            else { var i = 0; while (i < t.length) { val p = if (i + 2 <= t.length) t.substring(i, i + 2) else t.substring(i); val n = p.toIntOrNull(); if (n != null && n in 0..36) out.add(n); i += 2 } }
        }
        return out
    }

    override fun onDestroy() {
        try { if (::wm.isInitialized && ::view.isInitialized) wm.removeView(view) } catch (e: Exception) {}
        try { vdisplay?.release() } catch (e: Exception) {}
        try { reader?.close() } catch (e: Exception) {}
        try { projection?.stop() } catch (e: Exception) {}
        super.onDestroy()
    }
}
