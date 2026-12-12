
package com.trsshanto.overlay

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.widget.EditText
import android.widget.Spinner
import android.widget.ArrayAdapter

class MainActivity : Activity() {

    private lateinit var backendInput: EditText
    private lateinit var timeframeSpinner: Spinner

    private val defaultBackend =
        "https://trs-premium-ai-bot.onrender.com"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        createDashboard()
    }

    private fun createDashboard() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 28, 24, 24)
            setBackgroundColor(Color.rgb(9, 15, 30))
        }

        val title = TextView(this).apply {
            text = "TRS SHANTO BOT"
            textSize = 25f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }

        root.addView(
            title,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                65
            )
        )

        val subtitle = TextView(this).apply {
            text = "PREMIUM REAL MARKET SCANNER"
            textSize = 12f
            setTextColor(Color.CYAN)
            gravity = Gravity.CENTER
        }

        root.addView(subtitle)

        val backendLabel = makeLabel("BACKEND SERVER URL")
        root.addView(backendLabel)

        backendInput = EditText(this).apply {
            setText(defaultBackend)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setSingleLine(true)
            textSize = 13f
            setPadding(12, 12, 12, 12)
            setBackgroundColor(Color.rgb(28, 39, 60))
        }

        root.addView(
            backendInput,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                55
            )
        )

        root.addView(makeLabel("CANDLE TIMEFRAME"))

        timeframeSpinner = Spinner(this)

        val timeframes = listOf(
            "1m",
            "3m",
            "5m",
            "10m",
            "15m",
            "20m",
            "30m",
            "45m",
            "1h"
        )

        val adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            timeframes
        )

        adapter.setDropDownViewResource(
            android.R.layout.simple_spinner_dropdown_item
        )

        timeframeSpinner.adapter = adapter
        timeframeSpinner.setSelection(2)

        root.addView(
            timeframeSpinner,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                55
            )
        )

        val saveButton = makeButton(
            "SAVE SETTINGS",
            Color.rgb(30, 105, 180)
        )

        saveButton.setOnClickListener {
            val backend = backendInput.text.toString().trim()

            if (!backend.startsWith("https://")) {
                Toast.makeText(
                    this,
                    "সঠিক HTTPS Backend URL দিন",
                    Toast.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }

            getSharedPreferences(
                "trs_settings",
                MODE_PRIVATE
            ).edit()
                .putString("backend_url", backend)
                .putString(
                    "timeframe",
                    timeframeSpinner.selectedItem.toString()
                )
                .apply()

            Toast.makeText(
                this,
                "Settings saved",
                Toast.LENGTH_SHORT
            ).show()
        }

        root.addView(saveButton)

        val permissionButton = makeButton(
            "1. CHECK OVERLAY PERMISSION",
            Color.rgb(35, 90, 125)
        )

        permissionButton.setOnClickListener {
            checkOverlayPermission()
        }

        root.addView(permissionButton)

        val startButton = makeButton(
            "2. START FLOATING SCANNER",
            Color.rgb(0, 135, 85)
        )

        startButton.setOnClickListener {
            startScanner()
        }

        root.addView(startButton)

        val info = TextView(this).apply {
            text = "\nREAL MARKET ONLY\n" +
                "No OTC • No Auto Trading\n" +
                "Weak or unavailable data = WAIT\n\n" +
                "Scanner runs using backend market data."
            textSize = 12f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
        }

        root.addView(
            info,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        setContentView(root)
    }

    private fun makeLabel(value: String): TextView {
        return TextView(this).apply {
            text = value
            textSize = 12f
            setTextColor(Color.CYAN)
            setPadding(0, 20, 0, 8)
        }
    }

    private fun makeButton(
        value: String,
        color: Int
    ): Button {
        return Button(this).apply {
            text = value
            textSize = 12f
            setTextColor(Color.WHITE)
            setBackgroundColor(color)
            isAllCaps = false

            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                55
            ).apply {
                setMargins(0, 12, 0, 4)
            }
        }
    }

    private fun checkOverlayPermission() {
        if (Settings.canDrawOverlays(this)) {
            Toast.makeText(
                this,
                "Overlay Permission Already Granted",
                Toast.LENGTH_LONG
            ).show()
        } else {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )

            startActivity(intent)
        }
    }

    private fun startScanner() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(
                this,
                "আগে Overlay Permission দিন",
                Toast.LENGTH_LONG
            ).show()

            checkOverlayPermission()
            return
        }

        try {
            val intent = Intent(
                this,
                ScannerService::class.java
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }

            Toast.makeText(
                this,
                "Scanner service started",
                Toast.LENGTH_LONG
            ).show()

        } catch (e: Exception) {
            Toast.makeText(
                this,
                "Scanner error: ${e.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}
