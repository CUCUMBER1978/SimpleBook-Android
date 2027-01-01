package com.simplebook.parser

import java.util.Calendar
import java.util.GregorianCalendar

/** 解析出的支付信息 */
data class PaymentInfo @JvmOverloads constructor(
    val amount: Double,
    val type: Int,      // 0=支出 1=收入
    val category: String,
    val note: String,
    val source: String, // 微信 / 支付宝 / 云闪付 ...
    val guessed: Boolean, // 仅在有分类依据时为 true，未知支出归入「其他」
    val merchant: String? = null, // 只保留可信商户，不保存转账昵称、支付机构或订单号
    val basis: String = "", // 仅记录依据的种类，不包含支付页面原文
    val reference: String? = null // 去重凭据，不存明文交易号
)

object PaymentParser {

    private val shops = mapOf(
        "com.xunmeng.pinduoduo" to "拼多多", "com.taobao.taobao" to "淘宝", "com.jingdong.app.mall" to "京东",
        "com.sankuai.meituan" to "美团", "com.taobao.idlefish" to "闲鱼", "com.sankuai.meituan.takeoutnew" to "美团外卖",
        "me.ele" to "淘宝闪购", "com.dianping.v1" to "大众点评", "com.sdu.didi.psnger" to "滴滴出行",
        "com.MobileTicket" to "铁路12306", "ctrip.android.view" to "携程旅行", "com.tmall.wireless" to "天猫",
        "com.wuba.zhuanzhuan" to "转转"
    )
    private val wallets = mapOf("com.tencent.mm" to "微信", "com.eg.android.AlipayGphone" to "支付宝",
        "com.unionpay" to "云闪付")
    val sources = shops + wallets
    fun sameChannel(a: String, b: String) = a == b ||
        (a in wallets.values && b in shops.values) || (a in shops.values && b in wallets.values)

    private val paidSummary = Regex(
        """^(?:你|您|订单)?(?:已(?:经)?(?:成功|完成)?|成功)(?:向[^\n:：¥￥]{2,40}?)?(?:付款|支付|扣款|缴费)(?:了)?(?=$|[ \t:：¥￥0-9]|给[^\n:：¥￥]{2,40})"""
    )
    private const val STATE_END = """(?!时间|日期|示例|教程|截图|提醒设置)"""
    private val expense = Regex(
        """(?:(?:支付|付款|缴费)(?:已)?(?:成功|完成)|(?:交易|扣款|扣费|消费|转账|代扣|代付|转出|续费)(?:已)?成功|""" +
        """(?:话费|流量|宽带|手机|电费|水费|燃气费|交通卡)充值成功|已(?:成功)?(?:转账|扣款|扣费|缴费)(?!金额)|""" +
        """${TransactionRules.sentPacket.pattern}|${paidSummary.pattern})$STATE_END""",
        RegexOption.MULTILINE
    )
    private val income = Regex(
        """(?:${TransactionRules.refund.pattern}|${TransactionRules.receipt.pattern})$STATE_END""", RegexOption.MULTILINE
    )
    private val group = Regex("拼单成功|拼团成功|成团成功|已成团")
    private val reject = Regex(
        """(?:支付|付款|本笔|本次|扣款|实付|消费|交易|到账)金额[：: ]*(?:已隐藏|已遮挡|币值隐藏|[*＊]{2,})|已全额退还|""" +
            """^(?:(?:当前|支付|付款|交易|订单)状态[：: ]*)?(?:撤销|已关闭|已取消|已超时|已失效|已作废|失败)$|""" +
        """聊天记录|按住说话|发送消息|发消息|发送给朋友|聊天详情|对方正在输入|通讯录|密码|验证码|验证身份|安全验证|银行卡号|付款码|收款码""" +
        """|(?:支付|付款|扣款|扣费|交易|消费|订单|拼单|拼团|转账|收款|退款)(?:已)?(?:失败|关闭|取消|撤销|超时|未成功)""" +
        """|已取消|已撤销|已(?:退款|退费)(?!成功|到账)|(?:待|未|去|立即|确认|等待)(?:支付|付款|扣款|扣费)|未(?:拼单|成团|拼团|交易|消费|退款|转账|收款)""" +
        """|(?:支付|付款|扣款|退款|交易)(?:处理)?中(?!国|心)|先用后付|货到付款|0元下单|未完成(?:支付|付款)""" +
        """|(?:支付|付款|扣款|扣费|交易|消费|拼单|拼团|成团|收款|退款)成功(?:后|了?[吗么没?？]|领|可领|有礼|即送|即可)""" +
        """|是否(?:已)?(?:完成)?(?:支付|付款|扣款|交易|拼单|拼团|成团|收款|退款)|(?:如|如果|若)(?:已)?(?:支付|付款|交易)(?:成功|完成)""" +
        """|^(?:等待收款|待收款|付款后|支付后)$|(?:还剩|仅剩).{1,12}(?:支付|付款)""" +
        """|^(?:交易记录|转账记录|交易列表|账单列表|历史账单|全部账单|订单列表|全部订单|历史订单|历史交易)$""",
        RegexOption.MULTILINE
    )
    private val promo = Regex("优惠|立减|已省|共省|原价|奖励|返现|抵扣|积分|运费|红包抵|可领|领红包|红包已领取|红包奖励|赚取|返券|可得|补贴|节省|折扣|满减|减免|手续费|余额|券后|拼单价|单买价|商品总价|订单金额|订单总额|订单总价|应付|应支付|应付款|服务费|额度|累计|已减|券面额|赠送|返还积分|优惠后预计|预计扣|仅需支付|待付|抵用券|代金券|现金券|原支付|原付款|原实付|限额|商品总额|商品金额|开票|发票金额|发票的金额|每期|每笔最多|票面金额|约合|折合|总费用|分期金额")
    private val paid = Regex("实付(?:款(?:金额)?|金额|总额|合计)?|实际(?:付款|支付|扣款|扣费)(?:金额)?|(?:支付|付款)合计|已(?:支付|付款|扣款)金额")
    private val netIn = Regex("""(?:实际(?:到账|收款|入账)|实收)(?:金额)?""")
    private val refundCash = Regex("""(?:实退(?:现金)?|实际(?:退款|退回|退还|退费)|现金退款|退回现金|用户退款)(?:金额)?""")
    private val refundLabel = Regex("""(?:本次)?(?:退款|退回|退还|退费|已退)金额""")
    private val incomingLabel = Regex("""${netIn.pattern}|(?:到账|入账|收入|收款|收钱|转入)金额""")
    private val label = Regex(
        """${paid.pattern}|${refundCash.pattern}|${refundLabel.pattern}|${incomingLabel.pattern}|""" +
        """(?:支付|付款|扣款|扣费|消费|交易|转账|转出|代扣|缴费|充值|红包总?|工资|薪资)金额"""
    )
    private const val NUM = """(?:\d{1,3},\d{3}|\d{1,6})(?:\.\d{1,2})?"""
    private val money = Regex("""[¥￥]\s*[+−-]?\s*($NUM)(?![\d.,a-zA-Z])|(?<![\d.,a-zA-Z])($NUM)\s*元""")
    private val bare = Regex("""[+−-]?((?:\d{1,3},\d{3}|\d{1,6})\.\d{2})""")
    private val labelledNumber = Regex("""[+−-]?($NUM)""")
    private val detailPage = Regex("交易详情|交易明细|账单详情|付款详情|支付详情|消费详情|收款详情|退款详情|转账详情")
    private val offers = Regex(
        """^(?:猜你喜欢|你可能还喜欢|为[你您]推荐|相关推荐|推荐商品|商品推荐|更多好货|继续逛逛|热门推荐|大家还在买|看了又看|相似商品推荐|好货推荐""" +
        """|更多优惠|支付有优惠|支付后有礼|支付有礼|领券中心|为[你您]精选|赚积分|领取奖励|支付成功后可|你可能感兴趣|商家推荐|再来一单|查看订单详情$|返回商家$)"""
    )

