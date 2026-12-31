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

    // 首页、流水、编辑和统计共用同一组分类色。
    private val nightPalette = mapOf(
        "餐饮" to Color(0xFFFFB779), "购物" to Color(0xFF8DAEFF),
        "交通" to Color(0xFF62D9C6), "娱乐" to Color(0xFFBD9CFF),
        "居住" to Color(0xFFE2CC83), "通讯" to Color(0xFF76CEF8),
        "医疗" to Color(0xFFFF8E8A), "教育" to Color(0xFFA1D98B),
        "人情" to Color(0xFFFFA4CF), "转账" to Color(0xFF9599FC),
        "工资" to Color(0xFF6CE5C3), "红包" to Color(0xFFFF8C82),
        "退款" to Color(0xFF88B7FF)
    )

    private val dayPalette = mapOf(
        "餐饮" to Color(0xFFB35411), "购物" to Color(0xFF3865C4),
        "交通" to Color(0xFF008077), "娱乐" to Color(0xFF8250B8),
        "居住" to Color(0xFF906907), "通讯" to Color(0xFF08789E),
        "医疗" to Color(0xFFC53E46), "教育" to Color(0xFF467C30),
        "人情" to Color(0xFFB33879), "转账" to Color(0xFF6154C4),
        "工资" to Color(0xFF00745D), "红包" to Color(0xFFB73535),
        "退款" to Color(0xFF346EBA)
    )

    fun namesOf(type: Int): List<Pair<String, String>> = if (type == 0) expense else income

    fun emojiOf(category: String): String =
        (expense + income).firstOrNull { it.first == category }?.second ?: "🧾"

    fun colorOf(category: String, nightMode: Boolean): Color =
        if (nightMode) nightPalette[category] ?: Color(0xFFA7AFBE)
        else dayPalette[category] ?: Color(0xFF617280)
}
