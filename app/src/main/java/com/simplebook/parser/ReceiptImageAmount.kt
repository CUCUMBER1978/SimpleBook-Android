package com.simplebook.parser

/** 仅限原图识别，金额的数字来自两套读数。不得据此替文字节点补单位。 */
internal object ReceiptImageAmount {
    private val compact = Regex("[ \\t]")
    private val decimalComma = Regex("""(?<=[\d郑种招书邦都将將半艳]),(?=[\dOo]{2}$)""")
    private val thousands = Regex("""(?<=[\d半]),(?=\d{3}\.\d{1,2}$)""")
    private val prefixFour = Regex("""[+]?4\d{1,5}\.\d{2}""")
    private val marked = Regex("""([+-]?)¥(\d{1,6}\.\d{2})""")
    private val plain = Regex("""[+-]?\d{1,6}\.\d{2}""")
    private val possible = Regex("""[+十-]?[¥Y羊*＄丫半来丰f{\\$]?[\dOo郑种招书邦都将將半艳]{1,6}[.,][\dOo]{1,3}""")
    // 只有首位黏连且缺小数点的人民币行可复核，必须从原像素读出币种和完整三位数字。
    private val lostPoint = Regex("""[+十-]?¥[郑种招书邦都将將半艳]\d{2}""")
    private val total = Regex("""(?m)^(?:实际)?(?:实付|实退|实收|退款|支付|付款|收款|转账|到账|扣款|红包)金额[：: \t]*\n?[ \t]*[¥￥]?(\d{1,6}[.,，]\d{2})元$""")
    private val promo = Regex("优惠|已优|立减|优惠券|订单金额|原订单|原支付|商品总|应付|已省|手续费|折扣|余额")
    private val self = Regex("""(?m)^(?:实退|实收|实付|实际退款|支付|付款|收款|退款|到账|转账|红包)[金全][额額颜颧數][额額颜]?[ \t:：]*\n?[ \t]*[|丨]?[¥￥]?(\d{1,6}[.,，]\d{2})(元|Tt?|テ)$""")

    private fun cleaned(value: String): String {
        val s = value.replace(compact, "").replace('，', ',').replace('．', '.')
            .replace('￥', '¥').replace('−', '-').replace('－', '-').replace('＋', '+')
            .replace(decimalComma, ".")
        // 只移除合法的千分位，不能把任意分隔的两组数字拼起来。
        return s.replace(thousands, "")
    }

    fun unmarkedFour(line: String): String? = cleaned(line).takeIf { prefixFour.matches(it) }

    fun risky(payment: PaymentInfo, text: String): Boolean {
        if (text.lineSequence().take(7).none { unmarkedFour(it)?.toDoubleOrNull() == payment.amount }) return false
        val independent = total.findAll(text).singleOrNull()?.groupValues?.get(1)
        return independent?.let(::cleaned)?.toDoubleOrNull() != payment.amount
    }

    /** 只在正文顶部、独立的一行金额上定位像素。清晰的原币金额不需要修复。 */
    fun candidate(raw: String, line: String): Boolean {
        if (line.length !in 4..21) return false
        val v = cleaned(line)
        if ((!possible.matches(v) && !lostPoint.matches(v)) || marked.matches(v)) return false
        val rows = raw.lineSequence().take(7).toList()
        val index = rows.indexOf(line)
        return index >= 0 && !promo.containsMatchIn(rows.getOrNull(index - 1).orEmpty())
    }

    fun verified(raw: String, line: String, pixels: String?): String {
        if (pixels == null || !candidate(raw, line)) return raw
        val proof = marked.matchEntire(pixels) ?: return raw
        val (sign, number) = proof.destructured
        if (number.toDouble() <= 0) return raw
        val v = cleaned(line)
        val seenSign = v.take(1).takeIf { it in listOf("+","-","十") }.orEmpty().replace('十','+')
        if (seenSign.isNotEmpty() && sign != seenSign) return raw
        val body = if (seenSign.isEmpty()) v else v.drop(1)
        val amount = body.removePrefix("¥")
        val bare = v.removePrefix("+")
        val consistent = when {
            plain.matches(v) -> body == number || bare == "4$number"
            amount == number -> true
            lostPoint.matches(v) -> number.length == 4 && number.endsWith(amount.takeLast(2))
            // ¥ 容易与首位黏连成汉字，或被读成 $ 或 *。独立像素必须确认首位和两位小数。
            body.length == number.length + 1 && body.first() in "Y羊*＄\$丫半来丰f{\\" ->
                body.drop(1) == number || body.last() in "Oo" && body.drop(1).dropLast(1) + '0' == number
            amount.length == number.length && amount.count { it !in "0123456789." } == 1 ->
                amount.indices.all { i -> amount[i] == number[i] || amount[i] !in "0123456789." && number[i].isDigit() }
            amount.length + 1 == number.length && amount.contains('.') && number.startsWith(amount) ->
                amount.count { it.isDigit() } >= 2
            amount.length == number.length + 1 && amount.last() in "Oo" -> amount.dropLast(1) == number
            else -> false
        }
        if (!consistent) return raw
        val rows = raw.lines()
        val i = rows.indices.singleOrNull { rows[it] == line } ?: return raw
        return rows.mapIndexed { k, s -> if (i == k) pixels else s }.joinToString("\n")
    }

