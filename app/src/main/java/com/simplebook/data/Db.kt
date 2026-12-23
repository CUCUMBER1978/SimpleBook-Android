package com.simplebook.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.Calendar
import com.simplebook.parser.PaymentInfo
import com.simplebook.parser.PaymentParser

/** 本地 SQLite 数据库：数据完全存储在手机本地，不上传任何地方 */
class Db(context: Context, name: String? = "simplebook.db") : SQLiteOpenHelper(context, name, null, 1) {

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
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun insert(amount: Double, type: Int, category: String, note: String, source: String, time: Long): Long {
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
    fun automatic(info: PaymentInfo, now: Long = System.currentTimeMillis()): Long {
        val db = writableDatabase
        db.beginTransaction()
        try {
            // 微信从转账结果切回聊天窗口时，红包卡片会复用刚才的金额。
            // 只拦截紧跟同额微信转出的红包候选，不影响退款和正常收款。
            if (info.type == 1 && info.source == "微信" && info.category == "红包") {
                val conflict = db.rawQuery(
                    "SELECT 1 FROM records WHERE time BETWEEN ? AND ? AND amount=? " +
                        "AND source='微信' AND type=0 AND category='转账' LIMIT 1",
                    arrayOf((now - 10000L).toString(), now.toString(), info.amount.toString())
                ).use { it.moveToFirst() }
                if (conflict) return PACKET_CONFLICT
            }
            val duplicate = db.rawQuery(
                "SELECT source FROM records WHERE time BETWEEN ? AND ? AND type=? AND amount=?",
                arrayOf((now - 180000).toString(), now.toString(), info.type.toString(), info.amount.toString())
            ).use { cursor ->
                var found = false
                while (!found && cursor.moveToNext()) found = PaymentParser.sameChannel(cursor.getString(0), info.source)
                found
            }
            if (duplicate) return -1
            val id = insert(info.amount, info.type, info.category, info.note, info.source, now)
            check(id > 0)
            db.setTransactionSuccessful()
            return id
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
                    db.update("records", ContentValues().apply { put("category", category) },
                        "$selection AND type=?", args + type.toString())
                }
                check(changed == part.size)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun update(record: Record) {
        val v = ContentValues().apply {
            put("amount", record.amount)
            put("type", record.type)
            put("category", record.category)
            put("note", record.note)
            put("source", record.source)
            put("time", record.time)
        }
        writableDatabase.update("records", v, "id=?", arrayOf(record.id.toString()))
    }

    fun delete(id: Long) {
        writableDatabase.delete("records", "id=?", arrayOf(id.toString()))
    }

    fun clearAll() {
        writableDatabase.delete("records", null, null)
    }

    fun count(): Long {
        val c = readableDatabase.rawQuery("SELECT COUNT(*) FROM records", null)
        return c.use { it.moveToFirst(); it.getLong(0) }
    }

    fun all(): List<Record> = query(0L, Long.MAX_VALUE)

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
