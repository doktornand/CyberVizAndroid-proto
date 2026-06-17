package com.cyberviz

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/**
 * CyberVizOverlayView — Vue unique de l'application.
 *
 * Affiche le bitmap traité plein écran.
 * HUD semi-transparent en bas : nom du mode, index, paramètre.
 *
 * Gestes :
 *  • Swipe gauche/droite → mode suivant / précédent
 *  • Swipe haut/bas (mode param) → paramètre + / -
 *  • Double-tap → bascule mode paramètre
 *  • Long press → affiche aide rapide
 */
class CyberVizOverlayView @JvmOverloads constructor(
    ctx: Context, attrs: AttributeSet? = null
) : View(ctx, attrs) {

    // ── État ───────────────────────────────────────────────────────────────────
    private val modes = ProcessingMode.values()
    private var modeIndex = 0
    var currentMode: ProcessingMode = modes[0]
        private set
    var currentParam: Float = modes[0].paramDefault
        private set
    private var paramMode = false

    private var frameBitmap: Bitmap? = null
    private val bmpLock = Any()

    // ── Peintures ──────────────────────────────────────────────────────────────
    private val hudBgPaint = Paint().apply {
        color = Color.argb(180, 0, 0, 0)
        style = Paint.Style.FILL
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.CYAN
        textSize = 42f
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.LEFT
    }
    private val paramPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.YELLOW
        textSize = 34f
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.RIGHT
    }
    private val indexPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.GRAY
        textSize = 28f
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.CENTER
    }
    private val bmpPaint = Paint().apply { isFilterBitmap = true }

    // ── Rect de dessin ────────────────────────────────────────────────────────
    private val srcRect = Rect()
    private val dstRect = RectF()
    private val hudRect = RectF()

    // ── Gestes ────────────────────────────────────────────────────────────────
    private val gestureDetector = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {

        private val SWIPE_THRESHOLD = 100
        private val SWIPE_VEL_THRESHOLD = 100

        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (modes[modeIndex].hasParam()) {
                paramMode = !paramMode
                invalidate()
            }
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (e1 == null) return false
            val dx = e2.x - e1.x
            val dy = e2.y - e1.y
            if (!paramMode) {
                // Swipe horizontal → changement de mode
                if (abs(dx) > abs(dy) && abs(dx) > SWIPE_THRESHOLD && abs(vx) > SWIPE_VEL_THRESHOLD) {
                    if (dx < 0) nextMode() else prevMode()
                    return true
                }
            } else {
                // Swipe vertical → ajustement paramètre
                if (abs(dy) > abs(dx) && abs(dy) > SWIPE_THRESHOLD && abs(vy) > SWIPE_VEL_THRESHOLD) {
                    adjustParam(if (dy < 0) +1 else -1)
                    return true
                }
            }
            return false
        }

        override fun onLongPress(e: MotionEvent) {
            showHelp()
        }
    })

    // ── API publique ───────────────────────────────────────────────────────────

    fun updateBitmap(bmp: Bitmap) {
        synchronized(bmpLock) { frameBitmap = bmp }
        invalidate()
    }

    // ── Navigation ────────────────────────────────────────────────────────────

    private fun nextMode() {
        modeIndex = (modeIndex + 1) % modes.size
        applyMode()
    }

    private fun prevMode() {
        modeIndex = (modeIndex - 1 + modes.size) % modes.size
        applyMode()
    }

    private fun applyMode() {
        currentMode = modes[modeIndex]
        currentParam = currentMode.paramDefault
        paramMode = false
        invalidate()
    }

    private fun adjustParam(dir: Int) {
        val m = currentMode
        if (!m.hasParam()) return
        currentParam = (currentParam + dir * m.paramStep).coerceIn(m.paramMin, m.paramMax)
        invalidate()
    }

    // ── Dessin ────────────────────────────────────────────────────────────────

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()

        // Image plein écran
        val bmp = synchronized(bmpLock) { frameBitmap }
        if (bmp != null && !bmp.isRecycled) {
            srcRect.set(0, 0, bmp.width, bmp.height)
            dstRect.set(0f, 0f, w, h)
            canvas.drawBitmap(bmp, srcRect, dstRect, bmpPaint)
        } else {
            canvas.drawColor(Color.BLACK)
        }

        // HUD en bas
        val hudH = 90f
        hudRect.set(0f, h - hudH, w, h)
        canvas.drawRect(hudRect, hudBgPaint)

        val baseline = h - 20f

        // Nom du mode (gauche, cyan)
        canvas.drawText(currentMode.displayName, 20f, baseline, titlePaint)

        // Index (centre, gris)
        canvas.drawText("${modeIndex + 1}/${modes.size}", w / 2f, baseline, indexPaint)

        // Paramètre (droite, jaune si mode param / blanc sinon)
        if (currentMode.hasParam()) {
            paramPaint.color = if (paramMode) Color.YELLOW else Color.WHITE
            val paramStr = if (currentMode.paramStep < 1f)
                "${"%.1f".format(currentParam)} ${currentMode.paramLabel}"
            else
                "${currentParam.toInt()} ${currentMode.paramLabel}"
            canvas.drawText(paramStr, w - 20f, baseline, paramPaint)
        }

        // Indicateur mode paramètre
        if (paramMode) {
            val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.YELLOW; textSize = 28f; typeface = Typeface.MONOSPACE; textAlign = Paint.Align.CENTER
            }
            canvas.drawText("▲ swipe ▼", w / 2f, h - hudH - 10f, arrowPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        gestureDetector.onTouchEvent(event)
        return true
    }

    // ── Aide contextuelle ─────────────────────────────────────────────────────
    private fun showHelp() {
        // Toast affiché depuis le contexte
        android.widget.Toast.makeText(
            context,
            "← → Changer de mode\n" +
            "Double-tap : régler le paramètre\n" +
            "↑ ↓ Ajuster (en mode param)",
            android.widget.Toast.LENGTH_LONG
        ).show()
    }
}
