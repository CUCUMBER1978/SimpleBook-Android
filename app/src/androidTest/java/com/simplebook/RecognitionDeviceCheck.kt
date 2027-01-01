package com.simplebook

import android.app.Activity
import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import com.simplebook.data.Db
import com.simplebook.parser.PaymentParser
import com.simplebook.service.LocalOcr
import com.simplebook.util.Prefs
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** 在设备的实际字体和 ML Kit 上跑合成图片。只使用内存数据库，无需真实订单。 */
class RecognitionDeviceCheck : Instrumentation() {
    private var suite = ""
    // 虚拟设备首次启动时可能还在编译系统组件。只延长测试用的等候时限。
    private val ocrTimeout = if (android.os.Build.HARDWARE == "ranchu") 60L else 20L

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        suite = arguments?.getString("suite").orEmpty()
        start()
    }

    override fun onStart() {
        val report = StringBuilder()
        val checks = runCatching {
            if (suite == "imageAudit" || suite == "imageHoldout" || suite == "imageSafety" ||
                suite == "imageLayout" || suite.startsWith("images:") || suite.startsWith("probe:")) {
                ReceiptMatrix.run(suite) { line ->
                    sendStatus(0, Bundle().apply { putString("stream", line + "\n") })
                }
                return@runCatching
            }
            if (suite == "glyphs") {
                AmountGlyphCheck.run { line ->
                    sendStatus(0, Bundle().apply { putString("stream", line + "\n") })
                }
                return@runCatching
            }
            if (suite == "words") {
                WordGlyphCheck.run { line ->
                    sendStatus(0, Bundle().apply { putString("stream", line + "\n") })
                }
                return@runCatching
            }
            if (suite == "walletMatrix" || suite == "walletTrace") {
                WalletMatrix.run(suite) { line ->
                    sendStatus(0, Bundle().apply { putString("stream", line + "\n") })
                }
                return@runCatching
            }
            if (suite == "walletWx" || suite == "walletAli") {
                report.appendLine(runCatching { checkOpenWallet(suite) }
                    .getOrElse { "window-unavailable " + it.javaClass.simpleName })
                return@runCatching
            }
            if (suite == "integrity") {
                report.appendLine(ledgerDigest(targetContext))
                return@runCatching
            }
            if (suite == "large") {
                checkLargeStatement(targetContext, report)
                return@runCatching
            }
            if (suite == "amounts") {
                checkImageAmounts(report)
                return@runCatching
            }
            if (suite == "parser") {
                // Android 使用 ICU 正则引擎。测试用相同语料检查它与桌面 JVM 的差异。
                var failed = 0
                for (name in listOf("Evidence", "Boundary", "Notice", "NoticeAudit", "Merchant", "CategoryAudit", "StatementFiles",
                    "Statement", "Transaction", "TransferPurpose", "Payment", "ReceiptAudit", "ReceiptShopText", "ReceiptStatusText",
                    "ReceiptImageAmount", "WalletHistory", "WalletAgreement")) {
                    val result = runCatching { Class.forName(name + "CheckKt", true, context.classLoader)
                        .getMethod("main").invoke(null) }
                    if (result.isSuccess) report.appendLine("$name OK") else {
                        failed++
                        val ex = result.exceptionOrNull()
                        report.appendLine("$name FAILED " + (ex?.cause ?: ex)?.stackTraceToString()?.take(2400))
                    }
                }
                check(failed == 0) { "$failed suites failed" }
                return@runCatching
            }
            if (suite == "recognition") {
                checkRecognition(targetContext, report)
                return@runCatching
            }
            checkLedgerImages(targetContext)
            report.appendLine("PNG export + privacy + pagination: OK")
            if (suite == "export") return@runCatching
            checkRecognition(targetContext, report)
            database()
            report.appendLine("SQLite + merchant rules: OK")
            var failures = checkReceiptTypes(report)
            val samples = listOf(
                Sample("瑞幸咖啡", "餐饮"), Sample("美团单车", "交通", dark = true),
                Sample("京东大药房", "医疗"), Sample("永辉超市", "购物", dark = true),
                Sample("中国移动", "通讯"), Sample("新华书店", "教育", dark = true),
                Sample("国家电网", "居住"), Sample("腾讯视频", "娱乐", dark = true),
                Sample("测试咖啡店", "餐饮", size = 52f),
                Sample("滴滴出行", "交通", label = false), Sample("肯德基", "餐饮", label = false, dark = true),
                Sample("罗森便利店", "购物", size = 46f), Sample("地铁乘车码", "交通", dark = true, label = false),
                Sample("蜜雪冰城", "餐饮", dark = true), Sample("话费充值", "通讯", label = false),
                Sample("电费", "居住", label = false), Sample("电影票", "娱乐", label = false),
                Sample("星巴克", null, status = "待付款"), Sample("美团单车", null, status = "支付失败", dark = true)
            )
            for (sample in samples) {
                val done = CountDownLatch(1)
                val bitmap = sample.draw()
                LocalOcr.readPayment(bitmap, "screenshot") { result ->
                    val info = result?.payment
                    val ok = if (sample.category == null) !result?.text.isNullOrEmpty() && info == null
                        else info != null && info.guessed && info.amount == 12.50 && info.type == 0 &&
                            info.category == sample.category && (if (sample.isItem) info.merchant == null else info.merchant == sample.name)
                    report.appendLine("${sample.name} ${sample.status} " +
                        if (ok) "OK" else "FAILED $info / ${result?.text?.replace('\n', '/')}")
                    if (!ok) failures++
                    done.countDown()
                }
                check(done.await(ocrTimeout, TimeUnit.SECONDS)) { "OCR timeout: ${sample.name}" }
            }
            check(failures == 0) { "$failures image check(s) failed" }
        }
        checks.exceptionOrNull()?.let { report.appendLine(it.stackTraceToString()) }
        finish(if (checks.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED,
            Bundle().apply { putString("stream", "\n$report") })
    }

    /** 用同一个端侧模型识别方向相反、金额相同的结果，以及容易混淆的非交易页面。 */
    private fun checkReceiptTypes(report: StringBuilder): Int {
        data class Case(val title: String, val field: String, val type: Int?, val category: String?)
        val cases = listOf(
            Case("退款成功", "退款金额", 1, "退款"),
            Case("收款成功", "到账金额", 1, "转账"),
            Case("转账成功", "转账金额", 0, "转账"),
            Case("工资到账", "到账金额", 1, "工资"),
            Case("待对方确认收款", "转账金额", 0, "转账"),
            Case("支付成功", "话费充值", 0, "通讯"),
            Case("支付成功", "地铁乘车码", 0, "交通"),
            Case("退款申请成功", "退款金额", null, null),
            Case("信用卡还款成功", "还款金额", null, null),
            Case("支付已取消", "付款金额", null, null),
            Case("待你确认收款", "转账金额", null, null),
            Case("确认订单", "应付金额", null, null)
        )
        var errors = 0
        for ((i, sample) in cases.withIndex()) {
            val done = CountDownLatch(1)
            val bitmap = Bitmap.createBitmap(1080, 1780, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val dark = i % 2 == 1
            canvas.drawColor(if (dark) 0xff111921.toInt() else Color.WHITE)
            val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (dark) Color.WHITE else Color.BLACK
                textAlign = Paint.Align.CENTER
                textSize = 72f
            }
            canvas.drawText(sample.title, 540f, 280f, pen)
            pen.textSize = 118f
            canvas.drawText("¥28.60", 540f, 520f, pen)
            pen.textSize = 58f
            pen.textAlign = Paint.Align.LEFT
            val item = sample.category == "通讯" || sample.category == "交通"
            canvas.drawText(if (item) "商品说明" else sample.field, 75f, 824f, pen)
            pen.textAlign = Paint.Align.RIGHT
            canvas.drawText(if (item) sample.field else "28.60元", 1005f, 821f, pen)
            LocalOcr.readPayment(bitmap, "com.tencent.mm") { reading ->
                val info = reading?.payment
                val pass = !reading?.text.isNullOrBlank() && info?.type == sample.type &&
                    info?.category == sample.category && (info == null || info.amount == 28.60)
                if (!pass) errors++
                report.appendLine(sample.title + " " + sample.field + if (pass) " OK"
                    else " FAILED $info / ${reading?.text?.replace('\n', '/')}")
                done.countDown()
            }
            check(done.await(ocrTimeout, TimeUnit.SECONDS)) { "OCR timeout: ${sample.title}" }
        }
        return errors
    }

    /** 保持优惠金额不变，对比不同位数、字号与底色下的实付，防止按错字猜首位。 */
    private fun checkImageAmounts(report: StringBuilder) {
        val cases = listOf("0.01", "1.00", "2.50", "7.88", "12.50", "18.63", "21.60", "100.00",
            "118.00", "1,234.56", "1388.60").map { Triple(it, 130f, true) } +
            listOf(64f, 80f, 105f, 145f, 168f).flatMap { size ->
                listOf(Triple("12.50", size, true), Triple("12.50", size, false))
            }
        var failures = 0
        for ((number, size, dark) in cases) {
            val done = CountDownLatch(1)
            val sample = Sample("美团单车", "交通", dark = dark)
            val expected = number.replace(",", "").toDouble()
            val description = "$number / $size / dark=$dark"
            LocalOcr.readPayment(sample.draw("¥$number", size), "screenshot") { reading ->
                val payment = reading?.payment
                val correct = payment?.amount == expected && payment.type == 0 && payment.category == sample.category
                if (!correct) failures++
                report.appendLine("$description " + if (correct) "OK"
                    else "FAILED $payment / " + reading?.text?.replace('\n', '/'))
                done.countDown()
            }
            check(done.await(ocrTimeout, TimeUnit.SECONDS)) { "OCR timeout: $description" }
        }
        check(failures == 0) { "$failures amount image check(s) failed" }
    }

    private data class Sample(val name: String, val category: String?, val status: String = "支付成功",
                              val dark: Boolean = false, val size: Float = 58f, val label: Boolean = true) {
        val isItem get() = name in setOf("地铁乘车码", "话费充值", "电费", "电影票")
        fun draw(amount: String = "¥12.50", amountSize: Float = 130f): Bitmap {
            val bitmap = Bitmap.createBitmap(1080, 1800, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(if (dark) 0xff191919.toInt() else Color.WHITE)
            val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (dark) Color.WHITE else Color.BLACK
                textAlign = Paint.Align.CENTER
                textSize = 66f
            }
            canvas.drawText(status, 540f, 290f, pen)
            pen.textSize = amountSize
            canvas.drawText(amount, 540f, 530f, pen)
            pen.textSize = size
            if (label || isItem) {
                pen.textAlign = Paint.Align.LEFT
                canvas.drawText(if (isItem) "商品说明" else "商户名称", 64f, 780f, pen)
                pen.textAlign = Paint.Align.RIGHT
                canvas.drawText(name, 1016f, 772f, pen)
            } else canvas.drawText(name, 540f, 772f, pen)
            pen.textSize = 40f
            canvas.drawText("已优惠 ¥2.00", 1016f, 940f, pen)
            canvas.drawText("付款方式：交通银行", 1016f, 1090f, pen)
            return bitmap
        }
    }

    private fun database() {
        val wx = "com.tencent.mm"
        val first = checkNotNull(PaymentParser.parseScreen(wx, "支付成功\n¥15.00"))
        val later = checkNotNull(PaymentParser.parseScreen("com.jingdong.app.mall", "付款成功\n¥15.00\n京东大药房"))
        val time = System.currentTimeMillis()
        val transfer = first.copy(category = "转账")
        val packet = transfer.copy(type = 1, category = "红包")
        Db(targetContext, null).use { db ->
            check(db.automatic(transfer, time) > 0)
            check(db.automatic(packet, time + 1908) == Db.PACKET_CONFLICT)
            check(db.automatic(packet, time + 10000) == Db.PACKET_CONFLICT)
            check(db.automatic(packet, time + 10001) > 0)
        }
        Db(targetContext, null).use { db ->
            check(db.automatic(transfer, time) > 0)
            check(db.automatic(packet.copy(amount = 2.0), time + 1908) > 0)
            check(db.automatic(packet.copy(category = "退款"), time + 1908) > 0)
        }
        Db(targetContext, null).use { db ->
            val id = db.automatic(first, time)
            check(id > 0 && db.automatic(later, time + 500) == -1L)
            check(db.capture(later, time + 500).info?.category == "医疗")
            check(db.classificationBasis(id) == later.basis)
            val stored = db.all().single()
            check(stored.source == "微信" && stored.note.contains("京东大药房") && stored.amount == 15.0)
            // 用内存映射代替实际偏好设置，不写手机上的商家规则。
            val rules = mapOf(checkNotNull(Prefs.recordMerchant(stored)) to "购物")
            check(Prefs.applyMerchantCategory(later, rules::get).category == "购物")
            check(Prefs.applyMerchantCategory(later.copy(merchant = "其他药店"), rules::get) == later.copy(merchant = "其他药店"))
            check(Prefs.applyMerchantCategory(later.copy(type = 1, category = "退款"), rules::get).category == "退款")
            check(Prefs.recordMerchant(stored.copy(note = "微信 ¥15.00")) == null)
            check(Prefs.recordMerchant(stored.copy(note = "微信转账 ¥15.00")) == null)
            check(Prefs.recordMerchant(stored.copy(source = "手动")) == null)
            check(db.automatic(first, time + 180_000) == -1L)
            val another = db.automatic(first, time + 180_001)
            check(another > 0)
            db.update(checkNotNull(db.getById(another)).copy(category = "教育"))
            check(db.capture(later, time + 180_100).id < 0)
            check(db.getById(another)?.category == "教育")
        }
    }
}