    // 部分设备把顶部昵称和状态读成乱码。下方提示只有付款方能看到。
    // 至少两个独立标记才可恢复“待对方确认收款”，不根据金额猜交易状态。
    private val spaces = Regex("""\s+""")
    private val transferTimeout = Regex("""对方未(?:确认)?收款.{0,14}退(?:还|回)给(?:你|您)""")
    private val transferNotice = Regex("""对方未(?:确认)?收款(?=[\s\S]{0,20}退(?:还|回))""")
    private val transferHint = Regex("""提醒\s*对方\s*收款|对方待收取|转账时间""")
    private fun recognizeTransferNotice(raw: String): String {
        if ('提' !in raw && '对' !in raw) return raw
        val compact = raw.replace(spaces, "")
        val remind = "提醒对方收款" in compact
        val timeout = transferTimeout.containsMatchIn(compact)
        val timestamp = "转账时间" in compact
        if (!(remind && (timeout || timestamp) || timeout && timestamp)) return raw
        val clean = raw.replace(transferNotice, "对方待收取")
        if (pendingOut.containsMatchIn(clean) || namedRecipient.containsMatchIn(clean)) return clean
        return clean.replaceFirst(transferHint, "待对方确认收款")
    }

    private val unsafe = Regex("密码|验证码|验证身份|登录|刷脸|指纹|人脸识别|安全验证|聊天记录|按住说话|发送消息|通讯录|支付中|待付款|确认付款|确认支付|扫码付款|付款码|收款码|银行卡号")
    private val privateWindow = Regex("Password|Passwd|VerifyCode|ChattingUI|LoginUI", RegexOption.IGNORE_CASE)
    internal fun isPrivateWindow(className: String) = privateWindow.containsMatchIn(className)
    internal fun canReadImage(text: String, className: String) =
        !isPrivateWindow(className) && !unsafe.containsMatchIn(basicText(text))
    // 钱包已获用户授权时，文字解析失败即可转向图片，不要求节点数量或支付关键词。
    fun needsWalletImage(pkg: String, rows: List<String>, className: String): Boolean {
        if (pkg != "com.tencent.mm" && pkg != "com.eg.android.AlipayGphone") return false
        return canReadImage(rows.joinToString("\n"), className)
    }

    // 只给出匹配到的规则标记，不输出原文、客户身份、金额和时间。
    fun diagnostics(pkg: String, text: String): String {
        val raw = normalize(text)
        return listOfNotNull(
            if (pkg == "com.tencent.mm") "wx" else if (pkg == "com.eg.android.AlipayGphone") "ali" else "other",
            if (raw.isBlank()) "empty" else null,
            if (rejected(raw,pkg)) "excluded" else null,
            if (pkg == "com.tencent.mm" && "先用后付" in raw) settlementIssue(raw) else null,
            if (notOut.containsMatchIn(raw)) "not-out" else null,
            if (expense.containsMatchIn(raw)) "paid" else null,
            if (income.containsMatchIn(raw)) "income" else null,
            if (pendingOut.containsMatchIn(raw) || namedRecipient.containsMatchIn(raw)) "transfer" else null,
            if ("提醒" in raw) "reminder" else null,
            if ("转账时间" in raw) "time" else null,
            if ("退还" in raw) "notice" else null,
            if ("成功" in raw) "success" else null,
            "amounts=" + reviewAmounts(raw).size
        ).joinToString("/")
    }

    // 推荐区的商品和金额不参与识别。先保留后面出现的失败提示和其他交易状态，
    // 避免把账单列表中的第一笔当成刚完成的支付。
    private fun summary(text: String): String {
        val lines = text.lines()
        val tail = lines.indexOfFirst { offers.containsMatchIn(it) }
        if (tail < 0 || tail == 0 && reject.containsMatchIn(text)) return text
        for (i in tail..lines.lastIndex) {
            val line = lines[i]
            if (line.startsWith("支付成功后可") || line.startsWith("支付成功后领")) continue
            if (rejected(line) || expense.containsMatchIn(line) || group.containsMatchIn(line) || packetIncome.containsMatchIn(line) ||
                income.containsMatchIn(line) && !promo.containsMatchIn(line)) return text
        }
        return lines.take(tail).joinToString("\n")
    }

    private val invisible = Regex("[\\u200B-\\u200D\\uFEFF]")
    private val repeatedSpaces = Regex("""\s{2,}""")
    private val fullDigits = Regex("[０-９]")
    private val cjkSpaces = Regex("""([一-龥])[ \t]+(?=[一-龥])""")
    // 某些 WebView 会上报很长的空白段，先折叠，避免跨行金额拼接规则反复回溯。
    private fun basicText(text: String) = text.take(8000)
        .replace(invisible, "").replace('\r','\n').replace('\u00a0', ' ').replace('\u3000', ' ')
        .replace('\u202f', ' ').replace('\u2009', ' ')
        .replace(repeatedSpaces) { if ('\n' in it.value) "\n" else " " }
        .replace(fullDigits) { ('0' + (it.value[0] - '０')).toString() }
        .replace('，',',').replace('．','.').replace('＋','+').replace('－','-')
        .replace(cjkSpaces, "$1").replace("转帐", "转账").replace("到帐", "到账")
        .replace("入帐", "入账").replace("帐户", "账户")

    // 历史判定只用于实时入账。状态栏时钟、订单创建时间和主动导入截图不受影响。
    private val cnClock = Regex("""(\d{1,2})\s*时\s*(\d{1,2})\s*分(?:\s*(\d{1,2})\s*秒)?""")
    private val resultTime = Regex(
        """(?<!预计)(?<!计划)(?<!预约)(?:支付|付款|交易|转账|扣款|扣费|缴费|收款|收钱|到账|入账|退款|退回|退还|退费|完成)(?:成功)?(?:时间|日期)\s*[：:]?\s*""" +
        """(?:(?:(20\d{2})\s*[-./年]\s*)?(\d{1,2})\s*[-./月]\s*(\d{1,2})(?:\s*日)?|([今昨前][天日]))""" +
        """(?:\s*(\d{1,2})\s*[：:]\s*(\d{2})(?:\s*[：:]\s*(\d{2}))?)?(?!\d|[：:]|\s*\d{1,2}\s*[：:])"""
    )
    fun isHistoricalResult(text: String, now: Long = System.currentTimeMillis()): Boolean {
        if ('时' !in text && '日' !in text) return false
        val normalized = basicText(text).replace(cnClock) {
            val (h, m, s) = it.destructured
            h + ":" + m.padStart(2, '0') + if (s.isBlank()) "" else ":" + s.padStart(2, '0')
        }
        val times = resultTime.findAll(normalized).mapNotNull { match ->
            val parts = match.groupValues
            val date = GregorianCalendar().apply {
                isLenient = false
                timeInMillis = now
                if (parts[4].isEmpty()) {
                    val year = parts[1].toIntOrNull() ?: get(Calendar.YEAR)
                    clear()
                    set(year, parts[2].toInt() - 1, parts[3].toInt())
                } else {
                    if (parts[4].startsWith("昨")) add(Calendar.DAY_OF_MONTH, -1)
                    if (parts[4].startsWith("前")) add(Calendar.DAY_OF_MONTH, -2)
                }
                // 缺失精度按该日期或分钟的最后一秒判断，避免误排除临近午夜的当前交易。
                set(Calendar.HOUR_OF_DAY, parts[5].toIntOrNull() ?: 23)
                set(Calendar.MINUTE, parts[6].toIntOrNull() ?: 59)
                set(Calendar.SECOND, parts[7].toIntOrNull() ?: 59)
                set(Calendar.MILLISECOND, 999)
            }
            runCatching {
                // 不带年份的 12 月账单在元旦应解释为上一年，不得成为未来交易。
                if (parts[1].isEmpty() && parts[4].isEmpty() && date.timeInMillis - now > 86_400_000L)
                    date.add(Calendar.YEAR, -1)
                date.timeInMillis
            }.getOrNull()
        }
        // 退款页可能同时展示原支付时间和本次退款时间。
        val latest = times.maxOrNull() ?: return false
        return latest < now - 180_000L
    }

