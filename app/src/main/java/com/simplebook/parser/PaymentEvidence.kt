package com.simplebook.parser

import java.security.MessageDigest
import java.util.GregorianCalendar
import java.util.Locale

/** 交易号和订单号并不等价。只比较同一来源、同一类编号，不把金额、手机号或卡号当凭据。 */
internal object PaymentEvidence {
    private val id = Regex(
        """(?m)^[ \t]*(?:微信支付|支付宝|银联)?(交易单号|交易号|交易流水号|支付单号|支付流水号|商[户家]订单号|订单号|订单编号|退款单号|退款流水号)[ \t:：]*(?:\r?\n[ \t]*)?([a-zA-Z0-9_-]{12,64})[ \t]*(?:复制)?[ \t]*$"""
    )
    private const val HEX = "0123456789abcdef"

    fun reference(text: String, info: PaymentInfo): String? {
        if ('号' !in text) return null
        val ids = id.findAll(text.take(8000)).mapNotNull { match ->
            val (label, value) = match.destructured
            val kind = when {
                label.startsWith("退款") -> "refund"
                label.startsWith("商") -> "merchant"
                label.startsWith("订单") -> "order"
                else -> "payment"
            }
            if ((kind == "refund") != (info.category == "退款") ||
                value.count(Char::isDigit) < 6 || value.toSet().size < 3) null
            else kind to value
        }.toList()
        val best = ids.firstOrNull { it.first == "payment" } ?: ids.firstOrNull() ?: return null
        if (ids.any { it.first == best.first && it.second != best.second }) return null
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest((info.source + "|" + best.first + "|" + best.second).toByteArray())
        return digestKey(best.first, bytes)
    }

    internal fun digestKey(kind: String, bytes: ByteArray): String {
        return buildString {
            append(kind).append('.')
            for (i in 0 until 16) {
                val b = bytes[i].toInt() and 255
                append(HEX[b ushr 4]).append(HEX[b and 15])
            }
        }
    }

    // 手动选图可能是往年的订单，不能从“昨天”、状态栏、图片创建日期或原支付时间推断。
    private val absoluteTime = Regex(
        """(?m)^[ \t]*(?:本次)?(支付|付款|交易|转账|缴费|扣款|消费|收款|到账|入账|退款到账|退费|退款|退回|退还)(?:成功)?时间[：: \t]*\n?[ \t]*""" +
        """(20\d{2})[-./年](\d{1,2})[-./月](\d{1,2})日?[ T\n\t]+(\d{1,2})[：:](\d{2})(?:[：:](\d{2}))?[ \t]*$"""
    )
    fun receiptTime(text: String, info: PaymentInfo, now: Long = System.currentTimeMillis()): Long? {
        val times = absoluteTime.findAll(text.take(8000).replace("\r", "")).mapNotNull { match ->
            val f = match.groupValues
            val target = f[1]
            val applicable = when {
                info.category == "退款" -> target.startsWith("退") || target == "到账" || target == "入账"
                info.type == 1 -> target in setOf("收款", "到账", "入账", "交易")
                else -> target in setOf("支付", "付款", "交易", "扣款", "转账", "消费", "缴费")
            }
            if (!applicable || f[2].toInt() < 2003) return@mapNotNull null
            runCatching {
                GregorianCalendar().apply {
                    clear()
                    isLenient = false
                    set(f[2].toInt(), f[3].toInt() - 1, f[4].toInt(), f[5].toInt(), f[6].toInt(), f[7].toIntOrNull() ?: 0)
                }.timeInMillis
            }.getOrNull()?.takeIf { it <= now }
        }
        return times.distinct().singleOrNull()
    }

