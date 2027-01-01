package com.simplebook.parser

import java.util.Locale

/** 金额、成交状态和收支方向由 PaymentParser 确认。这里只解释已经确认的消费。 */
internal object MerchantClassifier {
    data class Purchase(val merchant: String?, val category: String, val guessed: Boolean, val basis: String)

    private enum class Field { STORE, SHOP, PAYEE, ITEM, CATEGORY, MERCHANT_CATEGORY, MCC, MERCHANT_ID, TITLE, PRIVATE, IGNORE }

    // 同一行可包含多个字段。无障碍也可能把键和值拆成相邻几行。短标签只在行首匹配，
    // 防止把「返回商家」后的内容当成店名。忽略字段也必须消费它的值，尤其是地址和支付机构。
    private val fields = listOf(
        Field.MCC to "(?:商户(?:类别|分类|类型|行业)(?:代码|码)(?:[（(]?MCC[)）]?)?|" +
            "(?:商户类别|商户类型|商户)?[（(]?(?<![A-Za-z0-9])MCC(?:码|代码|CODE)?[)）]?)(?![A-Za-z])",
        Field.MERCHANT_ID to "(?:(?:中国)?银联卡?)?(?:特约)?商户(?:编号|代码|号)",
        Field.PRIVATE to "(?:收货|配送|送货|送餐|送达|服务|联系|账单|商家|商户|门店|店铺)地址|收货人|配送至|" +
            "手机号码?|电话号码?|付款人|附言|备注|留言|开票信息|发票抬头|物流信息|收货信息|联系人|收件人|详细地址",
        Field.IGNORE to "(?:收单|清算|支付|受理|收款服务)机构(?:名称|名)?|(?:支付|收单)?服务商(?:名称|名)?|渠道商商户名称|" +
            "(?:支付|付款|扣款|收款|交易|结算)(?:方式|渠道|银行|账户|账号|工具|时间|卡号|卡种)|" +
            "(?:商户|商家|门店|店铺|订单|交易|支付|经营|流水|业务|商品|产品|商家订单|商户订单|订单流水|交易流水)(?:编号|编码|订单号|单号|号码|号)|" +
            "(?:订单|交易|支付|付款|消费|扣款|实付|商品|应付|优惠)(?:金额|合计|总额|总价)|" +
            "订单(?=[：:])|银行卡|卡号|尾号|账户名|对方账号|^优惠券$|积分奖励|已优惠|已省|共优惠|共省|已节省|本单立减",
        Field.STORE to "(?:实际|特约|二级|子)商[户家](?:名称|简称|全称|名)?|(?:店铺|门店|店家|卖家|品牌|店面)(?:名称|名|简称|全称)|" +
            "商[户家]简称|^店名|^(?:店铺|门店|卖家)(?!订单|编号|单号|号|优惠|信息|详情|地址)",
        Field.SHOP to "收款(?:商户|商家|单位)(?:名称|简称|全称)?|(?:签约|交易|付款|支付|消费)?商[户家](?:经营名称|显示名称|名称|全称|名|信息)|" +
            "(?:交易|支付|消费|付款)商[户家](?=[：:]|$)|销售方名称|消费地点(?=[：:]|$)|" +
            "^商[户家](?!订单|编号|单号|号|类型|分类|类别|行业|优惠|服务|地址|详情|备注|收款|推荐)|" +
            "^Merchant(?:\\s*Name)?(?=\\s|[：:]|$)",
        // “门店信息”也可能展示联系人或地址，和收款方一样只采纳有品牌或店铺证据的名称。
        Field.PAYEE to "(?:门店|店铺)信息(?=[：:]|$)|收款人(?:姓名|名称)?|收款方(?:名称|简称|全称)?|对方户名|交易对方|交易对象|付款对象|收款对象|付款给|支付给",
        Field.ITEM to "(?:商品|产品|服务|项目|订单)(?:说明|名称|名|信息|描述|详情|明细|内容|标题)|" +
            "^(?:商品|产品)(?!总价|金额|折扣|价格|优惠|数量|推荐|类目|类别|分类)|(?:交易|消费|付款|支付)(?:说明|用途|内容|事由|项目)|" +
            "缴费(?:项目|内容|单位|类型)|充值(?:项目|内容|类型)|费用(?:类型|名称|项目)|交易摘要|^用途|^(?:Item|Product|Description)(?=\\s|[：:]|$)",
        Field.MERCHANT_CATEGORY to "商[户家](?:类型|分类|类别|类目|行业)",
        Field.CATEGORY to "(?:交易|消费|账单|商品|支付)(?:类型|分类|类别|类目|行业)|^分类(?=[：:]|$)|" +
            "^Category(?=\\s|[：:]|$)"
    )
    private val labels = Regex(fields.joinToString("|") { "(" + it.second + ")" }, RegexOption.IGNORE_CASE)
    private val splitLabel = Regex("(?m)^(商户|商家|收款|商品|交易|消费|门店|店铺|账单|支付|付款|收单)\\s*\\n" +
        "(名称|简称|全称|说明|描述|内容|信息|类别|分类|类型|方式|渠道|机构|方|单位|时间|编号|单号)(?=[：:]|$)")
    private val adSection = Regex(
        "猜你喜欢|为[你您]推荐|相关推荐|商家推荐|支付有优惠|支付后有礼|支付有礼|更多优惠|推荐商品|商品推荐|热门推荐|再来一单|" +
            "领券中心|更多好货|你可能还喜欢|你可能感兴趣|继续逛逛|大家还在买|看了又看|好货推荐|精选推荐|为[你您]精选"
    )
    private val irrelevant = Regex(
        "优惠|推荐|折扣|立减|奖励|抵扣|领券|代金券|抵用券|返现|补贴|红包|广告|促销|满减|赚积分|立即领取|可领取|邀请好友|" +
            "返回|查看|点击|跳转|进入|立即开通|去使用|去下单|去购买|去领取|去逛|去评价|联系商家|联系卖家|客服|订单编号|" +
            "电子发票|配送地址|订单地址|发票抬头|银行卡|储蓄卡|信用卡|借记卡|白条|花呗|零钱|余额|美团月付|亲属卡|亲情卡"
    )
    // 「收单机构」全部忽略。仅有「支付渠道-实际店名」这种明确分隔的标题才剥离前缀。
    private const val CHANNEL = "支付宝(?:[（(]中国[）)]网络技术有限公司)?|微信支付|财付通(?:支付科技有限公司)?|网银在线|" +
        "中国银联|银联商务|网联清算|云闪付|京东支付|美团支付|多多支付|抖音支付|翼支付|收钱吧|拉卡拉|乐刷|" +
        "通联支付|易宝支付|连连支付|合利宝|富友支付|快钱支付|扫呗|汇付天下|平安付|银盛支付|随行付"
    private val channelPrefix = Regex("^(?:(?:$CHANNEL)\\s*[-—–·•:：｜|/_*＊]+\\s*){1,3}")
    private val processor = Regex("$CHANNEL|支付公司|支付科技|支付服务|银行(?![路街])")
    private val paidTo = Regex("""向\s*(.{2,48}?)\s*(?:付款|支付|消费)""")
    private val decoration = Regex(
        """(?:支付|付款|扣款|扣费|交易|消费)(?:已)?(?:成功|完成)|实付(?:款|金额|合计)?|实际(?:付款|支付|扣款)(?:金额)?|""" +
            """(?:支付|付款|交易|扣款|消费)金额|[¥￥]\s*[\d,.]+|[\d,.]+\s*元"""
    )
    private val whitespace = Regex("""[\s\u00a0\u200b-\u200d\ufeff]+""")
    private val chineseSpace = Regex("""([一-龥])\s+(?=[一-龥])""")
    private val branch = Regex("""[（(][^（）()]{1,25}(?:店|站|分院|分部|分校|分馆|分行|分公司)[）)]$""")
    private val fullWidth = Regex("[Ａ-Ｚａ-ｚ０-９]")
    private fun simple(value: String): String = value.replace(fullWidth) { (it.value[0] - 0xfee0).toString() }
    private fun compact(value: String) =
        simple(value).replace(whitespace, "").replace(branch, "").lowercase(Locale.ROOT)
    private fun String.tidy() = trim(' ', '\t', ':', '：', '，', ',', '。', '✓', '√', '·', '｜', '|', '；', ';', '【', '】')

