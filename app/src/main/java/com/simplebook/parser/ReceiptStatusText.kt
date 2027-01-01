package com.simplebook.parser

/** 仅用于图片 OCR。反证按完整字段修复，成交标题还必须有独立的回执结构。 */
internal object ReceiptStatusText {
    private val possible = Regex("""[米禾末来]扣|[米禾末来](?:到|入|完|成|支|付|收)|交[品吊晶]|布[值直]|充直|充值直|作度|预搜权""")
    private val line = Regex("""(?m)^[^\r\n]+""")
    private val page = Regex("""交[易品吊晶](?:详情|洋情|译情|明细)|(?:支付|付款|账单)详情|微信支付凭证""")
    private val state = Regex("""^(?:当前|本次|交[易品吊晶]|付款|支付|扣款|扣费|缴费|收款|入账|到账|退款|退费|订单|转账)(?:状态|结果)[ \t:：]*""")
    private val goods = Regex("""^(?:商品(?:名称|说明|信息)?|充值(?:类型|内容|项目)|缴费项目)(?:[ \t:：]+|$)""")
    private val actionType = Regex("""^交[易品吊晶]类型(?:[ \t:：]+|$)""")
    private val notDone = Regex("""(交[易品吊晶]|付款|支付|退款|退费|收款|转账|扣款|扣费|订单)?[未末米禾来](完成|成功|到账|入账|扣款|扣费|付款|支付|收款)""")
    private val closed = Regex("""交[品吊晶](已?(?:关闭|取消|失败|撤销|作废|冲正|超时))""")
    private val storedValue = Regex("""([余餘][额額]{1,2}|零钱)(?:布值|充直|布直|充值直)(成功)?""")
    private val currency = Regex("""[¥￥][ \t]*[0-9]{1,6}[.,，．][0-9]{2}元?""")

    // 不在备注、昵称、店名或商品描述内部找状态。商品字段只允许恢复整项的账户划转反证。
    private fun negative(rows: List<String>, i: Int): String? {
        val row = rows[i]
        val previous = rows.getOrNull(i - 1).orEmpty()
        val standalone = i == 0 || page.matches(previous) || currency.matches(previous.trimStart('+','＋','-','−'))
        val item = goods.find(row) ?: actionType.find(row)
        if (standalone || item != null || goods.matches(previous) || actionType.matches(previous)) {
            val value = row.drop(item?.value?.length ?: 0)
            val topUp = storedValue.matchEntire(value)
            if (topUp != null) {
                val account = if (topUp.groupValues[1] == "零钱") "零钱" else "余额"
                return row.removeSuffix(value) + account + "充值" + topUp.groupValues[2]
            }
        }
        val label = state.find(row)?.value.orEmpty()
        if (!standalone && label.isEmpty() && !state.matches(previous)) return null
        val value = row.removePrefix(label)
        val incomplete = notDone.matchEntire(value)
        val ended = closed.matchEntire(value)
        val normalized = when {
            incomplete != null -> {
                val (action, result) = incomplete.destructured
                val name = when {
                    action.startsWith("交") -> "交易"
                    action.isEmpty() && result in setOf("完成","成功") && (label.isNotEmpty() || state.matches(previous)) -> "交易"
                    else -> action
                }
                name + "未" + result
            }
            ended != null -> "交易" + ended.groupValues[1]
            value == "已作度" -> "已作废"
            value == "预搜权成功" -> "预授权成功"
            else -> return null
        }
        return (label + normalized).takeIf { it != row }
    }

    private val titleField = Regex("""^(?:当前|交[易品吊晶])(?:状态|结果)[ \t:：]*""")
    private val seller = Regex("""^(?:商[家户](?:名称|名和称)|门店名[称和]|店铺名称|收款方|收款商户)(?:[ \t:：]+|$)""")
    private val method = Regex("""^(?:支付|付款)方式(?:[ \t:：]+|$)""")
    private val ignored = Regex("""状态|结果|成功|未|待|确认|处理中|失败|撤销|关闭|取消|冲正|作废|拒绝|验证|冻结|授权|申请|预约|退款|转账|还款|余额充值|零钱充值|到账|收入|示例|演示|设置|备注|附言|聊天|教程|领券""")
    private val otherField = Regex("""^(?:已优惠|优惠|实付|支付方式|付款方式|完成|返回|查看账单|[¥￥])""")

    private fun fieldValue(rows: List<String>, i: Int, field: Regex): String? {
        val row = rows[i]
        val label = field.find(row)?.value ?: return null
        val value = row.removePrefix(label).ifEmpty { rows.getOrNull(i + 1).orEmpty() }
        return value.takeIf { it.isNotBlank() && !otherField.containsMatchIn(it) }
    }

    // 只纠正“交易”或“充值”的字形，要求“成功”二字原样存在。残缺的“咸功”等交给局部重读。
    private fun confirmedHeading(rows: List<String>): Pair<Int, String>? {
        val first = if (page.matches(rows.first())) 1 else 0
        val amountFirst = currency.matches(rows.getOrNull(first) ?: return null)
        val head = if (amountFirst) first + 1 else first
        val index = if (titleField.matches(rows.getOrNull(head) ?: return null)) head + 1 else head
        val row = rows.getOrNull(index) ?: return null
        val value = row.removePrefix(titleField.find(row)?.value.orEmpty())
        val title = when (value) {
            "交品成功", "交吊成功", "交晶成功" -> "交易成功"
            "布值成功" -> "充值成功"
            else -> return null
        }
        if (!amountFirst && !currency.matches(rows.getOrNull(index + 1).orEmpty())) return null
        val details = rows.drop(index + if (amountFirst) 1 else 2)
        if (details.any { ignored.containsMatchIn(it) }) return null
        if (details.indices.count { fieldValue(details, it, method) != null } != 1) return null
        if (details.indices.none { fieldValue(details, it, seller) != null || fieldValue(details, it, goods) != null }) return null
        // 具体充值项目以及实付与主金额是否一致仍由 PaymentParser 核对。
        if (title == "充值成功" && (details.none { it.startsWith("实付") } ||
                details.indices.none { fieldValue(details, it, goods)?.endsWith("充值") == true })) return null
        return index to (row.removeSuffix(value) + title)
    }

    fun correct(text: String): String {
        if (text.length !in 3..8000 || !possible.containsMatchIn(text)) return text
        val spans = line.findAll(text).filter { it.value.isNotBlank() }.take(101).toList()
        if (spans.isEmpty() || spans.size > 100) return text
        val rows = spans.map { it.value.trim().trimStart('|','丨').trimStart() }
        var result = text
        for (i in rows.indices.reversed()) {
            val fixed = negative(rows, i) ?: continue
            val span = spans[i]
            result = result.replaceRange(span.range, span.value.replace(rows[i], fixed))
        }
        if (result != text) return result
        val (i, fixed) = confirmedHeading(rows) ?: return text
        val span = spans[i]
        return text.replaceRange(span.range, span.value.replace(rows[i], fixed))
    }
}
