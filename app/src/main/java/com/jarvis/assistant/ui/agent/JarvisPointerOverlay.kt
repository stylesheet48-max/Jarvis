package com.jarvis.assistant.ui.agent

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.roundToInt

/**
 * Non-touchable visual pointer, ink annotation, caption bubble, and end-pill overlay
 * adapted from Joyride's SkydiveOverlays / SkydivePointer / SkydiveInk.
 * Uses TYPE_ACCESSIBILITY_OVERLAY + FLAG_NOT_TOUCHABLE so it never intercepts user touches
 * and works even without SYSTEM_ALERT_WINDOW permission.
 */
class JarvisPointerOverlay(private val service: AccessibilityService) : AutoCloseable {
    private val main = Handler(Looper.getMainLooper())
    private val wm = service.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
    private val density = service.resources.displayMetrics.density
    private var attached = false
    private var endPill: TextView? = null

    private fun dp(v: Int): Int = (v * density).roundToInt()

    private fun currentTopInset(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            wm?.maximumWindowMetrics?.windowInsets?.getInsetsIgnoringVisibility(
                WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()
            )?.top ?: dp(24)
        } else {
            dp(24)
        }

    private val inkView = InkCanvasView(service)
    private val pointerView = PointerDotView(service)
    private val captionView = TextView(service).apply {
        visibility = View.GONE
        textSize = 13.5f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(Color.WHITE)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        background = GradientDrawable().apply {
            setColor(0xE614151E.toInt())
            cornerRadius = dp(18).toFloat()
            setStroke(maxOf(1, dp(1)), 0x55FFFFFF)
        }
        elevation = dp(6).toFloat()
    }

    private val layer = FrameLayout(service).apply {
        clipChildren = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(inkView, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        addView(pointerView, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        addView(
            captionView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply {
                setMargins(dp(16), currentTopInset() + dp(10), dp(16), dp(24))
            }
        )
    }

    private val hideCaptionRunnable = Runnable {
        captionView.animate().alpha(0f).setDuration(180L).withEndAction {
            captionView.visibility = View.GONE
            captionView.alpha = 1f
        }.start()
    }

    private val hidePointerRunnable = Runnable {
        pointerView.fadeOut()
    }

    private fun overlayParams(width: Int, height: Int, keepScreenOn: Boolean = false): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (keepScreenOn) flags = flags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        return WindowManager.LayoutParams(
            width,
            height,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                setFitInsetsTypes(0)
            }
        }
    }