    private val walletTitle = Regex("""(?m)^[ \t]*(微信支付|支付宝|云闪付)(?:账单详情|账单|支付凭证|交易详情|交易单号|交易号|退款单号)?(?:[：:][ \t]*[a-zA-Z0-9_-]{12,64})?[ \t]*$""")
    /** 只有已获两遍识别确认的同一流水号，才允许跨截图、实时记账和账单查重。 */
    fun receiptWallet(text: String, info: PaymentInfo): PaymentInfo? {
        val ref = info.reference ?: return null
        if (info.source != "截图导入" || !ref.startsWith("payment.") && !ref.startsWith("refund.") ||
            reference(text, info) != ref) return null
        val title = walletTitle.findAll(text.take(8000)).map { it.groupValues[1] }.distinct().singleOrNull() ?: return null
        val result = info.copy(source = if (title == "微信支付") "微信" else title)
        return result.copy(reference = reference(text, result) ?: return null)
    }

    // 仅折叠不改变店铺身份的排版差异。分店名和数字不能丢弃。
    fun merchantKey(name: String) = name.replace("（", "(").replace("）", ")")
        .filterNot { it.isWhitespace() || it == '\u200B' }.lowercase(Locale.ROOT)

    fun differentReference(a: PaymentInfo, b: PaymentInfo): Boolean {
        val first = a.reference ?: return false
        val second = b.reference ?: return false
        return a.source == b.source && first != second &&
            first.substringBefore('.') == second.substringBefore('.')
    }

    fun differentPurpose(a: PaymentInfo, b: PaymentInfo): Boolean {
        if (a.type != b.type) return true
        if (a.type == 1) return a.guessed && b.guessed && a.category != b.category
        if (a.isTransfer || b.isTransfer) return !a.isTransfer || !b.isTransfer ||
            a.basis == "转账用途" && b.basis == "转账用途" && a.category != b.category
        return a.isPurchase != b.isPurchase || !a.isPurchase && a.category != b.category
    }

    fun differentMerchants(a: PaymentInfo, b: PaymentInfo): Boolean {
        val x = a.merchant ?: return false
        val y = b.merchant ?: return false
        if (MerchantClassifier.isGeneric(x) || MerchantClassifier.isGeneric(y)) return false
        val k = merchantKey(x)
        val m = merchantKey(y)
        return k != m && !(k.length >= 3 && m.length >= 3 && (k.contains(m) || m.contains(k)))
    }
}

/**
 * 仅在前台的单笔结算页上提取有标签的消费线索。它没有写库入口，也不能证明支付成功。
 * 不保留整页、地址、商品原文或明文单号。一次匹配或离开有效期后即失效。
 */
internal class CheckoutTrail {
    private var pending: PaymentInfo? = null
    private var at = 0L

    val expiresAt get() = if (pending != null) at + 45_000L else 0L
    fun clear() { pending = null }

    fun observe(pkg: String, text: String, now: Long) {
        val source = PaymentParser.sources[pkg] ?: return
        if (text.length > 8000 || canceled.containsMatchIn(text)) {
            clear()
            return
        }
        if (!checkout.containsMatchIn(text) || privateOrResult.containsMatchIn(text)) return
        val amounts = total.findAll(text).map { it.groupValues[1].replace(",", "").toDouble() }.distinct().take(2).toList()
        val value = amounts.singleOrNull()
        if (value == null || value <= 0 || value >= 1_000_000) {
            clear()
            return
        }
        val details = fields.findAll(text.substringBefore("猜你喜欢").substringBefore("为你推荐"))
            .map { it.groupValues[1] + "：" + it.groupValues[2].trim() }.toList()
        if (details.size > 5 || details.count { it.startsWith("商品") } > 1) {
            clear()
            return
        }
        val suggestion = PaymentParser.suggestPurchase(details.joinToString("\n"), source, value)
        // 只读到钱包收银台，不覆盖刚刚的具体商品。不同金额不能沿用。
        val prior = pending
        val identified = suggestion.copy(reference = PaymentEvidence.reference(text, suggestion))
        if (prior != null && prior.amount == value && (!suggestion.guessed || suggestion.basis == "平台") &&
            (suggestion.merchant == null || MerchantClassifier.isGeneric(suggestion.merchant)) &&
            PaymentParser.sameChannel(prior.source, source) && !PaymentEvidence.differentReference(prior, identified)) return
        pending = identified.takeIf { it.guessed || it.merchant != null }
        at = now
    }