    // 在窗口高频刷新时复用正则。仅修复有上下文的 OCR 错字与数字分隔符。
    private val corrections = listOf(
        Regex("""(?m)^(?:当前状态|支付状态|付款状态|交易状态|订单状态|扣款状态)[ \t：:]*\n?[ \t]*(已付款|已支付|已扣款|已收款|已收钱)[ \t]*$""") to "$1",
        Regex("""(?m)^((?:交易类型|交易分类|账单分类)[ \t：:]*\n?[ \t]*)收款码收款[ \t]*$""") to "$1二维码收款",
        Regex("""(?m)^(支付|付款|扣款|缴费)(?:结果|状态)[ \t：:]*\n?[ \t]*(?:成功|已完成)[ \t]*$""") to "$1成功",
        Regex("""(?m)^交易(?:状态|结果)[ \t：:]*\n?[ \t]*(成功|已完成)[ \t]*$""") to "交易$1",
        // 部分支付控件将单笔回执拼成一行。仅在字段边界拆行，不拆金额中的千分位。
        Regex("""[ \t]*[｜|][ \t]*(?=(?:实付|实际|支付|交易|付款|收款|商家|商户|商品|门店|店铺|订单|已优惠|优惠|立减|金额|当前状态))""") to "\n",
        Regex("""(?<=[功成款账付元0-9])[,；;][ \t]*(?=(?:实付(?:金额)?|实际支付|交易金额|付款金额|收款金额|收款方|商户名称|商家名称|商品说明|商品名称|交易分类|交易类型|交易单号|支付方式|付款方式|交易时间|支付时间|已优惠|优惠|立减)[：: \t¥￥0-9])""") to "\n",
        // 商家值以汉字结束时，后续用逗号分开的实付字段仍属于同一份回执。
        Regex("""(?m)^((?:商[户家](?:名称|全称|简称)?|门店名称|店铺名称|收款方|收款商户)[ \t：:]+[^,;；\n]{1,48})[,;；][ \t]*(?=(?:实付|实际(?:付款|支付|扣款)|支付金额|交易金额|付款金额|已优惠|优惠|支付方式|付款方式))""") to "$1\n",
        Regex("""(?m)^((?:商户名称|商家名称|门店名称|店铺名称|收款商户|收款方)[ \t：:]*[^\s¥￥,：:]{2,40})[ \t]+([¥￥]\d{1,6}(?:\.\d{1,2})?元?)[ \t]*$""") to "$1\n$2",
        Regex("""(?<![\d.,])(\d{1,3})(?:[ \t]+,?[ \t]*|,[ \t]+)(\d{3}\.\d{1,2})(?![\d.,])""") to "$1,$2",
        Regex("""(?<![\d.,])(\d{1,6})[ \t]*,[ \t]*(\d{2})(?![\d.,])""") to "$1.$2",
        Regex("""(?<=\d)[ \t]*[·•。∙⋅][ \t]*(?=\d{2}(?!\d))""") to ".",
        Regex("""(?m)^\s*[Y￥¥羊]\s*(?=\d{1,6}\.\d{2}(?!\d))""") to "¥",
        Regex("""(?m)^([¥￥]?\d{1,6})\s*[.,]\s*(\d)\s+(\d)(?=元?\s*$)""") to "$1.$2$3",
        Regex("""(\d)\s*\.\s*(\d{1,2})""") to "$1.$2",
        Regex("""(?m)(\d{1,6}\.\d)[ \t]+(\d)(?=[ \t]*元?[ \t]*$)""") to "$1$2",
        Regex("""(?i)(?<![a-z])(?:人民币|CNY|RMB)[ \t]*[¥￥]?[ \t]*(?=[+−-]?\d)""") to "¥",
        Regex("""(?i)(?<=\d)[ \t]*(?:人民币|CNY|RMB)(?![a-z])""") to "元",
        Regex("""([¥￥])\s*([+−-]?)\s*(\d)""") to "$1$2$3",
        Regex("""(?m)^([+−-])\s+(?=[¥￥]?\d{1,6}\.\d{2}(?!\d))""") to "$1",
        Regex("""(\d)\s+元""") to "$1元",
        // 部分字体会把优惠读成“优患”或“优恵”。只修正紧跟金额的标签，保留原商户名。
        Regex("""优[患恵](?=(?:金额|券)?\s*[：:]?\s*[-−]?\s*(?:[¥￥]\s*[-−]?\s*\d|\d{1,6}\.\d{1,2}(?!\d)|\d{1,6}元))""") to "优惠",
        Regex("""交品(?=详情|单号|服务)""") to "交易",
        Regex("""收单[札扎礼]构""") to "收单机构",
        Regex("""(支付|付款|交易|转账|收款|收钱|退款|退费|拼单|拼团|成团|扣款|扣费|消费|缴费|代扣|续费|转入|转出)\n(成功|失败|取消|关闭|处理中|已到账|到账|已退回)""") to "$1$2",
        Regex("""(未|待|确认|立即|是否)\n(支付|付款|扣款|交易|退款|转账|到账|缴费)""") to "$1$2",
        Regex("""确\s*(?:角|确)?\s*认\s*收\s*款""") to "确认收款",
        Regex("""(?m)^侍(?=对方确认收款)""") to "待",
        Regex("""付\s*款\s*成\s*功""") to "付款成功",
        Regex("""交\s*易\s*成\s*功""") to "交易成功",
        Regex("""支\s*付\s*完\s*成""") to "支付完成",
        Regex("""付\s*款\s*完\s*成""") to "付款完成",
        Regex("""支\s*付\s*成\s*功""") to "支付成功",
        Regex("""实\s*\n\s*付""") to "实付",
        Regex("""(实付|实际支付|支付|付款|扣款|扣费|消费|收款|实收|实退|退款|退回|交易|转账|收钱|到账|入账|缴费|红包)\s*\n\s*金额""") to "$1金额",
        Regex("""收款码(?:收款|收钱)成功""") to "收款成功",
        Regex("""付款码(?:支付|付款)成功""") to "付款成功",
        Regex("""(?m)^(?:支付方式|付款方式)\s*[：:]?\s*付款码支付\s*$""") to ""
    )

    private val transferDeadline = Regex("""(?:24\s*(?:个)?小时内|若对方|如对方|逾期|超时)\s*(?:对方)?(?:仍)?未(?:确认)?收款(?=[^\n]{0,18}(?:退还|退回|返还))""")
    private val unclaimedNotice = Regex("""未(?:确认)?收款(?=[^。！？]{0,24}(?:退还|退回|返还|退至|退到))""")
    private val splitRecipient = Regex("""(?m)^(等待|待)([^\n]{1,32})\n确认收款""")
    private fun normalize(text: String): String {
        if (text.isBlank()) return ""
        var raw = basicText(text)
        for ((pattern, replacement) in corrections) raw = pattern.replace(raw, replacement)
        return recognizeTransferNotice(raw)
            // “24小时内未收款将原路退回”是提示，和“已退回”结果分开判断。
            .replace(transferDeadline, "")
            .replace(unclaimedNotice, "")
            .replace(recipientSplit, "待$2确认收款")
            .replace(splitRecipient, "待$2确认收款")
            .replace(pendingPieces) { "待" + it.groupValues[1] + it.groupValues[2] + "收款" }
            .lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    }

    // 微信转出成功页可能只显示“待对方确认收款”，不能把接收方的“待你收款”算作支出。
    private val pendingOut = Regex("""(?:等待|待)(?:对方|朋友|好友|收款人)(?:确认)?收款|已转账给对方|你已转账|转账已发出""")
    private val notOut = Regex("""(?:待|等待)(?:你|您|我)(?:确认)?收款|向(?:你|您|我)转账|转账给(?:你|您|我)|请(?:你|您)?确认收款|待你接收|已退回|已退还|已被退还|已过期|转账失败|转账已撤销|已撤回|转账中|正在转账|待转账|确认转账|输入转账金额|立即转账|对方已收款|已被接收|对方已接收|已存入零钱|未确认收款|已拒收|退还中|是否转账成功|转账成功后""")
    private val transferDetails = Regex("""^(?:微信)?转账详情$""", RegexOption.MULTILINE)
    private val pendingPieces = Regex("""(?:等待|待)\s*(对方|朋友|好友|收款人)\s*(确认)?\s*收款""")

