package com.jarvis.assistant.automation.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Single-pointer held-drag state machine adapted from Joyride's SkydiveGesture.
 * Guarantees that continuous drags never stick down, never replay a failed release as a new tap,
 * and cancel immediately on user touch or window change.
 */
class JarvisGestureController(
    private val service: AccessibilityService,
    private val holdLimitMs: Long = 10_000L
) {
    private val main = Handler(Looper.getMainLooper())
    private var held: Touch? = null
    private var lastGestureId = 0L

    private inner class Touch(val id: Long, var x: Float, var y: Float) {
        var stroke = StrokeDescription(pointPath(x, y), 0, 16, true)
        var pending = false
        var cancelled = false
        val expiry = Runnable { if (held === this) cancel(id) }

        fun send(done: (Boolean) -> Unit) {
            pending = true
            dispatch(stroke) { ok ->
                pending = false
                if (!ok) clear()
                if (cancelled && ok) release {}
                done(ok && !cancelled)
            }
        }

        fun clear() {
            main.removeCallbacks(expiry)
            if (held === this) held = null
        }

        fun release(done: (Boolean) -> Unit) {
            clear()
            // Only continue the original pointer; never retry a failed release as a new tap.
            dispatch(stroke.continueStroke(pointPath(x, y), 0, 1, false), done)
        }
    }

    private fun pointPath(x: Float, y: Float) = Path().apply { moveTo(x, y) }

    fun pointerDown(gestureId: Long, x: Float, y: Float, done: (Boolean) -> Unit) {
        main.post {
            if (held != null || gestureId <= lastGestureId) {
                done(false)
                return@post
            }
            lastGestureId = gestureId
            val touch = Touch(gestureId, x, y)
            held = touch
            main.postDelayed(touch.expiry, holdLimitMs)
            touch.send(done)
        }
    }

    fun pointerMove(gestureId: Long, x: Float, y: Float, durationMs: Long = 32L, done: (Boolean) -> Unit) {
        main.post {
            val touch = held
            if (touch == null || touch.pending || touch.cancelled || touch.id != gestureId) {
                done(false)
                return@post
            }
            // Android rejects zero-length continuations.
            if (touch.x == x && touch.y == y) {
                done(true)
                return@post
            }
            val movePath = pointPath(touch.x, touch.y).apply { lineTo(x, y) }
            touch.stroke = touch.stroke.continueStroke(movePath, 0, durationMs.coerceAtLeast(16L), true)
            touch.x = x
            touch.y = y
            touch.send(done)
        }
    }

    fun pointerUp(gestureId: Long, done: (Boolean) -> Unit) {
        main.post {
            val touch = held
            if (touch == null || touch.pending || touch.cancelled || touch.id != gestureId) {
                done(false)
                return@post
            }
            touch.release(done)
        }
    }

    fun cancel(gestureId: Long? = null) {
        main.post {
            if (gestureId != null) {
                if (gestureId < lastGestureId) return@post
                lastGestureId = gestureId
            }
            val touch = held ?: return@post
            if (touch.cancelled) return@post
            touch.cancelled = true
            main.removeCallbacks(touch.expiry)
            if (!touch.pending) touch.release {}
        }
    }

    private fun dispatch(stroke: StrokeDescription, done: (Boolean) -> Unit) {
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val accepted = try {
            service.dispatchGesture(
                gesture,
                object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(description: GestureDescription?) = done(true)
                    override fun onCancelled(description: GestureDescription?) = done(false)
                },
                main
            )
        } catch (e: RuntimeException) {
            Log.w(TAG, "Gesture dispatch failed: ${e.message}")
            false
        }
        if (!accepted) done(false)
    }

    companion object {
        private const val TAG = "JarvisGestureCtrl"
    }
}
