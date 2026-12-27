package com.jarvis.companion.screenintel

import android.app.Activity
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
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.jarvis.companion.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Official MediaProjection foreground service for one-shot Screen Intelligence capture.
 *
 * PRIVACY GUARANTEES:
 * - Only runs AFTER explicit user consent via Android's official MediaProjection dialog.
 * - Captures exactly ONE frame, stores it in memory only (never written to disk),
 *   and immediately releases VirtualDisplay + MediaProjection + stops itself.
 * - Displays a visible foreground notification with an immediate Stop button.
 */
class ScreenCaptureService : Service() {

    companion object {
        const val ACTION_CAPTURE_ONCE = "com.jarvis.companion.screenintel.CAPTURE_ONCE"
        const val ACTION_STOP = "com.jarvis.companion.screenintel.STOP_CAPTURE"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"

        private const val CHANNEL_ID = "jarvis_screen_capture"
        private const val NOTIF_ID = 4202

        private val _capturedBitmap = MutableStateFlow<Bitmap?>(null)
        val capturedBitmap: StateFlow<Bitmap?> = _capturedBitmap.asStateFlow()

        private val _captureStatus = MutableStateFlow<String>("")
        val captureStatus: StateFlow<String> = _captureStatus.asStateFlow()

        private val _isCapturing = MutableStateFlow(false)
        val isCapturing: StateFlow<Boolean> = _isCapturing.asStateFlow()

        fun clearFrame() {
            _capturedBitmap.value = null
            _captureStatus.value = ""
        }
    }

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var capturedOnce = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            releaseAll()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (resultCode != Activity.RESULT_OK || resultData == null) {
            _captureStatus.value = "Screen capture permission was not granted."
            stopSelf()
            return START_NOT_STICKY
        }

        startAsForeground()
        startOneShotCapture(resultCode, resultData)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseAll()
        super.onDestroy()
    }

    private fun startAsForeground() {
        val stopIntent = PendingIntent.getService(
            this,
            3001,
            Intent(this, ScreenCaptureService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("JARVIS Screen Intelligence")
            .setContentText("Capturing a single frame for your question...")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(0, "Stop", stopIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun startOneShotCapture(resultCode: Int, data: Intent) {
        _isCapturing.value = true
        capturedOnce = false
        val mgr = getSystemService(MediaProjectionManager::class.java)
        if (mgr == null) {
            _captureStatus.value = "MediaProjection is not available on this device."
            finishService()
            return
        }

        val mp = runCatching { mgr.getMediaProjection(resultCode, data) }.getOrNull()
        if (mp == null) {
            _captureStatus.value = "Could not start screen capture session."
            finishService()
            return
        }
        mediaProjection = mp

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            mp.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    mainHandler.post { finishService() }
                }
            }, mainHandler)
        }

        val wm = getSystemService(WindowManager::class.java)
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm?.defaultDisplay?.getRealMetrics(metrics)
        val width = metrics.widthPixels.coerceAtLeast(360)
        val height = metrics.heightPixels.coerceAtLeast(640)
        val densityDpi = metrics.densityDpi.coerceAtLeast(160)

        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader = reader

        // Give the consent dialog a moment to disappear before grabbing the frame.
        mainHandler.postDelayed({
            if (capturedOnce) return@postDelayed
            runCatching {
                virtualDisplay = mp.createVirtualDisplay(
                    "JARVIS_ScreenIntel",
                    width,
                    height,
                    densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    reader.surface,
                    null,
                    mainHandler
                )
            }.onFailure {
                _captureStatus.value = "Screen capture failed: ${it.message ?: it.javaClass.simpleName}"
                finishService()
                return@postDelayed
            }

            reader.setOnImageAvailableListener({ r ->
                if (capturedOnce) return@setOnImageAvailableListener
                val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                capturedOnce = true
                try {
                    val plane = image.planes[0]
                    val buffer = plane.buffer
                    val pixelStride = plane.pixelStride
                    val rowStride = plane.rowStride
                    val rowPadding = rowStride - pixelStride * image.width
                    val paddedBitmap = Bitmap.createBitmap(
                        image.width + rowPadding / pixelStride,
                        image.height,
                        Bitmap.Config.ARGB_8888
                    )
                    paddedBitmap.copyPixelsFromBuffer(buffer)
                    val clean = Bitmap.createBitmap(paddedBitmap, 0, 0, image.width, image.height)
                    if (clean !== paddedBitmap) paddedBitmap.recycle()
                    _capturedBitmap.value = clean
                    _captureStatus.value = "Screen captured — draw around anything to ask JARVIS."
                } catch (e: Exception) {
                    _captureStatus.value = "Could not read screen frame: ${e.message}"
                } finally {
                    image.close()
                    mainHandler.post { finishService() }
                }
            }, mainHandler)

            // Safety timeout if OS returns no frame (e.g., FLAG_SECURE protected app)
            mainHandler.postDelayed({
                if (!capturedOnce) {
                    _captureStatus.value = "No frame received (this screen may be protected from capture)."
                    finishService()
                }
            }, 3500L)
        }, 320L)
    }

    private fun finishService() {
        releaseAll()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun releaseAll() {
        _isCapturing.value = false
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching { mediaProjection?.stop() }
        mediaProjection = null
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            val ch = NotificationChannel(
                CHANNEL_ID,
                "JARVIS Screen Intelligence Capture",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Shown only while capturing a single frame after your permission."
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
    }
}
