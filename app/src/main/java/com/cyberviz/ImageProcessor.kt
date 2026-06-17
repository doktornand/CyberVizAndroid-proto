package com.cyberviz

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.*

/**
 * ImageProcessor — portage Android des 26 modes de traitement de CyberViz (ESP32).
 *
 * Travaille sur des tableaux d'entiers ARGB (format Bitmap.Config.ARGB_8888).
 * Toutes les fonctions pixel-wise sont inlinées manuellement pour limiter
 * les allocations sur le chemin chaud.
 */
object ImageProcessor {

    // ── Tables précalculées ────────────────────────────────────────────────────

    private val gammaTable = Array(256) { IntArray(256) }  // [gamma_idx][luma] — lazy
    private var lastGamma = -1f
    private lateinit var currentGammaLut: IntArray

    private val lutFeu: IntArray  by lazy { buildLutFeu() }
    private val lutGlace: IntArray by lazy { buildLutGlace() }
    private val lutNeon: IntArray  by lazy { buildLutNeon() }
    private val lutJet: IntArray   by lazy { buildLutJet() }  // thermique

    // ── Point d'entrée principal ───────────────────────────────────────────────

    fun process(
        src: IntArray, dst: IntArray,
        width: Int, height: Int,
        mode: ProcessingMode, param: Float
    ) {
        when (mode) {
            ProcessingMode.RAW        -> src.copyInto(dst)
            ProcessingMode.LUMINOSITE -> applyLuminosite(src, dst, width * height, param)
            ProcessingMode.CONTRASTE  -> applyContraste(src, dst, width * height, param)
            ProcessingMode.GAMMA      -> applyGamma(src, dst, width * height, param)
            ProcessingMode.HI_CONTRAST-> applyHiContrast(src, dst, width * height, param)
            ProcessingMode.CONTOURS_P -> applyContoursPlus(src, dst, width, height, param)
            ProcessingMode.CONTOURS   -> applyContours(src, dst, width, height, param)
            ProcessingMode.NEGATIF    -> applyNegatif(src, dst, width * height)
            ProcessingMode.GRIS       -> applyGris(src, dst, width * height)
            ProcessingMode.SEUIL      -> applySeuil(src, dst, width * height, param)
            ProcessingMode.PAL_CHAUD  -> applyPalChaud(src, dst, width * height)
            ProcessingMode.PAL_FROID  -> applyPalFroid(src, dst, width * height)
            ProcessingMode.PAL_FEU    -> applyLut(src, dst, width * height, lutFeu)
            ProcessingMode.PAL_GLACE  -> applyLut(src, dst, width * height, lutGlace)
            ProcessingMode.PAL_NEON   -> applyLut(src, dst, width * height, lutNeon)
            ProcessingMode.DEUTAN     -> applyDeutan(src, dst, width * height)
            ProcessingMode.PROTAN     -> applyProtan(src, dst, width * height)
            ProcessingMode.ZOOM_2X    -> applyZoom(src, dst, width, height, 2)
            ProcessingMode.ZOOM_4X    -> applyZoom(src, dst, width, height, 4)
            ProcessingMode.POSTER     -> applyPoster(src, dst, width * height, param.toInt())
            ProcessingMode.RELIEF     -> applyRelief(src, dst, width, height)
            ProcessingMode.FLOU       -> applyFlou(src, dst, width, height)
            ProcessingMode.NETTETE    -> applyNettete(src, dst, width, height, param)
            ProcessingMode.NUIT       -> applyNuit(src, dst, width * height, param)
            ProcessingMode.CROQUIS    -> applyCroquis(src, dst, width, height, param)
            ProcessingMode.THERMIQUE  -> applyLut(src, dst, width * height, lutJet)
        }
    }

    // ── Utilitaires inline ─────────────────────────────────────────────────────

    private fun clamp(v: Int) = if (v < 0) 0 else if (v > 255) 255 else v
    private fun luma(c: Int) =
        (0.299 * ((c shr 16) and 0xFF) + 0.587 * ((c shr 8) and 0xFF) + 0.114 * (c and 0xFF)).toInt()
    private fun rgb(r: Int, g: Int, b: Int) =
        (0xFF shl 24) or (clamp(r) shl 16) or (clamp(g) shl 8) or clamp(b)

