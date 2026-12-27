package com.deadshot.ai.core.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.deadshot.ai.MainActivity
import kotlin.math.abs

/**
 * Lightweight, owner-permission-gated floating orb shown while DEADSHOT's
 * microphone foreground service remains enabled and the Activity is backgrounded.
 * It contains no transcript or captured audio.
 */
class FloatingOrbService : Service() {
    private var windowManager: WindowManager? = null
    private var orbView: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISMISS) {
            getSharedPreferences(VOICE_PREFERENCES, MODE_PRIVATE).edit()
                .putBoolean(KEY_FLOATING_ORB_ENABLED, false)
                .commit()
            removeOrbView()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onCreate() {
        super.onCreate()
        startOngoingNotification()
        if (!getSharedPreferences(VOICE_PREFERENCES, MODE_PRIVATE).getBoolean(KEY_FLOATING_ORB_ENABLED, true)) {
            stopSelf()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !android.provider.Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val bubble = TextView(this).apply {
            text = "◉"
            textSize = 27f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(android.graphics.Color.rgb(166, 224, 255))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(android.graphics.Color.rgb(12, 27, 52))
                setStroke(dp(2), android.graphics.Color.rgb(67, 177, 255))
            }
            elevation = dp(12).toFloat()
            contentDescription = "Open DEADSHOT AI"
        }
        val params = WindowManager.LayoutParams(
            dp(58),
            dp(58),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = dp(10)
            y = dp(36)
        }
        attachDragAndTap(bubble, params)
        try {
            windowManager?.addView(bubble, params)
            orbView = bubble
            layoutParams = params
        } catch (_: SecurityException) {
            stopSelf()
        } catch (_: RuntimeException) {
            stopSelf()
        }
    }

    private fun attachDragAndTap(view: View, params: WindowManager.LayoutParams) {
        var downX = 0f
        var downY = 0f
        var initialX = 0
        var initialY = 0
        var moved = false
        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    initialX = params.x
                    initialY = params.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (abs(dx) > dp(5) || abs(dy) > dp(5)) moved = true
                    if (moved) {
                        params.x = (initialX - dx).coerceAtLeast(0)
                        params.y = initialY + dy
                        runCatching { windowManager?.updateViewLayout(view, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) openChat()
                    true
                }
                MotionEvent.ACTION_CANCEL -> true
                else -> false
            }
        }
    }

    private fun openChat() {
        val launch = packageManager.getLaunchIntentForPackage(packageName)
            ?: Intent(this, MainActivity::class.java)
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        runCatching { startActivity(launch) }
    }

    private fun startOngoingNotification() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "DEADSHOT floating orb", NotificationManager.IMPORTANCE_MIN)
            )
        }
        val openIntent = packageManager.getLaunchIntentForPackage(packageName)
            ?: Intent(this, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            this, 0, openIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        )
        val hideIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, FloatingOrbService::class.java).setAction(ACTION_DISMISS),
            PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("DEADSHOT is ready")
            .setContentText("Tap the floating orb to return to chat.")
            .setContentIntent(pending)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Hide floating icon", hideIntent)
            .setOngoing(true)
            .build()
        startForeground(NOTIFICATION_ID, notification)
    }

    private fun removeOrbView() {
        orbView?.let { view -> runCatching { windowManager?.removeView(view) } }
        orbView = null
        layoutParams = null
        windowManager = null
    }

    override fun onDestroy() {
        removeOrbView()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val ACTION_DISMISS = "com.deadshot.ai.action.DISMISS_FLOATING_ORB"
        const val VOICE_PREFERENCES = "deadshot_voice_preferences"
        const val KEY_FLOATING_ORB_ENABLED = "floating_orb_enabled"
        private const val CHANNEL_ID = "deadshot_floating_orb"
        private const val NOTIFICATION_ID = 7312
    }
}
