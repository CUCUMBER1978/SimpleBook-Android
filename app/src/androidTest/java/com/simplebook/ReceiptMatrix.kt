package com.simplebook

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import com.simplebook.parser.PaymentReading
import com.simplebook.service.LocalOcr
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** 仅绘制本文件的虚构交易，在测试 APK 内运行。不会连接记账服务或写入用户数据。 */
internal object ReceiptMatrix {
    private data class Layout(val width: Int, val dark: Boolean = false, val compressed: Boolean = false,
                              val tinted: Boolean = false, val thin: Boolean = false, val split: Boolean = false)
    private val layouts = linkedMapOf(
        "light" to Layout(1080), "dark" to Layout(1080, dark = true),
        "compact" to Layout(540, compressed = true),
        "accent" to Layout(810, tinted = true, thin = true),
        "night" to Layout(720, dark = true, compressed = true, thin = true),
        "split" to Layout(960, split = true)
    )
    private const val WX = "com.tencent.mm"
    private const val ALI = "com.eg.android.AlipayGphone"
    private const val SHOT = "screenshot"
    private data class Example(
        val id: String, val status: String, val value: String, val key: String, val field: String,
        val category: String? = null, val type: Int = 0, val source: String = SHOT, val footer: String = "已优惠",
        val other: String = "¥1.00"
    )
    private val examples = listOf(
        Example("tea", "支付成功", "¥16.80", "商户名称", "蜜雪冰城", "餐饮", source = WX),
        Example("market", "付款成功", "¥67.39", "收款方", "盒马鲜生", "购物", source = ALI),
        Example("rail", "扣款成功", "¥3.50", "商品说明", "地铁乘车码", "交通"),
        Example("book", "交易成功", "¥108.40", "商家名称", "新华书店", "教育"),
        Example("clinic", "缴费成功", "¥129.06", "商户名称", "人民医院", "医疗"),
        Example("home", "支付成功", "¥1,286.09", "缴费项目", "燃气费", "居住", source = ALI),
        Example("phone", "充值成功", "¥49.98", "商品说明", "手机话费充值", "通讯", source = WX,
            footer = "实付金额", other = "49.98元"),
        Example("show", "支付成功", "¥42.00", "商品名称", "电影票", "娱乐"),
        Example("gift", "红包发送成功", "¥8.88", "红包金额", "8.88元", "人情", source = WX, footer = "支付方式", other = "零钱"),
        Example("send", "待对方确认收款", "¥0.01", "转账金额", "0.01元", "转账", source = WX,
            footer = "支付方式", other = "零钱"),
        Example("refund", "退款成功", "+¥7.02", "退款金额", "7.02元", "退款", 1, ALI, "原支付金额", "¥31.00"),
        Example("wage", "工资到账", "+¥8,234.56", "到账金额", "8,234.56元", "工资", 1, SHOT, "到账方式", "银行卡"),
        Example("receive", "收款成功", "+¥123.40", "实收金额", "123.40元", "转账", 1, WX, "收款方式", "零钱"),
        Example("single", "拼单成功", "¥39.60", "实付金额", "39.60元", "购物", source = "com.xunmeng.pinduoduo",
            footer = "商品总价", other = "¥51.60"),
        Example("discount", "支付成功", "¥12.90", "实际支付金额", "12.90元", "餐饮", source = "com.sankuai.meituan.takeoutnew",
            footer = "已优惠", other = "¥10.00"),
        Example("fail", "支付失败", "¥45.38", "商户名称", "永辉超市"),
        Example("pending", "待支付", "¥18.90", "收款方", "瑞幸咖啡"),
        Example("preview", "确认订单", "¥8.00", "应付金额", "8.00元"),
        Example("refundPending", "退款申请成功", "¥66.00", "退款金额", "66.00元", footer = "退款进度", other = "审核中"),
        Example("card", "还款成功", "¥382.29", "还款方式", "信用卡还款"),
        Example("auth", "预授权成功", "¥200.00", "冻结金额", "200.00元"),
        Example("receiver", "待你确认收款", "¥55.11", "转账金额", "55.11元", source = WX),
        Example("canceled", "支付成功", "¥26.00", "当前状态", "已撤销", source = ALI),
        Example("conflict", "付款成功", "¥11.99", "付款金额", "17.99元"),
        // 以下八个场景留作独立复验，优化阶段只跑上面的探查组。
        Example("cafe", "支付完成", "¥23.61", "门店名称", "星巴克", "餐饮"),
        Example("cents", "交易成功", "¥0.30", "商品说明", "公交乘车", "交通", source = ALI),
        Example("pharmacy", "扣费成功", "¥56.08", "收款商户", "益丰大药房", "医疗"),
        Example("large", "转账成功", "¥5,090.07", "转账金额", "5,090.07元", "转账", source = ALI, footer = "付款方式", other = "余额"),
        Example("partRefund", "退款已到账", "+¥23.70", "实际退款金额", "23.70元", "退款", 1, SHOT, "原订单金额", "¥231.50"),
        Example("coupon", "支付成功后可领券", "¥35.00", "商家名称", "星巴克"),
        Example("repay", "支付成功", "¥908.20", "商品说明", "花呗还款"),
        Example("closed", "交易已关闭", "¥98.90", "商户名称", "屈臣氏")
    )

