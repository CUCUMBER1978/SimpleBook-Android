import com.simplebook.parser.PaymentParser as Parser

fun main() {
    val wx = "com.tencent.mm"
    val pdd = "com.xunmeng.pinduoduo"
    var n = 0
    fun pay(text: String, amount: Double, category: String = "餐饮", type: Int = 0, pkg: String = wx) {
        val x = Parser.parseScreen(pkg, text)
        check(x?.amount == amount && x.type == type && x.category == category) { "case $n: $text $x" }
        n++
    }
    val ali = "com.eg.android.AlipayGphone"
    pay("付\n款\n成\n功\n￥12.50\n已优惠¥2\n返回商家\n¥30",12.5,pkg=ali)
    pay("支付成功\n¥0.01\n付款方式：付款码支付",0.01,pkg=ali)
    pay("支付宝\n付款成功\n人民币9.99\n支付有优惠\n红包已领取",9.99,pkg=ali)
    pay("支付成功\n实付金额￥13.80\n已省¥1.20",13.80,pkg=ali)
    pay("付款码付款成功\n¥2.03",2.03,pkg=ali)
    pay("支付成功\n支付成功\n¥0.01",0.01,pkg=ali)
    pay("支付成功\n¥\n0\n.01",0.01,pkg=ali)
    pay("付款成功\n测试咖啡店\n¥12.50\n已优惠 ¥2.00\n返回商家",12.5,pkg="screenshot")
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
    pay("支付成功\n¥ 1,234.56\n收款方：瑞幸咖啡",1234.56)
    pay("交易成功\n-9.90",9.9)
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
    pay("支付成功\n¥19.90\n收款方：滴滴出行",19.9,"交通")
    pay("拼单成功\n商品总价 ¥35.90\n已优惠 ¥10.00\n实付 ¥25.90\n猜你喜欢\n推荐商品 ¥6.90",25.9,"购物",0,pdd)
    pay("拼单\n成功\n已省5元 实付款￥0.01（已优惠5元）",0.01,"购物",0,pdd)
    pay("拼团成功\n实\n付金额\n￥\n9\n.90",9.90,"购物",0,pdd)
    pay("支付成功\n拼单成功\n优惠券已领取\n实付15.7\n为你推荐\n¥30",15.7,"购物",0,pdd)
    pay("拼单成功\n支付成功\n¥5.01\n已省¥12\n拼单价¥23",5.01,"购物",0,pdd)
    for ((pkg,source) in Parser.sources) {
        pay("支付成功\n实付金额：￥10.99\n猜你喜欢\n¥9.00\n已领取\n¥8",10.99,if(source in listOf("淘宝","拼多多","闲鱼","京东")) "购物" else "餐饮",0,pkg)
    }
    for (text in listOf("支付成功\n¥9.99\n支付成功\n¥9.99","支付成功\n¥9.00\n退款成功","支付成功\n12:34\n2026","支付成功\n¥0.00","支付成功\n¥1.234","支付成功\n¥12,34.00","确认收款\n¥20","支付成功\n¥1.00\n¥2.00","拼单成功\n实付¥12.00\n待支付","拼单成功\n先用后付\n实付¥6","提交订单\n实付¥9.00","支付成功\n实付金额¥0.00\n¥66.80","拼单成功\n¥65\n猜你喜欢\n实付¥8","支付成功\n实付¥9\n实付¥10","拼单成功\n实付¥6\n已取消","支付成功后返现¥5","支付成功\n¥1\n按住 说话","支付成功\n优惠¥3.50","支付成\n¥9.00","未支付成功\n¥9","是否支付成功\n¥1","支付成功\n实付\n商品总价¥29.9","付款码\n¥99","订单关闭\n已付款\n¥8.20")) {
        check(Parser.parseScreen(pdd,text)==null) { "wrongly accepted: $text" }
        n++
    }
    check(Parser.parseScreen("com.chat","支付成功\n¥9.80")==null)
    check(Parser.sameChannel("微信","拼多多") && Parser.sameChannel("京东","支付宝"))
    check(!Parser.sameChannel("微信","支付宝") && !Parser.sameChannel("手动","拼多多"))
    println("Passed ${n+3} checks")
}
