package com.simplebook.parser

/** 窗口文字与图片分开判定成交。只在同一笔交易内补全商家和分类。 */
internal val PaymentInfo.isTransfer: Boolean
    get() = type == 0 && (category == "转账" || basis == "转账用途")

internal val PaymentInfo.isPurchase: Boolean
    get() = type == 0 && !isTransfer && basis != "发红包"

/** 先确认转出，随后仅用明确的用途字段细分。原始说明和对方昵称不进入备注。 */
internal fun PaymentInfo.withTransferPurpose(text: String): PaymentInfo {
    if (!isTransfer || basis == "转账用途") return this
    val purpose = TransferPurpose.category(text) ?: return this
    return copy(category = purpose, basis = "转账用途")
}

internal val PaymentInfo.needsDetails: Boolean
    get() = isPurchase && (!guessed || merchant.isNullOrBlank() || basis == "平台")

internal fun PaymentInfo.withDetailsFrom(other: PaymentInfo?, bankPair: Boolean = false): PaymentInfo {
    if (other == null || other.amount != amount || other.type != type ||
        !bankPair && !PaymentParser.sameChannel(source, other.source) ||
        PaymentEvidence.differentReference(this, other) || PaymentEvidence.differentMerchants(this, other)) return this
    if (type == 1) {
        if (guessed || !other.guessed || category != "其他收入") return this
        return copy(category = other.category, guessed = true, basis = other.basis)
    }
    if (bankPair && !guessed && merchant == null && other.guessed && !other.isPurchase)
        return copy(category = other.category, guessed = true, basis = other.basis, note = other.note)
    if (isTransfer && other.isTransfer && basis != "转账用途" && other.basis == "转账用途")
        return copy(category = other.category, guessed = true, basis = other.basis)
    if (!isPurchase || !other.isPurchase || basis == "记住的分类") return this
    val addName = other.merchant != null && (merchant == null ||
        MerchantClassifier.isGeneric(merchant) && !MerchantClassifier.isGeneric(other.merchant))
    val platformDefault = basis == "平台"
    val stronger = other.basis == "记住的分类" ||
        (basis in setOf("商户", "商户类别码", "结算页", "历史纠正") &&
            other.basis in setOf("商品", "账单分类") && merchant != null && merchant == other.merchant)
    if (guessed && !platformDefault && !stronger && other.guessed && category != other.category) return this
    val addCategory = other.guessed && (!guessed || stronger || platformDefault && other.basis != "平台")
    if (!addName && !addCategory) return this
    return copy(
        merchant = if (addName) other.merchant else merchant,
        note = if (addName) other.note else note,
        category = if (addCategory) other.category else category,
        guessed = guessed || addCategory,
        basis = if (addCategory) other.basis else basis,
        reference = reference ?: other.reference?.takeIf { source == other.source }
    )
}

