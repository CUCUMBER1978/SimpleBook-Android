import com.simplebook.parser.PaymentParser
import com.simplebook.parser.PaymentReading
import com.simplebook.parser.ReceiptImageAmount

fun main() {
    var count = 0
    val failure = mutableListOf<String>()
    fun verify(ok:Boolean, name:String) {
        count++
        if (!ok) failure.add(name)
    }
    val wx = "com.tencent.mm"
    val ali = "com.eg.android.AlipayGphone"
    for (pkg in listOf(wx, ali, "screenshot")) {
        fun read(s:String) = PaymentReading.read(pkg, s)
        fun image(a:String,b:String) = PaymentReading.imageResult(pkg,read(a),read(b))?.payment
        fun purchase(n:String) = "付款成功\n$n\n收款商户\n肯德基\n已优惠\n¥1.00\n支付方式\n储蓄卡"
        for ((input, num) in listOf("448,19" to "48.19", "41,286.09" to "1286.09",
                "4108.40" to "108.40", "48,88" to "8.88","461.00" to "61.00")) {
            val raw = purchase(input)
            val actual = read(raw).payment
            verify(actual != null && read(raw).needsAmountCheck, "unmarked $input")
            verify(image(raw, raw) == null, "double misread $input")
            verify(image(raw, purchase("¥$num")) == null, "conflict $input")
            verify(ReceiptImageAmount.verified(raw, input, null) == raw, "no proof $input")
            verify(ReceiptImageAmount.verified(raw, input, num) == raw, "no unit $input")
            val verified = ReceiptImageAmount.verified(raw, input, "¥$num")
            verify(verified == purchase("¥$num") && read(verified).payment?.amount == num.toDouble(), "confirmed $input")
            val bare = read(raw).copy(verifiedBare = actual?.amount)
            verify(PaymentReading.imageResult(pkg, bare, read(raw))?.payment?.amount == actual?.amount, "real 4 $input")
            verify(PaymentReading.imageResult(pkg, bare, null)?.payment == null, "two reads still required $input")
            verify(image(raw, raw + "\n当前状态\n米扣款") == null, "denial remains $input")
        }
        for (missing in listOf("¥郑50","¥書50","¥书50","¥邦50")) {
            val raw = purchase(missing)
            for (invalid in listOf(null,"3.50","¥3.05","¥13.50","¥3.55","$3.50"))
                verify(ReceiptImageAmount.verified(raw,missing,invalid) == raw,"unsupported lost point $missing $invalid")
        }
        for ((input, expected) in listOf("¥郑50" to "3.50", "¥郑,50" to "3.50", "¥种2.00" to "42.00",
            "$23.61" to "23.61", "*56,08" to "56.08", "¥1,286.0" to "1286.09", "¥126.00O" to "126.00")) {
            val raw = purchase(input)
            verify(ReceiptImageAmount.verified(raw, input, "¥$expected") == purchase("¥$expected"), "agree $input")
            verify(ReceiptImageAmount.verified(raw, input, "¥333.33") == raw, "wrong pixels $input")
            verify(ReceiptImageAmount.verified(raw, input, expected) == raw, "no currency $input")
        }
        val disallowed = listOf("¥12.04","$12.04", "12.04","*12.04","-12.04","-¥12.04","412.04")
        for (amount in disallowed) {
            val raw = purchase(amount)
            for (proof in listOf("¥12.05","12.04","¥12.0","¥12","¥120.40","$12.04","¥12.04\n¥12.04")) {
                verify(ReceiptImageAmount.verified(raw, amount, proof) == raw, "must not change $amount $proof")
            }
        }
        verify(image(purchase("$12.04"),purchase("$12.04")) == null, "dollar")
        verify(image(purchase("¥12.04")+"\nUSD",purchase("¥12.04")) == null, "currency")
        verify(!ReceiptImageAmount.candidate("支付成功\n已优惠\n42.50", "42.50"), "coupon")
        verify(ReceiptImageAmount.verified("支付成功\n42.50\n42.50","42.50","¥2.50").contains("42.50"), "two values")
        verify(ReceiptImageAmount.verified("退款成功\n+423.50","+423.50","-¥23.50") == "退款成功\n+423.50", "opposite")
        verify(read("收款成功\n+¥428,27\n实收金额\n|428.27元").payment?.amount == 428.27, "net")
        verify(read("收款成功\n+¥428,27\n实收金额\n|429.27元").payment == null, "net mismatch")
        verify(image("支付成功\n48.19\n实付金额\n48.19元", "支付成功\n48.19\n实付金额\n48.19元")?.amount == 48.19, "peer")
        verify(image("支付成功\n¥448.19", "支付成功\n¥448.19")?.amount == 448.19, "real four")
        verify(read("支付成功\n¥46,70\n当前状态\n支付吋间\n2020-01-01 10:31:26")
            .historical == (pkg != "screenshot"), "live vs import")
    }
    val autopay = "星桥\n-16.00\n自动扣款成功\n支付时间\n2027年01月01日08:50:20\n付款方式\n余额\n商品说明\n星桥连续包月\n账单分类\n文化休闲"
    val service = PaymentParser.parseScreen(ali, autopay)
    verify(service?.merchant == "星桥" && service.category == "娱乐", "recurring service")
    verify(PaymentParser.parseScreen(ali,autopay.replace("星桥连续","无名连续"))?.merchant == null,"no repeated name")
    verify(PaymentParser.parseScreen(ali,autopay.replace("星桥","王*"))?.merchant == null,"hidden title")
    verify(PaymentParser.parseScreen(ali,autopay.replace("自动扣款成功","支付成功"))?.merchant == null,"ordinary bill")
    verify(PaymentParser.parseScreen(ali,autopay + "\n备注\n转账")?.merchant == null,"private title")
    val paidBill = "账单详情\n清风便利店\n-46.70\n当前状态\n支付成功\n支付时间\n2025-05-02 13:35:33\n商品\n日用百货\n支付方式\n零钱"
    val dashBill = paidBill.replace("-46.70", "一46.70")
    for (pkg in listOf(wx,ali,"screenshot")) {
        fun pair(a: String,b: String) = PaymentReading.imageResult(pkg, PaymentReading.read(pkg,a), PaymentReading.read(pkg,b))
        for ((a,b) in listOf(paidBill to dashBill, dashBill to paidBill)) {
            val r = pair(a,b)
            verify(r?.payment?.amount == 46.70 && r.payment.type == 0, "sign from peer")
            verify(r?.historical == (pkg != "screenshot"), "old sign")
        }
        verify(pair(dashBill,dashBill)?.payment == null, "no sign")
        verify(pair(paidBill,dashBill.replace("一46.70","一46.07"))?.payment == null, "sign mismatch")
        verify(pair(paidBill, dashBill + "\n已取消")?.payment == null, "sign and cancellation")
        verify(pair(paidBill.replace("-46.70","+46.70"),dashBill)?.payment == null,"other direction")
        verify(pair(paidBill,dashBill.replace("商品","附言"))?.payment == null,"not a receipt")
    }
    val posted = "先用后付\n-27.63\n当前状态\n支付成功\n支付时间\n2026-07-21 11:25:01\n商品\n先用后付\n收单机构\n财付通\n支付方式\n零钱\n账单服务"
    verify(PaymentParser.parseScreen(wx, posted)?.amount == 27.63, "settlement")
    verify(PaymentReading.read(wx, posted).historical, "old settlement")
    for ((noise,category) in listOf("星巴克" to "餐饮", "新华书店" to "教育", "滴滴出行" to "交通",
        "永辉超市" to "购物", "腾讯视频" to "娱乐", "京东大药房" to "医疗")) {
        for (page in listOf(noise + "\n" + posted, "商户名称\n$noise\n$posted",
            posted + "\n商户名称\n$noise", posted.replace("财付通", "财付通\n$noise"),
            posted.replace("收单机构","$noise\n收单机构"))) {
            val result = PaymentReading.read(wx,page)
            verify(result.historical && result.payment?.category == "其他" && result.payment.merchant == null &&
                !result.payment.guessed,"deferred unrelated $noise")
            val joined = PaymentReading.imageResult(wx,PaymentReading.read(wx,posted),result)
            verify(joined?.payment?.category == "其他" && joined.payment.merchant == null, "deferred paired $noise")
        }
        val labeled = posted.replace("收单机构","商户全称\n$noise\n收单机构")
        val charge = PaymentParser.parseScreen(wx,labeled)
        verify(charge?.category == category && charge.merchant == noise,"deferred identified $noise")
    }
    val withCategory = posted.replace("收单机构","账单分类\n交通出行\n收单机构")
    verify(PaymentParser.parseScreen(wx,withCategory)?.category == "交通","deferred explicit category")
    val noTitle = posted.replaceFirst("先用后付","09:14 5G")
    fun postedPair(a: String,b: String) = PaymentReading.imageResult(wx,
        PaymentReading.read(wx,a),PaymentReading.read(wx,b))
    verify(PaymentParser.parseScreen(wx,noTitle) == null,"no debit without a peer")
    verify(postedPair(noTitle,noTitle)?.payment == null,"two missing headings")
    for (flip in listOf(false,true)) {
        fun both(s: String) = if (flip) postedPair(s,posted) else postedPair(posted,s)
        val joined = both(noTitle)
        verify(joined?.historical == true && joined.payment?.amount == 27.63 &&
            joined.payment.type == 0 && joined.payment.category == "其他" && joined.payment.merchant == null,
            "clipped confirmed heading $flip")
        for (bad in listOf(noTitle.replace("27.63","27.36"),noTitle.replace("11:25:01","11:25:11"),
            noTitle.replace("2026-07-21","2026-06-21"),noTitle.replace("-27.63","+27.63"),
            noTitle.replace("账单服务","交易单号"), noTitle.replace("收单机构","商户单号"),
            noTitle.replace("支付方式","交易方式"),noTitle.replace("支付成功","支付处理中"),
            noTitle.replace("商品","附言"), noTitle + "\n已撤销",noTitle + "\n待收货",
            noTitle + "\n退款成功",noTitle + "\nUSD",noTitle + "\n-20.10")) {
            verify(both(bad)?.payment == null, "inconsistent settlement $flip $bad")
        }
    }
    val fuzzy = posted.replaceFirst("先用后付","字").replace("2026-07-21 11:25:01","2025年07月21日1 1:25:01")
    val read = PaymentReading.read(wx, fuzzy)
    verify(read.payment?.amount == 27.63 && read.historical && read.payment.type == 0, "dated clipped heading")
    verify(read.payment?.merchant == null && read.payment?.category == "其他", "no merchant from credit terms")
    for (bad in listOf("备注","待收货","待发货","尚未收货","下单成功","预计扣款")) {
        val raw = if (bad == "备注") fuzzy.replace("商品",bad) else fuzzy + "\n$bad"
        verify(PaymentParser.parseScreen(wx, raw) == null, "bad status $bad")
    }
    for (bad in listOf("2025-02-30 11:12:00","2025-01-03 25:05:09","2025-01-03","7月12日 11:25","时间未知")) {
        verify(PaymentParser.parseScreen(wx, posted.replace("2026-07-21 11:25:01",bad)) == null, "invalid date $bad")
    }
    verify(PaymentParser.parseScreen(wx, fuzzy.replace("账单服务","商户单号")) == null,"no title or service")
    verify(PaymentParser.parseScreen(wx, fuzzy.replace("收单机构","账单服务：")) == null, "duplicate proof")
    val corrupt = "退款已到账\n+$23.7o\n实际退款金额\n23.70元"
    verify(ReceiptImageAmount.verified(corrupt, "+$23.7o", "+¥23.70") == corrupt.replace("+$23.7o","+¥23.70"),
        "unit and terminal zero recognized independently")
    for (wrong in listOf("+¥23.79","-¥23.70","¥23.70",null,"+$23.70","+¥3.70"))
        verify(ReceiptImageAmount.verified(corrupt, "+$23.7o", wrong) == corrupt, "partial proof $wrong")
    for (pkg in listOf("com.xunmeng.pinduoduo",ali,"screenshot")) {
        verify(PaymentParser.parseScreen(pkg, posted) == null,"no checkout from $pkg")
    }
    for (bad in listOf("待收货","支付失败","未扣款","待扣款","预计扣款","未完成","确认收货","免密开通","下单成功",
            "待支付","扣款取消","支付已关闭","原路退款成功","未支付","还未付款","0元下单","待还款","将自动扣费","已撤销")) {
        verify(PaymentParser.parseScreen(wx, posted + "\n" + bad) == null, "pending $bad")
    }
    for (key in listOf("支付时间","支付方式","收单机构","当前状态","商品","账单服务","-","支付成功")) {
        verify(PaymentParser.parseScreen(wx,posted.replace(key,"")) == null, "incomplete $key")
    }
    verify(PaymentParser.parseScreen(wx,posted + "\n-39.20") == null, "two charges")
    verify(PaymentParser.parseScreen(wx,posted.replace("-27.63","+27.63")) == null,"not debit")
    verify(PaymentParser.parseScreen(ali, autopay.replace("星桥","A***9"))?.merchant == null, "masked merchant")
    verify(PaymentParser.parseScreen(ali, autopay.replace("-16.00","支出16.00元").replace("星桥","A***9"))?.category == "娱乐",
        "screen reader spending")
    check(failure.isEmpty()) { "ReceiptImageAmount: "+failure.size+"/"+count+" failed\n"+failure.take(20).joinToString("\n") }
    println("ReceiptImageAmount: $count checks passed")
}
