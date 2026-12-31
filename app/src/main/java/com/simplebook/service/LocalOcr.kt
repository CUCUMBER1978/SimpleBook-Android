package com.simplebook.service

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.simplebook.parser.PaymentParser
import com.simplebook.parser.PaymentEvidence
import com.simplebook.parser.PaymentReading
import com.simplebook.parser.ScreenLine
import com.simplebook.parser.needsDetails

object LocalOcr {
    // 深底白字直接识别可能把「¥12.50」读作「2.50」，即便商家已经读全也会算错。
    // 先在原分辨率下转为浅底，再识别文字。不要凭缺失的数字猜金额。
    private fun darkBackground(input: Bitmap): Boolean {
        var dark = 0
        for (x in 1..5) for (y in 1..5) {
            val color = input.getPixel(input.width*x/6,input.height*y/6)
            if (android.graphics.Color.green(color) < 108 && android.graphics.Color.alpha(color) >= 128) dark++
        }
        return dark > 14
    }

    // 仅在内存中处理。限制长截图和高分辨率窗口的临时位图大小。
    private fun contrast(input: Bitmap, dark: Boolean, smaller: Boolean, enhance: Boolean): Bitmap? {
        val scale = if (!smaller) 1f else if (input.width >= 1000) 0.48f else 0.72f
        val ratio = minOf(scale, (if (smaller) 1080f else 1440f) / input.width, 3200f / input.height)
        val width = (input.width * ratio).toInt().coerceAtLeast(1)
        val height = (input.height * width.toFloat() / input.width).toInt().coerceAtLeast(1)
        val out = try { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) }
            catch (_: OutOfMemoryError) { return null }
        val canvas = android.graphics.Canvas(out)
        // 首遍只反转明暗，保留小字的笔画和抗锯齿。第二遍再增强对比度。
        val gain = if (!enhance) -1f else if (dark) -2.2f else 2.2f
        val bias = if (!enhance) 255f else 128f - gain * 144f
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

    internal fun readPayment(bitmap: Bitmap, source: String, done: (PaymentReading?) -> Unit) {
        fun parse(text: String?) = text?.let { runCatching { PaymentReading.read(source, it) }.getOrNull() }
        val dark = runCatching { darkBackground(bitmap) }.getOrDefault(false)
        fun adjusted(smaller: Boolean, enhance: Boolean) =
            try { contrast(bitmap, dark, smaller, enhance) } catch (_: Exception) { null }
        val primary = if (dark) adjusted(smaller = false, enhance = false) ?: bitmap else bitmap
        read(primary, recycle = primary !== bitmap) { first ->
            val original = parse(first)
            // 有支付金额但缺少商户、场景时也尝试增强。清晰的完整结果只识别一次。
            val retry = original?.payment?.let { it.needsDetails || original.needsAmountCheck ||
                PaymentEvidence.reference(original.text, it) != null
            } ?: (source == "screenshot" || first.isNullOrBlank() ||
                PaymentParser.resultHint(source, first) || PaymentParser.reviewAmounts(first).isNotEmpty() ||
                Regex("支付|付款|转账|收款|退还|待对方|确认收款|交易详情").containsMatchIn(first))
            val keepSize = dark && (original?.payment == null || original.needsAmountCheck)
            val alternate = if (retry) adjusted(smaller = !keepSize, enhance = true) else null
            bitmap.recycle()
            if (alternate == null) {
                done(PaymentReading.imageResult(source, original, null))
                return@read
            }
            read(alternate) { next ->
                done(PaymentReading.imageResult(source, original, parse(next)))
            }
        }
    }

    private fun read(bitmap: Bitmap, recycle: Boolean = true, done: (String?) -> Unit) {
        val engine = runCatching { TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build()) }.getOrNull()
        fun finish(text: String?) {
            if (recycle) bitmap.recycle()
            engine?.close()
            done(text)
        }
        try {
            if (engine == null) { finish(null); return }
            engine.process(InputImage.fromBitmap(bitmap, 0)).addOnCompleteListener { task ->
                val text = if (task.isSuccessful) {
                    val lines = task.result.textBlocks.flatMap { it.lines }.map { line ->
                        val box = line.boundingBox
                        ScreenLine(line.text, box?.left ?: 0, box?.top ?: 0, box?.bottom ?: 0)
                    }
                    ScreenLine.inReadingOrder(lines).joinToString("\n")
                } else null
                finish(text)
            }
        } catch (_: Exception) { finish(null) }
    }
}
