import com.simplebook.parser.PaymentReading
import com.simplebook.parser.WalletHistory
import java.util.Calendar
import java.util.GregorianCalendar

/** 合成的微信、支付宝账单页，基准是本地时间。历史门限沿用原有 180 秒。 */
fun main() {
    val now = GregorianCalendar(2027, Calendar.JANUARY, 2, 1, 9, 50).timeInMillis
    val old = "2027-01-02 01:06:49"
    val fresh = "2027-01-02 01:06:50"
    val service = "账单服务\n对订单有疑惑\n联系商家\n查看往来记录"
    val detail = "当前状态\n支付成功\n商户全称\n美宜佳\n支付方式\n零钱\n交品单号\nWX00005432123400001"
    var total = 0
    val failures = mutableListOf<String>()
    fun expect(text: String, history: Boolean, time: Long = now) {
        total++
        if (WalletHistory.isHistorical(text,time) != history)
            failures += "#$total history=$history " + text.replace('\n','/')
    }

    // 手机原图识别输出中的形近字和空白。状态栏始终是当前时刻。
    expect("01:09\n单详情\n美宜佳\n-58,40\n$detail\n支付吋间\n2026-11-21 01:09:43\n甚单服令\n对订单有疑惑",true)
    for (time in listOf("00:51:40", "00:51:47", "0 0:5 1:4 1")) {
        expect("交品时间\n2027年01月02日$time",true)
        expect("01:09\n保单详情\n-22.56\n当前状态\n交品成功\n交品时间\n2027年01月02日$time\n$service",true)
    }
    for (value in listOf("2027年01月02日01:09:45", "2027年01月02 日01:09:47", "2027年01月02日01:0941",
        "2027年01月02 01:09:39","2027年01月02日 0 1:0 9:3 9","2027-01-02 0 1:09:36",
        "2027-01-02T01:09:33","2027-01-02\n01:09:37","０１月０２日 ０１：０９：４５",
        "今天01:09","今日1时9分","2027年1月2日1时09分38秒","2027.1.2 1:09")) {
        expect("01:09\n账单详情\n$detail\n交品时间\n$value\n$service",false)
    }
    for (label in listOf("支付吋间","付款时间","支付時間","交吊日期","交品时间","交 晶 吋 间","收款时间","退款时间","扣款成功时间")) {
        expect("$label：$old",true)
        expect("$label：$fresh",false)
        expect("$detail\n$label\n$old",true)
        expect("$detail\n$label\n$fresh",false)
    }

    // 只有足够多的账单详情线索同时存在，才要求必有可信的近期时间。
    for (evidence in listOf(service,"账单服务\n查看往来记录","展单服令\n对订单有疑惑",
        "账单管理\n账单分类：购物", "账单管理 | 账单分类",detail,
        "当前状态：付款成功\n付款方式：储蓄卡\n商户单号：M000012347890001\n商户全称：星巴克",
        "当前状态\n交易成功\n交易单号\nWX00005432123400008\n商户全称\n星巴克\n支付方式\n银行卡")) {
        expect("01:09\n$evidence",true)
        expect("$evidence\n订单创建时间：$fresh",true)
        expect("交易时间：$fresh\n$evidence",false)
    }
    for (bad in listOf("","01:09:38","今日","2027年01月02日","2027-02-30 01:09","2027-01-02 25:09",
        "2027-01-02 01:62:22","2027-01-02 01:09:60","2027-01-02 0I:09:39","2027-01-02 01:09:4O",
        "2027-01-02 01:10:51","2027-01-03 01:09:39","2028年01月02日01:09:39")) {
        expect("01:09\n$service\n支付时间：$bad",true)
    }
    expect("$service\n付款时间：2027-01-02 01:10:50",false)
    expect("$detail\n支付时间：$old\n支付时间：$fresh",true)
    expect("$detail\n本次支付时间：$fresh\n原交易时间：$old",false)
    expect("$service\n支付时间：$fresh\n交易时间：2031-01-02 00:00:00",true)

    for (plain in listOf("","完成","01:09\n支付成功\n¥9.90\n收款方：美宜佳\n支付方式：零钱",
        "商户全称\n美宜佳\n支付方式：银行卡\n交易单号：WX00005432123400001",
        "当前状态：支付成功\n商户全称：美宜佳\n支付方式：零钱","账单详情\n当前状态：支付成功",
        "账单服务","对订单有疑惑","查看往来记录","账单管理","账单分类：日用百货",
        "订单创建时间：$old","下单时间：$old","预约支付时间：$old","预计到账时间：$old",
        "订单提交时间：$old","2026年12月30日 22:40","付款时间：2027年02月30日 22:40",
        "商品说明：交品时间 $old","商品说明：账单管理\n交易备注：账单分类")) expect(plain,false)

    // 退款按本次退款或实际到账时间核对，不把原支付时间、申请时间和新退款时间相互覆盖。
    for (label in listOf("退款时间","本次退款到账时间","退款完成时间","退回吋间","退费时间")) {
        expect("退款成功\n$label：$fresh\n原支付时间：$old\n$service",false)
        expect("原支付时间：$old\n退款成功\n$label：$fresh",false)
        expect("退款成功\n$label：$old\n支付时间：$fresh\n$service",true)
    }
    expect("退款已到账\n退款时间\n2027-01-02 0 1:09:37\n原支付时间\n2027-01-01 01:09:37\n$service",false)
    expect("退款成功\n退款时间：$old\n到账时间：$fresh\n$service",false)
    expect("退款到账时间：$old\n退款时间：$fresh\n$service",true)
    expect("退款已到账\n退款时间：2027年01月02日00:34:47\n原支付时间：2027年01月01日00:34:47",true)
    expect("退款成功\n原支付时间：$fresh\n退款申请时间：$fresh\n$service",true)

    val newYear = GregorianCalendar(2027, Calendar.JANUARY, 1, 0, 2, 30).timeInMillis
    val leap = GregorianCalendar(2028, Calendar.MARCH, 1, 0, 2, 30).timeInMillis
    for ((day, instant) in listOf("12月31日" to newYear,"昨天" to newYear,"昨日" to leap,"2028年02月29日" to leap)) {
        expect("$service\n交品时间：$day"+"23:59:29",true,instant)
        expect("$service\n交品时间：$day"+"23:59:30",false,instant)
        expect("$service\n交品时间：$day"+"23:59",false,instant)
    }
    total++
    val manual = "支付成功\n¥58.40\n支付吋间：2020-01-02 00:00:00\n$service"
    if (PaymentReading.read("screenshot",manual).historical) failures += "不应阻止手动导入旧图"
    fun dated(at: String) = "账单详情\n清风书店\n-32.06\n$detail\n交晶时间\n$at\n$service"
    for ((valid,stale) in listOf("2027年01月02日01:09:11" to false,"2027-01-02 01:09:11" to false,
        "2027年01月02日01:02:11" to true,"2027年01月01日01:09:11" to true)) {
        val clear = dated(valid).replace("交晶时间","交品时间")
        for (suffix in listOf("311",":911")) {
            val blurred = dated(valid.dropLast(3) + suffix)
            expect(blurred,true)
            val fixed = WalletHistory.recheckClock(blurred,clear)
            expect(fixed,stale)
            total++
            if (fixed != dated(valid)) failures += "seconds not recovered"
            for (bad in listOf(clear.replace("-32.06","-32.60"), clear.replace("支付成功","交易成功"),
                clear.replace(":11",":19"), clear.replace("2027","2026"), clear.replace("01:","00:"),
                clear.replace("交品时间","支付时间"), clear + "\n支付时间\n$old",blurred)) {
                total++
                if (WalletHistory.recheckClock(blurred,bad) != blurred) failures += "unsafe clock recovery"
            }
        }
    }
    for ((stamp,stale) in listOf("2027年01月02日01:09:44" to false, "2027年01月02日01:05:44" to true,
            "2027年01月01日01:09:44" to true, "2027年11月02日01:09:44" to true)) {
        val damaged = dated(stamp.replace("日",""))
        val complete = dated(stamp).replace("交晶时间","交品时间")
        val checked = WalletHistory.recheckClock(damaged,complete)
        expect(checked, stale)
        total++
        if (checked != dated(stamp)) failures += "missing day separator"
        for (bad in listOf(complete.replace(":44",":45"),complete.replace("年","/"),complete.replace("-32.06","-33.06"),
            complete + "\n支付时间\n$old", damaged,complete.replace("2027","2026"),complete.replace("01:","00:"))) {
            total++
            if (WalletHistory.recheckClock(damaged,bad) != damaged) failures += "unproven day separator"
        }
    }
    check(failures.isEmpty()) { failures.joinToString("\n") }
    println("WalletHistory: $total checks passed")
}
