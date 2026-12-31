package com.simplebook.data

import android.graphics.Bitmap
import com.simplebook.parser.PaymentEvidence
import com.simplebook.parser.PaymentInfo
import java.nio.ByteBuffer
import java.security.MessageDigest

/** 用解码后的像素查重。内存开销限于一行，不存图像、文件名、路径和原始订单号。 */
internal fun receiptKey(bitmap: Bitmap): String {
    val hash = MessageDigest.getInstance("SHA-256")
    hash.update(ByteBuffer.allocate(8).putInt(bitmap.width).putInt(bitmap.height).array())
    val pixels = IntArray(bitmap.width)
    val row = ByteBuffer.allocate(bitmap.width * 4)
    val view = row.asIntBuffer()
    for (y in 0 until bitmap.height) {
        bitmap.getPixels(pixels, 0, pixels.size, 0, y, pixels.size, 1)
        view.position(0)
        view.put(pixels)
        hash.update(row.array())
    }
    return PaymentEvidence.digestKey("image", hash.digest())
}

/** 只在文件相同或有可靠流水号时阻止重复导入。不同截图不能只因金额一致而互相抵消。 */
internal fun Db.importReceipt(info: PaymentInfo, time: Long, imageKey: String, wallet: PaymentInfo?): Long {
    require(info.source == "截图导入" && imageKey.matches(Regex("""image\.[a-f0-9]{32}""")))
    val db = writableDatabase
    db.beginTransaction()
    try {
        fun exists(source: String, key: String?) = key != null &&
            (key == imageKey || key.startsWith("payment.") || key.startsWith("refund.")) &&
            db.rawQuery("SELECT 1 FROM receipt_links WHERE source=? AND reference=? LIMIT 1",
                arrayOf(source, key)).use { it.moveToFirst() }
        if (exists(info.source, imageKey) || exists(info.source, info.reference) ||
            wallet != null && exists(wallet.source, wallet.reference)) return -1L
        val id = insertRecognized(info, time)
        db.execSQL("INSERT INTO receipt_links(recordId,source,kind,reference) VALUES (?,?,'image',?)",
            arrayOf(id, info.source, imageKey))
        if (wallet != null) RecognitionLedger.link(db, id, wallet)
        db.setTransactionSuccessful()
        return id
    } finally {
        db.endTransaction()
    }
}
