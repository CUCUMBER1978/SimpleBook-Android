package com.simplebook

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import com.simplebook.service.WordGlyphs

/** 对完整中文字形和真实相近词做正反验证，尤其不能把未完成、失败和相似店名当作命中。 */
internal object WordGlyphCheck {
    fun run(send: (String) -> Unit) {
        val examples = mapOf(
            "支付成功" to listOf("支付成本", "支付成", "支付中", "支付失败", "支付未成功", "支付完成", "付款成功", "支付咸功", "支付成中"),
            "扣款成功" to listOf("扣款失败", "未扣款成功", "扣款成", "扣款确认", "收款成功"),
            "退款已到账" to listOf("还款已到账","還款已到账","還款已到架","退款未到账","退款已撤销","退款已到帐","退款在途中"),
            "工资到账" to listOf("工资未到账", "工资到贴", "工资待付", "工资到帐"),
            "拼单成功" to listOf("拼单已取消", "拼单成", "并单成功", "开单成功", "拼单失败"),
            "缴费成功" to listOf("缴费中", "缴费成本", "缴费失败"),
            "交易成功" to listOf("交易完成", "交易未成功", "交易成本", "交品成功", "交昂成功", "交费成功", "提交成功"),
            "收款成功" to listOf("收款失败","收款中","收款成本","收款成","未收款","付款成功"),
            "永辉超市" to listOf("永辉起市","永晖超市","永辉都市","永辉市场","水辉超市"),
            "新华书店" to listOf("新平书店", "新卒书店", "中华书店", "新化书店", "新华酒店"),
            "肯德基" to listOf("肯德其", "肯德其家", "肯穗基", "貴德基"),
            "滴滴出行" to listOf("滴酒出行", "滴滴旅行", "滴出行", "滴滴出门")
        )
        var yes = 0
        var hit = 0
        var no = 0
        var errors = 0
        for (size in listOf(36, 49, 72, 86)) for (bold in listOf(false,true)) for (dark in listOf(false,true)) {
            val font = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size.toFloat()
                typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                color = if (dark) Color.WHITE else Color.rgb(22,24,27)
            }
            val image = Bitmap.createBitmap(750,212,Bitmap.Config.ARGB_8888)
            val canvas = Canvas(image)
            try {
                for ((name, others) in examples) for (label in others + name) {
                    image.eraseColor(if (dark) Color.rgb(21,31,38) else Color.WHITE)
                    canvas.drawText(label, 72f, 143f, font)
                    val bounds = Rect()
                    font.getTextBounds(label,0,label.length,bounds)
                    bounds.offset(72,143)
                    val result = WordGlyphs.confirms(image, bounds, name)
                    if (label == name) {
                        yes++
                        if (result) hit++
                    } else {
                        no++
                        if (result && ++errors <= 8) send("WORD_ERROR $label -> $name $size $bold $dark")
                    }
                }
            } finally { image.recycle() }
        }
        send("WORD_SUMMARY positive=$yes hit=$hit negative=$no falseAccept=$errors")
        check(errors == 0)
    }
}
