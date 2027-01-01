package com.simplebook.parser

import java.math.BigDecimal
import java.util.Calendar
import java.util.GregorianCalendar
import kotlin.math.roundToInt

/** 微信、支付宝个人对账单。只按表头取值，不从备注、账号、支付方式等字段猜测金额和方向。 */
internal object StatementParser {
    data class Entry(val time: Long, val payment: PaymentInfo)
    data class Result(val source: String, val entries: List<Entry>, val skipped: Int)
    private data class Refund(val time: Long, val amount: Double, val uncounted: Boolean)

    private val spaces = Regex("""[\s\u00a0\u3000\uFEFF]+""")
    private val wide = Regex("[０-９＋－，．：／（）Ａ-Ｚａ-ｚ]")
    private fun normalize(s: String) = s.trim().replace(wide) { (it.value[0] - 0xfee0).toString() }
    private fun label(s: String) = normalize(s).replace(spaces, "").removeSuffix("(元)")
        .removeSuffix("(人民币元)").removeSuffix("(人民币)")

    private class Header(val source: String, val indexes: Map<String, Int>, val width: Int) {
        fun field(row: List<String>, key: String): String =
            row.getOrNull(indexes[key] ?: -1)?.let(::normalize).orEmpty()
    }

    // 说明行的数量因导出渠道而异。旧版支付宝的付款时间比交易创建时间更能反映入账日期。
    private fun header(row: List<String>): Header? {
        val fields = row.map(::label).dropLastWhile { it.isEmpty() }
        val wechat = "交易类型" in fields && "当前状态" in fields &&
            ("交易单号" in fields || "微信支付交易单号" in fields)
        val alipay = "交易分类" in fields && "交易状态" in fields &&
            ("交易订单号" in fields || "交易号" in fields || "支付宝交易号" in fields)
        val legacy = "交易创建时间" in fields && "付款时间" in fields && "交易号" in fields &&
            "交易状态" in fields && "成功退款" in fields
        if (listOf(wechat, alipay, legacy).count { it } != 1) return null
        val indexes = mutableMapOf<String, Int>()
        for ((i, label) in fields.withIndex()) {
            val key = when (label) {
                "" -> continue
                "当前状态", "交易状态" -> "状态"
                "交易时间", "付款时间" -> "时间"
                "交易类型", "交易分类", "类型" -> "分类"
                "商品说明", "商品名称", "商品" -> "商品"
                "交易号", "交易订单号", "交易单号", "支付宝交易号", "微信支付交易单号" -> "编号"
                "收支", "收/支" -> "方向"
                "币种", "货币", "货币类型" -> "币种"
                else -> label
            }
            if (indexes.put(key, i) != null) return null
        }
        if (!indexes.keys.containsAll(listOf("状态", "时间", "分类", "商品", "交易对方", "金额", "编号", "方向"))) return null
        return Header(if (wechat) "微信" else "支付宝", indexes, fields.size)
    }

    fun parse(rows: List<List<String>>, now: Long = System.currentTimeMillis()): Result? {
        val start = rows.take(100).indexOfFirst { it.size >= 8 && header(it) != null }
        if (start < 0) return null
        val columns = header(rows[start]) ?: return null
        val entries = ArrayList<Entry>()
        val firstByRef = mutableMapOf<String, Entry>()
        val excluded = mutableSetOf<String>()
        val refunds = mutableMapOf<String, MutableList<Refund>>()
        var skipped = 0
        for (i in start + 1 until rows.size) {
            val row = rows[i]
            if (row.all(String::isBlank)) continue
            // 文件拼接、重复分页或列顺序发生变化时，不能拿旧表头继续解析另一批交易。
            if (row.any { it.trim() == "交易状态" || it.trim() == "当前状态" } &&
                row.any { it.trim() == "交易时间" || it.trim() == "付款时间" || it.trim() == "交易创建时间" }) {
                val next = header(row) ?: return null
                if (next.source != columns.source || next.indexes != columns.indexes) return null
                continue
            }
            val entry = parseRow(columns, row, now, refunds)
            if (entry == null) {
                skipped++
                continue
            }
            // 一致的重复行由账本查重。单号相同、金额等却不一致时，不能任取一行作为事实。
            entry.payment.reference?.let { ref ->
                if (firstByRef.getOrPut(ref) { entry } != entry) excluded.add(ref)
            }
            entries.add(entry)
        }
        // 支付宝原单可能仍标「交易成功」。只抵消同一文件内、唯一且全额的退款。
        // 部分退款不累加，退款已另列为收入时也不再抵消，避免多算收入。
        for ((ref, candidates) in refunds) {
            val refund = candidates.singleOrNull() ?: continue
            val original = firstByRef[ref] ?: continue
            if (refund.uncounted && original.payment.isPurchase &&
                original.time <= refund.time && original.payment.amount == refund.amount) excluded.add(ref)
        }
        val safe = if (excluded.isEmpty()) entries else entries.filterNot { it.payment.reference in excluded }
        return Result(columns.source, safe, skipped + entries.size - safe.size)
    }

