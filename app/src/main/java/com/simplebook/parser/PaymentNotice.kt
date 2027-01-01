package com.simplebook.parser

import java.math.BigDecimal
import java.util.Calendar
import java.util.GregorianCalendar

/**
 * 仅识别单笔、已经发生的人民币交易。调用方先拒绝会话、分组摘要和过期通知。
 * 包名来自系统，不接受短信发送者或标题自行声称的银行身份。
 */
object PaymentNotice {
    private const val WX = "com.tencent.mm"
    private const val ALI = "com.eg.android.AlipayGphone"
    private const val UP = "com.unionpay"
    // 同一银行的信用卡客户端与手机银行共用来源，方便跨客户端查重。
    private val banks = mapOf(
        "com.icbc" to "工商银行", "com.icbc.elife" to "工商银行",
        "com.android.bankabc" to "农业银行",
        "com.chinamworld.bocmbci" to "中国银行",
        "com.chinamworld.main" to "建设银行",
        "com.bankcomm.Bankcomm" to "交通银行", "com.bankcomm.maidanba" to "交通银行",
        "com.yitong.mbank.psbc" to "邮储银行",
        "cmb.pb" to "招商银行", "com.cmbchina.ccd.pluto.cmbActivity" to "招商银行",
        "com.pingan.paces.ccms" to "平安银行",
        "com.ecitic.bank.mobile" to "中信银行", "com.citiccard.mobilebank" to "中信银行",
        "com.cib.cibmb" to "兴业银行", "com.cib.xyk" to "兴业银行",
        "com.cebbank.mobile.cemb" to "光大银行", "com.ebank.creditcard" to "光大银行",
        "cn.com.spdb.mobilebank.per" to "浦发银行", "com.spdbccc.app" to "浦发银行",
        "cn.com.cmbc.newmbank" to "民生银行", "com.cmbc.cc.mbank" to "民生银行",
        "com.hxb.mobile.client" to "华夏银行", "com.HuaXiaBank.HuaCard" to "华夏银行",
        "com.cgbchina.xpt" to "广发银行", "com.cs_credit_bank" to "广发银行"
    )
    val bankSources: Set<String> = banks.values.toSet()
    val packages: Set<String> = banks.keys + setOf(WX, ALI, UP)

    fun accepts(packageName: String) = packageName in packages