    // 综合平台、渠道和代收公司不得套用一条固定商家偏好；下属的具体业务/门店仍可单独记住。
    private val platformGroups = mapOf(
        "购物" to setOf("淘宝", "天猫", "京东", "拼多多", "闲鱼", "转转", "唯品会", "得物", "京东商城", "京东零售", "美团闪购",
            "手机淘宝", "淘宝网", "淘宝天猫", "天猫商城", "京东秒送", "京东到家", "上海寻梦信息技术有限公司",
            "北京京东世纪贸易有限公司", "浙江淘宝网络有限公司", "浙江天猫技术有限公司"),
        "餐饮" to setOf("美团", "美团外卖", "美团网", "饿了么", "淘宝闪购", "大众点评", "京东外卖",
            "北京三快在线科技有限公司", "北京三快科技有限公司", "上海拉扎斯信息科技有限公司"),
        "交通" to setOf("滴滴", "滴滴出行", "铁路12306", "12306", "携程", "携程旅行", "携程旅行网",
            "去哪儿", "去哪儿旅行", "去哪儿网", "同程", "同程旅行", "飞猪", "飞猪旅行", "高德", "哈啰")
    )
    private val platformNames = buildMap {
        for ((category, names) in platformGroups) for (name in names) put(name, category)
    }
    private val generic = setOf("微信", "支付宝", "云闪付", "截图导入", "手动", "微信转账", "支付宝转账", "微信支付",
        "美团平台", "美团优选", "电商平台", "外卖平台", "平台商户", "特约商户", "个人商户")
    fun isGeneric(name: String): Boolean {
        val key = compact(name)
        return key.isBlank() || key in generic || key in platformNames || processor.containsMatchIn(key)
    }
    private val shopping = Regex("淘宝|天猫|京东|拼多多|闲鱼|唯品会|商城|旗舰店|专卖店")
    private val dining = Regex("美团|饿了么|大众点评|外卖|淘宝闪购")
    private val travel = Regex("携程|去哪儿|同程|飞猪|滴滴出行|铁路12306")
    private fun platform(key: String): String? = platformNames[key] ?: when {
        dining.containsMatchIn(key) -> "餐饮"
        shopping.containsMatchIn(key) -> "购物"
        travel.containsMatchIn(key) -> "交通"
        else -> null
    }

