package com.cyberviz

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import java.nio.ByteBuffer

/**
 * FrameAnalyzer — reçoit chaque frame RGBA de CameraX,
 * applique le mode actif via ImageProcessor, envoie le bitmap résultant à l'overlay.
 *
 * Compense également la rotation native du capteur (image.imageInfo.rotationDegrees)
 * avant l'envoi à l'overlay, puisque l'app n'utilise pas de PreviewView standard
 * (qui ferait normalement cette correction automatiquement).
 */
class FrameAnalyzer(private val overlay: CyberVizOverlayView) : ImageAnalysis.Analyzer {

    // Buffers réutilisés pour éviter les allocations GC
    private var srcPixels: IntArray? = null
    private var dstPixels: IntArray? = null
    private var bmp: Bitmap? = null

    override fun analyze(image: ImageProxy) {
        val w = image.width
        val h = image.height
        val n = w * h

        // Allocation paresseuse / réallocation si taille change
        if (srcPixels == null || srcPixels!!.size != n) {
            srcPixels = IntArray(n)
            dstPixels = IntArray(n)
            bmp?.recycle()
            bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        }

        val src = srcPixels!!
        val dst = dstPixels!!
        val bitmap = bmp!!

        // Conversion YUV/RGBA plane → IntArray ARGB
        val plane = image.planes[0]
        val buffer: ByteBuffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride

        buffer.rewind()
        for (row in 0 until h) {
            for (col in 0 until w) {
                val pos = row * rowStride + col * pixelStride
                val r = buffer.get(pos).toInt() and 0xFF
                val g = buffer.get(pos + 1).toInt() and 0xFF
                val b = buffer.get(pos + 2).toInt() and 0xFF
                // Alpha ignoré (caméra = opaque)
                src[row * w + col] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        // Traitement selon mode actif
        val mode = overlay.currentMode
        val param = overlay.currentParam
        ImageProcessor.process(src, dst, w, h, mode, param)

        bitmap.setPixels(dst, 0, w, 0, 0, w, h)

        // Compensation de la rotation native du capteur (typiquement 90° en
        // mode portrait avec la caméra arrière) avant affichage.
        val rotation = image.imageInfo.rotationDegrees
        val finalBitmap = if (rotation != 0) {
            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
            Bitmap.createBitmap(bitmap, 0, 0, w, h, matrix, true)
        } else {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        }

        // Envoi au thread UI
        overlay.post {
            overlay.updateBitmap(finalBitmap)
        }

        image.close()
    }
}
