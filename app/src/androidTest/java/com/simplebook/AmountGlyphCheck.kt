package com.simplebook

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.os.SystemClock
import com.simplebook.service.AmountGlyphs
import java.io.ByteArrayOutputStream
import java.util.Random

/** 纯内存的字形复核专项。只测试可见的完整金额，不生成账本记录，也不依赖 OCR 模型。 */
internal object AmountGlyphCheck {
    private enum class Damage { NONE, HIDE_UNIT, HIDE_CENTS, CUT_LEFT, CUT_RIGHT, CUT_TOP }
    private data class Case(val kind: String, val text: String, val expected: String? = null,
                            val damage: Damage = Damage.NONE)
    private data class Style(
        val name: String, val size: Float, val font: Typeface = Typeface.DEFAULT,
        val fg: Int = Color.rgb(23, 27, 31), val bg: Int = Color.WHITE, val jpeg: Int = 0,
        val cents: Float = 1f, val raised: Boolean = false, val unit: Float = 1f,
        val omitPrefix: Boolean = false, val loose: Boolean = false
    )

    private fun styles(): List<Style> {
        val bold = Typeface.DEFAULT_BOLD
        val dark = Color.rgb(29, 31, 38)
        return listOf(
            Style("regular", 91f),
            Style("bold", 116f, bold),
            Style("inverted", 82f, bold, Color.WHITE, dark),
            Style("accent", 62f, fg = Color.rgb(3, 155, 110), bg = Color.rgb(248, 249, 240)),
            Style("compact", 33f, Typeface.create("sans-serif-medium", Typeface.NORMAL)),
            Style("tiny", 17f),
            Style("jpeg", 71f, jpeg = 63),
            Style("jpegDark", 46f, bold, Color.WHITE, dark, jpeg = 39),
            Style("smallCents", 94f, bold, cents = 0.55f),
            Style("raisedCents", 86f, cents = 0.64f, raised = true),
            Style("smallUnit", 99f, bold, cents = 0.65f, unit = 0.62f),
            Style("lostPrefixBox", 68f, bold, omitPrefix = true),
            Style("looseBox", 54f, loose = true),
            Style("mono", 74f, Typeface.MONOSPACE),
            Style("serif", 79f, Typeface.SERIF),
            Style("lowContrast", 66f, fg = Color.rgb(157, 160, 162), bg = Color.rgb(195, 198, 200))
        )
    }

    private fun cases(): List<Case> = buildList {
        // 真 4 在金额首位或币种后，不能删掉。零元是字形正例，不表示允许记账。
        for (number in listOf("0.00", "0.01", "0.04", "4.00", "4.44", "8.19", "40.08", "46.49", "48.19", "401.06",
            "4,096.44", "111.11", "808.69", "999,999.99")) {
            add(Case("fixed", "¥$number", "¥" + number.replace(",", "")))
        }
        val random = Random(5072027L)
        for (digits in 1..6) repeat(4) { variant ->
            val integer = buildString {
                append(1 + random.nextInt(9))
                repeat(digits - 1) { append(random.nextInt(10)) }
            }
            val decimal = "." + random.nextInt(100).toString().padStart(2, '0')
            val displayed = if (digits <= 3 || variant % 2 == 0) integer
                else integer.dropLast(3) + "," + integer.takeLast(3)
            val sign = listOf("", "+", "-", "−")[variant]
            val unit = if (variant == 3 || variant == 0 && digits % 2 == 0) "￥" else "¥"
            val expected = sign.replace('−', '-') + "¥" + integer + decimal
            add(Case(if (sign.isEmpty()) "unsigned" else "signed", sign + unit + displayed + decimal, expected))
        }
        fun reject(kind: String, vararg values: String) {
            for (value in values) add(Case(kind, value))
        }
        reject("bare4", "4.04", "40.99", "48.19", "448.19", "404.44", "412.57", "4,098.00", "41111.11", "+446.79", "-440.18")
        reject("bare", "0.00", "11.99", "123.45", "+1,280.40", "CNY42.30", "人民币48.30")
        // 外币名称与符号画在同一行。¥ 与日元同形，跨行币种由整页解析器检查。
        reject("foreign", "$4.10", "+$44.85", "＄402.31", "US$36.75", "€44.06", "£143.25", "₩870.59",
            "₹14.72", "HK$46.07", "JPY¥83.79", "¥82.74日元", "USD42.00")
        reject("symbol", "*46.08", "＊4.00", "☆14.30", "#40.80", "Y154.20", "V74.25", "羊40.00", "半4.00")
        reject("masked", "¥****.**", "¥4*.66", "¥••.••", "¥4O.55", "¥15.OO", "¥I.20", "金额已隐藏")
        reject("syntax", "¥17", "¥12.0", "¥34.567", "¥1.2.3", "¥1,29.06", "¥34,88", "¥001.23", "¥1-2.50",
            "¥30.80起", "¥42.66%", "¥29.90/月", "余额¥48.00", "¥18.07¥6.83")
        for (damage in Damage.values()) if (damage != Damage.NONE) add(Case(damage.name, "¥407.86", damage = damage))
    }