    private val suffix = Regex(
        "(?:店|超市|商行|小卖部|百货|广场|公司|商场|商城|营业厅|工作室|服饰|数码|水果|影城|书城|药房|门诊|医院|诊所|" +
            "餐厅|餐馆|餐饮|小吃|茶饮|咖啡馆?|食堂|饭堂|面馆|火锅|酒楼|烧烤|奶茶|麻辣烫|米线|牛肉面|酒家|小厨|早餐|" +
            "地铁|公交|轨道交通|航空|铁路|加油站|服务站|停车场|学校|学院|大学|中学|小学|幼儿园|市场|菜场|商贸|经营部)$"
    )
    private val notName = Regex(
        """[：:¥￥*＊@<>#?？=，,]|https?//|支付|成功|收款|付款|金额|订单|单号|时间|详情|完成|关闭|账单|转账|扫一扫|服务费|当前状态|""" +
            """微信用户|个人用户|手机尾号|更多服务|消费记录|^微信$|^未知$|^个人$|^外卖$|^其他$|^商[家户]$|^店铺$"""
    )
    private val longNumber = Regex("""(?<!\d)(?!12306(?!\d))\d{4}""")
    private val unlabelledMetadata = Regex("单号|流水|编号|卡号|尾号|账号|地址|时间|手机号码?|联系人|联系电话|[路街巷弄][0-9]+号|物流|验证码|配送至|送达至|支付方式|付款方式")
    private val literal = mapOf(
        "交通" to "交通", "出行" to "交通", "交通运输" to "交通", "汽车服务" to "交通",
        "通讯" to "通讯", "通信" to "通讯", "流量" to "通讯", "电话通讯" to "通讯", "手机通讯" to "通讯",
        "居家" to "居住", "水电煤" to "居住", "水电燃气" to "居住",
        "人情社交" to "人情", "礼品" to "人情", "文化教育" to "教育",
        "休闲" to "娱乐", "大麦" to "娱乐", "猫眼" to "娱乐", "网易云" to "娱乐",
        "山姆" to "购物", "国美" to "购物", "苏宁" to "购物", "日用" to "购物", "网购" to "购物",
        "奈雪" to "餐饮", "外卖" to "餐饮", "餐食" to "餐饮", "食品饮料" to "餐饮",
        "滴滴" to "交通", "青桔" to "交通", "高德" to "交通", "租金" to "居住"
    )
    private val literalBrands = setOf("大麦", "猫眼", "网易云", "山姆", "国美", "苏宁", "奈雪", "青桔")
    private val billLabels = mapOf(
        "餐饮美食" to "餐饮", "交通出行" to "交通", "爱车养车" to "交通", "文化休闲" to "娱乐", "运动健身" to "娱乐",
        "教育培训" to "教育", "医疗健康" to "医疗", "服饰装扮" to "购物", "数码电器" to "购物", "家居家装" to "购物",
        "日用百货" to "购物", "运动户外" to "购物", "宠物" to "购物", "母婴亲子" to "购物", "酒店旅游" to "居住"
    )
    private val weak = setOf("生活缴费", "购物", "网上购物", "网购", "外卖", "平台购物", "日用百货", "商品消费", "网络购物",
        "运动户外", "宠物", "母婴亲子", "酒店旅游")
    private data class Entry(val field: Field, val value: String, val unionId: Boolean = false) {
        val key = compact(value)
        val isCategory = field == Field.CATEGORY || field == Field.MERCHANT_CATEGORY
        private val code = field == Field.MCC || field == Field.MERCHANT_ID || isCategory && key.all { it.isDigit() }
        val match = if (code) null else MerchantVocabulary.match(key)
        val category = (if (isCategory) billLabels[key] else null) ?: literal[key] ?: match?.category
        val fallback = if (code) null else platform(key)