/** 一次图片识别，同时保留核对候选与允许自动保存的结果。 */
internal data class PaymentReading(
    val text: String, val payment: PaymentInfo?, val historical: Boolean = false,
    val conflictingAmounts: List<Double> = emptyList()
) {
    companion object {
        private val expense = Regex("""(?m)^(?:[¥￥]?\s*[-−－]\s*[¥￥]?\s*\d)|付款金额|扣款金额|支付金额|实付|付款成功|支付成功""")
        private val income = Regex("""(?m)^(?:[¥￥]?\s*[+＋]\s*[¥￥]?\s*\d)|收款金额|到账金额|退款金额|收款成功|退款成功""")
        // 仅作用于图片识别的原文。只修复有上下文的形近字、左右部件拆字，
        // 不对无障碍节点提供的真实商家名做模糊替换。
        private val brandTypo = Regex("""[关羙姜]团(?=单车|外卖|打车|优选|买药|酒店|骑行|闪购)""")
        private val merchantLabel = Regex("""(?m)^[ \t]*商[户戶][名各][称稱](?=[ \t：:]|$)""")
        private val travelBrand = Regex("""(?m)^[ \t]*(?:滴酒|酒滴|滴演)出行[ \t]*$""")
        private val phoneTopUp = Regex("""[话話][費费]{1,2}(?=充值|缴费)""")
        private val promoLabel = Regex("""已优[裹憲](?=[ \t：:]*[¥￥]\s*\d)""")
        private val discountLine = Regex("""(?m)^[ \t]*(?:已优惠|优惠金额|本次优惠|已节省|已立减)[ \t：:]*[-−]?[¥￥][ \t]*\d{1,6}(?:\.\d{1,2})?元?[ \t]*$""")
        private val splitCoffee = Regex("""咖(?:口|叫|可)非(?=店|馆|厅|屋|$)""", RegexOption.MULTILINE)
        private val oddPrefix = Regex("""(?m)^[瀏灣變測]试(?=[一-龥]{2,})""")
        private val coffeeTypo = Regex("""瑞[辛季](?=咖啡)""")
        private val gridTypo = Regex("""[因囯國阔]家电网""")
        private val convenience = Regex("""便?使利(?=店|商店|超市)""")
        private val repeatedRadical = Regex("""(?:城成|店占|馆官)(?=[（(]|$)""", RegexOption.MULTILINE)
        // Android 17 的中文识别曾把「退款成功」读作「|退歉成功」。
        // 只纠正独立标题，且主金额必须与紧随的「退款金额」人民币字段逐位相同。
        private val refundHeading = Regex(
            """(?m)^[ \t]*[|丨]?[ \t]*退歉成功[ \t]*(?=\r?\n[ \t]*[¥￥][ \t]*(\d{1,6}\.\d{2})[ \t]*\r?\n""" +
                """[ \t]*退款金额[ \t]*[：:]?[ \t]*(?:\r?\n[ \t]*)?\1[ \t]*元[ \t]*$)"""
        )
        // 人民币符号可能被模型读成美元符号。仅当另一处独立的人民币金额字段
        // 逐位印证主金额时修复。美元原文、汇率、金额不符或缺少单位仍走外币排除。
        private val mistakenYuan = Regex("""(?m)^[ \t]*\$[ \t]*(\d{1,6})[.,，](\d{2})[ \t]*$""")
        private val yuanField = Regex("""(?m)^[ \t]*(?:转账|实付|支付|付款|收款|退款|到账|扣款)金额[：:]?[ \t]*\n?[ \t]*(\d{1,6})[.,，](\d{2})[ \t]*元[ \t]*$""")
        private fun confirmedYuan(text: String): String {
            if ('$' !in text || "汇率" in text || "换汇" in text || "外币" in text) return text
            val main = mistakenYuan.findAll(text).singleOrNull() ?: return text
            val field = yuanField.findAll(text).singleOrNull() ?: return text
            if (main.groupValues.drop(1) != field.groupValues.drop(1)) return text
            return text.replaceRange(main.range, "¥" + main.groupValues[1] + "." + main.groupValues[2])
        }

        private fun correctOcr(text: String) = confirmedYuan(text)
            .replace(refundHeading, "退款成功").replace(splitCoffee, "咖啡")
            .replace(merchantLabel, "商户名称").replace(promoLabel, "已优惠")
            .replace(travelBrand, "滴滴出行").replace(phoneTopUp, "话费")
            .replace(brandTypo, "美团").replace(coffeeTypo, "瑞幸").replace(gridTypo, "国家电网")
            .replace(oddPrefix, "测试")
            .replace(convenience, "便利").replace(repeatedRadical) { it.value.take(1) }

        fun read(pkg: String, text: String): PaymentReading =
            PaymentReading(text, PaymentParser.parseScreen(pkg, correctOcr(text)),
                pkg != "screenshot" && PaymentParser.isHistoricalResult(text))

        /** 只对图片要求复核无单位的金额。真实的窗口节点仍按节点规则判断。 */
        fun imageResult(pkg: String, first: PaymentReading?, second: PaymentReading?): PaymentReading? {
            val result = when {
                first == null -> second
                second == null -> first
                else -> first.retry(pkg, second)
            } ?: return null
            if (!result.needsAmountCheck) return result
            val a = first?.payment
            val b = second?.payment
            return if (a != null && b != null && a.amount == b.amount && a.type == b.type) result
                else result.copy(payment = null)
        }
    }

    val needsAmountCheck: Boolean
        get() = payment != null && PaymentParser.hasBareAmount(text, payment.amount)

    // 比对两次识图时，如果还有独立的实付候选，则排除单独标明的优惠。
    // 只有优惠或出现其余多个金额时仍须阻止第二遍凭空变成一笔有效消费。
    private fun comparisonAmounts(): List<Double>? {
        val corrected = correctOcr(text)
        val withoutDiscount = corrected.replace(discountLine, "")
        val amounts = PaymentParser.reviewAmounts(withoutDiscount)
        return if (amounts.isEmpty() && withoutDiscount != corrected) null else amounts
    }

    // 在原文缺失金额、图片缺失商家，或反过来的情况下，仍需至少有一侧独立确认成交。
    private fun supplement(pkg: String, confirmed: PaymentInfo): PaymentInfo {
        if (!confirmed.needsDetails || income.containsMatchIn(text) || "转账" in text || "红包" in text ||
            PaymentParser.blocksAutomaticResult(pkg, text)) return confirmed
        val amounts = PaymentParser.reviewAmounts(text)
        if (amounts != listOf(confirmed.amount) && (amounts.isNotEmpty() || !PaymentParser.resultHint(pkg, text)))
            return confirmed
        val details = PaymentParser.suggestPurchase(text, confirmed.source, confirmed.amount)
        if (details.merchant == null && !PaymentParser.resultHint(pkg, text)) return confirmed
        return confirmed.withDetailsFrom(details)
    }

    fun retry(pkg: String, next: PaymentReading, sameImage: Boolean = true): PaymentReading {
        val combined = merge(pkg, next, sameImage)
        // 任何一遍能确认交易时间时，不能因另一遍漏读时间而把旧结果当成新付款。
        val payment = combined.payment
        val confirmed = if (payment == null) null else {
            val firstRef = PaymentEvidence.reference(text, payment)
            val reference = if (!sameImage) firstRef ?: payment.reference else
                firstRef?.takeIf { it == PaymentEvidence.reference(next.text, payment) }
            if (reference != null) payment.copy(reference = reference) else payment
        }
        return combined.copy(payment = confirmed, historical = historical || next.historical)
    }

    // 截图在前台窗口仍有效时就已取得。若识别期间结果页自动跳走，仍可接收这张图
    // 独立确认的本笔成交。不可挪用新窗口的文字，亦不可把两个互相矛盾的结果合并。
    fun completedAfterExit(pkg: String, nodes: PaymentReading?, elapsed: Long): PaymentInfo? {
        val receipt = payment ?: return null
        if (elapsed !in 0..5000L || historical || nodes?.historical == true ||
            receipt.source != PaymentParser.sources[pkg] || conflictingAmounts.isNotEmpty()) return null
        if (nodes == null) return receipt
        val prior = nodes.payment
        if (prior != null && (prior.amount != receipt.amount ||
            PaymentEvidence.differentPurpose(prior, receipt) || PaymentEvidence.differentMerchants(prior, receipt) ||
            PaymentEvidence.differentReference(prior, receipt))) return null
        val result = nodes.retry(pkg, this, sameImage = false).payment ?: return null
        // 节点已确认的记录在离开窗口时已送往账本。没有新增信息就不再排队。
        return result.takeUnless { it == prior }
    }

    private fun merge(pkg: String, next: PaymentReading, sameImage: Boolean): PaymentReading {
        val found = next.payment
        if (payment != null) {
            if (found == null) return copy(payment = next.supplement(pkg, payment))
            // 同一张图的两遍识别都独立给出成交结论，却在主金额或收支方向上矛盾。
            // 此时不能擅选一遍。手动选图时只把候选交给核对页，不走自动入账。
            if (sameImage && (payment.amount != found.amount || payment.type != found.type))
                return copy(payment = null, conflictingAmounts = listOf(payment.amount, found.amount).distinct())
            // 同一张图的第二遍认出了明确的商家，允许修正第一遍不能归类的一个错字。
            // 跨窗口、跨渠道补全不适用这条规则。
            val a = payment.merchant
            val b = found.merchant
            if (sameImage && !payment.guessed && payment.type == 0 && found.guessed &&
                payment.source == found.source && payment.amount == found.amount && payment.type == found.type &&
                payment.isPurchase && found.isPurchase && a != null && b != null && a.length == b.length &&
                (a.length >= 4 || a.length == 3 && MerchantVocabulary.exactBrand(b)) &&
                a.indices.count { a[it] != b[it] } == 1 && MerchantClassifier.classify("", "", b).first == found.category
            ) return next
            return copy(payment = payment.withDetailsFrom(found))
        }
        // 第二遍丢失了「待支付」、第二笔金额等关键信息时，不能因此变成成功。
        if (found != null) {
            val values = if (sameImage) comparisonAmounts() ?: return this else PaymentParser.reviewAmounts(text)
            if (PaymentParser.blocksAutomaticResult(pkg, text) ||
                (if (found.type == 1) expense else income).containsMatchIn(text) ||
                values.isNotEmpty() && values != listOf(found.amount)) return this
            return next.copy(payment = supplement(pkg, found))
        }
        return if (text.isBlank() || PaymentParser.reviewAmounts(next.text).size > PaymentParser.reviewAmounts(text).size)
            next else this
    }
}
