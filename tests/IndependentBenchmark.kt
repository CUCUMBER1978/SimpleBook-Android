import com.simplebook.parser.PaymentInfo
import com.simplebook.parser.PaymentNotice
import com.simplebook.parser.PaymentParser
import com.simplebook.parser.PaymentReading
import java.io.File
import java.util.Calendar
import java.util.GregorianCalendar

/**
 * 额外的端到端语义检查，全部是自造的纯文本。
 * 用于独立复验实时页面、通知和图片读数合并逻辑。这里不运行图像 OCR。
 * 每条输入只计一次。金额、方向、分类须全对，商家逐字命中另计。
 * 交易时间基准使用本地 2027 年 3 月 1 日 00 时 01 分 40 秒。
 * 传入一个文件名即可保存 UTF-8 TSV。不带参数输出到标准输出。
 */
private const val WECHAT = "com.tencent.mm"
private const val ALIPAY = "com.eg.android.AlipayGphone"
private const val UNION = "com.unionpay"
private const val TAO = "com.taobao.taobao"
private const val JD = "com.jingdong.app.mall"
private const val BANK = "cmb.pb"
private const val PIC = "screenshot"

private data class Target(val money: Double, val direction: Int, val category: String, val shop: String = "")
private fun debit(m: Double, c: String, shop: String = "") = Target(m, 0, c, shop)
private fun credit(m: Double, c: String) = Target(m, 1, c)

private data class ReceiptCase(val family: String, val source: String, val text: String, val target: Target?,
                               val channel: String = "screen", val extra: String = "") {
    fun read(now: Long): PaymentInfo? = when (channel) {
        "screen" -> if (PaymentParser.isHistoricalResult(text, now)) null
                    else PaymentParser.parseScreen(source, text)
        "notice" -> PaymentNotice.parseAt(source, extra, text, now)
        "pictureText", "paired" -> PaymentReading.imageResult(source, PaymentReading.read(source, text),
            extra.takeIf { it.isNotBlank() }?.let { PaymentReading.read(source, it) })?.payment
        else -> error(channel)
    }
}

