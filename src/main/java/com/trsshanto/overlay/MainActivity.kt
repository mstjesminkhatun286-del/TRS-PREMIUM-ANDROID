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
        beginAutomaticStartup()
    }

    private fun createDashboard() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(28))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(5, 10, 27), Color.rgb(15, 24, 52), Color.rgb(7, 12, 28))
            )
        }

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(22), dp(18), dp(22))
            background = panelBackground(
                intArrayOf(Color.rgb(24, 61, 112), Color.rgb(22, 32, 76), Color.rgb(45, 24, 91)),
                Color.rgb(63, 208, 255)
            )
            elevation = dp(12).toFloat()
        }
        hero.addView(HackerHeroView(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(148)))
        hero.addView(makeText("⌁  MARKET HACKER  •  AI ANALYSIS  ⌁", 13f, Color.rgb(75, 231, 255), true, Gravity.CENTER), matchWrap())
        val title = makeText("TRS SHANTO BOT", 27f, white, true, Gravity.CENTER)
        title.setPadding(0, dp(7), 0, dp(3))
        hero.addView(title, matchWrap())
        hero.addView(makeText("REAL MARKET  •  QUOTEX OTC", 11f, cyan, true, Gravity.CENTER), matchWrap())
        hero.addView(makeText("SCANNING  •  CANDLE PATTERNS  •  SMART ANALYSIS", 9f, Color.LTGRAY, false, Gravity.CENTER).apply {
            setPadding(0, dp(9), 0, 0)
        }, matchWrap())
        page.addView(hero, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(18)
        })

        page.addView(sectionTitle("⚙  MARKET SETTINGS"))
        val settings = makeCard()
        settings.addView(makeLabel("BACKEND SERVER URL"))
        backendInput = EditText(this).apply {
            setText(getSharedPreferences("trs_settings", MODE_PRIVATE).getString("backend_url", defaultBackend))
            setTextColor(white)
            setHintTextColor(Color.LTGRAY)
            setSingleLine(true)
            textSize = 13f
            setPadding(dp(13), dp(8), dp(13), dp(8))
            background = inputBackground()
        }
        settings.addView(backendInput, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))
        settings.addView(makeLabel("MARKET MODE"))
        marketModeSpinner = Spinner(this).apply {
            background = inputBackground()
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        val marketModes = listOf("REAL MARKET", "QUOTEX OTC")
        val modeAdapter = object : ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, marketModes) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                return (super.getView(position, convertView, parent) as TextView).apply {
                    setTextColor(white); textSize = 14f
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                }
            }
            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                return (super.getDropDownView(position, convertView, parent) as TextView).apply {
                    setTextColor(white); setBackgroundColor(Color.rgb(24, 36, 65))
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                }
            }
        }
        marketModeSpinner.adapter = modeAdapter
        val savedMode = getSharedPreferences("trs_settings", MODE_PRIVATE).getString("market_mode", "REAL")
        marketModeSpinner.setSelection(if (savedMode == "OTC") 1 else 0)
        settings.addView(marketModeSpinner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)))
        settings.addView(makeLabel("CANDLE TIMEFRAME"))
        timeframeSpinner = Spinner(this).apply {
            background = inputBackground()
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        val timeframes = listOf("1m")
        val adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, timeframes) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                return (super.getView(position, convertView, parent) as TextView).apply {
                    setTextColor(white)
                    textSize = 14f
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                }
            }
            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                return (super.getDropDownView(position, convertView, parent) as TextView).apply {
                    setTextColor(white)
                    setBackgroundColor(Color.rgb(24, 36, 65))
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                }
            }
        }
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        timeframeSpinner.adapter = adapter
        val savedTimeframe = getSharedPreferences("trs_settings", MODE_PRIVATE).getString("timeframe", "1m")
        timeframeSpinner.setSelection(timeframes.indexOf(savedTimeframe).coerceAtLeast(0))
        settings.addView(timeframeSpinner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)))
        settings.addView(makeActionButton("✦  SAVE SETTINGS", intArrayOf(Color.rgb(25, 142, 210), Color.rgb(31, 75, 170))) {
            val backend = backendInput.text.toString().trim()
            if (!backend.startsWith("https://")) {
                Toast.makeText(this, "সঠিক HTTPS Backend URL দিন", Toast.LENGTH_LONG).show()
                return@makeActionButton
            }
            getSharedPreferences("trs_settings", MODE_PRIVATE).edit()
                .putString("backend_url", backend)
                .putString("timeframe", timeframeSpinner.selectedItem.toString())
                .putString("market_mode", if (marketModeSpinner.selectedItemPosition == 1) "OTC" else "REAL")
                .apply()
            Toast.makeText(this, "Settings saved", Toast.LENGTH_SHORT).show()
        })
        page.addView(settings, cardParams())

        page.addView(sectionTitle("🚀  SCANNER CONTROLS"))
        val controls = makeCard()
        controls.addView(makeActionButton("◈  CHECK / GRANT OVERLAY PERMISSION", intArrayOf(Color.rgb(28, 130, 165), Color.rgb(20, 74, 118))) {
            checkOverlayPermission()
        })
        controls.addView(makeActionButton("▶  START FLOATING SCANNER", intArrayOf(Color.rgb(0, 175, 125), Color.rgb(0, 100, 88))) {
            startScanner()
        })
        controls.addView(makeActionButton("▣  START SCREEN CAPTURE", intArrayOf(Color.rgb(140, 83, 220), Color.rgb(76, 48, 150))) {
            requestScreenCapture()
        })
        controls.addView(makeActionButton("■  STOP SCREEN CAPTURE", intArrayOf(Color.rgb(220, 82, 95), Color.rgb(135, 38, 70))) {
            stopScreenCapture()
        })
        page.addView(controls, cardParams())

        page.addView(sectionTitle("◉  MARKET STATUS"))
        val status = makeCard()
        status.addView(makeStatusLine("REAL MARKET", "TWELVE DATA MODE", Color.rgb(66, 235, 170)))
        val divider = View(this).apply { setBackgroundColor(Color.rgb(55, 76, 110)) }
        status.addView(divider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
            topMargin = dp(12); bottomMargin = dp(12)
        })
        status.addView(makeStatusLine("QUOTEX OTC", "OTC FEED + BACKUP", Color.rgb(255, 187, 82)))
        status.addView(makeText("Loads up to 15 verified Quotex OTC FX pairs from the provider catalogue. OTCharts is preferred when available; OTCFeed is used as a fallback. Actual pairs and live candle access depend on provider availability and limits.", 11f, Color.LTGRAY, false, Gravity.START).apply {
            setPadding(0, dp(7), 0, 0)
        }, matchWrap())
        page.addView(status, cardParams())

        val footer = makeText(
            "NO AUTO TRADING  •  SCREEN CAPTURE IS LOCAL ONLY\nOn-device Quotex candle recognition • Visual estimate, not guaranteed signals.",
            11f, Color.rgb(174, 190, 216), false, Gravity.CENTER
        )
        footer.setPadding(dp(8), dp(12), dp(8), dp(8))
        page.addView(footer, matchWrap())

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
            Toast.makeText(this, if (marketMode == "OTC") "Quotex OTC scanner started" else "Real-market scanner started", Toast.LENGTH_LONG).show()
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
