package com.simplebook.parser

/** 只为手动新建时的备注提供建议，不改变用户指定的收支方向。 */
internal object NoteCategory {
    private val salary = Regex("工资|薪水|薪酬|薪资|年终奖|劳务报酬")
    private val packet = Regex("红包|压岁钱")
    private val transfer = Regex("转账|转帐|汇款|收款|转入|转出")
    private val refund = Regex("退款|退货|退回|退费|退差价")
    private val meal = Regex("早饭|早餐|午饭|午餐|晚饭|晚餐|夜宵|宵夜|买饭|吃饭|聚餐")
    fun suggest(note: String, type: Int): String? {
        val text = note.trim().take(120)
        if (text.length < 2) return null
        if (type == 1) return when {
            refund.containsMatchIn(text) -> "退款"
            packet.containsMatchIn(text) -> "红包"
            salary.containsMatchIn(text) -> "工资"
            transfer.containsMatchIn(text) -> "转账"
            else -> "其他收入"
        }
        if (packet.containsMatchIn(text)) return "人情"
        val inference = MerchantClassifier.infer("商品说明：$text", "")
        return when {
            inference.guessed -> inference.category
            meal.containsMatchIn(text) -> "餐饮"
            transfer.containsMatchIn(text) -> "转账"
            else -> "其他"
        }
    }
}
