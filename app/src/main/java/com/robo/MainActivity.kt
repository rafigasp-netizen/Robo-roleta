package com.robo.roleta

import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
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

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val lay = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        preview = PreviewView(this)
        txt = TextView(this).apply { text = "Aponte para a roleta" }
        val btn = Button(this).apply { text = "LER" }
        lay.addView(preview, LinearLayout.LayoutParams(-1, 0, 1f))
        lay.addView(txt); lay.addView(btn)
        setContentView(lay)
        btn.setOnClickListener { ler() }

        if (checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            startCam()
        } else {
            requestPermissions(arrayOf(android.Manifest.permission.CAMERA), 100)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.isNotEmpty() && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            startCam()
        } else {
            txt.text = "Precisa permitir a câmera para funcionar"
        }
    }

    fun startCam() {
        val fut = ProcessCameraProvider.getInstance(this)
        fut.addListener({
            val p = fut.get()
            val pv = Preview.Builder().build()
            pv.setSurfaceProvider(preview.surfaceProvider)
            val an = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            an.setAnalyzer(Executors.newSingleThreadExecutor()) { process(it) }
            try {
                p.unbindAll()
                p.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, pv, an)
            } catch (e: Exception) {
                txt.text = "Erro cam: ${e.message}"
            }
        }, ContextCompat.getMainExecutor(this))
    }

    fun process(im: ImageProxy) {
        @androidx.camera.core.ExperimentalGetImage val img = im.image
        if (img == null) { im.close(); return }
        val inp = InputImage.fromMediaImage(img, im.imageInfo.rotationDegrees)
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(inp)
            .addOnSuccessListener { v ->
                txt.text = v.text
                val nums = Regex("\\d+").findAll(v.text).map { it.value }.toList()
                if (nums.isNotEmpty()) numeros = nums.joinToString(",")
            }
            .addOnCompleteListener { im.close() }
    }

    fun ler() {
        txt.text = "Numeros: $numeros"
    }
}
