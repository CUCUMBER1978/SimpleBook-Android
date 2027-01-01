package com.simplebook.service

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import kotlin.math.abs

/**
 * 对 OCR 指定的一行做独立的像素复核。只接受分隔清楚的人民币金额；
 * 没有使用 OCR 读出的字符或候选金额，不从局部匹配中挑选一段数字。
 */
internal object AmountGlyphs {
    private const val GRID = 24
    private const val MAX_PIXELS = 800_000
    private val format = Regex("""[+-]?¥(?:0|[1-9][0-9]{0,5}|[1-9][0-9]{0,2},[0-9]{3})\.[0-9]{2}""")
    private data class Shape(val cells: IntArray, val mass: Int, val aspect: Float)
    private data class Model(val symbol: Char, val shape: Shape)
    private val models by lazy { buildModels() }

    // 专项测试只汇总阶段名，不记录图片、文字或金额。正常调用不分配诊断对象。
    internal class Stage { var name = "bounds" }
    fun read(bitmap: Bitmap, box: Rect): String? = read(bitmap, box, null)

    private val signedDebit = Regex("""-(?:0|[1-9][0-9]{0,5})\.[0-9]{2}""")

    // 微信、支付宝详情的短负号会被识别为“一”。必须按两套阈值独立读出短横及全部数字。
    fun confirmsDebit(bitmap: Bitmap, box: Rect, amount: String): Boolean =
        signedDebit.matches(amount) && detect(bitmap, box, null, true) == amount

    internal fun read(bitmap: Bitmap, box: Rect, stage: Stage?): String? =
        detect(bitmap, box, stage, false)

