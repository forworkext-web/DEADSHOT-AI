package com.deadshot.ai.core.device

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.max

data class LiveScreenShareSnapshot(
    val active: Boolean = false,
    val frameCount: Long = 0,
    val changedFrameCount: Long = 0,
    val lastOcrText: String = "",
    val status: String = "Screen sharing is off.",
    val lastFrameAtEpochMillis: Long? = null,
    val lastChangedFrameAtEpochMillis: Long? = null,
    val lastOcrFrameAtEpochMillis: Long? = null,
    val lastOcrConfidencePercent: Int? = null,
    val lastOcrLanguage: String? = null
)

/**
 * Process-local, memory-only bridge between the MediaProjection service and Chat.
 * The latest JPEG is kept only while sharing and is wiped when the session ends.
 * Frame consumers own and must wipe the delivered byte array.
 */
object LiveScreenShareSession {
    private val mutableState = MutableStateFlow(LiveScreenShareSnapshot())
    val state: StateFlow<LiveScreenShareSnapshot> = mutableState

    private val lock = Any()
    private var latestFrame: ByteArray? = null
    private var lastAnalyzedSignature: IntArray? = null
    @Volatile private var frameConsumer: ((ByteArray, Long) -> Unit)? = null
    /** True only while the owner-started Android MediaProjection session is active. */
    val isActive: Boolean
        get() = mutableState.value.active

    fun setFrameConsumer(consumer: ((ByteArray, Long) -> Unit)?) {
        frameConsumer = consumer
    }

    fun markStarted() {
        synchronized(lock) {
            latestFrame?.fill(0)
            latestFrame = null
            lastAnalyzedSignature = null
            mutableState.value = LiveScreenShareSnapshot(
                active = true,
                status = "Screen sharing is active. Changed frames are analyzed locally; no screen frames are sent to Gemini."
            )
        }
    }

    /**
     * Every captured frame refreshes the in-memory current image, but local OCR is
     * dispatched only when the sampled visual signature crosses the change threshold.
     * A null signature deliberately fails open to analysis rather than suppressing frames.
     */
    fun publishFrame(jpeg: ByteArray, signature: IntArray? = null) {
        if (jpeg.isEmpty() || jpeg.size > MAX_FRAME_BYTES) {
            jpeg.fill(0)
            return
        }
        val delivery = synchronized(lock) {
            val previous = mutableState.value
            if (!previous.active) null else {
                val capturedAt = System.currentTimeMillis()
                val changed = signature == null || FrameChangeDetector.hasSignificantChange(lastAnalyzedSignature, signature)
                latestFrame?.fill(0)
                latestFrame = jpeg.copyOf()
                if (changed && signature != null) lastAnalyzedSignature = signature.copyOf()
                mutableState.value = previous.copy(
                    frameCount = previous.frameCount + 1,
                    changedFrameCount = previous.changedFrameCount + if (changed) 1 else 0,
                    status = if (changed) "Screen changed · local OCR queued for the newest frame." else "Screen unchanged · redundant OCR analysis skipped.",
                    lastFrameAtEpochMillis = capturedAt,
                    lastChangedFrameAtEpochMillis = if (changed) capturedAt else previous.lastChangedFrameAtEpochMillis
                )
                if (changed) frameConsumer?.let { it to capturedAt } else null
            }
        }
        if (delivery == null) jpeg.fill(0) else {
            runCatching { delivery.first(jpeg, delivery.second) }.onFailure {
                jpeg.fill(0)
                publishOcrError(it.message ?: "Screen frame processing failed.")
            }
        }
    }
    fun latestFrameCopy(): ByteArray? = synchronized(lock) {
        if (mutableState.value.active) latestFrame?.copyOf() else null
    }

    fun publishOcr(
        text: String,
        confidencePercent: Int? = null,
        language: String? = null,
        capturedAtEpochMillis: Long? = null
    ) {
        synchronized(lock) {
            val current = mutableState.value
            if (!current.active) return
            mutableState.value = current.copy(
                lastOcrText = text.take(MAX_OCR_CHARS),
                lastOcrFrameAtEpochMillis = capturedAtEpochMillis ?: current.lastChangedFrameAtEpochMillis,
                lastOcrConfidencePercent = confidencePercent,
                lastOcrLanguage = language,
                status = if (text.isBlank()) {
                    "Screen is shared. No readable text in the latest frame."
                } else {
                    "Screen is shared · Bengali/English OCR updated locally."
                }
            )
        }
    }

    fun publishOcrError(message: String) {
        synchronized(lock) {
            val current = mutableState.value
            if (!current.active) return
            mutableState.value = current.copy(
                status = "Screen is still shared, but local OCR failed: " + message.take(180)
            )
        }
    }

