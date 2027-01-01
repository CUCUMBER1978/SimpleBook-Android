package com.simplebook

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.simplebook.parser.PaymentReading
import com.simplebook.parser.ScreenLine
import java.util.concurrent.TimeUnit

/**
 * 只在测试 APK 中对自绘图测量不同字号与对比度的读数。不传入期望答案，不改动应用的判定。
 * 输出仅用于分析图像处理的影响，不能算入正式回归。
 */
internal object OcrScaleCheck {
    private val variants = listOf(
        0.86f to 1.35f, 1f to 1.25f, 1f to 1.75f,
        0.92f to 1.2f, 0.80f to 1.5f, 0.72f to 1.15f,
        0.66f to 1.7f, 1.06f to 1.1f, 1.18f to 1.4f,
        1.28f to 1.1f, 0.9f to 2.2f, 1.12f to 2.2f
    )

    fun run(input: Bitmap, name: String, source: String, dark: Boolean, send: (String) -> Unit) {
        val engine = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        try {
            for ((zoom, factor) in variants) {
                val w = (input.width * zoom).toInt()
                val h = (input.height * w.toFloat() / input.width).toInt()
                val copy = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                try {
                    val gain = if (dark) -factor else factor
                    val bias = 128f - gain * 144f
                    val matrix = ColorMatrix().apply { setSaturation(0f) }
                    matrix.postConcat(ColorMatrix(floatArrayOf(
                        gain,0f,0f,0f,bias, 0f,gain,0f,0f,bias, 0f,0f,gain,0f,bias, 0f,0f,0f,1f,0f
                    )))
                    val pen = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(matrix) }
                    Canvas(copy).apply {
                        drawColor(Color.WHITE)
                        drawBitmap(input,null,Rect(0,0,w,h),pen)
                    }
                    val result = Tasks.await(engine.process(InputImage.fromBitmap(copy,0)),95,TimeUnit.SECONDS)
                    val read = result.textBlocks.flatMap { block -> block.lines.map {
                        val box = it.boundingBox
                        ScreenLine(it.text,box?.left ?: 0,box?.top ?: 0,box?.bottom ?: 0)
                    } }
                    val raw = ScreenLine.inReadingOrder(read).joinToString("\n")
                    val p = PaymentReading.read(source,raw).payment
                    send(listOf("SCALE",name,zoom,factor,p?.amount ?: "-",raw.replace('\n','/').replace('\t',' ')).joinToString("\t"))
                } finally {
                    copy.recycle()
                }
            }
        } finally {
            engine.close()
            input.recycle()
        }
    }
}
