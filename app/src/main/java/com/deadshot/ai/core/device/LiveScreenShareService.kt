package com.deadshot.ai.core.device

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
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
import com.deadshot.ai.core.workflow.AndroidBackgroundResourceMonitor
import com.deadshot.ai.core.workflow.AdaptiveExecutionPolicy
import com.deadshot.ai.core.workflow.ExecutionClock
import com.deadshot.ai.core.workflow.ExecutionMetricsStore
import kotlin.math.max

data class LiveScreenShareSnapshot(
    val active: Boolean = false,
    val frameCount: Long = 0,
    val lastOcrText: String = "",
    val status: String = "Screen sharing is off.",
    val lastFrameAtEpochMillis: Long? = null,
    val lastChangedAtEpochMillis: Long? = null,
    val changeSequence: Long = 0,
    val changedFrameCount: Long = 0,
    val lastChangeScore: Float = 0f,
    val recommendedCaptureIntervalMillis: Long = 2_000L,
    val frameAnalysisEnabled: Boolean = true,
    val resourcePolicyReason: String = "Default balanced screen sampling."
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
    private val changeDetector = ScreenFrameChangeDetector()
    @Volatile private var frameConsumer: ((ByteArray) -> Unit)? = null
    /** True only while the owner-started Android MediaProjection session is active. */
    val isActive: Boolean
        get() = mutableState.value.active

    fun setFrameConsumer(consumer: ((ByteArray) -> Unit)?) {
        frameConsumer = consumer
    }

    fun markStarted() {
        synchronized(lock) {
            latestFrame?.fill(0)
            latestFrame = null
            changeDetector.reset()
            mutableState.value = LiveScreenShareSnapshot(
                active = true,
                status = "Screen sharing is active. Only materially changed frames trigger local OCR."
            )
        }
    }

    fun publishFrame(jpeg: ByteArray) {
        if (jpeg.isEmpty() || jpeg.size > MAX_FRAME_BYTES) {
            jpeg.fill(0)
            return
        }
        val observationStartedAt = System.nanoTime()
        val consumer = synchronized(lock) {
            val previous = mutableState.value
            if (!previous.active) {
                null
            } else {
                val change = changeDetector.inspect(jpeg)
                val now = System.currentTimeMillis()
                latestFrame?.fill(0)
                latestFrame = jpeg.copyOf()
                mutableState.value = previous.copy(
                    frameCount = previous.frameCount + 1,
                    changedFrameCount = previous.changedFrameCount + if (change.changed) 1 else 0,
                    changeSequence = previous.changeSequence + if (change.changed) 1 else 0,
                    lastChangedAtEpochMillis = if (change.changed) now else previous.lastChangedAtEpochMillis,
                    lastChangeScore = change.score,
                    status = if (change.changed) "Screen changed · local frame analysis queued."
                        else "Screen unchanged · frame retained locally; analysis skipped.",
                    lastFrameAtEpochMillis = now
                )
                if (change.changed && previous.frameAnalysisEnabled) frameConsumer else null
            }
        }
        ExecutionMetricsStore.record(
            ExecutionClock.OBSERVATION,
            (System.nanoTime() - observationStartedAt) / 1_000_000L,
            true
        )
        if (consumer == null) {
            jpeg.fill(0)
        } else {
            runCatching { consumer(jpeg) }.onFailure {
                jpeg.fill(0)
                publishOcrError(it.message ?: "Screen frame processing failed.")
            }
        }
    }

    fun configureResourcePolicy(
        captureIntervalMillis: Long,
        frameAnalysisEnabled: Boolean,
        reason: String
    ) {
        synchronized(lock) {
            val current = mutableState.value
            mutableState.value = current.copy(
                recommendedCaptureIntervalMillis = captureIntervalMillis.coerceIn(1_000L, 15_000L),
                frameAnalysisEnabled = frameAnalysisEnabled,
                resourcePolicyReason = reason.take(180)
            )
        }
    }

    fun latestFrameCopy(): ByteArray? = synchronized(lock) {
        if (mutableState.value.active) latestFrame?.copyOf() else null
    }

    fun publishOcr(text: String) {
        synchronized(lock) {
            val current = mutableState.value
            if (!current.active) return
            mutableState.value = current.copy(
                lastOcrText = text.take(MAX_OCR_CHARS),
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
            changeDetector.reset()
            mutableState.value = LiveScreenShareSnapshot(
                status = "Screen sharing stopped: " + message.take(240)
            )
        }
    }

    fun markStopped(message: String = "Screen sharing stopped. Captured frames were cleared.") {
        synchronized(lock) {
            latestFrame?.fill(0)
            latestFrame = null
            changeDetector.reset()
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
    private var lastResourcePolicyAt = 0L
    private val resourceMonitor by lazy {
        AndroidBackgroundResourceMonitor(applicationContext)
    }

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
            if (sessionFinished) return@setOnImageAvailableListener
            // Always acquire and close the newest image to drain ImageReader's
            // two-buffer queue, even when adaptive policy skips JPEG conversion.
            val frame = source.acquireLatestImage() ?: return@setOnImageAvailableListener
            val now = android.os.SystemClock.elapsedRealtime()
            val shouldEncode = try {
                if (now - lastResourcePolicyAt >= RESOURCE_POLICY_REFRESH_MS) {
                    updateAdaptiveCapturePolicy()
                    lastResourcePolicyAt = now
                }
                val interval = LiveScreenShareSession.state.value.recommendedCaptureIntervalMillis
                if (now - lastFrameAt >= interval) {
                    lastFrameAt = now
                    true
                } else false
            } catch (_: Exception) {
                false
            }
            val jpeg = try {
                if (shouldEncode) frame.toBoundedJpeg() else null
            } catch (_: Exception) {
                null
            } finally {
                frame.close()
            }
            if (jpeg != null) LiveScreenShareSession.publishFrame(jpeg)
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
        lastResourcePolicyAt = 0L
        LiveScreenShareSession.markStarted()
        updateAdaptiveCapturePolicy()
    }

    private fun updateAdaptiveCapturePolicy() {
        val resources = runCatching { resourceMonitor.snapshot() }.getOrNull() ?: return
        val connectivity = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val network = connectivity?.activeNetwork
        val capabilities = network?.let { connectivity?.getNetworkCapabilities(it) }
        val networkAvailable = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val profile = runCatching {
            AdaptiveExecutionPolicy.evaluate(
                DeviceProfileReader.read(applicationContext),
                resources,
                networkAvailable
            )
        }.getOrNull() ?: return
        LiveScreenShareSession.configureResourcePolicy(
            captureIntervalMillis = profile.minimumScreenAnalysisIntervalMillis,
            frameAnalysisEnabled = profile.allowScreenFrameAnalysis,
            reason = profile.reason
        )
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
        private const val RESOURCE_POLICY_REFRESH_MS = 15_000L
        private const val MAX_CAPTURE_PIXELS = 8_000_000L
        private const val MAX_IMAGE_SIDE = 1_280
        private const val MAX_FRAME_BYTES = 2 * 1024 * 1024
        private val JPEG_QUALITIES = intArrayOf(78, 68, 58, 48)
    }
}
