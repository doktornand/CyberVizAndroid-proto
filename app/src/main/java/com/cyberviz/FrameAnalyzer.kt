package com.cyberviz

import android.graphics.Bitmap
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import java.nio.ByteBuffer

/**
 * FrameAnalyzer — reçoit chaque frame RGBA de CameraX,
 * applique le mode actif via ImageProcessor, envoie le bitmap résultant à l'overlay.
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

        // Envoi au thread UI
        overlay.post {
            overlay.updateBitmap(bitmap.copy(Bitmap.Config.ARGB_8888, false))
        }

        image.close()
    }
}
