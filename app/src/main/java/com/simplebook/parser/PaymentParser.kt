package com.simplebook.parser

/** 解析出的支付信息 */
data class PaymentInfo(
    val amount: Double,
    val type: Int,      // 0=支出 1=收入
    val category: String,
    val note: String,
    val source: String, // 微信 / 支付宝 / 云闪付 ...
    val guessed: Boolean // 分类是否由关键词识别得出（false=无法识别，支出默认为餐饮）
)

object PaymentParser {
    /** 商铺名提取规则 */
    private val merchantLeadRegex = Regex("(?:付款给|收款方|收款商户|商家名称|商户简称|收款人|付款对象|收单机构)\\s*[:：]?\\s*(.+)")
    private val merchantSuffixRegex = Regex(".*(?:店|超市|便利店|商行|百货|广场|公司|餐厅|饭店|酒店|餐馆|小吃|茶饮|咖啡|水果|药房|药店|母婴|服饰|数码|加油站|服务站|门诊|医院|学校|食堂|营业部|支行|商城|旗舰店|专卖店)$")
    private val badMerchantRegex = Regex("支付|成功|收款|付款|金额|订单|时间|微信|支付宝|扫一扫|收付款|详情|完成|返回|关闭|优惠|红包|账单")

    /** 商户关键词 → 分类（命中即自动归类，按顺序优先匹配） */
    private val categoryKeywords = listOf(
        // 转账

        // 餐饮
        "美团" to "餐饮", "饿了么" to "餐饮", "肯德基" to "餐饮", "麦当劳" to "餐饮",
        "瑞幸" to "餐饮", "星巴克" to "餐饮", "喜茶" to "餐饮", "奈雪" to "餐饮",
        "蜜雪冰城" to "餐饮", "茶百道" to "餐饮", "古茗" to "餐饮", "霸王茶姬" to "餐饮",
        "沪上阿姨" to "餐饮", "库迪" to "餐饮", "汉堡王" to "餐饮", "华莱士" to "餐饮",
        "德克士" to "餐饮", "必胜客" to "餐饮", "沙县小吃" to "餐饮", "兰州拉面" to "餐饮",
        "烧烤" to "餐饮", "咖啡" to "餐饮", "奶茶" to "餐饮", "饭店" to "餐饮",
        "食堂" to "餐饮", "烘焙" to "餐饮", "蛋糕" to "餐饮", "麻辣烫" to "餐饮",
        "面馆" to "餐饮", "早餐" to "餐饮", "夜宵" to "餐饮", "外卖" to "餐饮",
        "餐厅" to "餐饮", "火锅" to "餐饮", "餐饮" to "餐饮",
        // 交通
        "滴滴" to "交通", "打车" to "交通", "地铁" to "交通", "公交" to "交通",
        "高铁" to "交通", "12306" to "交通", "机票" to "交通", "航空" to "交通",
        "火车票" to "交通", "加油" to "交通", "加油站" to "交通", "中石化" to "交通",
        "中石油" to "交通", "停车" to "交通", "高速" to "交通",
        "哈啰" to "交通", "青桔" to "交通", "高德" to "交通", "曹操出行" to "交通",
        "携程" to "交通", "去哪儿" to "交通", "同程" to "交通", "顺风车" to "交通",
        "网约车" to "交通", "单车" to "交通", "骑行" to "交通",
        // 购物
        "淘宝" to "购物", "天猫" to "购物", "京东" to "购物", "拼多多" to "购物",
        "唯品会" to "购物", "超市" to "购物", "便利店" to "购物", "商城" to "购物",
        "苏宁" to "购物", "国美" to "购物", "永辉" to "购物", "大润发" to "购物",
        "盒马" to "购物", "山姆" to "购物", "名创优品" to "购物", "小米商城" to "购物",
        "华为商城" to "购物", "屈臣氏" to "购物", "沃尔玛" to "购物", "家乐福" to "购物",
        "罗森" to "购物", "便利蜂" to "购物", "美宜佳" to "购物", "7-11" to "购物",
        "Apple Store" to "购物", "苹果商店" to "购物",
        // 娱乐
        "腾讯视频" to "娱乐", "爱奇艺" to "娱乐", "优酷" to "娱乐", "哔哩哔哩" to "娱乐",
        "网易云" to "娱乐", "QQ音乐" to "娱乐", "王者荣耀" to "娱乐", "原神" to "娱乐",
        "腾讯游戏" to "娱乐", "网易游戏" to "娱乐", "电影" to "娱乐", "游戏" to "娱乐",
        "KTV" to "娱乐", "剧本杀" to "娱乐", "健身" to "娱乐", "健身房" to "娱乐",
        "猫眼" to "娱乐", "淘票票" to "娱乐", "大麦" to "娱乐",
        // 通讯
        "中国移动" to "通讯", "中国联通" to "通讯", "中国电信" to "通讯",
        "话费" to "通讯", "流量" to "通讯", "宽带" to "通讯", "充值" to "通讯",
        // 居住
        "水费" to "居住", "电费" to "居住", "燃气" to "居住", "房租" to "居住",
        "物业" to "居住", "供暖" to "居住", "保洁" to "居住", "家政" to "居住",
        // 医疗
        "医院" to "医疗", "药店" to "医疗", "药房" to "医疗", "诊所" to "医疗",
        "门诊" to "医疗", "体检" to "医疗",
        // 教育
        "学费" to "教育", "书店" to "教育", "课程" to "教育", "作业帮" to "教育",
        "猿辅导" to "教育", "慕课" to "教育", "考研" to "教育", "培训" to "教育",
        "驾校" to "教育"
    )

