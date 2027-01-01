import com.simplebook.parser.*

fun main() {
    var n = 0
    fun expect(ok: Boolean, label: String) { check(ok) { label }; n++ }
    val wx = "com.tencent.mm"
    val jd = "com.jingdong.app.mall"
    val ali = "com.eg.android.AlipayGphone"
    val bare = checkNotNull(PaymentParser.parseScreen(wx, "支付成功\n¥12.50"))
    val first = "支付成功\n¥12.50\n交易单号：420001234500056789111111111"
    val second = first.dropLast(1) + "2"
    val ref = checkNotNull(PaymentEvidence.reference(first, bare))
    expect(ref.length == 40 && !ref.contains("4200012345"), "不存明文")
    expect(PaymentEvidence.reference(first.replace("：", "\n"), bare) == ref, "分行")
    expect(PaymentEvidence.reference(first, bare.copy(source = "支付宝")) != ref, "来源隔离")
    expect(PaymentEvidence.reference(first, bare.copy(category = "退款", type = 1)) == null, "退款不能复用原单")
    expect(PaymentEvidence.reference(first.replace("交易单号", "退款单号"), bare.copy(category = "退款", type = 1)) != null, "退款单号")
    expect(PaymentEvidence.reference(first + "\n" + second, bare) == null, "多笔")
    for (field in listOf("手机号", "卡号", "付款账号", "原订单号", "商户编号", "银联商户号", "备注", "退款单号")) {
        expect(PaymentEvidence.reference(first.replace("交易单号", field), bare) == null, field)
    }
    val withId = bare.copy(reference = ref)
    val screenshot = "微信支付\n$first"
    val scan = PaymentReading.read("screenshot", screenshot)
    val receipt = checkNotNull(scan.retry("screenshot", scan).payment)
    expect(receipt.source == "截图导入" && receipt.reference != null && receipt.reference != ref, "区分图片来源")
    expect(PaymentEvidence.receiptWallet(screenshot, receipt)?.reference == ref, "相同钱包凭据")
    expect(PaymentEvidence.receiptWallet("支付宝\n$screenshot", receipt) == null, "多个钱包标题")
    expect(PaymentEvidence.receiptWallet(first, receipt) == null, "没有钱包标题")
    expect(PaymentEvidence.receiptWallet("支付方式：微信支付\n$first", receipt) == null, "付款方式不证明来源")
    expect(PaymentEvidence.receiptWallet(screenshot, receipt.copy(reference = null)) == null, "未确认的图片编号")
    expect(PaymentEvidence.receiptWallet(screenshot, receipt.copy(reference = ref)) == null, "来源错误")
    val now = java.util.GregorianCalendar(2027, 0, 1, 10, 0, 0).timeInMillis
    val at = java.util.GregorianCalendar(2024, 1, 29, 20, 30, 1).timeInMillis
    val stamp = "付款时间：2024-02-29 20:30:01"
    for (s in listOf(stamp, "交易时间\n2024年2月29日 20：30：01", "支付成功时间:2024/2/29 20:30:01",
            "订单创建时间：2023-01-01 10:00:00\n$stamp", "$stamp\n$stamp"))
        expect(PaymentEvidence.receiptTime(s, receipt, now) == at, "回执时间 $s")
    for (s in listOf("今天 20:30", "支付时间：12月1日 14:30", "转账时间：昨天 20:00", "交易时间：2025年2月29日 19:00",
            "支付时间：2027-01-02 19:00", "原$stamp", "备注：$stamp", "$stamp\n交易时间：2024-01-02 12:30",
            "退款时间：2024年2月29日 20:30:01", "预计$stamp", "支付时间：2024年2月29日", "2024-02-29 20:30"))
        expect(PaymentEvidence.receiptTime(s, receipt, now) == null, "不可靠时间 $s")
    val refund = receipt.copy(type = 1, category = "退款")
    expect(PaymentEvidence.receiptTime(stamp, refund, now) == null, "不能把退款记回付款日")
    expect(PaymentEvidence.receiptTime("付款时间：2020-01-01 19:00\n本次退款到账时间：2024-02-29 20:30:01",
        refund, now) == at, "使用实际退款时间")
    val read = PaymentReading.read(wx, first)
    val finished = checkNotNull(read.completedAfterExit(wx, null, 1800L))
    expect(finished.amount == 12.5 && finished.type == 0, "返回商家前已经截取到的付款页")
    expect(read.completedAfterExit(wx, null, 5001L) == null, "不接收太晚的图片回调")
    expect(read.completedAfterExit(ali, null, 100L) == null, "不跨钱包挪用识别结果")
    expect(read.copy(historical = true).completedAfterExit(wx, null, 800L) == null, "旧支付凭证无效")
    expect(read.completedAfterExit(wx, read.copy(payment = withId), 800L) == null, "已入账节点无需再次提交")
    expect(read.completedAfterExit(wx, read, 800L)?.reference == ref, "保留节点文字中迟到的流水号")
    for (s in listOf("付款失败", "已取消", "订单关闭", "待支付", "收款成功\n¥12.50", "支付成功\n¥12.51",
                     "转账成功\n¥12.50", "¥12.50\n¥0.50"))
        expect(read.completedAfterExit(wx, PaymentReading.read(wx, s), 2500L) == null, "离开后的反证 $s")
    val shopDetails = PaymentReading.read(wx, "支付成功\n¥12.50\n商户名称：瑞幸咖啡")
    expect(shopDetails.completedAfterExit(wx, read, 1500L)?.category == "餐饮", "离开后补出商家")
    expect(PaymentReading.read(wx, "¥12.50").completedAfterExit(wx, null, 500L) == null, "仅金额不能记账")
    expect(read.retry(wx, PaymentReading.read(wx, first)).payment?.reference == ref, "两遍确认编号")
    expect(read.retry(wx, PaymentReading.read(wx, second)).payment?.reference == null, "不一致的图片编号")
    val node = PaymentReading("交易单号：420001234500056789111111111", null)
    expect(node.retry(wx, PaymentReading.read(wx, "支付成功\n¥12.50"), false).payment?.reference == ref, "从节点提取编号")
    val differentId = withId.copy(reference = PaymentEvidence.reference(second, bare))
    val coffee = withId.copy(merchant = "星巴克", category = "餐饮", basis = "商户", guessed = true)
    val book = withId.copy(merchant = "新华书店", category = "教育", basis = "商户", guessed = true)
    val changed = PendingPayment.Change.REPLACE
    val distinct = PendingPayment.Change.NEXT
    val kept = PendingPayment.Change.KEEP
    val updates = PendingPayment(bare)
    expect(updates.observe(withId, true) == kept && updates.info.reference == ref, "节点后补凭据")
    expect(updates.observe(coffee, true) == kept && updates.info.merchant == "星巴克", "节点后补店名")
    expect(updates.observe(coffee, true) == kept, "相同事件不重置等待")
    expect(updates.observe(book, true) == changed, "同号店名更新应重新等待")
    expect(updates.observe(book, false) == kept && updates.info.merchant == "星巴克", "图片不改节点店名")
    expect(updates.observe(differentId, true) == distinct, "同额快速付款但交易号不同")
    expect(updates.observe(differentId, false) == kept, "图片冲突不额外生成一笔")
    expect(updates.observe(coffee.copy(type = 1), true) == changed, "收支方向更正")
    expect(updates.observe(coffee.copy(amount = 11.28), true) == changed, "同号更新实付")
    expect(updates.observe(coffee.copy(amount = 11.28), false) == kept, "迟到的图片不得覆盖节点")
    expect(updates.observe(coffee.copy(source = "支付宝"), true) == distinct, "不同渠道")
    expect(updates.observe(coffee.copy(amount = 11.28, reference = null), true) == changed, "新帧丢失编号不重复记")
    expect(updates.observe(coffee.copy(amount = 11.28, reference = "order.abc"), true) == changed, "不同种类的编号不足以认定两笔")
    expect(PendingPayment(bare).observe(bare.copy(amount = 11.28), true) == changed, "无号加载折后价")
    val imageOnly = PendingPayment(withId, false)
    expect(imageOnly.observe(differentId, false) == distinct, "连续不同图像各含独立编号")
    expect(imageOnly.observe(book, true) == kept && imageOnly.info.merchant == "新华书店", "新节点确认图像")
    expect(imageOnly.observe(coffee, false) == kept && imageOnly.info.merchant == "新华书店", "已确认结果不被旧图改写")
    expect(PendingPayment(coffee, false).observe(book, true) == changed, "新节点取代旧图")
    expect(PendingPayment(coffee, false).observe(book, false) == changed, "图片逐步加载时仅保留最后候选")
    expect(PendingPayment(bare).observe(coffee, false) == kept, "图片仍可补全缺少的商户")

    val pending = PendingPayment(bare)
    expect(pending.merge(withId) && pending.info.reference == ref, "延迟加载凭据")
    expect(!pending.merge(bare.copy(reference = PaymentEvidence.reference(second, bare))), "等待时区分两笔同额")
    expect(!pending.merge(bare.copy(category = "转账")), "转账不能吞掉消费")
    expect(PaymentEvidence.differentReference(withId, bare.copy(reference = PaymentEvidence.reference(second, bare))), "两个交易号")
    expect(!PaymentEvidence.differentReference(withId, bare), "只有一个交易号")
    expect(!PaymentEvidence.differentReference(withId, bare.copy(reference = "merchant.abc")), "交易号与商家订单号")
    expect(PaymentEvidence.merchantKey("小米之家（城西店）") == PaymentEvidence.merchantKey("小米之家 (城西店)"), "全角")
    val checkout = "确认订单\n商家名称：京东大药房\n商品名称：感冒药\n应付金额：¥12.50\n提交订单"
    val trail = CheckoutTrail()
    expect(PaymentParser.parseScreen(jd, checkout) == null, "结算不入账")
    trail.observe(jd, checkout, 1000L)
    val purchase = trail.complete(bare, 12_000L)
    expect(purchase.category == "医疗" && purchase.basis == "结算页" && purchase.source == "微信" &&
        purchase.merchant == "京东大药房" && "感冒药" !in purchase.note, "跨应用补全 $purchase")
    expect(trail.complete(bare, 13_000L) == bare, "单次使用")
    val utility = checkNotNull(PaymentParser.parseScreen(wx, "支付成功\n¥12.50\n商户名称：国家电网"))
    val charge = "确认订单\n商家名称：国家电网\n商品名称：新能源车充电费\n应付金额：¥12.50"
    trail.observe(jd, charge, 1000L)
    expect(utility.category == "居住" && trail.complete(utility, 2000).category == "交通", "结算商品优先于同名商家")
    trail.observe(jd, charge, 1000L)
    expect(trail.complete(utility.copy(basis = "商品"), 2000).category == "居住", "不能覆盖支付页具体商品")
    for (text in listOf("已取消", "交易关闭", "支付失败", "放弃支付")) {
        trail.observe(jd, checkout, 0)
        trail.observe(wx, text, 1000)
        expect(trail.complete(bare, 2000) == bare, text)
    }
    for (text in listOf(checkout + "\n应付33.00元", checkout.replace("12.50", "2.5"), checkout + "\n支付密码",
            checkout + "\n按住说话", checkout + "\n商品名称：手机话费", checkout.replace("应付金额", "已优惠"),
            checkout.replace("确认订单", "浏览商品").replace("提交订单", "推荐"))) {
        trail.observe(jd, text, 0)
        expect(trail.complete(bare, 2000) == bare, text)
    }
    for (different in listOf(bare.copy(type=1, category="退款"), bare.copy(category="转账"),
            bare.copy(category="人情", basis="发红包"), bare.copy(merchant="瑞幸咖啡"),
            bare.copy(category="通讯", guessed=true, basis="商品"))) {
        trail.observe(jd, checkout, 0)
        expect(trail.complete(different, 2000) == different, "$different")
    }
    trail.observe(jd, checkout, 0)
    expect(trail.complete(bare, 45_001) == bare, "过期")
    trail.observe(ali, checkout, 0)
    expect(trail.complete(bare, 2000) == bare, "不同钱包")
    trail.observe(jd, checkout, 0)
    trail.observe(wx, "收银台\n应付金额：12.50", 600)
    expect(trail.complete(bare, 2000).category == "医疗", "钱包中间页")
    trail.observe(jd, checkout, 500)
    trail.observe(jd, "收银台\n应付金额：12.50", 600)
    expect(trail.complete(bare, 2000).category == "医疗", "同平台空白收银台")
    trail.observe(jd, checkout, 0)
    trail.observe(jd, "订单信息", 44_000)
    expect(trail.expiresAt == 45_000L && trail.complete(bare, 46_000) == bare && trail.expiresAt == 0L, "无关窗口不续期")
    val generic = bare.copy(merchant = "京东", guessed = true, basis = "平台", category = "购物")
    expect(generic.withDetailsFrom(purchase).merchant == "京东大药房", "平台补全")
    expect(purchase.copy(basis="记住的分类").withDetailsFrom(purchase.copy(category="购物", basis="商品")).category == "医疗", "个人规则")
    for ((note, category) in listOf("晚饭" to "餐饮", "地铁" to "交通", "水费" to "居住", "红包" to "人情",
        "京东大药房" to "医疗", "电话费充值" to "通讯", "电影院" to "娱乐", "买菜" to "购物"))
        expect(NoteCategory.suggest(note, 0) == category, "备注 $note -> " + NoteCategory.suggest(note, 0))
    for ((note, category) in listOf("当月工资" to "工资", "超市退款" to "退款", "领取红包" to "红包", "朋友转账" to "转账"))
        expect(NoteCategory.suggest(note, 1) == category, "备注 $note")
    println("Evidence: $n checks passed")
}
