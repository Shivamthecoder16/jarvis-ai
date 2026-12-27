package com.jarvis.companion.bubble

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.jarvis.companion.R
import com.jarvis.companion.activation.ActivationManager
import com.jarvis.companion.activation.ActivationMethod
import com.jarvis.companion.activation.ActivationPreferences
import com.jarvis.companion.activation.ActivationSource
import com.jarvis.companion.screenintel.ScreenIntelligenceActivity
import kotlin.math.abs

/**
 * Optional draggable liquid-glass Floating Activation Bubble.
 *
 * - Strictly opt-in; requires SYSTEM_ALERT_WINDOW permission.
 * - Performs NO screen capture or monitoring while idle.
 * - Snaps gently to the nearest screen edge and remembers its vertical position.
 * - Tap opens Screen Intelligence; notification offers instant Hide / Turn Off.
 */
class FloatingBubbleService : Service() {

    companion object {
        const val ACTION_SHOW = "com.jarvis.companion.bubble.SHOW"
        const val ACTION_STOP = "com.jarvis.companion.bubble.STOP"
        private const val CHANNEL_ID = "jarvis_floating_bubble"
        private const val NOTIF_ID = 4201
    }

    private var windowManager: WindowManager? = null
    private var bubbleView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private lateinit var prefs: ActivationPreferences

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = ActivationPreferences(this)
        windowManager = getSystemService(WINDOW_SERVICE) as? WindowManager
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            prefs.setBubbleEnabled(false)
            removeBubble()
            ActivationManager.setBubbleRunning(false, this)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            prefs.setBubbleEnabled(false)
            ActivationManager.setBubbleRunning(false, this)
            stopSelf()
            return START_NOT_STICKY
        }

        startAsForeground()
        showBubble()
        ActivationManager.setBubbleRunning(true, this)
        return START_STICKY
    }

    override fun onDestroy() {
        removeBubble()
        ActivationManager.setBubbleRunning(false, this)
        super.onDestroy()
    }

    private fun startAsForeground() {
        val openIntent = PendingIntent.getActivity(
            this,
            2001,
            Intent(this, ScreenIntelligenceActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(ScreenIntelligenceActivity.EXTRA_ACTIVATION_SOURCE, ActivationSource.FLOATING_BUBBLE.label)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this,
            2002,
            Intent(this, FloatingBubbleService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("JARVIS Floating Bubble")
            .setContentText("Tap the bubble anytime for Screen Intelligence. No screen capture runs in the background.")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openIntent)
            .addAction(0, "Ask Screen", openIntent)
            .addAction(0, "Hide Bubble", stopIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showBubble() {
        if (bubbleView != null) return
        val wm = windowManager ?: return
        val density = resources.displayMetrics.density
        val sizePx = (52 * density).toInt()
        val dm: DisplayMetrics = resources.displayMetrics
        val screenW = dm.widthPixels
        val screenH = dm.heightPixels

        val orb = FrameLayout(this).apply {
            val bg = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.argb(230, 155, 109, 255), // Violet
                    Color.argb(225, 236, 72, 153),  // Magenta
                    Color.argb(220, 56, 217, 245)   // Cyan
                )
            ).apply {
                shape = GradientDrawable.OVAL
                setStroke((1.5f * density).toInt(), Color.argb(210, 255, 255, 255))
            }
            background = bg
            elevation = 10f * density
            contentDescription = "Ask JARVIS"

            val glyph = TextView(this@FloatingBubbleService).apply {
                text = "✦"
                textSize = 20f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
            }
            addView(glyph, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val initialX = if (prefs.isBubbleOnRight()) (screenW - sizePx - (10 * density).toInt()) else (10 * density).toInt()
        val initialY = (screenH * prefs.getBubbleFractionY()).toInt()

        val lp = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialX
            y = initialY
        }

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var dragging = false

        orb.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = lp.x
                    startY = lp.y
                    touchX = event.rawX
                    touchY = event.rawY
                    dragging = false
                    orb.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).start()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) {
                        dragging = true
                    }
                    if (dragging) {
                        lp.x = (startX + dx).coerceIn(0, screenW - sizePx)
                        lp.y = (startY + dy).coerceIn((36 * density).toInt(), screenH - sizePx - (36 * density).toInt())
                        runCatching { wm.updateViewLayout(orb, lp) }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    orb.animate().scaleX(1f).scaleY(1f).setDuration(110).start()
                    if (!dragging) {
                        ActivationManager(this@FloatingBubbleService).activateScreenIntelligence(
                            source = ActivationSource.FLOATING_BUBBLE,
                            method = ActivationMethod.FLOATING_BUBBLE
                        )
                    } else {
                        val onRight = (lp.x + sizePx / 2) >= (screenW / 2)
                        lp.x = if (onRight) (screenW - sizePx - (10 * density).toInt()) else (10 * density).toInt()
                        runCatching { wm.updateViewLayout(orb, lp) }
                        prefs.setBubbleOnRight(onRight)
                        prefs.setBubbleFractionY(lp.y.toFloat() / screenH.toFloat().coerceAtLeast(1f))
                    }
                    true
                }
                else -> false
            }
        }

        runCatching {
            wm.addView(orb, lp)
            bubbleView = orb
            layoutParams = lp
        }.onFailure {
            stopSelf()
        }
    }

    private fun removeBubble() {
        val v = bubbleView
        if (v != null) {
            runCatching { windowManager?.removeView(v) }
            bubbleView = null
            layoutParams = null
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            val ch = NotificationChannel(
                CHANNEL_ID,
                "JARVIS Floating Bubble",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Controls the optional draggable JARVIS activation orb."
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
    }
}
