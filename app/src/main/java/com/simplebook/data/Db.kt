package com.simplebook.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.Calendar
import com.simplebook.parser.PaymentInfo

/** 本地 SQLite 数据库：数据完全存储在手机本地，不上传任何地方 */
class Db(context: Context, name: String? = "simplebook.db") : SQLiteOpenHelper(context, name, null, 2) {
    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS records (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                amount REAL NOT NULL,
                type INTEGER NOT NULL,
                category TEXT NOT NULL,
                note TEXT NOT NULL DEFAULT '',
                source TEXT NOT NULL DEFAULT '',
                time INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_records_time ON records(time)")
        RecognitionLedger.create(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) RecognitionLedger.create(db)
    }

    internal fun applyHistory(info: PaymentInfo) = RecognitionLedger.applyHistory(readableDatabase, info)

    fun classificationBasis(id: Long): String? = readableDatabase.rawQuery(
        "SELECT basis,edited FROM recognition WHERE recordId=?", arrayOf(id.toString())
    ).use { row -> if (row.moveToFirst() && row.getInt(1) == 0) row.getString(0) else null }

    internal fun insertRecognized(info: PaymentInfo, time: Long): Long {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val id = insert(info.amount, info.type, info.category, info.note.trim(), info.source, time)
            check(id > 0)
            RecognitionLedger.remember(db, id, info)
            db.setTransactionSuccessful()
            return id
        } finally { db.endTransaction() }
    }

    fun insert(amount: Double, type: Int, category: String, note: String, source: String, time: Long): Long {
        validateFields(amount, type, category, time)
        val v = ContentValues().apply {
            put("amount", amount)
            put("type", type)
            put("category", category)
            put("note", note)
            put("source", source)
            put("time", time)
        }
        return writableDatabase.insert("records", null, v)
    }

    companion object {
        const val PACKET_CONFLICT = -2L
    }

    // 查重和写入共用一个事务，进程重启也能识别钱包与商家返回页的同一笔。
    fun automatic(info: PaymentInfo, now: Long = System.currentTimeMillis()): Long =
        capture(info, now, enrich = false).id

    internal fun capture(info: PaymentInfo, now: Long, enrich: Boolean = true): Capture {
        validateFields(info.amount, info.type, info.category, now)
        val db = writableDatabase
        db.beginTransaction()
        try {
            // 微信从转账结果切回聊天窗口时，红包卡片会复用刚才的金额。
            // 只拦截紧跟同额微信转出的红包候选，不影响退款和正常收款。
            if (info.type == 1 && info.source == "微信" && info.category == "红包") {
                val packetStart = windowStart(now, 10000L)
                val packetEnd = windowEnd(now, 10000L)
                val packetRef = info.reference?.takeIf { it.startsWith("payment.") }.orEmpty()
                val conflict = db.rawQuery(
                    "SELECT 1 FROM records r LEFT JOIN receipt_links l ON l.recordId=r.id AND l.source='微信' " +
                        "AND l.kind='payment' LEFT JOIN recognition m ON m.recordId=r.id " +
                        "WHERE r.time BETWEEN ? AND ? AND r.amount=? " +
                        "AND (r.source='微信' OR l.source='微信') AND r.type=0 " +
                        "AND (r.category='转账' OR m.basis='转账用途') " +
                        "AND (?='' OR l.reference IS NULL OR l.reference=?) LIMIT 1",
                    arrayOf(packetStart.toString(), packetEnd.toString(), info.amount.toString(), packetRef, packetRef)
                ).use { it.moveToFirst() }
                if (conflict) return Capture(PACKET_CONFLICT)
            }
            // 设备时钟可能在交易之间回拨。按绝对时间窗口去重，避免回拨后同一笔再次入账。
            val duplicateStart = windowStart(now, 180000L)
            val duplicateEnd = windowEnd(now, 180000L)
            val saved = RecognitionLedger.match(db, info, now, duplicateStart, duplicateEnd, enrich)
                ?: Capture(insertRecognized(info, now), info)
            db.setTransactionSuccessful()
            return saved
        } finally { db.endTransaction() }
    }

    fun batch(ids: Set<Long>, category: String?, type: Int?) {
        require(ids.isNotEmpty() && ids.all { it > 0 })
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (part in ids.chunked(400)) {
                val selection = "id IN (" + part.joinToString(",") { "?" } + ")"
                val args = part.map { it.toString() }.toTypedArray()
                val changed = if (category == null) db.delete("records", selection, args) else {
                    require(type == 0 || type == 1)
                    require(category.isNotBlank()) { "category must not be blank" }
                    db.update("recognition", ContentValues().apply { put("edited", 1) },
                        selection.replace("id IN", "recordId IN"), args)
                    db.update("records", ContentValues().apply { put("category", category) },
                        "$selection AND type=?", args + type.toString())
                }
                check(changed == part.size)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun update(record: Record, learnCorrection: Boolean = false, initial: Record? = null,
               pickedCategory: Boolean = false): Record {
        require(record.id > 0) { "record id must be positive" }
        validateFields(record.amount, record.type, record.category, record.time)
        val db = writableDatabase
        db.beginTransaction()
        try {
            val previous = checkNotNull(getById(record.id))
            // 编辑期间可能收到同一笔支付的门店和类别，保留用户没有主动改写的字段。
            val merged = if (initial == null) record else {
                require(initial.id == record.id)
                record.copy(
                    amount = if (record.amount == initial.amount) previous.amount else record.amount,
                    type = if (record.type == initial.type) previous.type else record.type,
                    category = if (!pickedCategory && record.category == initial.category && record.type == initial.type)
                        previous.category else record.category,
                    note = if (record.note == initial.note) previous.note else record.note,
                    time = if (record.time == initial.time) previous.time else record.time
                )
            }
            val v = ContentValues().apply {
                put("amount", merged.amount)
                put("type", merged.type)
                put("category", merged.category)
                put("note", merged.note)
                put("source", merged.source)
                put("time", merged.time)
            }
            check(db.update("records", v, "id=?", arrayOf(record.id.toString())) == 1)
            RecognitionLedger.correct(db, previous, merged, learnCorrection)
            db.setTransactionSuccessful()
            return merged
        } finally { db.endTransaction() }
    }

    /** Keep the database invariant at every write boundary. */
    private fun validateFields(
        amount: Double,
        type: Int,
        category: String,
        time: Long
    ) {
        require(amount.isFinite() && amount > 0.0 && amount < 1_000_000.0) {
            "amount must be finite, positive, and less than 1,000,000"
        }
        require(type == 0 || type == 1) { "type must be 0 (expense) or 1 (income)" }
        require(category.isNotBlank()) { "category must not be blank" }
        // note/source are intentionally allowed to be blank. Notes are optional in
        // the manual form, and an empty source is valid for imported legacy rows.
        require(time != Long.MIN_VALUE) { "time is invalid" }
    }

    private fun windowStart(value: Long, delta: Long): Long =
        if (value < Long.MIN_VALUE + delta) Long.MIN_VALUE + 1L else value - delta

    private fun windowEnd(value: Long, delta: Long): Long =
        if (value > Long.MAX_VALUE - delta) Long.MAX_VALUE else value + delta

    fun delete(id: Long): Boolean {
        require(id > 0) { "record id must be positive" }
        return writableDatabase.delete("records", "id=?", arrayOf(id.toString())) == 1
    }

    fun clearAll() {
        writableDatabase.delete("records", null, null)
    }

    fun count(): Long {
        val c = readableDatabase.rawQuery("SELECT COUNT(*) FROM records", null)
        return c.use { it.moveToFirst(); it.getLong(0) }
    }

    fun all(): List<Record> = query(Long.MIN_VALUE + 1L, Long.MAX_VALUE)

    fun getById(id: Long): Record? {
        val c = readableDatabase.rawQuery(
            "SELECT * FROM records WHERE id = ?",
            arrayOf(id.toString())
        )
        return c.use {
            if (it.moveToFirst()) {
                Record(
                    id = it.getLong(0),
                    amount = it.getDouble(1),
                    type = it.getInt(2),
                    category = it.getString(3),
                    note = it.getString(4),
                    source = it.getString(5),
                    time = it.getLong(6)
                )
            } else {
                null
            }
        }
    }

    fun queryMonth(year: Int, month: Int): List<Record> {
        val (start, end) = monthRange(year, month)
        return query(start, end)
    }

    fun query(start: Long, end: Long): List<Record> {
        val c = readableDatabase.rawQuery(
            "SELECT * FROM records WHERE time >= ? AND time < ? ORDER BY time DESC",
            arrayOf(start.toString(), end.toString())
        )
        return c.use {
            buildList {
                while (it.moveToNext()) {
                    add(
                        Record(
                            id = it.getLong(0),
                            amount = it.getDouble(1),
                            type = it.getInt(2),
                            category = it.getString(3),
                            note = it.getString(4),
                            source = it.getString(5),
                            time = it.getLong(6)
                        )
                    )
                }
            }
        }
    }

    /** 某月某类型的分类汇总，按金额降序 */
    fun sumByCategory(year: Int, month: Int, type: Int): List<Pair<String, Double>> {
        val (start, end) = monthRange(year, month)
        val c = readableDatabase.rawQuery(
            "SELECT category, SUM(amount) AS s FROM records " +
                "WHERE time >= ? AND time < ? AND type = ? GROUP BY category ORDER BY s DESC",
            arrayOf(start.toString(), end.toString(), type.toString())
        )
        return c.use {
            buildList {
                while (it.moveToNext()) add(it.getString(0) to it.getDouble(1))
            }
        }
    }

    private fun monthRange(year: Int, month: Int): Pair<Long, Long> {
        val cal = Calendar.getInstance()
        cal.clear()
        cal.set(year, month - 1, 1, 0, 0, 0)
        val start = cal.timeInMillis
        cal.add(Calendar.MONTH, 1)
        val end = cal.timeInMillis
        return start to end
    }
}
