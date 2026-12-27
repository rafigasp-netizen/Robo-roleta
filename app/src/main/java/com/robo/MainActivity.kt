package com.robo.roleta

import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    lateinit var preview: PreviewView
    lateinit var txt: TextView
    var numeros = ""
    var imageCapture: ImageCapture? = null

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val lay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        preview = PreviewView(this)
        txt = TextView(this).apply { text = "Aponte para o histórico e clique em LER"; textSize = 18f; setPadding(24, 24, 24, 24) }
        val btn = Button(this).apply { text = "LER" }
        lay.addView(preview, LinearLayout.LayoutParams(-1, 0, 1f))
        lay.addView(txt); lay.addView(btn)
        setContentView(lay)
        btn.setOnClickListener { ler() }

        if (checkSelfPermission(android.Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCam()
        } else {
            requestPermissions(arrayOf(android.Manifest.permission.CAMERA), 100)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startCam()
        } else {
            txt.text = "Precisa permitir a câmera"
        }
    }

    fun startCam() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val prev = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
            imageCapture = ImageCapture.Builder().build()
            try {
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, prev, imageCapture)
            } catch (e: Exception) { txt.text = "Erro câmera: " + e.message }
        }, ContextCompat.getMainExecutor(this))
    }

    fun ler() {
        val cap = imageCapture ?: return
        txt.text = "Lendo..."
        cap.takePicture(ContextCompat.getMainExecutor(this), object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val media = image.image ?: return
                val input = InputImage.fromMediaImage(media, image.imageInfo.rotationDegrees)
                val rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                rec.process(input).addOnSuccessListener { visionText ->
                    val lista = extrairNumeros(visionText.text)
                    if (lista.isEmpty()) {
                        txt.text = "Não achei números. Aproxime e tente de novo.\nTexto cru: " + visionText.text.take(200)
                    } else {
                        val ultimos = lista.takeLast(12)
                        val frios = (0..36).filter { !ultimos.contains(it) }.take(5)
                        txt.text = "Últimos: " + ultimos.joinToString(" - ") + "\n\nSugestão (frios): " + frios.joinToString(" - ") + "\n\nLidos: " + lista.joinToString(" ")
                    }
                    image.close()
                }.addOnFailureListener {
                    txt.text = "Erro ao ler: " + it.message
                    image.close()
                }
            }
            override fun onError(e: ImageCaptureException) { txt.text = "Erro foto: " + e.message }
        })
    }

    fun extrairNumeros(texto: String): List<Int> {
        val out = mutableListOf<Int>()
        // Troca | , ; por espaço e pega só dígitos
        val limpo = texto.replace(Regex("[^0-9]"), " ")
        val tokens = limpo.split(Regex("\\s+")).filter { it.isNotEmpty() }
        for (t in tokens) {
            if (t.length <= 2) {
                val n = t.toIntOrNull() ?: continue
                if (n in 0..36) out.add(n)
            } else {
                // Número grudado tipo 3420 -> tenta quebrar de 2 em 2
                var i = 0
                while (i < t.length) {
                    val parte = if (i + 2 <= t.length) t.substring(i, i + 2) else t.substring(i)
                    val n = parte.toIntOrNull()
                    if (n != null && n in 0..36) out.add(n)
                    i += 2
                }
            }
        }
        return out
    }
}