    private val shops = mapOf("com.xunmeng.pinduoduo" to "拼多多", "com.taobao.taobao" to "淘宝",
        "com.jingdong.app.mall" to "京东", "com.sankuai.meituan" to "美团", "com.taobao.idlefish" to "闲鱼")
    private val wallets = mapOf("com.tencent.mm" to "微信", "com.eg.android.AlipayGphone" to "支付宝",
        "com.unionpay" to "云闪付")
    val sources = shops + wallets
    fun sameChannel(a: String, b: String) = a == b ||
        (a in wallets.values && b in shops.values) || (a in shops.values && b in wallets.values)

    private val expense = Regex("支付成功|付款成功|支付完成|付款完成|交易成功|扣款成功|转账成功|已转账|^(?:订单)?已(?:付款|支付)(?=$|[:：¥￥0-9])")
    private val income = Regex("收款成功|已收钱|已到账|退款成功|退款到账|已收款|已存入|存入成功")
    private val group = Regex("拼单成功|拼团成功|成团成功|已成团")
    private val reject = Regex("聊天记录|按住说话|发送消息|通讯录|支付密码|输入密码|验证码|付款码|支付失败|付款失败|扣款失败|交易关闭|订单关闭|已取消|拼单失败|拼团失败|(?:待|未|去|立即|确认|等待)(?:支付|付款|扣款)|未(?:拼单|成团|拼团|交易|退款|转账|收款)|支付中|支付处理中|退款中|退款处理中|(?:支付|付款|拼单|拼团|成团)成功后|是否(?:支付|付款|拼单|拼团)成功|先用后付|货到付款|0元下单|未完成支付")
    private val promo = Regex("优惠|立减|已省|共省|原价|奖励|返现|抵扣|积分|运费|红包抵|可领|红包已领取|红包奖励|赚取|返券|可得|补贴|节省|折扣|满减|手续费|余额|券后|拼单价|单买价|商品总价")
    private val paid = Regex("实付(?:款|金额)?|实际(?:付款|支付)(?:金额)?|已支付金额")
    private val label = Regex("${paid.pattern}|支付金额|付款金额|到账金额|退款金额|转账金额|收款金额")
    private const val NUM = """(?:\d{1,3}(?:,\d{3})+|\d+)(?:\.\d{1,2})?"""
    private val money = Regex("""[¥￥]\s*[+−-]?\s*($NUM)(?![\d.,])|(?<![\d.,])($NUM)\s*元""")
    private val bare = Regex("""[+−-]?((?:\d{1,3}(?:,\d{3})+|\d+)\.\d{2})""")
    // 交易详情页常把支出直接显示为一行 -600.00，没有货币符号或“实付”标签。
    // 只接受带两位小数的负数，避免把交易单号、日期等长数字当成金额。
    private val signedAmount = Regex("""[-−]\s*((?:\d{1,3}(?:,\d{3})+|\d+)\.\d{2})(?![\d.])""")
    private val detailPage = Regex("交易详情|交易明细")
    private val offers = Regex("""\n\s*(?:猜你喜欢|你可能还喜欢|为你推荐|为您推荐|相关推荐|更多好货|继续逛逛|热门推荐|大家还在买|看了又看|相似商品推荐|好货推荐)""")