    // 微信详情只有“待昵称确认收款”，没有“支付成功”或“转账详情”标题。
    private val namedRecipient = Regex("""(?:等待|待)(?!你确认|您确认|我确认|用户本人确认|本人确认)[^\n]{1,36}?确认收款""")
    private val recipientSplit = Regex("""(?m)^(等待|待)[ \t]*\n([^\n]{1,32})[ \t]*\n?确认收款""")
    private fun outgoingPage(raw: String): Boolean {
        if (pendingOut.containsMatchIn(raw)) return true
        // 实际收款人昵称只用于判定方向，绝不拼入备注。
        val paid = "支付成功" in raw || "转账成功" in raw || "已转账" in raw
        return (paid && "确认收款" in raw) || namedRecipient.containsMatchIn(raw)
    }

    private fun transferOnly(pkg: String) = pkg == "com.tencent.mm" || pkg == "screenshot"

    // “红包已领取”既会出现在发件人的聊天卡片上，也会出现在营销区域。
    // 必须有本人收款证据，并把该证据与附近的同一笔正向金额绑定。
    private val packetLabel = Regex("""^(?:微信)?红包(?:已领取)?$|^已领取$""")
    private val personalPacket = Regex("""^[你您我](?:已(?:经)?)?(?:领取|抢到)了?.{0,32}红包|^[你您我]已(?:经)?领取$|^[你您]?(?:已)?收到.{0,24}红包|^(?:微信)?红包(?:金额)?已存入零钱""")
    private val packetDeposit = Regex("""^(?:(?:微信)?红包)?(?:金额)?已存入零钱(?:，|,|$)""")
    private val packetConflict = Regex("""转账|转帐|确认收款|提醒对方|对方已|领取了你的|领取了您的|你发出|你发送|发红包|已被领|已抢完|已领完|手慢了|退还|退回|已过期|已退|优惠|抵扣|返现|奖励|待领取|红包封面|领取记录|发消息|聊天记录|按住说话""")
    private val plusValue = Regex("""^(?:[¥￥]?\s*\+\s*[¥￥]?\s*)$NUM(?:元)?$""")
    private val minusValue = Regex("""(?m)^[¥￥]?\s*[-−]\s*[¥￥]?\s*\d""")

    private fun packetReceipt(source: String, raw: String, lines: List<String>): PaymentInfo? {
        if (packetConflict.containsMatchIn(raw) || minusValue.containsMatchIn(raw) ||
            TransactionRules.spending.containsMatchIn(raw) ||
            lines.any { expense.containsMatchIn(it) || group.containsMatchIn(it) ||
                income.containsMatchIn(it) && !packetDeposit.containsMatchIn(it) }) return null
        val labels = lines.indices.filter { "红包" in lines[it] &&
            (packetLabel.matches(lines[it]) || personalPacket.containsMatchIn(lines[it]) || lines[it].endsWith("的红包")) }
        if (labels.isEmpty()) return null
        val own = lines.indices.filter { personalPacket.containsMatchIn(lines[it]) || packetDeposit.containsMatchIn(lines[it]) }
        val claim = lines.indices.filter { lines[it] == "已领取" || lines[it] in setOf("红包已领取","微信红包已领取") }
        val values = lines.indices.filter { i ->
            val s = lines[i]
            money.containsMatchIn(s) || bare.matches(s) || plusValue.matches(s)
        }
        val pos = values.singleOrNull() ?: return null
        if (labels.none { kotlin.math.abs(it - pos) <= 4 }) return null
        val signed = plusValue.matches(lines[pos])
        if (own.none { kotlin.math.abs(it - pos) <= 4 } &&
            !(signed && claim.any { kotlin.math.abs(it - pos) <= 3 })) return null
        val token = Regex("""^[+¥￥\s]*($NUM)(?:元)?$""").matchEntire(lines[pos])?.groupValues?.get(1) ?: return null
        val value = token.replace(",", "").toDoubleOrNull() ?: return null
        if (value <= 0 || value >= 1000000) return null
        return PaymentInfo(value, 1, "红包", "$source 红包 ¥${fmtAmount(value)}", source, true, basis = "收红包")
    }

    private fun outgoing(source: String, raw: String, lines: List<String>): PaymentInfo? {
        if (notOut.containsMatchIn(raw) || TransactionRules.revenue.containsMatchIn(raw) ||
            lines.count { namedRecipient.containsMatchIn(it) } > 1 || lines.any { income.containsMatchIn(it) || group.containsMatchIn(it) } ||
            Regex("""(?:^|\n)\s*[¥￥]?\s*\+|\+\s*[¥￥]""").containsMatchIn(raw)) return null
        val anchors = lines.indices.filter { pendingOut.containsMatchIn(lines[it]) || "确认收款" in lines[it] }
        if (anchors.isEmpty() || anchors.last() - anchors.first() > 4) return null
        if (Regex("""发消息|按住说话|聊天记录|发送给朋友|转账记录列表|微信号[：:]|申请转账|发起转账|收款码|已领取|已撤销|已退款|已退钱|已转入|已收钱|已超时""").containsMatchIn(raw)) return null
        val statuses = lines.filter { expense.containsMatchIn(it) }
        if (statuses.distinct().size > 1 || statuses.any { !Regex("转账|支付成功|付款成功").containsMatchIn(it) }) return null
        val amounts = mutableSetOf<Double>()
        for ((idx, line) in lines.withIndex()) {
            if (promo.containsMatchIn(line) || Regex("转账说明|转账备注|添加备注|服务费|到账时间|订单号|转账单号").containsMatchIn(line)) continue
            if (idx > 0 && Regex("^(手续费|服务费|余额|优惠|转账备注)[：:]?$").matches(lines[idx-1])) continue
            val part = line.replace(namedRecipient, "").replace(pendingOut, "").replace(expense, "").replace("转账金额", "")
                .trim(' ', ':', '：', ',', '，')
            val withCurrency = money.findAll(part).take(2).toList()
            if (withCurrency.size > 1 || withCurrency.isNotEmpty() && priceOrCoupon.containsMatchIn(part)) return null
            val candidate = withCurrency.singleOrNull()?.groupValues?.drop(1)?.first { it.isNotEmpty() }
                ?: bare.matchEntire(part)?.groupValues?.get(1) ?: continue
            if (anchors.none { kotlin.math.abs(idx - it) <= 6 }) return null
            val amount = candidate.replace(",", "").toDoubleOrNull() ?: return null
            if (amount <= 0.0 || amount >= 1000000.0) return null
            amounts.add(amount)
        }
        val amount = amounts.singleOrNull() ?: return null
        return PaymentInfo(amount, 0, "转账", "微信转账 ¥${fmtAmount(amount)}", source, true, basis = "转账")
            .withTransferPurpose(raw)
    }

    // 已有交易状态时，附言里的条件句既不能证明付款，也不能凭空取消付款。
    private val inlineNote = Regex("""(?m)^(?:付款|支付|商家|商户|交易|订单|收款|转账|汇款)?(?:附言|备注(?:信息)?)[：:][^\n]+$""")
    // 微信“先用后付”有两种页面。下单和签约不代表付款；只有最终扣了款的单笔
    // 钱包明细才是支出。要求支付成功状态、时间、负号、渠道和凭证字段同时存在。
    private val postedStatus = Regex("""(?m)^当前状态[ \t:：]*\n?[ \t]*(?:支付|付款|扣款|扣费)成功$""")
    private val postedGoods = Regex("""(?m)^商品(?:说明|名称)?[ \t:：]*\n?[ \t]*先用后付(?:$|[ \t:：])""")
    private val postedDebit = Regex("""(?m)^[−-][¥￥]?\d{1,6}\.\d{2}$""")
    private val postedMethod = Regex("""(?m)^(?:支付|付款)方式[ \t:：]*\n?[ \t]*[^\n]{2,35}$""")
    private val postedProof = Regex("""(?m)^(收单机构|交易单号|商户单号|账单服务)(?:[ \t:：]|$)""")
    private val laterRisk = Regex("""(?:尚未|还未|未|待|将于|预计|计划|等待|无需|暂不|免于|免)(?:自动)?(?:支付|付款|结算|扣费|扣款)|待确认|待收货|待发货|尚未收货|确认收货|将自动|待还款|未还款|预授权|下单成功|拼单成功|签约成功|免密开通|免密支付开通|免密协议|未完成|无需付款|退款成功|已退回|付款码|确认支付|确认付款|货到付款|0元下单""")