    private val wechatServices = setOf("微信支付", "微信支付凭证", "微信收款助手", "微信收款商业版", "微信支付通知")
    private val merchantServices = setOf("微信收款助手", "微信收款商业版", "支付宝商家服务", "支付宝收钱码")
    private val transactionTitle = Regex(
        """(?:支付宝|云闪付|银联)?(?:交易|支付|付款|收款|转账|到账|扣款|扣费|消费|退款|收钱|转入|收入|入账|支出|动账|账户变动|资金变动|余额变动)(?:成功|到账|入账|完成|结果|凭证)?(?:通知|提醒|消息|提示)?"""
    )
    private const val PAYROLL = """(?:工资(?!卡|宝|贷)|薪水|薪资|薪酬|薪金|代发奖金|绩效奖金|年终奖|劳务报酬)"""
    private const val EARNINGS = """(?:$PAYROLL|报销款?|劳务费|利息|货款|卖出款)"""
    private val walletStart = Regex(
        """^(?:微信支付|微信收款|支付宝|云闪付|银联|(?:你|您)(?:的|已|在|于|向|使用|收到|成功|有一笔|通过|发出的)|""" +
            """已(?:经|向|成功|支付|付款|收到|扣款|扣费|收款|转账|发出)|成功|支付|付款|交易|消费|商户|商家|实际|实付|订单|商品|""" +
            """转账|转入|退款|退费|收钱|收款|二维码收款|扫码收款|扣款|扣费|到账|入账|收入|金额|红包|收到|向|在|$EARNINGS|¤)"""
    )
    private const val MULTIPLE = """(?:[2-9]|[1-9]\d{1,3}|[两二三四五六七八九十百]+|多|数)笔"""
    private val blocked = Regex(
        """验证码|校验码|口令|密码|动态码|安全码|授权码|登录|登陆|身份验证|验证支付|OTP|转发|引用|聊天|说:|消息记录|""" +
            """https?://|www\.|点击链接|复制链接|[?？]|是否|成功后|成功即|到账后|如已|假如|如果(?!(?:非|不是)(?:您)?本人)|示例|测试消息|模拟|""" +
            """广告|领券|领红包|可领|领取奖励|立即领|抽奖|满减|优惠券|抵用券|代金券|红包雨|红包封面|最高可|有机会|即享|活动期间|每(?:消费|支付|付款)|即可|享受优惠|""" +
            """累计|汇总|合计|共\d+笔|\d+条(?:新)?消息|历史|昨天|昨日|前天|上月|上周|月报|周报|日报|本期账单|""" +
            """(?:消费|交易|支出|收入|收款|扣款|转账|付款|支付)了?$MULTIPLE|$MULTIPLE(?:消费|交易|支出|收入|收款|扣款|转账|付款|支付)|""" +
            """失败|未成功|尚未|未完成|未到账|未支付|未付款|未收款|未入账|未扣款|未确认|未领取|异常|取消|关闭|超时|撤回|撤销|""" +
            """不成功|已作废|已失效|已拒绝|拒收|过期|冻结|冲正|预授权|已受理|申请|提交|审核|处理中|进行中|正在|支付中(?!国|心)|转账中|退款中|等待|""" +
            """仅供参考|教学演示|提醒设置|通知设置|提示音|语音播报(?!器)|授权支付|""" +
            """待(?:你|您|收款|支付|付款|确认|处理|到账|领取|入账|转账|扣款|对方)|预计|预定|即将|将于|预约|将会|请确认|立即支付|""" +
            """还款|还贷|还信用卡|借款|放款|贷款|借贷|分期|取现|提现|存现|现金存入|存款|取款|理财|基金|申购|赎回|证券|定期|""" +
            """余额充值|零钱充值|充值到余额|本人账户|本人名下|同名转账|内部转账|资金归集|账户互转|(?:到|至|给)(?:本人|自己|我的)的?(?:账户|银行卡|储蓄卡)|""" +
            """美元|美金|港元|港币|日元|日圆|欧元|英镑|澳元|新币|加元|外币|外汇|USD|HKD|JPY|EUR|GBP|[$€£]""",
        RegexOption.IGNORE_CASE
    )
    private val account = Regex(
        """(?:尾号|尾数|末四位|末4位|尾码)[为:(]*[*xX×]*\d{3,6}(?!\d)|""" +
            """(?:卡|账户|账号|一卡通)[(（\[*]*\d{4}(?!\d)|(?:您|你)(?:的)?(?:银行|信用|借记|储蓄)?(?:卡|账户|一卡通)"""
    )
    private val invisible = Regex("[\\u200B-\\u200D\\uFEFF]")
    private val unsupported = Regex("[\\u0000-\\u0008\\u000E-\\u001F\\u202A-\\u202E\\u2066-\\u2069¤]")
    private val spaces = Regex("""[\t \u00A0\u3000]+""")
    private val wideAscii = Regex("""[０-９Ａ-Ｚａ-ｚ：．，－＋（）]""")
    private val delimiter = Regex("""(?<!\d),|,(?!\d)|[\r\n；;。|｜]+""")
    private fun clean(value: String): String {
        val text = value.replace(invisible, "")
            .replace(wideAscii) { (it.value[0] - 0xfee0).toString() }
            .replace('￥', '¥').replace('−', '-').replace("转帐", "转账").replace("到帐", "到账")
            .replace("入帐", "入账").replace("帐户", "账户")
        return text.replace(spaces) {
            // 数字间的空格不能把卡尾号、日期或两个错开的金额拼成更大的一笔。
            if (text.getOrNull(it.range.first - 1)?.isDigit() == true &&
                text.getOrNull(it.range.last + 1)?.isDigit() == true) " " else ""
        }.replace(delimiter, "，").trim('，', ' ')
    }