    // ── Implémentations des modes ──────────────────────────────────────────────

    private fun applyLuminosite(src: IntArray, dst: IntArray, n: Int, param: Float) {
        val off = ((param - 50f) * 2.55f).toInt()
        for (i in 0 until n) {
            val c = src[i]
            dst[i] = rgb(((c shr 16) and 0xFF) + off, ((c shr 8) and 0xFF) + off, (c and 0xFF) + off)
        }
    }

    private fun applyContraste(src: IntArray, dst: IntArray, n: Int, param: Float) {
        val f = (param / 50f)  // 0..2
        for (i in 0 until n) {
            val c = src[i]
            val r = clamp(((((c shr 16) and 0xFF) - 128) * f + 128).toInt())
            val g = clamp(((((c shr 8) and 0xFF) - 128) * f + 128).toInt())
            val b = clamp((((c and 0xFF) - 128) * f + 128).toInt())
            dst[i] = rgb(r, g, b)
        }
    }

    private fun applyGamma(src: IntArray, dst: IntArray, n: Int, param: Float) {
        if (param != lastGamma) {
            currentGammaLut = IntArray(256) { i -> clamp((255 * (i / 255.0).pow(1.0 / param)).toInt()) }
            lastGamma = param
        }
        val lut = currentGammaLut
        for (i in 0 until n) {
            val c = src[i]
            dst[i] = rgb(lut[(c shr 16) and 0xFF], lut[(c shr 8) and 0xFF], lut[c and 0xFF])
        }
    }

    private fun applyHiContrast(src: IntArray, dst: IntArray, n: Int, param: Float) {
        val thr = (param * 2.55f).toInt()
        for (i in 0 until n) {
            val l = luma(src[i])
            dst[i] = if (l >= thr) rgb(255, 255, 255) else rgb(0, 0, 0)
        }
    }

