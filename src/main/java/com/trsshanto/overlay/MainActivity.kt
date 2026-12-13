package com.trsshanto.overlay

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var backendInput: EditText
    private lateinit var timeframeSpinner: Spinner
    private lateinit var marketModeSpinner: Spinner
    private val defaultBackend = "https://trs-premium-ai-bot.onrender.com"
    private val captureRequestCode = 7402
    private val overlayRequestCode = 7403
    private var startupCaptureRequested = false
    private var startupServicesStarted = false

    private val navy = Color.rgb(7, 12, 28)
    private val cyan = Color.rgb(42, 220, 255)
    private val white = Color.WHITE

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createDashboard()
        // Auto-start the live chart analyzer on app launch. Android still requires
        // the user to approve Overlay and MediaProjection permissions.
        window.decorView.post { beginAutomaticStartup() }
    }

    private fun createDashboard() {
        // Internal defaults are retained for the existing services; they are not shown as settings.
        backendInput = EditText(this).apply { setText(defaultBackend) }
        timeframeSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_item, listOf("1m", "3m", "5m", "10m", "15m", "30m", "45m", "1h"))
            setSelection(0)
        }
        marketModeSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_item, listOf("REAL MARKET", "QUOTEX OTC"))
            val savedMode = getSharedPreferences("trs_settings", MODE_PRIVATE)
                .getString("market_mode", "OTC") ?: "OTC"
            setSelection(if (savedMode == "OTC") 1 else 0)
            getSharedPreferences("trs_settings", MODE_PRIVATE).edit()
                .putString("market_mode", savedMode)
                .apply()
        }

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(24), dp(20), dp(28))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(5, 10, 27), Color.rgb(15, 24, 52), Color.rgb(7, 12, 28))
            )
        }

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(20), dp(16), dp(20))
            background = panelBackground(
                intArrayOf(Color.rgb(24, 61, 112), Color.rgb(22, 32, 76), Color.rgb(45, 24, 91)),
                Color.rgb(63, 208, 255)
            )
            elevation = dp(12).toFloat()
        }
        hero.addView(HackerHeroView(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(148)))
        hero.addView(makeText("TRS PREMIUM AI BOT", 25f, white, true, Gravity.CENTER), matchWrap())
        hero.addView(makeText("TWO INTELLIGENT MODES", 11f, cyan, true, Gravity.CENTER), matchWrap())
        page.addView(hero, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(24)
        })

        val liveCard = makeCard()
        liveCard.addView(makeText("①  LIVE CHART ANALYZER", 18f, Color.rgb(85, 245, 190), true, Gravity.CENTER), matchWrap())
        liveCard.addView(makeText("Quotex REAL MARKET অথবা OTC—তুমি যে চার্ট খুলবে, স্ক্রিন ক্যাপচার করে সেটিই বিশ্লেষণ করবে।", 13f, white, false, Gravity.CENTER).apply {
            setPadding(0, dp(10), 0, dp(12))
        }, matchWrap())
        liveCard.addView(makeLabel("QUOTEX MARKET MODE"))
        liveCard.addView(marketModeSpinner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { bottomMargin = dp(8) })
        liveCard.addView(makeLabel("CHART ANALYSIS TIMEFRAME"))
        liveCard.addView(timeframeSpinner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply { bottomMargin = dp(10) })
        liveCard.addView(makeActionButton("▶  START LIVE CHART ANALYZER", intArrayOf(Color.rgb(0, 175, 125), Color.rgb(0, 100, 88))) {
            getSharedPreferences("trs_settings", MODE_PRIVATE).edit()
                .putString("backend_url", defaultBackend)
                .putString("timeframe", timeframeSpinner.selectedItem?.toString() ?: "1m")
                .putString("market_mode", if (marketModeSpinner.selectedItemPosition == 1) "OTC" else "REAL")
                .putString("signal_mode", "LIVE")
                .apply()
            if (!Settings.canDrawOverlays(this)) checkOverlayPermission() else requestScreenCapture()
        })
        page.addView(liveCard, cardParams())

        val privateCard = makeCard()
        privateCard.addView(makeText("②  PRIVATE AI SIGNAL", 18f, Color.rgb(102, 190, 255), true, Gravity.CENTER), matchWrap())
        privateCard.addView(makeText("সার্ভার প্রতি ৫ মিনিটে ২টি REAL MARKET পেয়ার পরীক্ষা করে; যাচাইকৃত সেটআপ পেলে সিগন্যাল, না হলে WAIT। ফ্রি ডেটা সীমা রক্ষা করে ২২টি পেয়ার ঘুরে পরীক্ষা করতে প্রায় ৫৫ মিনিট লাগতে পারে।", 13f, white, false, Gravity.CENTER).apply {
            setPadding(0, dp(10), 0, dp(12))
        }, matchWrap())
        privateCard.addView(makeActionButton("✦  START PRIVATE AI SIGNAL", intArrayOf(Color.rgb(37, 105, 205), Color.rgb(48, 48, 145))) {
            marketModeSpinner.setSelection(0)
            getSharedPreferences("trs_settings", MODE_PRIVATE).edit()
                .putString("backend_url", defaultBackend)
                .putString("timeframe", "1m")
                .putString("market_mode", "REAL")
                .putString("signal_mode", "PRIVATE")
                .apply()
            startScanner()
        })
        page.addView(privateCard, cardParams())

        page.addView(makeText(
            "LIVE CHART: screen-capture permission required\nPRIVATE SIGNAL: REAL MARKET only • result refresh every 5 seconds; server scans 2 of 22 pairs per 5-minute cycle (full rotation target ~55 minutes; quota protected)\nNO AUTO TRADING • Signals are analytical estimates, not guarantees.",
            11f, Color.rgb(174, 190, 216), false, Gravity.CENTER
        ).apply { setPadding(dp(8), dp(12), dp(8), dp(8)) }, matchWrap())

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(page)
        }
        setContentView(scroll)
    }

    private inner class HackerHeroView : View(this@MainActivity) {
        private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
        private val shape = Paint(Paint.ANTI_ALIAS_FLAG)
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(70, 226, 255)
            textSize = dp(10).toFloat()
            typeface = Typeface.DEFAULT_BOLD
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            glow.shader = android.graphics.LinearGradient(0f, 0f, w, h,
                intArrayOf(Color.rgb(5, 18, 49), Color.rgb(20, 18, 65), Color.rgb(4, 36, 58)),
                null, android.graphics.Shader.TileMode.CLAMP)
            canvas.drawRoundRect(RectF(0f, 0f, w, h), dp(14).toFloat(), dp(14).toFloat(), glow)
            glow.shader = null
            glow.color = Color.rgb(0, 170, 255)
            glow.style = Paint.Style.STROKE
            glow.strokeWidth = dp(2).toFloat()
            canvas.drawRoundRect(RectF(1f, 1f, w - 1f, h - 1f), dp(14).toFloat(), dp(14).toFloat(), glow)
            glow.style = Paint.Style.FILL

            // Subtle market grid and candle chart
            glow.color = Color.argb(55, 50, 190, 255)
            glow.strokeWidth = 1f
            for (i in 1..5) canvas.drawLine(w * i / 6f, dp(8).toFloat(), w * i / 6f, h - dp(8).toFloat(), glow)
            for (i in 1..3) canvas.drawLine(dp(8).toFloat(), h * i / 4f, w - dp(8), h * i / 4f, glow)
            val candleX = floatArrayOf(.72f, .78f, .84f, .90f, .95f)
            val candleY = floatArrayOf(.62f, .50f, .56f, .34f, .25f)
            for (i in candleX.indices) {
                val x = w * candleX[i]
                val y = h * candleY[i]
                glow.color = if (i % 2 == 0) Color.rgb(0, 245, 150) else Color.rgb(255, 65, 105)
                glow.strokeWidth = dp(2).toFloat()
                canvas.drawLine(x, y - dp(16), x, y + dp(18), glow)
                canvas.drawRect(x - dp(4), y - dp(7), x + dp(4), y + dp(8), glow)
            }

            // Hooded cyber analyst silhouette
            val cx = w * .34f
            val head = Path().apply {
                moveTo(cx - dp(55), h * .78f)
                lineTo(cx - dp(48), h * .30f)
                quadTo(cx, -dp(8).toFloat(), cx + dp(48), h * .30f)
                lineTo(cx + dp(55), h * .78f)
                close()
            }
            shape.color = Color.rgb(4, 8, 24)
            canvas.drawPath(head, shape)
            shape.color = Color.rgb(10, 23, 55)
            canvas.drawOval(RectF(cx - dp(34), h * .17f, cx + dp(34), h * .70f), shape)
            shape.color = Color.rgb(1, 5, 18)
            canvas.drawOval(RectF(cx - dp(27), h * .34f, cx + dp(27), h * .59f), shape)
            glow.color = Color.rgb(0, 224, 255)
            glow.strokeWidth = dp(2).toFloat()
            canvas.drawLine(cx - dp(22), h * .46f, cx - dp(5), h * .48f, glow)
            canvas.drawLine(cx + dp(5), h * .48f, cx + dp(22), h * .46f, glow)

            // Laptop with chart mark
            shape.color = Color.rgb(13, 27, 62)
            canvas.drawRoundRect(RectF(cx - dp(55), h * .67f, cx + dp(55), h * .94f), dp(5).toFloat(), dp(5).toFloat(), shape)
            glow.color = Color.rgb(0, 192, 255)
            glow.style = Paint.Style.STROKE
            glow.strokeWidth = dp(2).toFloat()
            canvas.drawRoundRect(RectF(cx - dp(55), h * .67f, cx + dp(55), h * .94f), dp(5).toFloat(), dp(5).toFloat(), glow)
            glow.style = Paint.Style.FILL
            val chart = Path().apply {
                moveTo(cx - dp(34), h * .87f); lineTo(cx - dp(18), h * .81f)
                lineTo(cx - dp(4), h * .84f); lineTo(cx + dp(13), h * .75f)
                lineTo(cx + dp(31), h * .77f)
            }
            glow.style = Paint.Style.STROKE
            glow.strokeWidth = dp(2).toFloat()
            canvas.drawPath(chart, glow)
            glow.style = Paint.Style.FILL
            canvas.drawText("LIVE MARKET SCAN", w * .68f, h * .88f, textPaint)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun matchWrap() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    private fun cardParams() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        bottomMargin = dp(16)
    }

    private fun panelBackground(colors: IntArray, stroke: Int) = GradientDrawable(
        GradientDrawable.Orientation.TL_BR, colors
    ).apply {
        cornerRadius = dp(18).toFloat()
        setStroke(dp(1), stroke)
    }

    private fun makeCard() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(16))
        background = panelBackground(
            intArrayOf(Color.rgb(25, 39, 69), Color.rgb(15, 25, 49)),
            Color.rgb(65, 111, 158)
        )
        elevation = dp(7).toFloat()
    }

    private fun sectionTitle(value: String) = makeText(value, 14f, cyan, true, Gravity.START).apply {
        setPadding(dp(4), dp(2), dp(4), dp(10))
    }

    private fun makeText(value: String, size: Float, color: Int, bold: Boolean, gravityValue: Int) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            gravity = gravityValue
            if (bold) typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(2), 0, dp(2))
        }

    private fun makeLabel(value: String) = makeText(value, 11f, Color.rgb(96, 222, 255), true, Gravity.START).apply {
        setPadding(0, dp(12), 0, dp(7))
    }

    private fun inputBackground() = GradientDrawable().apply {
        setColor(Color.rgb(10, 20, 42))
        cornerRadius = dp(10).toFloat()
        setStroke(dp(1), Color.rgb(70, 147, 193))
    }

    private fun makeStatusLine(left: String, right: String, statusColor: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(makeText(left, 13f, white, true, Gravity.START), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(makeText(right, 11f, statusColor, true, Gravity.END))
    }

    private fun makeActionButton(value: String, colors: IntArray, action: () -> Unit): TextView {
        return TextView(this).apply {
            text = value
            textSize = 13f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            isClickable = true
            isFocusable = true
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = panelBackground(colors, Color.rgb(135, 208, 245))
            elevation = dp(5).toFloat()
            contentDescription = value
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)).apply {
                setMargins(0, dp(7), 0, dp(5))
            }
        }
    }

    private fun beginAutomaticStartup() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "প্রথমে Overlay permission দিন; তারপর Screen Capture অনুমতি চাইবে।", Toast.LENGTH_LONG).show()
            checkOverlayPermission()
            return
        }
        requestStartupCaptureOnce()
    }

    private fun requestStartupCaptureOnce() {
        if (startupCaptureRequested || startupServicesStarted || isFinishing) return
        startupCaptureRequested = true
        requestScreenCapture()
    }

    private fun checkOverlayPermission() {
        if (Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Overlay Permission Already Granted", Toast.LENGTH_SHORT).show()
            requestStartupCaptureOnce()
        } else {
            startActivityForResult(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
                overlayRequestCode
            )
        }
    }

    private fun startScanner() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "আগে Overlay Permission দিন", Toast.LENGTH_LONG).show()
            checkOverlayPermission()
            return
        }
        try {
            val prefs = getSharedPreferences("trs_settings", MODE_PRIVATE)
            val backend = backendInput.text.toString().trim().ifBlank { defaultBackend }
            val timeframe = timeframeSpinner.selectedItem?.toString() ?: "1m"
            val marketMode = if (marketModeSpinner.selectedItemPosition == 1) "OTC" else "REAL"
            prefs.edit().putString("backend_url", backend).putString("timeframe", timeframe).putString("market_mode", marketMode).apply()
            val intent = Intent(this, ScannerService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "Scanner error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun requestScreenCapture() {
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), captureRequestCode)
    }

    @Deprecated("Deprecated by Android; retained for compatibility with the current project")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == overlayRequestCode) {
            if (Settings.canDrawOverlays(this)) requestStartupCaptureOnce()
            else Toast.makeText(this, "Overlay permission না দিলে floating scanner চালু হবে না।", Toast.LENGTH_LONG).show()
            return
        }
        if (requestCode != captureRequestCode) return
        if (resultCode != Activity.RESULT_OK || data == null) {
            Toast.makeText(this, "Screen capture অনুমতি দেওয়া হয়নি; স্বয়ংক্রিয় chart capture চালু হয়নি।", Toast.LENGTH_LONG).show()
            startupCaptureRequested = false
            return
        }
        try {
            val serviceIntent = Intent(this, ScreenCaptureService::class.java).apply {
                putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
                putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(serviceIntent) else startService(serviceIntent)
            startupServicesStarted = true
            startScanner()
            Toast.makeText(this, "Screen capture ও নির্বাচিত Market Mode scanner চালু হয়েছে।", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            startupServicesStarted = false
            Toast.makeText(this, "Capture start error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun stopScreenCapture() {
        val stopIntent = Intent(this, ScreenCaptureService::class.java).apply {
            action = ScreenCaptureService.ACTION_STOP
        }
        try {
            startService(stopIntent)
            stopService(Intent(this, ScannerService::class.java))
            startupServicesStarted = false
            Toast.makeText(this, "Capture ও scanner বন্ধের নির্দেশ পাঠানো হয়েছে।", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Stop error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onDestroy() {
        if (isFinishing) {
            stopService(Intent(this, ScreenCaptureService::class.java).apply { action = ScreenCaptureService.ACTION_STOP })
            stopService(Intent(this, ScannerService::class.java))
        }
        super.onDestroy()
    }
}
