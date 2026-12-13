package com.trsshanto.overlay

import android.app.Activity
import android.content.Intent
import android.graphics.Color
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
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var backendInput: EditText
    private lateinit var timeframeSpinner: Spinner
    private val defaultBackend = "https://trs-premium-ai-bot.onrender.com"
    private val captureRequestCode = 7402
    private val overlayRequestCode = 7403
    private var startupCaptureRequested = false
    private var startupServicesStarted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createDashboard()
        beginAutomaticStartup()
    }

    private fun createDashboard() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
            setBackgroundColor(Color.rgb(9, 15, 30))
        }

        val title = TextView(this).apply {
            text = "TRS SHANTO BOT"
            textSize = 25f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        root.addView(title, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58)))

        val subtitle = TextView(this).apply {
            text = "PREMIUM REAL MARKET SCANNER"
            textSize = 12f
            setTextColor(Color.CYAN)
            gravity = Gravity.CENTER
        }
        root.addView(subtitle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(28)))

        root.addView(makeLabel("BACKEND SERVER URL"))
        backendInput = EditText(this).apply {
            setText(getSharedPreferences("trs_settings", MODE_PRIVATE).getString("backend_url", defaultBackend))
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
            setSingleLine(true)
            textSize = 14f
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setBackground(inputBackground())
        }
        root.addView(backendInput, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54)))

        root.addView(makeLabel("CANDLE TIMEFRAME"))
        timeframeSpinner = Spinner(this)
        val timeframes = listOf("1m", "3m", "5m", "10m", "15m", "20m", "30m", "45m", "1h")
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, timeframes)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        timeframeSpinner.adapter = adapter
        val savedTimeframe = getSharedPreferences("trs_settings", MODE_PRIVATE).getString("timeframe", "5m")
        timeframeSpinner.setSelection(timeframes.indexOf(savedTimeframe).coerceAtLeast(0))
        root.addView(timeframeSpinner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54)))

        root.addView(makeActionButton("SAVE SETTINGS", Color.rgb(30, 105, 180)) {
            val backend = backendInput.text.toString().trim()
            if (!backend.startsWith("https://")) {
                Toast.makeText(this, "সঠিক HTTPS Backend URL দিন", Toast.LENGTH_LONG).show()
                return@makeActionButton
            }
            getSharedPreferences("trs_settings", MODE_PRIVATE).edit()
                .putString("backend_url", backend)
                .putString("timeframe", timeframeSpinner.selectedItem.toString())
                .apply()
            Toast.makeText(this, "Settings saved", Toast.LENGTH_SHORT).show()
        })

        root.addView(makeActionButton("CHECK / GRANT OVERLAY PERMISSION", Color.rgb(35, 90, 125)) {
            checkOverlayPermission()
        })

        root.addView(makeActionButton("START FLOATING SCANNER", Color.rgb(0, 135, 85)) {
            startScanner()
        })

        root.addView(makeActionButton("START SCREEN CAPTURE", Color.rgb(120, 75, 170)) {
            requestScreenCapture()
        })

        root.addView(makeActionButton("STOP SCREEN CAPTURE", Color.rgb(150, 55, 55)) {
            stopScreenCapture()
        })

        val otcInfo = TextView(this).apply {
            text = "OTC MARKET: NOT AVAILABLE\nFree OTC live-data source is not verified."
            textSize = 12f
            setTextColor(Color.rgb(255, 190, 90))
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(8), dp(14), dp(8), dp(8))
        }
        root.addView(otcInfo, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val info = TextView(this).apply {
            text = "REAL MARKET ONLY\nNo OTC live feed • No Auto Trading\nScreen capture is local only.\nVisual AI chart interpretation is not connected yet."
            textSize = 12f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        root.addView(info, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        setContentView(root)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun inputBackground(): GradientDrawable = GradientDrawable().apply {
        setColor(Color.rgb(28, 39, 60))
        cornerRadius = dp(8).toFloat()
        setStroke(dp(1), Color.rgb(75, 115, 155))
    }

    private fun makeLabel(value: String): TextView = TextView(this).apply {
        text = value
        textSize = 12f
        setTextColor(Color.CYAN)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(18), 0, dp(8))
    }

    // Use a custom TextView instead of the Android default Button widget.
    // This prevents theme tint/text contrast issues that can hide button captions.
    private fun makeActionButton(value: String, color: Int, action: () -> Unit): TextView {
        return TextView(this).apply {
            text = value
            textSize = 14f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            textAlignment = View.TEXT_ALIGNMENT_CENTER
            isAllCaps = false
            isClickable = true
            isFocusable = true
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(color)
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.rgb(125, 190, 235))
            }
            contentDescription = value
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(58)
            ).apply {
                setMargins(0, dp(10), 0, dp(3))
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
            val timeframe = timeframeSpinner.selectedItem?.toString() ?: "5m"
            prefs.edit().putString("backend_url", backend).putString("timeframe", timeframe).apply()
            val intent = Intent(this, ScannerService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
            Toast.makeText(this, "Real-market scanner started", Toast.LENGTH_LONG).show()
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
            Toast.makeText(this, "Screen capture ও Real Market scanner চালু হয়েছে।", Toast.LENGTH_LONG).show()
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
