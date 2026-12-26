package com.simplebook.service

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions

object LocalOcr {
    // 走真实图片编码、解码和中文 OCR 路径，不将示例文字直接传给解析器。
    fun check(done: (String) -> Unit) {
        checkImage(false) { wx ->
            checkImage(true) { ali -> done("微信 $wx\n支付宝 $ali") }
        }
    }

    private fun checkImage(alipay: Boolean, done: (String) -> Unit) {
        val img = Bitmap.createBitmap(1080, 1800, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(img)
        canvas.drawColor(android.graphics.Color.WHITE)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.CENTER
            textSize = 64f
            color = 0xff068555.toInt()
        }
        canvas.drawText(if (alipay) "付款成功" else "微信转账",540f,310f,paint)
        paint.color = android.graphics.Color.BLACK
        paint.textSize = 52f
        canvas.drawText(if (alipay) "测试咖啡店" else "测试昵称",540f,600f,paint)
        paint.textSize = 154f
        canvas.drawText(if (alipay) "¥12.50" else "¥0.01",540f,830f,paint)
        paint.textSize = 38f
        canvas.drawText(if (alipay) "已优惠 ¥2.00" else "1天内对方未收款，将退还给你。提醒对方收款",540f,1020f,paint)
        canvas.drawText(if (alipay) "返回商家" else "转账时间",540f,1210f,paint)
        val bytes = java.io.ByteArrayOutputStream().use { out ->
            img.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
        img.recycle()
        read(android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.size)) { text ->
            val info = text?.let { com.simplebook.parser.PaymentParser.parseScreen(if (alipay) "com.eg.android.AlipayGphone" else "com.tencent.mm", it) }
            done(when {
                text == null -> "图片识别服务不可用"
                alipay && info?.amount == 12.50 && info.type == 0 -> "通过 · 支出 ¥12.50"
                !alipay && info?.amount == 0.01 && info.category == "转账" && info.type == 0 -> "通过 · 转账支出 ¥0.01"
                else -> "示例识别未通过，读到：" + text.take(80)
            })
        }
    }

    // 同一张窗口图可再做一次对比度和字号调整。原图与处理图只在内存中使用。
    private fun contrast(input: Bitmap): Bitmap {
        val width = (input.width * 0.72f).toInt().coerceIn(1, 1080)
        val height = (input.height * width.toFloat() / input.width).toInt().coerceAtLeast(1)
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        var dark = 0
        for (x in 1..5) for (y in 1..5) {
            val color = input.getPixel(input.width*x/6,input.height*y/6)
            if (android.graphics.Color.green(color) < 108) dark++
        }
        val gain = if (dark > 14) -2.2f else 2.2f
        val bias = 128f - gain * 144f
        val matrix = android.graphics.ColorMatrix().apply { setSaturation(0f) }
        matrix.postConcat(android.graphics.ColorMatrix(floatArrayOf(
            gain,0f,0f,0f,bias, 0f,gain,0f,0f,bias, 0f,0f,gain,0f,bias, 0f,0f,0f,1f,0f
        )))
        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = android.graphics.ColorMatrixColorFilter(matrix)
        }
        canvas.drawColor(android.graphics.Color.WHITE)
        canvas.drawBitmap(input,null,android.graphics.Rect(0,0,width,height),paint)
        return out
    }

    fun readPayment(bitmap: Bitmap, source: String, done: (String?) -> Unit) {
        val parser = com.simplebook.parser.PaymentParser
        read(bitmap, recycle = false) { first ->
            val firstInfo = first?.let { runCatching { parser.parseScreen(source, it) }.getOrNull() }
            if (firstInfo != null) {
                bitmap.recycle()
                done(first)
                return@read
            }
            val firstAmounts = first?.let {
                runCatching { parser.reviewAmounts(it) }.getOrDefault(emptyList())
            }.orEmpty()
            // 手动截图总是再做一次对比度处理。深色支付页可能第一次返回空文本。
            val retry = source == "screenshot" || first.isNullOrBlank() ||
                parser.resultHint(source, first.orEmpty()) || firstAmounts.isNotEmpty() ||
                Regex("支付|付款|转账|收款|退还|待对方|确认收款|交易详情").containsMatchIn(first.orEmpty())
            val adjusted = try { if (retry) contrast(bitmap) else null } catch (_: Exception) { null }
            bitmap.recycle()
            if (adjusted == null) {
                done(first)
                return@read
            }
            read(adjusted) { next ->
                val found = next?.let { runCatching { parser.parseScreen(source, it) }.getOrNull() }
                val secondAmounts = next?.let {
                    runCatching { parser.reviewAmounts(it) }.getOrDefault(emptyList())
                }.orEmpty()
                // 重试不得把已经识别到的金额替换成别的数值。
                val compatible = found != null && (firstAmounts.isEmpty() ||
                    firstAmounts.any { kotlin.math.abs(it - found.amount) < 0.005 })
                when {
                    compatible -> done(next)
                    first.isNullOrBlank() && !next.isNullOrBlank() -> done(next)
                    firstAmounts.isEmpty() && secondAmounts.isNotEmpty() -> done(next)
                    secondAmounts.size > firstAmounts.size -> done(next)
                    else -> done(first ?: next)
                }
            }
        }
    }

    fun read(bitmap: Bitmap, recycle: Boolean = true, done: (String?) -> Unit) {
        val engine = runCatching { TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build()) }.getOrNull()
        fun finish(text: String?) {
            if (recycle) bitmap.recycle()
            engine?.close()
            done(text)
        }
        try {
            if (engine == null) { finish(null); return }
            engine.process(InputImage.fromBitmap(bitmap, 0)).addOnCompleteListener { task ->
                val text = if (task.isSuccessful) task.result.textBlocks.flatMap { it.lines }
                    .sortedWith(compareBy({ (it.boundingBox?.centerY() ?: 0) / 24 }, { it.boundingBox?.left ?: 0 }))
                    .joinToString("\n") { it.text } else null
                finish(text)
            }
        } catch (_: Exception) { finish(null) }
    }
}

