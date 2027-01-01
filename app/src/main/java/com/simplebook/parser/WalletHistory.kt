package com.simplebook.parser

import java.util.Calendar
import java.util.GregorianCalendar

/**
 * 仅用于自动记账的实时窗口。时间只从带有成交标签的字段取得。
 * 不从状态栏、下单时间、订单号推断日期。主动选图沿用导入流程。
 */
internal object WalletHistory {
    private val invisible = Regex("""[\u200B-\u200D\uFEFF]""")
    private val width = Regex("""[０-９：．－／]""")
    private val gaps = Regex("""[ \t\u00a0\u2009\u202f\u3000]+""")
    private val wordGap = Regex("""([一-龥]) (?=[一-龥])""")
    private val key = Regex(
        """(?m)(?:^|[，,；;|丨｜ ])[ |丨]*(原(?:始|订单)?|本次|本笔|实际)?""" +
        """(交[易品晶吊]|支付|付款|消费|转[账帐]|扣款|扣费|缴费|收款|收钱|到[账帐]|入[账帐]|退款|退费|退回|退还|完成)""" +
        """(成功|完成|到[账帐]|入[账帐])?(?:[时吋時][间間]|日期)[ ：:]*\n?[ |丨]*"""
    )
    private val date = Regex(
        """(?:(?:(2 ?0 ?[0-9] ?[0-9]) ?[-./年] ?)?([0-9] ?[0-9]?) ?[-./月] ?""" +
        """([0-9] [0-9](?= ?日)|[0-9]{1,2})(?: ?日|(?![0-9]))|([今昨前][天日]))"""
    )
    private val clock = Regex("""^([0-9]{1,2}):([0-9]{2})(?::?([0-9]{2}))?(?![0-9:])""")
    private val chineseClock = Regex("""^([0-9]{1,2})时([0-9]{1,2})分(?:([0-9]{1,2})秒)?(?![0-9])""")

    private val refund = Regex("""(?:退款|退回|退费|退还)(?:已)?(?:成功|完成|入账|到账|[时吋時][间間])""")
    private val service = Regex("""^(?:[账帳帐]单服务|[账帳帐展甚架]单服令|架单服)(?:$|[ ：:])""")
    private val help = Regex("""^(?:对订单有[疑凝][惑感]|查看往来记录)(?:$|[ ：:])""")
    private val manage = Regex("""^[账帳帐]单管理(?:$|[ ：:])""")
    private val category = Regex("""^[账帳帐]单分类(?:$|[ ：:])""")
    private val status = Regex("""^当前状态(?:$|[ ：:])""")
    private val method = Regex("""^(?:支付|付款|退款|收款)方式(?:$|[ ：:])""")
    private val number = Regex("""^(?:商户(?:订)?单号|交[易品晶吊]单号|退款单号)(?:$|[ ：:])""")
    private val fullName = Regex("""^商[户戶]全称(?:$|[ ：:])""")

    private fun detail(text: String): Boolean {
        if ("单服" !in text && "单管理" !in text && "当前状态" !in text) return false
        val lines = text.split('\n','|','丨','｜',' ','，',',','；',';')
        fun has(field: Regex) = lines.any { field.containsMatchIn(it) }
        return has(service) && has(help) || has(manage) && has(category) ||
            has(status) && has(method) && has(number) && has(fullName)
    }

    private data class Stamp(
        val priority: Int, val original: Boolean, val normalized: String,
        val date: MatchResult, val time: MatchResult?
    ) {
        // 原解析器判定旧时间。强特征详情页还须排除日期缺少时分、非法日期和不可信的未来时间。
        fun credible(now: Long): Boolean {
            val t = time ?: return false
            val (y,m,d,relative) = date.destructured
            val (hour,minute,second) = t.destructured
            return runCatching {
                val calendar = GregorianCalendar().apply {
                    isLenient = false
                    timeInMillis = now
                    if (relative.isEmpty()) {
                        val year = y.replace(" ","").toIntOrNull() ?: get(Calendar.YEAR)
                        clear()
                        set(year, m.replace(" ","").toInt() - 1, d.replace(" ","").toInt())
                    } else if (relative.startsWith("昨")) add(Calendar.DAY_OF_MONTH,-1)
                    else if (relative.startsWith("前")) add(Calendar.DAY_OF_MONTH,-2)
                    set(Calendar.HOUR_OF_DAY, hour.toInt())
                    set(Calendar.MINUTE, minute.toInt())
                    set(Calendar.SECOND, second.toIntOrNull() ?: 0)
                    set(Calendar.MILLISECOND, 0)
                }
                if (y.isEmpty() && relative.isEmpty() && calendar.timeInMillis - now > 86_400_000L)
                    calendar.add(Calendar.YEAR, -1)
                // 手机和钱包服务时钟之间允许一分钟偏差。
                calendar.timeInMillis <= now + 60_000L
            }.getOrDefault(false)
        }
    }

