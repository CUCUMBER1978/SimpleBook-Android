import com.simplebook.parser.MerchantClassifier as Merchant
import com.simplebook.parser.PaymentParser

/** 使用合成文本覆盖商家、商品、商户类别码和歧义。不访问网络、文件或真实账单。 */
fun main() {
    var checks = 0
    val failures = mutableListOf<String>()
    fun verify(ok: Boolean, label: String) {
        checks++
        if (!ok) failures.add(label)
    }
    fun purchase(
        details: String, category: String, merchant: String? = null,
        source: String = "微信", basis: String? = null
    ) {
        val result = Merchant.infer("支付成功\n¥18.20\n$details", source)
        verify(result.category == category && result.guessed == (category != "其他") &&
            result.merchant == merchant && (basis == null || result.basis == basis),
            "$details → $result, expected $merchant / $category / $basis ($source)")
    }

    // 同一平台承载多种服务。实际用途优于平台，且不能宣称仅由平台推测的分类来自具体商品。
    val platforms = mapOf(
        "淘宝" to "购物", "京东" to "购物", "天猫" to "购物", "拼多多" to "购物", "转转" to "购物",
        "闲鱼" to "购物", "美团" to "餐饮", "美团外卖" to "餐饮", "大众点评" to "餐饮", "饿了么" to "餐饮",
        "淘宝闪购" to "餐饮", "滴滴出行" to "交通", "铁路12306" to "交通", "携程旅行" to "交通"
    )
    for ((platform, fallback) in platforms) {
        purchase("", fallback, source = platform, basis = "平台")
        verify(Merchant.isGeneric(platform), "generic $platform")
        purchase("商品名称：门诊缴费", "医疗", source = platform, basis = "商品")
        purchase("商品说明：话费充值", "通讯", source = platform, basis = "商品")
    }
    for (name in listOf("微信", "支付宝", "云闪付", "截图导入", "美团闪购", "北京三快在线科技有限公司",
        "上海拉扎斯信息科技有限公司", "财付通支付科技有限公司", "支付宝（中国）网络技术有限公司")) {
        verify(Merchant.isGeneric(name), "generic $name")
    }
    for (name in listOf("京东大药房", "美团单车", "小象超市", "罗森（文化广场店）", "瑞幸咖啡")) {
        verify(!Merchant.isGeneric(name), "specific $name")
    }

    // 具体店家优先于通道和支付平台。品牌内的分店位置不应反向改变主营业务。
    val shops = mapOf(
        "餐饮" to listOf("瑞幸咖啡（某大学店）", "上海金拱门食品有限公司", "Luckin Coffee", "STARBUCKS",
            "ＭｃＤｏｎａｌｄ's", "星巴克医院店", "第一人民医院职工食堂", "大学城小吃店", "鲜花饼店",
            "中山医院麻辣烫", "京东外卖", "塔斯汀中国汉堡", "书亦烧仙草", "七鲜小厨", "益禾堂"),
        "购物" to listOf("美团买菜", "美团闪购", "小象超市", "永辉超市", "地铁站便利店", "罗森便利店(人民医院店)",
            "中石化易捷便利店", "全家便利店", "胖东来", "名创优品", "山姆会员商店", "7-11", "7-Eleven",
            "优衣库", "叮咚买菜", "京东商城", "朴朴超市", "上海寻梦信息技术有限公司"),
        "交通" to listOf("深圳市地铁集团有限公司", "滴滴出行", "哈啰单车", "花小猪打车", "京东养车",
            "铁路12306", "高德打车", "某大学医院停车场", "永辉超市停车场", "中国石油加油站",
            "上海公共交通卡股份有限公司", "特来电", "小桔充电", "武汉通", "中国南方航空股份有限公司"),
        "通讯" to listOf("中国移动通信集团有限公司", "中国电信", "中国联通", "中国广电", "中国移动(大学城店)"),
        "居住" to listOf("国家电网", "深圳市水务集团", "南方电网", "美团酒店", "携程旅行-亚朵酒店",
            "第一物业管理有限公司", "华润燃气", "锦江之星"),
        "医疗" to listOf("京东大药房旗舰店", "大参林", "北京同仁堂", "美团买药", "上海交通大学附属医院",
            "京东健康", "阿里健康大药房", "海王星辰", "叮当快药", "社区卫生服务中心"),
        "教育" to listOf("新华书店", "中国石油大学", "学而思网校", "微信读书", "交通职业技术学院", "猿辅导"),
        "娱乐" to listOf("腾讯视频", "万达影城", "猫眼电影", "bilibili", "爱奇艺", "哔哩哔哩", "芒果TV", "喜马拉雅FM"),
        "人情" to listOf("花礼网", "爱心鲜花店", "相约婚庆"))
    for ((category, names) in shops) for (name in names) {
        val display = name.replace("ＭｃＤｏｎａｌｄ", "McDonald")
        purchase("商户名称：$name", category, display)
        purchase("商 户 简 称\n$name\n收单机构\n银联商务有限公司", category, display)
        purchase("支付渠道：交通银行\n门店名称：$name\n付款方式：美团月付", category, display)
        purchase("商家名称：微信支付-$name", category, display)
    }

    val items = mapOf(
        "餐饮" to listOf("京东外卖-工作餐", "肯德基-深圳门店-汉堡套餐", "校园饭卡充值", "学校食堂餐费",
            "双人餐", "美团外卖-麻辣烫", "生椰拿铁", "鲜花饼", "鸡蛋炒饭"),
        "购物" to listOf("游戏鼠标", "咖啡机", "手机壳", "火锅底料", "游戏手柄", "苹果手机充电器",
            "咖啡豆", "流量计", "数码电器", "天猫超市-日用品", "蓝牙耳机"),
        "交通" to listOf("停车月卡", "高速公路通行费", "ETC扣费", "新能源充电费", "美团骑行卡",
            "地铁乘车码", "铁路客票", "机票预订", "打车费", "机场大巴车票", "火车票", "出租车费"),
        "居住" to listOf("水费", "电费", "居民燃气费", "物业管理费", "公寓房租", "酒店预订", "住宿费", "供暖费"),
        "通讯" to listOf("话费充值", "宽带续费", "手机流量包", "流量加油包", "固定电话费", "手机充值", "校园网费"),
        "医疗" to listOf("医院门诊缴费", "布洛芬缓释胶囊", "住院押金", "感冒药", "线上问诊", "门诊挂号费"),
        "教育" to listOf("学杂费", "考研课程", "英语教材", "考试报名费", "课后服务费", "学校教材费"),
        "娱乐" to listOf("腾讯充值中心-QQ会员充值", "电影票", "游戏点券", "美团-景区门票", "喜剧演出票",
            "视频会员连续包月", "游泳馆年卡", "网易云音乐黑胶会员", "腾讯视频月卡"),
        "人情" to listOf("婚庆礼金", "生日礼物", "鲜花花束", "礼品卡", "份子钱", "公益捐款"))
    for ((category, names) in items) for (name in names) {
        purchase("商品说明：$name", category, basis = "商品")
        purchase("商品\n$name\n付款方式：交通银行信用卡", category, basis = "商品")
        purchase("商家名称：甲乙科技有限公司\n订单标题：$name", category, "甲乙科技有限公司", basis = "商品")
        purchase("商品名称：$name\n猜你喜欢\n商品名称：电影票", category, basis = "商品")
    }
    for ((text, category) in mapOf(
        "交通出行" to "交通", "餐饮美食" to "餐饮", "服饰装扮" to "购物", "医疗健康" to "医疗",
        "文化教育" to "教育", "休闲娱乐" to "娱乐", "通信" to "通讯", "住房" to "居住", "人情往来" to "人情",
        "爱车养车" to "交通", "文化休闲" to "娱乐", "运动健身" to "娱乐", "家居家装" to "购物", "宠物" to "购物",
        "运动户外" to "购物", "日用百货" to "购物", "数码电器" to "购物", "母婴亲子" to "购物", "酒店旅游" to "居住"
    )) purchase("账单分类：$text", category, basis = "账单分类")
    purchase("交易分类：充值缴费\n商品说明：天然气费", "居住", basis = "商品")
    purchase("交易分类：酒店旅游\n商品说明：高铁票", "交通", basis = "商品")
    purchase("交易分类：宠物\n门店名称：爱心宠物医院", "医疗", "爱心宠物医院", basis = "商户")
    purchase("商户类别：消费\n账单分类：餐饮美食\n商品说明：露营咖啡机", "购物", basis = "商品")

    purchase("商户名称：上海拉扎斯信息科技有限公司\n门店名称：永辉超市", "购物", "永辉超市", basis = "商户")
    purchase("商户全称：北京三快在线科技有限公司\n子商户简称：益丰大药房", "医疗", "益丰大药房")
    purchase("商户名称：美团\n商品说明：电影票", "娱乐", "美团", basis = "商品")
    purchase("实际商家：小象超市\n交易对方：美团外卖\n商品说明：水果生鲜", "购物", "小象超市")
    purchase("商家名称：永辉超市\n商品信息：移动话费充值", "通讯", "永辉超市")
    purchase("商户名称：国家电网\n商品描述：电动车充电费", "交通", "国家电网")
    purchase("商品：生活缴费\n商户简称：中国联通", "通讯", "中国联通")
    purchase("收款方：罗森便利店 付款方式：交通银行 储蓄卡 商品说明：宽带续费", "通讯", "罗森便利店")
    purchase("商户\n名称\n肯德基\n收单\n机构\n交通银行", "餐饮", "肯德基")
    purchase("商品\n说明\n话费充值\n付款\n方式\n零钱", "通讯")
    purchase("收钱吧·测试咖啡店", "餐饮", "测试咖啡店")
    purchase("财付通-银联商务-益丰大药房", "医疗", "益丰大药房")
    purchase("交易对方：支付宝-星巴克", "餐饮", "星巴克")
    purchase("Merchant Name: Starbucks\nProduct: 视频会员", "娱乐", "Starbucks")
    purchase("商家名称：罗森便利店\n商品说明：电影票\n商品说明：高速公路通行费", "其他", "罗森便利店", basis = "未知")
    purchase("门店名称：益丰大药房\n门店名称：瑞幸咖啡", "其他", basis = "未知")
    purchase("商品标题：地铁票、酒店住宿", "其他", basis = "未知")
    purchase("商品说明：奶茶＋鲜花", "其他", source = "美团", basis = "未知")
    purchase("商品说明：电影票\n商品说明：可乐奶茶", "其他", basis = "未知")
    purchase("商品说明：汉堡+薯条+奶茶", "餐饮", basis = "商品")
    purchase("商品信息：生活缴费+中国移动话费充值", "通讯", basis = "商品")
    purchase("商户名称：美团闪购", "购物", "美团闪购", basis = "平台")
    purchase("商户名称：美团闪购\n商品信息：鲜花花束", "人情", "美团闪购", basis = "商品")
    purchase("商户名称：淘宝闪购\n商品信息：游戏手柄", "购物", "淘宝闪购", basis = "商品")
    purchase("商户名称：携程旅行\n商品说明：汽车租金", "交通", "携程旅行", basis = "商品")
    purchase("商户名称：瑞幸咖啡 已优惠¥2.30 订单金额¥20.50", "餐饮", "瑞幸咖啡")
    purchase("商户经营名称：随心食堂\n收单机构：银联商务", "餐饮", "随心食堂")
    purchase("交易商户：高德打车\n交易摘要：高速公路通行费", "交通", "高德打车", basis = "商品")
    purchase("付款给：罗森便利店，订单金额：￥18.20", "购物", "罗森便利店")
    purchase("收款方：星巴克\n收货地址：门店名称：京东大药房", "餐饮", "星巴克")
    purchase("支付渠道：支付宝\n商户简称：猫眼", "娱乐", "猫眼")
    purchase("网易云", "娱乐", "网易云")

    // MCC 必须有可靠的字段归属，银联商户号只接受 15 位的完整、明确字段。
    for ((code, category) in mapOf(
        "5812" to "餐饮", "5814" to "餐饮", "5411" to "购物", "4111" to "交通", "4121" to "交通",
        "4900" to "居住", "7011" to "居住", "4814" to "通讯", "5912" to "医疗", "8062" to "医疗",
        "5942" to "教育", "8220" to "教育", "7832" to "娱乐", "5992" to "人情"
    )) {
        for (label in listOf("MCC:", "mcc码：", "商户类别码\n", "商户类别代码（MCC）：", "商户类别：")) {
            purchase("$label$code", category, basis = "商户类别码")
        }
        purchase("银联商户号：1234567" + code + "1234", category, basis = "商户类别码")
        purchase("商户编号\n1234567" + code + "1234", category, source = "云闪付", basis = "商户类别码")
        for (label in listOf("订单号", "银行卡", "商户号", "交易号", "收款账号")) {
            purchase("$label：1234567" + code + "1234", "其他")
        }
    }
    purchase("商户类别码：５８１２", "餐饮", basis = "商户类别码")
    purchase("商户类别码：5812 餐饮", "餐饮", basis = "商户类别码")
    purchase("银联卡特约商户编号：123-4567-5812-1234", "餐饮", basis = "商户类别码")
    purchase("银联商户代码：123 4567 5812 1234", "餐饮", basis = "商户类别码")
    purchase("MCC:5812\n商品说明：机动车停车费", "交通", basis = "商品")
    purchase("银联商户号：123456758121234\nMCC:5411", "购物", basis = "商户类别码")
    purchase("商户名称：瑞幸咖啡\nMCC：5411", "餐饮", "瑞幸咖啡")
    for (text in listOf(
        "MCC：6011", "MCC：58120", "MCC：05812", "MCC：9999", "MCC：5812/5411", "MCC：58**",
        "银联商户号：12345675812123", "银联商户号：1234567581212345", "商户号：5812", "5812", "交易编号：2026123012306999",
        "收款人：王小明", "收款方：小张", "支付给：李某", "交易对方：**明", "收款人：咖啡色的雨", "向小王付款",
        "收款方：13812345678", "商家名称：18888888888", "收单机构：财付通支付科技有限公司",
        "支付方式：交通银行储蓄卡（1234）", "收单机构\n上海交通银行", "支付机构：支付宝（中国）网络技术有限公司",
        "服务商：瑞幸咖啡", "收款方：银联商务", "商户名称：拉卡拉支付股份有限公司", "银行卡：交通银行",
        "收货地址\n深圳大学第一附属医院", "配送地址：地铁站旁肯德基", "交易备注：瑞幸咖啡", "付款人：小明的咖啡店",
        "优惠券：瑞幸咖啡", "猜你喜欢\n京东大药房", "支付有优惠\n商品说明：话费充值", "会员推荐\n推荐商品：美团单车",
        "返回商家\n小明", "联系商家", "订单号：KFC12345678", "支付时间：2026-7-11 18:40", "时间：2026-07-11 12:30",
        "财付通支付科技有限公司", "支付宝", "微信支付", "云闪付", "尾号12306", "收单机构：瑞幸咖啡有限公司",
        "备注：商品说明：话费充值", "买家留言\n商家名称：星巴克", "收货地址\n门店名称：肯德基", "渠道商商户名称：京东",
        "交易单号：MCC5812", "订单号：ABCMCC5812", "交易编号：MCC1234", "商户类别码：12306",
        "交易类型：5812", "账单分类：5812", "商品分类：12306", "消费类型：5411",
        "账单分类：充值缴费", "账单分类：生活服务", "账单分类：美容美发"
    )) purchase(text, "其他", basis = "未知")

    // 完整链路还需由原解析器确认成交、金额和方向。
    for ((details, expected) in mapOf(
        "商户简称：国家电网\n商品：新能源汽车充电费" to "交通", "商家名称：天猫\n商品标题：电话费" to "通讯",
        "收款方：支付宝-瑞幸咖啡" to "餐饮", "订单标题：美团-电影票" to "娱乐", "MCC：5912" to "医疗"
    )) {
        val result = PaymentParser.parseScreen("com.tencent.mm", "付款成功\n¥12.30\n$details")
        verify(result?.category == expected && result.type == 0 && result.amount == 12.3, "integration: $details → $result")
        for (state in listOf("待支付", "支付失败", "交易取消", "正在支付")) {
            verify(PaymentParser.parseScreen("com.tencent.mm", "$state\n¥12.30\n$details") == null, "invalid $state / $details")
        }
    }
    val supported = setOf("购物", "餐饮", "交通", "娱乐", "教育", "医疗", "居住", "通讯", "人情", "其他")
    val random = kotlin.random.Random(84)
    val pieces = listOf("商户名称", "商户号", "收单机构", "店铺", "收款方", "备注", "交通银行", "商品说明", "小明", "手机壳",
        "美团", "商家", "项目名称", "\n", "：", "\t", "MCC", "12306", "7-11", "商户类别码", "收费", "喜茶", "支付成功", "☕", "\u0000")
    repeat(1000) {
        val sample = buildString { repeat(random.nextInt(30)) { append(pieces.random(random)) } }
        val result = Merchant.infer(sample, "微信")
        verify(result.category in supported && (result.guessed == (result.category != "其他")) &&
            (result.merchant == null || result.merchant.length in 2..40), "invalid result $result")
    }
    check(failures.isEmpty()) { failures.take(60).joinToString("\n") + "\n" + failures.size + " failed of $checks" }
    println("Merchant classification: $checks checks passed")
}