    // 标题与正文可重复同一笔；正文内出现多笔，即使同额也不猜。
    private const val NUM = """(?:\d{1,3},\d{3}|\d{1,6})(?:\.\d{1,2})?"""
    private val money = Regex(
        """(?<![\d.,+\-¥])([+-]?)((?:人民币|RMB|CNY)¥?|¥)?([+-]?)($NUM)(元(?:人民币)?|人民币元?|CNY|RMB)?(?![.\d]|,\d)""",
        RegexOption.IGNORE_CASE
    )
    private val auxiliary = Regex(
        """(?:余额|余款|可用额度|可用信用额度|剩余额度|信用额度|手续费|原价|订单金额|订单总价|原交易金额|原支付金额|原消费金额|原付款金额|历史退款金额|上次退款金额|优惠|立减|已减|已省|节省|抵扣|减免|返现|赠送|券面额|奖励金?)(?:金额)?[为:(]*$"""
    )
    private val adjacent = Regex(
        """(?:金额|实付|实际支付|消费|支付|付款|成功|完成|支出|批扣|代扣|扣款|扣费|交易|收入|入账|收款|收钱|到账|收取|支付凭证|到账通知|""" +
            """退款|退费|退货|退回|转账|转入|转出|汇入|汇出|存入|收到了?|红包|工资|奖金|薪资|薪酬|利息)(?:了|一笔|[(][^)，]{1,40}[)])?(?:人民币)?[为:]*$"""
    )
    private val amountTail = Regex("""^(?:已(?:经)?(?:到账|入账|退回|退还|退至|存入)|(?:消费|付款|支付|转账|收款|退款)成功)""")
    // 不把范围、单价、残缺小数或被拆开的数字的前半段当成实付。
    private val invalidTail = Regex("""^(?:[万亿千角分%％‰*＊?？口□/／A-Za-z]|[ ~～至—\-+]\s*[¥\d]|起|以上|以下|左右|现金券|代金券)""")

    private data class Amount(val value: Double, val sign: String, val range: IntRange)

    private fun amounts(raw: String): List<Amount>? {
        val result = mutableListOf<Amount>()
        for (m in money.findAll(raw)) {
            val (head, unit, tail, token, yuan) = m.destructured
            val before = raw.substring(maxOf(0, m.range.first - 60), m.range.first)
            if (unit.isEmpty() && yuan.isEmpty() &&
                !(before.trimEnd(':').endsWith("金额") && token.substringAfter('.', "").length == 2)) continue
            if (auxiliary.containsMatchIn(before)) continue
            val after = raw.substring(m.range.last + 1)
            if (invalidTail.containsMatchIn(after)) return null
            if (before.isNotEmpty() && !before.endsWith('，') && !adjacent.containsMatchIn(before) &&
                !amountTail.containsMatchIn(after)) return null
            if (head.isNotEmpty() && tail.isNotEmpty()) return null
            val value = token.replace(",", "").toDoubleOrNull() ?: return null
            if (value <= 0 || value >= 1_000_000 || result.size >= 2) return null
            result.add(Amount(value, head + tail, m.range))
        }
        return result
    }

    // 商家收款提醒会同时列毛额、手续费和实收。仅允许三栏都完整且分币相符的单笔，
    // 保留两个原始记号用于方向检查，不能用相减推算没有展示的金额。
    private val serviceFee = Regex("""(?:^|，)手续费(?:金额)?:[¥]?($NUM)元?(?=，|$)""")
    private fun verifiedNet(evidence: String, tokens: List<Amount>): Double? {
        if (tokens.size != 2 || "收款" !in evidence) return null
        fun labelOf(a: Amount) = evidence.substring(0, a.range.first).substringAfterLast('，').trimEnd(':')
        val gross = tokens.singleOrNull { labelOf(it) == "收款金额" } ?: return null
        val net = tokens.singleOrNull { labelOf(it) == "实收金额" || labelOf(it) == "实际到账金额" } ?: return null
        val fee = serviceFee.findAll(evidence).singleOrNull()?.groupValues?.get(1)
            ?.replace(",", "")?.toBigDecimalOrNull() ?: return null
        return net.value.takeIf { (BigDecimal.valueOf(gross.value) - BigDecimal.valueOf(it)).compareTo(fee) == 0 }
    }