    private fun detect(bitmap: Bitmap, box: Rect, stage: Stage?, debit: Boolean): String? {
        stage?.name = "bounds"
        if (bitmap.isRecycled || box.left < 0 || box.top < 0 ||
            box.right > bitmap.width || box.bottom > bitmap.height || box.isEmpty) return null
        val h = box.height()
        if (h !in 12..512 || box.width() !in h..14 * h) return null
        // 外扩以保留 OCR 漏掉的符号、首位和小字号尾数。整行有多余字符就不确认。
        val area = Rect(box).apply {
            inset(-2 * h, -h / 3)
            left -= h // 行框可能只覆盖数字，需同时容纳全角币种和正负号。
        }
        if (!area.intersect(0, 0, bitmap.width, bitmap.height)) return null
        val w = area.width()
        val size = w * area.height()
        if (size !in 1..MAX_PIXELS) return null
        return try {
            val ink = IntArray(size)
            bitmap.getPixels(ink, 0, w, area.left, area.top, w, area.height())
            val contrast = contrast(ink)
            stage?.name = "contrast"
            if (contrast == 0) return null
            val mid = box.centerY() - area.top
            val first = decode(ink, w, mid, h, contrast * 43 / 100, stage = stage, debit = debit) ?: return null
            val second = decode(ink, w, mid, h, contrast * 57 / 100, stage = stage, debit = debit) ?: return null
            stage?.name = "conflict"
            if (first == second) first.replace(",", "") else null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IllegalStateException) {
            null // 例如硬件位图无法直接读取像素
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    private val bareFour = Regex("""(?:4[0-9]{0,5}|4[0-9]{0,2},[0-9]{3})\.[0-9]{2}""")

    /** 只复核疑似把 ¥ 认成 4 的无符号裸数。不能据此补出货币单位或确认成交。 */
    fun confirmsBare(bitmap: Bitmap, box: Rect, digits: String): Boolean {
        if (digits.length !in 4..9 || ',' in digits || !bareFour.matches(digits)) return false
        if (bitmap.isRecycled || box.left < 0 || box.top < 0 ||
            box.right > bitmap.width || box.bottom > bitmap.height || box.isEmpty) return false
        val h = box.height()
        if (h !in 12..512 || box.width() !in h..14 * h) return false
        val area = Rect(box).apply { inset(-2 * h, -h / 3) }
        if (!area.intersect(0, 0, bitmap.width, bitmap.height)) return false
        val w = area.width()
        val size = w * area.height()
        if (size !in 1..MAX_PIXELS) return false
        return try {
            val ink = IntArray(size)
            bitmap.getPixels(ink, 0, w, area.left, area.top, w, area.height())
            val contrast = contrast(ink)
            if (contrast == 0) return false
            val mid = box.centerY() - area.top
            val first = decode(ink, w, mid, h, contrast * 43 / 100, bare = true) ?: return false
            first.replace(",", "") == digits && first == decode(ink, w, mid, h, contrast * 57 / 100, bare = true)
        } catch (_: IllegalArgumentException) {
            false
        } catch (_: IllegalStateException) {
            false
        } catch (_: OutOfMemoryError) {
            false
        }
    }

    // 逐通道中值估计局部底色，取最大通道差，兼容浅底、反白和有色文字。
    private fun contrast(pixels: IntArray): Int {
        val hist = IntArray(256)
        fun percentile(rank: Int): Int {
            var left = rank
            for (i in hist.indices) {
                left -= hist[i]
                if (left <= 0) return i
            }
            return 255
        }
        fun background(shift: Int): Int {
            hist.fill(0)
            for (pixel in pixels) hist[(pixel ushr shift) and 255]++
            return percentile(pixels.size / 2)
        }
        val r = background(16)
        val g = background(8)
        val b = background(0)
        hist.fill(0)
        for (i in pixels.indices) {
            val pixel = pixels[i]
            if (Color.alpha(pixel) < 240) return 0
            val d = maxOf(abs(Color.red(pixel) - r), abs(Color.green(pixel) - g), abs(Color.blue(pixel) - b))
            pixels[i] = d
            hist[d]++
        }
        val strong = percentile(pixels.size * 98 / 100)
        // 灰字纯色底仍可分离。低对比时只接受大面积几乎完全相同的背景，拒绝阴影和纹理。
        if (strong < 32 || strong < 64 && percentile(pixels.size * 2 / 3) > 1) return 0
        return if (percentile(pixels.size / 2) < strong / 5) strong else 0
    }

    private fun decode(ink: IntArray, w: Int, mid: Int, h: Int, level: Int,
                       bare: Boolean = false, stage: Stage? = null, debit: Boolean = false): String? {
        stage?.name = "row"
        val height = ink.size / w
        fun occupied(y: Int): Boolean {
            for (i in y * w until (y + 1) * w) if (ink[i] >= level) return true
            return false
        }
        if (mid !in 0 until height || !occupied(mid)) return null
        var top = mid
        var bottom = mid + 1
        while (top > 0 && occupied(top - 1)) top--
        while (bottom < height && occupied(bottom)) bottom++
        if (top == 0 || bottom == height || bottom - top < h * 0.44f) return null

        // 先按竖直投影切分。币种区字符的投影可能重叠，只有彼此确实不相连的笔画才可分开。
        stage?.name = "projection"
        val boxes = ArrayList<Rect>(12)
        val isolated = arrayOfNulls<Shape>(12)
        var left = -1
        var high = bottom
        var low = top
        for (x in 0 until w) {
            var on = false
            for (y in top until bottom) if (ink[y * w + x] >= level) {
                on = true
                high = minOf(high, y)
                low = maxOf(low, y + 1)
            }
            if (on) {
                if (left < 0) left = x
            } else if (left >= 0) {
                if (boxes.size >= 12 || x - left < 2 || low - high < 2) return null
                val run = Rect(left, high, x, low)
                val pieces = if (!bare && boxes.size < 2 && run.width() > run.height() &&
                    run.height() >= h * 0.4f) separatePrefix(ink, w, run, level) else null
                if (pieces == null) boxes.add(run)
                else for ((rect, shape) in pieces) {
                    isolated[boxes.size] = shape
                    boxes.add(rect)
                }
                high = bottom
                low = top
                left = -1
            }
        }
        if (left >= 0 || boxes.size < 4 || boxes.first().left < 2 || boxes.last().right > w - 2) return null
        val result = StringBuilder(boxes.size)
        for ((i, box) in boxes.withIndex()) {
            val shape = isolated[i] ?: sample(ink, w, box, level)
            stage?.name = when {
                i < 2 && box.width() > box.height() * 1.10f && box.height() > h * 0.4f -> "wideHead"
                i == 0 -> "initial"
                result.last() in "+-" -> "currency"
                result.last() == '¥' -> "firstDigit"
                box.height() < h * 0.4f -> "punctuation"
                else -> "digits"
            }
            val ch = identify(shape) ?: return null
            stage?.name = "mark"
            if (ch == '¥' && !mark(shape, ch)) return null
            if (bare && result.isEmpty() && (ch != '4' || !mark(shape, ch) || !clearPrefix(ink, w, box, level))) return null
            result.append(ch)
        }
        val grammar = if (debit) signedDebit else if (bare) bareFour else format
        stage?.name = "syntax"
        if (!grammar.matches(result)) return null
        if (!aligned(boxes, result, stage)) return null
        return result.toString()
    }

    // 例如 + 的短横与 ¥ 左上斜笔占到同一列。逐个提取八连通块，保留每一处墨迹。
    // 不切开相连的字符、不忽略噪点，也不对数字之间的粘连做推测。
    private fun separatePrefix(ink: IntArray, w: Int, run: Rect, level: Int): List<Pair<Rect, Shape>>? {
        val width = run.width()
        val size = width * run.height()
        if (size > 128_000 || width > 3 * run.height()) return null
        val mask = IntArray(size)
        for (y in 0 until run.height()) for (x in 0 until width) {
            if (ink[(run.top + y) * w + run.left + x] >= level) mask[y * width + x] = 1
        }
        val queue = IntArray(size)
        val parts = ArrayList<Pair<Rect, Shape>>(3)
        for (start in mask.indices) {
            if (mask[start] != 1) continue
            if (parts.size == 3) return null
            val tag = 2 + parts.size
            mask[start] = tag
            queue[0] = start
            var head = 0
            var tail = 1
            val rect = Rect()
            while (head < tail) {
                val index = queue[head++]
                val x = index % width
                val y = index / width
                rect.union(x, y, x + 1, y + 1)
                for (ny in maxOf(0, y - 1)..minOf(run.height() - 1, y + 1)) {
                    for (nx in maxOf(0, x - 1)..minOf(width - 1, x + 1)) {
                        val at = ny * width + nx
                        if (mask[at] == 1) {
                            mask[at] = tag
                            queue[tail++] = at
                        }
                    }
                }
            }
            if (rect.width() < 2 || rect.height() < 2) return null
            // 未访问点为 1，之前的标记小于 tag。此刻只有当前连通块能通过采样阈值。
            val shape = sample(mask, width, rect, tag)
            rect.offset(run.left, run.top)
            parts.add(rect to shape)
        }
        if (parts.size < 2 || parts.none { identify(it.second) == '¥' }) return null
        parts.sortBy { it.first.left }
        for (i in 1 until parts.size) {
            if (parts[i - 1].first.right - parts[i].first.left > run.height() / 5) return null
        }
        return parts
    }

    // 比切字阈值更低地检查左侧留白，避免较浅的正负号或币种被分割时舍弃。
    private fun clearPrefix(ink: IntArray, w: Int, first: Rect, level: Int): Boolean {
        val h = first.height()
        if (first.left < h || first.width() < h * 0.46f) return false
        val start = maxOf(0, first.left - 2 * h)
        val limit = maxOf(14, level / 3)
        for (y in maxOf(0, first.top - h / 5) until minOf(ink.size / w, first.bottom + h / 5))
            for (x in start until first.left - 2) if (ink[y * w + x] > limit) return false
        return true
    }

    private fun aligned(boxes: List<Rect>, text: CharSequence, stage: Stage?): Boolean {
        stage?.name = "heights"
        val unit = text.indexOf('¥')
        val dot = text.length - 3
        val signedOnly = unit < 0 && text[0] == '-'
        val first = boxes[if (signedOnly) 1 else unit + 1]
        val cents = boxes[dot + 1]
        val h = first.height()
        if (h < 16 || cents.height() < 11 || cents.height().toFloat() !in h * 0.38f..h * 1.15f) return false
        fun pair(a: Rect, b: Rect) = abs(a.height() - b.height()) <= 1 + a.height() * 0.13f &&
            abs(a.bottom - b.bottom) <= 1 + a.height() * 0.10f
        if (!pair(cents, boxes.last()) || cents.top < first.top - h / 5 || cents.bottom > first.bottom + h / 5)
            return false
        for ((i, box) in boxes.withIndex()) {
            stage?.name = "gaps"
            if (i > 0 && box.left - boxes[i - 1].right > h * 0.65f) return false
            stage?.name = "alignment"
            when {
                signedOnly && i == 0 -> {
                    if (box.width().toFloat() !in h * 0.26f..h * 0.78f ||
                        box.height() > h * 0.24f || abs(box.centerY() - first.centerY()) > h * 0.23f) return false
                }
                i < unit -> {
                    val diff = abs(box.centerY() - boxes[unit].centerY())
                    if (diff > h * 0.35f) {
                        stage?.name = "signY" + diff * 10 / h
                        return false
                    }
                }
                i == unit -> {
                    // 字体回退时币种符号和数字不一定等高。仍须位于同一行且基线相邻。
                    val diff = abs(box.centerY() - first.centerY())
                    if (box.height() < h * 0.40f || box.height() > h * 1.48f ||
                        diff > h * 0.42f || abs(box.bottom - first.bottom) > h * 0.36f) {
                        stage?.name = "unitH" + box.height() * 10 / h + "Y" + diff * 10 / h +
                            "B" + abs(box.bottom - first.bottom) * 10 / h
                        return false
                    }
                }
                i == dot -> if (box.height() > h * 0.36f ||
                    minOf(abs(box.bottom - first.bottom), abs(box.bottom - cents.bottom)) > h * 0.16f) return false
                text[i] == ',' -> if (box.height() > h * 0.52f || box.top <= first.centerY() ||
                    box.bottom <= first.bottom) return false
                i < dot -> if (!pair(first, box)) return false
            }
        }
        return true
    }

    // 每格取四个子样本，用墨迹覆盖率比较。保留宽高比作为独立约束。
    private fun sample(ink: IntArray, w: Int, box: Rect, level: Int): Shape {
        val cells = IntArray(GRID * GRID)
        var mass = 0
        val n = GRID * 2
        for (gy in 0 until n) {
            val y = box.top + (2 * gy + 1) * box.height() / (2 * n)
            for (gx in 0 until n) {
                val x = box.left + (2 * gx + 1) * box.width() / (2 * n)
                if (ink[y * w + x] >= level) {
                    cells[gy / 2 * GRID + gx / 2]++
                    mass++
                }
            }
        }
        return Shape(cells, mass, box.width().toFloat() / box.height())
    }

    private fun identify(shape: Shape): Char? {
        var best = 1f
        var next = 1f
        var symbol = ' '
        for ((ch, ref) in models) {
            val ratio = abs(ref.aspect - shape.aspect) / maxOf(ref.aspect, shape.aspect)
            if (ratio > 0.34f) continue
            var delta = 0
            for (i in ref.cells.indices) delta += abs(ref.cells[i] - shape.cells[i])
            val cost = delta.toFloat() / (ref.mass + shape.mass) + 0.30f * ratio
            if (cost < best) {
                if (ch != symbol) next = best
                best = cost
                symbol = ch
            } else if (ch != symbol) next = minOf(next, cost)
        }
        // 同一个字符不同字重合并后，再与次优字符比较。货币符号使用更严格的门槛。
        return when {
            symbol == '¥' -> if (best <= 0.15f && next - best >= 0.11f) symbol else null
            symbol == '.' || symbol == ',' -> if (best <= 0.23f && next - best >= 0.05f) symbol else null
            best <= 0.17f && next - best >= 0.06f -> symbol
            else -> null
        }
    }

    // 厂商字体有开口和闭口的 4、宽窄不同的 ¥。分区复核同一参考字形的顶端、横画和底脚，
    // 防止整字相近却漏了局部笔画。人民币底脚居中，数字 4 的底脚在右侧。
    private fun mark(shape: Shape, symbol: Char): Boolean {
        var foot = 0
        var mass = 0
        for (i in GRID * (GRID - 2) until shape.cells.size) {
            foot += (i % GRID) * shape.cells[i]
            mass += shape.cells[i]
        }
        if (mass == 0) return false
        val center = foot.toFloat() / mass / (GRID - 1)
        if (symbol == '4' && center < 0.58f || symbol == '¥' && abs(center - 0.5f) > 0.12f) return false
        val band = GRID * GRID / 3
        return models.any { ref ->
            if (ref.symbol != symbol) return@any false
            for (zone in 0..2) {
                var error = 0
                var total = 0
                for (i in zone * band until (zone + 1) * band) {
                    val a = ref.shape.cells[i]
                    val b = shape.cells[i]
                    error += abs(a - b)
                    total += a + b
                }
                if (total == 0 || error > 0.24f * total) return@any false
            }
            true
        }
    }

    // 用本机系统字形生成参考。绘制分辨率只取决于归一化网格，与输入字号无关。
    private fun buildModels(): List<Model> = buildList {
        val side = GRID * 5
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = Color.WHITE; textSize = GRID * 3f }
            val pixels = IntArray(side * side)
            val bounds = Rect()
            for (font in listOf(Typeface.DEFAULT, Typeface.DEFAULT_BOLD, Typeface.MONOSPACE, Typeface.SERIF,
                    Typeface.create("sans-serif-medium", Typeface.NORMAL)).distinct()) {
                paint.typeface = font
                // 同时绘制拒绝项，非人民币或相似符号胜出时整行无法通过格式校验。
                for (c in "0123456789¥￥+−-,.\$*YV€£₩#") {
                    val s = c.toString()
                    paint.getTextBounds(s, 0, 1, bounds)
                    bitmap.eraseColor(Color.BLACK)
                    canvas.drawText(s, side / 2f - bounds.exactCenterX(), side / 2f - bounds.exactCenterY(), paint)
                    bitmap.getPixels(pixels, 0, side, 0, 0, side, side)
                    bounds.setEmpty()
                    for (i in pixels.indices) {
                        pixels[i] = pixels[i] and 255
                        if (pixels[i] >= 128) bounds.union(i % side, i / side, i % side + 1, i / side + 1)
                    }
                    if (bounds.isEmpty) continue
                    val ch = when (c) { '￥' -> '¥'; '−' -> '-'; else -> c }
                    add(Model(ch, sample(pixels, side, bounds, 128)))
                }
            }
        } finally {
            bitmap.recycle()
        }
    }
}