        // 带标签的具体门店优先于聚合平台或上级企业。个人收款人和无标签标题要额外有店铺形态或品牌佐证。
        fun nameScore(): Int {
            if (field != Field.STORE && field != Field.SHOP && field != Field.PAYEE && field != Field.TITLE) return 0
            if (value.length !in 2..40 || notName.containsMatchIn(value) || longNumber.containsMatchIn(value)) return 0
            if (key.none { it.isLetter() } && key != "7-11" && key != "12306") return 0
            val branded = match?.hasBrand == true || key in literalBrands
            val business = key.length >= 3 && suffix.containsMatchIn(key)
            if (field == Field.PAYEE || field == Field.TITLE) {
                if (!branded && !business && fallback == null) return 0
            }
            if (key in platformNames || key in generic) return 1
            val role = when (field) {
                Field.STORE -> 12
                Field.SHOP -> 8
                Field.PAYEE -> 5
                else -> 2
            }
            return role + (if (branded) 5 else if (category != null) 3 else 0)
        }
    }

    private fun entries(raw: String): List<Entry> = buildList {
        fun collect(field: Field, text: String, unionId: Boolean) {
            if (field == Field.IGNORE || field == Field.PRIVATE || text.length !in 2..192) return
            if (field == Field.MCC || field == Field.MERCHANT_ID) {
                add(Entry(field, text.tidy(), unionId))
                return
            }
            val target = paidTo.find(text)?.groupValues?.get(1)
            val clean = (target ?: text).replace(decoration, "").tidy().replaceFirst(channelPrefix, "").tidy()
            if (clean.length < 2 || clean.startsWith('*') || clean.startsWith('＊') ||
                irrelevant.containsMatchIn(clean) || processor.containsMatchIn(clean)) return
            if ((field == Field.TITLE || field == Field.PAYEE) && (unlabelledMetadata.containsMatchIn(clean) ||
                clean.endsWith("券") && !clean.endsWith("点券"))) return
            add(Entry(if (target != null) Field.PAYEE else field, clean))
        }
        var pending = Field.TITLE
        var pendingUnion = false
        val lines = simple(raw.take(8000)).replace(splitLabel, "$1$2")
        for (row in lines.lineSequence().take(100)) {
            val trimmed = row.take(512).trim().replace(chineseSpace, "$1")
            if (trimmed.isEmpty()) continue
            if (pending == Field.PRIVATE) {
                pending = Field.TITLE
                continue
            }
            val ad = adSection.find(trimmed)
            val line = if (ad == null) trimmed else trimmed.substring(0, ad.range.first)
            var field = pending
            var union = pendingUnion
            var start = 0
            for (label in labels.findAll(line)) {
                // 备注、地址可能恰好含有「商品说明」等文字。它们没有资格引入商家、分类和类别码。
                if (field == Field.PRIVATE) break
                val before = line.substring(start, label.range.first)
                val next = fields[fields.indices.first { label.groups[it + 1] != null }].first
                if (field == Field.IGNORE && next == Field.MCC && before.tidy().isEmpty()) continue
                collect(field, before, union)
                field = next
                union = field == Field.MERCHANT_ID && "银联" in label.value
                start = label.range.last + 1
            }
            val tail = line.substring(start).tidy()
            pending = if (tail.isEmpty()) field else Field.TITLE
            pendingUnion = tail.isEmpty() && union
            collect(field, tail, union)
            if (ad != null) break
        }
    }

