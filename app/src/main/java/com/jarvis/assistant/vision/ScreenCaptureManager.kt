package com.jarvis.assistant.vision

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import android.util.DisplayMetrics
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Manages background screen capture via Android's MediaProjection API.
 * Streams real-time downscaled JPEG frames to Gemini Live WebSocket
 * and supports on-demand high-resolution screen verification snapshots.
 */
class ScreenCaptureManager private constructor() {

    companion object {
        private const val TAG = "ScreenCaptureManager"

        @Volatile
        private var instance: ScreenCaptureManager? = null

        fun getInstance(): ScreenCaptureManager {
            return instance ?: synchronized(this) {
                instance ?: ScreenCaptureManager().also { instance = it }
            }
        }
    }

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var backgroundThread: HandlerThread? = null
    private var backgroundHandler: Handler? = null

    private var projectionCallback: MediaProjection.Callback? = null

    private val _isSharing = MutableStateFlow(false)
    val isSharing: StateFlow<Boolean> = _isSharing.asStateFlow()
    private val _hasReceivedFrame = MutableStateFlow(false)
    val hasReceivedFrame: StateFlow<Boolean> = _hasReceivedFrame.asStateFlow()

    private var onFrameCallback: ((ByteArray) -> Unit)? = null
    var onPriorityFrameCallback: ((ByteArray, Long) -> Unit)? = null
    var onStoppedListener: (() -> Unit)? = null
    private var lastFrameTime = 0L
    @Volatile
    private var lastBitmapTime = 0L
    @Volatile
    private var targetCaptureFps: Int = 15
    @Volatile
    private var minCaptureIntervalMs: Long = 66L // ~15 FPS local capture (supports up to 30 FPS = 33ms)
    @Volatile
    private var minFrameIntervalMs: Long = 950L // Safe periodic upload interval for Gemini Live Bidi WebSocket
    @Volatile
    private var minPriorityIntervalMs: Long = 150L // Fast burst cap on real screen changes
    private var framesSent = 0
    private var capturedCountInWindow = 0
    private var fpsWindowStartMs = 0L

    private val _measuredCaptureFps = MutableStateFlow(0f)
    val measuredCaptureFps: StateFlow<Float> = _measuredCaptureFps.asStateFlow()

    @Volatile
    var lastFrameEpoch: Long = 0L
        private set

    @Volatile
    private var lastFrameWidth: Int = 0
    @Volatile
    private var lastFrameHeight: Int = 0

    @Volatile
    private var lastFrameSignature: LongArray? = null
    private var reusableRowBuffer: ByteArray? = null
    private var reusableDestBuffer: ByteBuffer? = null
    private var reusableBitmapA: Bitmap? = null
    private var reusableBitmapB: Bitmap? = null
    private var useBitmapA = true
    private val jpegStream = ByteArrayOutputStream(64 * 1024)

    @Volatile
    private var latestBitmap: Bitmap? = null
    private val bitmapLock = Any()

    fun setTargetCaptureFps(fps: Int) {
        val clamped = fps.coerceIn(1, 30)
        targetCaptureFps = clamped
        minCaptureIntervalMs = (1000L / clamped).coerceAtLeast(33L)
        Log.i(TAG, "Target local screen capture rate set to $clamped FPS (${minCaptureIntervalMs}ms interval)")
    }

    fun getTargetCaptureFps(): Int = targetCaptureFps

    fun isScreenShareActive(): Boolean = _isSharing.value

    fun hasRecentFrame(maxAgeMs: Long = 2_000L): Boolean =
        _isSharing.value && _hasReceivedFrame.value &&
            lastBitmapTime > 0L && System.currentTimeMillis() - lastBitmapTime <= maxAgeMs

    fun matchesCurrentOrientation(screenWidth: Int, screenHeight: Int): Boolean {
        if (screenWidth <= 0 || screenHeight <= 0) return true
        val frameW = lastFrameWidth
        val frameH = lastFrameHeight
        if (frameW <= 0 || frameH <= 0) return true
        if (frameW == frameH || screenWidth == screenHeight) return true
        return (frameW > frameH) == (screenWidth > screenHeight)
    }

