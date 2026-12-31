package com.simplebook.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import com.simplebook.R
import com.simplebook.data.Record
import com.simplebook.util.Categories
import java.io.OutputStream
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 从同一份账本快照排版和绘制。每次只分配一页的位图，长备注也按行分页。 */
internal class LedgerImages(
    context: Context,
    records: List<Record>,
    private val title: String,
    includeNotes: Boolean
) {
    companion object {
        const val WIDTH = 1080
        const val MAX_HEIGHT = 7200
        private const val HEADER = 640
        private const val FOOTER = 100
        private const val LINE = 48
        private const val ROW = 106
        private const val BODY = MAX_HEIGHT - HEADER - FOOTER
    }

    private class Entry(r: Record, val lines: List<String>, val continued: Boolean) {
        val category = r.category
        val amount = r.amount
        val incoming = r.type == 1
        val height = ROW + LINE * lines.size
    }

    private class Page {
        val entries = mutableListOf<Entry>()
        var height = 0
    }

    private val regular = ResourcesCompat.getFont(context, R.font.ledger_text) ?: Typeface.DEFAULT
    private val bold = ResourcesCompat.getFont(context, R.font.ledger_bold) ?: Typeface.DEFAULT_BOLD
    private val amount = ResourcesCompat.getFont(context, R.font.amount_bold) ?: Typeface.DEFAULT_BOLD
    private val detail = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = regular
        textSize = 32f
        color = NightScheme.onSurfaceVariant.toArgb()
    }
    private val pages = mutableListOf<Page>()
    val pageCount get() = pages.size
    val count = records.size
    private val dates: String
    private val income: BigDecimal
    private val expense: BigDecimal

    init {
        val date = SimpleDateFormat("yyyy.MM.dd", Locale.CHINA)
        val time = SimpleDateFormat("yyyy.MM.dd  HH:mm:ss", Locale.CHINA)
        val ordered = records.sortedByDescending { it.time }
        dates = if (ordered.isEmpty()) "" else {
            val start = date.format(Date(ordered.last().time))
            val end = date.format(Date(ordered.first().time))
            if (start == end) start else "$start – $end"
        }
        var received = BigDecimal.ZERO
        var spent = BigDecimal.ZERO
        for (r in ordered) {
            val value = BigDecimal.valueOf(r.amount).setScale(2, RoundingMode.HALF_UP)
            if (r.type == 1) received += value else spent += value
            val note = if (includeNotes) r.displayNote().trim() else ""
            val description = listOf(time.format(Date(r.time)), r.source, note)
                .filter { it.isNotBlank() }.joinToString("  ·  ")
            wrap(description).chunked((BODY - ROW) / LINE).forEachIndexed { part, text ->
                val entry = Entry(r, text, part > 0)
                val page = pages.lastOrNull()?.takeIf { it.height + entry.height <= BODY }
                    ?: Page().also { pages.add(it) }
                page.entries.add(entry)
                page.height += entry.height
            }
        }
        income = received
        expense = spent
    }

    private fun wrap(text: String): List<String> {
        val width = 910
        if ('\n' !in text && detail.measureText(text) <= width) return listOf(text)
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, detail, width)
            .setIncludePad(false).build()
        return List(layout.lineCount) {
            text.substring(layout.getLineStart(it), layout.getLineEnd(it)).trimEnd()
        }
    }

    /** 由调用方负责关闭流；压缩失败不能当作图片已保存。 */
    fun writePng(context: Context, index: Int, output: OutputStream) {
        val page = pages[index]
        val bitmap = Bitmap.createBitmap(WIDTH, HEADER + page.height + FOOTER, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(NightScheme.background.toArgb())
            canvas.drawHeader(context)
            var top = HEADER.toFloat()
            for (entry in page.entries) {
                canvas.drawEntry(entry, top)
                top += entry.height
            }
            canvas.label("共 $count 笔", 52f, top + 62, 30f, regular, NightScheme.onSurfaceVariant.toArgb())
            if (pageCount > 1) canvas.label("第 ${index + 1} / $pageCount 张", 1028f,
                top + 62, 30f, regular, NightScheme.onSurfaceVariant.toArgb(), right = true)
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
        } finally {
            bitmap.recycle()
        }
    }

    private fun Canvas.label(
        value: String, x: Float, y: Float, size: Float, font: Typeface, tint: Int,
        maxWidth: Float = 960f, right: Boolean = false
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tint
            typeface = font
            textSize = size
            if (right) textAlign = Paint.Align.RIGHT
        }
        val measured = paint.measureText(value)
        if (measured > maxWidth) paint.textSize *= maxWidth / measured
        drawText(value, x, y, paint)
    }

    private fun Canvas.drawHeader(context: Context) {
        val white = NightScheme.onSurface.toArgb()
        val mint = 0xffbddad2.toInt()
        val logo = BitmapFactory.decodeResource(context.resources, R.drawable.ic_launcher_premium,
            BitmapFactory.Options().apply { inSampleSize = 8 })
        if (logo != null) {
            save()
            clipPath(Path().apply { addCircle(87f, 78f, 37f, Path.Direction.CW) })
            drawBitmap(logo, null, RectF(37f, 28f, 137f, 128f), Paint(Paint.FILTER_BITMAP_FLAG))
            restore()
            logo.recycle()
        }
        label("简记账", 141f, 95f, 48f, bold, white)
        label(title, 1028f, 93f, 38f, bold, white, right = true)
        val card = Path().apply { addRoundRect(48f, 151f, 1032f, 525f, 52f, 52f, Path.Direction.CW) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(48f, 151f, 900f, 525f,
                0xff1b443d.toInt(), 0xff102526.toInt(), Shader.TileMode.CLAMP)
        }
        drawPath(card, paint)
        save()
        clipPath(card)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f
        paint.shader = LinearGradient(560f, 0f, 1040f, 0f, 0x006ce5c3, 0x886ce5c3.toInt(), Shader.TileMode.CLAMP)
        for (n in 0..36) {
            val t = n / 36f
            drawPath(Path().apply {
                moveTo(555f, 300f - t * 220)
                cubicTo(710f, 400f - 410 * t, 875f, 40f + 370 * t, 1070f, 235f - 270 * t)
            }, paint)
        }
        restore()
        label("结余", 96f, 228f, 36f, regular, mint)
        label(displayMoney(income - expense), 94f, 337f, 96f, amount, white, 880f)
        paint.shader = null
        paint.color = 0x30ffffff
        drawLine(96f, 376f, 984f, 376f, paint)
        label("支出", 96f, 431f, 32f, regular, mint)
        label("收入", 562f, 431f, 32f, regular, mint)
        label(displayMoney(expense), 96f, 489f, 47f, amount, white, 418f)
        label(displayMoney(income), 562f, 489f, 47f, amount, white, 418f)
        label("收支明细", 52f, 613f, 43f, bold, white)
        label(dates, 1028f, 611f, 32f, regular, NightScheme.onSurfaceVariant.toArgb(), right = true)
    }

    private fun Canvas.drawEntry(entry: Entry, top: Float) {
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Categories.colorOf(entry.category, nightMode = true).toArgb()
        }
        drawCircle(68f, top + 55f, 12f, pen)
        val category = if (entry.continued) entry.category + "（续）" else entry.category
        label(category, 107f, top + 70f, 41f, bold, NightScheme.onSurface.toArgb(), 480f)
        if (!entry.continued) {
            label((if (entry.incoming) "+" else "-") + displayMoney(entry.amount),
                1028f, top + 73f, 48f, amount, (if (entry.incoming) NightScheme.primary else NightScheme.onSurface).toArgb(),
                410f, right = true)
        }
        entry.lines.forEachIndexed { i, line -> drawText(line, 107f, top + 123f + i * LINE, detail) }
        pen.color = NightScheme.outlineVariant.toArgb()
        pen.strokeWidth = 1.5f
        drawLine(52f, top + entry.height, 1028f, top + entry.height, pen)
    }
}