    private enum class Kind(val type: Int, val category: String, val basis: String = category) {
        PURCHASE(0, "其他"),
        SEND(0, "转账"),
        COLLECT(1, "转账", "收款"),
        PAYROLL(1, "工资"),
        REFUND(1, "退款"),
        GIFT(0, "人情", "发红包"),
        PACKET(1, "红包", "收红包"),
        INCOME(1, "其他收入", "入账")
    }

    private val debit = Regex(
        """(?:支付|付款|扣款|扣费|消费)(?:已)?(?:成功|完成)|(?:已(?:经)?(?:成功)?|成功)(?:(?:向|在|通过|使用)[^:，]{1,40}?)?(?:付款|支付(?!宝)|扣费|扣款|消费)|""" +
            """(?:微信)?支付凭证[，:]?(?:¤|支付金额|付款金额|实付)|(?:已|成功)转账给|转账(?:已)?成功|转出成功"""
    )
    // “交易成功”没有收支方向。钱包消费摘要还须同时有本人、商户、动作和相邻金额。
    private val merchantDebit = Regex(
        """(?:^|，)(?:你|您)在[^，:¤]{2,40}?(?:消费|付款|支付|扣款|扣费):?¤，?交易(?:已)?(?:成功|完成)(?=，|[！!]|$)"""
    )
    private val credit = Regex(
        """(?:收款|收钱|转账|转入)(?:已)?(?:到账|入账)|(?:收款|收钱)(?:已)?成功|(?:已(?:经)?(?:成功)?|成功)(?:收款|收钱)|""" +
            """(?:收款|收钱|转账|转入)(?:金额)?[，:]?¤[，:]?已(?:经)?(?:到账|入账)|""" +
            """(?:^|，)(?:你|您)?的?$EARNINGS(?:已)?(?:到账|入账)(?=[，:¤]|$)|""" +
            """(?:微信支付|微信收款商业版|支付宝|云闪付)(?:成功)?收款:?¤|(?:支付宝|云闪付)(?:已)?到账:?¤|""" +
            """(?:已|成功)收到(?:了)?(?:一笔)?(?:来自[^，:¤]{1,24}的)?(?:转账|汇款|收款)|收到(?:了)?(?:一笔)?转账:?¤[，:]?已到账"""
    )
    // “转账已到账”和“红包已到账”是正常收入，只有明确退回时才记退款。
    private val refunded = Regex(
        """(?:退款|退费)(?:已)?(?:成功|完成|到账|入账|退回|退还|原路退回)|已(?:经)?收到(?:了)?(?:一笔)?(?:退款|退费)|""" +
            """(?:退款|退费|退货)(?:金额)?[，:]?¤?[，:]?已(?:经)?(?:到账|入账)|""" +
            """(?:退款|退费|退货|转账|红包)(?:金额)?[，:]?¤?[，:]?已(?:经)?(?:原路)?(?:退回|退还|退至)"""
    )
    private val wrongSide = Regex(
        """对方已|对方收款|付款方已|付款人已|领取了[你您]的|收取了[你您]的|已被领|退款给|请[你您]?收款|待领取"""
    )
    private val salary = Regex(PAYROLL)
    private val sent = Regex("""转账给|汇出|转出|转账(?:已)?成功|转账支出|转账支取""")
    private val received = Regex("""转账|转入|汇入|收钱|收款|支付宝到账|云闪付到账""")
    private val gotPacket = Regex("""(?:你|您)?已(?:经)?(?:领取|收到)(?:了)?[^，]{0,16}红包|红包(?:金额)?[，:]?¤?[，:]?(?:已)?(?:存入零钱|到账|入账)""")
    private val bankDebit = Regex("""(?:支出|消费|扣款|代扣|批扣|扣费|转出|汇出|付款|支付)(?:交易)?(?:[(][^)，]{1,40}[)])?(?:金额)?[为:]?¤""")
    private val bankCredit = Regex("""(?:收入|入账|转入|汇入|存入|收款|到账|退货|退款|退费|工资|薪资|薪酬|奖金|利息|收到(?:一笔)?(?:转账|汇款))(?:[(][^)，]{1,40}[)])?(?:金额)?[为:]?¤""")
    private val cardAmount = Regex("""(?:交易|动账|发生|变动)金额:¤""")
    private val cardExpense = Regex("""(?:卡|账户|，)发生(?:一笔)?(?:消费|支出|付款|扣款|转账支出)，(?:交易|动账|发生|变动)金额:¤""")
    private val debitLabel = Regex("""(?:收支(?:方向|类型)?|资金方向|交易方向|交易类型|交易摘要|交易类别):(?:消费|支出|付款|代扣|汇出|转出|转账支出)(?=，|$)""")
    private val creditLabel = Regex("""(?:收支(?:方向|类型)?|资金方向|交易方向|交易类型|交易摘要|交易类别):(?:收入|转入|汇入|转账收入|代发工资|退款|退货)(?=，|$)""")
    // 预告和消费统计也可能提及卡尾号。只对与本次金额紧邻的动账词判定，避免商家名误伤。
    private val scheduledOrSummary = Regex(
        """(?:明日|明天|后天|次日|下月|下次|下周|拟|将|将要|计划|预定|本月|当月|本周|本年|上次|上笔|上一次|最近一次)""" +
            """(?:自动|再次|尝试|进行|定期|合计|总计|共)?(?:扣款|扣费|代扣|支付|付款|收入|消费|支出|转出|转入)(?:金额|总额)?[为:]?¤"""
    )
    private val deducted = Regex("""退货|退费|退款|冲销|转账退回""")
    private val arrived = Regex("""(?:已|成功)(?:到账|入账|存入)|(?:到账|入账)(?:成功|通知)""")

