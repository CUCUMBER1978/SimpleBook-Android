package com.simplebook.service

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.Text
import com.simplebook.parser.ReceiptHeading
import com.simplebook.parser.MerchantVocabulary
import com.simplebook.parser.ReceiptAmounts
import com.simplebook.parser.ReceiptImageAmount
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.simplebook.parser.PaymentParser
import com.simplebook.parser.PaymentEvidence
import com.simplebook.parser.PaymentReading
import com.simplebook.parser.ScreenLine
import com.simplebook.parser.WalletHistory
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
    private fun contrast(input: Bitmap, dark: Boolean, smaller: Boolean, enhance: Boolean, refine: Boolean = false): Bitmap? {
        // 在 ¥ 与 4 冲突时改用和整图双读不同的采样比例，减少相邻笔画黏连。
        val scale = if (refine) 0.66f else if (!smaller) 1f else if (input.width >= 1000) 0.48f else 0.72f
        val ratio = minOf(scale, (if (smaller) 1080f else 1440f) / input.width, 3200f / input.height)
        val width = (input.width * ratio).toInt().coerceAtLeast(1)
        val height = (input.height * width.toFloat() / input.width).toInt().coerceAtLeast(1)
        val out = try { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) }
            catch (_: OutOfMemoryError) { return null }
        val canvas = android.graphics.Canvas(out)
        // 首遍只反转明暗，保留小字的笔画和抗锯齿。第二遍再增强对比度。
        val level = if (refine) 1.7f else 2.2f
        val gain = if (!enhance) -1f else if (dark) -level else level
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

    /**
     * 根据检测到的行框定位可疑标题或金额。对同一小块做三种字号与对比度的复核，
     * 不把裁剪结果单独当成付款回执。失败时沿用原先的整图双读流程。
     */
    private fun verificationSamples(input: Bitmap, box: android.graphics.Rect, wide: Boolean): Bitmap? {
        val h = box.height()
        if (h < 8 || box.width() !in h..h * 13 || h > input.height / 3) return null
        // 当货币符号与首位黏连时，行框常漏掉左侧笔画。多保留半个字宽，避免切掉正负号。
        val src = android.graphics.Rect(box).apply { inset(if (wide) -h * 2 / 3 else -h / 5, if (wide) -h / 4 else -h / 6) }
        if (!src.intersect(0, 0, input.width, input.height) || src.isEmpty) return null
        val width = (src.width() * 104f / src.height() + 48f).toInt().coerceIn(256, 1056)
        val output = Bitmap.createBitmap(width, 364, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(output)
        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        canvas.drawColor(android.graphics.Color.WHITE)
        val levels = if (wide) floatArrayOf(1.4f, 2.2f, 1f) else floatArrayOf(1f, 1.5f, 2.15f)
        val sizes = if (wide) floatArrayOf(45f, 73f, 121f) else floatArrayOf(58f, 84f, 110f)
        // 白色页面中的深色回执卡也会用反白字。根据这个行框两侧估计局部底色。
        val dark = listOf(src.left,src.right - 1).flatMap { x ->
            listOf(src.top,src.centerY(),src.bottom - 1).map { y -> input.getPixel(x,y) }
        }.count { android.graphics.Color.green(it) < 122 } >= 4
        var y = 20f
        for ((index, size) in sizes.withIndex()) {
            val scale = minOf(size / src.height(), (width - 32f) / src.width())
            val x = (width - src.width() * scale) / 2f
            val gain = if (dark) -levels[index] else levels[index]
            val bias = (if (dark) 128f else 148f) - gain * (if (dark) 128f else 148f)
            val matrix = android.graphics.ColorMatrix().apply { setSaturation(0f) }
            matrix.postConcat(android.graphics.ColorMatrix(floatArrayOf(
                gain,0f,0f,0f,bias, 0f,gain,0f,0f,bias, 0f,0f,gain,0f,bias, 0f,0f,0f,1f,0f
            )))
            paint.colorFilter = android.graphics.ColorMatrixColorFilter(matrix)
            canvas.drawBitmap(input,src,android.graphics.RectF(x,y,width-x,y+src.height()*scale),paint)
            y += size + 32f
        }
        return output
    }

    private val shopField = Regex("""[|丨]?(?:商户名称|商户全称|商家名[称和]|门店名[称和]|店铺名称|收款商户|收款方)[:：]?""")
    private val originalPrice = Regex("""[|丨]?(?:原订单金额|原支付金额|订单金额|商品总价)[:：]?""")

    private val ambiguousDebit = Regex("""一\d{1,6}[.,，]\d{2}""")
    private val paidDetail = Regex("""(?m)^当前状态[ \t:：]*\n?[ \t]*(?:支付|付款|交易|扣款|扣费)成功$""")
    private val detailStamp = Regex("""(?m)^(?:支付|付款|交[易品晶吊]|扣款)[时吋時][间間][ \t:：]*\n?[ \t]*20\d{2}[-./年]""")

    private val refundAmount = Regex("""[+＋][¥￥]\d{1,6}[.,，]\d{2}""")
    private val transactionHeading = Regex("""交[一-龥]成功""")
    private val blurredRefund = Regex("""[退還还]款已到[一-龥]""")

    // 不将相近店名直接映射到品牌。只在店名字段的像素与一整条本机字形相符时参与分类。
    private fun checkFields(bitmap: Bitmap, text: String, lines: List<Text.Line>): String {
        val rows = text.lines().toMutableList()
        for (i in 1 until minOf(24, rows.size)) {
            val row = rows[i]
            val prev = rows[i - 1]
            if (i < 7 && ambiguousDebit.matches(row) && rows.getOrNull(i + 1)?.startsWith("当前状态") == true &&
                paidDetail.containsMatchIn(text) && detailStamp.containsMatchIn(text) &&
                "方式" in text && "商品" in text && rows.count { ambiguousDebit.matches(it) } == 1) {
                val box = lines.singleOrNull { it.text == row }?.boundingBox ?: continue
                val target = "-" + row.drop(1).replace(',', '.').replace('，', '.')
                if (AmountGlyphs.confirmsDebit(bitmap, box, target)) rows[i] = target
            } else if (prev == "当前状态" && row != "交易成功" && transactionHeading.matches(row) &&
                "支付方式" in rows && "商品" in text && detailStamp.containsMatchIn(text)) {
                // “易”在小字号下偶尔误识为“昂”。只读当前状态对应的四个原字，
                // 不触及商家名称、其他行的成功字样，也不把“交费成功”直接改成交易。
                val box = lines.singleOrNull { it.text == row }?.boundingBox ?: continue
                if (WordGlyphs.confirms(bitmap, box, "交易成功", row)) rows[i] = "交易成功"
            } else if (prev == "当前状态" && row == "支付成中" && "支付方式" in rows &&
                "支付时间" in rows && rows.getOrNull(i - 2)?.let(ambiguousDebit::matches) == true) {
                // 当前状态和负号同时模糊时，先独立验证文字。负号仍需要另一遍读到相同金额。
                val box = lines.singleOrNull { it.text == row }?.boundingBox ?: continue
                if (WordGlyphs.confirms(bitmap, box, "支付成功", row)) rows[i] = "支付成功"
            } else if (prev == "当前状态" && row != "退款已到账" && blurredRefund.matches(row) &&
                rows.getOrNull(i - 2)?.let { refundAmount.matches(it) } == true &&
                "退款时间" in rows && "退款方式" in rows && "原支付金额" in rows) {
                // 不直接把还款当退款。需要正向金额、完整退款字段及原图五个字逐字相符。
                val box = lines.singleOrNull { it.text == row }?.boundingBox ?: continue
                if (WordGlyphs.confirms(bitmap, box, "退款已到账", row)) rows[i] = "退款已到账"
            } else if (shopField.matches(prev)) {
                val candidates = MerchantVocabulary.visualCandidates(row)
                if (candidates.isEmpty()) continue
                // 详情页常在标题和“商户全称”两处显示相同店名。复核字段同行的字形，
                // 不能拿标题、推荐栏或上一笔记录的同名片段代替当前商户。
                val matches = lines.filter { it.text == row }
                val box = if (matches.size == 1) matches.single().boundingBox else {
                    val label = lines.singleOrNull { it.text == prev }?.boundingBox ?: continue
                    matches.mapNotNull { it.boundingBox }.singleOrNull { r ->
                        r.left >= label.right && kotlin.math.abs(r.centerY() - label.centerY()) <= label.height() / 2
                    }
                } ?: continue
                candidates.singleOrNull { WordGlyphs.confirms(bitmap, box, it, row) }?.let { rows[i] = it }
            } else if (row.startsWith('$') && originalPrice.matches(prev)) {
                // 原订单字段也会把 ¥ 读成 $。只有原像素同时印证人民币符号和原来的每一位数字才可恢复。
                val box = lines.singleOrNull { it.text == row }?.boundingBox ?: continue
                val proof = AmountGlyphs.read(bitmap, box)
                if (proof != null && proof == "¥" + row.drop(1).replace(',', '.')) rows[i] = proof
            }
        }
        return rows.joinToString("\n")
    }

    private fun readOriginal(engine: TextRecognizer, bitmap: Bitmap, recycle: Boolean, source: String,
                             peer: PaymentReading? = null, confirmed: (Double) -> Unit = {},
                             done: (String?) -> Unit) {
        read(engine, bitmap, recycle = false) { text, lines ->
            fun finish(value: String?) {
                if (recycle) bitmap.recycle()
                done(value)
            }
            if (text.isNullOrBlank()) {
                finish(text)
                return@read
            }
            // 一次只保留一个小块，缺框或可用内存不足时保留整图读数。
            fun proofOf(line: Text.Line, wide: Boolean = false, next: (String?) -> Unit) {
                val focus = try {
                    line.boundingBox?.let { verificationSamples(bitmap, it, wide) }
                } catch (_: OutOfMemoryError) {
                    null
                } catch (_: Exception) {
                    null
                }
                if (focus == null) next(null) else read(engine, focus) { proof, _ -> next(proof) }
            }
            fun checkTitle(originalText: String) {
                val value = checkFields(bitmap, originalText, lines)
                val heading = lines.singleOrNull { ReceiptHeading.candidate(it.text) != null }
                // 有退款金额而缺少状态时，解析器本来就会拦截。仅当待核对的标题
                // 有可能补齐该笔回执时才局部重读，最终仍须从图片读到完整标题。
                val refund = heading?.let { ReceiptHeading.candidate(it.text) }?.startsWith("退款") == true &&
                    "退款金" in value
                if (heading == null || PaymentParser.reviewAmounts(value).isEmpty() ||
                    !refund && PaymentParser.blocksAutomaticResult(source, value)) {
                    finish(value)
                    return
                }
                val expected = ReceiptHeading.candidate(heading.text)
                if (expected != null && heading.boundingBox?.let { WordGlyphs.confirms(bitmap, it, expected, heading.text) } == true) {
                    finish(ReceiptHeading.verified(value, heading.text, expected))
                } else if (heading.text == "支付成本" || heading.text == "支付成中") {
                    // 成本或处理中字样必须由完整像素确认，不能靠另一遍 OCR 猜成成功。
                    finish(value)
                } else proofOf(heading) { proof -> finish(ReceiptHeading.verified(value, heading.text, proof)) }
            }
            // 从原位置逐字复核异常金额。单靠字形不能确认支付状态、商家或交易方向。
            val suspect = lines.firstOrNull { ReceiptImageAmount.candidate(text, it.text) }
            val box = suspect?.boundingBox
            if (suspect != null && box != null) {
                val pixels = AmountGlyphs.read(bitmap, box)
                val checked = ReceiptImageAmount.verified(text, suspect.text, pixels)
                if (checked != text) {
                    checkTitle(checked)
                    return@read
                }
                val bare = ReceiptImageAmount.unmarkedFour(suspect.text)
                if (pixels == null && bare != null && AmountGlyphs.confirmsBare(bitmap, box, bare)) {
                    bare.toDoubleOrNull()?.let(confirmed)
                }
            }
            val other = peer?.takeUnless { it.needsAmountCheck }?.payment
            val main = lines.singleOrNull { ReceiptAmounts.candidate(it.text, text, other) }
            if (main == null) checkTitle(text) else proofOf(main) { proof ->
                val checked = ReceiptAmounts.verified(text, main.text, other, proof)
                if (checked != text || proof == null) checkTitle(checked)
                else proofOf(main, wide = true) { wider ->
                    // 若已读到相反的货币金额，不得因另一次读数恰好符合就忽略冲突。
                    val both = listOfNotNull(proof,wider).joinToString("\n")
                    checkTitle(ReceiptAmounts.verified(text, main.text, other, both))
                }
            }
        }
    }

    internal fun readPayment(bitmap: Bitmap, source: String, done: (PaymentReading?) -> Unit) {
        readPasses(bitmap, source) { first, second ->
            done(PaymentReading.imageResult(source, first, second))
        }
    }

    // 两遍结果在合并前独立保留，便于用同一组合成图检验哪一遍读到了状态或金额。
    internal fun readPasses(bitmap: Bitmap, source: String, done: (PaymentReading?, PaymentReading?) -> Unit) {
        fun parse(text: String?) = text?.let { runCatching { PaymentReading.read(source, it) }.getOrNull() }
        // 仅在本张图片的处理期间持有模型。避免第二遍增强时关闭并重新装载同一批资源。
        val engine = runCatching { TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build()) }.getOrNull()
        if (engine == null) {
            bitmap.recycle()
            done(null, null)
            return
        }
        fun complete(first: PaymentReading?, second: PaymentReading?) {
            runCatching { engine.close() }
            done(first, second)
        }
        val dark = runCatching { darkBackground(bitmap) }.getOrDefault(false)
        fun adjusted(smaller: Boolean, enhance: Boolean) =
            try { contrast(bitmap, dark, smaller, enhance) } catch (_: Exception) { null }
        val primary = if (dark) adjusted(smaller = false, enhance = false) ?: bitmap else bitmap
        var primaryBare: Double? = null
        readOriginal(engine, primary, primary !== bitmap, source, confirmed = { primaryBare = it }) { first ->
            val initial = parse(first)?.copy(verifiedBare = primaryBare)
            // 有支付金额但缺少商户、场景时也尝试增强。清晰的完整结果只识别一次。
            val retry = initial?.payment?.let { it.needsDetails || initial.needsAmountCheck ||
                PaymentEvidence.reference(initial.text, it) != null
            } ?: (source == "screenshot" || first.isNullOrBlank() ||
                PaymentParser.resultHint(source, first) || PaymentParser.reviewAmounts(first).isNotEmpty() ||
                Regex("支付|付款|转账|收款|退还|待对方|确认收款|交易详情").containsMatchIn(first))
            // 不再将窄图中已经较小的小数位继续缩小。无单位读数需要保留首位数字再核对。
            val keepSize = initial?.needsAmountCheck == true ||
                dark && initial?.payment == null || initial?.payment != null && bitmap.width < 1000
            val alternate = if (retry) adjusted(smaller = !keepSize, enhance = true) else null
            if (alternate == null) {
                bitmap.recycle()
                complete(initial, null)
                return@readOriginal
            }
            // 普通截图保留到第二遍结束，长图不额外占用内存。疑似 ¥/4 的主金额冲突
            // 允许从原始像素换一种字号复验一次，不能把失败或纯数字当作证明。
            val retain = (initial?.payment != null || source == "com.tencent.mm" ||
                source == "com.eg.android.AlipayGphone") && bitmap.width.toLong() * bitmap.height <= 4_650_000
            if (!retain) bitmap.recycle()
            var alternateBare: Double? = null
            readOriginal(engine, alternate, true, source, initial, confirmed = { alternateBare = it }) { next ->
                val rechecked = if (first != null && next != null)
                    WalletHistory.recheckClock(first, next) else first
                val original = if (rechecked == first) initial else parse(rechecked)?.copy(verifiedBare = primaryBare)
                val checked = if (next != null && first != null)
                    WalletHistory.recheckClock(next, first) else next
                val second = parse(checked)?.copy(verifiedBare = alternateBare)
                // 账单上的负号和小数位可能在增强时消失。只允许没有反证的一遍让位给
                // 另一整图复读，复读仍须独立确认同一笔金额和方向。不能标记裸数为有币种。
                val kept = original?.takeIf { it.needsAmountCheck } ?: second?.takeIf { it.needsAmountCheck }
                val partial = if (kept === original) second else original
                val retryBare = retain && kept?.payment != null && partial != null &&
                    partial.allowsAnotherRead(source, kept.payment)
                val verify = retryBare || retain && original != null && second != null &&
                    (ReceiptAmounts.recheck(original, second) != null || ReceiptAmounts.recheck(second, original) != null)
                val extra = if (!verify) null else try {
                    contrast(bitmap, dark, smaller = false, enhance = true, refine = true)
                } catch (_: Exception) { null }
                if (retain) bitmap.recycle()
                if (extra == null || original == null || second == null) {
                    complete(original, second)
                } else read(engine, extra) { value, _ ->
                    val proof = parse(value)
                    if (retryBare) {
                        val fresh = kept.copy(historical = kept.historical || partial.historical)
                        if (proof?.payment != null && proof.payment.amount == kept.payment.amount &&
                            proof.payment.type == kept.payment.type &&
                            !PaymentEvidence.differentReference(proof.payment, kept.payment) &&
                            !PaymentEvidence.differentMerchants(proof.payment, kept.payment)) {
                            complete(fresh, proof)
                        } else {
                            // 复读无效时保留前两遍，且不能丢失任何一遍的历史证据。
                            complete(original.copy(historical = original.historical || proof?.historical == true), second)
                        }
                    } else {
                        complete(ReceiptAmounts.checkedAgain(source, original, second, proof),
                            ReceiptAmounts.checkedAgain(source, second, original, proof))
                    }
                }
            }
        }
    }

    private fun read(engine: TextRecognizer, bitmap: Bitmap, recycle: Boolean = true,
                     done: (String?, List<Text.Line>) -> Unit) {
        fun finish(text: String?, lines: List<Text.Line> = emptyList()) {
            if (recycle) bitmap.recycle()
            done(text, lines)
        }
        try {
            engine.process(InputImage.fromBitmap(bitmap, 0)).addOnCompleteListener { task ->
                val blocks = if (task.isSuccessful) task.result.textBlocks.flatMap { it.lines } else emptyList()
                val text = if (task.isSuccessful) {
                    val lines = blocks.map { line ->
                        val box = line.boundingBox
                        ScreenLine(line.text, box?.left ?: 0, box?.top ?: 0, box?.bottom ?: 0)
                    }
                    ScreenLine.inReadingOrder(lines).joinToString("\n")
                } else null
                finish(text, blocks)
            }
        } catch (_: Exception) { finish(null) }
    }
}
