package com.simplebook.data

import com.simplebook.parser.StatementParser
import com.simplebook.parser.StatementParser.Entry

internal data class StatementPlan(
    val source: String, val entries: List<Entry>, val skipped: Int, val duplicates: Int,
    internal val allEntries: List<Entry>
)

/** 预览不写入。提交前再检查一次，避免预览期间刚收到的通知重复记账。 */
internal fun Db.previewStatement(statement: StatementParser.Result): StatementPlan {
    val unique = statement.entries.distinctBy { it.payment.reference ?: it }
    val matched = RecognitionLedger.statementMatches(readableDatabase, unique)
    val accepted = unique.filterIndexed { i, _ -> i !in matched }
    return StatementPlan(statement.source, accepted, statement.skipped, statement.entries.size - accepted.size, unique)
}

internal fun Db.importStatement(plan: StatementPlan, selected: Set<Int>): Int {
    val db = writableDatabase
    db.beginTransaction()
    try {
        // 再查整份预览，让原本就已匹配的行占用相应旧记录。只保存仍未匹配且被选中的行。
        val chosen = plan.entries.filterIndexed { i, _ -> i in selected }.toHashSet()
        val matched = RecognitionLedger.statementMatches(db, plan.allEntries)
        val verified = plan.allEntries.filterIndexed { i, entry -> i !in matched && entry in chosen }
        for (entry in verified) insertRecognized(entry.payment, entry.time)
        db.setTransactionSuccessful()
        return verified.size
    } finally { db.endTransaction() }
}