private fun corpus() = buildList<ReceiptCase> {
    var group = ""
    fun page(s: String, want: Target? = null, pkg: String = WECHAT) {
        add(ReceiptCase(group, pkg, s, want))
    }
    fun notice(pkg: String, title: String, s: String, want: Target? = null) {
        add(ReceiptCase(group, pkg, s, want, "notice", title))
    }
    fun ocr(s: String, again: String = "", want: Target? = null) {
        add(ReceiptCase(group, PIC, s, want, if (again.isEmpty()) "pictureText" else "paired", again))
    }

    // 正例中含配送费、支付工具、商家小票、拆分标签和付款渠道，不能直接取最大或最小金额。
    group = "同屏多金额"
    page("支付成功\n商户名称：老乡鸡\n商品金额 ¥41.00\n配送费 ¥3.00\n餐盒费 ¥0.80\n实付金额 ¥34.80\n商家优惠 ¥10.00",
        debit(34.80,"餐饮","老乡鸡"), ALIPAY)
    page("订单支付成功\n电子发票\n可开票金额：￥103.50\n实际付款金额：103.50元\n交易商家：永辉超市",
        debit(103.50,"购物"), JD)
    page("支付成功\n应付：69元\n平台优惠 5.25 元\n实付金额（元）\n63.75\n购买商品：高铁票\n支付工具：信用卡",
        debit(63.75,"交通"), UNION)
    page("付款成功\n￥13.87\n商户名称：好利来\n会员积分：256\n赠送积分：13\n完成",
        debit(13.87,"餐饮","好利来"))
    page("支付成功\n优惠前金额：¥115.30\n组合支付\n账户余额支付：¥36.60\n储蓄卡支付：¥78.70\n实付合计：¥115.30\n商品说明：物业费",
        debit(115.30,"居住"), ALIPAY)
    page("联名会员\n支付成功\n实付金额：¥25.90\n商品名称：电影票\n下次续费价格 ¥30.00/月",
        debit(25.90,"娱乐"), TAO)
    page("付款完成\n￥66.21\n商家名称：苏宁易购\n原价￥71.21\n首次下单减免5元\n返回商家",
        debit(66.21,"购物","苏宁易购"), ALIPAY)
    page("支付成功\n商品信息\n100元手机话费充值\n实际扣款金额 98.62元\n商户名称：中国电信",
        debit(98.62,"通讯"))
    page("支付成功\n商品总额￥26.50\n平台补贴￥6.50\n需开发票的金额￥26.50", pkg = JD)
    page("支付成功\n信用卡可用余额：￥135.20\n花呗剩余还款额度：￥509.90", pkg = ALIPAY)
    page("支付成功\n应付总额：¥42.00\n实付金额：***\n人民币优惠 8元")
    page("支付成功\n商品金额：¥11.50\n银行卡支付：¥1.50\n余额支付：¥10.00")

    group = "混排与分隔符"
    page("微信支付凭证\n付款成功；交易金额：¥47.19；交易类型：商户消费；商户名称：喜茶；交易单号：2027022800000102897",
        debit(47.19,"餐饮","喜茶"))
    page("交易详情\n支付结果\n支付成功\n商家名称\n耐心大药房\n扣款金额（人民币）：￥108.57\n交易时间\n2027-03-01 00:00:09",
        debit(108.57,"医疗","耐心大药房"), UNION)
    page("支付成功\t实付金额 ¥18.70\t商户名称：泸溪河\t支付方式：微信零钱", debit(18.70,"餐饮","泸溪河"))
    page("交易详情\n-￥5.80\n地铁乘车\n当前状态　支付成功\n付款方式　银行卡（6028）",
        debit(5.80,"交通"))
    page("付款完成\n商家名称：屈臣氏\n实付金额：￥\u200b８９．９５\n确定",debit(89.95,"购物","屈臣氏"), ALIPAY)
    page("支付成功\n付款金额：¥3,772.39元\n商户名称：新华书店\n订单总额：4,080.00元\n优惠：307.61元",
        debit(3772.39,"教育","新华书店"))
    page("当前状态：支付成功\n交易金额（元）\n-36.30\n交易对方：巴比馒头\n支付渠道：银联",
        debit(36.30,"餐饮"), UNION)
    page("付款成功\n交易金额 ¥0.04\n商户名称：便利蜂\n活动优惠 ¥8.00\n交易序号 061882161",
        debit(0.04,"购物","便利蜂"), ALIPAY)
    page("付款完成　¥39.01　已优惠：¥8.25\n收款方：大润发", debit(39.01,"购物","大润发"), ALIPAY)
    page("支付成功\n交易金额：￥87.20\n支付方式：微信支付\n交易时间：03月01日 00:01:20\n商户简称：呷哺呷哺",
        debit(87.20,"餐饮","呷哺呷哺"))
    page("付款完成\n实际支付：¥210.52\n商户名称：物美超市\n账户尾号：０９０１\n支付时间：03/01 00:01",
        debit(210.52,"购物","物美超市"), UNION)
    page("电子回单\n支付成功\n 交易金额 \n ￥ 601.33 \n 商户名称 \n 国家电网 \n 备注 \n 二月电费 ",
        debit(601.33,"居住","国家电网"))

    // 无独立币种确认时绝不把原币、汇率、等值换算、券面值、估算区间当作人民币成交额。
    group = "币种与残缺数字"
    page("海外消费\n付款成功\n原币金额：JPY 7838\n交易金额：¥7838\n汇率详见结算账单", pkg = UNION)
    page("境外付款成功\n支付金额：¥18.88 日圆\n交易商户：便利店", pkg = ALIPAY)
    page("支付成功\n商户名称：免税商店\n结算金额：MOP￥183.87")
    page("支付成功\n交易金额：人民币¥84.0?\n商品：图书")
    page("付款完成\n实付：￥302.6*\n消费类型：超市")
    page("支付成功\n-¥4０口.00\n支付方式：储蓄卡")
    page("收款成功\n收款金额：¥7,8O6.10\n到账方式：零钱")
    page("付款成功\n支付金额：币值隐藏\n约合人民币：12.06元")
    page("交易成功\n支付金额：¥82.75―¥94.60\n预计结算范围")
    page("支付成功\n优惠券价值：¥1.99\n分享订单")
    page("扣款成功\n每期费用：￥126.00/期\n扣款金额已隐藏")
    page("支付成功\n人民币金额 ¥12.33‰\n手续费率")

    // 合理的当前交易必须允许旧下单信息。实时窗口与手动导入相同历史描述应产生不同结果。
    group = "跨月与时间语义"
    val dated = "付款成功\n￥253.87\n商品说明：体检费\n付款时间：2027-02-28 23:58:"
    page(dated+"39")
    page(dated+"40",debit(253.87,"医疗"))
    ocr(dated+"39",want=debit(253.87,"医疗"))
    page("转账已到账\n+￥850.91\n到账时间：昨日 19:15")
    page("支付成功\n付款金额：7.04元\n支付时间：2027年2月28日 22时35分", pkg = ALIPAY)
    page("支付成功\n付款金额￥79.32\n下单时间：2027-01-17 20:00\n支付时间：2027/03/01 00:00:56\n商家：海底捞",
        debit(79.32,"餐饮","海底捞"), ALIPAY)
    page("退款成功\n退款金额：¥5.00\n原付款时间：2027年2月12日 09:11:12\n退款完成时间：2027年3月1日 00:01:01",
        credit(5.00,"退款"))
    page("支付成功\n实付：119.80元\n交易时间\n2027.02.28\n23:57:59", pkg = UNION)
    page("支付成功\n支付时间：2月28日 23:59\n实付金额：¥218.99\n商品说明：燃气费",debit(218.99,"居住"))
    page("支付成功\n付款日期：02/01\n交易金额：¥99.20\n支付方式：信用卡", pkg = UNION)
    page("交易详情\n商户：麦当劳\n交易成功\n实际付款：¥50.99\n交易时间：2027-02-28 23：57：10\n开票时间：2027-03-01 00:00:56",pkg=ALIPAY)
    page("支付成功\n支付金额：¥41.39\n下单日期：2026-12-01\n商品详情：课程学费",debit(41.39,"教育"))


    group = "原交易与本次退款"
    page("退款入账成功\n本次退款金额：¥21.60\n商品实付金额：¥35.60\n历史退款金额：¥14.00\n交易对方：好利来",
        credit(21.60,"退款"), ALIPAY)
    page("退款成功\n原路退款\n商品总价￥280.00\n退款金额￥73.20\n其中现金退款￥70.20\n退回代金券￥3.00",
        credit(70.2,"退款"),TAO)
    page("已收到商家退款\n退款金额：+¥17.30\n退款单号：20270228182466005555\n原交易单号：20270228005138885444",
        credit(17.30,"退款"))
    page("快递费退还\n退费成功\n到账金额：¥6.50\n原支付金额：¥11.50\n退回至余额",credit(6.50,"退款"),ALIPAY)
    page("退款完成\n到账方式：原银行卡\n退款金额（元）\n18.73\n商家原价49元",credit(18.73,"退款"))
    page("退款成功\n原支付金额：￥64.50\n退款总额：￥12.00\n实退现金：11.00元\n退回积分：100",
        credit(11.00,"退款"),JD)
    page("退货退款成功\n退款编号：234123009871234\n原支付金额：¥80.00\n上次退款金额：¥10.00")
    page("退款成功\n本次退款金额：¥17.35\n实际退款金额：¥0.00\n退回优惠券：¥17.35",pkg=TAO)
    page("退款成功\n本次退款金额：¥17.35\n实际退款金额：¥18.35",pkg=TAO)
    page("退款成功\n退款已退至买家的原支付账户\n退款金额：¥170.00")
    page("退款成功\n商家已退款给消费者\n退回金额：¥81.67",pkg=ALIPAY)
    page("原订单：支付成功\n退款申请受理成功\n原支付金额：¥8.50\n等待银行处理",pkg=JD)

    group = "资金角色与收支冲突"
    page("交易成功\n交易方向：收入\n收款金额￥169.00\n服务费￥0.51\n实收金额￥168.49",credit(168.49,"转账"),UNION)
    page("转账详情\n收款人：小甲\n交易金额：-¥1100.25\n转账成功\n转账用途：本月房租和水电费",debit(1100.25,"居住"))
    page("收款成功\n到账金额 +￥32.41\n付款方：星巴克\n交易备注：AA 聚餐",credit(32.41,"转账"),ALIPAY)
    page("转账成功\n转账金额：¥177.66\n收款人：小乙\n转账附言：房租和奶茶",debit(177.66,"转账"))
    page("已发出红包\n金额：¥66.66\n红包个数：3个\n祝福语：一起吃火锅",debit(66.66,"人情"))
    page("薪资已入账\n+3,901.81\n收款账户：工资卡（0082）\n附言：二月工资",credit(3901.81,"工资"))
    page("转账成功\n+¥20.06\n收支方向：转出")
    page("扣款成功\n收支方向：转入\n扣款金额：-30.60元",pkg=ALIPAY)
    page("交易成功\n交易金额：￥1.60\n收支方向：支出\n交易方向：收入",pkg=UNION)
    page("收款成功\n交易金额：¥6.66\n资金方向：支出\n实付款金额：-6.66元",pkg=ALIPAY)
    page("代付完成\n支付成功\n实付：¥39.90\n实际付款人：好友代付",pkg=TAO)
    page("支付成功\n交易金额：¥184.91\n本次付款由家人代为支付",pkg=JD)

    group = "实际消费与账户划转"
    page("话费充值成功\n充值号码：136****0000\n充值面额：¥100.00\n实付：¥99.80\n运营商：中国移动",debit(99.8,"通讯"),ALIPAY)
    page("充值成功\n充值类型：手机话费\n实际扣款金额：¥49.32\n充值号码：18*****0390",debit(49.32,"通讯"))
    page("电费充值成功\n用户编号：31****860\n本次实付金额：¥237.13\n商户名称：国家电网",debit(237.13,"居住","国家电网"))
    page("扣费成功\n车牌号码：京A****\n扣费金额：¥8.09\n商品说明：停车缴费",debit(8.09,"交通"),UNION)
    page("付款成功\n收款方：校园食堂\n商品说明：饭卡充值\n实际扣款 ¥100.08\n余额支付",debit(100.08,"餐饮"))
    page("支付成功\n商户名称：中国联通\n商品说明：宽带续费\n实际支付：¥980.00\n支付方式：银行卡",debit(980.0,"通讯","中国联通"),ALIPAY)
    page("充值成功\n充值方式：银行卡\n充值金额：¥203.00\n转入账户：本人零钱")
    page("充值成功\n金额：¥28.40")
    page("银行卡转零钱\n支付成功\n转入金额：¥777.80\n本次手续费：¥0.00")
    page("银行卡余额转出至本人账户\n转账成功\n金额：￥600.80",pkg=UNION)
    page("转账成功\n转账金额：￥680.00\n收款方：本人名下另一张银行卡",pkg=ALIPAY)
    page("还款到账\n收款成功\n实收金额：￥503.25\n信用卡自动还款",pkg=ALIPAY)

    // 明确成交时备注或商品里的词不应翻转收支。缺少独立状态时不能靠自由文本证明成交。
    group = "描述字段与商户作用域"
    page("付款成功\n商户名称：罗森便利店\n付款金额：¥12.86\n支付备注：收款成功",debit(12.86,"购物","罗森便利店"))
    page("支付成功\n实付金额：￥20.33\n商家名称：大润发\n付款备注：退款成功后再来",debit(20.33,"购物","大润发"),ALIPAY)
    page("付款成功\n¥19.68\n交易对方：古茗\n付款备注：礼金\n收单机构：交通银行",debit(19.68,"餐饮"),UNION)
    page("付款完成\n商品说明：音箱\n实付金额：￥118.00\n商户名称：小米商城\n付款备注：打开语音播报",debit(118.00,"购物","小米商城"))
    page("支付成功\n￥4.41\n商户名称：京港地铁\n推荐商品\n肯德基优惠套餐 ¥15.99",debit(4.41,"交通","京港地铁"),ALIPAY)
    page("订单详情\n商品标题：语音播报器付款成功\n商品价格：¥67.50",pkg=JD)
    page("订单备注：麻烦收到后点收款成功\n商品价格：¥39.20",pkg=TAO)
    page("商户全称\n支付成功服务中心\n¥15.80")
    page("收款人姓名：支付成功\n转账金额：¥530.66")
    page("付款附言：交易成功\n¥2.88\n留言")
    page("商家留言：已支付\n原订单价：¥69.00\n交易金额：¥69.00",pkg=TAO)
    page("订单详情\n商家备注：退款金额12.40元，退款成功\n返回订单",pkg=JD)


    group = "银行交易通知"
    notice(BANK,"动账提醒","尾号8804的借记卡03月01日00:00消费支出人民币41.02元，商户名称：永辉超市，可用余额823.52元",
        debit(41.02,"购物","永辉超市"))
    notice("com.icbc","工银信使","您尾号1880账户02月28日23:59利息收入0.77元，余额450.88元",credit(0.77,"其他收入"))
    notice("com.chinamworld.main","账户变动通知","您尾号(6028)的储蓄卡于03月01日00时01分在美宜佳消费人民币16.89元，活期余额83.11元",
        debit(16.89,"购物","美宜佳"))
    notice(BANK,"交易提醒","您尾号9001的借记卡跨行汇入人民币130.15元，余额10,890.00元",credit(130.15,"转账"))
    notice("com.bankcomm.maidanba","信用卡交易提醒","您的信用卡（尾号0135）退货人民币208.82元，可用额度6888.70元",
        credit(208.82,"退款"))
    notice("com.chinamworld.bocmbci","账户变动提醒","尾号0028的账户于3月1日00:00代发工资入账人民币5,320.59元，余额5,320.60元",
        credit(5320.59,"工资"))
    notice(BANK,"动账通知","您的尾号1033储蓄卡收到转账200元，本人名下账户资金调拨")
    notice(BANK,"交易提醒","您尾号8008的借记卡消费10.25元，撤单成功，原交易金额已返还")
    notice("com.icbc","工银信使","您尾号3001的信用卡在境外消费¥36.18日圆，可用额度6100元")
    notice(BANK,"动账通知","您尾号2228的卡上月28日17时00分扣款人民币144.00元，交易商户：国家电网")
    notice("com.chinamworld.main","账户变动通知","您尾号3001的借记卡于2月28日23时58分10秒消费人民币26.00元，活期余额800元")
    notice(BANK,"交易提醒","您的信用卡尾号7890消费人民币26.01元，交易状态：银行未通过")

    group = "钱包弹窗与摘要"
    notice(WECHAT,"微信支付凭证","付款金额：￥5.62；收款方：幸运咖；支付方式：零钱；交易时间：2027-03-01 00:00:53",
        debit(5.62,"餐饮","幸运咖"))
    notice(ALIPAY,"支付宝","你已通过花呗向老乡鸡付款人民币28.75元，商家优惠1.25元",debit(28.75,"餐饮","老乡鸡"))
    notice(UNION,"云闪付","扣款成功，扣款金额：¥2.60，交易商户：广州地铁，交易时间：03-01 00:01",
        debit(2.60,"交通","广州地铁"))
    notice(WECHAT,"微信收款助手","收款到账通知，收款金额：¥17.25，手续费：0.05元，实收金额：17.20元",credit(17.2,"转账"))
    notice(ALIPAY,"退款到账通知","退款金额16.33元，原交易金额66.20元，退款已到账",credit(16.33,"退款"))
    notice(WECHAT,"微信支付","支付成功，实付金额：¥28.58，商家：盒马鲜生，实际状态：未完成扣款")
    notice(ALIPAY,"支付宝","支付成功，实付金额66.70元，本次交易已原路退回")
    notice(WECHAT,"微信支付","支付成功，付款金额18.99元，消息来自好友转发")
    notice(WECHAT,"微信支付","收款到账通知，已到账金额1.99元，当前是试听模式")
    notice(ALIPAY,"支付宝","支付成功，支付金额¥70.68（约合人民币，汇率实时浮动）")
    notice(UNION,"云闪付","付款成功￥16.00，交易时间：2027年02月28日 23时10分")
    notice(WECHAT,"微信支付","退款到账通知，退款金额￥128.00，退至买方银行卡")

    group = "图片读数互证"
    val clear = "支付成功\n￥29.48\n商户名称：优衣库"
    ocr("支付成功\n29.48\n商户名称：优衣库",clear,debit(29.48,"购物","优衣库"))
    ocr("支付成功\n29.48\n商户名称：优衣库")
    ocr(clear,"支付成功\n29.48\n支付方式：储蓄卡",debit(29.48,"购物","优衣库"))
    ocr(clear,"支付成功\n¥29.48\n商户名称：优衣库\n已优惠 ¥5.52",debit(29.48,"购物","优衣库"))
    ocr("付款完成\n￥5.64\n商户名称：肯德基","付款完成\n5.64\n商户全称：肯德基",debit(5.64,"餐饮","肯德基"))
    ocr("支付成功\n￥829.48\n商户名称：优衣库",clear)
    ocr("支付成功\n￥29.48\n商户名称：优衣库\n退款审核中",clear)
    ocr(clear,"付款失败\n交易金额：￥29.48")
    ocr(clear,"付款完成\n￥29.48\n商户：优衣库\n收支方向：收入")
    ocr("付款失败\n交易金额：￥29.48",clear)
    ocr("支付成功\n￥29.48\n商户名称：优衣库\n交易金额：￥19.48",clear)
    ocr("收款到账\n￥29.48\n付款方：优衣库",clear)

    group = "非成交页面"
    page("收款播报设置\n语音示例\n收款成功 +￥33.10\n点击试听")
    page("退款进度\n退款尚未到账\n退款成功后预计1至3个工作日入账\n退款金额：¥67.99")
    page("支付说明\n支付成功，方可离店\n商品总价 8元\n支付金额 8元")
    page("常见问题\n明明付款成功为什么订单没变更\n支付金额：¥179.30")
    page("电子凭证样本\n支付成功\n实付：¥128.00\n示意图以实际为准")
    page("自动续费管理\n上次扣费成功\n扣费金额：¥27.39\n下次扣费日期：2027-03-28",pkg=ALIPAY)
    page("退款详情\n商家处理结果：退款成功\n退款金额：¥11.66\n银行入账中",pkg=TAO)
    page("交易结果查询中\n支付成功\n以发卡行结果为准\n交易金额：¥215.00",pkg=UNION)
    page("已发起代付请求\n对方支付成功，即可查看结果\n支付金额：¥19.88",pkg=JD)
    page("付款成功\n单笔免密限额：¥300.00\n本笔金额已隐藏")
    page("原交易状态：付款成功\n实付金额：¥12.31\n已全额退还\n返回账单")
    page("转账成功\n金额：¥16.48\n已退回付款方\n本次交易已终止")
}

