import com.simplebook.parser.*
import java.io.File
import java.util.Calendar
import java.util.GregorianCalendar

/**
 * 可复验的标注矩阵。一个输入只计一行，按入口、场景和判定结果统计。
 * 所有文字均为手工构造，不读取本机账单。独立复验组使用不同的表述和商户组合。
 */
private const val WX = "com.tencent.mm"
private const val ALI = "com.eg.android.AlipayGphone"
private const val UP = "com.unionpay"
private const val SHOT = "screenshot"
private const val PDD = "com.xunmeng.pinduoduo"
private val now = GregorianCalendar(2027, Calendar.JANUARY, 1, 18, 20, 30).timeInMillis
private data class Expected(val money: Double, val category: String, val type: Int = 0, val shop: String = "")
private data class Probe(val channel: String, val family: String, val source: String, val body: String,
                         val expect: Expected?, val extra: String = "") {
    fun read(): PaymentInfo? = when (channel) {
        "screen" -> if (PaymentParser.isHistoricalResult(body, now)) null else PaymentParser.parseScreen(source, body)
        "notice" -> PaymentNotice.parseAt(source, extra, body, now)
        "paired" -> PaymentReading.imageResult(source, PaymentReading.read(source,body), PaymentReading.read(source,extra))?.payment
        "pictureText" -> PaymentReading.read(source, body).payment
        "statement" -> StatementParser.parse(listOf(extra.split('|'), body.split('|')), now)?.entries?.singleOrNull()?.payment
        else -> error("bad channel")
    }
}
private class Matrix {
    val cases = mutableListOf<Probe>()
    fun screen(group: String, text: String, exp: Expected?, source: String = WX) {
        cases.add(Probe("screen",group,source,text,exp))
    }
    fun notice(group: String, pkg: String, title: String, text: String, exp: Expected?) {
        cases.add(Probe("notice",group,pkg,text,exp,title))
    }
    fun image(group: String, text: String, exp: Expected?, second: String = "") {
        cases.add(Probe(if (second.isEmpty()) "pictureText" else "paired",group,SHOT,text,exp,second))
    }
    fun bill(group: String, src: String, kind: String, name: String, item: String, direction: String,
             amount: String, status: String, exp: Expected?, date: String = "2026-12-30 11:52:18") {
        val header = if (src == WX) "交易时间|交易类型|交易对方|商品|收/支|金额(元)|当前状态|交易单号"
            else "交易时间|交易分类|交易对方|商品说明|收/支|金额|交易状态|交易订单号"
        val row = listOf(date, kind, name, item, direction, amount, status, "202612300000123456").joinToString("|")
        cases.add(Probe("statement",group,src,row,exp,header))
    }

