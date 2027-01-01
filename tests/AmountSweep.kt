import com.simplebook.parser.PaymentParser
import java.io.File
import java.math.BigDecimal
import java.util.Random

/**
 * 金额变形测试。以“分”为单位选取边界和固定种子的随机值，逐个改变排版与金额语义。
 * 同一个金额的各种写法相关性很高，统计时必须同手工编写的回执分开。
 */
fun main(args: Array<String>) {
    val random = Random(20270101L)
    val amounts = linkedSetOf(1, 2, 9, 10, 11, 20, 50, 99, 100, 101, 105, 110, 199, 200, 999,
        1000, 1099, 1200, 1999, 2001, 9999, 10000, 10001, 10109, 12345, 45670, 99999, 100000, 100001,
        102480, 999999, 1000000, 1000001, 9999999, 10000000, 10000001, 12345678, 99999998, 99999999)
    while (amounts.size < 160) amounts.add(1 + random.nextInt(if (amounts.size % 2 == 0) 99999999 else 100000))
    val channels = PaymentParser.sources.keys.sorted()
    val counts = linkedMapOf<String,Int>()
    val ids = HashSet<Pair<String,String>>()
    val file = File(args[0])
    file.parentFile?.mkdirs()
    file.bufferedWriter().use { out ->
        out.appendLine("id\tchannel\tfamily\tsource\texpectedMoney\texpectedType\texpectedCategory\texpectedShop\tresult\tactualMoney\tactualType\tactualCategory\tactualShop\tshopMatch\textra\tinput")
        var id = 0
        amounts.forEachIndexed { i,cents ->
            val amount = BigDecimal.valueOf(cents.toLong(), 2)
            val value = amount.toPlainString()
            val major = value.substringBefore('.')
            val minor = value.substringAfter('.')
            val grouped = if (major.length <= 3) value else major.dropLast(3) + "," + major.takeLast(3) + "." + minor
            val broad = value.map { if (it == '.') '．' else '０' + (it - '0') }.joinToString("")
            val other = if (value == "11.28") "1.12" else "11.28"
            val pkg = channels[i % channels.size]
            fun test(name: String, payload: String, good: Boolean, status: String = "支付成功") {
                val raw = status + "\n" + payload + "\n商户名称：星巴克"
                check(ids.add(pkg to raw)) { "Duplicate " + raw }
                val answer = runCatching { PaymentParser.parseScreen(pkg, raw) }
                val x = answer.getOrNull()
                val verdict = when {
                    answer.isFailure -> "exception"
                    !good -> if (x == null) "skip" else "falsePositive"
                    x == null -> "missing"
                    x.amount != amount.toDouble() -> "amount"
                    x.type != 0 -> "direction"
                    x.category != "餐饮" -> "category"
                    else -> "correct"
                }
                counts[verdict] = (counts[verdict] ?: 0) + 1
                val label = "S" + (++id).toString().padStart(4,'0')
                out.appendLine(listOf(label,"screen",name,pkg,if (good) value else "",if (good) 0 else "",
                    if (good) "餐饮" else "",if (good) "星巴克" else "",verdict,x?.amount,x?.type,x?.category,
                    x?.merchant,if (!good) "" else if (x?.merchant == "星巴克") "yes" else "no","",raw.replace('\n','↵'))
                    .joinToString("\t") { it?.toString().orEmpty() })
            }
            test("整数与小数","¥$value",true)
            test("全角数字","实付金额：￥$broad",true)
            test("千分位","支付金额：¥$grouped",true)
            test("千分位空格","交易金额："+grouped.replace(',',' ')+"元",true)
            test("千分位逗号","实付金额\n¥"+grouped.replace(",",", "),true)
            test("元与分换行","¥"+major+".\n"+minor,true)
            test("小数点分离","实付（元）\n"+major+" . "+minor,true)
            test("支付负号","-￥$value",true)
            test("人民币前置","人民币 $value 元",true)
            test("人民币后置","付款金额："+value+"人民币",true)
            test("币种前置","支付金额：CNY $grouped",true)
            test("币种后置","实付款金额："+grouped+" RMB",true)
            test("优惠与余额","已省 ¥"+other+"\n本次实付：¥"+value+"\n余额 ¥"+other,true)
            test("订单原价","订单金额：¥"+amount.add(BigDecimal(other))+"\n优惠金额：¥"+other+"\n实际支付金额："+value+"元",true)
            test("订单号","交易单号：2027010100"+cents.toString().padStart(8,'0')+"\n¥"+value,true)
            test("带单位单行","收款方：星巴克\n付款金额(元)：$value",true,"付款已成功")
            test("残缺数字","¥"+major+"."+minor[0]+"?",false)
            test("遮挡金额","实付金额：¥"+major+"."+minor[0]+"*",false)
            test("形似数字","¥"+major+"O."+minor,false)
            test("分位残缺","实付 ¥"+major+"."+minor[0]+"O",false)
            test("拼接金额","付款金额：¥"+value+"."+minor,false)
            test("混合币种","交易金额：￥"+value+"JPY",false)
            test("外国货币","实付：HKD "+value+" 元",false)
            test("待扣款","本次扣款：¥"+value,false,"即将扣款")
            test("状态冲突","实付 ¥"+value+"\n当前状态：已撤销",false)
            test("两个实付","实付金额：¥"+value+"\n实付金额：¥"+other,false)
            test("价格区间","¥"+value+"～"+amount.add(BigDecimal.ONE)+"元",false)
            test("分期标价","¥"+value+"/期",false)
            test("限额","单日支付限额 ¥"+value,false)
            test("开票","可开票金额："+value+"元",false)
            test("退款申请","退款金额：¥"+value,false,"已提交退款申请")
            test("消费券","优惠券面额：¥"+value,false)
        }
    }
    println("sweep " + ids.size + " " + counts)
    check(ids.size == 5120 && "exception" !in counts)
}