    /** Laplacien 3×3 — renforce les bords */
    private fun applyContoursPlus(src: IntArray, dst: IntArray, w: Int, h: Int, param: Float) {
        val force = param.toInt()
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val idx = y * w + x
                val c = src[idx]
                // kernel laplacien simplifié : centre - moyenne 4-voisins
                val r = ((c shr 16) and 0xFF)
                val g = ((c shr 8) and 0xFF)
                val b = (c and 0xFF)
                fun ch(offset: Int, shift: Int) = (src[idx + offset] shr shift) and 0xFF
                val lr = clamp(r + force * (4 * r - ch(-1, 16) - ch(1, 16) - ch(-w, 16) - ch(w, 16)) / 4)
                val lg = clamp(g + force * (4 * g - ch(-1, 8) - ch(1, 8) - ch(-w, 8) - ch(w, 8)) / 4)
                val lb = clamp(b + force * (4 * b - ch(-1, 0) - ch(1, 0) - ch(-w, 0) - ch(w, 0)) / 4)
                dst[idx] = rgb(lr, lg, lb)
            }
        }
        // Bords : copie directe
        for (x in 0 until w) { dst[x] = src[x]; dst[(h - 1) * w + x] = src[(h - 1) * w + x] }
        for (y in 0 until h) { dst[y * w] = src[y * w]; dst[y * w + w - 1] = src[y * w + w - 1] }
    }

    /** Sobel — contours seuls sur fond noir */
    private fun applyContours(src: IntArray, dst: IntArray, w: Int, h: Int, param: Float) {
        val thr = param.toInt()
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val idx = y * w + x
                fun l(off: Int) = luma(src[idx + off])
                val gx = -l(-w - 1) + l(-w + 1) - 2 * l(-1) + 2 * l(1) - l(w - 1) + l(w + 1)
                val gy = l(-w - 1) + 2 * l(-w) + l(-w + 1) - l(w - 1) - 2 * l(w) - l(w + 1)
                val mag = clamp(sqrt((gx * gx + gy * gy).toDouble()).toInt())
                dst[idx] = if (mag > thr) rgb(mag, mag, mag) else rgb(0, 0, 0)
            }
        }
        for (x in 0 until w) { dst[x] = 0xFF000000.toInt(); dst[(h - 1) * w + x] = 0xFF000000.toInt() }
        for (y in 0 until h) { dst[y * w] = 0xFF000000.toInt(); dst[y * w + w - 1] = 0xFF000000.toInt() }
    }

    private fun applyNegatif(src: IntArray, dst: IntArray, n: Int) {
        for (i in 0 until n) {
            val c = src[i]
            dst[i] = (c and 0xFF000000.toInt()) or (c.inv() and 0x00FFFFFF)
        }
    }

    private fun applyGris(src: IntArray, dst: IntArray, n: Int) {
        for (i in 0 until n) {
            val l = luma(src[i])
            dst[i] = rgb(l, l, l)
        }
    }

    private fun applySeuil(src: IntArray, dst: IntArray, n: Int, param: Float) {
        val thr = param.toInt()
        for (i in 0 until n) {
            val v = if (luma(src[i]) >= thr) 255 else 0
            dst[i] = rgb(v, v, v)
        }
    }

    /** PAL CHAUD — accentue rouges/oranges pour deutéranopie */
    private fun applyPalChaud(src: IntArray, dst: IntArray, n: Int) {
        for (i in 0 until n) {
            val c = src[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            dst[i] = rgb(clamp(r + 40), clamp(g - 20), clamp(b - 30))
        }
    }

    /** PAL FROID — accentue bleus/cyans pour protanopie */
    private fun applyPalFroid(src: IntArray, dst: IntArray, n: Int) {
        for (i in 0 until n) {
            val c = src[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            dst[i] = rgb(clamp(r - 30), clamp(g + 10), clamp(b + 40))
        }
    }

    private fun applyLut(src: IntArray, dst: IntArray, n: Int, lut: IntArray) {
        for (i in 0 until n) {
            dst[i] = lut[luma(src[i])]
        }
    }

    /** Compensation deutéranopie (rouge-vert) — matrice de simulation inversée */
    private fun applyDeutan(src: IntArray, dst: IntArray, n: Int) {
        for (i in 0 until n) {
            val c = src[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val nr = clamp((r * 0.625 + g * 0.375).toInt())
            val ng = clamp((r * 0.7 + g * 0.3).toInt())
            val nb = clamp((g * 0.3 + b * 0.7).toInt())
            dst[i] = rgb(nr, ng, nb)
        }
    }

    /** Compensation protanopie (insensibilité rouge) */
    private fun applyProtan(src: IntArray, dst: IntArray, n: Int) {
        for (i in 0 until n) {
            val c = src[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val nr = clamp((r * 0.567 + g * 0.433).toInt())
            val ng = clamp((r * 0.558 + g * 0.442).toInt())
            val nb = clamp((g * 0.242 + b * 0.758).toInt())
            dst[i] = rgb(nr, ng, nb)
        }
    }

    private fun applyZoom(src: IntArray, dst: IntArray, w: Int, h: Int, factor: Int) {
        val cw = w / factor
        val ch = h / factor
        val ox = (w - cw) / 2
        val oy = (h - ch) / 2
        for (dy in 0 until h) {
            for (dx in 0 until w) {
                val sx = ox + (dx * cw) / w
                val sy = oy + (dy * ch) / h
                dst[dy * w + dx] = src[sy * w + sx]
            }
        }
    }

    private fun applyPoster(src: IntArray, dst: IntArray, n: Int, levels: Int) {
        val step = 256 / levels
        for (i in 0 until n) {
            val c = src[i]
            val r = ((c shr 16) and 0xFF) / step * step
            val g = ((c shr 8) and 0xFF) / step * step
            val b = (c and 0xFF) / step * step
            dst[i] = rgb(r, g, b)
        }
    }

    /** Emboss / relief — kernel diagonal */
    private fun applyRelief(src: IntArray, dst: IntArray, w: Int, h: Int) {
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val idx = y * w + x
                val r = clamp(128 + luma(src[idx + w + 1]) - luma(src[idx - w - 1]))
                dst[idx] = rgb(r, r, r)
            }
        }
    }

    /** Flou — moyenne 3×3 */
    private fun applyFlou(src: IntArray, dst: IntArray, w: Int, h: Int) {
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                var r = 0; var g = 0; var b = 0
                for (ky in -1..1) for (kx in -1..1) {
                    val c = src[(y + ky) * w + (x + kx)]
                    r += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; b += c and 0xFF
                }
                dst[y * w + x] = rgb(r / 9, g / 9, b / 9)
            }
        }
    }

    /** Unsharp mask — netteté */
    private fun applyNettete(src: IntArray, dst: IntArray, w: Int, h: Int, param: Float) {
        val amount = param / 10f
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val idx = y * w + x
                val c = src[idx]
                var r = 0; var g = 0; var b = 0
                for (ky in -1..1) for (kx in -1..1) {
                    val n = src[(y + ky) * w + (x + kx)]
                    r += (n shr 16) and 0xFF; g += (n shr 8) and 0xFF; b += n and 0xFF
                }
                val cr = (c shr 16) and 0xFF; val cg = (c shr 8) and 0xFF; val cb = c and 0xFF
                dst[idx] = rgb(
                    clamp(cr + (amount * (cr - r / 9)).toInt()),
                    clamp(cg + (amount * (cg - g / 9)).toInt()),
                    clamp(cb + (amount * (cb - b / 9)).toInt())
                )
            }
        }
    }

    /** Vision nocturne — amplification + teinte verte */
    private fun applyNuit(src: IntArray, dst: IntArray, n: Int, param: Float) {
        val gain = param / 50f
        for (i in 0 until n) {
            val l = clamp((luma(src[i]) * gain).toInt())
            dst[i] = rgb(0, clamp((l * 1.2).toInt()), 0)
        }
    }

    /** Croquis — Sobel inversé (crayon sur blanc) */
    private fun applyCroquis(src: IntArray, dst: IntArray, w: Int, h: Int, param: Float) {
        val thr = param.toInt()
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val idx = y * w + x
                fun l(off: Int) = luma(src[idx + off])
                val gx = -l(-w - 1) + l(-w + 1) - 2 * l(-1) + 2 * l(1) - l(w - 1) + l(w + 1)
                val gy = l(-w - 1) + 2 * l(-w) + l(-w + 1) - l(w - 1) - 2 * l(w) - l(w + 1)
                val mag = clamp(sqrt((gx * gx + gy * gy).toDouble()).toInt())
                val v = if (mag > thr) 0 else 255
                dst[idx] = rgb(v, v, v)
            }
        }
        for (x in 0 until w) { dst[x] = rgb(255,255,255); dst[(h-1)*w+x] = rgb(255,255,255) }
        for (y in 0 until h) { dst[y*w] = rgb(255,255,255); dst[y*w+w-1] = rgb(255,255,255) }
    }

    // ── Construction des LUT ───────────────────────────────────────────────────

    private fun buildLutFeu() = IntArray(256) { i ->
        when {
            i < 85  -> rgb(i * 3, 0, 0)
            i < 170 -> rgb(255, (i - 85) * 3, 0)
            else    -> rgb(255, 255, (i - 170) * 3)
        }
    }

    private fun buildLutGlace() = IntArray(256) { i ->
        when {
            i < 85  -> rgb(0, 0, i * 3)
            i < 170 -> rgb(0, (i - 85) * 3, 255)
            else    -> rgb((i - 170) * 3, 255, 255)
        }
    }

    private fun buildLutNeon() = IntArray(256) { i ->
        rgb(0, clamp(i * 2), 0)
    }

    /** MATLAB "jet" colormap */
    private fun buildLutJet() = IntArray(256) { i ->
        val x = i / 255.0
        val r = clamp((1.5 - abs(4.0 * x - 3.0)).coerceIn(0.0, 1.0).times(255).toInt())
        val g = clamp((1.5 - abs(4.0 * x - 2.0)).coerceIn(0.0, 1.0).times(255).toInt())
        val b = clamp((1.5 - abs(4.0 * x - 1.0)).coerceIn(0.0, 1.0).times(255).toInt())
        rgb(r, g, b)
    }
}