    fun discovery() {
        // 16 种应用包名。相近表述分开测，避免只在微信中验证。
        val channels = listOf(WX, ALI, UP,"com.taobao.taobao",PDD,"com.jingdong.app.mall","com.sankuai.meituan",
            "com.taobao.idlefish","com.sankuai.meituan.takeoutnew","me.ele","com.dianping.v1",
            "com.sdu.didi.psnger","com.MobileTicket","ctrip.android.view","com.tmall.wireless","com.wuba.zhuanzhuan")
        val stores = listOf("星巴克" to "餐饮","罗森便利店" to "购物","美团单车" to "交通",
            "益丰大药房" to "医疗","新华书店" to "教育","中国联通" to "通讯","万达影城" to "娱乐","国家电网" to "居住")
        for ((i,pkg) in channels.withIndex()) {
            val (shop,cat) = stores[i % stores.size]
            val expected = Expected(26.80,cat,shop=shop)
            screen("常规成交","支付成功\n¥26.80\n商户名称：$shop\n付款方式：储蓄卡",expected,pkg)
            screen("常规成交","付款完成\n收款方\n$shop\n实付金额\n26.80元\n已优惠\n¥10.00",expected,pkg)
            screen("常规成交","交易成功\n交易金额：人民币 26.80 元\n商家名称：$shop\n收单机构：财付通",expected,pkg)
            screen("平台否定","订单提交成功\n应付 ¥26.80\n商户：$shop\n等待支付",null,pkg)
            screen("平台否定","支付失败\n¥26.80\n收款方：$shop",null,pkg)
            screen("平台否定","支付成功后可领券\n¥26.80\n立即领取",null,pkg)
        }
        val shopRows = listOf(
            "支付成功\n¥26.80\n商户名称：@","你已向@付款26.80元","付款成功\n¥26.80\n收款方：@",
            "账单详情\n@\n-26.80\n当前状态\n支付成功\n支付方式\n零钱",
            "商户名称：@\n交易详情\n-¥26.80\n支付状态：已支付\n交易时间：今天 18:20:15",
            "支付宝\n支付成功\n¥26.80\n商家名称\n@\n返回商家\n推荐商品\n¥700",
            "支付成功，实付金额：26.80元，商家名称：@，付款方式：余额",
            "支付成功 | 实付 ¥26.80 | 商户名称：@ | 已优惠 ¥3.20",
            "付款成功  ¥26.80  收款方：@  付款方式：银行卡",
            "支付完成\n¥26.80\n收款单位：@\n已优惠 ¥4.00",
            "已支付给@ 26.80元\n支付方式：零钱",
            "支付成功\n实付金额(元)\n26.80\n商户名称：@\n商户订单号：ABC987654321099",
            "支付成功\n实付：¥26.80\n商户全称：@\n去点评",
            "支付成功\n¥26.80\n门店信息：@\n收单机构名称：银联商务",
            "交易成功\n实际付款 ¥26.80\n商家：微信支付-@\n交易日期：2027-01-01",
            "支付成功\n¥26.80\n商户名称：@\n猜你喜欢\n星巴克\n¥8.00"
        )
        for ((i,s) in shopRows.withIndex()) for ((shop,cat) in stores)
            screen(if (i in 6..8) "单行回执" else "商家位置",s.replace("@",shop),Expected(26.8,cat,shop=shop),if (i%2==0) WX else ALI)

        val variants = listOf("￥１２．５０","¥ 12 . 50","¥\n12\n.50","¥12.\n50","¥12.5\n0","¥12\n.50",
            "12.50 元","人民币 12.50","12.50人民币","12.50 CNY","CNY 12.50","RMB12.50","12.50元（含运费）",
            "12,50元","¥12·50","- ￥12.50","12.5元","12.50", "￥12.50（已优惠¥3.00）","￥ 12．5 0元",
            "12.50 元人民币","¥12.50（立减1.00元）","￥12.50 元","￥12.50\n(已省2.50元)")
        for ((i,token) in variants.withIndex()) for (field in listOf("", "交易金额：", "实付金额\n")) {
            screen("金额排版","支付成功\n$field$token\n商户名称：美宜佳",Expected(12.50,"购物",shop="美宜佳"),if (i%2==1) ALI else WX)
        }
        for (m in listOf("¥1,024.80","1,024.80元","¥１，０２４．８０","1 024.80元","¥1, 024.80","￥1,024.8","1,024.80","1,024.80 CNY"))
            screen("千分位","支付成功\n支付金额：$m\n商家：瑞幸咖啡",Expected(1024.8,"餐饮",shop="瑞幸咖啡"))
        for (field in listOf("实付","实际支付","实付款","实付款金额","本次实付","实收金额","实际支付金额","实付总额","最终支付金额","支付金额","实际扣款","实付金额(人民币)","合计实付金额","实付合计","实际付款金额","支付合计","实付（含运费）","本次扣款金额","实际扣费金额","本次支付金额","支付金额(元)","实付（元）")) {
            if (field == "实收金额") continue
            for (sep in listOf("：","\n")) screen("实付标签","支付成功\n订单金额\n¥80.00\n已优惠 ¥4.00\n$field$sep"+"76.00\n商户：肯德基\n账户余额 ¥302.10",Expected(76.00,"餐饮",shop="肯德基"))
        }
        for (status in listOf("支付成功","付款成功","支付已完成","付款已成功","交易成功","交易已完成","已完成支付","已付款","订单已支付","已成功付款","您已成功支付","扣款成功","扣费成功","自动扣款成功","免密支付成功","代扣成功","续费成功","缴费成功","缴费完成","已缴费","消费成功","订单付款成功","订单支付完成","支付结果：成功","支付状态：成功","付款状态：成功","交易状态：成功","当前状态：支付成功","当前状态：已付款","扣款状态：已扣款","付款\n成功","支 付 成 功","支\n付\n成\n功","✓ 支付成功","订单状态：已支付","本次支付成功","支付成功！","已支付完成")) {
            screen("成交文案","$status\n实付金额：¥18.63\n商品说明：地铁票",Expected(18.63,"交通"),ALI)
        }
        for (status in listOf("拼单成功","成团成功","拼团成功","已成团"))
            for (field in listOf("实付金额","实际支付","实付款","实付款金额","实际支付金额","合计实付","实付合计","实付(元)"))
                screen("拼单实付","$status\n商品总价 ¥50.00\n$field：¥38.20\n已省 ¥11.80\n为你推荐\n¥6.20",Expected(38.20,"购物"),PDD)

        for ((cat,values) in listOf(
            "餐饮" to "桂林米粉|街角咖啡馆|兰州牛肉面|杨记麻辣烫|瓦罐汤|老街烧腊饭|鲜切牛肉火锅|酸奶店|美式冰咖啡|青菜瘦肉粥|鸡蛋灌饼|红糖糍粑|米线套餐|桂花糕点|猪脚饭|锅贴小笼包|柠檬茶|烤肉拌饭|蛋挞|黄焖鸡米饭|古茗茶饮|鸡肉卷套餐|炸酱面|豆花饭|麻辣拌",
            "交通" to "地铁乘车码|公交乘车|高铁票|城际列车|城市通勤月票|高速通行费|网约车服务|共享电单车|公交卡充值|停车场缴费|代驾费|顺风车|汽车充电|洗车服务|机场大巴|出租车费|有轨电车|路边停车|火车卧铺票|网约车行程|高速ETC通行费|电动自行车充电|加油卡充值",
            "居住" to "自来水费|电费缴纳|物业管理费|家政保洁|住宿费|燃气代缴|供暖缴费|租房押金|整租月租金|暖气费|房屋维修费|住宅物业费|酒店客房|民宿预订|网络水电缴费|小区卫生费",
            "购物" to "连锁便利店|服饰鞋帽|无线耳机|咖啡机|厨房用品|纸巾抽纸|婴儿奶粉|超市日用百货|水果蔬菜|猫粮|卫生纸|洗发水|抽纸湿巾|篮球鞋|红茶茶叶|洗衣液|生活用品|电饭煲|衣柜|买菜|面包机|游戏耳机|平板电脑|快递寄件费|矿泉水整箱|文创周边|不锈钢保温杯",
            "医疗" to "门诊费|挂号费|药品费|体检费|医疗器械|口腔诊疗|处方药|感冒药|卫生院|眼科检查|中药饮片|疫苗接种|药品购买|住院预交金|牙齿矫正|骨科门诊",
            "娱乐" to "电影票|音乐会门票|演唱会门票|网吧上网费|短视频会员|视频会员续费|动漫会员|游泳馆门票|电玩游戏充值|健身房月卡|剧本杀|音乐会员|游乐园门票|景点门票|桌球厅|密室逃脱|羽毛球场地费|电影院|网络游戏点券",
            "通讯" to "话费充值|宽带续费|流量包|手机通讯费|手机套餐费|移动话费|手机流量加油包|宽带安装费|手机费用|固定电话费|电信缴费|联通流量包",
            "教育" to "图书购买|在线网课|考试报名费|托管学费|教材费|教辅资料|英语培训|幼儿园学费|驾校报名费|练习册|职业资格考试费|线上课程|学校学杂费|课程购买|图书馆借阅费|文具用品",
            "人情" to "结婚礼金|婚礼份子钱|人情往来|生日礼物|节日礼品|婚庆礼金|随礼|生日礼金"
        )) for (word in values.split('|')) screen("商品分类","支付成功\n¥15.89\n商品说明：$word",Expected(15.89,cat))
        for ((shop,cat) in listOf("江南小笼" to "餐饮","老牌烧腊" to "餐饮","深夜食堂" to "餐饮","茶话弄" to "餐饮","茶理宜世" to "餐饮","面包新语" to "餐饮","甜品研究所" to "餐饮","茉酸奶" to "餐饮","海伦司小酒馆" to "餐饮","正新鸡排" to "餐饮","广州地铁" to "交通","京港地铁" to "交通","公交集团" to "交通","松果出行" to "交通","联动云租车" to "交通","深圳巴士" to "交通","易捷便利店" to "购物","全家便利店" to "购物","京东大药房" to "医疗","老百姓大药房" to "医疗","社区卫生服务中心" to "医疗","城市书房" to "教育","文轩书店" to "教育","万达影城" to "娱乐","大地影院" to "娱乐","美团酒店" to "居住","中国广电营业厅" to "通讯"))
            screen("商家行业","微信支付\n支付成功\n￥16.58\n商户名称：$shop",Expected(16.58,cat,shop=shop))

        for ((status,cat) in listOf(
            "收款成功" to "转账","收钱到账" to "转账","二维码收款成功" to "转账","收款码收款成功" to "转账","扫码收款成功" to "转账",
            "收款已到账" to "转账","收款已入账" to "转账","转账收入已到账" to "转账","转入成功" to "转账",
            "收到一笔转账" to "转账","汇款到账" to "转账","收钱成功" to "转账","已收到一笔转账" to "转账",
            "工资到账" to "工资","代发工资已到账" to "工资","薪资已入账" to "工资","年终奖已到账" to "工资",
            "工资发放成功" to "工资","报销款到账" to "其他收入","劳务费到账" to "其他收入","利息已到账" to "其他收入",
            "卖出款已到账" to "其他收入","收益到账" to "其他收入","货款已到账" to "其他收入")) {
            screen("收款到账","$status\n+¥23.50\n到账金额：23.50元",Expected(23.50,cat,1))
            screen("收款到账","账单详情\n+23.50\n当前状态：$status\n收支类型：收入",Expected(23.50,cat,1),ALI)
        }
        for (status in listOf("转账成功","转账已发出","转账已成功","待对方确认收款","等待对方收款","待好友收款","待小陈确认收款","待\n朋友\n确认收款","你已转账","已转账给对方")) {
            for ((purpose,cat) in listOf("房租" to "居住","聚餐AA" to "餐饮","随礼" to "人情","地铁票" to "交通","日常转账" to "转账")) {
                screen("转账用途","$status\n¥87.00\n转账说明：$purpose\n转账时间：2027-01-01 18:19:48",Expected(87.00,cat))
            }
        }
        for ((status,cat,type) in listOf(Triple("你已领取了小明的红包","红包",1),Triple("红包已存入零钱","红包",1),
            Triple("已收到一个微信红包","红包",1),Triple("微信红包已领取\n已存入零钱","红包",1),
            Triple("微信红包发送成功","人情",0),Triple("红包已发出","人情",0),Triple("你已发出一个红包","人情",0))) {
            for (m in listOf("¥8.88","8.88元","￥８．８８")) screen("红包方向","$status\n$m",Expected(8.88,cat,type))
        }
        for (status in listOf("退款成功","退款完成","退款到账","退费成功","退款已到账","已收到退款","退款已原路退回","退款状态：已完成","已部分退款","退款已退回到银行卡","退款入账成功","退差价成功")) {
            for (field in listOf("退款金额","实际退还金额","实退金额","实际到账金额","退回金额")) {
                screen("退款明细","$status\n原支付金额：¥88.00\n$field：¥7.50\n退款方式：原路返回",Expected(7.50,"退款",1),ALI)
            }
        }
        for (caption in listOf("原订单金额","原支付金额","原付款金额","原交易金额","原实付金额","原支付","商品原价","累计退款","订单总额","订单金额"))
            screen("退款原额","退款成功\n$caption：¥200.00\n退款金额：¥10.00\n实际退款：¥7.50\n退回优惠券：¥2.50",Expected(7.50,"退款",1))
        for (status in listOf("支付失败","订单已取消","付款已关闭","付款超时","支付处理中","支付未完成","支付状态：已撤销",
            "已全额撤销","交易已撤回","扣款失败","等待付款","待支付","未付款","请确认支付","正在支付","先用后付","交易失败",
            "当前状态：交易关闭","支付已被拒绝","已冲正","预授权冻结","预授权已完成","支付已撤回","本次交易未完成","未扣款","商家已取消订单",
            "付款失败，请重试","支付结果以实际到账为准，正在查询","商家已拒绝该交易","已失效","已撤单","支付超时关闭","支付中")) {
            screen("失败或冲突","支付成功\n¥36.80\n$status\n收款方：瑞幸咖啡",null,ALI)
        }
        for (status in listOf("待对方确认收款\n转账已被退回","待你确认收款","你有一笔待收款","请确认收款","收到来自好友的转账\n待确认收款","红包已领完","他领取了你的红包",
            "红包已被领取","对方已收款","对方已付款","你已退还给对方","红包待领取","你有红包未领取","退款申请已提交","退款申请成功",
            "退款审核中","退款处理中","退款待到账","退款即将到账","收到一笔退款申请","退款失败","仅退款申请成功","预计退款到账时间明天","对方已收到退款","已退款给买家","待确认到账",
            "已提交退款申请","退款成功后将原路退回","退款到账提醒设置","转账预览","转账中","转账发起成功\n待你确认收款","交易处理中",
            "付款请求","商品已发货","商家已接单","订单创建成功","下单成功","预约支付成功","预约转账成功","预约扣款成功","自动扣款签约成功","签约成功","授权支付成功","免密支付开通成功",
            "预计扣款","付款码","扫码付款","付款未成功","转账请求已发送","信用卡还款成功","花呗已还款","已还清","余额宝转出成功","零钱提现成功","基金赎回成功","保证金冻结成功","余额充值成功","提现已到账","本人账户互转成功")) {
            screen("非资金变动","$status\n¥16.80",null)
        }
        for (line in listOf("支付成功后送红包","如何确认支付成功","假如支付成功","支付成功了吗？","如果支付成功请返回","支付成功通知设置",
            "付款成功提示音","收款成功语音播报","收款到账提醒设置","收款成功记录","示例：支付成功","以下为转发消息\n支付成功",
            "支付成功\n按住说话","交易成功截图示例","教学演示\n付款成功","支付成功示例","付款成功后查看","支付成功页面示例","以下是历史消息\n支付成功",
            "账单列表\n支付成功","全部订单\n支付成功","交易流水\n支付成功","历史账单\n付款成功","订单记录\n支付成功",
            "商品说明：支付成功","商品标题：转账成功","备注：付款成功","附言：收款成功","商品详情：退款成功","商家名称：支付成功","收款人：支付成功","转账备注：收到一笔转账",
            "请截图支付成功页面","支付成功领券","支付成功可得优惠券","每笔支付成功可获","支付成功，即可抽奖","扣款成功后返现","转账成功后","支付成功\n本月交易5笔",
            "交易成功\n支付密码","支付成功\n发送消息","支付成功\n验证码")) {
            screen("伪成交","$line\n¥12.66",null)
        }
        for (token in listOf("¥0.00","¥1000000.00","¥0","¥99.999","¥1.2.0","¥8.88.89","¥42%","¥2万","¥0.50元起",
            "¥20.00/月","¥1.30/次","1,2,3.00元","¥--60","¥12 34.56","¥1 2.34","¥1.2O","¥15.OO","¥6O.00","￥8,123,456.00",
            "USD 10.00","$10.00","US$10.00","¥38.00 港币","JPY¥350","¥18.00USD","¥99.00 美元","¥99外币","€9.90","JPY 500元",
            "5-10元","¥3~¥8","¥3.00至8.00元","￥16.00～25.00","¥50.00以上","¥68.00优惠券","¥23.00满减券","¥39.00代金券","¥30.00/年",
            "优惠 ¥2.00","账户余额 ¥120.00","可用额度 ¥100.00","剩余额度 ¥160.00","零钱余额 ¥32.00","今日累计 ¥232.00","订单总价 ¥38.00","已减 ¥1.00",
            "券面额 ¥20.00","支付奖励 ¥11.11","返现 ¥2.00","赠送 ¥5.00","实付 ¥0.00\n优惠 ¥88.00","商品说明：50元话费","备注：¥22.18","本次积分：100",
            "交易单号：202612291000004239010","支付时间：2027-01-01 18:20:00","付款方式：储蓄卡(9999)","金额已隐藏","金额：******","¥12.00\n¥26.00",
            "实付 ¥15.00\n实付 ¥13.00","实付 ¥13.00\n+¥13.00","退款金额 ¥15.20\n消费金额 ¥17.30","收支类型：收入\n金额 ¥12.00"))
            screen("金额反例","支付成功\n$token",null)
        for (group in listOf("未完成支付","最近消费","交易列表","历史记录","支出明细","本月账单","订单列表","收款记录","今天共支付3笔","本月共交易5笔")) {
            screen("多笔与汇总","$group\n支付成功\n¥19.90\n商户名称：肯德基",null)
            screen("多笔与汇总","$group\n支付成功\n¥19.90\n商户名称：肯德基\n支付成功\n¥19.90\n商户名称：星巴克",null)
        }
        for (clock in listOf("昨天 13:30","前天","2026年12月30日 12:00:00","2026-12-30 14:00:23","12-31 12:00","2026.12.29 23:05","2026/12/31 17:26","今天 17:52","今日 08:25","2026-12-30T14:20:39","2026/12/30 14：56","2027-01-01 18:16:59")) {
            for (label in listOf("交易时间","支付时间","付款成功时间","付款时间"))
                screen("过期回执","支付成功\n¥10.00\n$label：$clock",null)
        }
        for (bad in listOf("com.example.shopping","com.simplebook","com.tencent.mobileqq","com.tencent.mm.chat","com.fake.wallet",""))
            screen("未知来源","支付成功\n¥16.50\n商户名称：肯德基",null,bad)

        for ((pkg,title) in listOf(WX to "微信支付", ALI to "支付宝", UP to "云闪付")) {
            for ((word,cat) in listOf("星巴克" to "餐饮","北京地铁" to "交通","国大药房" to "医疗","新华书店" to "教育","永辉超市" to "购物")) {
                val exp = Expected(19.07,cat,shop=word)
                for (body in listOf("您已向@支付19.07元","支付成功，付款金额：19.07元，商户名称：@，账户余额：800.00元",
                    "付款成功 19.07元，商户全称：@，已减免2.93元","支付成功 | 商家名称：@ | 实付金额 19.07 元",
                    "您在@消费人民币19.07元，交易成功","支付成功！订单金额26.07元，优惠7元，实际付款19.07元，收款方：@",
                    "扣款成功；实际扣款金额：CNY 19.07；商家：@"))
                    notice("钱包商家",pkg,title,body.replace("@",word),exp)
            }
            for ((phrase,cat) in listOf("收钱成功" to "转账","转账已到账" to "转账","工资到账" to "工资",
                "退款已到账" to "退款","退款完成" to "退款","收款成功" to "转账","你已收到一笔转账" to "转账",
                "已收到一笔退款" to "退款","红包已存入零钱" to "红包","报销款已到账" to "其他收入"))
                notice("钱包收入",pkg,title,"$phrase，金额：+¥48.90",Expected(48.9,cat,1))
            for (text in listOf("需付款","交易失败","预计到账","待付款","退款待到账","退款审核中","转账被拒绝","支付未完成",
                "本次交易已撤销","预授权冻结","领取优惠券","退款申请成功","预约扣款成功","授权支付成功","支付成功后可得",
                "支付成功，请确认是否本人操作。如有疑问请联系银行。验证码","昨天 12:00 付款成功","15笔，收款成功","充值到余额成功",
                "还款成功","对方已收到你的转账","有新消息","交易被拒绝","交易已冲正","你有一笔待收款","红包待领取"))
                notice("钱包反例",pkg,title,"$text 48.90元",null)
            for (text in listOf("支付已被撤销","扣款不成功","未扣款","账户已冻结","支付已取消","退款处理中","当前状态：交易关闭",
                "等待支付","交易已冲正","订单已撤单","余额宝转出","12月28日16:00","订单仅供参考","未付款"))
                notice("钱包冲突",pkg,title,"支付成功，实付金额：48.90元，$text",null)
        }
        for (pkg in listOf("com.android.mms","com.my.wallet","com.tencent.mm.fake","com.eg.android.AlipayGPhone","com.example.bank","com.simplebook",""))
            notice("通知来源",pkg,"交易提醒","您尾号1234的借记卡消费10.01元，账户余额200元",null)
        for (title in listOf("朋友","群聊","客服","微信运动","支付小助手","服务消息","小明","微信读书","同事(2条新消息)",""))
            notice("通知来源",WX,title,"微信支付收款到账156.78元",null)
        for ((i,pkg) in (PaymentNotice.packages - setOf(WX,ALI,UP)).sorted().withIndex()) {
            val acc = "您尾号"+(3961+i)+"的借记卡"
            fun bank(phrase: String, exp: Expected?, name: String = "银行动账") =
                notice(name,pkg,"动账通知",acc + phrase,exp)
            bank("在麦当劳消费人民币23.40元，余额614.50元",Expected(23.4,"餐饮",shop="麦当劳"))
            bank("快捷支付支出人民币68.25元，商户名称：罗森便利店，可用余额3,120.80元",Expected(68.25,"购物",shop="罗森便利店"))
            bank("于01月01日18时20分转账支出1,230.09元，活期余额8,500.00元",Expected(1230.09,"转账"))
            bank("在德克士消费支出CNY16.88，账户余额CNY200.00",Expected(16.88,"餐饮",shop="德克士"))
            bank("收入人民币¥6800.99元，交易摘要：代发工资，余额13240元",Expected(6800.99,"工资",1))
            bank("收到转账人民币112.00元，可用余额534.22元",Expected(112.0,"转账",1))
            bank("消费退款入账56.78元，余额245.69元",Expected(56.78,"退款",1))
            bank("发生消费，交易金额：-28.36元，账户余额：58.21元，MCC：5812",Expected(28.36,"餐饮"))
            bank("于18:19:22扣款人民币39.90元，交易商户：北京地铁，余额899.90元",Expected(39.9,"交通",shop="北京地铁"))
            bank("转入人民币123.50元，摘要：普通转账，余额1988.01元",Expected(123.5,"转账",1))
            for (phrase in listOf("将扣款15.70元","消费15.70元失败","预授权完成15.70元","还款15.70元",
                "消费USD15.70，可用余额1000元","昨日12时消费15.70元","交易撤销15.70元","收入15.70元，支出25.08元",
                "消费支出15.70元，已冲正","18点前预计扣款15.70元","验证码123456，用于消费15.70元","本月累计消费15.70元"))
                bank(phrase,null,"银行反例")
        }
        for (pkg in listOf(WX,ALI)) {
            val group = if (pkg == WX) "微信账单" else "支付宝账单"
            for (m in listOf("85.60","¥85.60","-85.60","人民币 85.60元","￥85.6","85.60元","CNY85.60","ＲＭＢ８５．６０"))
                bill(group,pkg,"商户消费","屈臣氏","洗发水","支出",m,"交易成功",Expected(85.6,"购物",shop="屈臣氏"))
            for (status in listOf("支付成功","已支付","已付款","交易成功","交易完成","交易已完成","扣款成功"))
                bill(group,pkg,"商户消费","国家电网","电费","支出","145.80",status,Expected(145.80,"居住",shop="国家电网"))
            for ((kind,cat) in listOf("普通转账" to "转账","收到红包" to "红包","工资收入" to "工资","退款" to "退款"))
                bill(group,pkg,kind,"测试用户",kind,"收入","+56.60","交易成功",Expected(56.60,cat,1))
            for ((kind,item,cat) in listOf(Triple("商户消费","高铁票","交通"),Triple("转账","房租","居住"),
                Triple("发红包","节日快乐","人情"),Triple("商户消费","药品费","医疗"),Triple("商户消费","培训费","教育")))
                bill(group,pkg,kind,"测试商家",item,"支出","-55.00","交易成功",Expected(55.0,cat))
            for (st in listOf("支付失败","交易关闭","退款处理中","待付款","待对方收款","已取消","未完成","冻结中","退款成功","已冲正","已撤销",""))
                bill("账单反例",pkg,"消费","咖啡店","拿铁","支出","18.00",st,null)
            for (kind in listOf("充值提现","理财","信用卡还款","余额宝转入","贷款","冻结","提现","投资理财","转账收入","退款"))
                bill("账单反例",pkg,kind,"测试商家","/","支出","-5.20","交易成功",null)
            for (v in listOf("0","1O.99","9999999.00","1,234.567","¥5.00USD","+6.25","1.1.1","5 757.00","$1.23","3~8元",""))
                bill("账单反例",pkg,"其他","商家","商品","支出",v,"已支付",null)
            for (v in listOf("2026-02-29 23:02:51","2030-01-01 12:00:00","2026-12-31 25:23:20","昨日",""))
                bill("账单反例",pkg,"其他","测试商家","/","支出","12.00","交易成功",null,v)
        }
        for (s in listOf("支付成功\n¥25.60","支付成功\n25.60元","支付成功\n实付金额：25.60元")) {
            val correct = "$s\n商户名称：美团单车"
            image("双读补全",s,Expected(25.60,"交通",shop="美团单车"),correct)
            image("双读补全",correct,Expected(25.60,"交通",shop="美团单车"),"")
            image("双读补全",correct,Expected(25.60,"交通",shop="美团单车"),"支付成\n商户名称：美团单车")
            for (bad in listOf("付款成功\n¥35.60","收款成功\n+¥25.60","付款失败\n¥25.60","交易已被取消\n¥25.60","支付成功\n¥25.60\n未扣款","支付成功\n实付¥2.56\n¥25.60","支付成功\n¥25.60\n交易关闭","退款成功\n¥25.60")) {
                image("双读冲突",correct,null,bad)
                image("双读冲突",bad,null,correct)
            }
        }
    }

