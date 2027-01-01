package com.simplebook.parser

/**
 * OCR 金额只做相互核对。对有歧义的前缀保留全部数字，无法复核的错位由原有冲突检查拦截。
 * 只有局部重读确实得到带人民币符号的整笔金额，且另一处独立证据逐分相等，才可采用修复值。
 */
internal object ReceiptAmounts {
    private const val NUMBER = """(?:\d{1,3},\d{3}|\d{1,6})\.\d{2}"""
    private val unitLine = Regex("""(?m)^([+−-]?)([¥￥Y羊半来丰丫\\])($NUMBER)$""")
    private val field = Regex(
        """(?m)^((?:实际)?(?:实付|实收|实退|退款|到账|收款|转账|支付|付款|扣款|红包)金额)[：: \t]*\n?[ \t]*[|丨]?""" +
            """($NUMBER)(テ元?|元)$"""
    )
    private val ambiguous = Regex("""(?m)^([+−-]?)[来半丰丫\\]($NUMBER)$""")
    private val confirmedField = Regex("""(?m)^(?:实收|实付|实际退款|退款|转账|到账|支付|付款|收款)[一-龥]{0,2}[金全][额額颜颧][：: \t]*\n[ \t]*($NUMBER)元$""")
    private val uncertainLine = Regex("""(?m)^([+−-]?)[yV来半丰丫\\]($NUMBER)$""")
    // 仅供同一图片的另一遍核对。保留数字和正负号，绝不为独立的一次识别补出货币单位。
    fun forComparison(text: String): String = uncertainLine.replace(text,"$1$2")

    private val bare = Regex("""([+−-]?)4($NUMBER)""")
    private val marked = Regex("""([+−-]?)[¥￥]($NUMBER)(?:元)?""")
    private val peerField = Regex(
        """(?m)^(?:实际)?(?:实付|实收|实退|退款|到账|收款|支付|付款|转账|扣款|红包)[金全][额額颜颧][：: \t]*\n?[ \t]*[¥￥]?($NUMBER)元$"""
    )

    fun clean(raw: String): String {
        if (raw.none { it in "半来丰丫\\|丨テ" }) return raw
        val main = unitLine.findAll(raw).singleOrNull()
        val column = field.findAll(raw).singleOrNull()
        if (main != null && column != null && main.range.last < column.range.first &&
            main.groupValues[3].replace(",","") == column.groupValues[2].replace(",","") &&
            (main.groupValues[2] in setOf("¥","￥","Y") || column.groupValues[3].endsWith("元"))) {
            // 只去掉两个金额已逐位相同的字段里的竖线噪点或“テ元”重字。
            val verified = column.groupValues[1] + "\n" + column.groupValues[2] + "元"
            return raw.replaceRange(column.range, verified)
                .replaceRange(main.range, main.groupValues[1] + "¥" + main.groupValues[3])
        }
        // 符号损坏的主金额不能消失后让另一条不同金额独自入账。
        // 仅保留它的数字和方向作冲突检查，不凭这些字形把单独一行变成带单位的金额。
        if (confirmedField.containsMatchIn(raw)) return ambiguous.replace(raw, "$1$2")
        return raw
    }

    // 某些字体中 ¥ 与 4 很像。即使形式吻合，也只把这一行交给局部复读。
    fun candidate(original: String, raw: String, peer: PaymentInfo?): Boolean {
        val m = bare.matchEntire(original) ?: return false
        val expected = m.groupValues[2].replace(",", "")
        val related = peerField.findAll(raw).map { it.groupValues[1].replace(",","") }.toList()
        if (related.isNotEmpty()) return related.singleOrNull() == expected
        return peer != null && expected.toDoubleOrNull() == peer.amount
    }

    // 仅当两遍都独立确认了同方向的成交，其中一遍丢了币种，且读成了另一遍的
    // 金额前多一个 4 时，才允许再读。后续必须得到第二次带 ¥ 的完整证据。
    private fun explicitMain(r: PaymentReading): String? {
        val payment = r.payment ?: return null
        if (r.needsAmountCheck) return null
        val line = r.text.lineSequence().take(5).firstOrNull { marked.matches(it) } ?: return null
        val main = marked.matchEntire(line) ?: return null
        if (main.groupValues[2].replace(",", "").toDoubleOrNull() != payment.amount) return null
        return line
    }

    fun recheck(unmarked: PaymentReading, peer: PaymentReading): String? {
        val a = unmarked.payment ?: return null
        val b = peer.payment ?: return null
        if (a.type != b.type || a.source != b.source || a.amount == b.amount ||
            PaymentEvidence.differentReference(a,b) || PaymentEvidence.differentMerchants(a,b) ||
            !unmarked.needsAmountCheck || explicitMain(peer) == null) return null
        return unmarked.text.lineSequence().take(5).singleOrNull { line ->
            val amount = bare.matchEntire(line) ?: return@singleOrNull false
            ("4" + amount.groupValues[2].replace(",", "")).toDoubleOrNull() == a.amount &&
                candidate(line, unmarked.text, b)
        }
    }

    fun checkedAgain(source: String, unmarked: PaymentReading, peer: PaymentReading,
                     proof: PaymentReading?): PaymentReading {
        val line = recheck(unmarked, peer) ?: return unmarked
        val evidence = proof?.payment ?: return unmarked
        val target = peer.payment ?: return unmarked
        if (evidence.amount != target.amount || evidence.type != target.type ||
            evidence.source != target.source || proof.historical ||
            PaymentEvidence.differentReference(evidence,target) ||
            PaymentEvidence.differentMerchants(evidence,target)) return unmarked
        val exact = explicitMain(proof) ?: return unmarked
        val corrected = verified(unmarked.text, line, target, exact)
        if (corrected == unmarked.text) return unmarked
        val result = PaymentReading.read(source,corrected)
        if (result.payment?.amount != target.amount || result.payment.type != target.type) return unmarked
        return result.copy(historical = unmarked.historical || result.historical)
    }

    fun verified(raw: String, original: String, peer: PaymentInfo?, proof: String?): String {
        if (proof.isNullOrBlank() || !candidate(original, raw, peer)) return raw
        val m = bare.matchEntire(original) ?: return raw
        val expected = m.groupValues[2].replace(",", "")
        val sign = m.groupValues[1]
        val observations = proof.lineSequence().mapNotNull { marked.matchEntire(it.replace(" ","")) }.toList()
        if (observations.isEmpty() || observations.any { x ->
                x.groupValues[2].replace(",","") != expected ||
                    x.groupValues[1].isNotEmpty() && x.groupValues[1] != sign
            }) return raw
        val rows = raw.lines()
        val i = rows.indices.singleOrNull { rows[it] == original } ?: return raw
        return rows.mapIndexed { k, line -> if (i == k) sign + "¥" + m.groupValues[2] else line }.joinToString("\n")
    }
}