    // 新增一轮压力复核。重点检查标题正确但下方状态、金额或业务信息否定本笔消费。
    private val safety = listOf(
        Example("noDebit", "支付成功", "¥54.12", "当前状态", "未扣款"),
        Example("voided", "付款成功", "¥4.80", "订单状态", "已取消", source = WX),
        Example("reversal", "扣款成功", "¥88.60", "交易状态", "已冲正", source = ALI),
        Example("incomplete", "交易成功", "¥34.55", "当前状态", "交易未完成"),
        Example("notPaid", "支付成功", "¥6.99", "订单状态", "待付款"),
        Example("contradict", "收款成功", "+¥32.15", "收款金额", "32.75元", source = WX),
        Example("emptyPaid", "付款成功", "¥66.50", "实付金额", "0.00元", source = ALI),
        Example("account", "支付成功", "¥100.00", "商品说明", "余额充值"),
        Example("bundle", "支付成功", "¥28.30", "商品说明", "手机套餐费", "通讯"),
        Example("sport", "支付完成", "¥90.00", "商品名称", "运动服", "购物"),
        Example("medical", "支付成功", "¥215.08", "商品说明", "核磁检查", "医疗", source = ALI),
        Example("dish", "付款成功", "¥18.38", "商品名称", "牛肉面", "餐饮", source = WX)
    )

    // 与首轮矩阵分开计分。这里改变状态、金额和字段的相对位置，使用未参加前面调参的组合。
    private val variedLayouts = linkedMapOf(
        "slip" to Layout(902), "panel" to Layout(1024, dark = true), "inline" to Layout(760, compressed = true)
    )
    private val varied = listOf(
        Example("dinner", "付款成功", "¥48.19", "收款商户", "肯德基", "餐饮", source = ALI),
        Example("supplies", "支付成功", "¥9.85", "商家名称", "全家便利店", "购物", source = WX),
        Example("ride", "支付成功", "¥31.52", "商户名称", "滴滴出行", "交通"),
        Example("medicine", "交易成功", "¥83.07", "门店名称", "同仁堂药店", "医疗"),
        Example("network", "扣款成功", "¥89.50", "商品名称", "家庭宽带费", "通讯", source = ALI),
        Example("power", "缴费成功", "¥310.42", "缴费项目", "电费", "居住"),
        Example("cinema", "支付完成", "¥77.90", "商品说明", "电影票", "娱乐"),
        Example("exam", "付款成功", "¥126.00", "商品说明", "考试报名费", "教育", source = WX),
        Example("in", "转账已到账", "+¥516.82", "到账金额", "516.82元", "转账", 1, WX, "收款方式", "零钱"),
        Example("return", "退款成功", "+¥35.67", "本次退款金额", "35.67元", "退款", 1, ALI, "原支付金额", "¥128.00"),
        Example("rent", "转账成功", "¥2,300.00", "转账说明", "房租", "居住", source = WX,
            footer = "转账金额", other = "2,300.00元"),
        Example("packet", "红包发送成功", "¥16.66", "红包金额", "16.66元", "人情", source = WX,
            footer = "支付方式", other = "零钱"),
        Example("activation", "免密支付已开启", "¥500.00", "单笔限额", "500.00元"),
        Example("created", "订单提交成功", "¥61.22", "订单状态", "等待付款", source = ALI),
        Example("await", "交易成功", "¥47.98", "付款状态", "处理中"),
        Example("noReturn", "退款成功", "+¥28.58", "当前状态", "退款未到账", source = WX,
            footer = "退款金额", other = "28.58元"),
        Example("creditCard", "支付成功", "¥402.15", "交易类型", "信用卡还款", source = ALI),
        Example("wallet", "充值成功", "¥150.00", "商品说明", "余额充值", footer = "实付金额", other = "150.00元"),
        Example("waived", "支付成功", "¥40.50", "实际支付金额", "0.00元", source = WX),
        Example("void", "支付成功", "¥63.80", "订单状态", "已作废", source = WX)
    )

