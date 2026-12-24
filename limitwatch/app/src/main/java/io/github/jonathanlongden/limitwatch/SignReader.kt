package io.github.jonathanlongden.limitwatch

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Log
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import io.github.jonathanlongden.limitwatch.core.SignConfirm
import io.github.jonathanlongden.limitwatch.core.SignLogic
import java.util.concurrent.Executors

/**
 * Reads speed limit signs through the rear camera, entirely on the phone: nothing is saved or
 * sent anywhere. About three looks a second; a number only counts when it has a red ring round it
 * and it reads the same twice.
 */
class SignReader(private val context: Context, private val onSign: (Int) -> Unit) {
    private val exec = Executors.newSingleThreadExecutor()
    private val recogniser = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val confirm = SignConfirm()
    private var provider: ProcessCameraProvider? = null
    private var lastLook = 0L
    @Volatile private var stopped = false

    fun start(owner: LifecycleOwner) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (stopped) return@addListener
            runCatching {
                val p = future.get(); provider = p
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(
                        ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build())
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                analysis.setAnalyzer(exec, ::look)
                p.unbindAll()
                p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, analysis)
                Log.i(TAG, "camera sign reading on")
            }.onFailure { Log.w(TAG, "camera not available", it) }
        }, ContextCompat.getMainExecutor(context))
    }

    fun stop() {
        stopped = true
        runCatching { provider?.unbindAll() }
        exec.shutdown()
        runCatching { recogniser.close() }
    }

    private fun look(image: ImageProxy) {
        image.use {
            val now = System.currentTimeMillis()
            if (now - lastLook < 330) return
            lastLook = now
            val bmp = runCatching { upright(it.toBitmap(), it.imageInfo.rotationDegrees) }.getOrNull() ?: return
            for ((limit, _) in read(bmp)) {
                confirm.add(limit, now)?.let { v -> ContextCompat.getMainExecutor(context).execute { onSign(v) } }
            }
        }
    }

    /** Every speed limit sign found in one picture: (limit, how red the ring is). */
    fun read(bmp: Bitmap): List<Pair<Int, Double>> {
        val result = runCatching { Tasks.await(recogniser.process(InputImage.fromBitmap(bmp, 0))) }.getOrNull() ?: return emptyList()
        val w = bmp.width; val h = bmp.height
        val px by lazy { IntArray(w * h).also { bmp.getPixels(it, 0, w, 0, 0, w, h) } }
        val out = ArrayList<Pair<Int, Double>>()
        for (block in result.textBlocks) for (line in block.lines) for (el in line.elements) {
            val v = SignLogic.parse(el.text) ?: continue
            val box = el.boundingBox ?: continue
            if (box.height() < 10) continue
            val score = SignLogic.ringScore(px, w, h, box.left, box.top, box.right, box.bottom)
            if (score >= SignLogic.RING_NEEDED) out += v to score
        }
        return out
    }

    private fun upright(b: Bitmap, deg: Int): Bitmap =
        if (deg == 0) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(deg.toFloat()) }, true)

    companion object { const val TAG = "LimitWatchSign" }
}
