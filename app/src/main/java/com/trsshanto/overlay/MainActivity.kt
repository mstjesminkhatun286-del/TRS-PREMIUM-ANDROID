
package com.trsshanto.overlay

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.*

class MainActivity : Activity() {

    private val prefs by lazy {
        getSharedPreferences("trs_settings", MODE_PRIVATE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val pad = 22

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(0xFF071426.toInt())
        }

        val title = TextView(this).apply {
            text = "♛ TRS PREMIUM AI BOT"
            textSize = 24f
            setTextColor(0xFFFFD36A.toInt())
        }

        val sub = TextView(this).apply {
            text = "REAL MARKET • FLOATING SCANNER"
            textSize = 12f
            setTextColor(0xFFB8C7D9.toInt())
        }

        val urlInput = EditText(this).apply {
            setText(
                prefs.getString(
                    "base_url",
                    "https://trs-premium-ai-bot.onrender.com"
                )
            )
            hint = "Backend URL"
            setSingleLine(true)
        }

        val timeframe = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("1m", "3m", "5m", "15m", "30m", "1h", "4h")
            )
            setSelection(0)
        }

        val save = Button(this).apply {
            text = "Save settings"

            setOnClickListener {
                prefs.edit()
                    .putString(
                        "base_url",
                        urlInput.text.toString().trim().trimEnd('/')
                    )
                    .putString(
                        "interval",
                        timeframe.selectedItem.toString()
                    )
                    .apply()

                Toast.makeText(
                    this@MainActivity,
                    "Settings saved",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        val overlay = Button(this).apply {
            text = "1. Grant overlay permission"

            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                    )
                } else {
                    Toast.makeText(
                        this@MainActivity,
                        "Overlay permission already granted",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        val start = Button(this).apply {
            text = "2. Start floating scanner"

            setOnClickListener {
                prefs.edit()
                    .putString(
                        "base_url",
                        urlInput.text.toString().trim().trimEnd('/')
                    )
                    .putString(
                        "interval",
                        timeframe.selectedItem.toString()
                    )
                    .apply()

                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(
                        this@MainActivity,
                        "আগে overlay permission দিন",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    val intent = Intent(
                        this@MainActivity,
                        ScannerService::class.java
                    )

                    startForegroundService(intent)

                    Toast.makeText(
                        this@MainActivity,
                        "Scanner service started",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        val note = TextView(this).apply {
            text = "শুধু Real Market। কোনো OTC বা auto-trade নেই। Market বন্ধ, stale data বা দুর্বল setup হলে WAIT দেখাবে। এটি financial advice নয়।"
            textSize = 13f
            setTextColor(0xFFE2E8F0.toInt())
        }

        layout.addView(title)
        layout.addView(sub)
        layout.addView(urlInput)
        layout.addView(timeframe)
        layout.addView(save)
        layout.addView(overlay)
        layout.addView(start)
        layout.addView(note)

        setContentView(layout)
    }
}
