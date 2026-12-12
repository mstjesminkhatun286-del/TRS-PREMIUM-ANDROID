
package com.trsshanto.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class ScannerService : Service() {

    private val channelId = "trs_scanner_channel"
    private val notificationId = 7101

    private lateinit var windowManager: WindowManager
    private var floatingView: View? = null
    private var signalText: TextView? = null
    private var pairText: TextView? = null
    private var confidenceText: TextView? = null
    private var statusText: TextView? = null

    private val handler = Handler(Looper.getMainLooper())

    @Volatile
    private var scanning = false

    @Volatile
    private var requestRunning = false

    private var lastUpdate = "Waiting for market data"

    private val prefs by lazy {
        getSharedPreferences("trs_settings", MODE_PRIVATE)
    }

    private val scanRunnable = object : Runnable {
        override fun run() {
            if (!scanning) return

            if (!requestRunning) {
                fetchScannerData()
            }

            handler.postDelayed(this, 70000L)
        }
    }

    override fun onCreate() {
        super.onCreate()

        windowManager =
            getSystemService(Context.WINDOW_SERVICE) as WindowManager

        createNotificationChannel()
        createFloatingWindow()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        try {
            startForeground(
                notificationId,
                createNotification()
            )
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (!scanning) {
            scanning = true
            updateStatus("Connecting to REAL MARKET...")
            fetchScannerData()
            handler.postDelayed(scanRunnable, 70000L)
        }

        return START_STICKY
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "TRS Premium Market Scanner",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "REAL MARKET scanner status"
                setShowBadge(false)
            }

            val manager =
                getSystemService(NotificationManager::class.java)

            manager.createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
                .setContentTitle("TRS PREMIUM AI BOT")
                .setContentText("REAL MARKET scanner is running")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setOngoing(true)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("TRS PREMIUM AI BOT")
                .setContentText("REAL MARKET scanner is running")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setOngoing(true)
                .build()
        }
    }

    private fun createFloatingWindow() {
        if (floatingView != null) return
        if (!Settings.canDrawOverlays(this)) return

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 14, 18, 14)
            setBackgroundColor(Color.rgb(7, 20, 38))
            elevation = 12f
        }

        val title = TextView(this).apply {
            text = "♛ TRS PREMIUM AI"
            textSize = 15f
            setTextColor(Color.rgb(255, 211, 106))
            typeface = Typeface.DEFAULT_BOLD
        }

        pairText = TextView(this).apply {
            text = "REAL MARKET • SCANNER"
            textSize = 12f
            setTextColor(Color.LTGRAY)
            setPadding(0, 8, 0, 4)
        }

        signalText = TextView(this).apply {
            text = "WAIT"
            textSize = 25f
            setTextColor(Color.YELLOW)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 5, 0, 5)
        }

        confidenceText = TextView(this).apply {
            text = "Confidence: --"
            textSize = 12f
            setTextColor(Color.WHITE)
        }

        statusText = TextView(this).apply {
            text = "Starting scanner..."
            textSize = 11f
            setTextColor(Color.rgb(184, 199, 217))
            setPadding(0, 5, 0, 0)
        }

        val close = TextView(this).apply {
            text = "CLOSE"
            textSize = 11f
            setTextColor(Color.rgb(255, 130, 130))
            gravity = Gravity.END
            setPadding(0, 8, 0, 0)
            setOnClickListener {
                stopSelf()
            }
        }

        root.addView(title)
        root.addView(pairText)
        root.addView(signalText)
        root.addView(confidenceText)
        root.addView(statusText)
        root.addView(close)

        val windowType =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 20
            y = 180
        }

        root.setOnTouchListener(object : View.OnTouchListener {
            private var initialX = 0
            private var initialY = 0
            private var touchX = 0f
            private var touchY = 0f

            override fun onTouch(
                view: View,
                event: MotionEvent
            ): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initialX = params.x
                        initialY = params.y
                        touchX = event.rawX
                        touchY = event.rawY
                        return true
                    }

                    MotionEvent.ACTION_MOVE -> {
                        params.x =
                            initialX + (event.rawX - touchX).toInt()
                        params.y =
                            initialY + (event.rawY - touchY).toInt()

                        try {
                            windowManager.updateViewLayout(root, params)
                        } catch (_: Exception) {
                        }
                        return true
                    }
                }
                return false
            }
        })

        try {
            windowManager.addView(root, params)
            floatingView = root
        } catch (e: Exception) {
            updateStatus("Overlay display failed")
        }
    }

    private fun fetchScannerData() {
        if (requestRunning) return

        val baseUrl = prefs.getString(
            "base_url",
            "https://trs-premium-ai-bot.onrender.com"
        )?.trim()?.trimEnd('/') ?: ""

        val timeframe = prefs.getString(
            "interval",
            "5m"
        ) ?: "5m"

        if (!baseUrl.startsWith("https://")) {
            updateWait("Invalid HTTPS backend URL")
            return
        }

        requestRunning = true
        updateStatus("Scanning REAL MARKET...")

        thread {
            var resultSignal = "WAIT"
            var resultPair = "--"
            var resultConfidence = 0
            var resultMessage = "No validated signal"

            var connection: HttpURLConnection? = null

            try {
                val endpoint =
                    "$baseUrl/api/scanner?marketMode=REAL" +
                    "&timeframe=$timeframe&limit=6"

                connection =
                    URL(endpoint).openConnection() as HttpURLConnection

                connection.requestMethod = "GET"
                connection.connectTimeout = 20000
                connection.readTimeout = 90000
                connection.setRequestProperty(
                    "Accept",
                    "application/json"
                )

                val code = connection.responseCode

                val stream =
                    if (code in 200..299) {
                        connection.inputStream
                    } else {
                        connection.errorStream
                    }

                val response = stream.bufferedReader().use {
                    it.readText()
                }

                if (code !in 200..299) {
                    throw Exception("Backend HTTP $code")
                }

                val json = JSONObject(response)
                val results = json.optJSONArray("results")

                if (results == null || results.length() == 0) {
                    throw Exception("No scanner results received")
                }

                var bestScore = -1

                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue

                    val signal = item.optString(
                        "signal",
                        "WAIT"
                    ).uppercase()

                    val confidence = item.optInt(
                        "confidence",
                        0
                    )

                    val upVotes = item.optInt("upVotes", 0)
                    val downVotes = item.optInt("downVotes", 0)

                    if (
                        (signal == "UP" || signal == "DOWN") &&
                        confidence >= 60 &&
                        kotlin.math.abs(upVotes - downVotes) >= 2
                    ) {
                        val score =
                            confidence * 10 +
                            kotlin.math.abs(upVotes - downVotes)

                        if (score > bestScore) {
                            bestScore = score
                            resultSignal = signal
                            resultPair = item.optString("pair", "--")
                            resultConfidence = confidence
                            resultMessage = "Validated technical setup"
                        }
                    }
                }

                if (resultSignal == "WAIT") {
                    resultMessage =
                        "No sufficiently strong setup. WAIT."
                }

            } catch (e: Exception) {
                resultSignal = "WAIT"
                resultPair = "--"
                resultConfidence = 0
                resultMessage =
                    e.message ?: "Market data unavailable"
            } finally {
                connection?.disconnect()

                handler.post {
                    requestRunning = false

                    if (scanning) {
                        showSignal(
                            resultSignal,
                            resultPair,
                            resultConfidence,
                            resultMessage
                        )
                    }
                }
            }
        }
    }

    private fun showSignal(
        signal: String,
        pair: String,
        confidence: Int,
        message: String
    ) {
        signalText?.apply {
            text = signal

            setTextColor(
                when (signal) {
                    "UP" -> Color.rgb(45, 220, 130)
                    "DOWN" -> Color.rgb(255, 90, 90)
                    else -> Color.YELLOW
                }
            )
        }

        pairText?.text =
            if (pair == "--") {
                "REAL MARKET • $message"
            } else {
                "$pair • REAL MARKET"
            }

        confidenceText?.text =
            "Confidence: ${confidence}%"

        statusText?.text = message
    }

    private fun updateWait(message: String) {
        showSignal("WAIT", "--", 0, message)
    }

    private fun updateStatus(message: String) {
        handler.post {
            statusText?.text = message
        }
    }

    override fun onDestroy() {
        scanning = false
        handler.removeCallbacksAndMessages(null)

        try {
            floatingView?.let {
                windowManager.removeView(it)
            }
        } catch (_: Exception) {
        }

        floatingView = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }
}
