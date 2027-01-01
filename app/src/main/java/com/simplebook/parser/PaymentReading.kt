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
    val conflictingAmounts: List<Double> = emptyList(),
    val verifiedBare: Double? = null
) {
    companion object {
        private val expense = Regex("""(?m)^(?:[¥￥]?\s*[-−－]\s*[¥￥]?\s*\d)|付款金额|扣款金额|支付金额|实付|付款成功|支付成功""")
        private val income = Regex("""(?m)^(?:[¥￥]?\s*[+＋]\s*[¥￥]?\s*\d)|收款金额|到账金额|退款金额|收款成功|退款成功""")
        // 仅作用于图片识别的原文。只修复有上下文的形近字、左右部件拆字，
        // 不对无障碍节点提供的真实商家名做模糊替换。
        private val brandTypo = Regex("""[关羙姜]团(?=单车|外卖|打车|优选|买药|酒店|骑行|闪购)""")
        private val shopLabel = Regex("""(?m)^[ \t]*(门店|店铺|商家)[名各][称稱](?=[ \t：:]|$)""")
        private val merchantLabel = Regex("""(?m)^[ \t]*商[户戶]{1,2}[名各][称稱祢](?=[ \t：:]|$)""")
        private val travelBrand = Regex("""(?m)^([ \t]*(?:(?:商[户戶]名称|商家名称|收款商户|收款方|门店名称)[ \t]*[：:][ \t]*)?)(?:滴酒|酒滴|滴演)出行[ \t]*$""")
        private val examItem = Regex("""(?m)^((?:商品(?:名称|说明)|缴费项目)[ \t：:]*\n?[ \t]*)[考孝]试(?:报振?|報|根|振)名[費费]$""")
        private val rentalPurpose = Regex("""(?m)^((?:转账|汇款)(?:说明|备注|用途|事由|附言)[ \t：:]*\n?[ \t]*(?:本月|下月|上月)?)房[祖租]$""")
        private val phoneTopUp = Regex("""[话話][費费]{1,2}(?=充值|缴费)""")
        // 限于金额或独立字段边界的字形校正。数字、符号和商户文本不作模糊猜测。
        private val labelNoise = Regex("""(?m)^[ \t]*[|丨][ \t]*(?=商品(?:名称|说明)|实付|实收|缴费项目|收款方|收款商户|门店|店铺|商户名称|当前状态)""")
        private val promoLabel = Regex("""(?m)^(?:已(?:优[裹憲裏恵患衷]|[忧優]惠))(?=[ \t：:]*\n?[ \t]*[-−]?[¥￥Y]?[ \t]*\d)""")
        private val amountLabel = Regex(
            """(?m)^((?:原|本次|实际)?(?:退款|实退|实付|实收|支付|付款|收款|扣款|到账|交易|转账|红包|订单|缴费|充值|优惠))""" +
                """(?:金[额額颧颜顏]|全[额額颜顏])[额額]?(?=[ \t：:（(¥￥+\d-]|$)"""
        )
        private val paymentItem = Regex("""(?m)^[缴繳][费費][项頂顶項]目(?=[ \t：:]|$)""")
        private val stopped = Regex("""(?m)^((?:(?:支付|付款|交易|订单|当前)(?:结果|状态)?[：: ]*)?已?)(?:[撤橄撒徹徽][销銷]|撤消)(?=$|[。！!])""")
        private val traditionalFee = Regex("""(?m)^[缴繳][费費](?=成功|完成|失败)""")
        private val feeWord = Regex("""(?m)^扣費(?=成功|完成|失败|金[额額])""")
        private val traditionalFresh = Regex("""盒马鮮生""")
        private val balanceAction = Regex("""[余餘][额額]{1,2}(?=(?:自动)?(?:充值|转入|转出|提现|存入|取出))""")
        private val incompleteState = Regex("""(?m)^(交易|付款|支付|扣款|收款|转账|退款)?[末未](?=完成|支付|扣款|成功|到账|付款)""")
        private val productName = Regex("""(?m)^商品[名各][称稱](?=[:： ]|$)""")
        private val noodle = Regex("""(?m)^(牛|羊|猪|鸡)(?:肉?[內内])(?=面(?:条|馆|套餐)?$)""")
        private val medicalTest = Regex("""(?m)^(核磁|血液|超声|眼科)[枪檢](?=查(?:费)?$)""")
        private val discountLine = Regex("""(?m)^[ \t]*(?:已优惠|优惠金额|本次优惠|已节省|已立减)[ \t：:]*\n?[ \t]*[-−]?(?:[¥￥Y*][ \t]*\d{1,6}(?:[.,，]\d{1,2})?|\d{1,6}[.,，]\d{2})元?[ \t]*$""")
        private val zeroAmount = Regex(
            """(?m)^[ \t]*(?:(?:实际|本次)?(?:实付|实收|实退|收款|支付|付款|转账|交易|退款|扣款|到账)(?:金额)?[ \t：:]*\n?[ \t]*)?""" +
                """[+＋−-]?[¥￥]?[ \t]*[0０]+(?:[.．][0０]{1,2})?元?[ \t]*$"""
        )
        private val refundFragment = Regex("""(?:本次|实际)?退款金额[ \t：:]*\n?[ \t]*\+?[¥￥]?[ \t]*\d{1,6}(?:\.\d{1,2})?元?""")
        private val refundCredit = Regex("""(?m)^[+＋][¥￥](\d{1,6}[.,，]\d{2})\n当前状态[ \t：:]*\n?[退還]款已到[账帐架张条]\n退款时间[ \t：:]*\n?20\d{2}[-./年]""")
        private val originalPayment = Regex("""(?m)^原支付金额[ \t：:]*\n?[¥￥]?(\d{1,6}[.,，]\d{2})元?$""")
        // 实收字段的 OCR 拆字不能单独证明收款，要求标题、收款类型和两处人民币金额逐分吻合。
        private val damagedNet = Regex(
            """(?m)^(收款成功\n[+＋][¥￥](\d{1,6})[.,，](\d{2})\n收款类型\n二维码收款\n)实收金[割刮][额颜](?=\n\2[.,，]\3元$)"""
        )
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

        private val methodTypo = Regex("""(?m)^[|丨]?(支付|付款)为式(?=[ \t:：]*\n?[ \t]*(?:储蓄卡|银行卡|信用卡|零钱|余额|花呗))""")
        private val totalTypo = Regex("""(?m)^[|丨]?商品总(?:阶|价介)(?=[ \t:：]*\n?[ \t]*[¥￥*]?\d)""")
        private val garbledDetail = Regex("""(?m)^([保架展甚]?单详情|交品明细)$""")
        private val detailStatus = Regex("""(?m)^当前状态[ \t:：]*\n?[ \t]*交[品吊晶]成功$""")
        private val signedExpense = Regex("""(?m)^[-−][¥￥]?\d{1,6}[.,，]\d{2}$""")
        private val detailClock = Regex("""(?m)^(?:支付|付款|交[易品吊晶])[时吋時][间間][ \t：:]*\n?[ \t]*20\d{2}[-./年]""")

        // 有独立支出金额、支付方式、交易时间和商品的详情页。仅纠正“交易”及详情栏，
        // “成功”必须存在。历史判定始终检查原始时间，禁止凭这个修复重放旧交易。
        private fun detailOcr(text: String): String {
            if ("当前状态" !in text || !detailClock.containsMatchIn(text) ||
                signedExpense.findAll(text).count() != 1 || "商品" !in text ||
                "支付方式" !in text && "付款方式" !in text) return text
            return detailStatus.replace(text, "当前状态\n交易成功")
                .replace(garbledDetail, "账单详情")
        }

        private fun correctOcr(text: String) = ReceiptAmounts.clean(confirmedYuan(text)
            .replace(refundHeading, "退款成功").replace(splitCoffee, "咖啡")
            .replace(damagedNet, "$1实收金额")
            .replace(labelNoise, "").replace(shopLabel, "$1名称").replace(merchantLabel, "商户名称")
            .replace(promoLabel, "已优惠").replace(feeWord, "扣费")
            .replace(amountLabel, "$1金额").replace(paymentItem, "缴费项目")
            .replace(methodTypo, "$1方式").replace(totalTypo, "商品总价")
            .replace(stopped, "$1撤销").replace(traditionalFee, "缴费").replace(traditionalFresh, "盒马鲜生")
            .replace(travelBrand, "$1滴滴出行").replace(phoneTopUp, "话费")
            .replace(examItem, "$1考试报名费").replace(rentalPurpose, "$1房租")
            .replace(brandTypo, "美团").replace(coffeeTypo, "瑞幸").replace(gridTypo, "国家电网")
            .replace(balanceAction, "余额").replace(incompleteState, "$1未").replace(productName, "商品名称")
            .replace(noodle, "$1肉").replace(medicalTest, "$1检").replace(oddPrefix, "测试")
            .replace(convenience, "便利").replace(repeatedRadical) { it.value.take(1) })
            .let(ReceiptImageAmount::paired)
            .let(ReceiptShopText::correct)
            .let(ReceiptStatusText::correct)
            .let(::detailOcr)

        fun read(pkg: String, text: String): PaymentReading {
            val clean = correctOcr(text)
            val payment = PaymentParser.parseScreen(pkg, clean)?.takeUnless {
                ReceiptImageAmount.conflicts(clean, it.amount)
            }
            return PaymentReading(text, payment, pkg != "screenshot" && WalletHistory.isHistorical(text))
        }

        /** 只对图片要求复核无单位的金额。真实的窗口节点仍按节点规则判断。 */
        fun imageResult(pkg: String, first: PaymentReading?, second: PaymentReading?): PaymentReading? {
            val a = ReceiptImageAmount.reconcileSign(pkg, first, second)
            val b = ReceiptImageAmount.reconcileSign(pkg, second, first)
            return mergeImage(pkg, ReceiptImageAmount.reconcileSettlement(pkg, a, b),
                ReceiptImageAmount.reconcileSettlement(pkg, b, a))
        }

        private fun mergeImage(pkg: String, first: PaymentReading?, second: PaymentReading?): PaymentReading? {
            val result = when {
                first == null -> second
                second == null -> first
                else -> first.retry(pkg, second)
            } ?: return null
            // 图片最终验收时，两遍 OCR 中任一遍读到失败、取消等明确反证都不能入账。
            // retry 也用于另一个窗口提供的商家补全，那里仍保留之前的确认结果。
            if (result.payment != null && first?.payment != null && second != null &&
                second.payment == null && !second.agreesWith(pkg, result.payment))
                return result.copy(payment = null)
            if (!result.needsAmountCheck) return result
            val a = first?.payment
            val b = second?.payment
            // 同一个模型对同一幅图连续把 ¥ 读成 4，并不能提供独立证据。
            // 除非原像素确认它就是 4，或有同额的带单位读数，否则只可手工核对。
            val selected = result.payment ?: return result
            if (ReceiptImageAmount.risky(selected, result.text) && listOfNotNull(first, second).none {
                    it.payment?.amount == selected.amount &&
                        (it.verifiedBare == selected.amount || !it.needsAmountCheck)
                }) return result.copy(payment = null)
            return if (a != null && b != null && a.amount == b.amount && a.type == b.type) result
                else result.copy(payment = null)
        }
    }

    val needsAmountCheck: Boolean
        get() = payment != null && PaymentParser.hasBareAmount(text, payment.amount)

    // 比对两次识图时，如果还有独立的实付候选，则排除单独标明的优惠。
    // 只有优惠或出现其余多个金额时仍须阻止第二遍凭空变成一笔有效消费。
    private fun comparisonAmounts(corrected: String): List<Double>? {
        val withoutDiscount = corrected.replace(discountLine, "")
        val amounts = PaymentParser.reviewAmounts(withoutDiscount)
        return if (amounts.isEmpty() && withoutDiscount != corrected) null else amounts
    }

    // 另一遍已独立确认退款时，核对的是本次入账的金额。原单价只影响比对，原文中的
    // 失败、待到账、币种、额外金额等反证仍须完整检查，且不把受损标题修成成功。
    private fun refundComparison(evidence: String, confirmed: PaymentInfo): String {
        if (confirmed.type != 1 || confirmed.category != "退款" ||
            "退款方式" !in evidence || "原支付金额" !in evidence) return evidence
        val credit = refundCredit.findAll(evidence).singleOrNull() ?: return evidence
        val original = originalPayment.findAll(evidence).singleOrNull() ?: return evidence
        fun amount(match: MatchResult) = match.groupValues[1].replace(',', '.').replace('，', '.').toDouble()
        if (credit.range.last >= original.range.first || amount(credit) != confirmed.amount ||
            amount(original) < confirmed.amount) return evidence
        return evidence.removeRange(original.range)
    }

    // 另一遍虽丢了标题，仍可能读到了相反方向、实付为零或不同金额。
    // 单独的退款金额不能证明退款已到，但可核对另一遍独立确认的同额退款。
    private fun agreesWith(pkg: String, confirmed: PaymentInfo): Boolean {
        val evidence = ReceiptAmounts.forComparison(correctOcr(text))
        if (zeroAmount.containsMatchIn(evidence) || ReceiptImageAmount.conflicts(evidence, confirmed.amount)) return false
        val comparison = refundComparison(evidence, confirmed)
        val values = comparisonAmounts(comparison) ?: return false
        if (values.isNotEmpty() && values != listOf(confirmed.amount)) return false
        if (confirmed.type == 1 && confirmed.category == "退款" && values == listOf(confirmed.amount) &&
            refundFragment.matches(evidence.trim())) return true
        if ((if (confirmed.type == 1) expense else income).containsMatchIn(comparison)) return false
        return !PaymentParser.blocksAutomaticResult(pkg, evidence)
    }

    /** 模糊图层可以漏字，但不能给出相反方向、另一金额或失败状态。 */
    fun allowsAnotherRead(pkg: String, target: PaymentInfo): Boolean =
        payment == null && conflictingAmounts.isEmpty() && agreesWith(pkg, target)

    // 在原文缺失金额、图片缺失商家，或反过来的情况下，仍需至少有一侧独立确认成交。
    private fun supplement(pkg: String, confirmed: PaymentInfo, sameImage: Boolean): PaymentInfo {
        val evidence = if (sameImage) correctOcr(text) else text
        if (!confirmed.needsDetails || income.containsMatchIn(evidence) || "转账" in evidence || "红包" in evidence ||
            PaymentParser.blocksAutomaticResult(pkg, evidence)) return confirmed
        val amounts = if (sameImage) comparisonAmounts(evidence) ?: return confirmed else PaymentParser.reviewAmounts(evidence)
        if (amounts != listOf(confirmed.amount) && (amounts.isNotEmpty() || !PaymentParser.resultHint(pkg, evidence)))
            return confirmed
        val details = PaymentParser.suggestPurchase(evidence, confirmed.source, confirmed.amount)
        if (details.merchant == null && !PaymentParser.resultHint(pkg, evidence)) return confirmed
        if (sameImage && amounts == listOf(confirmed.amount) && correctsName(confirmed, details, exactOnly = true)) {
            return confirmed.copy(merchant = details.merchant, category = details.category, guessed = true,
                note = details.note, basis = details.basis)
        }
        return confirmed.withDetailsFrom(details)
    }

    // 只允许同图、同一笔的另一遍修正一个错字。缺少标题时必须完整读到已知品牌。
    private fun correctsName(original: PaymentInfo, better: PaymentInfo, exactOnly: Boolean): Boolean {
        val a = original.merchant ?: return false
        val b = better.merchant ?: return false
        return !original.guessed && better.guessed && original.isPurchase && better.isPurchase &&
            original.source == better.source && original.amount == better.amount &&
            a.length == b.length && a.length >= 3 &&
            ((!exactOnly && a.length >= 4) || MerchantVocabulary.exactBrand(b)) &&
            a.indices.count { a[it] != b[it] } == 1 && MerchantClassifier.classify("", "", b).first == better.category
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
            if (found == null) return copy(payment = next.supplement(pkg, payment, sameImage))
            // 同一张图的两遍识别都独立给出成交结论，却在主金额或收支方向上矛盾。
            // 此时不能擅选一遍。手动选图时只把候选交给核对页，不走自动入账。
            if (sameImage && (payment.amount != found.amount || payment.type != found.type))
                return copy(payment = null, conflictingAmounts = listOf(payment.amount, found.amount).distinct())
            // 同一张图的第二遍认出了明确的商家，允许修正第一遍不能归类的一个错字。
            // 跨窗口、跨渠道补全不适用这条规则。
            if (sameImage && correctsName(payment, found, exactOnly = false)) return next
            return copy(payment = payment.withDetailsFrom(found))
        }
        // 第二遍丢失了「待支付」、第二笔金额等关键信息时，不能因此变成成功。
        if (found != null) {
            if (sameImage) {
                if (!agreesWith(pkg, found)) return this
            } else {
                val values = PaymentParser.reviewAmounts(text)
                if (PaymentParser.blocksAutomaticResult(pkg, text) ||
                    (if (found.type == 1) expense else income).containsMatchIn(text) ||
                    values.isNotEmpty() && values != listOf(found.amount)) return this
            }
            return next.copy(payment = supplement(pkg, found, sameImage))
        }
        return if (text.isBlank() || PaymentParser.reviewAmounts(next.text).size > PaymentParser.reviewAmounts(text).size)
            next else this
    }
}
