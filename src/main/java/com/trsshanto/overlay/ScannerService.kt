
package com.trsshanto.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.concurrent.thread

class ScannerService : Service() {

    companion object {
        private const val CHANNEL_ID = "trs_scanner_channel"
        private const val NOTIFICATION_ID = 7101
        private const val BASE_URL =
            "https://trs-premium-ai-bot.onrender.com"

        private const val TIMEFRAME = "1m"
        private const val TRADE_DURATION = "1m"
        private const val SCAN_LIMIT = 6
        private const val REFRESH_INTERVAL = 70000L
    }

    private lateinit var windowManager: WindowManager

    private val mainHandler = Handler(Looper.getMainLooper())

    private var floatingView: LinearLayout? = null
    private var signalText: TextView? = null
    private var pairText: TextView? = null
    private var candleCountdownText: TextView? = null
    private var tradeDurationText: TextView? = null
    private var detailText: TextView? = null
    private var statusText: TextView? = null

    @Volatile
    private var running = false

    @Volatile
    private var isRequestRunning = false

    private val countdownRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            updateCandleCountdown()
            mainHandler.postDelayed(this, 1000L)
        }
    }

    private val scanRunnable = object : Runnable {
        override fun run() {
            if (!running) return

            scanMarket()
            mainHandler.postDelayed(this, REFRESH_INTERVAL)
        }
    }

    override fun onCreate() {
        super.onCreate()

        windowManager =
            getSystemService(WINDOW_SERVICE) as WindowManager

        createNotificationChannel()
        startForeground(NOTIFICATION_ID, createNotification())

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        if (!createFloatingWindow()) {
            stopSelf()
            return
        }

        running = true
        mainHandler.post(scanRunnable)
        mainHandler.post(countdownRunnable)
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {
        return START_NOT_STICKY
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "TRS Floating Scanner",
                NotificationManager.IMPORTANCE_LOW
            )

            channel.description =
                "TRS REAL MARKET scanner status"

            val manager =
                getSystemService(NotificationManager::class.java)

            manager.createNotificationChannel(channel)
        }
    }

    private fun createNotification(): Notification {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("TRS SHANTO BOT")
                .setContentText("REAL MARKET Scanner চলছে")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setOngoing(true)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("TRS SHANTO BOT")
                .setContentText("REAL MARKET Scanner চলছে")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setOngoing(true)
                .build()
        }
    }

    private fun createFloatingWindow(): Boolean {
        val density = resources.displayMetrics.density

        fun dp(value: Int): Int =
            (value * density).toInt()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = roundedBackground(
                Color.rgb(13, 20, 38),
                dp(14)
            )
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val title = makeText(
            "TRS PREMIUM AI",
            15,
            Color.WHITE
        ).apply {
            typeface = Typeface.DEFAULT_BOLD
        }

        val close = makeText("✕", 18, Color.RED).apply {
            gravity = Gravity.CENTER
        }

        header.addView(
            title,
            LinearLayout.LayoutParams(0, dp(32), 1f)
        )

        header.addView(
            close,
            LinearLayout.LayoutParams(dp(35), dp(32))
        )

        close.setOnClickListener {
            stopSelf()
        }

        container.addView(header)

        container.addView(
            makeText(
                "REAL MARKET • AUTO SCANNER",
                10,
                Color.LTGRAY
            )
        )

        pairText = makeText(
            "Connecting to market...",
            14,
            Color.WHITE
        ).apply {
            typeface = Typeface.DEFAULT_BOLD
        }

        container.addView(pairText)

        tradeDurationText = makeText(
            "TRADE DURATION: 1 MIN • UTC+6",
            12,
            Color.rgb(90, 235, 180)
        ).apply {
            typeface = Typeface.DEFAULT_BOLD
        }
        container.addView(tradeDurationText)

        candleCountdownText = makeText(
            "NEXT 1M CANDLE IN: --:--",
            14,
            Color.rgb(255, 205, 85)
        ).apply {
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        container.addView(candleCountdownText)

        signalText = makeText(
            "WAIT",
            30,
            Color.YELLOW
        ).apply {
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }

        container.addView(signalText)

        detailText = makeText(
            "Waiting for market data",
            11,
            Color.LTGRAY
        )

        container.addView(detailText)

        statusText = makeText(
            "Connecting...",
            10,
            Color.CYAN
        )

        container.addView(statusText)

        val footer = makeText(
            "NO AUTO TRADE • DRAG TO MOVE",
            9,
            Color.GRAY
        ).apply {
            gravity = Gravity.CENTER
        }

        container.addView(footer)

        val params = WindowManager.LayoutParams(
            dp(285),
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )

        params.gravity = Gravity.TOP or Gravity.END
        params.x = dp(12)
        params.y = dp(150)

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        header.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX +
                        (initialTouchX - event.rawX).toInt()

                    params.y = initialY +
                        (event.rawY - initialTouchY).toInt()

                    try {
                        windowManager.updateViewLayout(
                            container,
                            params
                        )
                    } catch (_: Exception) {
                    }

                    true
                }

                else -> false
            }
        }

        return try {
            windowManager.addView(container, params)
            floatingView = container
            true
        } catch (_: Exception) {
            floatingView = null
            false
        }
    }

    private fun makeText(
        value: String,
        size: Int,
        color: Int
    ): TextView {
        return TextView(this).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            setPadding(0, 5, 0, 5)
        }
    }

    private fun roundedBackground(
        color: Int,
        radius: Int
    ): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius.toFloat()
            setStroke(2, Color.rgb(35, 105, 170))
        }
    }

    private fun scanMarket() {
        if (!running || isRequestRunning) return

        isRequestRunning = true

        thread {
            var connection: HttpURLConnection? = null

            try {
                val encodedTimeframe =
                    URLEncoder.encode(TIMEFRAME, "UTF-8")

                val endpoint =
                    "$BASE_URL/api/scanner" +
                    "?marketMode=REAL" +
                    "&timeframe=$encodedTimeframe" +
                    "&limit=$SCAN_LIMIT"

                connection =
                    URL(endpoint).openConnection()
                        as HttpURLConnection

                connection.requestMethod = "GET"
                connection.connectTimeout = 20000
                connection.readTimeout = 90000

                connection.setRequestProperty(
                    "Accept",
                    "application/json"
                )

                val responseCode = connection.responseCode

                if (responseCode != 200) {
                    throw Exception("API HTTP $responseCode")
                }

                val response =
                    connection.inputStream.bufferedReader().use {
                        it.readText()
                    }

                val json = JSONObject(response)
                val results = json.optJSONArray("results")
                    ?: throw Exception("Scanner results missing")

                if (results.length() == 0) {
                    throw Exception("No market results")
                }

                var bestPair = ""
                var bestSignal = "WAIT"
                var bestConfidence = -1.0
                var bestPrice = ""
                var bestUpVotes = 0
                var bestDownVotes = 0

                for (i in 0 until results.length()) {
                    val item =
                        results.optJSONObject(i) ?: continue

                    val signal =
                        item.optString("signal", "WAIT")
                            .uppercase()

                    val confidence =
                        item.optDouble("confidence", 0.0)

                    val upVotes = item.optInt("upVotes", 0)
                    val downVotes = item.optInt("downVotes", 0)

                    val hasAgreement =
                        kotlin.math.abs(upVotes - downVotes) >= 2

                    val isValid =
                        (signal == "UP" || signal == "DOWN") &&
                        confidence >= 60.0 &&
                        hasAgreement

                    if (isValid && confidence > bestConfidence) {
                        bestPair = item.optString("pair", "")
                        bestSignal = signal
                        bestConfidence = confidence
                        bestPrice = item.optString("price", "")
                        bestUpVotes = upVotes
                        bestDownVotes = downVotes
                    }
                }

                mainHandler.post {
                    if (!running) return@post

                    if (bestSignal == "UP" ||
                        bestSignal == "DOWN"
                    ) {
                        showSignal(
                            bestPair,
                            bestSignal,
                            bestConfidence,
                            bestPrice,
                            bestUpVotes,
                            bestDownVotes
                        )
                    } else {
                        showWait(
                            "No validated setup. No trade."
                        )
                    }
                }

            } catch (e: Exception) {
                mainHandler.post {
                    if (running) {
                        showWait(
                            "Data unavailable: " +
                            (e.message ?: "Connection error")
                        )
                    }
                }
            } finally {
                connection?.disconnect()
                isRequestRunning = false
            }
        }
    }

    private fun updateCandleCountdown() {
        val timeframeMillis = 60L * 1000L
        val now = System.currentTimeMillis()
        val remaining = timeframeMillis - (now % timeframeMillis)
        val totalSeconds = (remaining + 999L) / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        candleCountdownText?.text = String.format(
            java.util.Locale.US,
            "NEXT 1M CANDLE IN: %02d:%02d",
            minutes,
            seconds
        )
    }

    private fun showSignal(
        pair: String,
        signal: String,
        confidence: Double,
        price: String,
        upVotes: Int,
        downVotes: Int
    ) {
        pairText?.text = "$pair • CANDLE: $TIMEFRAME • BANGLADESH TIME UTC+6"
        tradeDurationText?.text = "TRADE DURATION: 1 MIN"

        signalText?.text = signal

        signalText?.setTextColor(
            if (signal == "UP") {
                Color.rgb(0, 255, 130)
            } else {
                Color.rgb(255, 75, 75)
            }
        )

        val confidenceText =
            String.format("%.1f%%", confidence)

        detailText?.text =
            "Confidence: $confidenceText\n" +
            "Price: $price\n" +
            "UP votes: $upVotes | DOWN votes: $downVotes"

        statusText?.text =
            "REAL MARKET • Scanner result"
    }

    private fun showWait(message: String) {
        pairText?.text = "REAL MARKET • CANDLE: $TIMEFRAME • BANGLADESH TIME UTC+6"
        tradeDurationText?.text = "TRADE DURATION: 1 MIN"

        signalText?.text = "WAIT"
        signalText?.setTextColor(Color.YELLOW)

        detailText?.text = message
        statusText?.text = "No confirmed direction"
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        running = false
        mainHandler.removeCallbacksAndMessages(null)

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

