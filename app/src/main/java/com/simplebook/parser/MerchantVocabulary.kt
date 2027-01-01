package com.simplebook.parser

/**
 * 只讨论消费用途，不判断成交、金额和方向。条目都对应已有的支出分类。
 * 品牌可独立作为店名。业务词和具体用途只用来分类，绝不把商品原文写进备注。
 */
internal object MerchantVocabulary {
    private enum class Kind { BRAND, SCENE, PURPOSE }
    private data class Word(val text: String, val category: String, val kind: Kind)
    data class Match(val category: String, val hasBrand: Boolean, val specific: Boolean)

    // 按首字索引，避免每一行都逐个扫描全部关键词。同一位置的长词优先，
    // 例如「充电费」不再命中「电费」，「游戏手柄」也不会命中「游戏」。
    private val index = buildList {
        fun addTerms(category: String, brands: String, scenes: String, purposes: String) {
            fun words(text: String, kind: Kind) {
                for (term in text.split(' ')) if (term.isNotEmpty()) add(Word(term, category, kind))
            }
            words(brands, Kind.BRAND)
            words(scenes, Kind.SCENE)
            words(purposes, Kind.PURPOSE)
        }
        addTerms("餐饮",
            "肯德基 kfc 麦当劳 mcdonald 金拱门 瑞幸 luckin 星巴克 starbucks 喜茶 奈雪的茶 蜜雪冰城 茶百道 古茗 " +
                "霸王茶姬 沪上阿姨 库迪 咖世家 汉堡王 burgerking 华莱士 德克士 必胜客 pizzahut 达美乐 沙县小吃 " +
                "兰州拉面 海底捞 呷哺呷哺 老乡鸡 真功夫 塔斯汀 西贝莜面村 和府捞面 吉野家 杨国福 杨铭宇 " +
                "张亮麻辣烫 绝味鸭脖 周黑鸭 紫燕百味鸡 巴比馒头 茶颜悦色 书亦烧仙草 茉莉奶白 益禾堂 甜啦啦 " +
                "coco都可 柠季 幸运咖 好利来 鲍师傅 泸溪河 拼好饭 七鲜小厨 茶话弄 茶理宜世 茉酸奶 面包新语 正新鸡排 海伦司",
            "餐饮 餐厅 食堂 饭堂 餐馆 饭馆 饭店 酒楼 酒家 餐吧 大排档 小吃 小厨 早餐 早点铺 早点店 午餐 晚餐 宵夜 " +
                "夜宵 快餐 美食 堂食 烧烤 烤肉 烤鸭 烤鱼 自助餐 火锅 串串香 麻辣烫 麻辣香锅 冒菜 面馆 面庄 " +
                "面店 拉面 牛肉面 拌面 炒面 米线 米粉 螺蛳粉 粉店 粉馆 肠粉 煎饼 饺子 水饺 馄饨 包子 馒头 " +
                "小笼包 馅饼 粥铺 粥店 鸡公煲 煲仔饭 黄焖鸡 盖浇饭 盖饭 炒饭 简餐 轻食 西餐 中餐 寿司 料理 蔬菜沙拉 " +
                "烤串 炸鸡 汉堡 披萨 三明治 烘焙 蛋糕 糕点 面包店 面包房 甜品 甜点 鲜花饼 冰淇淋 冰激凌 " +
                "茶饮 奶茶 果茶 茶馆 茶楼 咖啡 拿铁 美式咖啡 鲜榨果汁 现制饮品 饮品店 豆浆店 肯悦咖啡 " +
                "面食 烤冷面 烤红薯 烤肠 卤味 水煮鱼 酸菜鱼 烤肉饭 牛杂 鸭脖 砂锅粥 酸辣粉 肉夹馍 羊肉汤 米饭快餐 " +
                "小酒馆 酸奶店 瓦罐汤 煲汤 瘦肉粥 小米粥 南瓜粥 早茶 酸奶碗 鸡蛋灌饼 糍粑 蛋挞 柠檬茶 " +
                "小笼 烧腊 猪脚饭 猪排饭 牛肉饭 卤肉饭 豆花饭 鸡排 鸡肉卷 炸酱面 热干面 刀削面 麻辣拌",
            "餐费 饭费 伙食费 点餐 订餐 餐补消费 食堂消费 食堂充值 饭卡充值 就餐 餐饮美食 餐饮服务 " +
                "外卖订单 外卖餐费 餐饮外卖 京东外卖 外卖点餐 堂食套餐 双人餐 单人餐 工作餐 盒饭")
        addTerms("购物",
            "苏宁易购 国美电器 永辉 大润发 盒马 山姆会员 山姆超市 名创优品 小米商城 华为商城 屈臣氏 沃尔玛 " +
                "walmart wal-mart 家乐福 罗森 便利蜂 美宜佳 7-11 7-eleven 7eleven seven-eleven applestore " +
                "苹果商店 全家便利 familymart 朴朴 叮咚买菜 美团优选 美团买菜 多多买菜 小象超市 麦德龙 开市客 " +
                "costco 胖东来 华润万家 物美超市 联华超市 世纪联华 永旺超市 天猫超市 七鲜超市 钱大妈 红旗连锁 " +
                "百果园 鲜丰水果 零食很忙 赵一鸣零食 良品铺子 来伊份 三只松鼠 好特卖 无印良品 宜家家居 " +
                "优衣库 uniqlo 海澜之家 安踏体育 迪卡侬 得物商城 唯品会",
            "超市 商超 便利店 便利商店 便利超市 小卖部 商行 商贸 生鲜 买菜 菜场 菜市场 农贸市场 水果 蔬果 " +
                "蔬菜 鲜果 粮油 肉铺 副食 零食 食品店 食杂店 烟酒 百货 商场 购物 服装 服饰 鞋帽 鞋店 箱包 " +
                "女装 男装 童装 母婴 玩具 杂货 日用品 日用百货 零售 美妆 化妆品 护肤 家电 电器 家具 家居 " +
                "家纺 五金 珠宝 饰品 手机店 手机专卖 数码 电脑城 电子产品 文创店 宠物用品 " +
                "生活用品 日化用品 清洁用品 洗护用品 厨房用品 厨具 餐具 卫浴用品 茶叶 文创周边",
            "美团闪购 服饰装扮 日用消费 日用家居 数码电器 手机壳 手机膜 手机配件 充电线 数据线 充电器 充电头 " +
                "充电宝 移动电源 蓝牙耳机 无线耳机 电竞鼠标 游戏鼠标 游戏手柄 游戏键盘 游戏本 咖啡杯 " +
                "咖啡机 咖啡豆 咖啡粉 速溶咖啡 咖啡色 面包机 火锅底料 电火锅 电饭锅 流量计 礼品包装 " +
                "健身器材 游戏主机 游戏耳机 游戏显卡 游戏机套装 电影周边 运动鞋 篮球鞋 运动服 运动裤 骑行头盔 骑行服 骑行装备 护具 乐器配件 化妆工具 家用电器 " +
                "抽纸 纸巾 卫生纸 湿巾 洗发水 护发素 沐浴露 洗衣液 洗衣粉 洗洁精 牙膏 牙刷 婴儿奶粉 纸尿裤 猫粮 狗粮 " +
                "电饭煲 微波炉 空气炸锅 电水壶 保温杯 筷子套装 餐具套装 刀具套装 茶具套装 冲剂礼盒 茶叶礼盒 坚果礼盒 衣柜 鞋柜 书柜 书桌 平板电脑 笔记本电脑 " +
                "矿泉水整箱 整箱矿泉水 快递费 寄件费 快递运费 调味品 模具 咖啡器具 咖啡滤纸")
        addTerms("交通",
            "滴滴出行 滴滴快车 滴滴专车 滴滴打车 滴滴代驾 滴滴青桔 铁路12306 12306 中石化 中石油 中国石化 " +
                "中国石油 中海油 哈啰 青桔单车 高德打车 高德地图 曹操出行 首汽约车 t3出行 美团单车 美团打车 " +
                "美团骑行 花小猪 嘀嗒出行 如祺出行 享道出行 哈啰出行 神州租车 一嗨租车 京东养车 途虎养车 " +
                "特来电 星星充电 小桔充电 羊城通 深圳通 武汉通 天府通 岭南通 八达通 北京一卡通 上海交通卡 " +
                "国航机票 南方航空 东方航空 春秋航空 海南航空 中国国航 哈罗单车 松果出行",
            "交通出行 公共交通 城市交通 出行服务 轨道交通 地铁 公交 巴士 高铁 铁路 机票 航空 火车票 城际列车 " +
                "汽车票 客运站 客运中心 长途客运 渡轮 轮渡 船票 打车 加油 停车 顺风车 网约车 单车 骑行 " +
                "乘车 出租车 出租汽车 代驾 租车 洗车 汽修 汽车维修 汽车服务 养车 充电桩 充电站 高速公路 " +
                "机场大巴 城际大巴 长途大巴 有轨电车 轻轨 磁悬浮列车",
            "交通费 交通卡 乘车码 公交卡 地铁票 车票 车费 行程费 出行费 打车费 车资 租车费 汽车租金 " +
                "过路费 路桥费 过桥费 高速费 通行费 etc扣费 etc缴费 etc代扣 etc充值 etc通行 停车费 停车缴费 停车收费 " +
                "停车月卡 车位费 车位租金 加油费 油费 汽油 柴油 汽车充电 充电费 新能源充电 充换电 电瓶车充电 " +
                "电动车充电 电动自行车充电 共享单车 骑行卡 共享电单车 道路运输 铁路客票 爱车养车 " +
                "通勤月票 通勤车费 卧铺票 动车票 客运车票 大巴票 轻轨票")
        addTerms("居住",
            "国家电网 南方电网 国网电力 自来水公司 中国燃气 华润燃气 如家酒店 汉庭酒店 全季酒店 华住会 " +
                "亚朵酒店 锦江之星 格林豪泰 维也纳酒店 希尔顿 万豪酒店 洲际酒店 首旅如家 宜必思酒店 自如租房",
            "供电局 供电公司 电力公司 水务 燃气 物业 供暖 供热 保洁 家政 生活缴费 住宿 酒店 宾馆 民宿 " +
                "住房 居住 租房 青年旅舍 客栈 旅馆 旅店 青旅 公寓 客房 房屋租赁",
            "水费 电费 煤气费 天然气费 燃气费 暖气费 取暖费 供暖费 供热费 物业费 物管费 物业管理费 " +
                "房租 住宅租金 住房租金 房屋租赁费 房费 住宿费 宿舍费 订房 酒店预订 房间预订 房屋租金 家政服务 开锁服务 " +
                "整租 合租房 房屋维修 房屋维护 小区卫生费 住宅卫生费 垃圾清运费 水电缴费 水电充值")
        addTerms("通讯",
            "中国移动 中国联通 中国电信 中国广电 移动通信 联通营业厅 电信营业厅 移动营业厅",
            "流量包 流量费 手机流量 国内流量 宽带 移动通讯 移动网络 固定电话 通信服务 电信服务 校园网 " +
                "网络运营商 手机营业厅",
            "话费 通话费 电话费 通信费 通讯费 流量充值 流量加油包 网络费 网费 宽带费 宽带续费 固话费 " +
                "手机充值 移动充值 联通充值 电信充值 手机缴费 话费充值 通信缴费 宽带充值 移动缴费 联通缴费 电信缴费 " +
                "手机费 手机月租 手机套餐 电话套餐 套餐话费 流量套餐 通话套餐 移动套餐 联通套餐 电信套餐 宽带套餐 通信套餐 通讯套餐")
        addTerms("医疗",
            "益丰大药房 老百姓大药房 大参林 一心堂 京东健康 阿里健康 北京同仁堂 同仁堂 国大药房 海王星辰 " +
                "美团买药 叮当快药 平安好医生 好大夫在线 丁香医生 1药网",
            "药房 药店 药品 买药 医药 医疗 挂号 门诊 诊所 体检 卫生院 医院 卫生服务中心 卫生室 口腔科 " +
                "牙科 牙医 口腔医院 眼科 耳鼻喉 中医馆 医务室 疾控中心 妇幼保健院 药铺 药局 药业 购药 " +
                "处方药 疫苗接种 问诊 诊疗 急诊 住院 检验科 中药饮片 中成药 牙齿矫正 口腔正畸",
            "挂号费 诊疗费 医疗费 检查费 核磁检查 心电图检查 核磁共振 影像检查 超声检查 门诊缴费 医保缴费 医保自付 住院费 住院押金 药费 药品费 " +
                "医疗健康 在线问诊 感冒药 布洛芬 对乙酰氨基酚 阿莫西林 止痛药 退烧药 医用口罩 血压计 血糖仪")
        addTerms("教育",
            "作业帮 猿辅导 新华书店 微信读书 学而思 新东方教育 粉笔教育 网易有道 当当图书",
            "书店 书城 课本 课程 慕课 考研 培训 驾校 教育 学校 学院 大学 中学 小学 幼儿园 教材 图书 " +
                "托管班 书院 教辅 书籍 收费自习室 学习班 文具 练习册 网课 网校 城市书房",
            "学费 学杂费 学费缴纳 培训费 保教费 课时费 课后服务费 教材费 书费 书本费 课本费 课业费 考试费 考试报名 驾考 " +
                "教育培训 教育缴费 教育学习 知识付费 视频课程 在线课程 课程购买")
        addTerms("娱乐",
            "腾讯视频 爱奇艺 iqiyi 优酷 哔哩哔哩 bilibili 网易云音乐 qq音乐 王者荣耀 原神 腾讯游戏 网易游戏 " +
                "猫眼电影 淘票票 大麦网 芒果tv 咪咕视频 酷狗音乐 喜马拉雅fm 米哈游 英雄联盟 和平精英 " +
                "万达影城 横店影视 方特欢乐世界 迪士尼乐园 环球影城",
            "电影 影院 影城 游戏 ktv 剧本杀 健身 演唱会 演出票 游乐园 娱乐 剧院 剧场 音乐节 网吧 网咖 " +
                "电竞 台球 游泳馆 羽毛球馆 篮球馆 运动场馆 体育场馆 卡拉ok 密室逃脱 桌游 足浴 按摩 " +
                "休闲会所 动物园 博物馆 水族馆 景区 游乐场 主题公园 乒乓球馆 桌球厅 桌球馆",
            "电影票 观影票 演出门票 展览门票 景点门票 公园门票 景区门票 滑雪场 击剑馆 溜冰场 游泳池门票 入场券 视频会员 音乐会员 " +
                "大会员 会员点播 游戏充值 游戏点券 游戏点卡 qq会员 qq超级会员 影视会员 " +
                "数字娱乐 文化休闲 休闲娱乐 场馆预订 健身卡 动漫会员 音乐会门票 话剧门票 舞台剧门票 " +
                "羽毛球场地费 篮球场地费 足球场地费")
        addTerms("人情",
            "花加 花礼网",
            "婚庆 婚礼 礼物 鲜花 花店 花艺 花束 人情 伴手礼",
            "随礼 份子钱 礼金 婚宴 喜宴 贺礼 生日礼物 生日礼品 节日礼品 新婚礼品 送礼 礼品卡 人情往来 爱心捐赠 公益捐款")
    }.groupBy { it.text.first() }.mapValues { (_, words) -> words.sortedByDescending { it.text.length } }

