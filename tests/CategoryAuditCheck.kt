import com.simplebook.parser.MerchantClassifier
import com.simplebook.parser.TransferPurpose

/** 分类专项回归。仅对已确认的消费和转出进行判断，不参与确认交易或金额。 */
fun main() {
    var checks = 0
    fun purchase(details: String, category: String, shop: String? = null, basis: String? = null) {
        val result = MerchantClassifier.infer("支付成功\n¥17.59\n$details", "微信")
        check(result.category == category && result.guessed == (category != "其他") &&
            result.merchant == shop && (basis == null || result.basis == basis)) {
            "$details -> $result, expected $category / $shop / $basis"
        }
        checks++
    }

    // 具体商品优先于平台和商户。商品名不应被当成商家名。
    val items = mapOf(
        "餐饮" to "瓦罐汤 烧腊饭 柠檬茶 猪脚饭 皮蛋瘦肉粥 鸡肉卷套餐 蛋挞 炸酱面 豆花饭 麻辣拌",
        "交通" to "通勤月票 机场大巴 有轨电车 火车卧铺票 电动自行车充电 动车票 加油费",
        "居住" to "整租月租金 房屋维修费 居民水电缴费 小区卫生费",
        "购物" to "厨房用品 纸巾抽纸 婴儿奶粉 猫粮 洗发水 洗衣液 湿巾 电饭煲 平板电脑 保温杯 快递寄件费 " +
            "咖啡滤纸 迷你火锅底料 蛋挞模具 饺子模具 电动牙刷 汽车充电线 电动自行车充电器 节日礼品包装 手机流量计",
        "医疗" to "中药饮片 牙齿矫正 口腔正畸 处方药",
        "娱乐" to "音乐会门票 动漫会员 桌球厅 羽毛球场地费 网吧上网费 网咖包时上网费 电竞馆上网费",
        "通讯" to "手机套餐费 宽带套餐费 手机流量加油包 国内流量加油包 电信缴费 手机费用 上网费",
        "教育" to "在线网课 城市书房 网校课程",
        "人情" to "节日礼品 新婚礼品")
    for ((category, titles) in items) for (item in titles.split(' ')) {
        purchase("商品说明：$item", category, basis = "商品")
        purchase("商家名称：美团\n商品名称\n$item", category, "美团", "商品")
    }
    purchase("商品名称：套餐费", "其他")
    purchase("商品名称：加油包", "其他")
    purchase("商品名称：小笼子", "其他")
    purchase("商品名称：手机套餐费、午餐费", "其他")
    purchase("商品名称：洗衣液+洗发水", "购物")
    purchase("商品名称：网吧上网费\n商品说明：宽带费", "其他")
    purchase("商品说明：手机流量加油包\n猜你喜欢\n商家名称：附近加油站", "通讯")
    purchase("商品说明：宽带月费\n备注：网咖上网费", "通讯")
    purchase("商家名称：罗森便利店\n优惠券：祖传瓦罐汤", "购物", "罗森便利店")

    for ((shop, category) in mapOf("茶话弄" to "餐饮", "茶理宜世" to "餐饮", "面包新语" to "餐饮",
        "茉酸奶" to "餐饮", "正新鸡排" to "餐饮", "小城烧腊" to "餐饮", "江南小笼" to "餐饮",
        "街角小酒馆" to "餐饮", "松果出行" to "交通", "城市书房" to "教育")) {
        purchase("商户名称：$shop", category, shop, "商户")
    }

    // 门店信息可能携带联系方式或地址。只有明确的品牌、商铺才可成为店名。
    for (label in listOf("门店信息：", "店铺信息\n", "门店\n信息\n")) {
        purchase(label + "星巴克\n收单机构：银联商务", "餐饮", "星巴克")
        purchase(label + "晨光便利店", "购物", "晨光便利店")
        for (entry in listOf("小王", "小猫粮", "王小笼", "联系人：星巴克", "门店地址：附近便利店",
            "和平路35号星巴克", "尾号1234", "13612345678", "支付方式：银行卡", "收单机构：银联商务")) {
            purchase(label + entry, "其他")
        }
    }
    for (alias in listOf("柠檬茶", "小蛋挞", "一包湿巾", "小小笼", "烧腊饭", "中药饮片")) {
        purchase("收款人：$alias", "其他")
    }

    fun transfer(field: String, category: String?) {
        val actual = TransferPurpose.category("转账成功\n¥37.60\n$field")
        check(actual == category) { "$field -> $actual, expected $category" }
        checks++
    }
    for (ticket in listOf("地铁票", "动车票", "高铁票", "汽车票", "公交车票", "船票", "地铁费", "公交车费", "过桥费")) {
        transfer("转账用途：$ticket", "交通")
        transfer("汇款附言：AA" + ticket + "和出租车费", "交通")
        transfer("收款人：$ticket", null)
    }
    for (note in listOf("退地铁票", "不是地铁票", "公交车票+饭费", "帮小明买船票", "借款买高铁票", "动车票126元", "地铁票？")) {
        transfer("转账说明：$note", null)
    }
    println("Category audit: $checks checks passed")
}
