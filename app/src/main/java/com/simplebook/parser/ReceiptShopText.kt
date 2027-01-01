package com.simplebook.parser

/** 仅供回执图片 OCR 使用。按完整的字段和值匹配，不根据发音或编辑距离猜测商户。 */
internal object ReceiptShopText {
    // 允许“字段：值”和“字段\n值”。两行之间只跨一个换行，金额、交易状态和订单号不属于词值。
    private val field = Regex(
        """(?m)^([ \t]{0,8})(?:[|丨][ \t]{0,2})?""" +
            """(商[家户](?:名称|名和称|名和|简称)|商高户名称|门店名称|门名称|店铺名称|收款商[户产]|商品名称|商品说明|缴费项目|项目名称|服务名称)""" +
            """([ \t]{0,8}(?:[：:][ \t]{0,8})?(?:\r?\n[ \t]{0,8})?)(?:[|丨][ \t]{0,2})?([一-龥おt]{2,14})([ \t]{0,8})$"""
    )
    private val nested = Regex("""(?:备注|附言|留言|地址|收款人|付款人|转账说明|转账用途|汇款说明|实付(?:款|金额)?)[：: \t]*$""")
    private val shopLabels = mapOf(
        "商家名和称" to "商家名称", "商户名和称" to "商户名称", "商高户名称" to "商户名称",
        "商家名和" to "商家名称", "商户名和" to "商户名称",
        "门名称" to "门店名称", "收款商产" to "收款商户"
    )
    private val items = setOf("商品名称", "商品说明", "项目名称", "缴费项目", "服务名称")
    private val misreadGas = Regex("""[露奔淺巍]气[费費]""")
    private val exam = Regex("""老[试試]报名[费費]""")
    private val subway = Regex("""(?:[t土]?也|t地)铁乘车码""")

    private fun item(label: String, value: String): String? = when {
        label == "缴费项目" && misreadGas.matches(value) -> "燃气费"
        exam.matches(value) -> "考试报名费"
        subway.matches(value) -> "地铁乘车码"
        value == "校磁检查" || value == "校磁检查费" -> "核" + value.drop(1)
        else -> null
    }

    private fun shop(value: String): String? = when (value) {
        "新华お店", "新華お店", "新华書店", "新華書店" -> "新华书店"
        "滴出行" -> "滴滴出行"
        else -> null
    }

    fun correct(text: String): String {
        if (text.length > 8000) return text
        return field.replace(text) { match ->
            val (indent, label, separator, value, tail) = match.destructured
            if (separator.isEmpty()) return@replace match.value
            // “备注”单独占一行时，其下一行即使长得像商户字段也属自由文本。
            val start = match.range.first
            if (start > 0 && nested.containsMatchIn(text.substring(
                    text.lastIndexOf('\n', start - 2) + 1, start - 1).trimEnd())) return@replace match.value

            val key = shopLabels[label] ?: label
            val fixed = if (label in items) item(label, value) else shop(value)
            if (fixed != null) return@replace indent + key + separator + fixed + tail
            // 仅凭损坏的标签不足以提升为商户证据。已有的完整品牌才允许修复字段或竖线噪声。
            if (label !in items && (key != label || '|' in match.value || '丨' in match.value) &&
                MerchantVocabulary.exactBrand(value)) indent + key + separator + value + tail
            else match.value
        }
    }
}
