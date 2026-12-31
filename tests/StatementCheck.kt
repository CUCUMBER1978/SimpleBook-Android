import com.simplebook.parser.PaymentEvidence
import com.simplebook.parser.StatementParser as Parser
import com.simplebook.parser.StatementFiles
import java.util.GregorianCalendar
import java.nio.charset.Charset

/** 所有交易和个人信息都是测试用的合成值。 */
fun main() {
    val now = GregorianCalendar(2027, 0, 1, 8, 0, 0).timeInMillis
    val whenPaid = GregorianCalendar(2026, 11, 31, 19, 8, 16).timeInMillis
    val timestamp = "2026-12-31 19:08:16"
    val id = "420000123456789012345678901"
    val wx = "交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注".split(',')
    val ali = "交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注".split(',')
    val old = "交易号,商家订单号,交易创建时间,付款时间 ,最近修改时间,交易来源地,类型,交易对方,商品名称 ,金额（元）,收/支,交易状态 ,服务费（元）,成功退款（元）,备注,资金状态".split(',')
    fun wechat(kind: String = "商户消费", amount: String = "¥12.30", time: String = timestamp,
               peer: String = "瑞幸咖啡", item: String = "美式咖啡", direction: String = "支出",
               status: String = "支付成功", number: String = id) =
        listOf(time, kind, peer, item, direction, amount, "交通银行储蓄卡(5678)", status, number, "MG123456789001", "客户测试")
    fun alipay(kind: String = "交通出行", amount: String = "7.40", peer: String = "美团", item: String = "共享单车",
               direction: String = "支出", status: String = "交易成功") =
        listOf(timestamp, kind, peer, "test@example.com", item, direction, amount, "余额宝", status, "$id\t", "PO123456789002", "备注：工资入账")
    val legacy = listOf(id, "123456789009", "2026-10-30 13:00:00", timestamp, timestamp, "其他", "消费",
        "京东大药房", "感冒药", "20.30", "支出", "交易成功", "0.00", "0.00", "示例", "已支出")
    fun List<String>.with(i: Int, text: String) = toMutableList().apply { set(i, text) }
    val errors = mutableListOf<String>()
    var count = 0
    fun verify(ok: Boolean, label: String) {
        count++
        if (!ok) errors.add("#$count $label")
    }
    fun expect(row: List<String>, category: String, type: Int = 0, head: List<String> = wx, value: Double = 12.3) {
        val result = Parser.parse(listOf(head, row), now)
        val info = result?.entries?.singleOrNull()?.payment
        verify(info != null && info.type == type && info.category == category && info.amount == value &&
            info.source == if (head == wx) "微信" else "支付宝", "$row -> $category / $value / $type, 结果 $info")
    }
    fun reject(row: List<String>, head: List<String> = wx) {
        val result = Parser.parse(listOf(head, row), now)
        verify(result != null && result.entries.isEmpty() && result.skipped == 1, "应跳过 $row，实际 $result")
    }

    val batch = checkNotNull(Parser.parse(List(16) { listOf("说明") } + listOf(wx, wechat(), wx, wechat(status = "退款中")), now))
    val info = batch.entries.single().payment
    verify(batch.source == "微信" && batch.skipped == 1 && batch.entries.single().time == whenPaid, "表头前的说明行或重复分页")
    verify(info.merchant == "瑞幸咖啡" && info.note == "瑞幸咖啡 ¥12.30", "商家备注 $info")
    verify(info.reference != null && info.reference == PaymentEvidence.reference("交易单号：$id", info), "屏幕同单去重凭据")
    verify(id !in info.toString() && "5678" !in info.toString() && "客户测试" !in info.toString(), "私密字段")
    expect(wechat(), "餐饮")
    expect(wechat(peer = "美团", item = "医院挂号"), "医疗")
    expect(wechat(peer = "美团", item = "公交地铁乘车码"), "交通")
    expect(wechat(peer = "永辉超市", item = "水果"), "购物")
    expect(wechat(peer = "京东", item = "话费充值"), "通讯")
    expect(wechat(peer = "国家电网", item = "电费"), "居住")
    expect(wechat(peer = "新华书店", item = "教材"), "教育")
    expect(wechat(peer = "腾讯视频", item = "视频会员"), "娱乐")
    expect(wechat(kind = "转账", peer = "测试用户", item = "午饭", status = "朋友已收钱"), "转账")
    expect(wechat(kind = "转账", direction = "收入", status = "已收钱"), "转账", 1)
    expect(wechat(kind = "微信红包（单发）", status = "已被领取"), "人情")
    expect(wechat(kind = "微信红包（群红包）", direction = "收入", status = "已存入零钱"), "红包", 1)
    expect(wechat(kind = "商户消费-退款", direction = "收入", status = "退款成功"), "退款", 1)
    expect(wechat(kind = "二维码收款", direction = "收入", status = "已收款"), "转账", 1)
    expect(wechat(kind = "工资", direction = "收入", status = "已存入零钱"), "工资", 1)
    expect(wechat(kind = "亲属卡交易", direction = "收入", status = "交易成功"), "其他收入", 1)
    expect(alipay(), "交通", head = ali, value = 7.40)
    expect(alipay("餐饮美食", peer = "测试用户", item = "普通商品"), "餐饮", head = ali, value = 7.40)
    expect(alipay("日用百货", peer = "测试用户", item = "手机话费充值"), "通讯", head = ali, value = 7.40)
    expect(alipay("转账红包", peer = "测试用户", item = "转账"), "转账", head = ali, value = 7.40)
    expect(alipay("收入", peer = "测试用户", item = "工资发放", direction = "收入"), "工资", 1, ali, 7.40)
    expect(alipay("餐饮美食", direction = "收入", status = "退款成功"), "退款", 1, ali, 7.40)
    expect(legacy, "医疗", head = old, value = 20.30)
    verify(Parser.parse(listOf(old, legacy), now)?.entries?.singleOrNull()?.time == whenPaid, "旧表按付款时间入账")
    reject(legacy.with(13, "1.00"), old)
    reject(legacy.with(15, "已收入"), old)
    reject(legacy.with(15, "已退款"), old)
    reject(legacy.with(3, ""), old)

    for (amount in listOf("￥12.30", "12.3元", "CNY12.30", "-¥12.30", "－１２．３０", "人民币 12.30"))
        expect(wechat(amount = amount), "餐饮")
    expect(wechat(amount = "¥1,234.56"), "餐饮", value = 1234.56)
    expect(wechat(amount = "999999.99"), "餐饮", value = 999999.99)
    for (bad in listOf("", "¥0", "0.00", "¥-4", "+¥1.00", "12.345", "1,00.00", "1.23元 4元", "NaN", "1e2", "1000000",
        "1,000,000", "USD 7.49", "¥8.00美元", "12.3\n2.3", "=SUM(10)", "€19.99")) reject(wechat(amount = bad))
    reject(wechat(direction = "收入", status = "已到账", amount = "-8.00"))
    for (time in listOf("2026/12/31 19:08:16", "2026.12.31 19:08", "2026-12-31 19:08:16.0", "2026-01-02 1:04"))
        expect(wechat(time = time), "餐饮")
    for (time in listOf("2026-02-29 10:11:44", "2026-04-31 00:00:00", "2026-10-05 24:51:21", "2027-01-01 08:00:01",
        "2099-01-01 00:00:00", "2026-12-30", "今早", "2026-12/31 10:10:06", "12345", "99999", "1E10", "000", ""))
        reject(wechat(time = time))
    val excel = Parser.parse(listOf(wx, wechat(time = "39448.25")), now)
    verify(excel?.entries?.singleOrNull()?.time == GregorianCalendar(2008, 0, 1, 6, 0, 0).timeInMillis, "Excel 日期换算")
    val zone = java.util.TimeZone.getDefault()
    try {
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("America/New_York"))
        for ((serial, expected) in listOf("46089.5" to GregorianCalendar(2026, 2, 8, 12, 0, 0),
                "46327.5" to GregorianCalendar(2026, 10, 1, 12, 0, 0))) {
            val date = Parser.parse(listOf(wx, wechat(time = serial)), now)?.entries?.singleOrNull()?.time
            verify(date == expected.timeInMillis, "夏令时切换日的 Excel 日期 $serial")
        }
    } finally {
        java.util.TimeZone.setDefault(zone)
    }
    for (direction in listOf("不计收支", "中性交易", "不计入收支", "其他", "/", "", "支出/收入"))
        reject(wechat(direction = direction))
    for (status in listOf("等待付款", "已关闭", "已全额退款", "已退款", "已部分退款", "待收款", "支付失败", "交易关闭",
        "已取消", "已撤销", "已撤回", "退款成功", "已到账", "已存入零钱", "已收款", "支付成功后可领券", "", "支付成功\n待处理"))
        reject(wechat(status = status))
    for (kind in listOf("信用卡还款", "花呗还款", "充值提现", "零钱提现", "零钱充值", "理财通", "贷款发放", "转账到本人银行卡",
        "余额宝-转入", "余额宝-转出", "已冻结", "中性交易", "转账退款", "商户消费-退款", "本人账户互转"))
        reject(wechat(kind = kind))
    reject(alipay(status = "交易关闭", direction = "收入"), ali)
    reject(alipay(status = "退款成功", direction = "不计收支"), ali)
    val fullRefund = alipay("退款", item = "退款-共享单车", direction = "不计收支", status = "退款成功")
        .with(0, "2026-12-31 19:09:17").with(9, "${id}_202612319001\t")
    reject(fullRefund, ali)
    for (rows in listOf(listOf(alipay(), fullRefund), listOf(fullRefund, alipay()),
            listOf(alipay(), fullRefund.with(1, "交通出行").with(9, "${id}-R01")))) {
        val result = Parser.parse(listOf(ali) + rows, now)
        verify(result != null && result.entries.isEmpty() && result.skipped == 2, "同单全额退款应成对跳过")
    }
    val second = alipay().with(9, id + "2")
    val paired = Parser.parse(listOf(ali, second, fullRefund, alipay()), now)
    val retained = Parser.parse(listOf(ali, second), now)?.entries?.singleOrNull()
    verify(retained != null && paired != null && paired.entries.singleOrNull() == retained && paired.skipped == 2, "保留其他同额支付")
    for (other in listOf(fullRefund.with(6, "3.70"), fullRefund.with(6, "7.41"), fullRefund.with(6, "-7.40"),
            fullRefund.with(9, id), fullRefund.with(9, id + "202612319001"), fullRefund.with(9, "${id}3_001"),
            fullRefund.with(9, "").with(10, "${id}_001"), fullRefund.with(0, "2026-12-31 19:08:15"),
            fullRefund.with(0, "2027-01-01 09:00:00"), fullRefund.with(8, "退款处理中"),
            fullRefund.with(4, "退款-共享单车\n退款失败"), fullRefund.with(5, "支出"))) {
        val result = Parser.parse(listOf(ali, alipay(), other), now)
        verify(result != null && result.entries.singleOrNull()?.payment?.type == 0 && result.skipped == 1, "不能误抵扣 $other")
    }
    val split = fullRefund.with(9, "${id}_002").with(6, "3.70")
    for (other in listOf(fullRefund, fullRefund.with(6, "3.70"))) {
        val result = Parser.parse(listOf(ali, split, alipay(), other), now)
        verify(result != null && result.entries.singleOrNull()?.payment?.amount == 7.4 && result.skipped == 2, "多笔退款不合并、不吞原单")
    }
    for (number in listOf(fullRefund[9], "${id}_003", id)) {
        val credited = Parser.parse(listOf(ali, alipay(), fullRefund, fullRefund.with(5, "收入").with(9, number)), now)
        verify(credited != null && credited.entries.map { it.payment.type } == listOf(0, 1) &&
            credited.skipped == 1, "另列退款收入不重复抵扣")
    }
    val foreign = Parser.parse(listOf(ali + "币种", alipay() + "CNY", fullRefund + "USD"), now)
    verify(foreign != null && foreign.entries.singleOrNull()?.payment?.type == 0 && foreign.skipped == 1, "不同币种不抵扣")
    val transfer = Parser.parse(listOf(ali, alipay("转账红包", item = "转账"), fullRefund), now)
    verify(transfer?.entries?.singleOrNull()?.payment?.category == "转账", "不抵扣转账")
    val wxRefund = wechat(kind = "商户消费-退款", direction = "不计收支", status = "退款成功", number = "${id}_001")
    verify(Parser.parse(listOf(wx, wechat(), wxRefund), now)?.entries?.size == 1, "微信不套用支付宝退款单号规则")
    expect(alipay(), "交通", head = ali, value = 7.40)
    reject(wechat(peer = "商户名\n张三"))
    reject(wechat(item = "咖啡\n支付失败"))
    reject(wechat() + "第二笔金额")
    reject(wechat() + "USD", wx + "币种")
    reject(wechat(direction = "收入", status = "支付成功"))
    for (peer in listOf("王小明", "顾客(*明)", "某某@公司", "张三12345677890便利店", "收件人张三",
        "微信用户", "用户名：某某", "测试人 123 4567 8910")) {
        val person = Parser.parse(listOf(wx, wechat(peer = peer, item = "手机话费充值")), now)?.entries?.singleOrNull()?.payment
        verify(person != null && person.merchant == null && peer !in person.toString() && person.category == "通讯", "隐私 $peer -> $person")
    }
    for (head in listOf(emptyList(), listOf("金额", "时间"), wx + "金额", ali + "收/支", old - "交易号", wx - "商品",
        wx.with(5, "金额(USD)"), ali.with(8, "备注"))) verify(Parser.parse(listOf(head, wechat()), now) == null, "异常头部 $head")
    verify(Parser.parse(listOf(wx, wechat(), ali, alipay()), now) == null, "不同钱包拼表")
    val consistent = Parser.parse(listOf(wx, wechat(), wechat(), wechat(number = id + "2")), now)
    verify(consistent?.entries?.size == 3 && consistent.skipped == 0, "同额不同单号不得混为一谈")
    for (other in listOf(wechat(amount = "14.55"), wechat(time = "2026-12-31 19:09:16"),
        wechat(kind = "转账", status = "已收款", direction = "收入"))) {
        val conflict = Parser.parse(listOf(wx, wechat(), other, wechat(number = id + "2")), now)
        verify(conflict?.entries?.size == 1 && conflict.skipped == 2, "同一交易号出现歧义 $conflict")
    }
    expect(wechat().with(10, "交易状态"), "餐饮")
    expect(wechat(peer = "某用户", item = "商品名称：话费充值"), "通讯")
    for (kind in listOf("工资收入", "转入", "二维码收款", "转账收入", "收到红包", "花 呗 还 款",
        "借呗-借钱", "微粒贷", "银行卡-转入", "余额宝 - 转出")) reject(wechat(kind = kind))
    for (kind in listOf("转出", "转账支出", "发红包", "支出"))
        reject(wechat(kind = kind, direction = "收入", status = "交易成功"))
    val forged = Parser.parse(listOf(wx, wechat(peer = "测试用户", item = "商户名称：测试用户")), now)
    verify(forged?.entries?.singleOrNull()?.payment?.merchant == null, "商品说明不能把个人昵称伪装成店名")
    val yuan = Parser.parse(listOf(wx.with(5, "金额（人民币元）"), wechat()), now)
    verify(yuan?.entries?.singleOrNull()?.payment == info, "人民币元金额别名")
    for (column in listOf("交易号", "支付宝交易号")) expect(alipay(), "交通", head = ali.with(9, column), value = 7.40)
    verify(Parser.parse(listOf(wx.with(8, "微信支付交易单号"), wechat()), now)?.entries?.singleOrNull()?.payment == info,
        "微信支付交易单号别名")
    expect(wechat(kind = "发出红包", status = "对方已领取"), "人情")
    expect(alipay(kind = "餐饮美食", item = "退款：测试商户", direction = "收入"), "退款", 1, ali, 7.40)
    reject(wechat(time = "٢٠٢٦-١٢-٣١ ١٨:١٥:١٢"))
    reject(wechat(amount = "١٢.٥٠"))
    for (charset in listOf(Charsets.UTF_8, Charset.forName("GB18030"))) {
        val csv = "支付宝账单\r\n" + ali.joinToString(",") + ",\r\n" + alipay().joinToString(",") + ",\r\n"
        val table = StatementFiles.rows(csv.toByteArray(charset).inputStream())
        val payment = Parser.parse(table, now)?.entries?.singleOrNull()?.payment
        verify(payment != null && payment.category == "交通" && payment.reference != null &&
            !payment.toString().contains("example.com"), "$charset 编码")
    }
    val seed = kotlin.random.Random(319)
    repeat(500) {
        val order = wx.indices.shuffled(seed)
        val parsed = Parser.parse(listOf(order.map(wx::get), order.map(wechat()::get)), now)
        verify(parsed?.entries?.singleOrNull()?.payment == info, "乱序表头 $order")
    }
    check(errors.isEmpty()) { "Statement: failed " + errors.size + " / $count\n" + errors.take(12).joinToString("\n") }
    println("Statement: $count checks passed")
}