    fun holdout() {
        // 编写规则前固定的另一组表述和组合，独立计分。
        val shops = listOf("瑞幸咖啡" to "餐饮","皇冠大药房" to "医疗","滴滴出行" to "交通",
            "中国移动" to "通讯","中影国际影城" to "娱乐","永辉超市" to "购物")
        for ((i,shop) in shops.withIndex()) {
            val (m,cat) = shop
            val pkg = if (i%2==0) UP else WX
            val exp = Expected(58.24,cat,shop=m)
            for (line in listOf("付款状态：已完成\n商户名称：@\n实付（元）：58.24",
                "支付完成\n商家：@\n应付 ¥88.00\n实际支付金额\n人民币58.24\n立减 29.76元",
                "付款成功 | 收款方：@ | 付款金额：58.24元 | 付款方式：借记卡",
                "账单详情\n@\n-58.24\n支付状态：支付成功\n商家订单号：TX20261231112233",
                "支付成功，商户名称：@，实付：¥58.24，优惠金额：¥11.01",
                "已完成付款\n发起时间：2027-01-01 18:20:13\n付款金额￥58.24\n收款商家：@",
                "你已向@支付人民币58.24元\n累计消费：¥1700.99",
                "交易完成\n本次实付金额：¥58.24\n商户简称：@\n返回首页",
                "支付成功\n¥58.\n24\n门店名称：@")) screen("新排版",line.replace("@",m),exp,pkg)
            notice("新通知",ALI,"支付宝","您已向"+m+"付款人民币58.24元。优惠金额3.00元，支付方式为银行卡",exp)
            notice("新通知",WX,"微信支付","付款成功，商家名称："+m+"，交易金额：58.24元，已优惠¥12.55",exp)
            notice("新通知",UP,"云闪付","消费成功；实付款金额：58.24元；商户名称："+m+"；可用余额520元",exp)
            for (token in listOf("¥32.86至¥58.24","¥58.24/月","¥58.24左右","¥58.24起售","CAD58.24元","¥58.24港元","¥58.24.7","5 8.24元",
                "¥58.2B","¥58.24现金券","奖励金58.24元","预计扣除58.24元","仅需支付58.24元"))
                screen("新金额反例","付款成功\n商家：$m\n$token",null,pkg)
        }
        for (cat in listOf("餐饮" to "红烧牛肉饭|现烤披萨|扬州炒饭|鲜榨果汁|粤式早茶|南瓜粥|手工水饺",
            "交通" to "公交车费|动车票|货运打车|停车费|城际大巴|轨道交通",
            "教育" to "钢琴培训费|学校住宿学费|培训课程|教材教辅|书本费",
            "医疗" to "儿童门诊|血液检查费|西药费|牙科诊所|核磁检查",
            "娱乐" to "音乐节门票|话剧门票|电竞馆|滑雪场门票|乒乓球馆",
            "通讯" to "预存话费|家庭宽带|流量充值|电话套餐",
            "居住" to "管道燃气费|物业服务费|供热费|合租房租|房屋保洁",
            "购物" to "运动服|调味品|骑行头盔|家用咖啡机|红糖姜茶冲剂礼盒|乐器配件|水饺模具|筷子套装|微波炉"))
            for (x in cat.second.split('|'))
                image("新商品","支付完成\n¥8.99\n商品名称：$x\n支付方式：储蓄卡",Expected(8.99,cat.first))
        for ((status,cat) in listOf("微信支付收款到账" to "转账","二维码收钱成功" to "转账","已收到朋友的转账" to "转账",
            "转账款已入账" to "转账","薪酬已到账" to "工资","奖金已入账" to "工资","劳务报酬已到账" to "工资",
            "报销已到账" to "其他收入","理赔款已到账" to "其他收入","利息入账" to "其他收入","退款到账成功" to "退款",
            "已退款到账" to "退款","退款状态：退款成功" to "退款","退费已完成" to "退款"))
            screen("新收入","$status\n+¥126.30\n到账金额：126.30",Expected(126.3,cat,1))
        for (status in listOf("退款已完成","退款成功","退款已到账","退款入账成功"))
            for (field in listOf("实际退款金额","退还金额","本次退款金额","实退","退回金额"))
                screen("新退款","$status\n退款商品：测试商品\n原交易金额￥222.22\n$field：¥18.09",Expected(18.09,"退款",1))
        for ((purpose,cat) in listOf("打车费" to "交通","午餐AA" to "餐饮","房租水电" to "居住","礼金" to "人情","感谢" to "转账")) {
            screen("新转账","转账已成功\n转账金额：人民币 100.00\n转账备注：$purpose",Expected(100.0,cat))
            screen("新转账","等待对方确认收款\n100.00元\n转账说明：$purpose",Expected(100.0,cat))
        }
        for (l in listOf("已作废","交易已取消","当前状态：未支付","未成功扣款","订单已关闭","此笔交易已被撤销","当前状态：已冲正",
            "交易被拒绝","扣款未成功","退款申请审核中","交易处理中","尚未支付","请重新付款","需要输入支付密码","请完成付款",
            "付款确认中","等待确认支付","付款已超时","正在扣款","等待商户收款","订单已过期","等待支付结果","交易已失效",
            "温馨提示：付款成功后领券","仅为示例","测试演示","历史交易记录","本周共消费2笔","聊天记录","该订单已全额退款")) {
            screen("新冲突","支付成功\n实付金额：¥18.66\n$l",null,UP)
            notice("新冲突",ALI,"支付宝","支付成功，付款18.66元，$l",null)
        }
        for (l in listOf("申请退款已成功","预计今日退款到账","到账提醒设置","收款成功后返现金","下次支付成功",
            "购买成功后扣款","已安排转账","预约付款成功","信用卡还款已成功","已支付定金后可抵扣","代付请求已发送",
            "分期付款申请成功","商品描述：支付成功","备注信息：收款成功","对方领取了你发的红包","待本人确认收款","转账待接收",
            "已收款提醒设置","转账成功通知开关","当支付成功时","支付成功怎么查询","付款成功截图","会员自动扣费签约成功",
            "收款到账提示语","本次支付未成功","支付成功就能领取","收款码设置","查看支付成功案例","成功付款后自动充值"))
            image("新伪成交","$l\n¥12.34",null)
        for (m in listOf("¥211.02","211.02元","实付金额(元)：211.02")) {
            val positive = "付款已成功\n$m\n商户名称：百果园"
            image("新双读",positive,Expected(211.02,"购物",shop="百果园"),"支付成功\n¥211.02")
            for (err in listOf("收钱到账\n¥211.02","未付款\n211.02元","支付成功\n¥21.02","付款已取消\n¥211.02"))
                image("新双读",positive,null,err)
        }
        for (pkg in listOf("cmb.pb","com.chinamworld.main","com.icbc")) {
            for ((content,exp) in listOf("消费人民币18.99元，交易商户：全家便利店，余额666元" to Expected(18.99,"购物",shop="全家便利店"),
                "转账收入人民币11.67元，账户余额2888元" to Expected(11.67,"转账",1),
                "代发工资收入8000.12元，余额8900元" to Expected(8000.12,"工资",1),
                "退款入账122.98元，原消费金额199.99元" to Expected(122.98,"退款",1),
                "将于明天自动扣款88元" to null,"支付成功18.99元，交易已撤销" to null,
                "您有一笔消费支出19.80元，请确认交易，验证码221122" to null,"消费支出52.06元，交易已作废" to null))
                notice("新银行",pkg,"交易提醒","您尾号6682的储蓄卡"+content,exp)
        }
        for (pkg in listOf(WX,ALI)) {
            bill("新账单",pkg,"餐饮美食","真功夫","午餐","支出","¥30.55","交易已完成",Expected(30.55,"餐饮"))
            bill("新账单",pkg,"退款","某商家","退款-服装","收入","+¥30.55","退款到账",Expected(30.55,"退款",1))
            bill("新账单",pkg,"红包","某用户","/","收入","30.55","已领取",Expected(30.55,"红包",1))
            bill("新账单",pkg,"商户消费","某商家","药品","支出","-30.55","扣款成功",Expected(30.55,"医疗"))
            for (status in listOf("尚未付款","已被撤回","退款中","仅预授权","信用卡还款成功","订单关闭","已作废","已收钱"))
                bill("新账单",pkg,"商家消费","某商家","商品","支出","30.55",status,null)
        }
    }
}

