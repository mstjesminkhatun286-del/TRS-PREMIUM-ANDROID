package com.trsshanto.overlay

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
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
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import android.util.DisplayMetrics
import android.view.WindowManager
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.TimeUnit

class ScreenCaptureService : Service() {
    companion object {
        const val ACTION_STOP = "com.trsshanto.overlay.STOP_CAPTURE"
        const val EXTRA_RESULT_CODE = "capture_result_code"
        const val EXTRA_RESULT_DATA = "capture_result_data"
        private const val CHANNEL_ID = "trs_screen_capture"
        private const val NOTIFICATION_ID = 4021
        const val ACTION_VISION_RESULT = "com.trsshanto.overlay.CHART_VISION_RESULT"
        const val EXTRA_VISION_JSON = "chart_vision_json"
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val analysisBusy = AtomicBoolean(false)
    private val textRecognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    @Volatile private var lastAnalysisAt = 0L

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            releaseCapture(stopProjection = false)
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            releaseCapture()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        if (projection != null) return START_NOT_STICKY

        createNotificationChannel()
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("TRS SHANTO BOT")
            .setContentText("Quotex chart visual candle analysis active")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        @Suppress("DEPRECATION")
        val resultData = if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA) as? Intent
        }
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED

        if (resultCode != Activity.RESULT_OK || resultData == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            startCapture(resultCode, resultData)
        } catch (e: Exception) {
            releaseCapture()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startCapture(resultCode: Int, data: Intent) {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val mediaProjection = manager.getMediaProjection(resultCode, data)
            ?: throw IllegalStateException("MediaProjection unavailable")
        projection = mediaProjection
        mediaProjection.registerCallback(projectionCallback, mainHandler)

        val windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)

        val reader = ImageReader.newInstance(
            metrics.widthPixels,
            metrics.heightPixels,
            PixelFormat.RGBA_8888,
            2
        )
        imageReader = reader
        reader.setOnImageAvailableListener({ source ->
            val image = try { source.acquireLatestImage() } catch (_: Exception) { null }
            if (image != null) {
                val now = System.currentTimeMillis()
                if (now - lastAnalysisAt >= 2500L && analysisBusy.compareAndSet(false, true)) {
                    lastAnalysisAt = now
                    thread(name = "TRS-Chart-Vision") {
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
                            buffer.rewind()
                            paddedBitmap.copyPixelsFromBuffer(buffer)
                            val frame = Bitmap.createBitmap(paddedBitmap, 0, 0, image.width, image.height)
                            paddedBitmap.recycle()
                            val scale = minOf(1f, 900f / maxOf(frame.width, frame.height))
                            val analysisBitmap = if (scale < 1f) {
                                Bitmap.createScaledBitmap(
                                    frame,
                                    (frame.width * scale).toInt().coerceAtLeast(1),
                                    (frame.height * scale).toInt().coerceAtLeast(1),
                                    true
                                ).also { if (it !== frame) frame.recycle() }
                            } else frame
                            val result = ChartVision.analyze(analysisBitmap)
                            var recognizerText = ""
                            var headerCrop: Bitmap? = null
                            try {
                                val headerHeight = (analysisBitmap.height * 0.30f).toInt().coerceIn(1, analysisBitmap.height)
                                headerCrop = Bitmap.createBitmap(analysisBitmap, 0, 0, analysisBitmap.width, headerHeight)
                                val ocr = Tasks.await(
                                    textRecognizer.process(InputImage.fromBitmap(headerCrop, 0)),
                                    6,
                                    TimeUnit.SECONDS
                                )
                                recognizerText = ocr.text ?: ""
                            } catch (_: Exception) {
                                recognizerText = ""
                            } finally {
                                try { headerCrop?.recycle() } catch (_: Exception) { }
                            }
                            val preferredMode = getSharedPreferences("trs_settings", MODE_PRIVATE).getString("market_mode", "REAL") ?: "REAL"
                            var marketIdentity = MarketScreenRecognizer.parse(recognizerText, preferredMode)
                            // The pair label is not always inside Quotex's top header. If header OCR
                            // cannot identify it, retry against the full captured screen.
                            if (!marketIdentity.optBoolean("recognized", false)) {
                                try {
                                    val fullOcr = Tasks.await(
                                        textRecognizer.process(InputImage.fromBitmap(analysisBitmap, 0)),
                                        8,
                                        TimeUnit.SECONDS
                                    )
                                    val fullText = fullOcr.text ?: ""
                                    if (fullText.isNotBlank()) {
                                        recognizerText = (recognizerText + " " + fullText).take(4000)
                                        marketIdentity = MarketScreenRecognizer.parse(recognizerText, preferredMode)
                                    }
                                } catch (_: Exception) {
                                    // Keep the header OCR result and continue showing WAIT if identity is unclear.
                                }
                            }
                            result.put("marketIdentity", marketIdentity)
                            result.put("ocrText", recognizerText.take(1200))
                            analysisBitmap.recycle()
                            sendBroadcast(Intent(ACTION_VISION_RESULT).apply {
                                setPackage(packageName)
                                putExtra(EXTRA_VISION_JSON, result.toString())
                            })
                        } catch (_: Exception) {
                            // Ignore a malformed frame and keep capture alive.
                        } finally {
                            image.close()
                            analysisBusy.set(false)
                        }
                    }
                } else {
                    image.close()
                }
            }
        }, mainHandler)

        virtualDisplay = mediaProjection.createVirtualDisplay(
            "TRS-Private-Screen-Capture",
            metrics.widthPixels,
            metrics.heightPixels,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            mainHandler
        )
    }

    private fun releaseCapture(stopProjection: Boolean = true) {
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.setOnImageAvailableListener(null, null)
        imageReader?.close()
        imageReader = null
        try { textRecognizer.close() } catch (_: Exception) { }
        val current = projection
        projection = null
        if (current != null) {
            try {
                current.unregisterCallback(projectionCallback)
            } catch (_: Exception) { }
            if (stopProjection) {
                try {
                    current.stop()
                } catch (_: Exception) { }
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "TRS Screen Capture",
                NotificationManager.IMPORTANCE_MIN
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        releaseCapture()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        releaseCapture()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
