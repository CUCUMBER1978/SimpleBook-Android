import com.simplebook.parser.PaymentNotice
import com.simplebook.parser.PaymentParser
import com.simplebook.parser.PaymentReading
import java.util.Calendar
import java.util.GregorianCalendar

/** 有成功字样或真实币值，但并不能证明是本人本次收支的例子。全部为合成文字。 */
fun main() {
    val wx = "com.tencent.mm"
    val ali = "com.eg.android.AlipayGphone"
    val tb = "com.taobao.taobao"
    val bank = "cmb.pb"
    val now = GregorianCalendar(2027, Calendar.JANUARY, 1, 10, 28, 30).timeInMillis
    val bad = mutableListOf<String>()
    var n = 0
    fun verify(ok: Boolean, message: String) {
        n++
        if (!ok) bad += "#$n " + message.replace("\n", " / ")
    }
    fun skip(text: String, pkg: String = wx) {
        val entry = PaymentParser.parseScreen(pkg, text)
        verify(entry == null, "$text -> " + entry?.category + " " + entry?.amount + " " + entry?.type)
    }
    fun pay(text: String, amount: Double, type: Int, category: String, pkg: String = wx) {
        val entry = PaymentParser.parseScreen(pkg, text)
        verify(entry != null && entry.amount == amount && entry.type == type && entry.category == category,
            "$text -> $entry；预期 $amount $type $category")
    }
    fun skipNotice(pkg: String, title: String, body: String) {
        val entry = PaymentNotice.parseAt(pkg, title, body, now)
        verify(entry == null, "$title / $body -> " + entry?.category + " " + entry?.amount + " " + entry?.type)
    }

    // 消息气泡、转发、客服示例和收款引导并非支付结果。
    for (text in listOf(
        "聊天记录\n支付成功\n¥16.90", "微信支付\n支付成功\n¥16.90\n按住说话",
        "以下为转发内容\n付款成功\n¥16.90", "消息已转发\n支付成功\n¥16.90",
        "微信支付\n张三：支付成功16.90元\n回复", "支付成功\n¥16.90\n以上为历史消息",
        "支付凭证示例\n支付成功\n¥16.90", "如何查看支付成功的订单？\n¥16.90",
        "商品名称：收款成功语音播报器\n¥59.00", "商品说明\n微信支付成功提示音\n¥1.00",
        "购买记录\n付款备注：支付成功\n¥16.90",
        "付款成功\n¥16.90\n支付结果以实际扣款为准\n未扣款"
    )) skip(text)

    // “他人已付款”“代付邀请”并不能证明当前用户支出。
    for (text in listOf(
        "好友代付\n好友已帮你付款成功\n实付金额：¥99.90",
        "找人代付\n支付成功\n订单由好友代付\n实付：¥99.90",
        "付款人已支付成功\n¥99.90", "对方已付款成功\n¥99.90",
        "代付申请已发出\n请等待好友付款\n¥99.90",
        "购买成功\n还需付款\n¥99.90"
    )) skip(text, tb)

    // 多笔、汇总、标价和没有足够单位信息的金额。
    for (text in listOf(
        "今日收款成功2笔\n¥21.00", "收款成功\n合计收款金额：¥21.00\n共收款2笔",
        "支付成功\n¥21.00\n交易单号：420000000111222333\n交易单号：420000000111222334",
        "支付成功\n商户名称：瑞幸咖啡\n¥11.50\n商户名称：新华书店\n¥11.50",
        "付款成功\n¥1.50万", "扣款成功\n实付¥19.90起", "支付成功\n¥19.90/月\n开通连续包月",
        "支付成功\n¥19.90优惠券已发放", "支付成功\n满19.90元可用",
        "支付成功\n商品说明\n100元话费充值", "退款成功\n商品名称\n100元话费充值",
        "待对方确认收款\n¥1.50万", "待对方确认收款\n收支方向：收入\n¥99.90",
        "红包已领取\n+99.90元\n收支方向：支出",
        "交易成功\n收支：不计收支\n¥21.00", "收款成功\n收款金额：¥9.00\n收款金额：¥10.00"
    )) skip(text)

    // 另一轮 OCR 漏掉反证仍不应入账。
    for (reason in listOf("订单已关闭", "交易失败", "请重新付款", "付款被拒绝", "扣款未完成",
        "订单已作废", "支付未通过", "交易已撤销", "银行卡拒绝交易", "待用户确认支付")) {
        val text = "$reason\n支付成功\n¥9.90"
        skip(text, ali)
        val first = PaymentReading.read(ali, "$reason\n¥9.90")
        val retry = first.retry(ali, PaymentReading.read(ali, "支付成功\n¥9.90"))
        verify(retry.payment == null, "OCR 漏字 $reason")
    }

    // 真机识别把 ¥ 读作 $ 时，必须另有同金额的人民币字段。
    val duplicate = "待对方确确认收款\n$28,60\n转账金额\n28.60元"
    val duplicatePayment = PaymentReading.read(wx, duplicate).payment
    verify(duplicatePayment?.type == 0 && duplicatePayment.category == "转账" &&
        duplicatePayment.amount == 28.60, "同额人民币转账")
    skip(duplicate)
    for (s in listOf("待你确确认收款\n$28,60\n转账金额\n28.60元", "待对方确认收款\n$28,60",
        "支付成功\n$28.60\n商品说明：28.60元", "支付成功\n$28.60\n支付金额：28.61元",
        "支付成功\n$28.60\n支付金额：28.60美元", "支付成功\n$28.60\n支付金额：28.60元\n汇率1.0",
        "支付成功\n$28.60\n支付金额：28.60元\nUSD", "支付成功\n$28.60\n支付金额：28.60元\n待付款"
    )) verify(PaymentReading.read(wx, s).payment == null, "金额冲突或无人民币凭证 $s")

    val refundPhoto = "|退歉成功\n¥28.60\n退款金额\n28.60元"
    for (receipt in listOf(refundPhoto, "退歉成功\n￥28.60\n退款金额：28.60元")) {
        val refund = PaymentReading.read(wx, receipt).payment
        verify(refund?.amount == 28.60 && refund.type == 1 && refund.category == "退款", "退款标题图片识别 $receipt")
    }
    verify(PaymentParser.parseScreen(wx, refundPhoto) == null, "仅纠正图片，不改写节点原文")
    for (receipt in listOf(
        "退歉成功\n¥28.60", "退歉成功\n退款金额：28.60元",
        "退歉成功\n¥28.60\n退款金额：28.61元", "退歉成功\n¥28.60\n付款金额：28.60元",
        "退歉成功\n¥28.60\n退款金额：28.60美元", "备注：退歉成功\n¥28.60\n退款金额：28.60元",
        "退款申请成功\n¥28.60\n退款金额：28.60元", "退款失败\n¥28.60\n退款金额：28.60元",
        "$refundPhoto\n退款失败", "$refundPhoto\n退款审核中"
    )) verify(PaymentReading.read(wx, receipt).payment == null, "不可核实的退款 $receipt")

    // 深色图片漏掉 ¥ 和首位的情况下，单次解析不得触发图片自动记账。
    val dim = PaymentReading.read("screenshot", "支付成功\n2.50\n商户各称\n美团单车\n已优惠¥2.00")
    val full = PaymentReading.read("screenshot", "支付成功\n¥12.50\n商戶各称\n姜团单车\n已优惠¥2.00")
    val small = PaymentReading.read("screenshot", "支付成功\n¥2.50\n商户名称\n美团单车")
    verify(dim.needsAmountCheck && dim.payment?.merchant == "美团单车", "无单位数字与商户字段拆分")
    verify(full.payment?.amount == 12.50 && full.payment.category == "交通" &&
        full.payment.merchant == "美团单车" && !full.needsAmountCheck, "识别浅底图的金额和商家")
    verify(PaymentReading.imageResult("screenshot", dim, null)?.payment == null, "未核实图片裸金额")
    verify(PaymentReading.imageResult("screenshot", null, dim)?.payment == null, "仅增强图有裸金额")
    verify(PaymentReading.imageResult("screenshot", dim, small)?.payment?.amount == 2.50, "真实的 2.50 元不补首位")
    verify(PaymentReading.imageResult("screenshot", full, null)?.payment?.amount == 12.50, "金额明确的单遍原图")
    val discrepancy = PaymentReading.imageResult("screenshot", dim, full)
    verify(discrepancy?.payment == null && discrepancy?.conflictingAmounts == listOf(2.50, 12.50),
        "同图两次读数不同，保留两个候选")
    val uncertain = PaymentReading.read(wx, "支付成功\n12.50\n商户名称：瑞幸咖啡")
    verify(PaymentReading.imageResult(wx, uncertain, uncertain)?.payment?.amount == 12.50, "两次确认的裸金额")
    verify(PaymentReading.imageResult(wx, uncertain, PaymentReading.read(wx, "收款成功\n12.50"))?.payment == null,
        "无单位收支方向冲突")
    verify(PaymentParser.parseScreen(wx, uncertain.text)?.amount == 12.50, "直接节点无需图片复核")
    verify(PaymentReading.read(wx, "支付成功\n¥12.50\n商品说明：地铁乘车码\n已优裹¥2.00").payment?.amount == 12.50,
        "优惠字段误读时不能把优惠算为实付")
    verify(PaymentReading.read(wx, "支付成功\n¥12.50\n商户名称：罗森便利店\n订单号：10000").needsAmountCheck.not(),
        "订单号不触发无单位金额核对")
    val uncertainTitle = "支付戌功\n¥2.50\n商户各称\n美团单车\n已优惠¥2.00"
    val secondPhoto = PaymentReading.read("screenshot", "支付成功\n¥2.50\n商戶各称\n姜团单车\n已优惠¥2.00")
    fun comparePhoto(first: String) = PaymentReading.imageResult("screenshot",
        PaymentReading.read("screenshot", first), secondPhoto)?.payment
    verify(PaymentReading.read("screenshot", uncertainTitle).payment == null, "不靠近似标题认定成交")
    verify(comparePhoto(uncertainTitle)?.amount == 2.50, "第二次确认状态且优惠不算实付")
    verify(comparePhoto(uncertainTitle.replace("2.50", "12.50")) == null, "金额相互矛盾")
    verify(comparePhoto("支付戌功\n已优惠¥2.50") == null, "仅有优惠不转成支付")
    verify(comparePhoto("$uncertainTitle\n¥9.90") == null, "多笔金额仍须拒绝")
    verify(comparePhoto("$uncertainTitle\n订单关闭") == null, "第二次漏掉关闭状态")
    val bigBare = PaymentReading.read("screenshot", "支付成功\n1,234.56\n商戶名称\n美团单车")
    val bigConfirmed = PaymentReading.read("screenshot", "支付成功\n¥1,234.56\n商户名称\n姜团单车")
    verify(bigBare.needsAmountCheck && PaymentReading.imageResult("screenshot", bigBare, bigConfirmed)
        ?.payment?.amount == 1234.56, "带千位分隔符的金额两遍一致")
    val restaurant = PaymentReading.read(wx, "支付成功\n¥9.90\n商户名称：表当劳")
    val restaurantClear = PaymentReading.read(wx, "支付成功\n¥9.90\n商户名称：麦当劳")
    verify(restaurant.retry(wx, restaurantClear).payment?.merchant == "麦当劳", "同图识别三字品牌")
    verify(restaurant.retry(wx, restaurantClear, false).payment == restaurant.payment, "不跨图纠正品牌")
    for (label in listOf("话費费充值", "話費充值", "话费缴费")) {
        val phone = PaymentReading.read(wx, "支付成功\n¥28.60\n商品说明\n$label").payment
        verify(phone?.amount == 28.60 && phone.category == "通讯" && phone.merchant == null, "话费项目识别 $label")
    }
    for (label in listOf("滴酒出行", "酒滴出行", "滴演出行")) {
        val route = PaymentReading.read("screenshot", "支付成功\n¥12.50\n$label\n已优惠¥2\n付款方式: 交").payment
        verify(route?.amount == 12.50 && route.category == "交通" && route.merchant == "滴滴出行", "出行平台识别 $label")
    }
    verify(PaymentReading.read(wx, "支付成功\n¥19.90\n商户名称：滴酒出行商店").payment?.merchant != "滴滴出行商店",
        "不改写嵌在更长店名中的词")
    verify(PaymentParser.parseScreen(wx, "支付成功\n¥12.50\n商户名称：滴酒出行")?.merchant == "滴酒出行",
        "不改写从窗口节点读取的真实名称")
    val a = PaymentReading.read("screenshot", "支付成功\n¥16.00")
    val b = PaymentReading.read("screenshot", "支付成功\n¥76.00")
    val c = PaymentReading.read("screenshot", "收款成功\n¥16.00")
    val conflict = a.retry("screenshot", b)
    verify(conflict.payment == null && conflict.conflictingAmounts == listOf(16.0, 76.0), "两次读取交易金额矛盾")
    verify(a.retry("screenshot", c).payment == null, "同图收支方向矛盾")
    verify(a.retry(wx, c, sameImage = false).payment == a.payment, "图片不覆盖节点已确认的交易")
    for ((text, type, category) in listOf(
        Triple("退款成功\n¥19.90\n¥10.00", 1, "退款"),
        Triple("转账到账\n¥19.90\n¥10.00", 1, "转账"),
        Triple("转账成功\n转账备注：本月房租\n¥19.90\n¥10.00", 0, "居住"),
        Triple("支付成功\n商户名称：瑞幸咖啡\n¥19.90\n¥10.00", 0, "餐饮"),
        Triple("支付失败\n商户名称：瑞幸咖啡\n¥19.90", 0, "其他")
    )) {
        verify(PaymentParser.parseScreen("screenshot", text) == null, "多候选不应直接入账 $text")
        val draft = PaymentParser.receiptDraft(text, 10.0)
        verify(draft.type == type && draft.category == category, "核对页草稿 $text -> $draft")
    }

    // 结算成功的消费与真实到账正常通过。
    for (role in listOf("交易类型：二维码收款", "交易类型：收款码收款", "交易分类：转账收入", "收入", "交易分类\n扫码收款")) {
        pay("交易成功\n$role\n交易金额：¥16.00", 16.0, 1, if (role == "收入") "其他收入" else "转账", ali)
        skip("交易成功\n$role\n交易金额：-¥16.00", ali)
        skip("交易成功\n$role\n交易金额：¥16.00\n交易方向：支出", ali)
    }
    pay("交易成功\n交易分类：工资收入\n交易金额：¥1600.00", 1600.0, 1, "工资", ali)
    for (field in listOf("备注：", "商品名称\n", "转账备注\n", "商户名称：", "商品说明：", "付款备注：", "收款方：")) {
        for (state in listOf("退款成功", "转账成功", "支付成功", "收款成功", "待对方确认收款", "红包发送成功"))
            skip("$field$state\n¥18.00")
    }
    pay("订单详情\n当前状态：已付款\n实付金额：¥18.00\n商户名称：瑞幸咖啡", 18.0, 0, "餐饮")
    pay("已付款给瑞幸咖啡\n¥18.00", 18.0, 0, "餐饮")
    pay("支付成功\n商户名称：瑞幸咖啡 ¥16.50", 16.5, 0, "餐饮")
    pay("支付成功，实付金额￥18.50，收款方：瑞幸咖啡", 18.5, 0, "餐饮")
    pay("支付成功，实际支付￥1,108.50，收款方：瑞幸咖啡", 1108.5, 0, "餐饮")
    skip("订单列表\n当前状态：已付款\n实付金额：¥18.00")
    skip("订单详情\n当前状态：已付款\n实付金额：¥18.00\n交易已关闭")
    skip("支付成功\n商品名称：话费充值 ¥100.00")
    skip("支付成功\n商户名称：瑞幸咖啡 ¥16.50起")
    skip("支付成功，实付金额￥18,1，收款方：瑞幸咖啡")
    val grid = "支付成功\n¥12.50\n商户名称\n因家电网"
    val gridPayment = PaymentReading.read(wx, grid).payment
    verify(gridPayment?.merchant == "国家电网" && gridPayment.category == "居住", "电网误识别")
    verify(PaymentReading.read(wx, "$grid\n商品说明：新能源汽车充电费").payment?.category == "交通", "电网充电")
    val rent = "待对方确认收款\n¥88.88\n转账说明：本月房租"
    val outgoing = PaymentParser.parseScreen(wx, rent)
    verify(outgoing?.category == "居住" && outgoing.basis == "转账用途" && !outgoing.note.contains("房租") &&
        outgoing.merchant == null && outgoing.type == 0, "转账说明只用于分类 $outgoing")
    pay("转账成功\n¥18.58\n转账备注\nAA饭费", 18.58, 0, "餐饮", ali)
    pay("转账成功\n¥18.58\n转账备注：小甲", 18.58, 0, "转账")
    skip(rent.replace("待对方", "待你"))
    skip("转账成功\n转账备注：车费88元")
    verify(PaymentNotice.parseAt(ali, "支付宝", "转账成功18元，转账备注：AA饭费", now)?.category == "餐饮", "通知转账用途")
    pay("支付成功\n实付¥16.90\n已优惠3.00元\n商品说明：咖啡", 16.9, 0, "餐饮")
    pay("微信支付\n付款成功\n￥18.50\n收款方：瑞幸咖啡\n猜你喜欢\n¥8.80", 18.50, 0, "餐饮")
    pay("交易详情\n+88.00\n已收款\n微信转账", 88.0, 1, "转账")
    pay("已收到商家退款\n本次退款金额：¥13.00\n原支付金额：¥149.00", 13.0, 1, "退款")
    pay("充值成功\n支付成功\n实付：¥98.00\n商品名称：100元话费充值", 98.0, 0, "通讯", ali)
    pay("代付成功\n我替朋友代付\n商品说明：鲜花\n实付：¥98.00", 98.0, 0, "人情", tb)
    pay("你已帮好友代付成功\n商家名称：瑞幸咖啡\n实付：¥15.00", 15.0, 0, "餐饮", ali)
    pay("支付成功\n商品说明\n100元话费充值\n实付金额：¥98.00", 98.0, 0, "通讯", ali)
    pay("退款成功\n商品名称\n100元话费充值\n实退金额：¥93.00", 93.0, 1, "退款", ali)
    pay("支付成功\n商品名称：100元话费充值\n¥98.00\n¥10优惠券已发放", 98.0, 0, "通讯", ali)
    pay("支付成功\n实付：¥21.00\n交易单号：420000000111222333\n商户订单号：210000000111222334", 21.0, 0, "其他")
    pay("支付成功\n实付：¥21.00\n交易单号：420000000111222333\n交易单号：420000000111222333", 21.0, 0, "其他")
    pay("支付成功\n¥21.00\n商户名称：甲乙科技有限公司\n门店名称：瑞幸咖啡\n付款金额：¥21.00", 21.0, 0, "餐饮")
    pay("支付成功\n商品名称：收款成功语音播报器\n实付：¥38.00", 38.0, 0, "其他")

    // 计划扣款和账单汇总也会带有金额和卡尾号。
    for (text in listOf(
        "您尾号1234的账户明日扣款33元", "您尾号1234的账户计划扣款人民币33元",
        "您尾号1234的账户将扣款33元，请保持余额充足", "您尾号1234的账户拟扣款人民币33元",
        "您尾号1234的信用卡本月消费人民币33元", "您尾号1234的银行卡上次支出33元",
        "您尾号1234的银行卡支出33元，收支方向：收入",
        "您的账户尾号1234，交易类型：支出，交易金额：+33.00元",
        "您尾号1234的银行卡消费人民币33元，交易被拒绝"
    )) skipNotice(bank, "交易提醒", text)
    skipNotice(wx, "微信支付", "你已收到一笔转账88元，请及时收款")
    skipNotice(wx, "微信支付", "你已收到一笔转账88元，请在24小时内收款")
    skipNotice(ali, "支付宝", "你已支付18元，交易方向：收入")
    skipNotice(wx, "微信支付", "支付成功18元，交易已作废")
    skipNotice(bank, "交易提醒", "您尾号1234的账户于2026年12月31日支出33元")
    skipNotice(bank, "刷卡有礼", "您尾号1234的信用卡消费88元，立享双倍积分")
    verify(PaymentNotice.parseAt(bank, "交易提醒", "您尾号1234的借记卡支出人民币33元，余额299元", now)?.amount == 33.0,
        "真实动账未能与余额和卡尾号区分")
    verify(PaymentNotice.parseAt(bank, "交易提醒", "您尾号1234的借记卡支出人民币33元，交易方向：支出", now)?.amount == 33.0,
        "与交易方向一致的真实支出")
    verify(PaymentNotice.parseAt(wx, "微信支付", "你已收到一笔转账88元，已到账", now)?.type == 1, "确认到账后的转账")
    verify(PaymentNotice.parseAt(bank, "交易提醒", "您尾号1234的借记卡支出人民币33元，如果非本人操作请联系客服", now)?.amount == 33.0,
        "安全提示不应遮挡真实扣款")

    for ((stamp, old) in listOf(
        "支付时间：昨天 21:31" to true, "交易时间：2026/12/31 20:01:02" to true,
        "付款时间：2027-1-1 10:25:28" to true, "付款时间：2027-1-1 10:25:31" to false,
        "支付时间：12月31日 10:25" to true, "支付时间：今天 10:28:25" to false,
        "支付时间：2026年12月3日 11:20:15\n本次退款到账时间：2027年1月1日 10:28:00" to false
    )) verify(PaymentParser.isHistoricalResult(stamp, now) == old, "时间窗口 $stamp")

    check(bad.isEmpty()) { "Boundary: " + bad.size + " / $n failed\n" + bad.joinToString("\n") }
    println("Boundary: $n checks passed")
}