    private fun classify(raw: String, card: Boolean): Kind? {
        if (wrongSide.containsMatchIn(raw) || scheduledOrSummary.containsMatchIn(raw)) return null
        val structured = card && cardAmount.containsMatchIn(raw)
        val out = debit.containsMatchIn(raw) || merchantDebit.containsMatchIn(raw) ||
            card && bankDebit.containsMatchIn(raw) ||
            structured && (debitLabel.containsMatchIn(raw) || cardExpense.containsMatchIn(raw))
        val incoming = credit.containsMatchIn(raw) || card && bankCredit.containsMatchIn(raw) ||
            structured && creditLabel.containsMatchIn(raw)
        val reversed = refunded.containsMatchIn(raw) || (card && incoming && deducted.containsMatchIn(raw))
        if (out && (incoming || reversed || arrived.containsMatchIn(raw) || TransactionRules.socialReturn.containsMatchIn(raw))) return null
        if (reversed) return Kind.REFUND
        if (deducted.containsMatchIn(raw)) return null
        if ("红包" in raw && "红包抵扣" !in raw) {
            if (TransactionRules.packetPending.containsMatchIn(raw)) return null
            val sent = TransactionRules.sentPacket.containsMatchIn(raw)
            val got = gotPacket.containsMatchIn(raw)
            return when {
                sent && !got && !incoming -> Kind.GIFT
                got && !sent && !out -> Kind.PACKET
                else -> null
            }
        }
        if (out) return if (sent.containsMatchIn(raw)) Kind.SEND else Kind.PURCHASE
        if (incoming || arrived.containsMatchIn(raw)) {
            if (salary.containsMatchIn(raw)) return Kind.PAYROLL
            if (received.containsMatchIn(raw)) return Kind.COLLECT
            // 信用卡账单的“消费入账”可能是记在卡上的债务，不能当作收入。
            if (incoming && "信用卡" !in raw && "消费" !in raw) return Kind.INCOME
        }
        return null
    }