    fun markFailed(message: String) {
        synchronized(lock) {
            latestFrame?.fill(0)
            latestFrame = null
            lastAnalyzedSignature = null
            mutableState.value = LiveScreenShareSnapshot(
                status = "Screen sharing stopped: " + message.take(240)
            )
        }
    }

    fun markStopped(message: String = "Screen sharing stopped. Captured frames were cleared.") {
        synchronized(lock) {
            latestFrame?.fill(0)
            latestFrame = null
            lastAnalyzedSignature = null
            mutableState.value = LiveScreenShareSnapshot(status = message)
        }
    }

    private const val MAX_FRAME_BYTES = 2 * 1024 * 1024
    private const val MAX_OCR_CHARS = 12_000
}

class LiveScreenShareService : Service() {
    private var projection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var imageReader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var foregroundStarted = false
    private var resourcesReleased = false
    private var sessionFinished = false
    private var lastFrameAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSession("Screen sharing stopped by the owner.")
                stopSelf(startId)
                return START_NOT_STICKY
            }
            ACTION_START -> {
                if (projection != null || sessionFinished) {
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
                try {
                    beginSession(intent)
                } catch (error: Exception) {
                    fail(error.message ?: "Android rejected the screen-sharing session.")
                }
            }
            else -> fail("Invalid screen-sharing service action.")
        }
        return START_NOT_STICKY
    }

    private fun beginSession(intent: Intent) {
        createNotificationChannel()
        val stopIntent = Intent(this, LiveScreenShareService::class.java).apply { action = ACTION_STOP }
        val stopPendingIntent = PendingIntent.getService(
            this,
            NOTIFICATION_ID,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("DEADSHOT screen sharing is active")
            .setContentText("Screen frames are captured locally. Tap STOP to end sharing.")
            .setOngoing(true)
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_pause,
                    "STOP",
                    stopPendingIntent
                ).build()
            )
            .build()
        startForeground(
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        )
        foregroundStarted = true

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val resultData = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA) as? Intent
        }
        require(resultCode == android.app.Activity.RESULT_OK && resultData != null) {
            "Android did not return screen-sharing consent."
        }
        val manager = requireNotNull(getSystemService(MediaProjectionManager::class.java))
        val activeProjection = manager.getMediaProjection(resultCode, resultData)
            ?: throw IOException("Android did not provide a MediaProjection session.")
        projection = activeProjection

        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager)
            .defaultDisplay.getRealMetrics(metrics)
        val width = metrics.widthPixels.coerceIn(1, 4_096)
        val height = metrics.heightPixels.coerceIn(1, 4_096)
        require(width.toLong() * height.toLong() <= MAX_CAPTURE_PIXELS) {
            "Screen dimensions exceed the live-capture safety limit."
        }

        val thread = HandlerThread("DEADSHOT-LiveScreenShare")
        thread.start()
        captureThread = thread
        val worker = Handler(thread.looper)
        captureHandler = worker
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader = reader

        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                stopSession("Android stopped the screen-sharing session.")
                stopSelf()
            }
        }
        projectionCallback = callback
        activeProjection.registerCallback(callback, worker)

        reader.setOnImageAvailableListener({ source ->
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastFrameAt < FRAME_INTERVAL_MS || sessionFinished) return@setOnImageAvailableListener
            val frame = source.acquireLatestImage() ?: return@setOnImageAvailableListener
            lastFrameAt = now
            val signature = try {
                frame.perceptualSignature()
            } catch (_: Exception) {
                null
            }
            val jpeg = try {
                frame.toBoundedJpeg()
            } catch (_: Exception) {
                null
            } finally {
                frame.close()
            }
            if (jpeg != null) LiveScreenShareSession.publishFrame(jpeg, signature)
        }, worker)

        val display = activeProjection.createVirtualDisplay(
            "DEADSHOT-LiveScreenShare",
            width,
            height,
            metrics.densityDpi.coerceAtLeast(1),
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            worker
        ) ?: throw IOException("Android could not create the live screen surface.")
        virtualDisplay = display
        sessionFinished = false
        resourcesReleased = false
        lastFrameAt = 0L
        LiveScreenShareSession.markStarted()
    }

    /** Samples a tiny grayscale grid directly from the RGBA Image plane. */
    private fun Image.perceptualSignature(): IntArray {
        val plane = planes.firstOrNull() ?: throw IOException("Screen frame has no pixel plane.")
        val pixelStride = plane.pixelStride
        require(pixelStride >= 4 && plane.rowStride >= width * pixelStride) {
            "Screen frame has an invalid pixel layout for change detection."
        }
        val buffer = plane.buffer.duplicate()
        val start = buffer.position()
        val signature = IntArray(FrameChangeDetector.SAMPLE_COUNT)
        var index = 0
        for (gridY in 0 until FrameChangeDetector.GRID_SIZE) {
            val y = ((gridY * 2 + 1) * height / (FrameChangeDetector.GRID_SIZE * 2)).coerceIn(0, height - 1)
            for (gridX in 0 until FrameChangeDetector.GRID_SIZE) {
                val x = ((gridX * 2 + 1) * width / (FrameChangeDetector.GRID_SIZE * 2)).coerceIn(0, width - 1)
                val offset = start + y * plane.rowStride + x * pixelStride
                require(offset >= start && offset + 2 < buffer.limit()) {
                    "Screen frame sample falls outside the pixel buffer."
                }
                val red = buffer.get(offset).toInt() and 0xff
                val green = buffer.get(offset + 1).toInt() and 0xff
                val blue = buffer.get(offset + 2).toInt() and 0xff
                signature[index++] = (red * 299 + green * 587 + blue * 114) / 1_000
            }
        }
        return signature
    }

    private fun Image.toBoundedJpeg(): ByteArray {
        val plane = planes.firstOrNull() ?: throw IOException("Screen frame has no pixel plane.")
        val pixelStride = plane.pixelStride
        require(pixelStride > 0 && plane.rowStride >= width * pixelStride) {
            "Screen frame has an invalid pixel layout."
        }
        val paddedWidth = plane.rowStride / pixelStride
        val padded = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
        padded.copyPixelsFromBuffer(plane.buffer)
        val cropped = if (paddedWidth == width) padded else Bitmap.createBitmap(padded, 0, 0, width, height)
        if (cropped !== padded) padded.recycle()

        val longestSide = max(cropped.width, cropped.height)
        val scale = minOf(1f, MAX_IMAGE_SIDE.toFloat() / longestSide.toFloat())
        val scaled = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                cropped,
                max(1, (cropped.width * scale).toInt()),
                max(1, (cropped.height * scale).toInt()),
                true
            )
        } else cropped
        if (scaled !== cropped) cropped.recycle()

        try {
            for (quality in JPEG_QUALITIES) {
                val output = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, output)
                val bytes = output.toByteArray()
                if (bytes.isNotEmpty() && bytes.size <= MAX_FRAME_BYTES) return bytes
            }
        } finally {
            scaled.recycle()
        }
        throw IOException("The live frame could not be compressed below the 2 MiB limit.")
    }

    private fun fail(message: String) {
        sessionFinished = true
        releaseResources()
        LiveScreenShareSession.markFailed(message)
        if (foregroundStarted) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            foregroundStarted = false
        }
        stopSelf()
    }

    private fun stopSession(message: String = "Screen sharing stopped.") {
        if (sessionFinished && resourcesReleased) return
        sessionFinished = true
        releaseResources()
        LiveScreenShareSession.markStopped(message)
        if (foregroundStarted) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            foregroundStarted = false
        }
    }

    private fun releaseResources() {
        if (resourcesReleased) return
        resourcesReleased = true
        imageReader?.setOnImageAvailableListener(null, null)
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        val active = projection
        val callback = projectionCallback
        projectionCallback = null
        projection = null
        if (active != null && callback != null) runCatching { active.unregisterCallback(callback) }
        runCatching { active?.stop() }
        captureThread?.quitSafely()
        captureThread = null
        captureHandler = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "DEADSHOT live screen sharing",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Visible while the owner-approved live screen share is active."
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        stopSession()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.deadshot.ai.action.START_LIVE_SCREEN_SHARE"
        const val ACTION_STOP = "com.deadshot.ai.action.STOP_LIVE_SCREEN_SHARE"
        const val EXTRA_RESULT_CODE = "com.deadshot.ai.extra.LIVE_SCREEN_RESULT_CODE"
        const val EXTRA_RESULT_DATA = "com.deadshot.ai.extra.LIVE_SCREEN_RESULT_DATA"

        private const val CHANNEL_ID = "deadshot-live-screen-share"
        private const val NOTIFICATION_ID = 7413
        private const val FRAME_INTERVAL_MS = 2_000L
        private const val MAX_CAPTURE_PIXELS = 8_000_000L
        private const val MAX_IMAGE_SIDE = 1_280
        private const val MAX_FRAME_BYTES = 2 * 1024 * 1024
        private val JPEG_QUALITIES = intArrayOf(78, 68, 58, 48)
    }
}