    // 部分设备把顶部昵称和状态读成乱码。下方提示只有付款方能看到。
    // 至少两个独立标记才可恢复“待对方确认收款”，不根据金额猜交易状态。
    private fun recognizeTransferNotice(raw: String): String {
        val compact = raw.replace(Regex("""\s+"""), "")
        val remind = "提醒对方收款" in compact
        val timeout = Regex("""对方未(?:确认)?收款.{0,14}退(?:还|回)给(?:你|您)""").containsMatchIn(compact)
        val timestamp = Regex("""转[账帐]时间""").containsMatchIn(compact)
        if (!(remind && (timeout || timestamp) || timeout && timestamp)) return raw
        val notice = Regex("""对方未(?:确认)?收款(?=[\s\S]{0,20}退(?:还|回))""")
        val clean = raw.replace(notice, "对方待收取")
        if (pendingOut.containsMatchIn(clean) || namedRecipient.containsMatchIn(clean)) return clean
        return clean.replaceFirst(Regex("""提醒\s*对方\s*收款|对方待收取|转[账帐]时间"""), "待对方确认收款")
    }

    private val unsafe = Regex("密码|验证码|验证身份|登录|刷脸|指纹|人脸识别|安全验证|聊天记录|按住说话|发送消息|通讯录|支付中|待付款|确认付款|确认支付|扫码付款|付款码|收款码|银行卡号")
    // 钱包已获用户授权时，文字解析失败即可转向图片，不要求节点数量或支付关键词。
    fun needsWalletImage(pkg: String, rows: List<String>, className: String): Boolean {
        if (pkg != "com.tencent.mm" && pkg != "com.eg.android.AlipayGphone") return false
        if (Regex("Password|Passwd|VerifyCode|ChattingUI|LoginUI", RegexOption.IGNORE_CASE).containsMatchIn(className)) return false
        return !unsafe.containsMatchIn(rows.joinToString("\n"))
    }

