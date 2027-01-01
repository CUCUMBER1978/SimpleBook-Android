package com.simplebook

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import com.simplebook.parser.PaymentParser
import com.simplebook.parser.PaymentReading
import com.simplebook.service.LocalOcr
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 仅用系统字体绘制虚构钱包页面，逐张调用实际图片入口。无窗口读取、外部文件或记账操作。
 * 两款钱包各 12 个场景，每个场景分别绘制日间、夜间。预期金额独立用分标注。
 */
internal object WalletMatrix {
    private const val WX = "com.tencent.mm"
    private const val ALI = "com.eg.android.AlipayGphone"
    private const val W = 1440
    private const val H = 3136

    private enum class Page { DETAIL, RESULT, LIST }
    private data class Posted(val cents: Int, val category: String, val type: Int = 0)
    private data class Case(
        val id: String, val source: String, val page: Page,
        val status: String, val displayed: String, val merchant: String, val product: String,
        val expected: Posted? = null, val ageMinutes: Int = 0, val split: Boolean = false,
        val discount: String = "", val original: String = ""
    ) {
        val wx get() = source == WX
        val refund get() = status.startsWith("退款")
        val collection get() = status == "收款成功"
        val historical get() = ageMinutes > 3
    }

    private val cases = listOf(
        Case("wxBill", WX, Page.DETAIL, "支付成功", "-46.70", "新华书店", "图书教材", Posted(4670, "教育")),
        Case("wxCoffee", WX, Page.RESULT, "支付成功", "¥12.08", "瑞幸咖啡", "冰美式咖啡", Posted(1208, "餐饮"), split = true),
        Case("wxBareFour", WX, Page.RESULT, "支付成功", "48.19", "肯德基", "汉堡套餐", Posted(4819, "餐饮")),
        Case("wxUtility", WX, Page.RESULT, "支付成功", "¥4,230.21", "国家电网", "居民电费", Posted(423021, "居住")),
        Case("wxFare", WX, Page.RESULT, "扣款成功", "¥0.06", "广州地铁", "地铁乘车", Posted(6, "交通"),
            discount = "¥8.00", original = "¥8.06"),
        Case("wxRefund", WX, Page.DETAIL, "退款已到账", "+¥11.03", "永辉超市", "购物退款", Posted(1103, "退款", 1),
            original = "¥45.00"),
        Case("wxHistory", WX, Page.DETAIL, "支付成功", "-58.40", "美宜佳", "日用百货", ageMinutes = 42 * 1440),
        Case("wxOldRefund", WX, Page.DETAIL, "退款成功", "+38.07", "新华书店", "图书退款",
            ageMinutes = 2 * 1440, original = "¥62.88"),
        Case("wxFailed", WX, Page.RESULT, "支付失败", "¥42.16", "盒马鲜生", "新鲜水果"),
        Case("wxPending", WX, Page.RESULT, "待支付", "¥16.88", "星巴克", "拿铁咖啡"),
        Case("wxList", WX, Page.LIST, "全部账单", "", "", ""),
        Case("wxHidden", WX, Page.RESULT, "支付成功", "••••••", "蜜雪冰城", "柠檬茶", discount = "¥3.50"),

        Case("aliBill", ALI, Page.DETAIL, "交易成功", "-32.06", "滴滴出行", "网约车行程", Posted(3206, "交通")),
        Case("aliMarket", ALI, Page.RESULT, "付款成功", "¥62.80", "永辉超市", "水果蔬菜", Posted(6280, "购物")),
        Case("aliFour", ALI, Page.RESULT, "支付成功", "¥448.19", "同仁堂药店", "药品费", Posted(44819, "医疗"), split = true),
        Case("aliYuan", ALI, Page.RESULT, "付款成功", "人民币 4.01 元", "美团单车", "共享单车", Posted(401, "交通")),
        Case("aliMobile", ALI, Page.RESULT, "支付成功", "¥0.30", "中国联通", "手机话费充值", Posted(30, "通讯"),
            discount = "¥30.00", original = "¥30.30"),
        Case("aliReceipt", ALI, Page.RESULT, "收款成功", "+¥468.28", "二维码收款", "当面收款", Posted(46828, "转账", 1)),
        Case("aliHistory", ALI, Page.DETAIL, "交易成功", "-22.56", "罗森便利店", "日用百货", ageMinutes = 18),
        Case("aliOldRefund", ALI, Page.DETAIL, "退款已到账", "+¥17.72", "万达影城", "电影票退款",
            ageMinutes = 35, original = "¥35.44"),
        Case("aliClosed", ALI, Page.DETAIL, "交易已关闭", "-68.77", "瑞幸咖啡", "下午茶套餐"),
        Case("aliPending", ALI, Page.RESULT, "等待付款", "¥238.60", "万达影城", "电影票"),
        Case("aliList", ALI, Page.LIST, "全部账单", "", "", ""),
        Case("aliDollar", ALI, Page.RESULT, "支付成功", "\$12.40", "星巴克", "咖啡套餐")
    )

