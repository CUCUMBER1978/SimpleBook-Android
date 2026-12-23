package com.simplebook.util

import androidx.compose.ui.graphics.Color

/** 分类定义与配色 */
object Categories {

    val expense: List<Pair<String, String>> = listOf(
        "餐饮" to "🍜", "购物" to "🛍", "交通" to "🚗", "娱乐" to "🎮", "居住" to "🏠",
        "通讯" to "📱", "医疗" to "💊", "教育" to "📚", "人情" to "🎁", "转账" to "💸",
        "其他" to "🧾"
    )

    val income: List<Pair<String, String>> = listOf(
        "工资" to "💰", "红包" to "🧧", "转账" to "🔄", "退款" to "↩", "其他收入" to "🧾"
    )

    private val expensePalette = listOf(
        "#4E7CF6", "#2BB673", "#F6A93B", "#F36C8E", "#8E6FE8",
        "#29B6C7", "#F55F4E", "#8BC34A", "#78909C", "#C0A062", "#5B8DEF"
    )

    private val incomeColorMap = mapOf(
        "工资" to "#2BB673", "红包" to "#E5484D", "转账" to "#4E7CF6",
        "退款" to "#8E6FE8", "其他收入" to "#78909C"
    )

    fun namesOf(type: Int): List<Pair<String, String>> = if (type == 0) expense else income

    fun emojiOf(category: String): String =
        (expense + income).firstOrNull { it.first == category }?.second ?: "🧾"

    fun colorOf(category: String): Color {
        incomeColorMap[category]?.let { return Color(android.graphics.Color.parseColor(it)) }
        val idx = expense.indexOfFirst { it.first == category }
        return if (idx >= 0) Color(android.graphics.Color.parseColor(expensePalette[idx]))
        else Color(0xFF78909C)
    }
}
