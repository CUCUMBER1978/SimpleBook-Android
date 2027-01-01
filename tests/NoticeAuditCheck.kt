import com.simplebook.parser.PaymentNotice
import java.util.Calendar
import java.util.GregorianCalendar

/** 通知回归。模拟正常到账、授权/状态冲突、字段混淆与跨日送达，不需要通知读取权限。 */
fun main() {
    val wx = "com.tencent.mm"
    val ali = "com.eg.android.AlipayGphone"
    val up = "com.unionpay"
    val bank = "com.chinamworld.main"
    val now = GregorianCalendar(2027, Calendar.JANUARY, 1, 0, 1, 50).timeInMillis
    var count = 0
    val failures = mutableListOf<String>()
    fun expect(pkg: String, title: String, text: String, amount: Double, type: Int,
               category: String, merchant: String? = null) {
        val x = PaymentNotice.parseAt(pkg, title, text, now)
        count++
        if (x == null || x.amount != amount || x.type != type || x.category != category ||
            x.merchant != merchant || "尾号" in x.note || "备注" in x.note || "测试昵称" in x.note) {
            failures.add("$title / $text 应为 $amount $type $category $merchant，实际 $x")
        }
    }
    fun skip(pkg: String, title: String, text: String) {
        val x = PaymentNotice.parseAt(pkg, title, text, now)
        count++
        if (x != null) failures.add("$title / $text 不应入账，实际 $x")
    }
    for ((pkg,title) in listOf(wx to "微信支付", ali to "支付宝", up to "云闪付")) {
        expect(pkg, title, "您在新华书店消费人民币37.62元，交易成功", 37.62, 0, "教育", "新华书店")
        expect(pkg, title, "付款成功 | 商户全称：北京地铁 | 付款金额：4.30CNY | 已减免1.70元",
            4.30, 0, "交通", "北京地铁")
        expect(pkg, title, "转账已到账，金额：+¥26.13", 26.13, 1, "转账")
        expect(pkg, title, "转账金额：+26.13元，已到账", 26.13, 1, "转账")
        expect(pkg, title, "退款已完成，退款金额：+3.70元，原交易金额：69.80元", 3.70, 1, "退款")
        expect(pkg, title, "工资到账，金额：+¥7,168.08", 7168.08, 1, "工资")
        expect(pkg, title, "报销款已到账，金额：+26.11元", 26.11, 1, "其他收入")
        expect(pkg, title, "支付成功，实付金额：9.90元，商家：星巴克，备注：测试昵称转账成功",
            9.90, 0, "餐饮", "星巴克")
        for (bad in listOf(
            "扣款成功，金额：3.70元，扣款不成功", "付款成功4.30元，订单仅供参考",
            "您在新华书店消费37.62元", "您在新华书店消费37.62元，交易失败",
            "您在新华书店消费37.62元，交易成功，收支方向：收入",
            "商品名称：支付成功，金额：18.00元", "商户名称：付款成功，支付金额：18.00元",
            "支付成功，备注：已付款18.00元", "转账已到账，金额：-¥88.00",
            "报销款已到账，金额：+26.11元，收支类型：支出", "工资到账，金额：+100元，交易已作废",
            "退款已完成，金额：+18.00元，已退还给对方", "退款申请已完成，退款金额：¥18.00",
            "支付成功¥4.30/次", "支付成功¥4.30起", "支付成功¥4.3O", "支付成功¥4 30.00",
            "支付成功¥4.30～6.00", "支付成功¥4.30左右", "支付成功¥4.30USD",
            "支付成功¥4.30，交易时间：2026-12-31T23:20:01", "支付成功¥4.30，支付时间：23:32:23"
        )) skip(pkg, title, bad)
    }
    expect(wx, "微信支付", "红包已到账，金额：+¥6.58", 6.58, 1, "红包")
    expect(wx, "微信支付", "你发出的转账66元已原路退回", 66.0, 1, "退款")
    expect(wx, "微信支付", "支付成功，商品说明：100元话费充值，支付金额：96.75元，商家名称：中国移动",
        96.75, 0, "通讯", "中国移动")
    skip(wx, "微信收款助手", "工资到账，金额：+¥88.00")
    skip(wx, "普通朋友", "转账已到账，金额：+¥88.00")
    val prefix = "您尾号3716的借记卡"
    expect(bank, "动账通知", prefix + "收到转账人民币13.26元，可用余额208.80元", 13.26, 1, "转账")
    expect(bank, "动账通知", prefix + "收到一笔转账人民币13.26元，可用余额208.80元", 13.26, 1, "转账")
    expect(bank, "动账通知", prefix + "收入人民币¥6,801.23元，交易摘要：代发工资，账户余额8000元", 6801.23, 1, "工资")
    expect(bank, "动账通知", prefix + "发生一笔消费，交易金额：-18.38元，MCC：5812，余额100元", 18.38, 0, "餐饮")
    expect(bank, "动账通知", prefix + "于23:59:22消费ＣＮＹ１２．８０元，余额300元", 12.80, 0, "其他")
    expect(bank, "动账通知", prefix + "支出45元，交易时间：2026-12-31T23:59:52", 45.00, 0, "其他")
    for (bad in listOf(
        "收到转账人民币-13.26元", "收到一笔转账人民币13.26元，待确认收款", "收入人民币¥8.00元，交易方向：支出",
        "发生消费，交易金额：+8.60元", "发生一笔消费，交易金额：-20元，交易类型：收入",
        "于15:20:35支出人民币66.77元", "于23:58:49扣款人民币26.77元", "发生消费，交易金额：19.00元，已被撤销",
        "发生消费，交易金额：-19.00元，另消费三笔", "发生消费，交易金额：-19.00元，额度冻结",
        "收到转账人民币13.26元，利息收入1.88元", "收到转账人民币13.26元，验证码186388"
    )) skip(bank, "动账通知", prefix + bad)
    skip(bank, "动账通知", "消费人民币38.20元，商品名称：您的账户")
    check(failures.isEmpty()) { failures.joinToString("\n") + "\n失败 " + failures.size + " / $count" }
    println("Notice audit: $count passed")
}