    @SuppressLint("WrongConstant")
    fun startCapture(
        projection: MediaProjection,
        metrics: DisplayMetrics,
        frameListener: ((ByteArray) -> Unit)? = null
    ): Boolean {
        if (_isSharing.value) {
            Log.w(TAG, "Screen capture is already active")
            return false
        }

        this.mediaProjection = projection
        this.onFrameCallback = frameListener
        this.framesSent = 0

        val originalWidth = metrics.widthPixels
        val originalHeight = metrics.heightPixels
        val density = metrics.densityDpi

        // Target 768px max dimension (Google's official specification for Gemini Multimodal Live API)
        val maxDimension = 768f
        val scale = (maxDimension / maxOf(originalWidth, originalHeight)).coerceAtMost(1.0f)
        val captureWidth = (originalWidth * scale).toInt() and 1.inv() // must be even
        val captureHeight = (originalHeight * scale).toInt() and 1.inv()

        Log.i(TAG, "Starting screen capture: ${captureWidth}x${captureHeight} (orig: ${originalWidth}x${originalHeight}) at density $density")

        val bgThread = HandlerThread("JarvisScreenCaptureThread").apply { start() }
        backgroundThread = bgThread
        backgroundHandler = Handler(bgThread.looper)

        // Mandatory on Android 14+ (API 34/35): Must register callback before createVirtualDisplay
        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                Log.i(TAG, "MediaProjection stopped by system")
                stopCapture()
                onStoppedListener?.invoke()
            }
        }
        this.projectionCallback = callback
        return try {
            projection.registerCallback(callback, backgroundHandler)

            imageReader = ImageReader.newInstance(
                captureWidth,
                captureHeight,
                PixelFormat.RGBA_8888,
                2
            )

            imageReader?.setOnImageAvailableListener({ reader ->
                handleImageAvailable(reader, captureWidth, captureHeight)
            }, backgroundHandler)

            virtualDisplay = projection.createVirtualDisplay(
                "JarvisScreenMirror",
                captureWidth,
                captureHeight,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader?.surface,
                object : VirtualDisplay.Callback() {
                    override fun onPaused() {
                        Log.d(TAG, "VirtualDisplay paused")
                    }
                    override fun onResumed() {
                        Log.d(TAG, "VirtualDisplay resumed")
                    }
                    override fun onStopped() {
                        Log.d(TAG, "VirtualDisplay stopped")
                    }
                },
                backgroundHandler
            ) ?: throw IllegalStateException("Android did not create a screen capture display")

            _hasReceivedFrame.value = false
            _isSharing.value = true
            Log.i(TAG, "Screen capture display started; waiting for first frame")
            true
        } catch (e: Exception) {
            Log.e(TAG, "Could not start screen capture: ${e.message}", e)
            stopCapture()
            false
        }
    }

    private fun handleImageAvailable(reader: ImageReader, width: Int, height: Int) {
        val now = android.os.SystemClock.elapsedRealtime()
        // High-speed local capture (default 15 FPS / 66ms, configurable up to 30 FPS / 33ms)
        if (now - lastBitmapTime < minCaptureIntervalMs && latestBitmap != null) {
            val img = reader.acquireLatestImage()
            img?.close()
            return
        }

        var image: Image? = null
        try {
            image = reader.acquireLatestImage() ?: return
            val planes = image.planes
            if (planes.isEmpty()) return

            val buffer: ByteBuffer = planes[0].buffer
            val pixelStride = planes[0].pixelStride
            val rowStride = planes[0].rowStride
            val rowPadding = rowStride - pixelStride * width

            // Double-buffered bitmap reuse eliminates per-frame ARGB_8888 GC churn at 15-30 FPS.
            val targetBmp = if (useBitmapA) {
                val existing = reusableBitmapA
                if (existing == null || existing.isRecycled || existing.width != width || existing.height != height) {
                    Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { reusableBitmapA = it }
                } else existing
            } else {
                val existing = reusableBitmapB
                if (existing == null || existing.isRecycled || existing.width != width || existing.height != height) {
                    Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { reusableBitmapB = it }
                } else existing
            }
            useBitmapA = !useBitmapA

            val rowBytes = width * pixelStride
            val currentEpoch = com.jarvis.assistant.automation.accessibility.JarvisAccessibilityService.interactionGeneration.value
            synchronized(bitmapLock) {
                if (rowPadding == 0 && buffer.remaining() >= width * height * pixelStride) {
                    buffer.position(0)
                    targetBmp.copyPixelsFromBuffer(buffer)
                } else {
                    val neededDest = width * height * 4
                    var rowBuffer = reusableRowBuffer
                    if (rowBuffer == null || rowBuffer.size < rowBytes) {
                        rowBuffer = ByteArray(rowBytes)
                        reusableRowBuffer = rowBuffer
                    }
                    var destBuffer = reusableDestBuffer
                    if (destBuffer == null || destBuffer.capacity() < neededDest) {
                        destBuffer = ByteBuffer.allocateDirect(neededDest)
                        reusableDestBuffer = destBuffer
                    }
                    destBuffer.clear()
                    val totalRows = minOf(height, image.height)
                    for (row in 0 until totalRows) {
                        val srcPos = row * rowStride
                        if (srcPos + rowBytes <= buffer.capacity()) {
                            buffer.position(srcPos)
                            buffer.get(rowBuffer, 0, rowBytes)
                            destBuffer.put(rowBuffer, 0, rowBytes)
                        }
                    }
                    destBuffer.rewind()
                    targetBmp.copyPixelsFromBuffer(destBuffer)
                }
                latestBitmap = targetBmp
                lastBitmapTime = now
                lastFrameEpoch = currentEpoch
                lastFrameWidth = width
                lastFrameHeight = height
            }
            _hasReceivedFrame.value = true

            // Track real achieved capture FPS
            if (fpsWindowStartMs == 0L) fpsWindowStartMs = now
            capturedCountInWindow++
            val windowElapsed = now - fpsWindowStartMs
            if (windowElapsed >= 1000L) {
                _measuredCaptureFps.value = capturedCountInWindow * 1000f / windowElapsed
                capturedCountInWindow = 0
                fpsWindowStartMs = now
            }

            // Fast 8x8 change detection so static screens don't waste upload bandwidth.
            val sig = computeQuickSignature(targetBmp)
            val changed = hasSignificantChange(lastFrameSignature, sig)
            if (changed) lastFrameSignature = sig

            val elapsedSinceUpload = now - lastFrameTime
            val shouldPriorityUpload = changed && elapsedSinceUpload >= minPriorityIntervalMs && onPriorityFrameCallback != null
            val shouldPeriodicUpload = elapsedSinceUpload >= minFrameIntervalMs && (changed || framesSent == 0)

            if (shouldPriorityUpload) {
                lastFrameTime = now
                val jpegBytes = compressBitmapToJpeg(targetBmp, 68)
                framesSent++
                onPriorityFrameCallback?.invoke(jpegBytes, currentEpoch)
            } else if (shouldPeriodicUpload) {
                lastFrameTime = now
                val jpegBytes = compressBitmapToJpeg(targetBmp, 70)
                framesSent++
                if (framesSent % 10 == 1) {
                    Log.i(TAG, "Streamed frame #$framesSent (${jpegBytes.size / 1024} KB, local=${"%.1f".format(_measuredCaptureFps.value)} FPS, changed=$changed)")
                }
                onFrameCallback?.invoke(jpegBytes)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error acquiring image frame: ${e.message}", e)
        } finally {
            image?.close()
        }
    }

    private fun computeQuickSignature(bitmap: Bitmap): LongArray {
        val cols = 8
        val rows = 8
        val sig = LongArray(cols * rows)
        val stepX = (bitmap.width / cols).coerceAtLeast(1)
        val stepY = (bitmap.height / rows).coerceAtLeast(1)
        var idx = 0
        for (ry in 0 until rows) {
            val y = (ry * stepY + stepY / 2).coerceAtMost(bitmap.height - 1)
            for (rx in 0 until cols) {
                val x = (rx * stepX + stepX / 2).coerceAtMost(bitmap.width - 1)
                val c = bitmap.getPixel(x, y)
                val luma = (((c shr 16) and 0xFF) * 3 + ((c shr 8) and 0xFF) * 6 + (c and 0xFF)) / 10
                sig[idx++] = luma.toLong()
            }
        }
        return sig
    }

    private fun hasSignificantChange(prev: LongArray?, curr: LongArray): Boolean {
        if (prev == null || prev.size != curr.size) return true
        var diffPixels = 0
        for (i in curr.indices) {
            if (kotlin.math.abs(curr[i] - prev[i]) > 12L) {
                diffPixels++
                if (diffPixels >= 3) return true
            }
        }
        return false
    }

    /** Immediately grabs the freshest 15-30 FPS frame for priority upload after an action. */
    fun triggerImmediateSnapshot(quality: Int = 72): Pair<ByteArray, Long>? {
        synchronized(bitmapLock) {
            val bmp = latestBitmap ?: return null
            if (bmp.isRecycled) return null
            lastFrameTime = android.os.SystemClock.elapsedRealtime()
            return compressBitmapToJpeg(bmp, quality) to lastFrameEpoch
        }
    }

    /**
     * Captures a single current snapshot of the screen as JPEG bytes.
     * Ideal for immediate verification after an action was executed.
     */
    fun captureSnapshotJpeg(quality: Int = 70): ByteArray? {
        synchronized(bitmapLock) {
            val bmp = latestBitmap ?: return null
            if (bmp.isRecycled) return null
            lastFrameTime = android.os.SystemClock.elapsedRealtime()
            return compressBitmapToJpeg(bmp, quality)
        }
    }

    private fun compressBitmapToJpeg(bitmap: Bitmap, quality: Int): ByteArray {
        synchronized(jpegStream) {
            jpegStream.reset()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, jpegStream)
            return jpegStream.toByteArray()
        }
    }

    fun setStreamingInterval(intervalMs: Long) {
        this.minFrameIntervalMs = intervalMs.coerceAtLeast(33L)
    }

    fun stopCapture() {
        Log.i(TAG, "Stopping screen capture...")
        _isSharing.value = false
        _hasReceivedFrame.value = false
        _measuredCaptureFps.value = 0f
        onFrameCallback = null
        onPriorityFrameCallback = null
        framesSent = 0
        capturedCountInWindow = 0
        fpsWindowStartMs = 0L
        lastFrameSignature = null

        try {
            virtualDisplay?.release()
        } catch (e: Exception) {
            Log.e(TAG, "Error releasing virtual display: ${e.message}")
        }
        virtualDisplay = null

        try {
            imageReader?.close()
        } catch (e: Exception) {
            Log.e(TAG, "Error closing image reader: ${e.message}")
        }
        imageReader = null

        try {
            projectionCallback?.let { mediaProjection?.unregisterCallback(it) }
        } catch (e: Exception) {
            Log.e(TAG, "Error unregistering projection callback: ${e.message}")
        }
        projectionCallback = null

        try {
            mediaProjection?.stop()
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping media projection: ${e.message}")
        }
        mediaProjection = null

        backgroundThread?.quitSafely()
        backgroundThread = null
        backgroundHandler = null

        synchronized(bitmapLock) {
            latestBitmap = null
            lastFrameWidth = 0
            lastFrameHeight = 0
            reusableBitmapA?.recycle()
            reusableBitmapA = null
            reusableBitmapB?.recycle()
            reusableBitmapB = null
            reusableRowBuffer = null
            reusableDestBuffer = null
        }
        Log.i(TAG, "Screen capture stopped cleanly")
    }
}