private fun esc(s: String) = s.replace('\\','＼').replace('\n','↵').replace('\t',' ').replace('\r',' ')
fun main(args: Array<String>) {
    val holdout = args[0] == "holdout"
    check(holdout || args[0] == "discovery")
    val matrix = Matrix().apply { discovery() }
    val before = matrix.cases.toSet()
    if (holdout) matrix.holdout()
    val all = matrix.cases.groupBy { listOf(it.channel,it.source,it.body,it.extra) }
    val counts = linkedMapOf<String,Int>()
    val output = File(args[1])
    output.parentFile?.mkdirs()
    output.bufferedWriter().use { out ->
        out.appendLine("id\tchannel\tfamily\tsource\texpectedMoney\texpectedType\texpectedCategory\texpectedShop\tresult\tactualMoney\tactualType\tactualCategory\tactualShop\tshopMatch\textra\tinput")
        var id = 0
        for ((key,group) in all) {
            check(group.map { it.expect }.distinct().size == 1) { "Conflicting labels for $key" }
            val probe = group.first()
            if (holdout && probe in before) continue
            val error = runCatching { probe.read() }
            val x = error.getOrNull()
            val e = probe.expect
            val verdict = when {
                error.isFailure -> "exception"
                e == null -> if (x != null) "falsePositive" else "skip"
                x == null -> "missing"
                e.money != x.amount -> "amount"
                e.type != x.type -> "direction"
                e.category != x.category -> "category"
                else -> "correct"
            }
            if (error.isFailure) error.exceptionOrNull()?.printStackTrace()
            val shop = if (e == null || e.shop.isBlank()) "" else if (x?.merchant == e.shop) "yes" else "no"
            counts[verdict] = (counts[verdict] ?: 0) + 1
            val tag = (if (holdout) "H" else "D") + (++id).toString().padStart(4,'0')
            out.appendLine(listOf(tag,probe.channel,probe.family,probe.source,e?.money,e?.type,e?.category,e?.shop,
                verdict,x?.amount,x?.type,x?.category,x?.merchant,shop,probe.extra,probe.body).joinToString("\t") { esc(it?.toString().orEmpty()) })
        }
    }
    println(args[0] + " " + counts.values.sum() + " " + counts + " -> " + output.path)
    check("exception" !in counts)
}
