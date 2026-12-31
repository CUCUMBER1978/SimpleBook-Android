package com.simplebook

import android.content.Context
import android.graphics.BitmapFactory
import com.simplebook.data.Db
import com.simplebook.data.Record
import com.simplebook.ui.LedgerImages
import com.simplebook.ui.displayNote
import java.io.ByteArrayOutputStream
import java.util.Calendar

/** 仅使用内存账本和内存流，不需要读写设备上用户的文件。 */
internal fun checkLedgerImages(context: Context) {
    val midnight = Calendar.getInstance().apply {
        clear()
        set(2026, Calendar.DECEMBER, 1)
    }.timeInMillis
    val records = Db(context, null).use { db ->
        check(LedgerImages(context, db.all(), "全部账单", true).pageCount == 0)
        db.insert(999999.99, 0, "其他", "", "手动", midnight - 1)
        db.insert(19.9, 0, "餐饮", "瑞幸咖啡 ¥19.90", "微信", midnight)
        db.insert(8000.0, 1, "工资", "收入，含奖金", "手动", midnight + 1000)
        check(db.queryMonth(2026, 12).size == 2 && db.all().size == 3)
        db.all()
    }
    val coffee = records.single { it.source == "微信" }
    check(coffee.displayNote() == "瑞幸咖啡")
    check(coffee.copy(source = "手动").displayNote() == coffee.note)
    check(coffee.copy(amount = 10.0).displayNote() == coffee.note)

    fun render(plan: LedgerImages, page: Int = 0): ByteArray {
        val bytes = ByteArrayOutputStream().use { out ->
            plan.writePng(context, page, out)
            out.toByteArray()
        }
        check(bytes.take(8) == listOf<Byte>(-119, 80, 78, 71, 13, 10, 26, 10))
        val dimensions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, dimensions)
        check(dimensions.outWidth == LedgerImages.WIDTH && dimensions.outHeight in 1..LedgerImages.MAX_HEIGHT)
        val decoded = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
            BitmapFactory.Options().apply { inSampleSize = 4 }))
        decoded.recycle()
        return bytes
    }

    fun single(rows: List<Record>, notes: Boolean) =
        render(LedgerImages(context, rows, "全部账单", notes).also { check(it.pageCount == 1) })
    val hidden = single(records, false)
    check(hidden.contentEquals(single(records.map { it.copy(note = "") }, true)))
    check(!hidden.contentEquals(single(records, true)))
    val many = List(92) { coffee.copy(id = it.toLong(), time = midnight + it * 1000L) }
    val multi = LedgerImages(context, many, "全部账单", true)
    check(multi.count == 92 && multi.pageCount > 1)
    repeat(multi.pageCount) { render(multi, it) }
    val longNote = coffee.copy(note = "超长备注，包含换行和表情 🐱\n".repeat(180))
    val wrapped = LedgerImages(context, listOf(longNote), "全部账单", true)
    check(wrapped.pageCount > 1 && wrapped.count == 1)
    check(single(listOf(longNote), false).contentEquals(single(listOf(coffee), false)))
    render(wrapped, wrapped.pageCount - 1)
}