    // 只把商家、商品短字段交给分类器。姓名、账号、余额、附言及通知原文不写入备注。
    private val descriptive = Regex(
        """(?<=，)(?:商品(?:说明|名称|信息|详情|标题|描述)?|缴费项目|(?:交易商户|商户|商家|门店|店铺|收款商户|收款商家)(?:名称|简称|全称|信息)?|""" +
            """交易对方|收款方|收款人|付款人|(?:交易|支付|付款|收款|订单|汇款|转账)?(?:备注|附言)|(?:汇款|转账)(?:说明|用途|事由)):[^，]*"""
    )
    private val payee = Regex("""(?:交易商户|商户|商家|店铺|门店|收款商家|收款商户|收款方|交易对方|消费地点)(?:名称|简称|全称|信息)?:([^:，;¤]{2,44})""")
    private val paidTo = Regex("""(?:向|在)([^，:¤]{2,40}?)(?:消费|付款|支付(?!宝)|扣款|扣费)""")
    private val via = Regex("""(?:财付通|支付宝|微信支付|云闪付|银联)[-*/·]([^:，()¤]{2,40}?)(?=消费|支出|扣款|付款|支付|[)，:¤]|$)""")
    private val item = Regex("""(?:商品(?:说明|名称|信息)?|缴费项目|交易摘要):([^:，¤]{2,40})""")
    private val category = Regex("""(商户类别|账单分类|交易类别|消费类型|MCC|商户类别码):([^:，¤]{2,24})""", RegexOption.IGNORE_CASE)
    private val privateData = Regex("""@|[*×]|(?:尾号|卡号|账号|姓名|电话|手机号码|余额|附言|备注|单号|用户|昵称|地址|流水号|付款人)|\d{6}""")

    private fun purchase(raw: String, source: String, amount: Double): PaymentInfo {
        val name = sequenceOf(payee, via, paidTo)
            .mapNotNull { it.find(raw)?.groupValues?.get(1) }
            .firstOrNull { !privateData.containsMatchIn(it) }
        val product = item.find(raw)?.groupValues?.get(1)?.takeUnless { privateData.containsMatchIn(it) }
        val label = category.find(raw)?.takeUnless { privateData.containsMatchIn(it.value) }
        val clues = buildString {
            // 收款方也可能是个人。只接受分类器能独立确认品牌或店铺形态的商家。
            if (name != null) appendLine("交易对方:$name")
            if (product != null) appendLine("商品说明:$product")
            if (label != null) appendLine(label.value)
        }
        val result = PaymentParser.suggestPurchase(clues, source, amount)
        if (result.guessed || name == null || result.merchant != null || product != null || label != null) return result
        // 短行业名（如“地铁”）有消费线索，但不能绑定到单个商家。
        return PaymentParser.suggestPurchase("商品说明:$name", source, amount)
    }

    private const val TIME_FIELD = """(?:交易|支付|付款|消费|扣款|动账|到账|入账|转账|退款)(?:成功)?"""
    private val timestamp = Regex(
        """(?<!\d)(?:(?:(20\d{2})[-./年])?(\d{1,2})[-./月](\d{1,2})(?:日|[ T])\s*|今天|今日|(?:$TIME_FIELD)时间:|于)(\d{1,2})[时:](\d{2})(?:[分:](\d{2}))?(?!\d)"""
    )
    private val datedAction = Regex(
        """(?:于|$TIME_FIELD(?:时间|日期):)((?:20\d{2}[-./年])?\d{1,2}[-./月]\d{1,2}日?)(?=消费|扣款|支付|转入|转出|支出|入账|，|$)"""
    )
    private val offerTitle = Regex("活动通知|活动提醒|消费福利|专享福利|首刷|新户专享|刷卡有礼|支付有礼")
    private fun stale(body: String, now: Long): Boolean {
        val match = timestamp.find(body) ?: return datedAction.find(body)?.let {
            PaymentParser.isHistoricalResult("交易日期：" + it.groupValues[1], now)
        } ?: false
        val (year, mon, day, hour, minute, second) = match.destructured
        val date = GregorianCalendar()
        date.timeInMillis = now
        val currentYear = date.get(Calendar.YEAR)
        // 无年份的跨年通知，取相邻年份中能与当前时钟吻合的一次。
        val month = mon.toIntOrNull()?.minus(1) ?: date.get(Calendar.MONTH)
        val dayOfMonth = day.toIntOrNull() ?: date.get(Calendar.DAY_OF_MONTH)
        // 仅有“交易时间 23:59”的通知也可能在次日零点送达，容许临近午夜的前后一天。
        // “今天”与完整的年月日仍按明示日期校验。
        val clockOnly = mon.isEmpty() && !match.value.startsWith("今")
        val anchorYear = year.toIntOrNull() ?: currentYear
        val offsets = if (clockOnly || mon.isNotEmpty() && year.isEmpty()) -1..1 else 0..0
        return offsets.none { offset ->
            date.clear()
            date.isLenient = false
            val candidateYear = if (clockOnly) anchorYear else anchorYear + offset
            date.set(candidateYear, month, dayOfMonth, hour.toInt(), minute.toInt(), second.toIntOrNull() ?: 0)
            val time = runCatching {
                if (clockOnly) date.add(Calendar.DAY_OF_MONTH, offset)
                date.timeInMillis
            }.getOrNull() ?: return@none false
            val end = if (second.isEmpty()) 59_999L else 999L
            time <= now + 180_000L && time + end >= now - 180_000L
        }
    }