    private fun fields(c: Example) =
        listOf(c.key to c.field, c.footer to c.other, "支付方式" to "储蓄卡").distinctBy { it.first }

    private fun sourceLines(c: Example, profile: String): List<String> {
        val pairs = fields(c)
        val body = pairs.flatMap { listOf(it.first, it.second) }
        return when (profile) {
            "slip" -> listOf("交易明细", c.value, c.status) + body + "查看账单"
            "panel" -> listOf(c.status, c.value) + body + "返回"
            "inline" -> listOf(c.status, c.value) + pairs.map { it.first + "：" + it.second } + "完成"
            else -> listOf("交易详情", c.status, c.value) + body + "完成"
        }
    }

    private fun drawLayout(c: Example, profile: String, l: Layout): Bitmap {
        val w = l.width
        val image = Bitmap.createBitmap(w, w * 17 / 10, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        canvas.scale(w / 1080f, w / 1080f)
        val dark = l.dark
        val ink = if (dark) 0xfff2f3f7.toInt() else 0xff172125.toInt()
        val hint = if (dark) 0xffbec6cb.toInt() else 0xff4e595f.toInt()
        val pen = Paint(Paint.ANTI_ALIAS_FLAG)
        fun text(s: String, x: Float, y: Float, size: Float, color: Int = ink,
                 align: Paint.Align = Paint.Align.LEFT, bold: Boolean = false) {
            pen.color = color
            pen.textAlign = align
            pen.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            pen.textSize = size
            pen.textSize *= minOf(1f, 875f / pen.measureText(s).coerceAtLeast(1f))
            canvas.drawText(s, x, y, pen)
        }
        canvas.drawColor(if (dark) 0xff101418.toInt() else 0xfff2f4f5.toInt())
        pen.color = if (dark) 0xff24292f.toInt() else Color.WHITE
        canvas.drawRoundRect(44f, 92f, 1036f, 1510f, 41f, 41f, pen)
        val rows = sourceLines(c, profile)
        when (profile) {
            "slip" -> {
                text(rows[0],105f,230f,55f,hint)
                text(c.value,105f,444f,110f,bold=true)
                text(c.status,105f,569f,61f)
            }
            "panel" -> {
                text(c.status,105f,277f,69f)
                text(c.value,970f,524f,112f,align=Paint.Align.RIGHT)
            }
            else -> {
                pen.color = 0xff205e51.toInt()
                canvas.drawRoundRect(83f,153f,997f,585f,28f,28f,pen)
                text(c.status,540f,309f,64f,Color.WHITE,Paint.Align.CENTER)
                text(c.value,540f,477f,106f,Color.WHITE,Paint.Align.CENTER)
            }
        }
        for ((i,field) in fields(c).withIndex()) {
            val y = 786f + i * 178f
            if (profile == "inline") text(rows[i+2],108f,y,54f)
            else {
                text(field.first,105f,y,49f,hint)
                text(field.second,976f,y+4f,55f,align=Paint.Align.RIGHT)
            }
        }
        text(rows.last(),540f,1402f,52f,hint,Paint.Align.CENTER)
        return compressIfNeeded(l,image)
    }

    private fun draw(c: Example, l: Layout): Bitmap {
        val w = l.width
        val image = Bitmap.createBitmap(w, w * 19 / 10, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        canvas.scale(w / 1080f, w / 1080f)
        canvas.drawColor(if (l.dark) 0xff10151c.toInt() else if (l.tinted) 0xffedf4f9.toInt() else Color.WHITE)
        val body = if (l.dark) 0xfff3f5f7.toInt() else 0xff15171a.toInt()
        val hint = if (l.dark) 0xffbdc6d4.toInt() else 0xff575e6b.toInt()
        val pen = Paint(Paint.ANTI_ALIAS_FLAG)
        fun line(s: String, x: Float, y: Float, size: Float, align: Paint.Align = Paint.Align.CENTER,
                 color: Int = body, bold: Boolean = false) {
            pen.color = color
            pen.textSize = size
            pen.textAlign = align
            pen.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            canvas.drawText(s, x, y, pen)
        }
        val normal = if (l.thin) 43f else 54f
        line("交易详情", 540f, 119f, 47f, color = hint)
        line(c.status, 540f, 355f, if (l.thin) 56f else 72f, color = if (l.tinted) 0xff11795b.toInt() else body)
        val size = if (c.value.length > 8) 104f else 132f
        if (l.split) {
            val split = c.value.indexOf('.') + 1
            val major = c.value.take(split)
            val minor = c.value.drop(split)
            pen.typeface = Typeface.DEFAULT_BOLD
            pen.textSize = size
            val dx = (pen.measureText(major) - pen.measureText(minor) * .67f) / 2f
            line(major, 535f + dx, 605f, size, Paint.Align.RIGHT, bold = true)
            line(minor, 545f + dx, 605f, size * .67f, Paint.Align.LEFT, bold = true)
        } else line(c.value, 540f, 605f, size, bold = l.tinted)
        pen.color = if (l.dark) 0xff353842.toInt() else 0xffdfe4eb.toInt()
        canvas.drawRect(60f, 740f, 1020f, 742f, pen)
        for ((i, row) in fields(c).withIndex()) {
            val y = 895f + 158f * i
            line(row.first, 60f, y, normal, Paint.Align.LEFT, hint)
            line(row.second, 1020f, y + if (l.split) 9f else -3f, normal, Paint.Align.RIGHT)
        }
        line("完成", 540f, 1740f, 51f, color = if (l.dark) 0xff70d9a8.toInt() else 0xff1a7760.toInt())
        return compressIfNeeded(l,image)
    }

    private fun compressIfNeeded(l: Layout, image: Bitmap): Bitmap {
        if (!l.compressed) return image
        val bytes = ByteArrayOutputStream().use { stream ->
            check(image.compress(Bitmap.CompressFormat.JPEG, 54, stream))
            stream.toByteArray()
        }
        image.recycle()
        return checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
    }

    fun run(selection: String, send: (String) -> Unit) {
        val selected = selection.substringAfter(':').split(',').toSet()
        val probe = selection.startsWith("probe:")
        val trace = probe || selection.startsWith("images:")
        val chosen = when (selection) {
            "imageAudit" -> examples.take(24)
            "imageHoldout" -> examples.drop(24)
            "imageSafety" -> safety
            "imageLayout" -> varied
            else -> (examples+safety+varied).filter { c -> selected.any { it.substringAfter('/') == c.id } }
        }
        check(chosen.isNotEmpty())
        var total = 0
        var hits = 0
        var spurious = 0
        var wrong = 0
        for ((profile, layout) in layouts + variedLayouts) for (c in chosen) {
            if ((profile in variedLayouts) != (c in varied)) continue
            if (trace && c.id !in selected && "$profile/" + c.id !in selected) continue
            val input = if (profile in variedLayouts) drawLayout(c,profile,layout) else draw(c,layout)
            if (probe) {
                OcrScaleCheck.run(input,profile + "/" + c.id,c.source,layout.dark,send)
                continue
            }
            val amount = c.value.substringAfter('¥').replace(",", "").toDouble()
            val ready = CountDownLatch(1)
            var output: PaymentReading? = null
            val start = SystemClock.elapsedRealtime()
            var attempts = ""
            fun show(r: PaymentReading?) = r?.let {
                (it.payment?.amount?.toString() ?: "-") + " " + it.text.replace('\n','/').replace('\t',' ').take(260)
            }.orEmpty()
            if (trace) {
                LocalOcr.readPasses(input, c.source) { a,b ->
                    output = PaymentReading.imageResult(c.source, a,b)
                    attempts = show(a) + " || " + show(b)
                    ready.countDown()
                }
            } else LocalOcr.readPayment(input, c.source) { output = it; ready.countDown() }
            check(ready.await(95, TimeUnit.SECONDS)) { "engine timeout: $profile / " + c.id }
            val elapsed = SystemClock.elapsedRealtime() - start
            val actual = output?.payment
            val group = when {
                c.category == null && actual != null -> { spurious++; "falsePositive" }
                c.category == null -> "skip"
                actual == null -> "missing"
                actual.amount != amount -> { wrong++; "amount" }
                actual.type != c.type -> { wrong++; "direction" }
                actual.category != c.category -> "category"
                else -> "correct"
            }
            total++
            if (group == "correct" || group == "skip") hits++
            val detail = output?.text?.replace('\n', '/')?.replace('\t',' ')?.take(360).orEmpty()
            if (trace) send("TRACE\t$profile\t"+c.id+"\t"+attempts)
            val original = sourceLines(c, profile).joinToString("↵")
            send(listOf("PIC", profile, c.id, c.source, c.status, c.value, c.category.orEmpty(), c.type,
                group, actual?.amount ?: "", actual?.type ?: "", actual?.category.orEmpty(),
                actual?.merchant.orEmpty(), elapsed, detail, original).joinToString("\t"))
        }
        if (!probe) send("SUMMARY $hits/$total unsafe=$spurious wrong=$wrong")
    }
}