    // 只给出匹配到的规则标记，不输出原文、客户身份、金额和时间。
    fun diagnostics(pkg: String, text: String): String {
        val raw = normalize(text)
        return listOfNotNull(
            if (pkg == "com.tencent.mm") "wx" else if (pkg == "com.eg.android.AlipayGphone") "ali" else "other",
            if (raw.isBlank()) "empty" else null,
            if (reject.containsMatchIn(raw)) "excluded" else null,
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

    // 将支付宝的支付结果同下方领券、红包、余额宝等推荐区域分开。
    private fun walletSummary(text: String): String {
        val lines = text.lines()
        val anchor = lines.indexOfFirst { expense.containsMatchIn(it) }
        if (anchor < 0) return text
        val tail = lines.indices.firstOrNull { i -> i > anchor &&
            Regex("""^(?:更多优惠|支付有优惠|支付后有礼|支付有礼|领券中心|为你精选|猜你喜欢|赚积分|领取奖励|支付成功后可|你可能感兴趣|商家推荐|再来一单|查看订单详情$|返回商家$)""").containsMatchIn(lines[i])
        } ?: lines.size
        val head = lines.take(tail)
        // 多笔交易即使被推荐区隔开也不能误合并。
        if (lines.drop(tail+1).any { expense.containsMatchIn(it) || income.containsMatchIn(it) && !promo.containsMatchIn(it) }) return text
        return head.joinToString("\n")
    }

    private fun normalize(text: String) = text.take(8000)
        .replace(Regex("[\\u200B-\\u200D\\uFEFF]"), "").replace('\r','\n')
        .replace('，',',').replace('．','.').replace('＋','+')
        // ML Kit 会把小数点读作逗号。只改独立的两位小数，保留 1,234.56 等千分位。
        .replace(Regex("""(?<![\d.,])(\d{1,6})[ \t]*,[ \t]*(\d{2})(?![\d.,])"""), "$1.$2")
        .replace(Regex("""(?<=\d)[ \t]*[·•。∙⋅][ \t]*(?=\d{2}(?!\d))"""), ".")
        .replace(Regex("""(?m)^\s*[Y￥¥羊]\s*(?=\d{1,6}\.\d{2}(?!\d))"""), "¥")
        .replace(Regex("""(?m)^([¥￥]?\d{1,6})\s*[.,]\s*(\d)\s+(\d)(?=元?\s*$)"""), "$1.$2$3")
        .replace(Regex("""(\d)\s*\.\s*(\d{1,2})"""), "$1.$2")
        .replace(Regex("""([¥￥])\s*([+−-]?)\s*(\d)"""), "$1$2$3")
        .replace(Regex("""(\d)\s+元"""), "$1元")
        .replace(Regex("""([一-龥])[ \t]+(?=[一-龥])"""), "$1")
        // 中文支付详情截图中的窄字体容易把“交易”识别成“交品”，
        // 把这些只出现在详情字段附近的近形字恢复，避免丢失页面类型和机构字段。
        .replace(Regex("交品(?=详情|单号|服务)"), "交易")
        .replace(Regex("收单[札扎礼]构"), "收单机构")
        .replace(Regex("""(支付|付款|交易|转账|收款|退款|拼单|拼团|成团|扣款)\s*\n\s*成功"""), "$1成功")
        // 部分手写字体会让 OCR 将“确”右侧的“角”重复输出。先修复词组，再判断转账方向。
        .replace(Regex("""确\s*(?:角|确)?\s*认\s*收\s*款"""), "确认收款")
        .replace(Regex("""(?m)^侍(?=对方确认收款)"""), "待")
        .let { recognizeTransferNotice(it) }
        // “24小时内未收款将原路退回”是提示，和“已退回”结果分开判断。
        .replace(Regex("""(?:24\s*(?:个)?小时内|若对方|如对方|逾期|超时)\s*(?:对方)?(?:仍)?未(?:确认)?收款(?=[^\n]{0,18}(?:退还|退回|返还))"""), "")
        .replace(Regex("""未(?:确认)?收款(?=[^。！？]{0,24}(?:退还|退回|返还|退至|退到))"""), "")
        .replace(Regex("""付\s*款\s*成\s*功"""), "付款成功")
        .replace(Regex("""交\s*易\s*成\s*功"""), "交易成功")
        .replace(Regex("""支\s*付\s*完\s*成"""), "支付完成")
        .replace(Regex("""付\s*款\s*完\s*成"""), "付款完成")
        .replace(Regex("""支\s*付\s*成\s*功"""), "支付成功")
        .replace(recipientSplit, "待$2确认收款")
        .replace(Regex("""(?m)^(等待|待)([^\n]{1,32})\n确认收款"""), "待$2确认收款")
        .replace(pendingPieces) { "待" + it.groupValues[1] + it.groupValues[2] + "收款" }
        .replace("转帐", "转账")
        .replace(Regex("""实\s*\n\s*付"""), "实付").split(offers, 2).first()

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
    private val personalPacket = Regex("""^(?:你|您|我)(?:已)?领取了.{0,32}红包|^(?:你|您)?(?:已)?收到.{0,24}红包|^红包已存入零钱""")
    private val packetDeposit = Regex("""^(?:金额)?已存入零钱(?:，|,|$)|^红包已存入零钱""")
    private val packetConflict = Regex("""转账|转帐|确认收款|提醒对方|对方已|领取了你的|领取了您的|你发出|你发送|发红包|已被领|已抢完|已领完|手慢了|退还|退回|已过期|已退|优惠|抵扣|返现|奖励|待领取|红包封面|领取记录|发消息|聊天记录|按住说话""")
    private val plusValue = Regex("""^(?:[¥￥]?\s*\+\s*[¥￥]?\s*)$NUM(?:元)?$""")
    private val minusValue = Regex("""(?m)^[¥￥]?\s*[-−]\s*[¥￥]?\s*\d""")

    private fun packetReceipt(source: String, raw: String, lines: List<String>): PaymentInfo? {
        if (packetConflict.containsMatchIn(raw) || minusValue.containsMatchIn(raw) ||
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
        return PaymentInfo(value, 1, "红包", "$source 红包 ¥${fmtAmount(value)}", source, true)
    }

    private fun outgoing(source: String, raw: String, lines: List<String>): PaymentInfo? {
        if (notOut.containsMatchIn(raw) || lines.count { namedRecipient.containsMatchIn(it) } > 1 || lines.any { income.containsMatchIn(it) || group.containsMatchIn(it) } ||
            Regex("""(?:^|\n)\s*[¥￥]?\s*\+|\+\s*[¥￥]""").containsMatchIn(raw)) return null
        val anchors = lines.indices.filter { pendingOut.containsMatchIn(lines[it]) || "确认收款" in lines[it] }
        if (anchors.isEmpty() || anchors.last() - anchors.first() > 4) return null
        if (Regex("""发消息|按住说话|聊天记录|发送给朋友|转账记录列表|微信号[:：]|申请转账|发起转账|收款码|已领取|已撤销|已退款|已退钱|已转入|已收钱|已超时""").containsMatchIn(raw)) return null
        val statuses = lines.filter { expense.containsMatchIn(it) }
        if (statuses.distinct().size > 1 || statuses.any { !Regex("转账|支付成功|付款成功").containsMatchIn(it) }) return null
        val amounts = mutableSetOf<Double>()
        for ((idx, line) in lines.withIndex()) {
            if (promo.containsMatchIn(line) || Regex("转账说明|转账备注|添加备注|服务费|到账时间|订单号|转账单号").containsMatchIn(line)) continue
            if (idx > 0 && Regex("^(手续费|服务费|余额|优惠|转账备注)[:：]?$").matches(lines[idx-1])) continue
            val part = line.replace(namedRecipient, "").replace(pendingOut, "").replace(expense, "").replace("转账金额", "")
                .trim(' ', ':', '：', ',', '，')
            val withCurrency = money.findAll(part).take(2).toList()
            if (withCurrency.size > 1) return null
            val candidate = withCurrency.singleOrNull()?.groupValues?.drop(1)?.first { it.isNotEmpty() }
                ?: bare.matchEntire(part)?.groupValues?.get(1) ?: continue
            if (anchors.none { kotlin.math.abs(idx - it) <= 6 }) return null
            val amount = candidate.replace(",", "").toDoubleOrNull() ?: return null
            if (amount <= 0.0 || amount >= 1000000.0) return null
            amounts.add(amount)
        }
        val amount = amounts.singleOrNull() ?: return null
        return PaymentInfo(amount, 0, "转账", "微信转账 ¥${fmtAmount(amount)}", source, true)
    }

    private fun pageText(pkg: String, text: String): String {
        val raw = normalize(text)
        if (pkg != "com.eg.android.AlipayGphone" && pkg != "screenshot") return raw
        if (Regex("密码|验证码|确认付款|确认支付|支付失败|付款失败|交易关闭|退款成功|退款中|未付款|未支付|待付款|待支付|聊天记录|发送消息|按住说话").containsMatchIn(raw)) return raw
        return walletSummary(raw)
            .replace(Regex("""付款码(?:支付|付款)成功"""), "付款成功")
            .replace(Regex("""(?m)^(?:支付方式|付款方式)[:：]?付款码支付$"""), "")
            .replace(Regex("""(?m)^人民币[ \t]*(?=\d)"""), "¥")
    }

    fun resultHint(pkg: String, text: String): Boolean {
        val raw = pageText(pkg, text)
        if (reject.containsMatchIn(raw)) return false
        if (transferOnly(pkg) && (outgoingPage(raw) || transferDetails.containsMatchIn(raw))) {
            return !notOut.containsMatchIn(raw)
        }
        if ("红包" in raw && raw.lines().any { personalPacket.containsMatchIn(it.trim()) }) return true
        return listOf(expense, income, group).any { it.containsMatchIn(raw) }
    }

    // 仅用于用户主动选图的核对界面，绝不作为自动入账依据。
    fun reviewAmounts(text: String): List<Double> = normalize(text).lines().flatMap { line ->
        val currency = money.findAll(line).map { it.groupValues.drop(1).first { v -> v.isNotEmpty() } }.toList()
        if (currency.isNotEmpty()) currency else listOfNotNull(bare.matchEntire(line.trim())?.groupValues?.get(1))
    }.mapNotNull { it.replace(",", "").toDoubleOrNull() }.filter { it > 0 && it < 1000000 }.distinct().take(8)

    fun parseScreen(pkg: String, windowText: String): PaymentInfo? {
        val source = sources[pkg] ?: if (pkg == "screenshot") "截图导入" else return null
        val raw = pageText(pkg, windowText)
        if (reject.containsMatchIn(raw)) return null
        val lines = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.size !in 1..100) return null
        if (transferOnly(pkg) && outgoingPage(raw)) {
            // 独立的“红包已领取”卡片不能扭转转账方向，另有金额仍会被拒绝。
            val detail = lines.filterNot { packetLabel.matches(it) }
            return outgoing(source, detail.joinToString("\n"), detail)
        }
        if (notOut.containsMatchIn(raw) && ("转账" in raw || "对方已收款" in raw) && !raw.contains("退款成功")) return null
        if ("红包" in raw && source in setOf("微信", "支付宝", "截图导入")) {
            val receipt = packetReceipt(source, raw, lines)
            if (receipt != null) return receipt
            // 不允许未能确认方向的红包再走通用“已到账/已收款”路径。
            if (income.containsMatchIn(raw) && !Regex("收款成功|退款成功|退款到账").containsMatchIn(raw)) return null
        }
        if (transferOnly(pkg) && lines.any { it == "已收款" } &&
            !Regex("收款金额|到账金额|已存入零钱").containsMatchIn(raw) && lines.none { plusValue.matches(it) }) return null

        // 白底“交易详情 / 支付成功 / -600.00”类截图没有“实付金额”字段。
        // 唯一带负号的金额可以确定为支出，返回正数金额供账本使用。
        val detailAmount = if (detailPage.containsMatchIn(raw) &&
            expense.containsMatchIn(raw) &&
            !Regex("收款成功|已收钱|已到账|退款成功|退款到账").containsMatchIn(raw)
        ) {
            lines.flatMap { line -> signedAmount.findAll(line).map { it.groupValues[1] } }
                .mapNotNull { it.replace(",", "").toDoubleOrNull() }
                .filter { it > 0.0 && it < 1000000.0 }
                .distinct().singleOrNull()
        } else null
        if (detailAmount != null) {
            val merchant = extractMerchant(raw)
            val cat = guessExpense(merchant ?: source + raw)
            return PaymentInfo(detailAmount, 0, cat.first,
                "${merchant ?: source} ¥${fmtAmount(detailAmount)}", source, cat.second)
        }

        val groups = lines.indices.filter { group.containsMatchIn(lines[it]) }
        val states = lines.indices.filter { i ->
            val line = lines[i]
            !Regex("优惠券|代金券|奖励|抵扣券|积分").containsMatchIn(line) &&
                (expense.containsMatchIn(line) || income.containsMatchIn(line))
        }
        // 同一个无障碍标题可能同时由父、子节点上报，只有相邻且完全相同的标题才合并。
        val repeatedLabel = states.size == 2 && states.last() == states.first() + 1 &&
            lines[states.first()] == lines[states.last()] && lines[states.first()] in setOf("支付成功", "付款成功")
        if ((states.size > 1 && !repeatedLabel) || groups.size > 1) return null
        val index = states.firstOrNull() ?: groups.firstOrNull() ?: return null
        val status = lines[index]
        val received = income.containsMatchIn(status)
        if (received && (groups.isNotEmpty() || expense.containsMatchIn(status))) return null
        val type = if (received || ("交易成功" in status && Regex("""到账金额|收款金额|退款金额|(?:^|\n)[¥￥]?\s*\+\s*[¥￥]?\d""").containsMatchIn(raw))) 1 else 0
        val amount = findAmount(lines, index, states.isEmpty()) ?: return null
        val merchant = extractMerchant(raw.replace(Regex("""(付款给|收款方|收款商户|商家名称|收款人|付款对象)[:：]?\s*\n\s*"""), "$1："))
        val cat = when {
            type == 1 -> guessIncome(raw)
            "转账" in status -> "转账" to true
            groups.isNotEmpty() || Regex("拼多多|多多支付|淘宝|京东|天猫|闲鱼").containsMatchIn(source + raw) -> "购物" to true
            else -> guessExpense(merchant ?: source + raw)
        }
        return PaymentInfo(amount, type, cat.first, "${merchant ?: source} ¥${fmtAmount(amount)}", source, cat.second)
    }

    private fun findAmount(lines: List<String>, index: Int, groupOnly: Boolean): Double? {
        val candidates = mutableListOf<Pair<Int,Double>>()
        for (i in maxOf(index - 8,0)..minOf(lines.lastIndex,index + 24)) {
            val line = lines[i]
            val prev = lines.getOrNull(i-1).orEmpty()
            val tag = label.find(line)
            val separate = label.containsMatchIn(prev) && prev.none { it.isDigit() } &&
                Regex("""^[:：]?\s*[+−¥￥\d-]""").containsMatchIn(line)
            val labelled = tag != null || separate
            val actual = labelled && paid.containsMatchIn(if (tag != null) line else prev)
            if (groupOnly && !actual) continue
            if (!labelled && (i-index !in -4..5 || promo.containsMatchIn(line) ||
                    (promo.containsMatchIn(prev) && prev.none { it.isDigit() }))) continue
            var value = if (tag == null) line else line.substring(tag.range.last+1)
            value = value.replace(expense,"").replace(income,"").trimStart(' ',':','：').trim()
            if (labelled) {
                if (value.isEmpty()) {
                    if (actual && !Regex("""^[:：]?\s*[+−¥￥\d-]""").containsMatchIn(lines.getOrNull(i+1).orEmpty())) return null
                    continue
                }
                value = value.split(Regex("[（(，, ]*(?:含运费|已优惠|共优惠|优惠|已省|共省|立减|原价|节省|补贴|减免|返现|红包抵扣)"), 2).first().trim()
            }
            val matches = money.findAll(value).take(2).toList()
            if (matches.size > 1) return null
            val token = when {
                matches.size == 1 -> matches[0].groupValues.drop(1).first { it.isNotEmpty() }
                labelled && Regex(NUM).matches(value) -> value
                kotlin.math.abs(i-index) <= 2 -> bare.matchEntire(value)?.groupValues?.get(1)
                else -> null
            }
            val amount = token?.replace(",","")?.toDoubleOrNull()
            if (amount == null || amount <= 0 || amount >= 1000000) {
                if (actual) return null
                continue
            }
            val rank = when { actual -> 4; labelled -> 3; matches.isNotEmpty() -> 2; else -> 1 }
            candidates.add(rank to amount)
        }
        val rank = candidates.maxOfOrNull { it.first } ?: return null
        return candidates.filter { it.first == rank }.map { it.second }.distinct().singleOrNull()
    }
    fun extractMerchant(raw: String): String? {
        val lines = raw.split('\n').map { it.trim() }.filter { it.isNotEmpty() && it.length <= 24 }
        // 1) 关键词引导行（付款给：XX便利店）
        for (line in lines) {
            val m = merchantLeadRegex.find(line) ?: continue
            val name = m.groupValues[1].trim().take(20)
            val institution = line.trimStart().startsWith("收单机构")
            if (name.isNotBlank() && (institution || !badMerchantRegex.containsMatchIn(name)) &&
                !Regex(".*\\d{4,}.*").containsMatchIn(name)
            ) {
                return name
            }
        }
        // OCR 常把“收单机构”与机构名称分成两行，向下一行取名称。
        val leadOnly = Regex("^(?:付款给|收款方|收款商户|商家名称|商户简称|收款人|付款对象|收单机构)\\s*[:：]?$")
        for (i in lines.indices) {
            if (!leadOnly.matches(lines[i])) continue
            val name = lines.getOrNull(i + 1)?.trim()?.take(20).orEmpty()
            val institution = lines[i].startsWith("收单机构")
            if (name.isNotBlank() && (institution || !badMerchantRegex.containsMatchIn(name)) &&
                !Regex(".*\\d{4,}.*").containsMatchIn(name)
            ) return name
        }
        // 2) 商铺后缀启发式
        for (line in lines) {
            if (line.length < 3) continue
            if (badMerchantRegex.containsMatchIn(line)) continue
            if (line.contains(':') || Regex(".*\\d{4,}.*").containsMatchIn(line)) continue
            if (merchantSuffixRegex.containsMatchIn(line)) return line.take(20)
        }
        return null
    }

    private fun fmtAmount(v: Double): String =
        java.math.BigDecimal.valueOf(v).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()

    private fun guessExpense(raw: String): Pair<String, Boolean> {
        for ((kw, cat) in categoryKeywords) {
            if (raw.contains(kw, ignoreCase = true)) return cat to true
        }
        return "餐饮" to false
    }

    private fun guessIncome(raw: String): Pair<String, Boolean> = when {
        raw.contains("工资") -> "工资" to true
        raw.contains("退款") -> "退款" to true
        raw.contains("转账") || raw.contains("转入") -> "转账" to true
        raw.contains("收款") || raw.contains("收钱") -> "转账" to true
        else -> "其他收入" to false
    }
}


