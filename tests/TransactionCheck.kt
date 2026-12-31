import com.simplebook.parser.PaymentParser
import com.simplebook.parser.PaymentReading
import java.util.Calendar
import java.util.GregorianCalendar

/** 只使用合成样本。可与 PaymentCheck.kt 在同一纯 JVM 模块编译。 */
fun main() {
    val wx = "com.tencent.mm"
    val ali = "com.eg.android.AlipayGphone"
    val union = "com.unionpay"
    var n = 0
    val failures = arrayListOf<String>()
    fun validate(ok: Boolean, detail: () -> String) {
        ++n
        if (!ok) failures += "#$n " + detail()
    }
    fun expect(text: String, amount: Double, category: String, type: Int = 1, pkg: String = wx, basis: String? = null) {
        val result = PaymentParser.parseScreen(pkg, text)
        validate(result != null && result.amount == amount && result.category == category && result.type == type &&
            result.basis.isNotBlank() && (basis == null || result.basis == basis) &&
            result.source == (PaymentParser.sources[pkg] ?: "截图导入") &&
            "小甲" !in result.note && "尾号" !in result.note && "订单编号" !in result.note &&
            (type == 0 && category !in listOf("转账", "人情") || category == "退款" || result.merchant == null)
        ) { "期望 $category $amount $type $basis，实际 $result\n$text" }
        validate(PaymentParser.resultHint(pkg, text)) { "缺少结果提示 $text" }
    }
    fun skip(text: String, pkg: String = wx) {
        val result = PaymentParser.parseScreen(pkg, text)
        validate(result == null) { "意外入账 $result\n$text" }
    }

    for (pkg in listOf(wx, ali, union, "screenshot")) {
        for (text in listOf(
            "收钱成功\n收钱金额：¥12.50", "收款码收款成功\n+12.50", "二维码收款\n收款到账\n12.50元",
            "收款成功\n收款金额12.50\n手续费0.20元\n账户余额123.00元", "转账成功\n+12.50",
            "交易成功\n收入\n交易类型：转账\n交易金额：12.50", "转账到账\n+￥12.50",
            "转入成功\n转入金额\n12.50", "交易详情\n+12.50\n当前状态：已收款\n微信转账",
            "小甲向你转账\n12.50元\n已存入零钱", "你已收款\n转账金额\n12.50",
            "微信转账\n¥12.50\n已收款\n已存入零钱", "微信转账\n¥12.50\n已存入零钱",
            "收到一笔转账\n+¥12.50\n已到账", "已收到来自小甲的转账\n+12.50元",
            "到账成功\n到账金额 12.50元\n收款账户：尾号1234"
        )) expect(text, 12.5, "转账", pkg = pkg, basis = "收款")
        expect("收款成功\n收款金额：50元\n手续费：1元\n实收金额：49元", 49.0, "转账", pkg = pkg)
        expect("工资已到账\n到账金额¥8,888.88\n账户余额¥23,000.00", 8888.88, "工资", pkg = pkg)
        expect("转账成功\n-12.50\n收款人：小甲", 12.5, "转账", 0, pkg)
        expect("交易成功\n交易方向：支出\n转账说明：小甲\n12.50元", 12.5, "转账", 0, pkg)
        expect("退款已到账\n退款金额¥0.01", 0.01, "退款", pkg = pkg)
        for (text in listOf(
            "收款成功\n-12.50", "收款成功\n+12.50\n交易方向：支出", "付款成功\n收支：收入\n¥12.50",
            "收入\n交易成功\n-12.50", "交易成功\n转账给小甲\n+12.50", "支付成功\n+12.50元",
            "转账成功\n到账金额12.50元", "收款成功\n¥10.00\n收款成功\n¥1.00", "待收款\n¥15.60",
            "已到账\n-20元", "到账金额¥8.00", "退款金额¥8.00", "付款码\n¥8.00",
            "收款码\n¥8.00", "交易详情\n+1.00", "交易成功时间\n¥8.00", "退款到账时间\n¥8.00",
            "对方已到账\n+12.50", "收款人已到账\n¥3.00", "退款成功\n已退还对方\n¥3.00"
        )) skip(text, pkg)
    }

    // 工资、报销、收益不能被付款人或收款银行卡的文字改变成消费。
    for (status in listOf("工资到账", "薪资已到账", "薪酬已入账", "年终奖到账", "工资发放成功", "绩效奖金已发放")) {
        expect("$status\n+2,500.00", 2500.0, "工资", basis = "工资")
    }
    expect("工资代发\n交易成功\n+3,000.00", 3000.0, "工资")
    expect("转账\n已到账\n转账备注：十二月工资\n+3888.88", 3888.88, "工资")
    expect("收款成功\n银行卡：工资卡\n¥12.50", 12.50, "转账")
    expect("报销款已到账\n+130.00", 130.0, "其他收入", basis = "报销")
    expect("利息到账\n¥0.03", 0.03, "其他收入", basis = "收益")
    expect("已到账\n￥105.50", 105.5, "其他收入", basis = "到账")
    expect("交易详情\n+18.00\n已入账", 18.0, "其他收入")
    expect("交易详情\n-18.00\n已入账\n商户名称：瑞幸咖啡", 18.0, "餐饮", 0)
    skip("已入账\n¥12.50")

    // 退款按本次实退，原付款金额、优惠、手续费、旧订单号都不能充当退款。
    for (status in listOf("退款成功", "退款已到账", "退费成功", "退款到账", "退款完成", "收到一笔退款", "已收到商家退款", "退款已原路退回")) {
        expect("$status\n退款金额\n¥9.99\n原支付金额：¥88.00\n订单编号：1234567890123456", 9.99, "退款")
    }
    expect("退款成功\n付款金额：¥168.00\n实付金额¥100.00\n退款金额：¥38.00\n实际退款金额：¥28.00\n优惠券退回 ¥10.00",
        28.0, "退款")
    expect("退款详情\n退款成功\n退款金额\n35.00\n实退现金\n33.20\n原交易金额\n199.00\n退款时间\n2026-09-10 19:25:11", 33.2, "退款")
    expect("退款成功\n订单金额：¥20.00\n退款金额：¥13.50\n实际到账金额¥12.00", 12.0, "退款")
    expect("退款到账\n退款金额\n0.01\n支付方式：余额宝\n商品：工资理财书籍", 0.01, "退款")
    expect("退款成功\n+¥16.88\n已退回至你的零钱", 16.88, "退款")
    expect("你发起的转账已退回\n¥8.00\n钱款已退回到你的零钱", 8.0, "退款")
    expect("微信转账\n对方已退还\n¥8.00", 8.0, "退款")
    expect("转账已退回\n+8.00", 8.0, "退款")
    expect("红包已退回\n退回金额：+¥8.00\n已退至你的零钱", 8.0, "退款")
    expect("微信红包\n已原路退回至你的零钱\n¥6.66", 6.66, "退款")
    for (text in listOf(
        "退款成功\n原支付金额：¥29.99", "退款成功\n实付金额\n¥19.99", "退款成功\n原订单金额¥19.99\n实退金额0.00",
        "退款成功\n退款金额¥18.00\n实退金额¥28.00", "退款成功\n退款金额¥19.00\n优惠券退回¥2.00",
        "退款成功\n退款金额¥19.00\n退款金额¥2.00", "退款成功\n退款金额-19.00", "退款成功\n-13.00\n退款金额13元",
        "支付成功\n退款成功\n¥10.00", "退款成功\n待到账\n¥3.00", "退款申请成功\n¥18.00",
        "原支付成功\n待退款\n¥18.00", "退款异常\n付款成功\n¥18.00", "退款已受理\n付款成功\n¥18.00",
        "退款处理中\n订单已支付\n¥18.00", "退款成功后资金将原路退还\n¥10.00",
        "转账\n已退还\n¥18.00", "你已退还\n微信转账\n+18.00", "你已退还给对方\n微信转账\n+18.00",
        "转账已退回给付款人\n+10.00", "红包已退回\n¥9.99", "红包已发出\n已过期\n¥8.00"
    )) skip(text)

    // 红包发出归人情，领取须有本人收到的证据；不能把支付优惠红包当成收入。
    for (text in listOf("发红包成功\n¥5.20", "红包发送成功\n红包金额5.20元", "微信红包已发出\n-5.20",
        "你已发送一个红包\n红包总金额：5.20", "支付成功\n微信红包\n¥5.20", "交易详情\n-5.20\n交易成功\n商品说明：微信红包"
    )) expect(text, 5.2, "人情", 0, basis = "发红包")
    expect("你领取了小甲的红包\n5.20元\n已存入零钱", 5.2, "红包", basis = "收红包")
    expect("红包已领取\n＋5.20元", 5.2, "红包")
    for (text in listOf("微信红包\n领取记录\n+5.20", "微信红包\n已领取\n-5.20", "红包已领取\n5.20元",
        "红包已发出\n+5.20", "活动红包已发出\n5.20元", "红包已发出\n领取记录\n¥5.20",
        "收到转账\n¥5.20\n待你确认收款", "收到转账\n¥5.20", "收到转账\n请确认收款\n+¥5.20",
        "转账给你\n¥5.20", "转账成功\n对方已收款\n5.20元"
    )) skip(text)

    // 本人划转与授信、还款不得虚增收支。支付工具名称不影响普通消费。
    for (context in listOf("余额宝转出", "余额充值", "零钱通转入", "转入零钱通", "微信零钱提现", "提现到账",
        "银行卡转入", "转账至本人银行卡", "本人账户互转", "充值到零钱", "银证转账", "理财赎回成功",
        "基金申购成功", "信用卡还款", "花呗还款", "贷款自动还款", "京东白条还款", "还款金额",
        "预授权冻结", "押金已冻结", "借款到账", "贷款发放成功", "不计入收支"
    )) {
        for (status in listOf("支付成功", "交易成功", "已到账")) skip("$status\n$context\n¥150.00", ali)
    }
    for (method in listOf("花呗", "银行信用卡", "余额宝", "零钱通", "京东白条", "交通银行借记卡")) {
        expect("支付成功\n¥8.00\n收款方：星巴克\n付款方式：$method", 8.0, "餐饮", 0, ali)
    }
    for (status in listOf("代扣成功", "续费成功", "已扣款", "扣费成功", "已成功扣费")) {
        expect("$status\n商品说明：腾讯视频会员\n扣费金额¥18.00", 18.0, "娱乐", 0, ali)
    }
    expect("缴费成功\n缴费项目：电费\n缴费金额：50元", 50.0, "居住", 0, ali)
    expect("话费充值成功\n充值金额：30.00", 30.0, "通讯", 0, ali)

    // 模板、疑问句、金额矛盾和多笔订单不得靠 OCR 的二次漏字变成成功交易。
    for (text in listOf(
        "支付成功截图\n¥9.80", "缴费成功后\n¥9.80", "支付成功教程\n¥9.80", "是否已经支付成功\n¥9.80",
        "收款成功了吗\n¥9.80", "交易记录\n已到账\n¥9.80", "收款列表\n收款成功\n¥9.80",
        "待支付\n支付成功\n¥9.80", "支付处理中\n支付成功\n¥9.80", "交易关闭\n支付成功\n¥9.80",
        "支付成功\n¥9.80\n退款中", "确认支付\n¥9.80", "支付成功\n¥9.80\n已取消", "先用后付\n支付成功\n¥9.80",
        "支付成功\n¥9.80\n已撤销", "商品已下单\n实付¥9.80", "已提交订单\n¥9.80", "预计到账\n9.80元",
        "红包奖励已到账\n¥9.80", "优惠券已到账\n¥9.80", "支付成功\n优惠¥9.80", "收款成功\n手续费¥9.80",
        "交易成功\n¥9.80\n¥3.00", "收款成功\n¥9.80\n收款成功\n¥3.00", "退费处理中\n¥9.80",
        "支付成功\n9.80美元", "支付成功\nUSD 9.80", "支付成功\n¥9.80日元", "支付成功\n订单号：123456789012345",
        "支付成功\n¥0.00", "退款成功\n¥0.00", "工资到账\n¥1,000,000.00"
    )) skip(text)
    val retry = PaymentReading.read(wx, "支付成功\n¥9.80")
    for (bad in listOf("待付款", "信用卡还款", "贷款已到账", "交易关闭", "订单取消", "退款处理中", "对方已收款")) {
        val first = PaymentReading.read(wx, "$bad\n¥9.80")
        validate(first.payment == null && first.retry(wx, retry).payment == null) { "二次识别丢失反证 $bad" }
    }
    for (pkg in PaymentParser.sources.keys) {
        skip("订单提交成功\n实付金额19.00", pkg)
        skip("交易取消\n¥19.00", pkg)
        validate(PaymentParser.parseScreen(pkg, "付款成功\n实付金额19.00")?.amount == 19.0) { "缺少来源 $pkg" }
    }
    skip("收款成功\n¥19.00", "com.unknown.wallet")
    skip("支付成功\n¥19.00", "com.unknown.shop")
    val now = GregorianCalendar(2027, Calendar.JANUARY, 1, 0, 2, 30).timeInMillis
    for ((stamp, old) in listOf(
        "支付时间：2026-12-31 23:59:29" to true, "支付时间：2026-12-31 23:59:30" to false,
        "收款时间：昨天 23:59" to false, "入账时间：昨天 23:58" to true, "退回时间：2026年12月30日 12:00" to true,
        "扣费时间：12月29日 08:00:00" to true, "交易时间：12-31 23:59:35" to false, "交易时间：12-31 23:59:20" to true,
        "支付时间：2026年11月28日" to true, "收款日期：2026年12月29日" to true, "交易日期：2027年1月1日" to false,
        "原支付时间：2026-10-01 08:00:00\n退款到账时间：今天00:02:00" to false,
        "预计到账时间：2026-08-20 10:53:55" to false, "下单时间：2026-01-01 12:00:00" to false,
        "交易时间：2026年02月30日 15:22:59" to false, "2026-12-28 01:01:12" to false
    )) validate(PaymentParser.isHistoricalResult(stamp, now) == old) { "历史判定 $stamp" }

    check(failures.isEmpty()) { "Failed ${failures.size} / $n\n" + failures.joinToString("\n") }
    println("Passed $n transaction checks")
}