    private fun settlementIssue(raw: String): String? {
        if (laterRisk.containsMatchIn(raw)) return "pending"
        if (!postedStatus.containsMatchIn(raw)) return "no-state"
        if (WalletHistory.debitStamp(raw) == null) return "no-time"
        if (!postedMethod.containsMatchIn(raw)) return "no-method"
        if (postedDebit.findAll(raw).count() != 1) return "debits"
        val proof = postedProof.findAll(raw).map { it.groupValues[1] }.toSet()
        if (proof.size < 2) return "no-receipt"
        val lines = raw.lines()
        val i = lines.indexOfFirst { postedDebit.matches(it) }
        if (i !in 1..7 || lines.getOrNull(i + 1)?.startsWith("当前状态") != true) return "order"
        val detail = lines.drop(i + 2).joinToString("\n")
        if (!postedGoods.containsMatchIn(detail)) return "no-item"
        // 顶部商家图标有时被 OCR 当成一个字。仍需同时出现收单机构和账单服务。
        if (lines.take(i).none { "先用后付" in it } &&
            ("收单机构" !in proof || "账单服务" !in proof || lines[i-1].length > 1)) return "no-title"
        return null
    }

    private fun settledLater(pkg: String, raw: String) =
        pkg == "com.tencent.mm" && "先用后付" in raw && settlementIssue(raw) == null

    // 先用后付的商品字段不能单独证明扣款。仅允许同图已确认的标题印证另一遍漏读的标题。
    // 两遍都要读到同一个负数、有效支付时刻、收单机构和账单服务，再按原规则检查整页。
    internal fun pairedSettlement(pkg: String, text: String, peer: String): PaymentInfo? {
        if (pkg != "com.tencent.mm" || "先用后付" !in text || "先用后付" !in peer) return null
        val raw = normalize(text)
        val proof = normalize(peer)
        if (settlementIssue(raw) != "no-title" || !settledLater(pkg, proof) ||
            listOf("收单机构","账单服务").any { it !in raw.lines() || it !in proof.lines() }) return null
        val here = postedDebit.findAll(raw).singleOrNull() ?: return null
        val there = postedDebit.findAll(proof).singleOrNull() ?: return null
        if (here.value != there.value || proof.substring(0, there.range.first).trimEnd().substringAfterLast('\n') != "先用后付" ||
            WalletHistory.debitStamp(raw) != WalletHistory.debitStamp(proof)) return null
        val at = here.range.first
        return parseScreen(pkg, raw.replaceRange(at, at, "先用后付\n"))
    }

    private fun rejected(raw: String, pkg: String = ""): Boolean {
        val evidence = if ("备注" in raw || "附言" in raw) raw.replace(inlineNote, "") else raw
        // 仅略过这个产品名本身，其他失败、待扣、退款、外币等排除规则继续生效。
        val checked = if (settledLater(pkg, evidence)) evidence.replace("先用后付", "") else evidence
        return reject.containsMatchIn(checked) || TransactionRules.exclude(evidence)
    }

    fun resultHint(pkg: String, text: String): Boolean {
        if (pkg !in sources && pkg != "screenshot") return false
        val raw = summary(normalize(text))
        if (rejected(raw,pkg)) return false
        if (isReturn(raw) || income.containsMatchIn(raw) && TransactionRules.inbound.containsMatchIn(raw)) return true
        if (transferOnly(pkg) && (outgoingPage(raw) || transferDetails.containsMatchIn(raw))) {
            return !notOut.containsMatchIn(raw)
        }
        if ("红包" in raw && raw.lines().any { personalPacket.containsMatchIn(it) || plusValue.matches(it) }) return true
        return expense.containsMatchIn(raw) || income.containsMatchIn(raw) || group.containsMatchIn(raw) || completedWithAmount(raw)
    }

    // OCR 可能一并漏掉货币符号和金额的首位。只有独立一行的纯数字需要这个额外检查。
    // 跟金额解析使用相同的小数分隔规则。不能让 48,19 绕过无单位金额的双读校验。
    private val decimalComma = Regex("""(?<=\d)[ \t]*,[ \t]*(?=\d{2}$)""")
    internal fun hasBareAmount(text: String, amount: Double): Boolean =
        basicText(text).lineSequence().any { line ->
            bare.matchEntire(line.trim().replace(decimalComma, "."))?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull() == amount
        }

    // 仅用于用户主动选图核对和两轮 OCR 金额比对，不能凭此直接记账。
    fun reviewAmounts(text: String): List<Double> {
        val lines = summary(normalize(text)).lines()
        return lines.flatMapIndexed { i, line ->
            val currency = money.findAll(line).map { it.groupValues.drop(1).first { v -> v.isNotEmpty() } }.toList()
            if (currency.isNotEmpty()) return@flatMapIndexed currency
            val tag = label.find(line)
            val value = when {
                tag != null -> line.substring(tag.range.last + 1)
                followsLabel(lines.getOrNull(i - 1).orEmpty(), line) -> line
                else -> return@flatMapIndexed listOfNotNull(bare.matchEntire(line)?.groupValues?.get(1))
            }.replaceFirst(amountUnit, "").substringBeforePromo()
            listOfNotNull(labelledNumber.matchEntire(value)?.groupValues?.get(1))
        }.mapNotNull { it.replace(",", "").toDoubleOrNull() }.filter { it > 0 && it < 1000000 }.distinct().take(8)
    }

    // 缺少金额、结果标题等信息时可以尝试另一轮 OCR；已读到明确反证时不能靠漏读它来入账。
    internal class Result(val payment: PaymentInfo? = null, val blocked: Boolean = false)
    private val blocked = Result(blocked = true)
    private val incomplete = Result()

    internal fun blocksAutomaticResult(pkg: String, text: String): Boolean = inspect(pkg, text).blocked

    fun parseScreen(pkg: String, windowText: String): PaymentInfo? = inspect(pkg, windowText).payment

    private val packetIncome = Regex("收款成功|退款成功|退款到账")
    private val incomingParty = Regex("""向(?:你|您|我)转账|转账给(?:你|您|我)|已存入零钱""")
    private val neutralStatus = Regex("""交易(?:已)?(?:成功|完成)|转账(?:已)?成功""")
    private val dealComplete = Regex("""^交易已?完成$""", RegexOption.MULTILINE)
    // 钱包/储值卡充值不入账。裸“充值成功”要同时有具体缴费商品和本次实付证据。
    private val rechargeGoods = Regex(
        """(?m)^(?:商品(?:说明|名称|信息)?|缴费项目|充值(?:项目|类型|内容))[ \t:：]*\n?[ \t]*(?:\d{1,4}元)?""" +
            """(?:手机|移动|联通|电信|中国移动|中国联通|中国电信)?(?:话费|流量|宽带|电费|水费|燃气费|公交卡|交通卡)(?:充值|缴费|续费)?$"""
    )
    private val rechargeStatus = Regex("""^充值(?:已)?成功$""")
    // “交易完成”也可能只说明已经收货。仅与本笔实付或到账字段同屏时才认定资金方向。
    private fun completedWithAmount(raw: String) = dealComplete.containsMatchIn(raw) &&
        (paid.containsMatchIn(raw) || incomingLabel.containsMatchIn(raw))
    private val refundStatus = Regex("""(?:${TransactionRules.refund.pattern})$STATE_END""")
    private val freeTextField = Regex("""^(?:商品(?:说明|名称|信息|详情|描述|标题)?|项目名称|服务名称|(?:商家|商户|交易|订单|付款|转账|汇款|收款|支付)?(?:备注(?:信息)?|附言)|(?:转账|汇款)(?:说明|用途|附言|事由)|商[家户](?:全称|名称|简称|信息)?|(?:店铺|门店)(?:名称|信息)|收款(?:方|人(?:姓名|名称)?|商家|单位|商户)|付款人(?:姓名|名称)?|交易对方)(?:[ \t：:]|$)""")

