
package com.trsshanto.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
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
        private const val LIVE_REFRESH_INTERVAL = 2500L
        private const val PRIVATE_REFRESH_INTERVAL = 300000L
    }

    private lateinit var windowManager: WindowManager

    private val mainHandler = Handler(Looper.getMainLooper())

    private var floatingView: LinearLayout? = null
    private var compactView: TextView? = null
    private var floatingParams: WindowManager.LayoutParams? = null
    private var compactMode = true
    private var signalText: TextView? = null
    private var pairText: TextView? = null
    private var candleCountdownText: TextView? = null
    private var tradeDurationText: TextView? = null
    private var detailText: TextView? = null
    private var statusText: TextView? = null
    @Volatile private var latestVisualSummary = "Chart vision waiting for Quotex screen"
    private var visionReceiverRegistered = false

    private val chartVisionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != ScreenCaptureService.ACTION_VISION_RESULT) return
            val raw = intent.getStringExtra(ScreenCaptureService.EXTRA_VISION_JSON) ?: return
            try {
                val vision = JSONObject(raw)
                val count = vision.optInt("detectedCandles", 0)
                val up = vision.optInt("upCandles", 0)
                val down = vision.optInt("downCandles", 0)
                val bias = vision.optString("visualBias", "WAIT")
                val quality = vision.optString("quality", "LOW")
                latestVisualSummary = "SCREEN CHART: $bias | candles $count | UP $up / DOWN $down | $quality"
                detailText?.text = latestVisualSummary + "\n" + (detailText?.text?.toString() ?: "")
                statusText?.text = if (quality == "USABLE") "QUOTEX VISUAL CANDLE READER • ACTIVE" else "QUOTEX CHART VISION • LOW VISIBILITY"
            } catch (_: Exception) {
                latestVisualSummary = "Chart vision: unable to read this frame"
            }
        }
    }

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
            val signalMode = getSharedPreferences("trs_settings", MODE_PRIVATE).getString("signal_mode", "LIVE") ?: "LIVE"
            val interval = if (signalMode == "PRIVATE") PRIVATE_REFRESH_INTERVAL else LIVE_REFRESH_INTERVAL
            mainHandler.postDelayed(this, interval)
        }
    }

    override fun onCreate() {
        super.onCreate()

        windowManager =
            getSystemService(WINDOW_SERVICE) as WindowManager

        createNotificationChannel()
        registerChartVisionReceiver()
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

    private fun registerChartVisionReceiver() {
        if (visionReceiverRegistered) return
        val filter = IntentFilter(ScreenCaptureService.ACTION_VISION_RESULT)
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(chartVisionReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                registerReceiver(chartVisionReceiver, filter)
            }
            visionReceiverRegistered = true
        } catch (_: Exception) {
            visionReceiverRegistered = false
        }
    }
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "TRS Floating Scanner",
                NotificationManager.IMPORTANCE_MIN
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
                .setSilent(true)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("TRS SHANTO BOT")
                .setContentText("REAL MARKET Scanner চলছে")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setOngoing(true)
                .setSilent(true)
                .build()
        }
    }

    private fun createFloatingWindow(): Boolean {
        val density = resources.displayMetrics.density

        fun dp(value: Int): Int =
            (value * density).toInt()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(13), dp(14), dp(13))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.rgb(7, 24, 57),
                    Color.rgb(31, 28, 83),
                    Color.rgb(12, 47, 75)
                )
            ).apply {
                cornerRadius = dp(20).toFloat()
                setStroke(dp(2), Color.rgb(63, 218, 255))
            }
            elevation = dp(22).toFloat()
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(9), dp(5), dp(7), dp(5))
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.rgb(0, 174, 205), Color.rgb(83, 48, 184))
            ).apply {
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.rgb(130, 238, 255))
            }
            elevation = dp(6).toFloat()
        }

        val title = makeText(
            "♛  TRS PREMIUM AI  ♛",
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
        val minimize = makeText("−", 22, Color.WHITE).apply { gravity = Gravity.CENTER }
        header.addView(minimize, LinearLayout.LayoutParams(dp(35), dp(32)))
        minimize.setOnClickListener { showCompact() }

        container.addView(header)

        container.addView(
            makeText(
                "✦  REAL MARKET  •  LIVE SCANNER  ✦",
                10,
                Color.rgb(111, 232, 255)
            ).apply {
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(0, dp(9), 0, dp(5))
            }
        )

        pairText = makeText(
            "Connecting to market...",
            14,
            Color.WHITE
        ).apply {
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(5), dp(8), dp(5), dp(8))
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.rgb(25, 55, 104), Color.rgb(39, 39, 104))
            ).apply {
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.rgb(70, 160, 225))
            }
        }

        container.addView(pairText)

        tradeDurationText = makeText(
            "⏱  TRADE: 1 MIN  •  BANGLADESH UTC+6",
            11,
            Color.rgb(119, 255, 202)
        ).apply {
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(7), dp(4), dp(7))
        }
        container.addView(tradeDurationText)

        candleCountdownText = makeText(
            "⌛ NEXT 1M CANDLE: --:--",
            14,
            Color.rgb(255, 224, 105)
        ).apply {
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(5), dp(9), dp(5), dp(9))
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.rgb(112, 61, 12), Color.rgb(104, 42, 80))
            ).apply {
                cornerRadius = dp(11).toFloat()
                setStroke(dp(1), Color.rgb(255, 205, 89))
            }
            elevation = dp(5).toFloat()
        }
        container.addView(candleCountdownText)

        signalText = makeText(
            "WAIT",
            32,
            Color.rgb(255, 238, 120)
        ).apply {
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(112, 79, 12), Color.rgb(83, 47, 20))
            ).apply {
                cornerRadius = dp(15).toFloat()
                setStroke(dp(2), Color.rgb(255, 211, 87))
            }
            elevation = dp(9).toFloat()
        }

        container.addView(signalText)

        detailText = makeText(
            "Waiting for market data",
            11,
            Color.rgb(221, 235, 255)
        ).apply {
            setPadding(dp(8), dp(7), dp(8), dp(7))
        }

        container.addView(detailText)

        statusText = makeText(
            "● CONNECTING...",
            10,
            Color.rgb(89, 226, 255)
        ).apply {
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, dp(5), 0, dp(2))
        }

        container.addView(statusText)

        val footer = makeText(
            "◆  NO AUTO TRADE  •  DRAG TO MOVE  ◆",
            9,
            Color.rgb(162, 177, 215)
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

        val mini = makeText("♛", 23, Color.WHITE).apply {
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(0, 180, 150), Color.rgb(28, 55, 145))
            ).apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(2), Color.rgb(100, 240, 255))
            }
            elevation = dp(14).toFloat()
            setOnClickListener { showExpanded() }
        }
        val miniParams = WindowManager.LayoutParams(
            dp(58), dp(58),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.END; x = dp(12); y = dp(150) }
        var miniDownX = 0f
        var miniDownY = 0f
        var miniStartX = 0
        var miniStartY = 0
        var miniDragged = false
        mini.setOnTouchListener { view, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    miniDownX = event.rawX; miniDownY = event.rawY
                    miniStartX = miniParams.x; miniStartY = miniParams.y
                    miniDragged = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (miniDownX - event.rawX).toInt()
                    val dy = (event.rawY - miniDownY).toInt()
                    if (kotlin.math.abs(dx) > dp(5) || kotlin.math.abs(dy) > dp(5)) miniDragged = true
                    miniParams.x = miniStartX + dx
                    miniParams.y = miniStartY + dy
                    try { windowManager.updateViewLayout(view, miniParams) } catch (_: Exception) { }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!miniDragged) showExpanded()
                    true
                }
                else -> true
            }
        }

        return try {
            floatingParams = params
            compactView = mini
            windowManager.addView(mini, miniParams)
            compactMode = true
            floatingView = container
            true
        } catch (_: Exception) {
            floatingView = null
            compactView = null
            false
        }
    }

    private fun showCompact() {
        try {
            floatingView?.let { if (it.isAttachedToWindow) windowManager.removeView(it) }
            val mini = compactView ?: return
            if (!mini.isAttachedToWindow) {
                val d = resources.displayMetrics.density
                val p = WindowManager.LayoutParams(
                    (58 * d).toInt(), (58 * d).toInt(),
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    PixelFormat.TRANSLUCENT
                ).apply { gravity = Gravity.TOP or Gravity.END; x = (12 * d).toInt(); y = (150 * d).toInt() }
                windowManager.addView(mini, p)
            }
            compactMode = true
        } catch (_: Exception) { }
    }

    private fun showExpanded() {
        try {
            compactView?.let { if (it.isAttachedToWindow) windowManager.removeView(it) }
            val full = floatingView ?: return
            val p = floatingParams ?: return
            if (!full.isAttachedToWindow) windowManager.addView(full, p)
            compactMode = false
        } catch (_: Exception) { }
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
                val prefs = getSharedPreferences("trs_settings", MODE_PRIVATE)
                val backend = (prefs.getString("backend_url", BASE_URL) ?: BASE_URL).trim().trimEnd('/')
                val timeframe = prefs.getString("timeframe", TIMEFRAME) ?: TIMEFRAME
                val mode = prefs.getString("market_mode", "REAL") ?: "REAL"
                val encodedTimeframe = URLEncoder.encode(timeframe, "UTF-8")

                val endpoint =
                    "$backend/api/scanner" +
                    "?marketMode=$mode" +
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
        val selectedMode = getSharedPreferences("trs_settings", MODE_PRIVATE).getString("market_mode", "REAL") ?: "REAL"
        val modeLabel = if (selectedMode == "OTC") "QUOTEX OTC" else "REAL MARKET"
        pairText?.text = "$modeLabel • $pair • CANDLE: $TIMEFRAME • BANGLADESH TIME UTC+6"
        tradeDurationText?.text = "TRADE DURATION: 1 MIN"

        signalText?.text = signal

        signalText?.setTextColor(Color.WHITE)
        signalText?.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            if (signal == "UP") intArrayOf(Color.rgb(0, 190, 126), Color.rgb(0, 92, 110))
            else intArrayOf(Color.rgb(225, 53, 83), Color.rgb(113, 24, 87))
        ).apply {
            cornerRadius = resources.displayMetrics.density * 15
            setStroke((resources.displayMetrics.density * 2).toInt(), if (signal == "UP") Color.rgb(112, 255, 207) else Color.rgb(255, 142, 168))
        }

        val confidenceText =
            String.format("%.1f%%", confidence)

        detailText?.text =
            "SCREEN CHART: $latestVisualSummary\nConfidence: $confidenceText\n" +
            "Price: $price\n" +
            "UP votes: $upVotes | DOWN votes: $downVotes"

        statusText?.text =
            "$modeLabel • Scanner result"
    }

    private fun showWait(message: String) {
        val selectedMode = getSharedPreferences("trs_settings", MODE_PRIVATE).getString("market_mode", "REAL") ?: "REAL"
        val modeLabel = if (selectedMode == "OTC") "QUOTEX OTC" else "REAL MARKET"
        pairText?.text = "$modeLabel • CANDLE: $TIMEFRAME • BANGLADESH TIME UTC+6"
        tradeDurationText?.text = "TRADE DURATION: 1 MIN"

        signalText?.text = "WAIT"
        signalText?.setTextColor(Color.rgb(255, 238, 120))
        signalText?.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.rgb(112, 79, 12), Color.rgb(83, 47, 20))
        ).apply {
            cornerRadius = resources.displayMetrics.density * 15
            setStroke((resources.displayMetrics.density * 2).toInt(), Color.rgb(255, 211, 87))
        }

        detailText?.text = "$latestVisualSummary\n$message"
        statusText?.text = "$modeLabel • No confirmed direction"
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        running = false
        mainHandler.removeCallbacksAndMessages(null)
        if (visionReceiverRegistered) {
            try { unregisterReceiver(chartVisionReceiver) } catch (_: Exception) { }
            visionReceiverRegistered = false
        }

        try { floatingView?.let { if (it.isAttachedToWindow) windowManager.removeView(it) } } catch (_: Exception) { }
        try { compactView?.let { if (it.isAttachedToWindow) windowManager.removeView(it) } } catch (_: Exception) { }
        floatingView = null
        compactView = null

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }
}