    private fun bestMerchant(rows: List<Entry>): String? {
        var score = 0
        var name: String? = null
        for (row in rows) {
            val next = row.nameScore()
            if (next > score) {
                score = next
                name = row.value
            } else if (next > 0 && next == score && name != row.value) {
                // 合单出现并列商家时，不把整单错绑到其中一家。
                name = null
            }
        }
        return name
    }

    // 由弱到强排列。同级冲突保留未知，不能把高频平台当成具体商品。
    private enum class Rank {
        GENERAL, TITLE, UNION_ID, SECONDARY_SHOP, EXPLICIT_MCC, SHOP, PURPOSE, SHOP_PURPOSE, BILL, ITEM
    }
    private data class Evidence(val category: String, val basis: String, val rank: Rank)
    private val mccFormat = Regex("""^(\d{4})(?:[-—:：(（]?[一-龥]{1,24}[）)]?)?$""")
    private val unionFormat = Regex("""\d{3}-?\d{4}-?(\d{4})-?\d{4}""")
    private val itemSeparator = Regex("[、;；+＋]")
    // 微信商品描述常为「门店-分店-实际商品」，短横线不能当作多件商品的分隔符。
    // https://pay.wechatpay.cn/doc/v3/institution/4019821850
    private fun mixedItems(row: Entry): Boolean {
        if (row.field != Field.ITEM || !itemSeparator.containsMatchIn(row.key)) return false
        return row.key.splitToSequence(itemSeparator).filterNot { it in platformNames || it in weak }
            .mapNotNull { MerchantVocabulary.match(it)?.category }.distinct().take(2).count() == 2
    }

    private fun evidence(row: Entry, source: String, merchant: String?): Evidence? {
        val key = row.key
        if (row.field == Field.MERCHANT_ID) {
            // 仅解释明确的银联商户代码，普通商户号、订单号、卡尾号没有此含义。
            // https://pcs.unionpay.com/ycb/pcweb/NEWbzzx/cjwt/bspt/ptczsy/SHRWPT/art/2023/art_902d93a7249a4d7dad472e45cba63aad.html
            if (!row.unionId && source != "云闪付") return null
            val code = unionFormat.matchEntire(key)?.groupValues?.get(1) ?: return null
            return MerchantVocabulary.mcc(code)?.let { Evidence(it, "商户类别码", Rank.UNION_ID) }
        }
        if (row.field == Field.MCC || row.field == Field.MERCHANT_CATEGORY) {
            val code = mccFormat.matchEntire(key)?.groupValues?.get(1)
            if (code != null) return MerchantVocabulary.mcc(code)?.let { Evidence(it, "商户类别码", Rank.EXPLICIT_MCC) }
            if (row.field == Field.MCC) return null
        }
        if (row.field == Field.PAYEE && row.nameScore() == 0) return null
        if (key in platformNames) return null
        val category = row.category ?: return null
        val specific = row.match?.specific == true
        return when {
            key in weak -> Evidence(category, if (row.isCategory) "账单分类" else "商品", Rank.GENERAL)
            row.field == Field.ITEM -> Evidence(category, "商品", Rank.ITEM)
            row.isCategory -> Evidence(category, "账单分类", Rank.BILL)
            row.value == merchant -> Evidence(category, "商户", if (specific) Rank.SHOP_PURPOSE else Rank.SHOP)
            row.field == Field.TITLE && row.nameScore() == 0 -> Evidence(category, "商品", if (specific) Rank.PURPOSE else Rank.TITLE)
            else -> Evidence(category, "商户", if (specific) Rank.PURPOSE else Rank.SECONDARY_SHOP)
        }
    }

