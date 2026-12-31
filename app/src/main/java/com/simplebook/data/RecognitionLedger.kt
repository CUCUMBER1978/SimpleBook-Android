package com.simplebook.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.simplebook.parser.PaymentEvidence
import com.simplebook.parser.PaymentInfo
import com.simplebook.parser.PaymentNotice
import com.simplebook.parser.PaymentParser
import com.simplebook.parser.StatementParser.Entry
import com.simplebook.parser.isPurchase
import com.simplebook.parser.withDetailsFrom
import com.simplebook.util.Prefs
import kotlin.math.abs

/**
 * 只有自动生成的行才有可补全的识别信息。保留旧 records 表的全部字段和顺序。
 * edited 为 0 表示未编辑，1 表示已锁定，2 表示手动纠正了这家店的分类。
 */
internal object RecognitionLedger {
    fun create(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS recognition(
            recordId INTEGER PRIMARY KEY REFERENCES records(id) ON DELETE CASCADE,
            basis TEXT NOT NULL, merchant TEXT, shopKey TEXT,
            guessed INTEGER NOT NULL, edited INTEGER NOT NULL DEFAULT 0
        )""")
        // 银行通知可能先于钱包或商家到达。每个来源分别绑定编号，不能让首个来源覆盖其他来源。
        db.execSQL("""CREATE TABLE IF NOT EXISTS receipt_links(
            recordId INTEGER NOT NULL REFERENCES records(id) ON DELETE CASCADE,
            source TEXT NOT NULL, kind TEXT NOT NULL, reference TEXT,
            PRIMARY KEY(recordId, source, kind)
        )""")
        db.execSQL("CREATE INDEX IF NOT EXISTS by_receipt ON receipt_links(source,reference)")
        db.execSQL("CREATE INDEX IF NOT EXISTS by_shop ON recognition(shopKey,edited)")
    }

    private val digest = Regex("""(?:payment|merchant|order|refund)\.[a-f0-9]{32}""")
    private val wallets = setOf("微信", "支付宝", "云闪付")

    internal fun link(db: SQLiteDatabase, id: Long, info: PaymentInfo) {
        val ref = info.reference?.takeIf(digest::matches)
        db.execSQL("INSERT OR IGNORE INTO receipt_links(recordId,source,kind,reference) VALUES (?,?,?,?)",
            arrayOf(id, info.source, ref?.substringBefore('.').orEmpty(), ref))
    }

    fun remember(db: SQLiteDatabase, id: Long, info: PaymentInfo) {
        val values = ContentValues().apply {
            put("recordId", id)
            put("basis", info.basis)
            put("merchant", info.merchant)
            put("shopKey", info.merchant?.takeIf { info.isPurchase }?.let(PaymentEvidence::merchantKey))
            put("guessed", info.guessed)
        }
        check(db.insertWithOnConflict("recognition", null, values, SQLiteDatabase.CONFLICT_REPLACE) > 0)
        link(db, id, info)
    }

    fun correct(db: SQLiteDatabase, original: Record, edited: Record, learn: Boolean) {
        val keepShop = original.type == 0 && edited.type == 0 && edited.note == original.note &&
            edited.source == original.source && edited.category != "转账"
        if (keepShop && learn && original.category != edited.category && edited.category != "其他") {
            // 3.0.3 及更早版本没有识别附表。只在用户纠正可核实的旧自动记录时补建。
            Prefs.recordMerchant(original)?.let { name ->
                db.execSQL("INSERT OR IGNORE INTO recognition(recordId,basis,merchant,shopKey,guessed,edited) " +
                    "VALUES (?,'',?,?,0,2)", arrayOf(edited.id, name, PaymentEvidence.merchantKey(name)))
            }
        }
        val values = ContentValues().apply {
            if (!keepShop) {
                putNull("shopKey")
                putNull("merchant")
            }
            if (keepShop && learn && original.category != edited.category && edited.category != "其他") put("edited", 2)
            else if (!keepShop || original.category != edited.category) put("edited", 1)
        }
        if (values.size() > 0) db.update("recognition", values, "recordId=?", arrayOf(edited.id.toString()))
        // 即便只改过日期或金额，也不再由迟到的识别结果改写。
        db.execSQL("UPDATE recognition SET edited=1 WHERE recordId=? AND edited=0", arrayOf(edited.id))
    }

    fun applyHistory(db: SQLiteDatabase, info: PaymentInfo): PaymentInfo {
        if (!info.isPurchase || info.guessed && info.basis !in setOf("平台", "商户") ||
            info.merchant == null) return info
        val key = PaymentEvidence.merchantKey(info.merchant)
        // 仅参考最近两次亲手改过的同名店铺。自动猜测不进入学习样本，冲突时放弃推断。
        val corrections = db.rawQuery(
            "SELECT category FROM recognition m JOIN records r ON r.id=m.recordId " +
                "WHERE m.shopKey=? AND m.edited=2 AND r.type=0 ORDER BY r.time DESC,r.id DESC LIMIT 2",
            arrayOf(key)
        ).use { rows -> buildList { while (rows.moveToNext()) add(rows.getString(0)) } }
        if (corrections.size < 2) return info
        val category = corrections.distinct().singleOrNull() ?: return info
        return info.copy(category = category, guessed = true, basis = "历史纠正")
    }

    private data class Candidate(
        val id: Long, val time: Long, val info: PaymentInfo, val locked: Boolean, val bankPair: Boolean,
        val score: Int, val unique: Boolean = false
    )

    private class Links(db: SQLiteDatabase, id: Long) {
        val sources = mutableSetOf<String>()
        val references = mutableMapOf<Pair<String, String>, String>()
        init {
            db.rawQuery("SELECT source,kind,reference FROM receipt_links WHERE recordId=?", arrayOf(id.toString())).use { c ->
                while (c.moveToNext()) {
                    val source = c.getString(0)
                    sources.add(source)
                    if (!c.isNull(2)) references[source to c.getString(1)] = c.getString(2)
                }
            }
        }

        fun incompatible(next: PaymentInfo): Boolean {
            val ref = next.reference
            if (ref != null) {
                val stored = references[next.source to ref.substringBefore('.')]
                if (stored != null) return stored != ref
            }
            if (next.source in sources) return false
            // 一笔支付只能对应一个钱包、一个银行来源及一个商家应用，防止共用同一条中间回执。
            return when (next.source) {
                in wallets -> sources.any { it in wallets }
                in PaymentNotice.bankSources -> sources.any { it in PaymentNotice.bankSources }
                in PaymentParser.sources.values -> sources.any { it in PaymentParser.sources.values && it !in wallets }
                else -> false
            }
        }
    }

    /** 有同一交易号时，可拦截三分钟以外的旧页面。退款编号与原支付编号分开处理。 */
    private fun exactRecord(db: SQLiteDatabase, next: PaymentInfo): Long? {
        val ref = next.reference?.takeIf(digest::matches)
        return ref?.takeIf { it.startsWith("payment.") || it.startsWith("refund.") }?.let {
            db.rawQuery("SELECT recordId FROM receipt_links WHERE source=? AND reference=? LIMIT 1",
                arrayOf(next.source, it)).use { c -> if (c.moveToFirst()) c.getLong(0) else null }
        }
    }

    private fun candidate(db: SQLiteDatabase, next: PaymentInfo, now: Long, start: Long, end: Long,
                          exactId: Long?, used: Set<Long> = emptySet()): Candidate? =
        db.rawQuery(
            "SELECT r.id,r.time,r.source,r.category,r.note,m.guessed,m.merchant,m.basis,m.edited " +
                "FROM records r LEFT JOIN recognition m ON m.recordId=r.id " +
                "WHERE r.time BETWEEN ? AND ? AND r.type=? AND r.amount=? ORDER BY r.time DESC,r.id DESC",
            arrayOf(start.toString(), end.toString(), next.type.toString(), next.amount.toString())
        ).use { c ->
            var match: Candidate? = null
            var count = 0
            while (c.moveToNext()) {
                val id = c.getLong(0)
                if (id in used || exactId != null && id != exactId) continue
                val source = c.getString(2)
                val old = PaymentInfo(next.amount, next.type, c.getString(3), c.getString(4), source,
                    c.getInt(5) == 1, c.getString(6), c.getString(7).orEmpty())
                val elapsed = abs(c.getLong(1) - now)
                val bankPair = (source in PaymentNotice.bankSources && next.source in PaymentParser.sources.values) ||
                    (next.source in PaymentNotice.bankSources && source in PaymentParser.sources.values)
                if (!PaymentParser.sameChannel(source, next.source) && !bankPair) continue
                val sameRef = exactId != null
                val locked = c.isNull(8) || c.getInt(8) != 0
                val bothShops = old.merchant != null && next.merchant != null
                val links = Links(db, id)
                if (!sameRef) {
                    if (links.incompatible(next)) continue
                    if (PaymentEvidence.differentMerchants(old, next)) {
                        // 不同来源可能分别给出平台和商家名。只有极近的跨渠道回执、或同屏的
                        // 单个 OCR 错字才沿用同一笔，且不能用不同商户去改写原记录。
                        if (source == next.source) {
                            val a = old.merchant.orEmpty()
                            val b = next.merchant.orEmpty()
                            if (elapsed > 2500 || a.length < 4 || a.length != b.length ||
                                a.indices.count { a[it] != b[it] } > 1) continue
                        } else if (elapsed > 12_000) continue
                    }
                    if (bankPair && elapsed > 60_000 && !bothShops) continue
                    if (!locked && !bankPair && PaymentEvidence.differentPurpose(old, next)) continue
                }
                val score = (if (sameRef) 100 else 0) +
                    (if (bothShops && !PaymentEvidence.differentMerchants(old, next)) 8 else 0) +
                    (if (source == next.source || next.source in links.sources) 4 else 0) +
                    (if (elapsed <= 12_000) 2 else 0)
                count++
                if (match == null || match.score < score ||
                    match.score == score && elapsed < abs(match.time - now))
                    match = Candidate(c.getLong(0), c.getLong(1), old, locked, bankPair, score)
            }
            if (count == 1) match?.copy(unique = true) else match
        }

    /**
     * 每笔已有记录在同一批对账中只能抵消一行。先锁定明确单号，然后按来源、商家及时间
     * 把最接近的候选配对。保留其余同额交易供用户勾选，倒序导出的账单也适用。
     */
    fun statementMatches(db: SQLiteDatabase, entries: List<Entry>): Set<Int> {
        if (entries.isEmpty() || db.rawQuery("SELECT 1 FROM records LIMIT 1", null).use { !it.moveToFirst() })
            return emptySet()
        val occupied = hashSetOf<Long>()
        val matched = hashSetOf<Int>()
        for ((index, entry) in entries.withIndex()) {
            val id = exactRecord(db, entry.payment) ?: continue
            occupied.add(id)
            matched.add(index)
        }
        if (matched.size == entries.size) return matched
        fun find(index: Int): Candidate? {
            val entry = entries[index]
            return candidate(db, entry.payment, entry.time, entry.time - 180_000L,
                entry.time + 180_000L, null, occupied)
        }
        val possible = entries.indices.mapNotNull { i ->
            if (i in matched) null else find(i)?.let { i to it }
        }.sortedWith(compareByDescending<Pair<Int, Candidate>> { it.second.score }
            .thenBy { abs(it.second.time - entries[it.first].time) }
            .thenBy { entries[it.first].time })
        for ((i, best) in possible) {
            val chosen = if (best.id !in occupied) best else find(i) ?: continue
            occupied.add(chosen.id)
            matched.add(i)
        }
        return matched
    }

    fun match(db: SQLiteDatabase, next: PaymentInfo, now: Long, start: Long, end: Long, enrich: Boolean): Capture? {
        val exactId = exactRecord(db, next)
        if (exactId != null && !enrich) return Capture(-1L)
        val best = candidate(db, next, now, start, end, exactId)
            ?: return if (exactId == null) null else Capture(-1L)
        if (!enrich) return Capture(-1L)
        val old = best.info
        if (best.locked || abs(now - best.time) > (if (best.bankPair) 60_000L else 30_000L)) {
            // 单号常在打开详情后才出现。仅补充唯一、同渠道的去重凭据，绝不覆写用户内容。
            if (best.unique && old.source == next.source &&
                (next.reference?.startsWith("payment.") == true || next.reference?.startsWith("refund.") == true) &&
                !PaymentEvidence.differentMerchants(old, next) && !PaymentEvidence.differentPurpose(old, next))
                link(db, best.id, next)
            return Capture(-1L)
        }
        link(db, best.id, next)
        val better = old.withDetailsFrom(next, best.bankPair)
        if (better != old) {
            val values = ContentValues().apply {
                put("note", better.note)
                put("category", better.category)
            }
            check(db.update("records", values, "id=?", arrayOf(best.id.toString())) == 1)
            remember(db, best.id, better)
            return Capture(best.id, better, updated = true)
        }
        return Capture(-1L)
    }
}

internal data class Capture(val id: Long, val info: PaymentInfo? = null, val updated: Boolean = false)