    // 同一张明细的一遍可能截掉了产品标题，只有另一遍独立确认该笔微信扣款时才复核。
    fun reconcileSettlement(pkg: String, partial: PaymentReading?, peer: PaymentReading?): PaymentReading? {
        if (pkg != "com.tencent.mm" || partial == null || partial.payment != null ||
            peer?.payment?.type != 0 || "先用后付" !in partial.text || "先用后付" !in peer.text ||
            partial.conflictingAmounts.isNotEmpty() || peer.conflictingAmounts.isNotEmpty() ||
            conflicts(partial.text, peer.payment.amount)) return partial
        val info = PaymentParser.pairedSettlement(pkg, partial.text, peer.text) ?: return partial
        if (info.type != 0 || info.amount != peer.payment.amount) return partial
        val ref = PaymentEvidence.reference(partial.text, info)
        val other = PaymentEvidence.reference(peer.text, peer.payment)
        if (ref != null && other != null && ref != other) return partial
        return partial.copy(payment = info)
    }

    private val dashAmount = Regex("""(?m)^一(\d{1,6}[.,，]\d{2})$""")
    private val signedAmount = Regex("""(?m)^[-−－](\d{1,6}[.,，]\d{2})$""")
    private val paid = Regex("""(?m)^当前状态[ \t:：]*\n?[ \t]*(?:支付|付款|交易|扣款|扣费)成功$""")
    private val time = Regex("""(?m)^(?:支付|付款|交[易品吊晶]|扣款)[时吋時][间間][ \t:：]*\n?[ \t]*20\d{2}[-./年]""")

    // 同一张单笔详情的两次读数中，若其中一遍负号被识别成中文“一”，可用另一遍
    // 明确读到的负号及逐位一致的金额印证。两遍都只读到“一”时不能据此造出支出。
    fun reconcileSign(pkg: String, partial: PaymentReading?, other: PaymentReading?): PaymentReading? {
        if (partial == null || partial.payment != null || '一' !in partial.text ||
            partial.conflictingAmounts.isNotEmpty() || other?.payment?.type != 0 ||
            other.conflictingAmounts.isNotEmpty()) return partial
        val bad = dashAmount.findAll(partial.text).singleOrNull() ?: return partial
        val signed = signedAmount.findAll(other.text).singleOrNull() ?: return partial
        val amount = cleaned(bad.groupValues[1])
        if (amount != cleaned(signed.groupValues[1]) || amount.toDoubleOrNull() != other.payment.amount ||
            !paid.containsMatchIn(partial.text) || !paid.containsMatchIn(other.text) ||
            !time.containsMatchIn(partial.text) || "方式" !in partial.text || "商品" !in partial.text) return partial
        val rebuilt = PaymentReading.read(pkg, partial.text.replaceRange(bad.range, "-$amount"))
        return if (rebuilt.payment?.amount == other.payment.amount && rebuilt.payment.type == 0 &&
            !PaymentEvidence.differentReference(rebuilt.payment, other.payment))
                rebuilt.copy(historical = partial.historical || rebuilt.historical)
            else partial
    }

    // 当“元”被认成 Tt、テ 或多出竖线时，通用金额解析可能只看见标题金额。
    // 清晰数字仍可否决错误金额，不能用这种噪声单独证明成交。
    fun conflicts(text: String, amount: Double): Boolean {
        if (text.none { it in "丨|Tテ" }) return false
        return self.findAll(text).any { field ->
            (field.groupValues[2] != "元" || '|' in field.value || '丨' in field.value) &&
                cleaned(field.groupValues[1]).toDoubleOrNull() != amount
        }
    }

    /** 仅两处金额一致时消除受损的元单位、竖线和分隔符，保留有冲突的整行。 */
    fun paired(text: String): String {
        if ('|' !in text && '丨' !in text && '十' !in text && 'T' !in text && 'テ' !in text) return text
        val anchor = self.findAll(text).singleOrNull() ?: return text
        val value = cleaned(anchor.groupValues[1])
        val head = text.substring(0, anchor.range.first).lines().filter { it.isNotBlank() }.take(6)
            .singleOrNull { cleaned(it) in setOf("¥$value", "+¥$value", "十¥$value", value, "+$value") } ?: return text
        val unit = anchor.groupValues[2]
        if (unit != "元" && head.none { it == '¥' || it == '￥' }) return text
        val field = anchor.value.removeSuffix(unit)
            .replace(Regex("""[|丨](?=\d)"""), "")
            .replace("实收金數", "实收金额") + "元"
        val result = text.replaceRange(anchor.range, field)
        return if (head.startsWith("十¥") && result.lines().count { it == head } == 1)
            result.replace(head, "+" + head.drop(1)) else result
    }
}