    fun parse(packageName: String, title: String, body: String): PaymentInfo? =
        parseAt(packageName, title, body, System.currentTimeMillis())

    internal fun parseAt(packageName: String, title: String, body: String, now: Long): PaymentInfo? {
        if (!accepts(packageName) || title.length !in 1..80 || body.length > 1024) return null
        if (unsupported.containsMatchIn(title) || unsupported.containsMatchIn(body)) return null
        val source = banks[packageName] ?: PaymentParser.sources[packageName] ?: return null
        val header = clean(title).trim('【', '】', '[', ']')
        val content = clean(body)
        val raw = "$header，$content"
        val lines = raw.replace('，', '\n')
        if (blocked.containsMatchIn(raw) || TransactionRules.exclude(lines) || stale(content, now)) return null
        if (header.isEmpty() || '，' in header || offerTitle.containsMatchIn(header)) return null
        // 商品面值、店名和转账备注可以包含数字，甚至写着“支付成功”，但都不能证明资金变动。
        // 用等长空白保留偏移，实际交易确认后仍能从原字段中识别商品、商户和转账用途。
        val evidence = raw.replace(descriptive) { " ".repeat(it.value.length) }
        val card = (packageName in banks || packageName == UP) && account.containsMatchIn(evidence.substringAfter('，'))
        if (packageName in banks && !card) return null
        val tokens = amounts(evidence)?.takeIf { it.isNotEmpty() } ?: return null
        val net = if (!card && tokens.size > 1) verifiedNet(evidence, tokens) else null
        if (net == null && tokens.size > 1 && (tokens[0].range.first >= header.length || tokens[1].range.first < header.length ||
                tokens[0].value != tokens[1].value)) return null
        // 不把“微信”下的普通联系人或任意会话标题当成支付服务号。
        val tagged = tokens.asReversed().fold(raw) { text, token -> text.replaceRange(token.range, "¤") }
        val titleTag = tagged.substringBefore('，')
        val bodyTag = tagged.substringAfter('，')
        if (packageName == WX) {
            if (header !in wechatServices) return null
        } else if (!card) {
            val label = titleTag.removeSuffix("¤").trimEnd(':')
            if (label != source && label != source + "通知" && !transactionTitle.matches(label) &&
                !(packageName == ALI && label.startsWith("支付宝") && label in merchantServices)) return null
        }
        if (!card && bodyTag.isNotEmpty() && !walletStart.containsMatchIn(bodyTag)) return null
        val actions = tagged.replace(descriptive, "")
        val kind = classify(actions, card) ?: return null
        // 明示的收支方向可否决相反的动作，但不能独自证明交易已发生。
        if (kind.type == 0 && creditLabel.containsMatchIn(actions) ||
            kind.type == 1 && debitLabel.containsMatchIn(actions)) return null
        if (header in merchantServices && kind != Kind.COLLECT) return null
        if (tokens.any { it.sign == (if (kind.type == 1) "-" else "+") }) return null
        if (net != null && kind != Kind.COLLECT) return null
        val value = net ?: tokens.first().value
        val info = if (kind == Kind.PURCHASE) purchase(tagged, source, value) else {
            val display = BigDecimal.valueOf(value).setScale(2).toPlainString()
            val basis = if (kind == Kind.INCOME) TransactionRules.incomeCategory(actions).second else kind.basis
            PaymentInfo(value, kind.type, kind.category, "$source " + kind.category + " ¥$display", source,
                kind != Kind.INCOME || basis != "到账", basis = basis)
        }
        return info.copy(reference = PaymentEvidence.reference(lines, info)).withTransferPurpose(lines)
    }
}