private fun escaped(value: Any?) = value?.toString().orEmpty().replace('\t',' ').replace('\r',' ').replace('\n','↵')

fun main(args: Array<String>) {
    val receipts = corpus()
    check(receipts.size == 144)
    check(receipts.distinctBy { listOf(it.source,it.text,it.channel,it.extra) }.size == receipts.size)
    val now = GregorianCalendar(2027, Calendar.MARCH, 1, 0, 1, 40).timeInMillis
    val counts = linkedMapOf<String,Int>()
    val writer = if (args.isNotEmpty()) {
        val file = File(args[0])
        file.parentFile?.mkdirs()
        file.bufferedWriter(Charsets.UTF_8)
    } else System.out.bufferedWriter(Charsets.UTF_8)
    writer.use { out ->
        out.appendLine("id\tchannel\tfamily\tsource\texpectedMoney\texpectedType\texpectedCategory\texpectedShop\tresult\tactualMoney\tactualType\tactualCategory\tactualShop\tshopMatch\textra\tinput")
        receipts.forEachIndexed { i, it ->
            val answer = runCatching { it.read(now) }
            answer.exceptionOrNull()?.printStackTrace()
            val got = answer.getOrNull()
            val target = it.target
            val verdict = when {
                answer.isFailure -> "exception"
                target == null && got == null -> "skip"
                target == null -> "falsePositive"
                got == null -> "missing"
                target.money != got.amount -> "amount"
                target.direction != got.type -> "direction"
                target.category != got.category -> "category"
                else -> "correct"
            }
            val shop = when {
                target == null || target.shop.isEmpty() -> ""
                got?.merchant == target.shop -> "yes"
                else -> "no"
            }
            counts[verdict] = (counts[verdict] ?: 0) + 1
            val id = "I" + (i+1).toString().padStart(3,'0')
            val cells = listOf(id, it.channel, it.family, it.source, target?.money, target?.direction,
                target?.category, target?.shop, verdict, got?.amount, got?.type, got?.category, got?.merchant, shop,
                it.extra, it.text)
            out.appendLine(cells.joinToString("\t", transform = ::escaped))
        }
    }
    System.err.println("independent " + receipts.size + " " + counts)
    check("exception" !in counts)
}
