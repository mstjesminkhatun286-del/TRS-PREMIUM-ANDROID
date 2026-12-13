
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

        private const val TRADE_DURATION = "1m"
        private const val SCAN_LIMIT = 1
        private const val LIVE_REFRESH_INTERVAL = 2500L
        private const val PRIVATE_REFRESH_INTERVAL = 5000L
    }

    private lateinit var windowManager: WindowManager

    private fun selectedTimeframe(): String = getSharedPreferences("trs_settings", MODE_PRIVATE)
        .getString("timeframe", "1m")?.takeIf { it in setOf("1m", "3m", "5m", "10m", "15m", "30m", "45m", "1h") } ?: "1m"

    private fun timeframeMillis(): Long = when (selectedTimeframe()) {
        "3m" -> 3L * 60_000L
        "5m" -> 5L * 60_000L
        "10m" -> 10L * 60_000L
        "15m" -> 15L * 60_000L
        "30m" -> 30L * 60_000L
        "45m" -> 45L * 60_000L
        "1h" -> 60L * 60_000L
        else -> 60_000L
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    private var floatingView: LinearLayout? = null
    private var compactView: TextView? = null
    private var floatingParams: WindowManager.LayoutParams? = null
    private var compactMode = true
    private var signalText: TextView? = null
    private var pairText: TextView? = null
    private var candleCountdownText: TextView? = null
    private var tradeDurationText: TextView? = null
    private var signalDetailText: TextView? = null
    @Volatile private var latestVisualSummary = "Chart vision waiting for Quotex screen"
    @Volatile private var detectedPair = ""
    @Volatile private var detectedMode = "UNKNOWN"
    @Volatile private var identityReady = false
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
                val identity = vision.optJSONObject("marketIdentity")
                val recognized = identity?.optBoolean("recognized", false) == true
                val pair = if (recognized) identity?.optString("pair", "") ?: "" else ""
                val mode = if (recognized) identity?.optString("marketMode", "UNKNOWN") ?: "UNKNOWN" else "UNKNOWN"
                val ready = recognized && pair.isNotBlank() && mode in setOf("REAL", "OTC")
                if (pair != detectedPair || mode != detectedMode || ready != identityReady) {
                    detectedPair = pair
                    detectedMode = mode
                    identityReady = ready
                    mainHandler.post {
                        if (running) {
                            if (ready) showWait("Market changed. Validating fresh data.", pair, mode)
                            else showWait("Market identity unclear. No signal.")
                        }
                    }
                }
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
                "✦  LIVE CHART ANALYZER  ✦",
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

        signalDetailText = makeText("Waiting for validated market data...", 11, Color.rgb(188, 220, 245)).apply {
            gravity = Gravity.CENTER
            setPadding(dp(6), dp(7), dp(6), dp(3))
            maxLines = 3
        }
        container.addView(signalDetailText)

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
        thread(name = "TRS-Strict-Market-Scan") {
            var connection: HttpURLConnection? = null
            try {
                val prefs = getSharedPreferences("trs_settings", MODE_PRIVATE)
                val backend = (prefs.getString("backend_url", BASE_URL) ?: BASE_URL).trim().trimEnd('/')
                val signalMode = prefs.getString("signal_mode", "LIVE") ?: "LIVE"

                if (signalMode == "LIVE") {
                    val pairAtStart = detectedPair
                    val modeAtStart = detectedMode
                    if (!identityReady || pairAtStart.isBlank() || modeAtStart !in setOf("REAL", "OTC")) {
                        mainHandler.post { if (running) showWait("Quotex pair / REAL-OTC not recognized.") }
                        return@thread
                    }

                    var apiPair = pairAtStart
                    if (modeAtStart == "OTC") {
                        val catalogConnection = URL(backend + "/api/pairs?marketMode=OTC").openConnection() as HttpURLConnection
                        try {
                            catalogConnection.connectTimeout = 15000
                            catalogConnection.readTimeout = 30000
                            if (catalogConnection.responseCode != 200) throw Exception("OTC pair catalogue unavailable")
                            val catalog = JSONObject(catalogConnection.inputStream.bufferedReader().use { it.readText() })
                            val pairs = catalog.optJSONArray("pairs") ?: throw Exception("OTC catalogue empty")
                            val target = pairAtStart.replace("/", "").replace("-", "").replace("_", "").uppercase()
                            var match = ""
                            for (i in 0 until pairs.length()) {
                                val item = pairs.optJSONObject(i) ?: continue
                                val id = item.optString("id", "")
                                val normalized = id.uppercase().replace("OTC", "").replace("/", "").replace("-", "").replace("_", "")
                                if (normalized == target && item.optBoolean("open", true)) {
                                    match = id
                                    break
                                }
                            }
                            if (match.isBlank()) throw Exception("This OTC pair is not in the verified provider catalogue")
                            apiPair = match
                        } finally {
                            catalogConnection.disconnect()
                        }
                    }

                    val queryPair = URLEncoder.encode(apiPair, "UTF-8")
                    val url = backend + "/api/analyze?marketMode=" + modeAtStart + "&pair=" + queryPair + "&timeframe=" + selectedTimeframe() + "&count=120"
                    connection = URL(url).openConnection() as HttpURLConnection
                    connection.requestMethod = "GET"
                    connection.connectTimeout = 20000
                    connection.readTimeout = 90000
                    connection.setRequestProperty("Accept", "application/json")
                    if (connection.responseCode != 200) throw Exception("Market data HTTP " + connection.responseCode)
                    val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                    if (!json.optBoolean("connected", false)) throw Exception(json.optString("error", "Live data unavailable"))
                    if (json.optString("marketMode") != modeAtStart || json.optString("pair") != apiPair) throw Exception("Market identity mismatch")
                    if (json.optInt("candleCount", 0) < 55) throw Exception("Insufficient candle history")
                    val candles = json.optJSONArray("candles") ?: throw Exception("Candles missing")
                    if (candles.length() < 55) throw Exception("Insufficient candles")
                    val lastCandle = candles.optJSONObject(candles.length() - 1) ?: throw Exception("Last candle invalid")
                    val lastTime = lastCandle.optLong("time", 0L)
                    val age = System.currentTimeMillis() / 1000L - lastTime
                    if (lastTime <= 0L || age > (timeframeMillis() / 1000L + 180L) || age < -30L) throw Exception("Candle feed is stale or timestamp invalid")

                    val analysis = json.optJSONObject("analysis") ?: throw Exception("Analysis missing")
                    val signal = analysis.optString("signal", "WAIT").uppercase()
                    val confidence = analysis.optDouble("confidence", 0.0)
                    val upVotes = analysis.optDouble("upVotes", 0.0)
                    val downVotes = analysis.optDouble("downVotes", 0.0)
                    val filters = analysis.optJSONObject("filters")
                    val valid = signal in setOf("UP", "DOWN") &&
                        confidence >= 68.0 &&
                        kotlin.math.abs(upVotes - downVotes) >= 2.2 &&
                        filters?.optBoolean("lowVolatility", false) != true &&
                        filters?.optBoolean("momentumExhaustion", false) != true

                    mainHandler.post {
                        if (!running) return@post
                        if (!identityReady || detectedPair != pairAtStart || detectedMode != modeAtStart) {
                            showWait("Market changed during analysis. Rechecking.")
                        } else if (valid) {
                            showSignal(pairAtStart, signal, confidence, analysis.optString("price", ""), upVotes.toInt(), downVotes.toInt(), modeAtStart)
                        } else {
                            showWait("No high-agreement setup. Wait.", pairAtStart, modeAtStart)
                        }
                    }
                    return@thread
                }

                // PRIVATE mode reads the latest server-validated snapshot.
                // The backend scheduler performs quota-limited REAL pair scans;
                // this client only refreshes the cached result and never starts extra provider scans.
                val endpoint = backend + "/api/private-signal"
                connection = URL(endpoint).openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.connectTimeout = 15000
                connection.readTimeout = 25000
                connection.setRequestProperty("Accept", "application/json")
                if (connection.responseCode != 200) throw Exception("Private signal HTTP " + connection.responseCode)
                val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                val stale = json.optBoolean("stale", true)
                val signal = json.optString("signal", "WAIT").uppercase()
                val confidence = json.optDouble("confidence", 0.0)
                val pair = json.optString("pair", "")
                val price = json.optString("price", "")
                val scannedPairs = json.optInt("scannedPairs", 0)
                val totalPairs = json.optInt("totalPairs", 0)
                val results = json.optJSONArray("results")
                var matchingResultFound = false
                if (results != null) {
                    for (index in 0 until results.length()) {
                        val item = results.optJSONObject(index) ?: continue
                        if (item.optString("pair") == pair &&
                            item.optString("signal").uppercase() == signal &&
                            item.optDouble("confidence", 0.0) >= 68.0) {
                            matchingResultFound = true
                            break
                        }
                    }
                }
                val valid = !stale &&
                    signal in setOf("UP", "DOWN") &&
                    confidence >= 68.0 &&
                    pair.isNotBlank() &&
                    price.isNotBlank() &&
                    scannedPairs > 0 &&
                    totalPairs >= 22 &&
                    matchingResultFound

                mainHandler.post {
                    if (!running) return@post
                    if (valid) {
                        showSignal(pair, signal, confidence, price, 0, 0, "REAL", true)
                    } else {
                        val detail = when {
                            stale -> "Private scan snapshot is stale. Waiting for a fresh server scan."
                            scannedPairs <= 0 -> "No completed REAL MARKET scan is available yet."
                            totalPairs < 22 -> "Server scan coverage is incomplete. No signal."
                            !matchingResultFound -> "Signal did not match its scanned-pair result. Rechecking."
                            else -> "No validated private setup. WAIT."
                        }
                        showWait(detail, pair, "REAL")
                    }
                }
            } catch (e: Exception) {
                mainHandler.post { if (running) showWait(e.message ?: "Live data unavailable.") }
            } finally {
                connection?.disconnect()
                isRequestRunning = false
            }
        }
    }

    private fun updateCandleCountdown() {
        val candleMillis = timeframeMillis()
        val now = System.currentTimeMillis()
        val remaining = candleMillis - (now % candleMillis)
        val totalSeconds = (remaining + 999L) / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        candleCountdownText?.text = String.format(
            java.util.Locale.US,
            "NEXT ${selectedTimeframe().uppercase()} CANDLE IN: %02d:%02d",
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
        downVotes: Int,
        marketMode: String,
        privateSignal: Boolean = false
    ) {
        val modeLabel = if (marketMode == "OTC") "QUOTEX OTC" else "REAL MARKET"
        pairText?.text = "$modeLabel • $pair • CANDLE: ${selectedTimeframe()} • BANGLADESH TIME UTC+6"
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

        val scoreText = String.format(java.util.Locale.US, "%.1f", confidence)
        val priceText = if (price.isNotBlank()) " • PRICE: $price" else ""
        val voteText = if (upVotes + downVotes > 0) " • UP/DOWN VOTES: $upVotes/$downVotes" else ""
        signalDetailText?.text = if (privateSignal) {
            "NEXT 1M CANDLE ESTIMATE • AGREEMENT SCORE: $scoreText/100$priceText"
        } else {
            "SETUP SCORE: $scoreText/100$priceText$voteText"
        }
        signalDetailText?.setTextColor(Color.rgb(170, 255, 220))
    }

    private fun showWait(message: String, pairOverride: String = "", modeOverride: String = "") {
        val modeLabel = when (modeOverride) {
            "OTC" -> "QUOTEX OTC"
            "REAL" -> "REAL MARKET"
            else -> "MARKET UNKNOWN"
        }
        val pairLabel = if (pairOverride.isNotBlank()) pairOverride + " • " else ""
        pairText?.text = "$modeLabel • $pairLabel CANDLE: ${selectedTimeframe()} • BANGLADESH TIME UTC+6"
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
        signalDetailText?.text = message
        signalDetailText?.setTextColor(Color.rgb(255, 220, 145))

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