    // 商品用途、账单类别、商家主营业务与平台兜底分别决策；同等强度的矛盾证据不能靠出现顺序裁定。
    private fun resolve(rows: List<Entry>, source: String, merchant: String?, group: Boolean): Purchase {
        var choice: Evidence? = null
        var conflict = false
        for (row in rows) {
            if (mixedItems(row)) return Purchase(merchant, "其他", false, "未知")
            val next = evidence(row, source, merchant) ?: continue
            val best = choice
            if (best == null || next.rank > best.rank) {
                choice = next
                conflict = false
            } else if (next.rank == best.rank && next.category != best.category) conflict = true
        }
        if (!conflict) {
            choice?.let { return Purchase(merchant, it.category, true, it.basis) }
            val fallback = merchant?.let { platform(compact(it)) } ?: rows.firstNotNullOfOrNull { it.fallback }
                ?: if (group) "购物" else platform(compact(source))
            if (fallback != null) return Purchase(merchant, fallback, true, "平台")
        }
        return Purchase(merchant, "其他", false, "未知")
    }

    // 部分支付宝自动扣款的商家只在金额上方出现，第二处证据为同名的扣款服务或商品。
    // 未知的短昵称、个人转账、孤立标题、账号和被遮挡的值一律不提升为店名。
    private val debit = Regex("""[-−][¥￥]?\d{1,6}\.\d{2}""")
    private val subscription = Regex("""(?:自动扣款|自动续费|免密扣款|协议扣款)(?:支付)?成功""")
    private val privateBill = Regex("""转账|红包|个人收款|收款码|收钱码|转给|已退款|退款中|代付|信用卡还款""")
    private val shortName = Regex("""[a-zA-Z一-龥][a-zA-Z一-龥0-9·]{1,19}""")
    private val serviceName = Regex("""(?m)^(?:商品说明|扣款项目|扣款服务|自动扣款服务|自动续费服务|服务名称)[ \t：:]*\n?[ \t]*([^\n]{2,96})$""")

    private fun subscriptionMerchant(raw: String): String? {
        if (!subscription.containsMatchIn(raw) || privateBill.containsMatchIn(raw) ||
            "付款方式" !in raw && "支付方式" !in raw ||
            "支付时间" !in raw && "扣款时间" !in raw && "交易时间" !in raw) return null
        val rows = raw.lines()
        val i = rows.indices.singleOrNull { debit.matches(rows[it]) } ?: return null
        if (i !in 1..7 || !subscription.containsMatchIn(rows.getOrNull(i + 1).orEmpty())) return null
        val name = rows[i - 1]
        if (!shortName.matches(name) || isGeneric(name) || notName.containsMatchIn(name) ||
            labels.containsMatchIn(name) || irrelevant.containsMatchIn(name) ||
            name in setOf("会员","月卡","年卡","服务","自动续费","普通会员","连续包月","视频会员","音乐会员","会员服务")) return null
        if (serviceName.findAll(raw).none { it.groupValues[1].startsWith(name) }) return null
        return name
    }

    fun infer(raw: String, source: String, group: Boolean = false): Purchase {
        // 微信先用后付把支付产品名放在商家位置。状态栏、收单机构和账单服务区
        // 可能混入其他应用或推荐内容。只接收详情正文中明确标注的分类证据。
        val deferred = source == "微信" && "先用后付" in raw && "当前状态" in raw
        val rows = if (deferred) {
            val body = raw.substringAfter("当前状态").substringBefore("\n账单服务")
            entries(body).filter { it.field != Field.TITLE && it.key != "先用后付" }
        } else entries(raw)
        val merchant = bestMerchant(rows) ?: if (source == "支付宝" && rows.none { it.nameScore() > 0 })
            subscriptionMerchant(raw) else null
        return resolve(rows, source, merchant, group)
    }

    fun extract(raw: String): String? = bestMerchant(entries(raw))

    fun classify(raw: String, source: String, merchant: String?, group: Boolean = false): Pair<String, Boolean> {
        val rows = entries(raw)
        val all = if (merchant != null && rows.none { it.value == merchant }) rows + Entry(Field.SHOP, merchant) else rows
        val result = resolve(all, source, merchant, group)
        return result.category to result.guessed
    }
}