    private class Totals {
        var correct = 0
        var missed = 0
        var wrong = 0
        var rejected = 0
        var falseAccept = 0
        val supported get() = correct + missed + wrong
        val negatives get() = rejected + falseAccept
        fun record(value: String?, expected: String?) {
            when {
                expected == null && value == null -> rejected++
                expected == null -> falseAccept++
                value == null -> missed++
                value != expected -> wrong++
                else -> correct++
            }
        }
        override fun toString() = "total=" + (supported + negatives) +
            " supported=$supported correct=$correct missed=$missed wrong=$wrong negatives=$negatives rejected=$rejected falseAccept=$falseAccept"
    }

    /** 绘制器只知道待印刷的文本与排版，行框来自 Paint 的文字度量，不引用复核器的分割结果。 */
    private class Sheet {
        val bitmap = Bitmap.createBitmap(1200, 300, Bitmap.Config.ARGB_8888)
        private val canvas = Canvas(bitmap)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
        private val encoded = ByteArrayOutputStream()

        fun draw(style: Style, test: Case): Rect {
            val text = test.text
            bitmap.eraseColor(style.bg)
            paint.typeface = style.font
            paint.color = style.fg
            val index = if (text.first() in "+-−") 1 else 0
            val prefixEnd = if (text.getOrNull(index) == '¥' || text.getOrNull(index) == '￥') index + 1 else 0
            val split = if (style.cents != 1f && text.getOrNull(text.length - 3) == '.') text.length - 2 else text.length
            val prefix = text.substring(0, prefixEnd)
            val body = text.substring(prefixEnd, split)
            val cents = text.substring(split)
            fun width(value: String, scale: Float): Float {
                paint.textSize = style.size * scale
                return paint.measureText(value)
            }
            val unitWidth = width(prefix, style.unit)
            val total = unitWidth + width(body, 1f) + width(cents, style.cents)
            check(total < bitmap.width - 16)
            var x = when (test.damage) {
                Damage.CUT_LEFT -> -unitWidth * 0.55f
                Damage.CUT_RIGHT -> bitmap.width - total + width(text.takeLast(1), style.cents) * 0.52f
                else -> (bitmap.width - total) / 2f + 0.35f
            }
            val left = x
            val baseline = if (test.damage == Damage.CUT_TOP) style.size * 0.31f
                else bitmap.height / 2f + style.size * 0.37f
            val box = Rect()
            fun printPart(s: String, scale: Float, rise: Float = 0f) {
                if (s.isEmpty()) return
                paint.textSize = style.size * scale
                val part = Rect()
                paint.getTextBounds(s, 0, s.length, part)
                part.offset(x.toInt(), (baseline - rise).toInt())
                box.union(part)
                canvas.drawText(s, x, baseline - rise, paint)
                x += paint.measureText(s)
            }
            if (style.unit == 1f) printPart(prefix + body, 1f)
            else {
                printPart(prefix, style.unit)
                printPart(body, 1f)
            }
            printPart(cents, style.cents, if (style.raised) style.size * (1f - style.cents) * 0.70f else 0f)
            paint.color = style.bg
            when (test.damage) {
                Damage.HIDE_UNIT -> canvas.drawRect(0f, 0f, left + unitWidth, bitmap.height.toFloat(), paint)
                Damage.HIDE_CENTS -> canvas.drawRect(x - width(text.takeLast(2), style.cents), 0f,
                    bitmap.width.toFloat(), bitmap.height.toFloat(), paint)
                else -> Unit
            }
            if (style.omitPrefix && prefix.isNotEmpty()) box.left = (left + unitWidth).toInt()
            if (style.loose) box.inset(-box.height() / 3, -box.height() / 6)
            check(box.intersect(0, 0, bitmap.width, bitmap.height))
            return box
        }

