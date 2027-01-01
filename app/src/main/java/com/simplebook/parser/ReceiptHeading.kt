package com.simplebook.parser

/**
 * 模糊的结果标题只用于定位需要二次确认的文字块，不作为成交依据。
 * 只有对同一块像素单独识别得到完整、一致的原词，才允许替换整行。
 */
internal object ReceiptHeading {
    private val clipped = Regex("""[ \t|丨]""")
    private val damaged = Regex(
        """(交易|支付|付款|转账|收款|退款|退费|扣费|扣款|缴费|消费|代扣|充值|拼单|拼团|成团|红包发送)(?:成?[戌戍戊咸城]|成[城成])功"""
    )
    private val opposite = Regex("""失败|未|取消|关闭|撤|待|拒|申请|提交|处理中|提示|冻结|示例|后可|后才|即可|预约|退款中|确认""")
    private val otherState = Regex("""(?:支付|交易|付款|退款|收款|转账|充值|扣款|扣费|缴费|消费|拼单|拼团|红包发送)(?:成功|完成|已到账)""")
    private fun key(text: String) = text.trim().replace(clipped,"").replace("扣費","扣费").replace("繳費","缴费")

    fun candidate(line: String): String? {
        if (line.length !in 3..18) return null
        val label = key(line)
        return when (label) {
            "#单成功","并单成功","拚单成功" -> "拼单成功"
            "交品成功","交吊成功","交品咸功","交吊咸功" -> "交易成功"
            "工资到贴","工资到贴账","工贪到账" -> "工资到账"
            "お款成功","わ款咸功" -> "扣款成功"
            "お费成功" -> "扣费成功"
            "退款已到架","退款已到保" -> "退款已到账"
            "支付先成","支付完戌","支付兒成" -> "支付完成"
            "支付成本","支付成中" -> "支付成功"
            "缴费成" -> "缴费成功"
            "扣款成" -> "扣款成功"
            "付款先成","付款完戌" -> "付款完成"
            "收款成","收款成:","收款成：","收歡成功","收歉成功","收欵成功" -> "收款成功"
            "付歉成功","付欵成功","付款歉成功","付散成功" -> "付款成功"
            "退散成功","退散成戌功","退歉成戌功" -> "退款成功"
            "转账己到账","转帐己到账" -> "转账已到账"
            "退款散已到账","退歉已到账" -> "退款已到账"
            else -> damaged.matchEntire(label)?.let { it.groupValues[1] + "成功" }
        }
    }

    fun verified(raw: String, original: String, proof: String?): String {
        if (proof.isNullOrBlank()) return raw
        val expected = candidate(original) ?: return raw
        val recognized = proof.lineSequence().map { key(it) }.toList()
        if (expected !in recognized || recognized.any {
                opposite.containsMatchIn(it) || it != expected && otherState.containsMatchIn(it)
            }) return raw
        val rows = raw.lines()
        val index = rows.indices.singleOrNull { rows[it] == original } ?: return raw
        if (rows.count { candidate(it) != null } != 1) return raw
        return rows.mapIndexed { i, value -> if (i == index) expected else value }.joinToString("\n")
    }
}