    // 只返回需要看原图复核的候选，不能据此补齐或替换商家文字。
    private val names by lazy {
        index.values.flatten().filter { it.kind == Kind.BRAND && it.text.length in 3..8 }
            .map { it.text }.plus("永辉超市").distinct().groupBy(String::length)
    }

    fun visualCandidates(value: String): List<String> {
        if (value.length !in 3..8 || exactBrand(value) || value.any { !it.isLetter() }) return emptyList()
        return names[value.length].orEmpty().filter { name ->
            val same = value.indices.count { value[it] == name[it] }
            same >= 2 && same >= name.length - 2
        }.sortedByDescending { name -> name.indices.count { value[it] == name[it] } }.take(4)
    }

    fun exactBrand(value: String) = value.isNotEmpty() &&
        index[value.first()]?.any { it.kind == Kind.BRAND && it.text == value } == true

    // 不让英文缩写命中流水字符串，或把日期 2026-07-11 当成便利店。
    private fun Word.validAt(value: String, pos: Int): Boolean {
        if (!value.startsWith(text, pos)) return false
        val before = value.getOrNull(pos - 1)
        val after = value.getOrNull(pos + text.length)
        if (text[0] in 'a'..'z' && before != null && before in 'a'..'z') return false
        // 避免跨词边界的短词覆盖前面已识别的业务，如“套餐费”“手机流量加油包”。
        if ((text == "餐费" && before == '套') || (text == "加油" && after == '包')) return false
        if (text == "网费" && before == '上' && ("网吧" in value || "网咖" in value || "电竞馆" in value)) return false
        if (text == "小笼" && after != null && after !in "馆店铺") return false
        // 让后面的完整商品继续参与匹配，如“汽车充电器”中的“充电器”。
        if (after != null && after in "线器宝头" && text.endsWith("充电")) return false
        if (after == '计' && text.endsWith("流量")) return false
        if (after == '包' && text.endsWith("礼品") && value.startsWith("包装", pos + text.length)) return false
        if (text == "7-11" || text == "12306") {
            if (before?.isDigit() == true || after?.isDigit() == true) return false
            if (text == "7-11" && (before == '-' || after == '-')) return false
        }
        return true
    }