        fun image(quality: Int): Bitmap {
            if (quality == 0) return bitmap
            encoded.reset()
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, encoded))
            val bytes = encoded.toByteArray()
            return checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
        }
    }

    // 裸数证明只验证调用方给出的 4 开头候选，不能把真实 ¥8.19 和裸 48.19 互换。
    private inline fun bareProbes(test: Case, check: (String, Boolean) -> Unit) {
        val text = test.text.replace(",", "")
        when (test.kind) {
            "bare4" -> {
                val unsigned = text.trimStart('+', '-')
                check(unsigned, unsigned == text)
                if (unsigned == "48.19" || unsigned == "448.19" || unsigned == "4098.00")
                    check(unsigned.dropLast(1) + (if (unsigned.last() == '0') "1" else "0"), false)
            }
            "fixed" -> {
                val number = text.drop(1)
                if (number == "8.19" || number == "48.19" || number == "4.44" ||
                    number == "46.49" || number == "0.01" || number == "4096.44") {
                    check("4" + number, false)
                    if (number.startsWith('4')) check(number, false)
                }
            }
            "CUT_LEFT" -> check("407.86", false)
            "symbol" -> if (text == "*46.08") check("446.08", false)
            "foreign" -> if (text == "$4.10") check("44.10", false)
        }
    }

    fun run(send: (String) -> Unit) {
        val begin = SystemClock.elapsedRealtime()
        val all = Totals()
        val bare = Totals()
        var bareTime = 0L
        val kinds = linkedMapOf<String, Totals>()
        val times = mutableListOf<Long>()
        val matrix = cases()
        val sheet = Sheet()
        try {
            for (style in styles()) {
                val profile = Totals()
                val misses = mutableListOf<Int>()
                val verified = mutableListOf<String>()
                for ((i, test) in matrix.withIndex()) {
                    val box = sheet.draw(style, test)
                    val image = sheet.image(style.jpeg)
                    val value = try {
                        val start = SystemClock.elapsedRealtimeNanos()
                        val result = AmountGlyphs.read(image, box)
                        times.add(SystemClock.elapsedRealtimeNanos() - start)
                        bareProbes(test) { digits, expected ->
                            val probeStart = SystemClock.elapsedRealtimeNanos()
                            val match = AmountGlyphs.confirmsBare(image, box, digits)
                            bareTime += SystemClock.elapsedRealtimeNanos() - probeStart
                            bare.record(if (match) digits else null, if (expected) digits else null)
                            if (match && expected) verified.add(digits)
                            if (match && !expected && bare.falseAccept <= 12)
                                send("GLYPH_BARE_ERROR " + style.name + " #" + i + " printed=" + test.text + " digits=" + digits)
                        }
                        result
                    } finally {
                        if (image !== sheet.bitmap) image.recycle()
                    }
                    all.record(value, test.expected)
                    profile.record(value, test.expected)
                    if (test.expected != null && value == null) misses.add(i)
                    kinds.getOrPut(test.kind) { Totals() }.record(value, test.expected)
                    if (value != null && value != test.expected && all.falseAccept + all.wrong <= 24) {
                        send("GLYPH_ERROR " + style.name + " #" + i + " " + test.kind + " printed=" + test.text +
                            " expected=" + (test.expected ?: "reject") + " got=" + value)
                    } else if (value == null && test.expected != null && profile.missed <= 2) {
                        send("GLYPH_MISS " + style.name + " #" + i + " printed=" + test.text)
                    }
                }
                send("GLYPH " + style.name + " " + profile)
                send("GLYPH_DETAIL " + style.name + " bare=" + verified.joinToString(",") +
                    " missedIds=" + misses.joinToString(","))
            }
        } finally {
            sheet.bitmap.recycle()
        }
        for ((key, totals) in kinds) send("GLYPH_KIND $key $totals")
        val foreign = kinds.getValue("foreign")
        times.sort()
        val read = times.sum()
        send("GLYPH_BARE $bare readMs=" + bareTime / 1_000_000)
        send("GLYPH_SUMMARY $all foreign=" + foreign.negatives + " foreignAccepted=" + foreign.falseAccept +
            " readMs=" + read / 1_000_000 + " avgUs=" + read / times.size / 1000 +
            " p95Us=" + times[(times.size * 95 - 1) / 100] / 1000 +
            " wallMs=" + (SystemClock.elapsedRealtime() - begin))
        runPrefixes(send)
        runDebits(send)
        check(all.wrong == 0 && all.falseAccept == 0 && bare.falseAccept == 0) {
            "Unsafe glyph matches, amount=$all bare=$bare"
        }
    }

    /** 独立追加测试，原矩阵的样本与时间统计均保持原口径。只汇总合成图的漏读阶段。 */
    private fun runDebits(send: (String) -> Unit) {
        val sheet = Sheet()
        val total = Totals()
        try {
            for (style in styles()) for (digits in listOf("46.70", "32.06","3.50")) {
                val expected = "-" + digits
                for (mark in listOf("-", "−", "一", "十", "+", "", "¥", "$", "-¥","--")) {
                    val supported = mark == "-" || mark == "−"
                    val text = mark + digits
                    val box = sheet.draw(style, Case("debit", text, if (supported) expected else null))
                    val image = sheet.image(style.jpeg)
                    try {
                        total.record(expected.takeIf { AmountGlyphs.confirmsDebit(image, box, expected) },
                            if (supported) expected else null)
                        check(!AmountGlyphs.confirmsDebit(image, box, "-22.22"))
                    } finally {
                        if (image !== sheet.bitmap) image.recycle()
                    }
                }
            }
        } finally { sheet.bitmap.recycle() }
        send("GLYPH_DEBIT $total")
        check(total.wrong == 0 && total.falseAccept == 0) { "Unsafe negative signs, $total" }
    }

    fun runPrefixes(send: (String) -> Unit) {
        val amounts = listOf("3.50", "31.52", "310.42", "23.61", "0.30", "28.30")
        val prefixes = listOf("¥", "+¥", "-¥", "￥", "−￥", "$", "*", "4")
        val total = Totals()
        val kinds = linkedMapOf<String, Totals>()
        val sheet = Sheet()
        val stage = AmountGlyphs.Stage()
        try {
            for (style in styles()) {
                val misses = linkedMapOf<String, Int>()
                val profile = Totals()
                for (prefix in prefixes) for (number in amounts) {
                    val text = prefix + number
                    val expected = if (prefix.last() in "¥￥") text.replace('￥', '¥').replace('−', '-') else null
                    val box = sheet.draw(style, Case("prefix", text, expected))
                    val image = sheet.image(style.jpeg)
                    val value = try {
                        AmountGlyphs.read(image, box, stage)
                    } finally {
                        if (image !== sheet.bitmap) image.recycle()
                    }
                    total.record(value, expected)
                    profile.record(value, expected)
                    kinds.getOrPut(prefix) { Totals() }.record(value, expected)
                    if (value == null && expected != null) {
                        val key = prefix + "/" + stage.name
                        misses[key] = (misses[key] ?: 0) + 1
                    }
                    if (value != null && value != expected && total.falseAccept + total.wrong <= 20)
                        send("GLYPH_PREFIX_ERROR " + style.name + " printed=$text got=$value")
                }
                send("GLYPH_PREFIX " + style.name + " correct=" + profile.correct + " missed=" + misses)
            }
        } finally {
            sheet.bitmap.recycle()
        }
        for ((prefix, counts) in kinds) send("GLYPH_PREFIX_KIND $prefix $counts")
        send("GLYPH_PREFIX_SUMMARY $total")
        check(total.wrong == 0 && total.falseAccept == 0) { "Unsafe amount prefixes, $total" }
    }
}
