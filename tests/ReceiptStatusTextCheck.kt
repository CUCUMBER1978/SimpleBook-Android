import com.simplebook.parser.PaymentParser
import com.simplebook.parser.PaymentReading
import com.simplebook.parser.ReceiptStatusText

/** 只用人工合成回执的 OCR 文本。覆盖两次识图中任一遍丢失状态反证的情况。 */
fun main() {
    val source = "screenshot"
    var checks = 0
    val errors = mutableListOf<String>()
    fun verify(condition: Boolean, message: String) {
        checks++
        if (!condition) errors += "#$checks " + message.replace('\n','/')
    }
    fun read(text: String) = PaymentReading.read(source, text)
    fun pair(a: String, b: String) = PaymentReading.imageResult(source, read(a), read(b))?.payment
    fun blocked(text: String, fixed: String) {
        verify(ReceiptStatusText.correct(text) == fixed, "字段纠正错误 $text")
        verify(read(text).payment == null, "反证仍被记账 $text")
    }

    // 实际 OCR 读过的三种合成图。另一遍读丢反证，不能转为一笔成功交易。
    for ((damaged, clean) in listOf(
        "支付成功\n¥54.12\n当前状态\n米扣款" to "支付成功\n¥54.12",
        "退款成功\n+¥28,58\n当前状态\n退款来到账\n退款全额\n28.58元" to "退款成功\n+¥28.58",
        "支付成功\n¥100.00\n商品说明\n余额布值" to "支付成功\n¥100.00"
    )) {
        verify(read(clean).payment != null, "对照组无效 $clean")
        verify(pair(clean,damaged) == null, "第二遍发现反证 $damaged")
        verify(pair(damaged,clean) == null, "第一遍发现反证 $damaged")
    }

    for (wrong in "米禾来末") {
        val debit = "支付成功\n¥54.12\n当前状态\n" + wrong + "扣款"
        blocked(debit, debit.replace(wrong,'未'))
        val refund = "退款成功\n+¥28,58\n退款状态：退款" + wrong + "到账\n退款金额：28.58元"
        blocked(refund, refund.replace(wrong,'未'))
        val closed = "交易成功\n¥34.55\n订单状态:交品" + wrong + "完成"
        blocked(closed, closed.replace("交品" + wrong, "交易未"))
    }
    for ((raw, fixed) in listOf(
        "商品说明\n余额布值" to "商品说明\n余额充值",
        "商品说明:余额充直" to "商品说明:余额充值",
        "充值类型：零钱布值" to "充值类型：零钱充值",
        "交品类型\n余额充值直" to "交品类型\n余额充值",
        "商品名称：余額布值" to "商品名称：余额充值",
        "余额布值成功" to "余额充值成功",
        "订单状态:已作度" to "订单状态:已作废",
        "当前状态：交吊未完成" to "当前状态：交易未完成",
        "当前状态\n交晶已关闭" to "当前状态\n交易已关闭",
        "预搜权成功" to "预授权成功",
        "  当前状态：米扣款  \r\n" to "  当前状态：未扣款  \r\n"
    )) {
        val head = "支付成功\n¥100.00\n"
        blocked(head + raw, head + fixed)
    }

    val tail = "\n商家名称：星巴克\n支付方式：储蓄卡"
    for (head in listOf("交品详情\n交品成功\n¥6.70", "交品成功\n￥6,70",
        "交易明细\n¥6.70\n交晶成功", "交品详情\n交吊成功\n¥6.70",
        "交易详情\n¥6.70\n当前状态：交品成功","交品明细\n￥6.70\n当前状态\n交品成功")) {
        val text = head + tail
        val exact = text.replace(Regex("交[品晶吊]成功"),"交易成功")
        verify(ReceiptStatusText.correct(text) == exact, "只能改回执标题 $text")
        val info = read(text).payment
        verify(info != null && info.type == 0 && info.amount == 6.70 && info.category == "餐饮", "有佐证的成交 $text")
        verify(PaymentParser.parseScreen(source, text) == null, "无障碍节点不能用图片纠错 $text")
    }
    val phone = "交易详情\n布值成功\n¥49.98\n商品说明\n手机话费充值\n实付金额：49.98元\n支付方式：储蓄卡"
    verify(read(phone).payment?.category == "通讯", "话费充值应有商品和本次实付佐证")
    verify(read(phone.replace("手机话费充值","余额布值")).payment == null, "余额充值不能转为消费")
    verify(read(phone.replace("实付金额：49.98元\n","")).payment == null, "缺少实付不补成功")

    val row = "交品成功\n¥6.70"
    for (raw in listOf(
        row, row + "\n商户名称：星巴克", row + "\n支付方式：储蓄卡",
        row + "\n商户名称\n已优惠\n¥1.00\n支付方式：银行卡", row + tail + "\n付款状态\n处理中",
        row + tail + "\n当前状态：已取消", row + tail + "\n审核状态\n未知",
        row + tail + "\n退款中", row + tail + "\n交易状态：失败", row + tail + "\n聊天记录",
        "交品咸功\n¥6.70" + tail, "支付戌功\n¥6.70" + tail, "交品成\n¥6.70" + tail,
        "交品成功后可领取\n¥6.70" + tail, "交品成功\n6.70" + tail, "交品成功\n+¥6.70" + tail,
        "交品成功\n$6.70" + tail, "交品成功\n¥6.OO" + tail,
        "商品名称\n" + row + tail, "备注：" + row + tail, "收款方\n" + row + tail,
        "商户名称：交品成功\n¥6.70" + tail, "订单备注\n交品成功\n¥6.70" + tail
    )) blocked(raw,raw)

    for (note in listOf("商户名称\n米扣款", "收款方：余额布值", "商品说明\n退款来到账",
        "用户备注：米扣款", "交易备注\n余额布值", "支付方式：余额", "商品名称：余额布值纪念卡")) {
        val raw = "支付成功\n¥16.90\n$note"
        verify(ReceiptStatusText.correct(raw) == raw, "不能改写非状态内容 $note")
    }
    check(errors.isEmpty()) { errors.joinToString("\n") }
    println("ReceiptStatusText: $checks checks passed")
}