    private fun ensureAttached(): Boolean {
        if (attached) return true
        val manager = wm ?: return false
        return try {
            manager.addView(layer, overlayParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT))
            attached = true
            true
        } catch (e: Exception) {
            Log.w(TAG, "Could not attach accessibility overlay: ${e.message}")
            attached = false
            false
        }
    }

    /** Moves the visual pointer and fires a pulse ring immediately without blocking gestures. */
    fun showPointer(x: Float, y: Float, press: Boolean = true) {
        main.post {
            if (!ensureAttached()) return@post
            pointerView.pointTo(x, y, press)
            main.removeCallbacks(hidePointerRunnable)
            main.postDelayed(hidePointerRunnable, POINTER_IDLE_HIDE_MS)
        }
    }

    /** Draws a temporary highlight rectangle over a UI element being targeted or explained. */
    fun drawHighlight(rect: Rect, color: Int = 0xFF00C0E8.toInt(), durationMs: Long = 2_500L) {
        main.post {
            if (!ensureAttached()) return@post
            inkView.addHighlight(rect, color, durationMs)
        }
    }

    /** Draws a temporary stroke path (e.g., arrow or circle) on screen. */
    fun drawStroke(points: FloatArray, color: Int = 0xFF0088FF.toInt(), widthDp: Float = 4f, durationMs: Long = 2_500L) {
        if (points.size < 4 || points.size % 2 != 0) return
        main.post {
            if (!ensureAttached()) return@post
            inkView.addStroke(points, color, widthDp * density, durationMs)
        }
    }

    /** Shows an auto-expiring floating caption bubble near the top of the screen. */
    fun showCaption(text: String, durationMs: Long = 4_500L) {
        if (text.isBlank()) return
        main.post {
            if (!ensureAttached()) return@post
            main.removeCallbacks(hideCaptionRunnable)
            val lp = captionView.layoutParams as? FrameLayout.LayoutParams
            lp?.topMargin = currentTopInset() + dp(10)
            captionView.text = text.take(220)
            captionView.alpha = 1f
            captionView.visibility = View.VISIBLE
            main.postDelayed(hideCaptionRunnable, durationMs.coerceIn(1_000L, 10_000L))
        }
    }

    /** Clears all ink marks, captions, and pointer immediately (e.g., on window change). */
    fun clearAnnotations() {
        main.post {
            main.removeCallbacks(hideCaptionRunnable)
            captionView.visibility = View.GONE
            inkView.clear()
        }
    }

    /** Shows a brief non-interactive end/timeout pill after stopping a session. */
    fun showEndPill(message: String, durationMs: Long = 4_000L) {
        main.post {
            val manager = wm ?: return@post
            dismissEndPill()
            val pill = TextView(service).apply {
                text = message
                textSize = 13.5f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Color.WHITE)
                setPadding(dp(18), dp(9), dp(18), dp(9))
                background = GradientDrawable().apply {
                    setColor(0xF0101014.toInt())
                    cornerRadius = dp(24).toFloat()
                    setStroke(maxOf(1, dp(1)), 0x55FFFFFF)
                }
                gravity = Gravity.CENTER
            }
            val p = overlayParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = currentTopInset() + dp(8)
            }
            try {
                manager.addView(pill, p)
                endPill = pill
                main.postDelayed({ dismissEndPill() }, durationMs)
            } catch (e: Exception) {
                Log.w(TAG, "Could not show end pill: ${e.message}")
            }
        }
    }

    private fun dismissEndPill() {
        val pill = endPill ?: return
        endPill = null
        try {
            if (pill.parent != null) wm?.removeViewImmediate(pill)
        } catch (_: Exception) {}
    }

    override fun close() {
        main.post {
            main.removeCallbacks(hideCaptionRunnable)
            main.removeCallbacks(hidePointerRunnable)
            inkView.clear()
            dismissEndPill()
            if (attached) {
                try {
                    if (layer.parent != null) wm?.removeViewImmediate(layer)
                } catch (_: Exception) {}
                attached = false
            }
        }
    }

    private inner class PointerDotView(context: Context) : View(context) {
        private var px = -1f
        private var py = -1f
        private var pulseRadius = 0f
        private var pulseAlpha = 0f
        private var visibleAlpha = 0f
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xFFFFFFFF.toInt() }
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f * density; color = 0xFF00C0E8.toInt() }
        private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f * density; color = 0xFF161522.toInt() }

        fun pointTo(x: Float, y: Float, press: Boolean) {
            px = x
            py = y
            visibleAlpha = 1f
            if (press) {
                pulseRadius = 6f * density
                pulseAlpha = 1f
                animatePulse()
            } else {
                invalidate()
            }
        }

        private val pulseStep = Runnable { animatePulse() }

        private fun animatePulse() {
            if (!isAttachedToWindow || pulseAlpha <= 0.02f) {
                pulseAlpha = 0f
                invalidate()
                return
            }
            pulseRadius += 4.5f * density
            pulseAlpha -= 0.12f
            invalidate()
            postOnAnimation(pulseStep)
        }

        fun fadeOut() {
            removeCallbacks(pulseStep)
            visibleAlpha = 0f
            pulseAlpha = 0f
            invalidate()
        }

        override fun onDetachedFromWindow() {
            removeCallbacks(pulseStep)
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            if (px < 0f || py < 0f || visibleAlpha <= 0f) return
            if (pulseAlpha > 0f) {
                ringPaint.alpha = (pulseAlpha * 255).toInt().coerceIn(0, 255)
                canvas.drawCircle(px, py, pulseRadius, ringPaint)
            }
            val dotR = 7f * density
            outlinePaint.alpha = (visibleAlpha * 220).toInt()
            fillPaint.alpha = (visibleAlpha * 240).toInt()
            canvas.drawCircle(px, py, dotR, fillPaint)
            canvas.drawCircle(px, py, dotR, outlinePaint)
        }
    }

    private inner class InkCanvasView(context: Context) : View(context) {
        private data class Mark(val draw: (Canvas) -> Unit, val expiresAt: Long)
        private val marks = ArrayDeque<Mark>()
        private val pruneRunnable = Runnable { pruneExpired() }

        fun addHighlight(rect: Rect, color: Int, durationMs: Long) {
            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 3f * density
                this.color = color
            }
            val rim = Paint(stroke).apply {
                strokeWidth = 5f * density
                this.color = 0xAAFFFFFF.toInt()
            }
            val r = Rect(rect)
            val corner = 10f * density
            addMark(durationMs) { c ->
                c.drawRoundRect(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat(), corner, corner, rim)
                c.drawRoundRect(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat(), corner, corner, stroke)
            }
        }

        fun addStroke(points: FloatArray, color: Int, thickness: Float, durationMs: Long) {
            val path = Path().apply {
                moveTo(points[0], points[1])
                var i = 2
                while (i + 1 < points.size) {
                    lineTo(points[i], points[i + 1])
                    i += 2
                }
            }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                strokeWidth = thickness
                this.color = color
            }
            addMark(durationMs) { c -> c.drawPath(path, paint) }
        }

        private fun addMark(durationMs: Long, draw: (Canvas) -> Unit) {
            pruneExpired()
            while (marks.size >= 32) marks.removeFirst()
            marks.addLast(Mark(draw, android.os.SystemClock.uptimeMillis() + durationMs))
            removeCallbacks(pruneRunnable)
            postDelayed(pruneRunnable, durationMs.coerceAtLeast(100L))
            invalidate()
        }

        private fun pruneExpired() {
            val now = android.os.SystemClock.uptimeMillis()
            val removed = marks.removeAll { it.expiresAt <= now }
            if (removed) invalidate()
            val next = marks.minOfOrNull { it.expiresAt }
            removeCallbacks(pruneRunnable)
            if (next != null) postDelayed(pruneRunnable, (next - now).coerceAtLeast(50L))
        }

        fun clear() {
            removeCallbacks(pruneRunnable)
            if (marks.isNotEmpty()) {
                marks.clear()
                invalidate()
            }
        }

        override fun onDraw(canvas: Canvas) {
            for (m in marks) m.draw(canvas)
        }
    }

    companion object {
        private const val TAG = "JarvisPointerOverlay"
        private const val POINTER_IDLE_HIDE_MS = 3_500L
    }
}