    // 备注、商品标题和店名可能含有“收款成功”“退款成功”等字样。保留这些文字用于
    // 已确认交易的分类，但它们不能独立证明状态、金额或方向。保留行号供金额定位。
    private fun statusLines(lines: List<String>): List<String> {
        var nextValue = false
        return lines.map { line ->
            val field = freeTextField.find(line)
            if (field != null) {
                nextValue = line.substring(field.range.last + 1).trim(' ', '\t', '：', ':').isEmpty()
                ""
            } else if (nextValue && !label.containsMatchIn(line)) {
                nextValue = false
                ""
            } else {
                nextValue = false
                line
            }
        }
    }
    private fun isReturn(raw: String) = ("转账" in raw || "红包" in raw) &&
        TransactionRules.socialReturn.containsMatchIn(raw)

    internal fun inspect(pkg: String, windowText: String): Result {
        val source = sources[pkg] ?: if (pkg == "screenshot") "截图导入" else return blocked
        val full = summary(normalize(windowText))
        if (rejected(full,pkg)) return blocked
        if (full.isBlank()) return incomplete
        val originalLines = full.lines()
        if (originalLines.size > 100) return blocked
        val lines = statusLines(originalLines)
        val raw = lines.joinToString("\n")
        val returned = isReturn(raw)
        val refundField = refundLabel.containsMatchIn(raw) || refundCash.containsMatchIn(raw)
        if (returned || refundStatus.containsMatchIn(raw) || refundField && (income.containsMatchIn(raw) || "交易成功" in raw)) {
            return refundResult(source, raw, lines, returned, full)
        }
        if (refundField) return blocked
        if (transferOnly(pkg) && outgoingPage(raw)) {
            // 独立的“红包已领取”卡片不能扭转转账方向，另有金额仍会被拒绝。
            val detail = lines.filterNot { packetLabel.matches(it) }
            val payment = outgoing(source, detail.joinToString("\n"), detail)
            if (payment != null) return Result(payment.withTransferPurpose(full))
            return if (notOut.containsMatchIn(raw) || money.containsMatchIn(raw) || lines.any { bare.matches(it) })
                blocked else incomplete
        }
        if ("红包" in raw && source in setOf("微信", "支付宝", "截图导入")) {
            val receipt = packetReceipt(source, raw, lines)
            if (receipt != null) return Result(receipt)
            // 不允许未能确认方向的红包再走通用“已到账/已收款”路径。
            if (income.containsMatchIn(raw) && !packetIncome.containsMatchIn(raw)) return blocked
        }
        val inbound = TransactionRules.inbound.containsMatchIn(raw)
        if (notOut.containsMatchIn(if (inbound) raw.replace(incomingParty, "") else raw)) return blocked
        if (transferOnly(pkg) && "已收款" in lines &&
            !inbound && lines.none { plusValue.matches(it) }) return blocked
        if ("转账" in raw && TransactionRules.packetPending.containsMatchIn(raw)) return blocked

        // 商品名和备注中可能引用“支付成功”“收款成功”。这些文字不证明成交。
        fun stateLine(i: Int): Boolean = !descriptive.containsMatchIn(lines[i]) &&
            !descriptionLabel.matches(lines.getOrNull(i - 1).orEmpty())
        val completed = completedWithAmount(raw)
        val groups = lines.indices.filter { stateLine(it) && group.containsMatchIn(lines[it]) }
        val states = lines.indices.filter { i ->
            val line = lines[i]
            stateLine(i) && !TransactionRules.promotion(line) && (expense.containsMatchIn(line) || income.containsMatchIn(line) ||
                completed && dealComplete.matches(line))
        }
        // 同一标题可能由父、子节点重复上报，也可能紧跟“您已成功支付…”的单笔摘要。
        if (groups.size > 1 || states.size > 2) return blocked
        if (states.size == 2) {
            val title = lines[states.first()]
            val next = lines[states.last()]
            val purchaseSummary = states.last() == states.first() + 1 && title in setOf("支付成功", "付款成功") &&
                (next == title || paidSummary.containsMatchIn(next))
            val receiptSummary = states.last() - states.first() <= 4 && income.containsMatchIn(title) &&
                ("已存入" in next || next == "已到账") && title != next && !expense.containsMatchIn(next)
            if (!purchaseSummary && !receiptSummary) return blocked
        }
        val recharge = if (states.isEmpty() && groups.isEmpty() && paid.containsMatchIn(raw) && rechargeGoods.containsMatchIn(full))
            lines.indices.singleOrNull { rechargeStatus.matches(lines[it]) } else null
        val index = states.firstOrNull() ?: groups.firstOrNull() ?: recharge ?: return incomplete
        val status = lines[index]
        val posting = income.find(status)?.value
        val posted = posting == "已入账" || posting == "入账成功"
        val received = !posted && income.containsMatchIn(status)
        if (received && (groups.isNotEmpty() || expense.containsMatchIn(status))) return blocked
        if (expense.findAll(status).drop(1).any() || income.findAll(status).drop(1).any() &&
            !("已存入" in status || "已到账" in status)) return blocked

        val candidates = findAmounts(originalLines, index, states.isEmpty(), detailPage.containsMatchIn(raw)) ?: return blocked
        val rank = candidates.maxOfOrNull { it.priority }
        if (rank == null) {
            // 只读到了优惠、余额等金额时，重试漏掉标签也不能把它当作实付。
            return if (promo.containsMatchIn(raw) && (money.containsMatchIn(raw) || lines.any { bare.matches(it) }))
                blocked else incomplete
        }
        val amount = candidates.filter { it.priority == rank }.map { it.value }.distinct().singleOrNull() ?: return blocked
        val signs = candidates.mapNotNull { it.sign }.distinct()
        // 普通标签不足以消除主金额冲突。只有明确的实付、实收等字段才能压过无符号的标价。
        if (recharge != null && rank < 4) return blocked
        if (signs.size > 1 || (signs.isNotEmpty() || rank < 4) && candidates.any { it.value != amount }) return blocked
        val sign = signs.singleOrNull()
        val inboundRole = sign == '+' || TransactionRules.revenue.containsMatchIn(raw)
        val credit = inboundRole || incomingLabel.containsMatchIn(raw)
        val debit = sign == '-' || completed && paid.containsMatchIn(raw) || TransactionRules.spending.containsMatchIn(raw) || TransactionRules.outbound.containsMatchIn(raw) ||
            posted && TransactionRules.debitPosting.containsMatchIn(raw)
        val transfer = "转账" in status || TransactionRules.transfer.containsMatchIn(full)
        // “到账金额”也会出现在付款人的转账结果页。仅凭这一字段不能翻转方向。
        if ("转账成功" in status && credit && !inboundRole) return blocked
        if (posted && !credit && !debit) return blocked
        val type = if (received || credit && (posted || neutralStatus.containsMatchIn(status))) 1 else 0
        if (type == 0 && credit || type == 1 && debit) return blocked
        if (type == 1) {
            // 微信待确认的转账通知可以先展示金额，收下后才有存入、到账或明确正号。
            if (transferOnly(pkg) && "收到" in raw && "转账" in raw && !inboundRole &&
                "已到账" !in raw && "已存入" !in raw && "已收款" !in raw && "收款成功" !in raw) return blocked
            val (category, basis) = TransactionRules.incomeCategory(full)
            val description = if (category == "转账") "${source}转账" else "$source $basis"
            return Result(PaymentInfo(amount, 1, category, "$description ¥${fmtAmount(amount)}", source,
                basis != "到账", basis = basis))
        }
        if (transfer) return Result(PaymentInfo(amount, 0, "转账", "${source}转账 ¥${fmtAmount(amount)}", source, true,
            basis = "转账").withTransferPurpose(full))
        if ("红包" in full && (TransactionRules.sentPacket.containsMatchIn(raw) || TransactionRules.packetTitle.containsMatchIn(full))) {
            if (TransactionRules.packetConflict.containsMatchIn(full)) return blocked
            return Result(PaymentInfo(amount, 0, "人情", "$source 红包 ¥${fmtAmount(amount)}", source, true,
                basis = "发红包"))
        }
        return Result(purchase(full, source, amount, groups.isNotEmpty()))
    }