    private fun stamp(text: String, field: MatchResult, isRefund: Boolean): Stamp? {
        val day = date.matchAt(text, field.range.last + 1) ?: return null
        val start = day.range.last + 1
        // 只在紧跟日期的时钟区域合并字符间隙，绝不拼接整页的数字或把下一行卡号当时间。
        val suffix = text.substring(start, minOf(text.length, start + 40)).trimStart(' ','\n','T')
            .substringBefore('\n').replace(" ","")
        val time = clock.find(suffix) ?: chineseClock.find(suffix)
        val (prefix,action,end) = field.destructured
        val priority = when {
            action.startsWith("退") && (end.startsWith("到") || end.startsWith("入")) -> 3
            isRefund && (action.startsWith("到") || action.startsWith("入")) -> 2
            action.startsWith("退") -> 1
            else -> 0
        }
        val normalized = buildString {
            append("交易时间：")
            append(day.value.replace(" ",""))
            if (time != null) {
                val (h,m,s) = time.destructured
                append(' ').append(h).append(':').append(m.padStart(2,'0'))
                if (s.isNotEmpty()) append(':').append(s.padStart(2,'0'))
            }
        }
        return Stamp(priority, prefix.startsWith("原"), normalized, day, time)
    }

    private val debitStatus = Regex("""(?m)^[-−](\d{1,6}[.,，]\d{2})\n当前状态[ ：:]*\n?((?:交易|支付|付款|扣款)成功)$""")
    private val detailTime = Regex(
        """(?m)^(交[易品晶吊]|支付|付款|扣款)[时吋時][间間][ ：:]*\n?""" +
            """(20\d{2}(?:年\d{1,2}月\d{1,2}日?|[-./]\d{1,2}[-./]\d{1,2} +) *(?:[01]?\d|2[0-3]):[0-5]\d)""" +
            """(:?[0-9]{3}|:[0-5]\d)$"""
    )

    private val compactDate = Regex("""20\d{2}年\d{1,2}月\d{4}:[0-5]\d""")

    // 只核对同图的两次原始 OCR。损坏的秒分隔符或漏掉的“日”需要另一遍完整印证。
    // 一次只校正一个位置，绝不修改已有合法时间、拼合两个残缺日期或解除已判定的历史标记。
    fun recheckClock(raw: String, peer: String): String {
        if ("当前状态" !in raw || "当前状态" !in peer || "支付方式" !in raw || "支付方式" !in peer)
            return raw
        val a = detailTime.findAll(raw).singleOrNull() ?: return raw
        val suffix = a.groups[3] ?: return raw
        val time = a.groups[2] ?: return raw
        val lostDay = compactDate.matches(time.value)
        if (!lostDay && suffix.value.removePrefix(":").length != 3) return raw
        val b = detailTime.findAll(peer).singleOrNull() ?: return raw
        val seconds = b.groupValues[3]
        if (seconds.length != 3 || seconds.first() != ':' ||
            a.groupValues[1].first() != b.groupValues[1].first()) return raw
        val verified = b.groupValues[2]
        if (lostDay) {
            if ('日' !in verified || time.value != verified.replace("日","") || suffix.value != seconds) return raw
        } else if (time.value != verified || !suffix.value.endsWith(seconds.takeLast(2))) return raw
        val amount = debitStatus.findAll(raw).singleOrNull()?.value ?: return raw
        if (amount != debitStatus.findAll(peer).singleOrNull()?.value ||
            key.findAll(raw).count() != 1 || key.findAll(peer).count() != 1) return raw
        return if (lostDay) raw.replaceRange(time.range, verified) else raw.replaceRange(suffix.range, seconds)
    }

    /** 先用后付需有一条明确的实际付款时间，不能拿状态栏时钟或下单时间代替。 */
    fun debitStamp(text: String, now: Long = System.currentTimeMillis()): String? {
        val layout = text.replace(width) { (it.value[0] - 0xfee0).toString() }.replace(gaps, " ")
        val field = key.findAll(layout).singleOrNull { it.groupValues[1].isEmpty() &&
            it.groupValues[2] in listOf("支付", "付款", "扣款", "扣费") } ?: return null
        val value = stamp(layout, field, false) ?: return null
        return value.normalized.takeIf { value.date.groupValues[1].isNotEmpty() && value.credible(now) }
    }

    fun isHistorical(text: String, now: Long = System.currentTimeMillis()): Boolean {
        if (text.isBlank()) return false
        val layout = text.take(8000).replace(invisible, "").replace("\r\n","\n").replace('\r','\n')
            .replace(width) { (it.value[0] - 0xfee0).toString() }
            .replace(gaps, " ")
        val clean = layout.replace(wordGap, "$1")
        val isDetail = detail(layout) || clean != layout && detail(clean)
        val isRefund = refund.containsMatchIn(clean)
        val stamps = key.findAll(clean).mapNotNull { stamp(clean,it,isRefund) }.filterNot { it.original }.toList()
        if (stamps.isEmpty()) return isDetail || PaymentParser.isHistoricalResult(clean, now)

        // 原付款、发起退款、退回到账可能是三天。只有本次资金变动的时间能证明新鲜度。
        val priority = stamps.maxOf { it.priority }
        val selected = stamps.filter { it.priority == priority }
        if (PaymentParser.isHistoricalResult(selected.joinToString("\n") { it.normalized }, now)) return true
        if (!isDetail) return false
        val timed = selected.filter { it.time != null }
        return timed.isEmpty() || timed.any { !it.credible(now) } ||
            selected.size > 1 && selected.any { PaymentParser.isHistoricalResult(it.normalized, now) }
    }
}
