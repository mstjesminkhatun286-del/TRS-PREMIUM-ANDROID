package com.trsshanto.overlay

import android.graphics.Bitmap
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min

/**
 * On-device visual candle reader.
 * It detects saturated green/red candle pixels in the chart area.
 * It does not upload screenshots or claim to read broker price labels.
 */
object ChartVision {
    data class CandlePixel(
        val x: Int,
        val top: Int,
        val bottom: Int,
        val direction: String,
        val bodyHeight: Int,
        val upperWick: Int,
        val lowerWick: Int
    )

    fun analyze(bitmap: Bitmap): JSONObject {
        val width = bitmap.width
        val height = bitmap.height
        val xStart = (width * 0.06f).toInt()
        val xEnd = (width * 0.91f).toInt()
        val yStart = (height * 0.12f).toInt()
        val yEnd = (height * 0.78f).toInt()
        val columnHits = IntArray(width)
        val columnRed = IntArray(width)
        val columnGreen = IntArray(width)
        val top = IntArray(width) { height }
        val bottom = IntArray(width) { -1 }

        for (x in xStart until xEnd) {
            for (y in yStart until yEnd) {
                val color = bitmap.getPixel(x, y)
                val r = android.graphics.Color.red(color)
                val g = android.graphics.Color.green(color)
                val b = android.graphics.Color.blue(color)
                val green = g > 95 && g > r * 1.28 && g > b * 1.12
                val red = r > 110 && r > g * 1.28 && r > b * 1.12
                if (green || red) {
                    columnHits[x]++
                    if (green) columnGreen[x]++ else columnRed[x]++
                    top[x] = min(top[x], y)
                    bottom[x] = max(bottom[x], y)
                }
            }
        }

        val active = BooleanArray(width) { x ->
            x in xStart until xEnd && columnHits[x] >= 2
        }
        val groups = mutableListOf<Pair<Int, Int>>()
        var groupStart = -1
        var lastActive = -1
        for (x in xStart until xEnd) {
            if (active[x]) {
                if (groupStart < 0) groupStart = x
                lastActive = x
            } else if (groupStart >= 0 && x - lastActive > 3) {
                if (lastActive - groupStart >= 0) groups.add(groupStart to lastActive)
                groupStart = -1
                lastActive = -1
            }
        }
        if (groupStart >= 0) groups.add(groupStart to lastActive)

        val candles = mutableListOf<CandlePixel>()
        for ((left, right) in groups) {
            val hitCount = (left..right).sumOf { columnHits[it] }
            if (hitCount < 7) continue
            val greenCount = (left..right).sumOf { columnGreen[it] }
            val redCount = (left..right).sumOf { columnRed[it] }
            val total = greenCount + redCount
            if (total == 0) continue
            val direction = if (greenCount >= redCount) "UP" else "DOWN"
            // Ignore ambiguous mixed colour groups, often caused by UI badges.
            if (max(greenCount, redCount).toFloat() / total < 0.68f) continue
            val candleTop = (left..right).minOf { top[it] }
            val candleBottom = (left..right).maxOf { bottom[it] }
            val groupWidth = right - left + 1
            if (candleBottom - candleTop < 4 || groupWidth > 18) continue

            var bodyTop = height
            var bodyBottom = -1
            for (x in left..right) {
                for (y in candleTop..candleBottom) {
                    val color = bitmap.getPixel(x, y)
                    val r = android.graphics.Color.red(color)
                    val g = android.graphics.Color.green(color)
                    val b = android.graphics.Color.blue(color)
                    val sameColor = if (direction == "UP") {
                        g > 95 && g > r * 1.28 && g > b * 1.12
                    } else {
                        r > 110 && r > g * 1.28 && r > b * 1.12
                    }
                    if (sameColor) {
                        bodyTop = min(bodyTop, y)
                        bodyBottom = max(bodyBottom, y)
                    }
                }
            }
            if (bodyBottom < bodyTop) continue
            candles.add(
                CandlePixel(
                    x = (left + right) / 2,
                    top = candleTop,
                    bottom = candleBottom,
                    direction = direction,
                    bodyHeight = bodyBottom - bodyTop + 1,
                    upperWick = max(0, bodyTop - candleTop),
                    lowerWick = max(0, candleBottom - bodyBottom)
                )
            )
        }

        val last = candles.takeLast(12)
        val up = last.count { it.direction == "UP" }
        val down = last.count { it.direction == "DOWN" }
        val direction = when {
            last.size < 5 -> "WAIT"
            up >= down + 3 -> "UP"
            down >= up + 3 -> "DOWN"
            else -> "MIXED"
        }
        val patterns = mutableListOf<String>()
        last.lastOrNull()?.let { c ->
            if (c.lowerWick >= c.bodyHeight * 2 && c.upperWick <= c.bodyHeight) patterns.add("Bullish lower-wick rejection")
            if (c.upperWick >= c.bodyHeight * 2 && c.lowerWick <= c.bodyHeight) patterns.add("Bearish upper-wick rejection")
            if (c.bodyHeight <= max(2, (c.bottom - c.top + 1) / 8)) patterns.add("Small-body / Doji-like candle")
        }

        val jsonCandles = JSONArray()
        last.forEach {
            jsonCandles.put(JSONObject()
                .put("direction", it.direction)
                .put("bodyHeightPx", it.bodyHeight)
                .put("upperWickPx", it.upperWick)
                .put("lowerWickPx", it.lowerWick))
        }
        return JSONObject()
            .put("source", "on-device screen pixel analysis")
            .put("detectedCandles", last.size)
            .put("upCandles", up)
            .put("downCandles", down)
            .put("visualBias", direction)
            .put("patterns", JSONArray(patterns))
            .put("candles", jsonCandles)
            .put("quality", if (last.size >= 8) "USABLE" else "LOW")
            .put("note", "Visual estimate only. Chart theme, zoom, overlays and screen layout can affect detection; verify against broker chart.")
    }
}