    private val dateTime = Regex("""(20[0-9]{2})([-/.])([0-9]{1,2})\2([0-9]{1,2})[ T]([0-9]{1,2}):([0-9]{2})(?::([0-9]{2})(?:\.0{1,3})?)?""")
    private val serial = Regex("""[0-9]{5}(?:\.[0-9]{1,15})?""")

    private fun time(s: String, now: Long): Long? {
        val cal = GregorianCalendar().apply { clear(); isLenient = false }
        if (serial.matches(s)) {
            // 1900 日期系统以 25569 表示 1970-01-01。按本地日历还原，避免跨时区偏移。
            val value = s.toDouble()
            val seconds = ((value - value.toInt()) * 86400).roundToInt()
            cal.set(1970, 0, 1, 0, 0, 0)
            cal.add(Calendar.DATE, value.toInt() - 25569 + seconds / 86400)
            // 表格内是当地钟表时间。夏令时切换日的中午也应显示 12:00。
            cal.set(Calendar.HOUR_OF_DAY, seconds / 3600 % 24)
            cal.set(Calendar.MINUTE, seconds / 60 % 60)
            cal.set(Calendar.SECOND, seconds % 60)
        } else {
            val v = dateTime.matchEntire(s)?.groupValues ?: return null
            cal.set(v[1].toInt(), v[3].toInt() - 1, v[4].toInt(), v[5].toInt(),
                v[6].toInt(), v[7].toIntOrNull() ?: 0)
        }
        val stamp = runCatching { cal.timeInMillis }.getOrNull() ?: return null
        return stamp.takeIf { it <= now && cal.get(Calendar.YEAR) >= 2003 }
    }

    private val money = Regex("""([+-]?)(?:¥|￥|人民币|CNY|RMB)?[ \t]*((?:[0-9]{1,3},[0-9]{3}|[0-9]{1,6})(?:\.[0-9]{1,2})?)[ \t]*元?""")
    private val yuan = setOf("", "人民币", "人民币元", "CNY", "RMB", "元")
    private val debitFunds = setOf("已支出", "已付款")
    private val creditFunds = setOf("已收入", "已收款")
    private val neutralStatus = setOf("交易成功", "交易完成", "已完成", "交易已完成", "转账成功")
    private val outStatus = setOf("支付成功", "付款成功", "消费成功", "扣款成功", "已支付", "已付款", "已扣款",
        "对方已收钱", "对方已收款", "朋友已收钱", "已转账", "对方已领取", "朋友已领取", "已被领取", "已被领完",
        "已被全部领取", "已全部领取", "已领完", "已抢完", "发送成功")
    private val inStatus = setOf("收款成功", "收钱成功", "已收钱", "已收款", "已入账", "已到账", "到账成功",
        "已存入零钱", "已存入余额", "转入成功", "已领取", "领取成功")
    private val refundStatus = setOf("退款成功", "退款到账", "退款已到账", "退费成功", "退款完成", "已退回")
    private val refundKind = Regex("退款|退费|退还|退回|退差价")
    private val internal = Regex(
        """信用借还|充值提现|提现|借贷|贷款|还款|还信用卡|还花呗|放款|借款|信用卡还|基金申购|基金赎回|冻结|解冻|""" +
            """理财通|借呗|微粒贷|资金划转|转入银行卡|转到银行卡|转入余额|转出余额|(?:零钱通?|余额宝?|银行卡)[-—]?(?:转入|转出|充值|取出|存入)|""" +
            """(?:余额宝|零钱通)[-—]?(?:自动转|快速转)|^充值$|^投资理财$|^理财$|^中性交易$""",
        RegexOption.MULTILINE
    )
    private val packet = Regex("^(?:微信|支付宝|普通|群|拼手气|发出|发|收到|收)?红包(?:$|[（(\\-])")
    private val transfer = Regex("^(?:微信|支付宝|银行|向他人|好友|个人)?(?:转账|转帐|汇款|转入|转出)|^二维码收款|^收款码收款")
    // 在已经确认转出的行内，极少数账单直接把费用项目放在“商品”列。
    // 不扫描对方昵称，不把“午饭”等无标注自由文本当作转账说明。
    private val feePurpose = Regex("""^(?:房租|住房租金|房屋租金|房租水电|水电费|燃气费|物业费|学费|培训费|挂号费|医疗费|停车费|车费|打车费|话费|网费|宽带费|随礼|礼金)$""")
    private val debitCategory = setOf("转账支出", "转出", "支出", "发红包", "发出红包")
    private val creditCategory = setOf("转账收入", "转入", "收入", "二维码收款", "收款", "收红包", "收到红包", "工资", "工资收入")
    private val privateText = Regex("""[\r\n\u0000-\u001f@*＊=:：<>#?？]|尾号|手机号|银行账号|银行卡|身份证|收货人|联系人|收件人|地址|订单号|交易号|微信号""")
    private val referenceFormat = Regex("""[a-zA-Z0-9_-]{12,64}""")
    private val alipayRefundNumber = Regex("""([0-9]{12,62})[_-][a-zA-Z0-9]+""")
    private val singleRow = Regex("""[\r\n\u0000\u2028\u2029]""")

