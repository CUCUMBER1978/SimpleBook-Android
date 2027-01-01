import com.simplebook.parser.PaymentReading
import java.io.File

/**
 * 同一张图的两次 OCR 读数。保持一侧证据完整，另一侧丢标题、丢符号、读错单个数字或保留反证。
 * 两次读取次序分别计数，单独报告，不当作独立图片或手工业务案例。
 */
fun main(args: Array<String>) {
    data class Ticket(val pkg: String, val title: String, val amount: String, val mismatch: String,
                      val kind: String, val category: String, val income: Boolean = false,
                      val detail: String = "", val name: String = "")
    val wallet = "com.tencent.mm"
    val ali = "com.eg.android.AlipayGphone"
    val tickets = listOf(
        Ticket(wallet,"支付成功","58.39","58.89","实付金额","餐饮",detail = "\n商户名称：麦当劳",name="麦当劳"),
        Ticket(ali,"付款成功","179.04","79.04","付款金额","购物",detail = "\n商品名称：运动鞋"),
        Ticket("screenshot","交易成功","10.35","10.36","交易金额","交通",detail = "\n商品说明：地铁乘车码"),
        Ticket(wallet,"收款成功","812.90","812.09","收款金额","转账",true),
        Ticket(ali,"退款成功","25.33","125.33","退款金额","退款",true),
        Ticket("screenshot","工资到账","8934.04","8934.40","到账金额","工资",true)
    )
    val counts = linkedMapOf<String,Int>()
    val ids = hashSetOf<List<String>>()
    File(args[0]).bufferedWriter().use { out ->
        out.appendLine("id\tchannel\tfamily\tsource\texpectedMoney\texpectedType\texpectedCategory\texpectedShop\tresult\tactualMoney\tactualType\tactualCategory\tactualShop\tshopMatch\textra\tinput")
        for (t in tickets) {
            val value = t.amount
            val signed = if (t.income) "+¥" else "¥"
            val main = signed + value
            val good = t.title + "\n" + main + t.detail
            val mismatch = t.mismatch
            val direction = if (t.income) 1 else 0
            fun pair(group: String, partial: String, allowed: Boolean) {
                for ((a,b) in listOf(good to partial, partial to good)) {
                    check(ids.add(listOf(t.pkg, a,b))) { "Repeated pair " + group }
                    val read = runCatching {
                        PaymentReading.imageResult(t.pkg,PaymentReading.read(t.pkg,a),PaymentReading.read(t.pkg,b))?.payment
                    }
                    val p = read.getOrNull()
                    val verdict = when {
                        read.isFailure -> "exception"
                        !allowed -> if (p == null) "skip" else "falsePositive"
                        p == null -> "missing"
                        p.amount != value.toDouble() -> "amount"
                        p.type != direction -> "direction"
                        p.category != t.category -> "category"
                        else -> "correct"
                    }
                    counts[verdict] = (counts[verdict] ?: 0) + 1
                    val name = if (allowed) t.name else ""
                    val matched = if (name.isEmpty()) "" else if (p?.merchant == name) "yes" else "no"
                    val row = listOf("B"+ids.size.toString().padStart(3,'0'),"paired",group,t.pkg,
                        if (allowed) value else "",if (allowed) direction else "",if (allowed) t.category else "",
                        name,verdict,p?.amount,p?.type,p?.category,p?.merchant,matched,b,a)
                    out.appendLine(row.joinToString("\t") { it?.toString().orEmpty().replace('\n','↵') })
                }
            }
            pair("无标题同额",main,true)
            pair("标题受损同额",t.title.dropLast(1)+"\n"+main,true)
            pair("缺失金额",t.title+"\n支付方式\n储蓄卡",true)
            pair("同额附加字段",t.kind+"："+value+"元",true)
            pair("金额与优惠",main+"\n已优惠 ¥2.55",true)
            pair("缺少货币单位",value,true)
            pair("仅剩一般信息","交易详情\n支付方式\n储蓄卡",true)
            pair("千分位或全角", "￥"+value.map { if (it=='.') '．' else '０' + (it-'0') }.joinToString(""), true)
            pair("缺少标题金额不一致",signed+mismatch,false)
            pair("标题受损金额不一致",t.title.dropLast(1)+"\n"+signed+mismatch,false)
            pair("仅剩实际字段冲突",t.kind+"："+mismatch+"元",false)
            pair("仅剩无单位冲突",mismatch,false)
            pair("确认状态金额冲突",t.title+"\n"+signed+mismatch,false)
            pair("金额为零",t.kind+"：0.00元",false)
            pair("反向金额",(if (t.income) "-¥" else "+¥")+value,false)
            pair("未收付款",(if (t.income) "尚未到账" else "尚未付款")+"\n"+main,false)
            pair("撤销留在局部","当前状态：交易已撤销\n"+main,false)
            pair("交易未完成","交易状态\n交易未完成\n"+main,false)
            pair("金额冲突含优惠",signed+mismatch+"\n已优惠 ¥2.55",false)
            pair("识别出两笔主金额",main+"\n"+signed+mismatch,false)
        }
    }
    println("pairs " + ids.size + " " + counts)
    check(ids.size == 240 && "exception" !in counts)
}