    // 同一名称取最后的实际业务，例如「大学附属医院食堂」「超市停车场」。
    // 地点后缀只用于区分分店，不改变主营业务。
    private val location = Regex("(?:大学|学院|医院|学校|地铁站|高铁站|火车站|公交站|机场|酒店|超市)(?:分店|店)$")
    fun match(value: String): Match? {
        val site = location.find(value)?.range?.first ?: value.length
        var position = 0
        var result: Word? = null
        var branded = false
        while (position < value.length) {
            if (position >= site && result != null) break
            val hit = index[value[position]]?.firstOrNull { it.validAt(value, position) }
            if (hit == null) {
                position++
                continue
            }
            if (hit.kind == Kind.BRAND) branded = true
            result = hit
            position += hit.text.length
        }
        return result?.let { Match(it.category, branded, it.kind == Kind.PURPOSE) }
    }

    // 只采用通常含义明确的商户类别码子集。银行、汇兑、证券、综合服务等编码不能推导消费用途。
    // 对照 https://www.visa.com/vcom-assets/content/dam/VCOM/download/merchants/visa-merchant-data-standards-manual.pdf
    fun mcc(code: String): String? = when (code) {
        "5462", "5811", "5812", "5813", "5814" -> "餐饮"
        "5310", "5311", "5331", "5399", "5411", "5422", "5441", "5451", "5499", "5611", "5621", "5631",
        "5641", "5651", "5661", "5691", "5699", "5712", "5722", "5732", "5944", "5945", "5977", "5995" -> "购物"
        "4011", "4111", "4112", "4121", "4131", "4511", "4784", "4789", "5541", "5542", "5552", "7512",
        "7523", "7538", "7542" -> "交通"
        "4900", "6513", "7011" -> "居住"
        "4814" -> "通讯"
        "4119", "5912", "8011", "8021", "8031", "8041", "8042", "8049", "8050", "8062", "8071", "8099" -> "医疗"
        "5942", "8211", "8220", "8241", "8244", "8249", "8299", "8351" -> "教育"
        "5816", "7832", "7911", "7922", "7929", "7932", "7933", "7991", "7994", "7996", "7997", "7998" -> "娱乐"
        "5992" -> "人情"
        else -> null
    }
}