    // 原订单金额、退款标价、优惠券退回和实际退给用户的钱可能都不相同。
    // 只在确认退款结束后提取本次实退。转账和红包退回还要有退给本人的证据。
    private val priorCash = Regex("""^(?:历史|累计|之前|上次|上笔|前次|此前|已退总|商品实付|原支付|原实付|原付款|原交易|原消费)(?:实际)?(?:退款|退还|退回|支付|实付)?(?:金额|总额|合计)""")
    private val refundOriginal = Regex("""(?:原(?:订单|支付|付款|交易|转账|实付)|订单总额|订单金额|商品总价|实付|实际支付|支付金额|付款金额|消费金额|已支付金额|累计退款|已退总额)""")
    private val voucherRefund = Regex("""(?:优惠券?|代金券|红包抵扣|抵用券|积分|立减|补贴)(?:已)?(?:退款|退回|退还|金额)|(?:退回|退还|退款)(?:优惠券?|代金券|抵用券|积分)""")
    private val refundPending = Regex("""待(?:对方|商家|卖家|买家)?确认|待收款|确认收款|退款申请(?!时间)|申请退款(?!时间)|退款进度查询|退回中|将(?:会)?(?:原路)?退(?:回|还)|未领取的红包""")
    private val originalStatus = Regex("""已(?:全额|部分)(?:退款|退费)""")
    private fun refundResult(source: String, raw: String, lines: List<String>, returned: Boolean, full: String): Result {
        if (group.containsMatchIn(raw) || refundPending.containsMatchIn(raw) || pendingOut.containsMatchIn(raw) ||
            TransactionRules.spending.containsMatchIn(raw) || TransactionRules.outbound.containsMatchIn(raw)) return blocked
        if (returned && !TransactionRules.returnToMe.containsMatchIn(raw) &&
            !refundStatus.containsMatchIn(raw) && lines.none { plusValue.matches(it) }) return blocked
        if (originalStatus.containsMatchIn(raw) && !refundLabel.containsMatchIn(raw) && !netIn.containsMatchIn(raw) &&
            !refundCash.containsMatchIn(raw) && lines.none { plusValue.matches(it) }) return blocked
        val states = lines.indices.filter { i ->
            val line = lines[i]
            !voucherRefund.containsMatchIn(line) && (refundStatus.containsMatchIn(line) ||
                returned && TransactionRules.socialReturn.containsMatchIn(line))
        }
        if (states.size > 1 && states.drop(1).any { "退回" !in lines[it] && "退还" !in lines[it] }) return blocked
        val index = states.firstOrNull() ?: lines.indexOfFirst { income.containsMatchIn(it) || "交易成功" in it }
        if (index < 0) return blocked
        if (lines.any { line ->
            expense.containsMatchIn(line) && "交易成功" !in line && !refundOriginal.containsMatchIn(line) ||
                (TransactionRules.receipt.containsMatchIn(line) && "到账" !in line && "入账" !in line && "已存入" !in line)
        }) return blocked
        val amounts = findAmounts(lines, index, false, true, refund = true) ?: return blocked
        val best = amounts.maxOfOrNull { it.priority } ?: return if (money.containsMatchIn(raw)) blocked else incomplete
        val value = amounts.filter { it.priority == best }.map { it.value }.distinct().singleOrNull() ?: return blocked
        if (amounts.any { it.sign == '-' || it.sign == '+' && it.value != value ||
                it.priority >= 4 && it.value < value }) return blocked
        if (voucherRefund.containsMatchIn(raw) && best < 5) return blocked
        val merchant = if (returned || "转账" in raw) null else MerchantClassifier.extract(full)
        return Result(PaymentInfo(value, 1, "退款", "${merchant ?: source} 退款 ¥${fmtAmount(value)}", source,
            true, merchant, "退款"))
    }

    private fun purchase(raw: String, source: String, amount: Double, group: Boolean): PaymentInfo {
        val result = MerchantClassifier.infer(raw, source, group)
        return PaymentInfo(amount, 0, result.category, "${result.merchant ?: source} ¥${fmtAmount(amount)}",
            source, result.guessed, result.merchant, result.basis)
    }

    // 仅用于补全已经确认的交易或用户主动核对的草稿，不能作为成交依据。
    internal fun suggestPurchase(text: String, source: String, amount: Double): PaymentInfo {
        val raw = summary(normalize(text))
        return purchase(raw, source, amount, group.containsMatchIn(raw))
    }

    /** 用户主动选图核对时的草稿，无写库入口。未确认金额时也区分退款、收款和转出。 */
    internal fun receiptDraft(text: String, amount: Double, conflict: Boolean = false): PaymentInfo {
        val source = "截图导入"
        val unknown = PaymentInfo(amount, 0, "其他", "", source, false, basis = "未知")
        if (conflict) return unknown
        val full = summary(normalize(text))
        if (rejected(full)) return unknown
        val raw = statusLines(full.lines()).joinToString("\n")
        val debit = TransactionRules.spending.containsMatchIn(raw) || minusValue.containsMatchIn(raw)
        val credit = TransactionRules.revenue.containsMatchIn(raw) || raw.lines().any { plusValue.matches(it) }
        val received = income.containsMatchIn(raw) || credit
        if (received && (debit || expense.containsMatchIn(raw) && !neutralStatus.containsMatchIn(raw))) return unknown
        if (received || isReturn(raw)) {
            val (category, basis) = when {
                refundStatus.containsMatchIn(raw) || isReturn(raw) -> "退款" to "退款"
                "红包" in raw && !TransactionRules.packetPending.containsMatchIn(raw) -> "红包" to "收红包"
                else -> TransactionRules.incomeCategory(full)
            }
            return PaymentInfo(amount, 1, category, "", source, basis != "到账", basis = basis)
        }
        if (notOut.containsMatchIn(raw) || TransactionRules.packetPending.containsMatchIn(raw)) return unknown
        if (outgoingPage(raw) || TransactionRules.transfer.containsMatchIn(full) || "转账成功" in raw)
            return PaymentInfo(amount, 0, "转账", "", source, true, basis = "转账").withTransferPurpose(full)
        if (TransactionRules.sentPacket.containsMatchIn(raw))
            return PaymentInfo(amount, 0, "人情", "", source, true, basis = "发红包")
        val info = purchase(full, source, amount, group.containsMatchIn(raw))
        return info.copy(note = info.merchant.orEmpty())
    }

