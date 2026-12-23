package com.simplebook.data

/** 一条记账记录 */
data class Record(
    val id: Long,
    val amount: Double,     // 金额，恒为正数
    val type: Int,          // 0=支出 1=收入
    val category: String,   // 分类名称
    val note: String,       // 备注
    val source: String,     // 来源：微信 / 支付宝 / 手动 ...
    val time: Long          // 时间戳（毫秒）
)
