package com.simplebook.service

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import kotlin.math.abs

/**
 * 以本机字体核验 ML Kit 标出的短中文词。仅作整词的像素证据，不能逐字猜出支付结果。
 * 字数、长宽比、整体以及最差的一个字都须一致。不同字体或遮挡导致不确定时直接放弃。
 */
internal object WordGlyphs {
    private const val SIDE = 24
    private data class Stamp(val ratio: Float, val mask: IntArray, val height: Int)

    fun confirms(image: Bitmap, box: Rect, expected: String, observed: String? = null): Boolean {
        if (expected.length !in 3..8 || expected.any { it !in '一'..'龥' } ||
            box.height() !in 16..280 || box.width() !in 45..1800 ||
            image.isRecycled || box.width().toFloat() / box.height() !in
            expected.length * 0.60f..expected.length * 1.52f) return false
        return try {
            val region = Rect(box).apply { inset(-box.height() / 2, -box.height() / 4) }
            if (!region.intersect(0, 0, image.width, image.height) ||
                region.width() * region.height() > 500_000) return false
            val raw = stamp(image, region, expected.length) ?: return false
            if (raw.ratio !in expected.length * 0.88f..expected.length * 1.32f) return false
            val fitted = fit(raw, expected)
            if (fitted > 0.158f) return false
            // 另一种真实写法也可能很接近，例如名称中只相差一个字。此时要求候选明显优于原文。
            if (observed != null && observed != expected && observed.length == expected.length &&
                observed.all { it in '一'..'龥' } && fit(raw, observed) <= fitted + 0.055f) return false
            true
        } catch (_: Exception) { false } catch (_: OutOfMemoryError) { false }
    }

    private fun fit(raw: Stamp, expected: String): Float {
        val size = SIDE * SIDE
        var best = 1f
        for (face in listOf(Typeface.DEFAULT, Typeface.DEFAULT_BOLD)) {
            val base = reference(face, expected, 72f) ?: continue
            val approx = (raw.height.toFloat() / base.height * 72f + .5f).toInt().coerceIn(18, 164)
            for (font in listOf(approx, 72, approx - 1, approx + 1).distinct()) {
                val ref = if (font == 72) base else reference(face, expected, font.toFloat()) ?: continue
                if (abs(ref.ratio / raw.ratio - 1f) > 0.065f) continue
                var max = 0f
                var total = 0f
                for (i in expected.indices) {
                    var delta = 0
                    var mass = 0
                    for (j in i * size until (i + 1) * size) {
                        delta += abs(raw.mask[j] - ref.mask[j])
                        mass += raw.mask[j] + ref.mask[j]
                    }
                    if (mass < size / 2) return 1f
                    val cost = delta.toFloat() / mass
                    max = maxOf(max, cost)
                    total += cost
                }
                best = minOf(best, maxOf(max, total * 1.22f / expected.length))
                if (best < .045f) return best
            }
        }
        return best
    }

    private fun reference(face: Typeface, text: String, fontSize: Float): Stamp? {
        val image = Bitmap.createBitmap((text.length * fontSize).toInt() + 40, fontSize.toInt() * 2, Bitmap.Config.ARGB_8888)
        try {
            image.eraseColor(Color.WHITE)
            val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = fontSize
                typeface = face
                color = Color.BLACK
            }
            Canvas(image).drawText(text, 20f, fontSize * 1.30f, pen)
            return stamp(image, Rect(0, 0, image.width, image.height), text.length)
        } finally { image.recycle() }
    }

    // 某些界面在浅底上使用反白卡片。只估计这一个行框的背景颜色。
    private fun stamp(bitmap: Bitmap, area: Rect, count: Int): Stamp? {
        val w = area.width()
        val h = area.height()
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels,0,w,area.left,area.top,w,h)
        fun median(shift: Int): Int {
            val bins = IntArray(256)
            for (p in pixels) bins[p ushr shift and 255]++
            var sought = pixels.size / 2
            for (i in bins.indices) { sought -= bins[i]; if (sought <= 0) return i }
            return 0
        }
        val r = median(16)
        val g = median(8)
        val b = median(0)
        val hist = IntArray(256)
        for (i in pixels.indices) {
            val p = pixels[i]
            val diff = maxOf(abs(Color.red(p) - r), abs(Color.blue(p) - b), abs(Color.green(p) - g))
            hist[diff]++
            pixels[i] = diff
        }
        var peak = 255
        var n = pixels.size / 32
        while (peak > 0 && n > hist[peak]) n -= hist[peak--]
        if (peak < 52) return null
        val threshold = peak / 2
        val box = Rect()
        for (i in pixels.indices) if (pixels[i] >= threshold) {
            val x = i % w
            val y = i / w
            box.union(x,y,x+1,y+1)
        }
        if (box.width() < 14 * count || box.height() < 14 || box.left < 1 || box.top < 1 ||
            box.bottom >= h || box.right >= w) return null
        val size = SIDE * 2
        val mask = IntArray(SIDE * SIDE * count)
        for (y in 0 until size) {
            val yp = box.top + (2*y+1) * box.height() / (2*size)
            for (x in 0 until size * count) {
                val xp = box.left + (2*x+1) * box.width() / (2*size*count)
                if (pixels[yp*w+xp] >= threshold)
                    mask[(x / size) * SIDE * SIDE + y / 2 * SIDE + x % size / 2]++
            }
        }
        return Stamp(box.width().toFloat() / box.height(), mask, box.height())
    }
}