    private data class Amount(val priority: Int, val value: Double, val sign: Char?)
    private val amountPrefix = Regex("""^[：:]?\s*[+−¥￥\d-]""")
    private val fundingPart = Regex("""^(?:银行卡|储蓄卡|借记卡|信用卡|花呗|白条|(?:账户)?余额|零钱通?)(?:支付|付款|扣款)(?:金额|部分)?(?:[：:￥¥\d ]|$)""")
    private val amountUnit = Regex("""^[：:\s]*(?:[（(](?:人民币|元|含运费)[）)])?[：:\s]*""")
    private val amountTail = Regex("""含运费|已优惠|共优惠|优惠|已省|共省|立减|原价|节省|补贴|减免|返现|红包抵扣|手续费|服务费|账户余额|可用余额|可用额度|已减|已节省""")
    private val descriptive = Regex("""^(?:商品(?:说明|名称|信息|详情|描述|标题|[：:])|项目名称|服务名称|商户(?:全称|名称|简称)|店铺名称|(?:交易|订单|付款|转账|收款|支付)?备注|(?:转账|汇款)(?:说明|用途|附言|事由)|原支付金额|原交易金额|原订单金额|原付款金额|附言|备注信息)""")
    private val descriptionLabel = Regex("""^(?:商品(?:说明|名称|信息|详情|描述|标题)?|项目名称|服务名称|(?:交易|订单|付款|转账|收款|支付)?备注|(?:转账|汇款)(?:说明|用途|附言|事由))[：:]?$""")
    private val shopField = Regex("""^(商户名称|商家名称|店铺名称|门店名称|收款商户)[：:]?\s*(.*)$""")
    // 价格区间、数量级、订阅标价与券面值和本笔实付不是同一个概念。
    private val priceOrCoupon = Regex(
        """(?:[¥￥]?\s*$NUM\s*元?\s*(?:万|亿|千|角|分(?:钱|钟)?|起|以上|以下|左右|[%％‰?？*＊·□口〇×◯]|[/／](?:月|年|季|天|日|周|次|人|期|笔|件|小时)|优惠券|代金券|抵用券|满减券|现金券))|""" +
            // 拒绝范围、缺位和错误分组，不能把“1 2.34元”截成 2.34 或把“¥1.2O”截成 1.2。
            """(?:[¥￥]\s*$NUM\s*元?\s*[-—–−~～至到]\s*[¥￥]?\s*\d|$NUM\s*[-—–−~～至到]\s*[¥￥]?\s*$NUM\s*元)|""" +
            """(?:[¥￥]\s*[+−-]?\s*$NUM[ \t]+\d|\d[ \t]+$NUM\s*元)|""" +
            """(?:每满|满|最高|最低)\s*[¥￥]?\s*$NUM\s*元?(?:可用|可减|减|立减|返|送|赠|享|起)"""
    )
    private val amountSign = Regex("""(?<!\d)([+−-])\s*[¥￥]?\s*\d""")
    private fun followsLabel(prev: String, line: String) =
        label.containsMatchIn(prev) && prev.none { it.isDigit() } && amountPrefix.containsMatchIn(line)

    // 交易详情的带符号金额、支付页主金额和标注实付的字段走同一套冲突检查。
    // null 表示发现矛盾或无效实付，空集合表示缺少金额，还可以补读窗口。
    private fun findAmounts(lines: List<String>, index: Int, groupOnly: Boolean, detail: Boolean,
                            refund: Boolean = false): List<Amount>? {
        val candidates = mutableListOf<Amount>()
        var excludedValue = false
        // 组合支付时，一张卡的扣款只是分项，不能充当整单金额。
        val splitTender = !refund && (lines.any { it == "组合支付" } || lines.count { fundingPart.containsMatchIn(it) } > 1)
        val shopFields = mutableMapOf<String, String>()
        var severalShops = false
        for ((i, line) in lines.withIndex()) {
            val prev = lines.getOrNull(i - 1).orEmpty()
            shopField.matchEntire(line)?.let {
                val (field, inline) = it.destructured
                val shop = inline.ifEmpty { lines.getOrNull(i + 1).orEmpty() }
                // 同一笔消费可以同时列出公司名和实际门店，只比较同一字段。
                val previous = shopFields.put(field, shop)
                if (!previous.isNullOrBlank() && shop.isNotBlank() && previous != shop) severalShops = true
            }
            // 商品面值、备注或原单信息中的“100 元”不能充当本次消费金额。
            if (descriptionLabel.matches(prev) && !label.containsMatchIn(line)) {
                if (money.containsMatchIn(line) || bare.matches(line)) excludedValue = true
                continue
            }
            if (freeTextField.containsMatchIn(line) || freeTextField.matches(prev)) continue
            if (descriptive.containsMatchIn(line) && !paid.containsMatchIn(line) && !refundCash.containsMatchIn(line)) continue
            if (descriptive.containsMatchIn(prev) && prev.none(Char::isDigit) &&
                prev.endsWith("金额") && amountPrefix.containsMatchIn(line)) continue
            val tag = if (refund) refundCash.find(line) ?: netIn.find(line) ?: refundLabel.find(line) ?: incomingLabel.find(line)
                      else label.find(line)
            if (refund) {
                if (priorCash.containsMatchIn(line) || voucherRefund.containsMatchIn(line) ||
                    tag == null && refundOriginal.containsMatchIn(line)) continue
                if (tag == null && prev.none(Char::isDigit) &&
                    (priorCash.containsMatchIn(prev) || voucherRefund.containsMatchIn(prev) || refundOriginal.containsMatchIn(prev))) continue
            }
            val separate = followsLabel(prev, line)
            val labelled = tag != null || separate
            val field = if (tag != null) line else prev
            val net = labelled && (netIn.containsMatchIn(field) || refund && refundCash.containsMatchIn(field))
            val actual = net || !refund && labelled && paid.containsMatchIn(field)
            if ((groupOnly || splitTender) && !actual) continue
            val signedDetail = detail && (minusValue.containsMatchIn(line) || plusValue.matches(line))
            if (!labelled && !signedDetail && i - index !in -4..5) continue
            if (!labelled && promo.containsMatchIn(prev) && prev.none { it.isDigit() }) continue

            var value = if (tag == null) line else line.substring(tag.range.last + 1)
            value = value.replace(expense, "").replace(income, "").trim().replaceFirst(amountUnit, "")
            if (refund) value = value.replace(TransactionRules.socialReturn, "").trim().replaceFirst(amountUnit, "")
            if (value.isEmpty()) {
                if (actual && i != lines.lastIndex && !amountPrefix.containsMatchIn(lines[i + 1])) return null
                continue
            }
            // “实付 ¥12（已优惠 ¥2）”和“支付成功 ¥12，立减 ¥2”只保留前一笔金额。
            if (priceOrCoupon.containsMatchIn(value)) {
                if (actual) return null
                excludedValue = true
                continue
            }
            value = value.substringBeforePromo()
            if (!labelled && promo.containsMatchIn(value)) continue
            val matches = money.findAll(value).take(2).toList()
            if (matches.size > 1) return null
            val token = when {
                matches.size == 1 -> matches[0].groupValues.drop(1).first { it.isNotEmpty() }
                labelled -> labelledNumber.matchEntire(value)?.groupValues?.get(1)
                signedDetail || kotlin.math.abs(i - index) <= 3 -> bare.matchEntire(value)?.groupValues?.get(1)
                else -> null
            }
            val amount = token?.replace(",", "")?.toDoubleOrNull()
            if (amount == null) {
                if (actual) return null
                continue
            }
            if (amount <= 0 || amount >= 1000000) return null
            val sign = amountSign.find(value)?.groupValues?.get(1)?.single()?.let { if (it == '+') '+' else '-' }
            val rank = when {
                net -> 5
                actual || labelled && ("扣款金额" in field || refund && refundLabel.containsMatchIn(field)) -> 4
                labelled || signedDetail -> 3
                matches.isNotEmpty() -> 2
                else -> 1
            }
            candidates.add(Amount(rank, amount, sign))
        }
        // 合单总价可单独识别。仅有多家店的各自金额时，即便同额也不能只记一笔。
        if (excludedValue && candidates.isEmpty() ||
            severalShops && candidates.size > 1 && candidates.none { it.priority >= 4 }) return null
        return candidates
    }

    private fun String.substringBeforePromo(): String {
        val tail = amountTail.find(this) ?: return trim()
        return substring(0, tail.range.first).trimEnd(' ', '（', '(', '，', ',')
    }

    fun extractMerchant(raw: String): String? = MerchantClassifier.extract(summary(normalize(raw)))

    private fun fmtAmount(v: Double): String =
        java.math.BigDecimal.valueOf(v).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()

}

