import com.simplebook.parser.PaymentParser
import com.simplebook.parser.PaymentReading
import com.simplebook.parser.PaymentNotice
import com.simplebook.parser.ReceiptHeading
import com.simplebook.parser.ReceiptAmounts
import java.util.Calendar
import java.util.GregorianCalendar

/** 本轮修复的关键边界，同一份校验在桌面 JVM 与 Android ICU 运行。 */
fun main() {
    val wx = "com.tencent.mm"
    val ali = "com.eg.android.AlipayGphone"
    val shot = "screenshot"
    var count = 0
    val errors = mutableListOf<String>()
    fun verify(ok: Boolean, msg: String) {
        count++
        if (!ok) errors.add(msg)
    }
    fun pay(text: String, value: Double, category: String, direction: Int = 0) {
        val result = PaymentParser.parseScreen(ali, text)
        verify(result?.amount == value && result.type == direction && result.category == category, "$text -> $result")
    }
    fun skip(text: String) {
        val result = PaymentParser.parseScreen(wx,text)
        verify(result == null, "$text -> $result")
    }
    fun image(text: String) = PaymentReading.read(shot,text)
    fun pair(a: String,b: String) = PaymentReading.imageResult(shot,image(a),image(b))?.payment

    val clock = GregorianCalendar(2028, Calendar.MARCH, 1, 0, 2, 0).timeInMillis
    for (label in listOf("支付时间","收款时间","本次退款时间","交易时间")) {
        verify(PaymentParser.isHistoricalResult(label+"：昨日23时58分59秒",clock), "leap day before $label")
        verify(!PaymentParser.isHistoricalResult(label+"：昨天23时59分00秒",clock), "leap day exact $label")
        verify(PaymentParser.isHistoricalResult(label+"：2028年02月29日 23时58分",clock), "CN minute $label")
        verify(!PaymentParser.isHistoricalResult(label+"：今日00:02",clock), "today $label")
    }
    verify(!image("付款成功\n¥4.00\n付款时间：2020-08-12 02:21").historical,"手动选图保留旧交易")
    for (field in listOf("交易金额","支付金额","实付款金额","实付金额","本次支付金额","支付合计")) {
        for (fmt in listOf("¥2, 508.09","2 508.09元","2\u202f508.09元","CNY 2508.09","￥２５０８．０９",
                "人民币 2508.09","2508.09 RMB","￥2,508.\n09","2508.09 人民币")) {
            pay("支付成功\n$field：$fmt\n商户名称：肯德基\n优惠¥1.02",2508.09,"餐饮")
        }
        for (bad in listOf("¥2 5.08","¥28.2?","¥8O.01","¥8.0O","¥8.0*","¥8.0□","¥28.08港元",
                "CNY 8.08USD","¥8.08/期","¥8.08～10元","¥8.08%","8-10元","¥9.90左右","99.999元"))
            skip("支付成功\n$field：$bad")
    }
    for (label in listOf("商户名称","商家名称","收款方","门店名称")) {
        pay("支付成功，$label：麦当劳，实付金额：¥11.91，优惠金额：¥1.60",11.91,"餐饮")
    }
    pay("收款成功\n收款金额 15.02元\n实收金额 14.92元\n手续费0.10元",14.92,"转账",1)
    pay("交易已完成\n本次实付：20.25元\n商品说明：高铁票",20.25,"交通")
    skip("交易已完成\n¥29.90")
    pay("支付状态：成功\n实付¥8.88\n商品名称：咖啡杯",8.88,"购物")
    pay("付款成功\n实付金额：¥9.80\n商户名称：瑞幸咖啡\n付款备注：退款成功后返回",9.80,"餐饮")
    pay("充值成功\n充值类型：手机话费\n实际扣款金额：¥48.06\n充值号码：18*****9988",48.06,"通讯")
    for (s in listOf("充值成功\n实付10元", "充值成功\n商品名称：话费充值\n10元",
        "充值成功\n商品名称：充值到零钱\n实付10元","余额充值成功\n¥10",
        "支付成功\n组合支付\n余额支付：¥2.08\n银行卡支付：¥8.00",
        "支付成功\n商品金额：¥30\n信用卡支付：¥10\n零钱支付：¥20",
        "支付成功\n可开票金额：170元\n赠送20元","扣款成功\n每期应还：¥9.80/期",
        "退款到账\n历史退款金额：10元", "退款成功\n上次退款金额¥3.10\n原付款金额¥32.18",
        "退款已退至买方银行卡\n退款金额 33元","退款成功\n退款金额¥12.00\n退款审核中",
        "付款成功\n实付¥23\n付款由家人代为支付", "工资到账\n交易被拒绝\n+¥52",
        "付款完成\n单日限额¥600", "转账成功\n收款方：本人名下另一张银行卡\n¥1.50")) skip(s)
    pay("支付成功\n组合支付\n账户余额支付：¥11.00\n银行卡支付：¥20.00\n合计实付：¥31.00\n商户名称：罗森便利店",31.0,"购物")
    pay("退款到账\n原支付金额 ¥121.09\n历史退款金额：¥8.01\n本次退款金额：¥28.10",28.1,"退款",1)
    for (field in listOf("收款人姓名","门店信息","店铺信息","商家备注","附言","付款附言","转账备注","商品名称","商品描述")) {
        skip("$field：付款成功\n¥5.10")
        skip("$field：退款成功，退款金额¥59.80")
        skip("支付成功\n$field：实付金额¥9.18")
    }
    for (s in listOf("收款播报设置","收款成功语音播报","支付成功后才激活","付款成功通知开关","语音示例\n收款到账",
        "播放收款成功提示音","请截图支付成功页面","以下为转发消息\n付款成功","上次扣款成功",
        "授权支付成功","预约转账成功","预计今天退款到账","当支付成功时","订单已提交","如何查询付款成功")) skip("$s\n¥9.99")
    val valid = "支付成功\n¥43.01\n收款方：星巴克"
    for (key in listOf("当前状态","支付结果","付款状态","交易状态","扣款结果","订单状态","转账状态","收款状态","退款状态")) {
        for (status in listOf("处理中","正在处理中","银行确认中","待确认","待审核","受理中","已关闭","失败","已作废","已冲正")) {
            val blocked = "$key\n$status"
            skip("$valid\n$key：$status")
            skip("$valid\n$blocked")
            verify(pair(valid,blocked)==null && pair(blocked,valid)==null, "状态反证 $blocked")
        }
    }
    for (label in listOf("开票状态","配送状态","发货状态","积分状态","商家备注")) {
        pay("$valid\n$label：处理中",43.01,"餐饮")
    }
    for (bad in listOf("订单已撤销","交易已被取消","未扣款","支付失败","交易关闭","已作废","付款确认中","已冲正","扣款不成功")) {
        val other = "$bad\n¥43.01"
        verify(pair(valid,other)==null && pair(other,valid)==null,"撤销状态必须优先 $bad")
        skip("$valid\n$bad")
    }
    for (s in listOf("已橄销","已撒销","已撤銷","已撤销","撤销")) {
        val canceled = "$valid\n当前状态\n$s"
        verify(image(canceled).payment==null && pair(valid,canceled)==null && pair(canceled,valid)==null,"OCR 撤销 $s")
    }
    verify(pair(valid,"支付成\n商户名称：星巴克")?.amount == 43.01,"补读缺失状态")
    verify(pair(valid,"支付成功\n¥4.01")==null,"金额冲突")
    verify(pair(valid,"收款成功\n+¥43.01")==null,"方向冲突")
    for (text in listOf("¥43.07", "43.07", "支付成\n¥43.07", "实付金额\n43.07元", "付款金额：0元",
        "¥0.00", "实付金额：0.00元", "+¥43.01", "¥43.01\n¥43.07","¥43.07\n已优惠\n¥1.00")) {
        verify(pair(valid,text)==null && pair(text,valid)==null,"两次读数均须排查冲突 $text")
    }
    for (text in listOf("¥43.01","43.01","支付成\n¥43.01","¥43.01\n已优惠\n¥1.00","¥43.01\n已优惠\n1.00")) {
        verify(pair(valid,text)?.amount==43.01 && pair(text,valid)?.amount==43.01,"可相互核对 $text")
    }
    val refund = "退款已到账\n+¥43.01"
    val fragment = "退款金额\n43.01元"
    verify(image(fragment).payment==null && pair(refund,fragment)?.category=="退款" &&
        pair(fragment,refund)?.category=="退款","部分字段与确认退款互证")
    for (s in listOf("退款金额\n43.02元","退款金额\n-¥43.01","退款申请\n退款金额\n43.01元", fragment+"\n未到账")) {
        verify(pair(refund,s)==null && pair(s,refund)==null, "不能放过冲突或失败退款 $s")
    }
    for (label in listOf("已优裹","已优裏","已忧惠","已优恵","已优衷","已优惠")) {
        verify(image("支付成功\n¥33.03\n商戶各称\n麦当劳\n$label\n¥5.90").payment?.amount==33.03,label)
        verify(image("支付成功\n$label\n¥5.90").payment==null,"仅有优惠 $label")
    }
    for (label in listOf("实付金额","实付金額","实付金颜","实付全額")) {
        val text = "充值成功\n¥49.02\n|商品说明\n手机话費充值\n$label\n49.02元"
        verify(image(text).payment?.category=="通讯",label)
        verify(image("支付成功\n$label\n0.00元\n优惠 ¥16").payment==null, "实付为零 $label")
    }
    for ((bad, exact) in listOf("交易戌功" to "交易成功", "支付先成" to "支付完成", "扣費咸功" to "扣费成功",
        "并单成功" to "拼单成功","收歡成功" to "收款成功","交易成戌功" to "交易成功","退款戌功" to "退款成功")) {
        val raw = "\n$bad\n¥13.60\n商户名称：星巴克"
        verify(ReceiptHeading.verified(raw,bad,exact) == raw.replace(bad,exact), "局部确认 $bad")
        for (denied in listOf(null, "", bad, "付款失败", exact + "\n交易关闭",exact+"后再领取")) {
            verify(ReceiptHeading.verified(raw,bad,denied)==raw, "不能凭误字确认 $bad / $denied")
        }
        verify(ReceiptHeading.verified(raw + "\n" +bad,bad,exact)==raw+"\n"+bad, "多行冲突 $bad")
    }
    verify(image("支付戌功\n¥13.60\n商户名称：星巴克").payment==null, "没有重读证据不推断状态")
    verify(image("扣費成功\n¥33.00\n|收款商户\n益丰大药房").payment?.category=="医疗","繁简混合")
    verify(image("付款成功\n¥21.56\n门店各称\n星巴克").payment?.merchant=="星巴克","门店名称字形")
    for (token in listOf("余額充值","余额額充值","餘額提现","余額转出")) {
        verify(image("支付成功\n¥100.00\n商品说明\n"+token).payment==null,"账户划转 $token")
    }
    verify(image("交易成功\n¥12.60\n当前状态\n交易末完成").payment==null,"未完成的形近字")
    for (symbol in listOf("半","来","\\","丫","丰")) {
        val noise = "收款成功\n+"+symbol+"26.10\n收款全额\n27.10元"
        val lost = "收款成功\n收款金额：27.10元"
        verify(image(noise).payment==null && pair(noise,lost)==null && pair(lost,noise)==null,"受损符号不能掩盖冲突 $symbol")
        verify(image("收款成功\n+"+symbol+"26.10\n实收全额\n26.10元").payment?.amount==26.1, "受损符号的独立核对 $symbol")
    }
    verify(image("充值成功\nY49.01\n商品说明\n手机话费充值\n实付金额\n|49.01元").payment?.amount==49.01, "竖线噪点")
    verify(image("收款成功\n+¥10.80\n实收金额\n10.80テ").payment?.amount==10.80,"元字噪点")
    val suspect = "退款已到账\n+435.50\n实际退款金额\n35.50元"
    verify(image(suspect).payment==null,"缺乏货币符号证明时不改数字")
    for (proof in listOf(null, "35.50", "435.50", "¥435.50", "¥35.50\n¥435.50","-¥35.50")) {
        verify(ReceiptAmounts.verified(suspect,"+435.50",null,proof)==suspect,"不能用 $proof 改金额")
    }
    val partial = "退款已到账\n+423.70\n实际退款金額\n23.70元\n原订单金颜\n¥231.50"
    verify(ReceiptAmounts.candidate("+423.70",partial,null),"多金额退款的识别候选")
    verify(image(ReceiptAmounts.verified(partial,"+423.70",null,"+¥23.70"))?.payment?.amount==23.70,
        "确认退款只能取本次退款")
    val fixed = ReceiptAmounts.verified(suspect,"+435.50",null,"+¥35.50")
    verify(image(fixed).payment?.amount==35.5,"局部重读和独立字段都印证修复值")
    verify(!ReceiptAmounts.candidate("+435.50","收款成功\n+435.50\n已优惠\n35.50元",null),"优惠不证明实付")
    verify(!ReceiptAmounts.candidate("435.50","支付成功\n435.50",null),"没有独立核对字段")
    verify(!ReceiptAmounts.candidate("¥435.50",suspect,null),"不能改写已有符号的金额")
    verify(!ReceiptAmounts.candidate("135.50",suspect,null),"不尝试截掉任意首位")
    verify(image("付款成功\n¥8.00\n商品各称\n牛肉内面").payment?.category=="餐饮","商品 OCR 叠字")
    for (glyph in listOf("V","y","\\")) {
        val partialLine = "支付成功\n"+glyph+"43.01\n已优惠\nY1.00"
        verify(image(partialLine).payment==null, "不能靠单个字母补币种 $glyph")
        verify(pair(valid,partialLine)?.amount==43.01 && pair(partialLine,valid)?.amount==43.01,
            "另一遍金额明确同额且无冲突 $glyph")
        verify(pair(valid,partialLine.replace("43.01","43.02"))==null, "符号不清仍核对分值 $glyph")
        verify(pair(valid,partialLine+"\n已撤销")==null, "金额一致仍须核对状态 $glyph")
    }
    val priced = image("付款成功\n¥81.64\n商品说明：电影票")
    val unclear = image("付款成功\n481.64\n商品说明：电影票")
    verify(ReceiptAmounts.recheck(unclear,priced)=="481.64","符号前缀可疑")
    verify(ReceiptAmounts.recheck(priced,unclear)==null,"不能反向改写带有符号的值")
    verify(ReceiptAmounts.checkedAgain(shot,unclear,priced,image("付款成功\n¥81.64")).payment?.amount==81.64,
        "另一遍和补读都明确带币种才恢复")
    for (bad in listOf("付款成功\n81.64","付款成功\n¥481.64","收款成功\n+¥81.64",
        "已撤销\n付款成功\n¥81.64","付款失败\n¥81.64","付款成功\n实付金额：81.64元")) {
        verify(ReceiptAmounts.checkedAgain(shot,unclear,priced,image(bad))==unclear, "不能靠 $bad 改数")
    }
    for (bad in listOf("¥481.64","181.64","81.65","81.64")) {
        verify(ReceiptAmounts.recheck(image("付款成功\n"+bad),priced)==null, "不能改写 $bad")
    }
    for (s in listOf("商戶名称:酒滴出行","商户名祢:滴酒出行","收款商户：滴演出行")) {
        verify(image("付款成功\n¥32.05\n"+s).payment?.merchant=="滴滴出行","同行商家 $s")
    }
    for (s in listOf("考试报名费","孝试报名费","考试根名費","考试报振名费","考试振名費")) {
        verify(image("付款成功\n¥32.05\n商品说明："+s).payment?.category=="教育","报名费 $s")
    }
    verify(image("转账成功\n¥93.89\n转账说明\n房祖").payment?.category=="居住","明确转账用途的字形校正")
    verify(image("转账成功\n¥93.89\n收款人\n房祖").payment?.category=="转账","不从姓名猜用途")
    verify(PaymentParser.parseScreen(wx,"转账成功\n¥93.89\n转账说明\n房祖")?.category=="转账","真实节点保持原文")
    val noHint = "付款成功\n¥21.50\n收款商户：肯穗基"
    val brand = "¥21.50\n收款商户：肯德基\n已优惠：¥2.50"
    verify(pair(noHint,brand)?.merchant=="肯德基","仅让明确读到的同额商户补齐误字")
    verify(image(noHint).payment?.merchant!="肯德基","缺乏独立信息不强改商户")
    verify(pair(noHint,brand.replace("21.50","24.50"))==null,"商户纠错仍须核对金额")
    for ((bad, good) in listOf("转账己到账" to "转账已到账", "付散成功" to "付款成功",
        "退款成戌功" to "退款成功","退散成戌功" to "退款成功","付款歉成功" to "付款成功")) {
        verify(ReceiptHeading.verified(bad,bad,good)==good && ReceiptHeading.verified(bad,bad,bad)==bad, "标题复验 $bad")
    }
    val received = "收款到账通知，收款金额：¥29.99，手续费：0.06元，实收金额：29.93元"
    fun notice(body: String) = PaymentNotice.parseAt(wx,"微信收款助手",body,clock)
    verify(notice(received)?.amount == 29.93,"实收")
    for (bad in listOf(received.replace("0.06","0.05"),received.replace("29.93","29.99"),
        received.replace("29.99","29.90"),received.replace("手续费：0.06元，",""),
        received.replace("实收金额","收款金额"),received+"，另收款1元",
        "付款成功，付款金额：30元，本次交易已原路退回")) verify(notice(bad)==null,bad)
    check(errors.isEmpty()) { "Receipt audit: "+errors.size+"/"+count+" failed\n"+errors.take(15).joinToString("\n") }
    println("Receipt audit: $count checks passed")
}