    private class PageDraw(val c: Case, val dark: Boolean, val serial: Int) {
        val image = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val original = mutableListOf<String>()
        private val canvas = Canvas(image)
        private val ink = if (dark) 0xfff0f0f0.toInt() else 0xff171717.toInt()
        private val muted = if (dark) 0xffa8a8aa.toInt() else 0xff737378.toInt()
        private val divider = if (dark) 0xff38383c.toInt() else 0xffe8e8eb.toInt()
        private val base = if (dark) 0xff121213.toInt() else 0xfff5f5f7.toInt()
        private val card = if (dark) 0xff202023.toInt() else Color.WHITE
        private val accent = if (c.wx) 0xff06b96d.toInt() else if (dark) 0xff519bff.toInt() else 0xff1677ff.toInt()
        private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
        private val now = System.currentTimeMillis()
        private fun date(age: Int, pattern: String = if (c.wx) "yyyy-MM-dd HH:mm:ss" else "yyyy年MM月dd日 HH:mm:ss") =
            SimpleDateFormat(pattern, Locale.CHINA).format(Date(now - age * 60_000L))

        private fun text(value: String, x: Float, y: Float, size: Float = 52f, color: Int = ink,
                         align: Paint.Align = Paint.Align.LEFT, width: Float = 1200f, bold: Boolean = false,
                         record: Boolean = true) {
            if (record) original += value
            pen.color = color
            pen.textAlign = align
            pen.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            pen.textSize = size
            pen.textSize *= minOf(1f, width / pen.measureText(value).coerceAtLeast(1f))
            canvas.drawText(value, x, y, pen)
        }
        private fun center(value: String, y: Float, size: Float, color: Int = ink, bold: Boolean = false) =
            text(value, 720f, y, size, color, Paint.Align.CENTER, bold = bold)

        private fun box(top: Float, bottom: Float) {
            pen.color = card
            canvas.drawRoundRect(52f, top, 1388f, bottom, 44f, 44f, pen)
        }
        private fun rule(y: Float) {
            pen.color = divider
            canvas.drawRect(112f, y, 1328f, y + 2f, pen)
        }
        private fun row(label: String, value: String, y: Float) {
            text(label, 114f, y, 49f, muted, width = 350f)
            text(value, 1324f, y + if (c.wx) 0f else 4f, 51f, ink, Paint.Align.RIGHT, width = 838f)
        }
        private fun amount(y: Float) {
            val size = if (c.displayed.length > 8) 124f else 152f
            if (!c.split) {
                center(c.displayed, y, size, bold = c.wx)
                return
            }
            val major = c.displayed.substringBefore('.') + "."
            val cents = c.displayed.substringAfter('.')
            pen.typeface = Typeface.DEFAULT_BOLD
            pen.textSize = size
            val total = pen.measureText(major) + pen.measureText(cents) * .66f + 4f
            val left = (W - total) / 2f
            val right = left + pen.measureText(major) + 4f
            original += c.displayed
            text(major, left, y, size, bold = true, record = false)
            text(cents, right, y, size * .66f, bold = true, record = false)
        }