    private fun parseRow(h: Header, row: List<String>, now: Long,
                         refunds: MutableMap<String, MutableList<Refund>>): Entry? {
        if (row.drop(h.width).any(String::isNotBlank)) return null
        fun field(key: String) = h.field(row, key)
        val direction = field("方向")
        val status = field("状态")
        val uncounted = direction == "不计收支" && h.source == "支付宝" &&
            "成功退款" !in h.indexes && status == "退款成功"
        // 不计收支的退款沿用退款收入的校验，但仅作核对凭据，绝不生成收入记录。
        val type = when {
            direction == "支出" -> 0
            direction == "收入" || uncounted -> 1
            else -> return null
        }
        if (status !in neutralStatus && !(if (type == 0) status in outStatus
                else status in inStatus || status in refundStatus)) return null
        val kind = field("分类")
        val goods = field("商品")
        val peer = field("交易对方")
        if (kind.length > 60 || goods.length > 512 || peer.length > 128 ||
            singleRow.containsMatchIn(kind) || singleRow.containsMatchIn(goods) || singleRow.containsMatchIn(peer)) return null
        if (field("币种") !in yuan) return null
        val funds = field("资金状态")
        if (funds in (if (type == 0) creditFunds else debitFunds) ||
            funds.isNotEmpty() && (refundKind.containsMatchIn(funds) || TransactionRules.exclude(funds))) return null
        val refunded = field("成功退款")
        if (refunded.isNotBlank() && money.matchEntire(refunded)?.groupValues?.get(2)
                ?.replace(",", "")?.toDoubleOrNull() != 0.0) return null

        if (kind in (if (type == 0) creditCategory else debitCategory)) return null
        val context = kind.replace(spaces, "") + "\n" + goods.replace(spaces, "")
        if (TransactionRules.exclude(context) || internal.containsMatchIn(context)) return null
        val refund = status in refundStatus || refundKind.containsMatchIn(kind) ||
            goods.startsWith("退款-") || goods.startsWith("退款:")
        if (refund && type != 1) return null
        val stamp = time(field("时间"), now) ?: return null
        val amount = money.matchEntire(field("金额"))?.groupValues ?: return null
        if (amount[1] == (if (type == 0) "+" else "-")) return null
        val value = BigDecimal(amount[2].replace(",", "")).setScale(2)
        if (value.signum() <= 0) return null

        val source = h.source
        fun make(category: String, basis: String, title: String, merchant: String? = null, guessed: Boolean = true) =
            PaymentInfo(value.toDouble(), type, category, "$title ¥${value.toPlainString()}", source, guessed, merchant, basis)

        val info = when {
            refund -> make("退款", "退款", "$source 退款")
            packet.containsMatchIn(kind) || packet.containsMatchIn(goods) ->
                if (type == 0) make("人情", "发红包", "$source 红包") else make("红包", "收红包", "$source 红包")
            type == 1 -> {
                val (category, basis) = TransactionRules.incomeCategory(context)
                make(category, basis, "$source $basis", guessed = basis != "到账")
            }
            transfer.containsMatchIn(kind) || transfer.containsMatchIn(goods) ->
                make("转账", "转账", "${source}转账").withTransferPurpose(
                    if (feePurpose.matches(goods)) "转账说明：$goods" else goods)
            else -> {
                // 交易对方可能是个人昵称。只允许通过商家形态检查的名称写入，不把商品、附言、地址或账号写入备注。
                val safePeer = peer.takeIf { !privateText.containsMatchIn(it) &&
                    (it.count(Char::isDigit) < 4 || it == "铁路12306") }.orEmpty()
                val purchase = MerchantClassifier.infer("交易对方：$safePeer\n商品说明：$goods\n账单分类：$kind", source)
                val merchant = purchase.merchant?.takeIf { it == safePeer && MerchantClassifier.extract("交易对方：$it") == it }
                make(purchase.category, purchase.basis, merchant ?: source, merchant, purchase.guessed)
            }
        }
        val code = field("编号").removePrefix("'").removePrefix("`")
        val key = if (refund) "退款单号" else "交易单号"
        val ref = if (referenceFormat.matches(code)) PaymentEvidence.reference("$key：$code", info) else null
        if (source == "支付宝" && refund && ref != null) {
            // 只有“原单号_后缀”或“原单号-后缀”能证明抵扣。另列收入也参与排歧。
            val number = alipayRefundNumber.matchEntire(code)?.groupValues?.get(1) ?: code.takeUnless { uncounted }
            if (number != null) {
                val purchase = PaymentInfo(info.amount, 0, "其他", "", source, false)
                PaymentEvidence.reference("交易单号：$number", purchase)?.let { originalRef ->
                    refunds.getOrPut(originalRef) { mutableListOf() }.add(Refund(stamp, info.amount, uncounted))
                }
            }
        }
        if (uncounted) return null
        return Entry(stamp, info.copy(reference = ref))
    }
}