    fun complete(receipt: PaymentInfo, now: Long): PaymentInfo {
        val earlier = pending ?: return receipt
        clear()
        if (now - at !in 0L..45_000L || !receipt.isPurchase ||
            receipt.amount != earlier.amount || !PaymentParser.sameChannel(receipt.source, earlier.source) ||
            PaymentEvidence.differentReference(receipt, earlier) || PaymentEvidence.differentMerchants(receipt, earlier))
            return receipt
        if (!receipt.needsDetails && !(receipt.basis in setOf("商户", "商户类别码") &&
            earlier.basis in setOf("商品", "账单分类") && receipt.merchant == earlier.merchant)) return receipt
        if (receipt.merchant != null && earlier.merchant == null && earlier.basis == "平台") return receipt
        val result = receipt.withDetailsFrom(earlier)
        if (result == receipt) return receipt
        return result.copy(basis = if (result.category != receipt.category && earlier.basis != "平台") "结算页"
            else result.basis, reference = receipt.reference)
    }

    companion object {
        private val canceled = Regex("支付失败|交易失败|付款失败|已取消|订单关闭|交易关闭|取消支付|放弃支付|付款超时|订单超时|取消订单成功")
        private val checkout = Regex("(?m)^(?:确认订单|提交订单|确认支付|确认付款|去支付|立即支付|收银台|订单结算|确认下单|去付款)(?:[ \t:：¥￥0-9]|$)")
        private val privateOrResult = Regex("密码|验证码|银行卡号|聊天记录|按住说话|发送消息|已支付|已付款|支付成功|付款成功|转账|红包|退款|历史订单|待收款|预授权|分期付款|先用后付|货到付款")
        private val total = Regex(
            """(?m)^[ \t]*(?:应付(?:金额|总额|合计)?|需付(?:款|金额)?|待支付金额|实付(?:款|金额)?|合计|支付金额|付款金额|订单实付)[ \t:：]*\n?[ \t]*[¥￥]?[ \t]*((?:\d{1,3},\d{3}|\d{1,6})(?:\.\d{1,2})?)[ \t]*元?[ \t]*$"""
        )
        private val fields = Regex(
            """(?m)^[ \t]*(商[户家](?:名称|简称)?|店铺名称|门店名称|收款方|商品(?:说明|名称|详情|信息|描述)|服务名称|缴费项目|订单内容|消费类别)[ \t:：]*\n?[ \t]*([^\n\r]{2,80})$"""
        )
    }
}

/** 结果页内容逐步加载。相同金额也要核对来源、交易性质、店名与凭据。 */
internal class PendingPayment(var info: PaymentInfo, private var hasNodes: Boolean = true) {
    enum class Change { KEEP, REPLACE, NEXT }

    // 仅比较同一窗口尚未保存的结果。前后两帧不一致并不代表付了两笔。
    // 同类凭据确实不同才允许把旧结果先送入账本。迟到的图不能替换较新的节点。
    fun observe(next: PaymentInfo, fromNodes: Boolean): Change {
        if (merge(next)) {
            hasNodes = hasNodes || fromNodes
            return Change.KEEP
        }
        if (!fromNodes && hasNodes) return Change.KEEP
        if (info.source != next.source || PaymentEvidence.differentReference(info, next)) return Change.NEXT
        return Change.REPLACE
    }

    fun merge(next: PaymentInfo): Boolean {
        if (info.source != next.source || info.amount != next.amount ||
            PaymentEvidence.differentReference(info, next) || PaymentEvidence.differentMerchants(info, next) ||
            PaymentEvidence.differentPurpose(info, next)) return false
        val details = info.withDetailsFrom(next)
        info = if (details.reference == null && next.reference != null) details.copy(reference = next.reference) else details
        return true
    }
}