        private fun details() {
            box(315f, 2125f)
            center(c.merchant, 486f, 59f)
            amount(696f)
            rule(815f)
            val fields = mutableListOf("当前状态" to c.status)
            if (c.refund) {
                fields += "退款时间" to date(c.ageMinutes)
                fields += "原支付时间" to date(c.ageMinutes + 1440)
                fields += "原支付金额" to c.original
            } else fields += (if (c.wx) "支付时间" else "交易时间") to date(c.ageMinutes)
            fields += (if (c.wx) "商品" else "商品说明") to c.product
            fields += "商户全称" to c.merchant
            fields += (if (c.refund) "退款方式" else "支付方式") to method()
            fields += (if (c.refund) "退款单号" else "交易单号") to number()
            fields += "商户单号" to ("M00001234789000" + serial)
            fields.forEachIndexed { i, field -> row(field.first, field.second, 963f + 128f * i) }
            box(2190f, 2870f)
            text("账单服务", 114f, 2323f, 56f, bold = true)
            rule(2400f)
            text("对订单有疑惑", 114f, 2515f)
            text("联系商家", 114f, 2655f)
            text("查看往来记录", 114f, 2795f, color = muted)
        }

        private fun method() = if (c.wx) "零钱" else "储蓄卡 (0000)"
        private fun number() = (if (c.wx) "WX" else "AL") + "0000543212340000" + serial

        private fun result() {
            val success = c.status.endsWith("成功")
            val sign = if (success) accent else muted
            if (!c.wx) box(278f, 1110f)
            pen.color = sign
            canvas.drawCircle(720f, 445f, 83f, pen)
            pen.color = card
            pen.strokeWidth = 15f
            pen.strokeCap = Paint.Cap.ROUND
            if (success) {
                canvas.drawLine(682f, 445f, 708f, 472f, pen)
                canvas.drawLine(708f, 472f, 760f, 416f, pen)
            } else {
                canvas.drawLine(720f, 406f, 720f, 451f, pen)
                canvas.drawCircle(720f, 484f, 9f, pen)
            }
            center(c.status, 664f, 73f, if (c.wx && success) sign else ink, true)
            amount(918f)
            if (c.wx) rule(1105f) else box(1160f, 2398f)
            val fields = mutableListOf<Pair<String,String>>()
            if (c.collection) {
                fields += "收款类型" to c.merchant
                fields += "实收金额" to "468.28元"
                fields += "收款方式" to "余额"
            } else {
                fields += (if (c.wx) "收款方" else "商户名称") to c.merchant
                fields += (if (c.wx) "商品" else "商品说明") to c.product
                if (c.original.isNotEmpty()) fields += "订单金额" to c.original
                if (c.discount.isNotEmpty()) fields += "已优惠" to c.discount
                fields += "支付方式" to method()
            }
            fields += when {
                !success -> "订单创建时间"
                c.collection -> "收款时间"
                else -> "支付时间"
            } to date(0)
            fields += (if (success) "交易单号" else "商户单号") to number()
            fields.forEachIndexed { i, field -> row(field.first, field.second, 1326f + 151f * i) }
            pen.color = if (c.wx) divider else accent
            canvas.drawRoundRect(325f, 2660f, 1115f, 2836f, 43f, 43f, pen)
            center(if (success) "完成" else "返回商家", 2770f, 60f,
                if (c.wx) accent else Color.WHITE, true)
        }

        private fun list() {
            box(304f, 2900f)
            text(c.status, 114f, 438f, 62f, bold = true)
            text("筛选", 1324f, 438f, 51f, muted, Paint.Align.RIGHT)
            val entries = listOf(
                Triple("瑞幸咖啡", "-16.80", "支付成功"),
                Triple("广州地铁", "-4.00", "支付成功"),
                Triple("永辉超市", "+21.66", "退款成功"),
                Triple("新华书店", "-72.60", "交易成功"),
                Triple("国家电网", "-126.90", "缴费成功"),
                Triple("美团单车", "-2.50", "支付成功")
            )
            entries.forEachIndexed { i, (shop, value, state) ->
                val y = 684f + 390f * i
                rule(y - 123f)
                text(shop, 114f, y, 59f)
                text(value, 1324f, y, 65f, ink, Paint.Align.RIGHT, bold = true)
                text(date(i * 35, "MM月dd日 HH:mm"), 114f, y + 127f, 46f, muted)
                text(state, 1324f, y + 127f, 47f, muted, Paint.Align.RIGHT)
            }
        }

