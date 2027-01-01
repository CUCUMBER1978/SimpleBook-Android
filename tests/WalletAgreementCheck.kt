import com.simplebook.parser.PaymentReading

/** 同一张合成的单笔回执，两种对比度各自提供完整或残缺的证据。 */
fun main() {
    var count = 0
    val failures = mutableListOf<String>()
    fun verify(condition: Boolean, label: String) {
        count++
        if (!condition) failures.add(label)
    }
    val wx = "com.tencent.mm"
    val ali = "com.eg.android.AlipayGphone"
    fun pair(pkg: String, first: String, second: String) =
        PaymentReading.imageResult(pkg, PaymentReading.read(pkg, first), PaymentReading.read(pkg, second))
    val refund = "保单详情\n清风超市\n+¥11.03\n当前状态\n退款已到账\n退款时间\n2025-07-21 11:25:01\n" +
        "原支付时间\n2025-07-20 15:20:00\n原支付金额\n¥45.00\n商品\n购物退款\n退款方式\n零钱"
    val clipped = refund.replace("退款已到账", "還款已到架").replace("¥45.00", "45.00")
    val debit = "账单详情\n滴滴出行\n-32.06\n当前状态\n交易成功\n交易时间\n2025年07月21日11:25:01\n" +
        "商品说明\n网约车行程\n商户全称\n滴滴出行\n支付方式\n储蓄卡"
    val dash = debit.replace("-32.06", "一32.06").replace("交易时间", "交晶时间")
    val receipt = "支付宝\n收款成功\n+¥468,28\n收款类型\n二维码收款\n实收金割颜\n468,28元\n" +
        "收款方式\n余额\n收款时间\n2025年07月21日11:25:01"
    val peer = receipt.replace("收款成功", "收款成").replace("实收金割颜", "实收金额")
        .replace("468,28元", "|468.28元")
    for (pkg in listOf(wx, ali, "screenshot")) {
        verify(pair(pkg, clipped, clipped)?.payment == null, "broken refund cannot prove arrival $pkg")
        verify(pair(pkg, dash, dash)?.payment == null, "two missing signs $pkg")
        val damaged = "交品详情\n收款成功\n+¥32.15\n收款全额\n32.75Tt\n已优惠\n¥1.00\n支付方式\n储蓄卡\n完成"
        val good = damaged.replace("32.75Tt","32.15元")
        verify(PaymentReading.read(pkg,good).payment?.amount == 32.15, "control $pkg")
        for (value in listOf("32.75Tt","32,75T","32.75テ","|32.75元","丨32.75元","0.00Tt")) {
            val bad = damaged.replace("32.75Tt",value)
            verify(PaymentReading.read(pkg,bad).payment == null, "damaged conflict $pkg $value")
            verify(pair(pkg,good,bad)?.payment == null, "second damaged conflict $pkg $value")
            verify(pair(pkg,bad,good)?.payment == null, "first damaged conflict $pkg $value")
        }
        verify(PaymentReading.read(pkg,damaged.replace("32.75Tt","32.15Tt")).payment?.amount == 32.15, "same $pkg")
        for (reverse in listOf(false, true)) {
            fun merge(a: String, b: String) = if (reverse) pair(pkg, b, a) else pair(pkg, a, b)
            val r = merge(refund, clipped)
            verify(r?.payment?.amount == 11.03 && r.payment.category == "退款" && r.payment.type == 1, "refund $pkg $reverse")
            verify(r?.historical == (pkg != "screenshot"), "refund history $pkg $reverse")
            for (bad in listOf(clipped.replace("11.03", "11.30"), clipped.replace("+¥", "-¥"),
                    clipped.replace("45.00", "5.00"), clipped.replace("原支付金额", "实收金额"),
                    clipped.replace("還款已到架", "退款处理中"), clipped + "\n退款失败",
                    clipped + "\n+¥23.21", clipped + "\nUSD", clipped + "\n已撤销")) {
                verify(merge(refund, bad)?.payment == null, "refund conflict $pkg $reverse $bad")
            }
            val clippedTwo = clipped.replace("還款已到架","還款已到张")
            verify(merge(refund,clippedTwo)?.payment?.amount == 11.03,"split 张 $pkg $reverse")
            verify(merge(refund,clippedTwo.replace("11.03","11.30"))?.payment == null,"split 张 conflict $pkg $reverse")
            val clippedThree = clipped.replace("還款已到架","還款已到条")
            verify(merge(refund,clippedThree)?.payment?.amount == 11.03,"split 条 $pkg $reverse")
            verify(merge(refund,clippedThree.replace("11.03","11.30"))?.payment == null,"split 条 conflict $pkg $reverse")
            verify(merge(clippedThree,clippedThree)?.payment == null,"no complete result $pkg $reverse")
            val d = merge(debit, dash)
            verify(d?.payment?.amount == 32.06 && d.payment.type == 0 && d.payment.category == "交通",
                "debit $pkg $reverse")
            for (bad in listOf(dash.replace("一32.06", "一32.60"), dash.replace("一32.06", "+32.06"),
                    dash + "\n待付款", dash + "\nUSD", dash + "\n已取消")) {
                verify(merge(debit, bad)?.payment == null, "debit conflict $pkg $reverse $bad")
            }
            val c = merge(receipt, peer)
            verify(c?.payment?.amount == 468.28 && c.payment.type == 1, "receipt $pkg $reverse")
            for (bad in listOf(receipt.replace("468,28元", "468,29元"), receipt.replace("+¥", "-¥"),
                    receipt.replace("收款成功", "收款中"), receipt + "\n收款失败",
                    receipt + "\nUSD", receipt + "\n交易关闭")) {
                verify(merge(bad, peer)?.payment == null, "receipt conflict $pkg $reverse $bad")
            }
        }
    }
    check(failures.isEmpty()) { "WalletAgreement: "+failures.size+"/"+count+" failed\n"+failures.take(8).joinToString("\n") }
    println("WalletAgreement: $count checks passed")
}
