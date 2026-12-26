package com.robo
import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
  lateinit var txt: TextView
  lateinit var preview: PreviewView
  override fun onCreate(s: Bundle?) {
    super.onCreate(s)
    val lay = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    preview = PreviewView(this)
    txt = TextView(this).apply { text = "Aponte para a roleta"; textSize = 24f }
    val btn = Button(this).apply { text = "LER NÚMERO" }
    lay.addView(preview, LinearLayout.LayoutParams(-1, 0, 1f))
    lay.addView(txt); lay.addView(btn)
    setContentView(lay)
    btn.setOnClickListener { ler() }
    startCam()
  }
  fun startCam() {
    val fut = ProcessCameraProvider.getInstance(this)
    fut.addListener({
      val p = fut.get()
      val prev = Preview.Builder().build().apply { setSurfaceProvider(preview.surfaceProvider) }
      p.unbindAll(); p.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, prev)
    }, ContextCompat.getMainExecutor(this))
  }
  fun ler() {
    val bmp = preview.bitmap ?: return
    val img = InputImage.fromBitmap(bmp, 0)
    TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(img)
      .addOnSuccessListener { v ->
        val t = v.text
        val num = Regex("\\d+").findAll(t).map{it.value}.lastOrNull() ?: "Não achou"
        txt.text = "Texto: $t\nNÚMERO: $num"
      }
  }
}
