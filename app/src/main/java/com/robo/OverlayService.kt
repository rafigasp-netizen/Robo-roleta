package com.robo.roleta

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.*
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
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
    var historico = mutableListOf<Int>()
    var green = 0; var red = 0
    var sugestao = listOf(0, 1, 2, 3, 6)
    var projection: MediaProjection? = null
    var reader: ImageReader? = null
    var vdisplay: VirtualDisplay? = null
    var processando = false
    val handler = Handler(Looper.getMainLooper())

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
            val lbl = TextView(this).apply { text = "ROBÔ | Game shows"; setTextColor(Color.WHITE); textSize = 16f }
            val btnSair = Button(this).apply { text = "Sair" }
            btnSair.setOnClickListener { stopSelf() }
            view.addView(lbl)
            view.addView(btnSair)
            txtUlt = TextView(this).apply { text = "ULT: ---"; setTextColor(Color.WHITE); textSize = 18f }
            txtStats = TextView(this).apply { text = "GREEN 0 RED 0 ACERTO 0%\nG1 0 G2 0 G3 0\nTEND: ---\nENT: 0 1 2 3 6"; setTextColor(Color.WHITE); textSize = 14f }
            txtTabela = TextView(this).apply { text = "C3: ---\nC2: ---\nC1: ---"; setTextColor(Color.WHITE); textSize = 14f }
            view.addView(txtUlt); view.addView(txtStats); view.addView(txtTabela)
            val params = WindowManager.LayoutParams(750, WindowManager.LayoutParams.WRAP_CONTENT,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; x = 10; y = 150 }
            wm.addView(view, params)
        } catch (e: Exception) { e.printStackTrace() }
    }

    fun iniciarCaptura() {
        try {
            txtUlt.text = "CAPTURA INICIANDO..."
            val metrics = resources.displayMetrics
            val w = metrics.widthPixels; val h = metrics.heightPixels
            reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
            // CORREÇÃO: registrar callback antes de criar VirtualDisplay
            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { try { stopSelf() } catch (_: Exception) {} }
            }, handler)
            vdisplay = projection?.createVirtualDisplay("robo", w, h, metrics.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader?.surface, null, null)
            txtUlt.text = "CAPTURA OK $w x $h"
            handler.postDelayed(object : Runnable {
                override fun run() { try { lerTela() } catch (e: Exception) { handler.post { txtUlt.text = "ERRO LOOP: " + e.message } }; handler.postDelayed(this, 2000) }
            }, 2000)
        } catch (e: Exception) { try { txtUlt.text = "ERRO CAPTURA: " + e.message } catch (_: Exception) {} }
    }

    fun lerTela() {
        if (processando) return
        val img = reader?.acquireLatestImage()
        if (img == null) { handler.post { txtUlt.text = "SEM IMAGEM" }; return }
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
            val y0 = (bmpFull.height * 0.20).toInt()
            val wCrop = (bmpFull.width * 0.20).toInt()
            val hCrop = (bmpFull.height * 0.65).toInt()
            val bmpHist = Bitmap.createBitmap(bmpFull, 0, y0, wCrop, hCrop)
            val bmpZoom = Bitmap.createScaledBitmap(bmpHist, bmpHist.width * 3, bmpHist.height * 3, true)
            val input = InputImage.fromBitmap(bmpZoom, 0)
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(input)
                .addOnSuccessListener { vt ->
                    handler.post { txtUlt.text = "OCR: " + vt.text.take(120) }
                    val lista = extrairNumeros(vt.text)
                    if (lista.isNotEmpty()) {
                        val novo = lista[0]
                        if (historico.isEmpty() || historico.last() != novo) {
                            if (sugestao.contains(novo)) green++ else red++
                            historico.add(novo)
                            sugestao = (0..36).filter { !historico.takeLast(20).contains(it) }.take(5)
                            atualizar()
                        }
                    }
                    processando = false
                }.addOnFailureListener { e ->
                    handler.post { txtUlt.text = "ERRO OCR: " + e.message }
                    processando = false
                }
        } catch (e: Exception) { handler.post { txtUlt.text = "ERRO: " + e.message }; processando = false; try { img.close() } catch (_: Exception) {} }
    }

    fun atualizar() {
        try {
            val ultimos = historico.takeLast(15).reversed()
            val total = green + red
            val acerto = if (total > 0) green * 100 / total else 0
            val ult20 = historico.takeLast(20)
            val c1 = ult20.count { it != 0 && it % 3 == 1 }
            val c2 = ult20.count { it != 0 && it % 3 == 2 }
            val c3 = ult20.count { it != 0 && it % 3 == 0 }
            val tend = if (c1 >= c2 && c1 >= c3) "C1" else if (c2 >= c3) "C2" else "C3"
            txtUlt.text = "ULT: " + ultimos.joinToString(" ")
            txtStats.text = "GREEN $green RED $red ACERTO $acerto% REDMAX 0\nG1 0 G2 0 G3 0\nTEND: $tend\nENT: " + sugestao.joinToString(" ")
            txtTabela.text = "C3 ($c3): " + ult20.filter { it != 0 && it % 3 == 0 }.distinct().joinToString(" ") +
                "\nC2 ($c2): " + ult20.filter { it != 0 && it % 3 == 2 }.distinct().joinToString(" ") +
                "\nC1 ($c1): " + ult20.filter { it != 0 && it % 3 == 1 }.distinct().joinToString(" ")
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
