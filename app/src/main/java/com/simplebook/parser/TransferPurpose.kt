package com.simplebook.parser

/** 调用方须先确认转出。只返回用途类别，不读取收款人、金额或其它自由文本。 */
internal object TransferPurpose {
    private val label = Regex("""^(?:转[账帐]|汇款)(?:说明|备注|用途|附言|事由)\s*[：:]?\s*(.*)$""")
    private val spacing = Regex("""[\s　]+""")
    private val split = Regex("""[、，,；;+/／＋和及与]""")
    private val prefix = Regex(
        """^(?:AA制?|分摊|平摊|上月|本月|当月|下月|上个月|这个月|今天|昨天|昨晚|""" +
            """(?:20\d{2}年)?(?:0?[1-9]|1[0-2]|[一二三四五六七八九十]|十[一二])月份?)""")
    private val suffix = Regex("""(?:\(AA\)|（AA）|AA制?|分摊|平摊)$""")

    // 转给个人时不按品牌或局部词猜测。只允许完整且具体的短语进入既有消费词表。
    private val purposes = (
        "房租 房租水电 房租水电费 房租费 住房租金 房屋租金 水电费 水费 电费 物业费 燃气费 暖气费 住宿费 " +
        "饭费 餐费 伙食费 早餐 午餐 晚餐 夜宵 宵夜 外卖餐费 火锅 烧烤 奶茶 咖啡 " +
        "车费 打车费 拼车费 停车费 出租车费 租车费 油费 过路费 高速费 充电费 火车票 机票 交通费 " +
        "地铁票 公交车票 地铁费 公交费 地铁车费 公交车费 高铁票 动车票 汽车票 船票 过桥费 通行费 " +
        "医疗费 医药费 药费 挂号费 住院费 门诊费 体检费 诊疗费 买药 " +
        "学费 学杂费 培训费 教材费 书费 课时费 考试费 保教费 话费 话费充值 手机话费 宽带费 流量费 网费 通讯费 " +
        "礼金 随礼 份子钱 结婚礼金 婚礼随礼 生日礼物 生日礼金 贺礼 " +
        "购物 购物款 购物费 买菜 买菜钱 日用品 生活日用品 超市购物 电影票 演唱会门票 游戏充值 健身卡 观影票"
    ).split(' ').toSet()

    private fun resolve(part: String): String? {
        var value = suffix.replaceFirst(part, "")
        repeat(2) { value = prefix.replaceFirst(value, "") }
        if (value in purposes) return MerchantVocabulary.match(value)?.category
        return when (value) {
            "居住", "餐饮", "交通", "医疗", "教育", "通讯", "人情", "娱乐" -> value
            "水电", "水电煤", "水电燃气", "租房款" -> "居住"
            "吃饭", "饭钱", "聚餐", "外卖", "午饭", "晚饭", "早饭" -> "餐饮"
            "打车钱", "车钱", "路费" -> "交通"
            "看病钱", "看病费" -> "医疗"
            "补课费", "家教费" -> "教育"
            "结婚随份子", "随份子", "压岁钱" -> "人情"
            "买衣服", "衣服钱", "网购", "生活用品" -> "购物"
            "KTV", "KTV费用", "唱歌费" -> "娱乐"
            else -> null
        }
    }

    fun category(text: String): String? {
        if (text.length > 8000) return null
        val lines = text.lineSequence().map { it.trim() }.iterator()
        var category: String? = null
        while (lines.hasNext()) {
            val field = label.matchEntire(lines.next()) ?: continue
            val raw = field.groupValues[1].ifEmpty { if (lines.hasNext()) lines.next() else return null }
            if (raw.isEmpty() || raw.length > 48) return null
            val value = raw.replace(spacing, "").uppercase().replace('Ａ', 'A')
            // 多项用途必须逐项明确且指向同一类。人名、借还款、否定句和金额均不在白名单。
            for (part in split.split(value)) {
                val next = resolve(part) ?: return null
                if (category != null && category != next) return null
                category = next
            }
        }
        return category
    }
}
