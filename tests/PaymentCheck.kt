import com.simplebook.parser.PaymentInfo
import com.simplebook.parser.PaymentParser as Parser
import com.simplebook.parser.PaymentReading
import com.simplebook.parser.ScreenLine
import com.simplebook.parser.needsDetails
import com.simplebook.parser.withDetailsFrom
import java.util.Calendar
import java.util.GregorianCalendar

fun main() {
    val wx = "com.tencent.mm"
    val pdd = "com.xunmeng.pinduoduo"
    var n = 0
    fun pay(text: String, amount: Double, category: String = "其他", type: Int = 0, pkg: String = wx): PaymentInfo {
        val x = checkNotNull(Parser.parseScreen(pkg, text)) { "case $n: no result for $pkg\n$text" }
        check(x.amount == amount && x.type == type && x.category == category &&
            x.source == (Parser.sources[pkg] ?: "截图导入") &&
            (type != 0 || x.guessed == (category != "其他"))) {
            "case $n: expected $amount / $type / $category for $pkg\n$text\n$x"
        }
        n++
        return x
    }
    fun purchase(text: String, amount: Double, category: String, merchant: String?, pkg: String = wx) {
        val info = pay(text, amount, category, pkg = pkg)
        val actual = info.merchant
        val name = actual?.replace('（', '(')?.replace('）', ')')
        check(name == merchant && (actual == null || actual in info.note)) {
            "expected merchant $merchant for $pkg\n$text\n$info"
        }
    }
    val ali = "com.eg.android.AlipayGphone"
    pay("付\n款\n成\n功\n￥12.50\n已优惠¥2\n返回商家\n¥30",12.5,pkg=ali)
    pay("支付成功\n¥0.01\n付款方式：付款码支付",0.01,pkg=ali)
    pay("支付宝\n付款成功\n人民币9.99\n支付有优惠\n红包已领取",9.99,pkg=ali)
    pay("支付成功\n实付金额￥13.80\n已省¥1.20",13.80,pkg=ali)
    pay("付款码付款成功\n¥2.03",2.03,pkg=ali)
    pay("支付成功\n支付成功\n¥0.01",0.01,pkg=ali)
    pay("支付成功\n¥\n0\n.01",0.01,pkg=ali)
    purchase("付款成功\n测试咖啡店\n¥12.50\n已优惠 ¥2.00\n返回商家", 12.5, "餐饮", "测试咖啡店", "screenshot")
    for(case in listOf("支付成功\n¥2.00\n支付成功\n¥1.00","待付款\n¥2.90","付款码\n¥0.01","支付成功\n¥0.01\n支付有优惠\n支付失败","支付成功\n¥1.00\n返回商家\n付款成功\n¥2.00")) {
        check(Parser.parseScreen(ali,case)==null) { case }
        n++
    }
    check(Parser.needsWalletImage(ali,emptyList(),""))
    check(Parser.needsWalletImage(ali,listOf("完成","支付宝","¥12.50"),""))
    check(Parser.needsWalletImage(wx,listOf("更多","详情"),"ui.RemittanceDetailUI"))
    check(!Parser.needsWalletImage(ali,listOf("验证码"),"PaySuccess"))
    check(!Parser.needsWalletImage(wx,listOf("按住说话"),"ui.RemittanceDetailUI"))
    check(!Parser.needsWalletImage(pdd,emptyList(),""))
    n+=6
    // 节点返回了任意文字、超过旧行数上限或只有金额时仍需识别窗口。
    for (pkg in listOf(wx,ali)) {
        for (rows in listOf(listOf("WebView","自绘内容"),listOf("¥0.01"), List(36) { "未识别控件$it" },listOf("商品说明","活动","付款成"))) {
            check(Parser.parseScreen(pkg,rows.joinToString("\n"))==null)
            check(Parser.needsWalletImage(pkg,rows,"android.view.View"))
            n+=2
        }
        for (row in listOf("支付密码","请输入验证码","正在验证身份","聊天记录","按住说话","确认支付","付款码")) {
            check(!Parser.needsWalletImage(pkg,listOf(row),""))
            n++
        }
        check(!Parser.needsWalletImage(pkg,emptyList(),"ui.PasswordActivity"))
        n++
    }
    for (pkg in listOf(wx,"screenshot")) {
        pay("模拟转贴\n¥0.01\n待对方确角认收款\n24小时内未收款，将原路退回\n正在识别模拟转则\n仅使用临时账本\n关闭",0.01,"转账",0,pkg)
        pay("待昵称确角认收款\n￥0.01",0.01,"转账",0,pkg)
        pay("待昵称确 角 认 收 款\n¥0.01",0.01,"转账",0,pkg)
        pay("侍对方确认收款\n¥0.01",0.01,"转账",0,pkg)
        for (status in listOf("待你确角认收款","请确角认收款","待我确角认收款","确角认收款","待对方确角认收款\n已退回","待对方确角认收款\n按住说话","待对方确角认收款\n¥3.00")) {
            check(Parser.parseScreen(pkg,"¥0.01\n$status")==null) { status }
            n++
        }
    }
    val notice = "1天内对方未收款，将退还给你。提醒对方收款"
    pay("用户\n¥0,01\n$notice\n转账时间",0.01,"转账")
    pay("¥0.01\n$notice",0.01,"转账",0,"screenshot")
    pay("待测试用户确认收款\n¥12.34\n$notice\n转账时间",12.34,"转账")
    pay("¥0.01\n提醒对方收款\n转账时间",0.01,"转账")
    pay("¥0.01\n1天内对方未收款，会退还给你。\n转账时间",0.01,"转账")
    for (case in listOf("提醒对方收款","转账时间","$notice\n已退还","$notice\n¥2.05","$notice\n按住说话","$notice\n待你确认收款")) {
        check(Parser.parseScreen(wx,"¥0.01\n$case")==null) { case }
        n++
    }
    for (value in listOf("¥0,01","¥0，01","¥0, 01","¥0·01","￥0．01","¥0。01","¥0.0 1","¥ 0 . 01","Y0.01","0.01","¥\n0\n.01")) {
        pay("支付成功\n待测试账户确认收款\n$value\n完成",0.01,"转账",0,"screenshot")
        pay("✓支付成功\n待测试账户确认收款\n$value\n完成",0.01,"转账")
    }
    for (caption in listOf("待测试账户确认收款", "待（测试用户）确认收款", "等待小明确认收款","待测试昵称\n确认收款","待\n测试用户\n确认收款","待A.B确认收款","待测试用户确认收款\n超过24小时未收款会自动退回")) {
        pay("¥0,01\n$caption",0.01,"转账")
        pay("$caption\n¥0·01",0.01,"转账",0,"screenshot")
    }
    for (caption in listOf("待你确认收款","待本人确认收款","待您确认收款","待小明确认收款\n已退还","待小明确认收款\n已退款","待测试用户确认收款\n发送消息","待小明确认收款\n已超时")) {
        check(Parser.parseScreen(wx,"¥0.01\n$caption")==null)
        n++
    }
    check(Parser.parseScreen(wx,"待测试账户确认收款\n¥0.01")?.note=="微信转账 ¥0.01")
    check(Parser.parseScreen(wx,"支付成功\n待你确认收款\n¥0.01")==null)
    check(Parser.parseScreen(wx,"支付成功\n待测试账户确认收款\n已退回\n¥0.01")==null)
    check(Parser.reviewAmounts("订单金额 ¥5.80\n优惠¥0.40\n实付 ¥5.40")==listOf(5.80,0.40,5.40))
    check(Parser.reviewAmounts("2026年12月23日\n16:02\n确认收款").isEmpty())
    n+=5
    pay("支付成功\n¥0.01",0.01)
    pay("支 付 成 功\n￥\n12\n.50",12.5)
    purchase("支付成功\n¥ 1,234.56\n收款方：瑞幸咖啡", 1234.56, "餐饮", "瑞幸咖啡")
    pay("交易成功\n-9.90",9.9)
    // 真实截图 1：微信深色转账页，昵称会出现在“待…确认收款”中。
    pay("支付成功\n待THghost确认收款\n¥0.01",0.01,"转账",0,"screenshot")
    // 真实截图 2：白底交易详情页，唯一的负数金额就是本次支出。
    val detailScreenshot = """交易详情
-600.00
标标
当前状态
支付成功
收单机构
财付通支付科技有限公司
支付时间
2026年12月25日 15:43:58
支付方式
零钱
交易单号
450000640202612252669705697
经营单号
10394361289417981846020188611501"""
    val detail = pay(detailScreenshot, 600.0, pkg = "screenshot")
    check(detail.merchant == null && "财付通" !in detail.note)
    check(Parser.parseScreen("screenshot", "交易详情\n支付成功\n-600.00\n-12.00") == null)
    n++
    pay("收款成功\n收款金额\n+88.00",88.0,"转账",1)
    pay("模拟转账\n¥0.01\n待对方确认收款\n24小时内未收款，将原路退回\n正在识别模拟转账\n仅使用临时账本\n关闭",0.01,"转账")
    for (sample in listOf(
        "微信转账\n¥0.01\n待对方确认收款\n24小时内未收款，将原路退回",
        "待对方确认收款\n￥\n0\n.01\n完成",
        "微信转账\n待对方\n确认收款\n0.01",
        "已转账\n待对方确认收款\n0.01元",
        "转账成功\n￥0.01\n等待对方收款",
        "支付成功\n¥0.01\n待对方确认收款",
        "你已转账，待对方确认收款\n¥0.01",
        "转账详情\n0.01\n待对方确认收款\n对方24小时内未确认收款，资金将原路退还",
        "待对方确认收款\n¥0.01\n手续费¥0.10",
        "待对方确认收款\n0.01\n若对方未收款，资金将退回"
    )) {
        pay(sample,0.01,"转账")
        check(Parser.resultHint(wx,sample))
    }
    pay("微信转账\n待对方确认收款\n¥1,200.08",1200.08,"转账",0,"screenshot")
    check(Parser.resultHint(wx,"微信转账详情"))
    check(!Parser.resultHint(wx,"转账给朋友\n确认转账"))
    check(Parser.parseScreen(pdd,"待对方确认收款\n¥10.00")==null)
    n+=3
    for (sample in listOf("待你确认收款","已退回\n待对方确认收款","转账失败","对方已收款","请确认收款","请你确认收款","待收款",
        "待对方确认收款\n按住说话", "待对方确认收款\n对方已收款","待对方确认收款\n¥2.00", "已转账\n已退还",
        "待对方确认收款\n确认转账","向你转账","转账详情","待对方确认收款\n已过期","转账金额\n输入密码")) {
        check(Parser.parseScreen(wx,"¥0.01\n"+sample)==null) { sample }
        n++
    }
    // 实机出现过微信转出 0.01 元，1.908 秒后被相邻的红包卡片重复记成收入。
    for (pkg in listOf(wx, "screenshot")) {
        for (text in listOf(
            "微信转账\n¥0.01\n已领取\n红包", "红包已领取\n¥0.01",
            "微信红包已领取\n¥0.01\n转账时间", "已领取\n红包\n0.01元",
            "微信红包\n已收款\n¥0.01", "微信转账\n已收款\n¥0.01",
            "对方已收款\n微信红包已领取\n¥0.01", "对方领取了你的红包\n已领取\n红包\n+0.01元",
            "对方已领取\n红包已领取\n+0.01元", "微信转账\n红包已领取\n+0.01元",
            "红包已领取\n-0.01元", "红包\n已存入零钱\n-0.01元",
            "红包已领取\n+0.01元\n¥10.00", "已领取\n红包\n+0.01元\n按住说话",
            "红包已领取\n已到账\n0.01元", "已领取红包\n活动奖励\n+1.00元"
        )) {
            check(Parser.parseScreen(pkg,text)==null) { "false income: $text" }
            n++
        }
        pay("待测试账户确认收款\n¥0.01\n微信红包已领取",0.01,"转账",0,pkg)
        pay("¥0.01\n$notice\n转账时间\n已领取\n红包",0.01,"转账",0,pkg)
        pay("转账成功\n¥0.01\n红包已领取",0.01,"转账",0,pkg)
        pay("收款成功\n+0.01元\n领红包",0.01,"转账",1,pkg)
        pay("退款成功\n0.01元\n红包抵扣",0.01,"退款",1,pkg)
        pay("测试的红包\n0.01元\n已存入零钱",0.01,"红包",1,pkg)
        pay("红包已领取\n+0.01元",0.01,"红包",1,pkg)
        pay("你领取了测试的红包\n¥1.23",1.23,"红包",1,pkg)
    }
    pay("转账成功\n100元",100.0,"转账")
    pay("退款成功\n66\n元",66.0,"退款",1)
    pay("已领取\n红包\n＋3.50元",3.5,"红包",1)
    pay("支付成功\n￥1.99\n已领取优惠券",1.99)
    purchase("支付成功\n¥19.90\n收款方：滴滴出行", 19.9, "交通", "滴滴出行")
    pay("拼单成功\n商品总价 ¥35.90\n已优惠 ¥10.00\n实付 ¥25.90\n猜你喜欢\n推荐商品 ¥6.90",25.9,"购物",0,pdd)
    pay("拼单\n成功\n已省5元 实付款￥0.01（已优惠5元）",0.01,"购物",0,pdd)
    pay("拼团成功\n实\n付金额\n￥\n9\n.90",9.90,"购物",0,pdd)
    pay("支付成功\n拼单成功\n优惠券已领取\n实付15.7\n为你推荐\n¥30",15.7,"购物",0,pdd)
    pay("拼单成功\n支付成功\n¥5.01\n已省¥12\n拼单价¥23",5.01,"购物",0,pdd)
    for ((pkg,source) in Parser.sources) {
        val fallback = when (source) {
            "淘宝", "拼多多", "闲鱼", "京东", "天猫", "转转" -> "购物"
            "美团", "美团外卖", "淘宝闪购", "大众点评" -> "餐饮"
            "滴滴出行", "铁路12306", "携程旅行" -> "交通"
            else -> "其他"
        }
        pay("支付成功\n实付金额：￥10.99\n猜你喜欢\n¥9.00\n已领取\n¥8", 10.99, fallback, pkg = pkg)
    }
    for (text in listOf("支付成功\n¥9.99\n支付成功\n¥9.99","支付成功\n¥9.00\n退款成功","支付成功\n12:34\n2026","支付成功\n¥0.00","支付成功\n¥1.234","支付成功\n¥12,34.00","确认收款\n¥20","支付成功\n¥1.00\n¥2.00","拼单成功\n实付¥12.00\n待支付","拼单成功\n先用后付\n实付¥6","提交订单\n实付¥9.00","支付成功\n实付金额¥0.00\n¥66.80","拼单成功\n¥65\n猜你喜欢\n实付¥8","支付成功\n实付¥9\n实付¥10","拼单成功\n实付¥6\n已取消","支付成功后返现¥5","支付成功\n¥1\n按住 说话","支付成功\n优惠¥3.50","支付成\n¥9.00","未支付成功\n¥9","是否支付成功\n¥1","支付成功\n实付\n商品总价¥29.9","付款码\n¥99","订单关闭\n已付款\n¥8.20")) {
        check(Parser.parseScreen(pdd,text)==null) { "wrongly accepted: $text" }
        n++
    }
    check(Parser.parseScreen("com.chat","支付成功\n¥9.80")==null)
    check(Parser.sameChannel("微信","拼多多") && Parser.sameChannel("京东","支付宝"))
    check(!Parser.sameChannel("微信","支付宝") && !Parser.sameChannel("手动","拼多多"))
    n += 3

    // 无障碍节点和 OCR 可能把商户、金额和字段名拆开，或者只保留品牌标题。
    purchase("支付成功\n商 户 名 称\n瑞 幸 咖 啡（软件园店）\n￥12.90\n支付方式\n零钱",
        12.9, "餐饮", "瑞幸咖啡(软件园店)")
    purchase("星巴克\n付款成功\n¥30.00\n返回商家", 30.0, "餐饮", "星巴克", ali)
    purchase("付款成功\n向罗森便利店付款\n¥8.00", 8.0, "购物", "罗森便利店", ali)
    purchase("您已向星巴克付款12.50元", 12.5, "餐饮", "星巴克", ali)
    purchase("您已成功向星巴克支付12.50元", 12.5, "餐饮", "星巴克")
    pay("支付成功\n您已成功支付12.50元", 12.5)
    pay("交易详情\n- 12.50\n支付成功", 12.5)
    purchase("支付成功\n￥１０．８０\n收款方：肯德基", 10.8, "餐饮", "肯德基", "screenshot")
    purchase("云闪付\n交易成功\n商户简称：永辉超市\n订单金额 38元\n优惠 5元\n实付金额 33元",
        33.0, "购物", "永辉超市", "com.unionpay")
    purchase("付款成功\n付款给 益丰大药房\n实际支付金额 12.50元\n订单金额 19元",
        12.5, "医疗", "益丰大药房", ali)
    purchase("账单详情\n-¥29.50\n当前状态 交易成功\n收款方：滴滴出行\n收单机构\n财付通支付科技有限公司",
        29.5, "交通", "滴滴出行", "screenshot")
    purchase("支付成功\n收款方：甲乙科技有限公司\n¥3.00\n商品说明\n地铁乘车码",
        3.0, "交通", "甲乙科技有限公司")
    purchase("交易详情\n-18.50\n当前状态\n支付成功\n商品\n电影票\n商户全称\n春风文化有限公司",
        18.5, "娱乐", "春风文化有限公司")
    purchase("支付成功\n收款方：甲乙科技有限公司\n¥3.00\n付款方式：交通银行储蓄卡(1234)",
        3.0, "其他", "甲乙科技有限公司")
    purchase("支付成功\n¥89.00\n收款方：铁路12306\n付款方式：云闪付", 89.0, "交通", "铁路12306")

    // 明确业务优先于平台所属类别，商品说明、缴费页面本身也能提供分类。
    purchase("支付成功\n商户简称 美团单车\n¥1.50", 1.5, "交通", "美团单车", "com.sankuai.meituan")
    purchase("支付成功\n商家名称：京东大药房\n实付 ¥36.80", 36.8, "医疗", "京东大药房", "com.jingdong.app.mall")
    pay("账单详情\n交易成功\n-13.00\n账单分类：交通出行", 13.0, "交通", pkg = ali)
    for ((context, category) in listOf(
        "生活缴费\n电费" to "居住", "商品说明：话费充值" to "通讯", "商品名称：学费" to "教育",
        "商品说明：腾讯视频会员" to "娱乐", "商品说明：婚庆礼金" to "人情"
    )) {
        pay("扣款成功\n扣款金额\n9.80\n$context", 9.8, category, pkg = ali)
    }
    pay("交易成功\n+18.00\n退款金额¥18.00", 18.0, "退款", type = 1)

    // 支付渠道、广告、订单编号和转账昵称既不能引入虚假商家，也不应带入消费分类。
    purchase("支付成功\n¥8.00\n支付方式\n交通银行储蓄卡(1234)\n支付有优惠\n京东大药房\n¥20",
        8.0, "其他", null, ali)
    purchase("支付成功\n¥6.20\n订单号：2026123012306999\n美团外卖优惠券\n猜你喜欢\n星巴克",
        6.2, "其他", null)
    val sent = pay("转账成功\n¥20.00\n收款人：小明", 20.0, "转账")
    check(sent.merchant == null && "小明" !in sent.note)
    for (text in listOf(
        "瑞幸咖啡\n¥12.90\n付款方式：零钱", "待支付\n商户名称：美团单车\n¥1.50",
        "支付失败\n付款给益丰大药房\n¥37", "支付成功\n¥22\n猜你喜欢\n付款成功\n¥18",
        "交易详情\n-12.50\n支付成功\n-1.00", "付款成功\n收款方：星巴克\n+30.00",
        "收款成功\n-35.00", "支付成功\n收款方：罗森\n¥9.90\n按住说话",
        "支付成功吗\n¥20", "支付成功领红包\n¥20", "交易成功\n-20.00\n退款金额¥18.00",
        "交易成功\n¥9.90\n猜你喜欢\n优惠减免\n退款成功\n¥13.20",
        "账单列表\n星巴克\n支付成功\n¥30.00", "全部订单\n付款成功\n京东大药房\n¥12.00"
    )) {
        check(Parser.parseScreen(wx, text) == null) { "wrongly accepted: $text" }
        n++
    }

    // 仅使用明确的支付时间判断是否为历史记录，保持主动导入旧截图的能力。
    val now = GregorianCalendar(2026, Calendar.DECEMBER, 30, 0, 2, 30).timeInMillis
    for ((timestamp, historical) in listOf(
        "支付时间\n2026年12月29日 23:59:29" to true, "交易时间：2026-12-29 23:59:30" to false,
        "付款时间 2026/12/30 00:01:00" to false, "扣款时间\n昨天 23:58" to true,
        "收款时间：昨天 23:59" to false, "转账时间：今天 00:01:00" to false,
        "到账时间：2026-12-28 09:00:00" to true, "退款时间：昨天 23:59:29" to true,
        "支付时间：2026-12-20 12:30:00\n退款时间：今天 00:02:12" to false,
        "订单创建时间：2026-12-26 08:23:04" to false, "下单时间：昨天 08:23:04" to false,
        "支付时间：2026-02-30 15:10:00" to false, "08:23\n2026年12月28日" to false, "" to false
    )) {
        check(Parser.isHistoricalResult("支付成功\n¥32.00\n$timestamp", now) == historical) { timestamp }
        n++
    }

    // 不同字号的左右两列略有高低差。先还原成正确的字段顺序，再识别同一张图。
    val rows = ScreenLine.inReadingOrder(listOf(
        ScreenLine("交通银行储蓄卡", 450, 365, 405), ScreenLine("¥15.60", 360, 170, 252),
        ScreenLine("瑞幸咖啡", 540, 291, 339), ScreenLine("支付方式", 56, 370, 410),
        ScreenLine("支付成功", 320, 80, 120), ScreenLine("商户名称", 56, 300, 348),
        ScreenLine("支付成功", 320, 81, 121), ScreenLine(" ", 60, 261, 282)
    ))
    check(rows == listOf("支付成功", "¥15.60", "商户名称", "瑞幸咖啡", "支付方式", "交通银行储蓄卡")) { rows }
    val detailImage = PaymentReading.read(wx, rows.joinToString("\n"))
    val partial = PaymentReading.read(wx, "支付成功\n¥15.60")
    val enriched = checkNotNull(partial.retry(wx, detailImage).payment)
    check(partial.payment?.needsDetails == true && !enriched.needsDetails && enriched.amount == 15.6 &&
        enriched.category == "餐饮" && enriched.merchant == "瑞幸咖啡" && "瑞幸咖啡" in enriched.note) { enriched }
    check(PaymentReading.read(wx, "¥15.60").retry(wx, detailImage).payment == enriched)
    n += 3

    // 可用第二遍补全同笔交易。不同金额、方向、钱包或收款方不能互相补全。
    for (conflict in listOf(
        pay("支付成功\n¥15.66\n星巴克", 15.66, "餐饮"),
        pay("收款成功\n¥15.60", 15.6, "转账", 1),
        pay("转账成功\n¥15.60", 15.6, "转账"),
        pay("支付成功\n¥15.60\n星巴克", 15.6, "餐饮", pkg = ali)
    )) {
        val initial = checkNotNull(partial.payment)
        check(initial.withDetailsFrom(conflict) == initial) { conflict }
        n++
    }
    val unknownShop = pay("支付成功\n¥15.60\n商家名称：甲乙科技有限公司", 15.6)
    check(unknownShop.withDetailsFrom(detailImage.payment) == unknownShop)
    val ride = pay("支付成功\n¥15.60\n商品说明：地铁乘车码", 15.6, "交通")
    check(ride.merchant == null && ride.withDetailsFrom(detailImage.payment) == ride)
    val platform = pay("支付成功\n¥15.60", 15.6, "购物", pkg = "com.jingdong.app.mall")
    val pharmacy = pay("支付成功\n¥15.60\n收款方：京东大药房", 15.6, "医疗")
    val improved = platform.withDetailsFrom(pharmacy)
    check(improved.source == "京东" && improved.category == "医疗" && improved.merchant == "京东大药房")
    val topUp = pay("支付成功\n¥15.60\n商品说明：话费充值", 15.6, "通讯", pkg = "com.jingdong.app.mall")
    check(topUp.merchant == null && platform.withDetailsFrom(topUp).category == "通讯")
    n += 4
    for (first in listOf("待支付\n¥15.60", "支付失败\n¥15.60", "支付成功\n¥15.60\n¥19.90", "¥18.60", "实付金额 19.8")) {
        val before = PaymentReading.read(wx, first)
        check(before.payment == null && before.retry(wx, detailImage).payment == null) { first }
        n++
    }
    val receiptImage = PaymentReading.read(wx, "收款成功\n+15.60")
    check(receiptImage.payment?.type == 1)
    for (first in listOf("付款金额：¥15.60", "交易详情\n-15.60")) {
        val before = PaymentReading.read(wx, first)
        check(before.payment == null && before.retry(wx, receiptImage).payment == null) { first }
        n++
    }

    // 手机手写字体和暗色主题上采集的合成图片 OCR 文本。
    for ((line, name, category) in listOf(
        Triple("收款方:关团单车", "美团单车", "交通"),
        Triple("瑞季咖啡", "瑞幸咖啡", "餐饮"),
        Triple("商户名称\n罗森使利店", "罗森便利店", "购物"),
        Triple("商户名称\n蜜雪冰城成", "蜜雪冰城", "餐饮"),
        Triple("商户名称\n灣试咖叫非店", "测试咖啡店", "餐饮")
    )) {
        val result = PaymentReading.read(wx, "支付成功\n¥12,50\n$line\n已优患 ¥2.00\n付款方式:交通银行").payment
        check(result?.amount == 12.5 && result.merchant == name && result.category == category) { "$line -> $result" }
        n++
    }
    // 无障碍文本直接提供的商户名称要原样保留。
    purchase("支付成功\n¥12.50\n收款方：瑞季咖啡", 12.5, "餐饮", "瑞季咖啡")
    purchase("支付成功\n¥12.50\n联系商家\n小明", 12.5, "其他", null)
    val book1 = PaymentReading.read(wx, "支付成功\n¥12.50\n商户名称\n新华お店")
    val book2 = PaymentReading.read(wx, "支付成功\n¥12.50\n商户名称\n|新华书店")
    check(book1.retry(wx, book2).payment?.category == "教育")
    check(book1.retry(wx, book2, sameImage = false).payment == book1.payment)
    val partialShop = PaymentReading.read(wx, "支付成功\n商户名称：瑞幸咖啡")
    check(partialShop.retry(wx, partial).payment == enriched)
    check(partial.retry(wx, partialShop).payment == enriched)
    val partialMoney = PaymentReading.read(wx, "¥15.60\n商户名称：瑞幸咖啡")
    check(partialMoney.retry(wx, partial).payment == enriched)
    check(partialMoney.retry(wx, partialShop).payment == null)
    check(partial.retry(wx, PaymentReading.read(wx, "¥18.60\n商户名称：瑞幸咖啡")).payment == partial.payment)
    check(partial.retry(wx, PaymentReading.read(wx, "待支付\n¥15.60\n商户名称：瑞幸咖啡")).payment == partial.payment)
    n += 8

    check(!Parser.canReadImage("支 付 密 码", "android.view.View"))
    check(!Parser.canReadImage("支付成功", "com.tencent.mm.ui.chatting.ChattingUI"))
    val oldScan = PaymentReading.read(wx, "支付时间 2020年12月20日 10:10:10")
    check(oldScan.retry(wx, detailImage).historical && detailImage.retry(wx, oldScan).historical)
    check(!PaymentReading.read("screenshot", oldScan.text).historical)
    n += 4

    // 解析入口由无障碍服务和 OCR 同时调用。固定种子的压力样本确保
    // 任意混合文本都只返回合法金额或 null，不能抛异常或产生 NaN。
    val atoms = listOf(
        "支付成功", "付款成功", "收款成功", "退款成功", "拼单成功", "待对方确认收款",
        "红包已领取", "¥0.01", "￥1,234.56", "+3.50元", "优惠", "按住说话", "随机文本", "\u0000"
    )
    val random = kotlin.random.Random(20261226)
    repeat(5000) {
        val pkg = listOf("com.tencent.mm", "com.eg.android.AlipayGphone", "com.xunmeng.pinduoduo", "screenshot", "other").random(random)
        val text = buildString {
            repeat(random.nextInt(20)) {
                append(atoms.random(random))
                if (random.nextBoolean()) append('\n')
            }
        }
        val parsed = Parser.parseScreen(pkg, text)
        check(parsed == null || (parsed.amount.isFinite() && parsed.amount > 0.0 && parsed.amount < 1000000.0)) {
            "invalid parser result for $pkg"
        }
        Parser.resultHint(pkg, text)
        Parser.needsWalletImage(pkg, text.lines(), "")
        Parser.diagnostics(pkg, text)
        Parser.reviewAmounts(text)
    }
    n += 5000
    println("Passed $n checks")
}
