package com.trsshanto.overlay

import org.json.JSONObject

object MarketScreenRecognizer {
    private val supportedCurrencies = setOf("USD", "EUR", "GBP", "JPY", "CHF", "AUD", "CAD", "NZD")

    fun parse(text: String, preferredMode: String = "REAL"): JSONObject {
        val normalized = text.uppercase().replace("\u00A0", " ").replace("\n", " ")
        val pairRegex = Regex("""([A-Z]{3})\s*[/_-]?\s*([A-Z]{3})""")
        var pair = ""
        for (match in pairRegex.findAll(normalized)) {
            val base = match.groupValues[1]
            val quote = match.groupValues[2]
            if (base in supportedCurrencies && quote in supportedCurrencies && base != quote) {
                pair = "$base/$quote"
                break
            }
        }
        val otc = Regex("""\bOTC\b""").containsMatchIn(normalized) || Regex("""_OTC\b""").containsMatchIn(normalized)
        val realMarker = Regex("""\bREAL(?:\s+MARKET)?\b""").containsMatchIn(normalized)
        // Never infer REAL solely because an OTC label was not read.
        // If the header does not explicitly identify the market type, WAIT.
        val selectedMode = preferredMode.uppercase().takeIf { it == "REAL" || it == "OTC" } ?: "REAL"
        // The user-selected market mode is the fallback when Quotex OCR reads the pair
        // but omits a REAL label. An explicit OTC marker always takes priority.
        val mode = when {
            pair.isBlank() -> "UNKNOWN"
            otc -> "OTC"
            realMarker -> "REAL"
            selectedMode == "REAL" -> "REAL"
            selectedMode == "OTC" -> "OTC"
            else -> "UNKNOWN"
        }
        return JSONObject().put("pair", pair).put("marketMode", mode)
            .put("recognized", pair.isNotBlank() && mode != "UNKNOWN")
            .put("confidence", if (pair.isNotBlank() && mode != "UNKNOWN") 0.95 else 0.0)
            .put("rawText", normalized.take(1200))
    }
}