        fun draw() {
            canvas.drawColor(if (c.page == Page.RESULT && c.wx) card else base)
            text(date(0, "HH:mm"), 104f, 93f, 44f, bold = true)
            val title = when (c.page) {
                Page.LIST -> if (c.wx) "微信支付账单" else "支付宝账单"
                Page.DETAIL -> "账单详情"
                Page.RESULT -> if (c.wx) "微信支付" else "支付宝"
            }
            center(title, 231f, 58f, bold = true)
            when (c.page) {
                Page.DETAIL -> details()
                Page.RESULT -> result()
                Page.LIST -> list()
            }
        }
    }

    private fun flat(value: String) = value.replace('\t', ' ').replace("\r", "").replace('\n', '↵')

    fun run(suite: String, send: (String) -> Unit) {
        require(suite == "walletMatrix" || suite == "walletTrace")
        val counts = mutableMapOf<String, Int>()
        var stale = 0
        var staleDetected = 0
        for (dark in listOf(false, true)) for ((i, c) in cases.withIndex()) {
            val frame = PageDraw(c, dark, i + 1)
            frame.draw()
            val profile = if (dark) "night" else "day"
            val ready = CountDownLatch(1)
            var output: PaymentReading? = null
            val start = SystemClock.elapsedRealtime()
            // 每张图片只调用一次正式入口，位图生命周期交由 LocalOcr 管理。
            if (suite == "walletTrace") {
                LocalOcr.readPasses(frame.image, c.source) { a,b ->
                    output = PaymentReading.imageResult(c.source, a,b)
                    fun describe(r: PaymentReading?) = (r?.payment?.amount ?: "-").toString() + " " +
                        r?.text.orEmpty().replace('\n', '/').replace('\t',' ')
                    send("WTRACE\t$profile\t" + c.id + "\t" + describe(a) + " || " + describe(b))
                    ready.countDown()
                }
            } else LocalOcr.readPayment(frame.image, c.source) { output = it; ready.countDown() }
            check(ready.await(95, TimeUnit.SECONDS)) { "wallet OCR timeout $profile / " + c.id }
            val elapsed = SystemClock.elapsedRealtime() - start
            val reading = output
            val candidate = reading?.payment
            val old = reading?.historical == true
            // 与实时服务仅有图像、没有节点信息的路径一致。在判断自动入账前过滤历史回执。
            val actual = candidate?.takeUnless { old }
            val expected = c.expected
            val verdict = when {
                reading == null || reading.text.isBlank() -> "engineError"
                expected == null && actual != null -> "falsePositive"
                expected == null -> "skip"
                actual == null -> "missing"
                actual.amount != expected.cents / 100.0 -> "amount"
                actual.type != expected.type -> "direction"
                actual.category != expected.category -> "category"
                else -> "correct"
            }
            if (c.historical) {
                stale++
                if (old) staleDetected++
            }
            counts[verdict] = (counts[verdict] ?: 0) + 1
            val diagnostics = reading?.let { PaymentParser.diagnostics(c.source, it.text) } ?: "engine-error"
            // 前 16 列与 ReceiptMatrix 对齐。尾列保留历史过滤前的候选，以区分漏读与正确拦截。
            send(listOf("WTEST", profile, c.id, c.source, c.status, c.displayed, expected?.category.orEmpty(),
                expected?.type ?: "", verdict, actual?.amount ?: "", actual?.type ?: "", actual?.category.orEmpty(),
                actual?.merchant.orEmpty(), elapsed, reading?.text.orEmpty(), frame.original.joinToString("↵"),
                c.historical, old, candidate?.amount ?: "", candidate?.type ?: "", candidate?.category.orEmpty(),
                diagnostics, c.page.name, expected?.cents?.let { it / 100.0 } ?: "",
                reading?.conflictingAmounts?.joinToString(",").orEmpty()).joinToString("\t") { flat(it.toString()) })
        }
        val hits = (counts["correct"] ?: 0) + (counts["skip"] ?: 0)
        val wrong = (counts["amount"] ?: 0) + (counts["direction"] ?: 0)
        send("SUMMARY $hits/" + counts.values.sum() + " unsafe=" + (counts["falsePositive"] ?: 0) +
            " wrong=$wrong history=$staleDetected/$stale " + counts)
    }
}
