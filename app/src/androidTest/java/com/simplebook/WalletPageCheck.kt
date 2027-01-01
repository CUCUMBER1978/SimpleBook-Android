package com.simplebook

import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.simplebook.parser.PaymentInfo
import com.simplebook.parser.PaymentParser
import com.simplebook.parser.PaymentReading
import com.simplebook.parser.ScreenLine
import com.simplebook.parser.WalletHistory
import com.simplebook.service.LocalOcr
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 只用于机主明确同意并已打开的历史账单。手工选择单个页面，测试不会操作页面、
 * 调用 Recorder、改动账本或输出交易文本。端侧只返回固定标签、类别和一致性标志。
 */
@Suppress("DEPRECATION")
internal fun Instrumentation.checkOpenWallet(suite: String): String {
    val wallet = when (suite) {
        "walletWx" -> "com.tencent.mm"
        "walletAli" -> "com.eg.android.AlipayGphone"
        else -> return "unsupported"
    }
    val ui = uiAutomation
    runCatching { ui.waitForIdle(300L, 1600L) }
    val root = ui.rootInActiveWindow ?: run { android.os.SystemClock.sleep(450L); ui.rootInActiveWindow }
    val bounds = Rect()
    val blocks = arrayListOf<ScreenLine>()
    var visited = 0
    var sensitive = false
    fun collect(n: AccessibilityNodeInfo, depth: Int) {
        if (++visited > 280 || depth > 26 || sensitive || blocks.size > 100) return
        if (n.isPassword || n.isEditable) {
            if (n.isVisibleToUser && (n.isPassword || n.isFocused)) sensitive = true
            return
        }
        if (n.isVisibleToUser) {
            val v = (n.text?.takeIf { it.isNotBlank() } ?: n.contentDescription)?.toString()?.trim().orEmpty()
            if (v.isNotEmpty()) {
                n.getBoundsInScreen(bounds)
                blocks.add(ScreenLine(v.take(500), bounds.left, bounds.top, bounds.bottom))
            }
        }
        for (i in 0 until minOf(n.childCount, 280)) {
            if (visited > 280 || sensitive || blocks.size > 100) break
            val child = n.getChild(i) ?: continue
            try { collect(child, depth + 1) } finally { child.recycle() }
        }
    }
    val window = root?.windowId
    val cls = root?.className?.toString().orEmpty()
    if (root != null) try {
        if (root.packageName?.toString() != wallet) return "other-app"
        collect(root, 0)
    } finally { root.recycle() }
    val lines = ScreenLine.inReadingOrder(blocks)
    if (sensitive || !PaymentParser.needsWalletImage(wallet, lines, cls)) return "private"
    val body = lines.joinToString("\n")
    val nodes = PaymentReading(body, PaymentParser.parseScreen(wallet, body), WalletHistory.isHistorical(body))
    // 某些 WebView 没有公开文字节点。仅在测试 APK 中使用标准 shell 确认当前窗口
    // 确属指定钱包的明细页面，禁止私密窗口。系统截屏本身也会屏蔽 FLAG_SECURE。
    fun currentBillWindow(): String? {
        val output = android.os.ParcelFileDescriptor.AutoCloseInputStream(
            ui.executeShellCommand("dumpsys window")
        ).bufferedReader().use { it.readText() }
        val current = output.lineSequence().firstOrNull { "mCurrentFocus=Window{" in it && "$wallet/" in it }
            ?.substringAfter("mCurrentFocus=")?.trim() ?: return null
        val clazz = current.substringAfter("$wallet/").substringBefore('}').substringBefore(' ')
        if (PaymentParser.isPrivateWindow(clazz) || Regex("Passcode|Auth|Security|Verify|QRCode|PayCode|Scan", RegexOption.IGNORE_CASE)
                .containsMatchIn(clazz)) return null
        if (wallet == "com.tencent.mm" && !clazz.endsWith(".MMWebViewUI")) return null
        val section = output.substringAfter(" $current:", "").substringBefore("\n  Window #")
        if (section.isEmpty() || Regex("""\bSECURE\b|FLAG_SECURE|isSecure=true""").containsMatchIn(section)) return null
        return current
    }
    val expectedWindow = currentBillWindow() ?: return "window-protected-or-missing"
    fun inWallet(): Boolean {
        if (currentBillWindow() != expectedWindow) return false
        if (root == null) return true
        val n = ui.rootInActiveWindow ?: return false
        try { return n.packageName?.toString() == wallet && n.windowId == window }
        finally { n.recycle() }
    }
    val report = StringBuilder()
    val amountLine = Regex("""^[¥￥]?[-−－][¥￥]?(\d{1,6}[.,，]\d{2})$""")
    val field = Regex("""当前状态|交易状态|支付状态|交易成功|支付成功|付款成功|已支付|支付时间|交易时间|付款时间|创建时间|交易日期|支付方式|付款方式|商户全称|商家全称|商品说明|商户单号|交易单号|订单号|交易号|账单详情|交易详情|账单服务|账单分类|交易分类|收款方|交易对方|账单管理|转账成功|收款成功|收款时间|退款成功|已全额退款|已退款|已退回|已关闭|不计收支|账单标签|账单记录|原始账单|商家订单号|收单机构|交易类型|商家服务|订单金额|付款金额|支付金额|实际付款""")
    val known = Regex("先用后付|还款|扣费|分期|自动扣款|消费券|银行卡号|付款码|收款码|收钱码|收款|退款|退回|充值|预授权|转入|转出|汇率|授权|餐饮|美食|小吃|咖啡|饮品|连锁|超市|商店|便利|出行|交通|公交|地铁|通讯|充值|话费|购物|百货|电影|药店|书店|茶饮|茶店|教育|日用|外卖|打车|零食|市场|科技|电商|网络|商行|有限公司|服务中心|商贸|服饰|数码|食品|单车|乘车|饮食|饭店|商场|早餐|饭馆|商城|生活服务|快餐|水果|生鲜|药房|餐厅|快递|旅行|汽车|家电|小卖部|食堂|车站|航空|运输|铁路|酒店")
    fun summarize(key: String, r: PaymentReading?) {
        if (r == null) { report.appendLine("$key absent"); return }
        val compact = r.text.replace(Regex("[ \t]"), "")
        val entries = compact.lines()
        val p = r.payment
        val values = entries.mapNotNull { amountLine.matchEntire(it)?.groupValues?.get(1)
            ?.replace(',', '.')?.replace('，','.')?.toDoubleOrNull() }
        val candidate = p ?: PaymentParser.reviewAmounts(r.text).singleOrNull()?.let {
            PaymentParser.suggestPurchase(r.text, PaymentParser.sources.getValue(wallet), it)
        }
        val index = entries.indexOfFirst { amountLine.matches(it) }
        val title = entries.getOrNull(index - 1).orEmpty()
        val signed = entries.getOrNull(index).orEmpty()
        val singleReason = if (!PaymentParser.diagnostics(wallet, r.text).contains("excluded")) ""
            else entries.mapIndexedNotNull { i, s ->
                if ("excluded" in PaymentParser.diagnostics(wallet, s)) i.toString() else null
            }.joinToString(",")
        val repeated = title.length in 2..32 && entries.drop(index + 1).any { title in it }
        report.appendLine("$key lines=" + entries.size + " " + PaymentParser.diagnostics(wallet, r.text) +
            " titlePos=" + index + " titleSize=" + title.length + " repeated=" + repeated +
            " textTitle=" + (title.isNotEmpty() && title.all { it.isLetter() }) +
            " titleInProduct=" + (title.length in 2..32 && compact.substringAfter("商品说明","").take(64).contains(title)) +
            " debit=" + signed.startsWith('-') + " refusedRows=" + singleReason +
            " paidLater=" + Regex("""先用后付[^\n]{0,36}(?:扣费|扣款|支付)|(?:扣费|扣款)[^\n]{0,36}先用后付""").containsMatchIn(compact) +
            " goods=" + compact.contains("商品") + " method=" +
                Regex("""(?:支付|付款)方式[：:]*\n?(?:零钱|储蓄卡|银行卡|信用卡|余额|[一-龥]{2,8}银行)""").containsMatchIn(compact) +
            " commerce=" + Regex("网购|淘宝|天猫|拼多多|电商|京东|商城|在线购物|购物|商品购买|商贸|网络交易").containsMatchIn(compact) +
            " historical=" + r.historical + " selected=" + (p != null) + " signed=" + values.size +
            " signedMatch=" + (p != null && values == listOf(p.amount)) + " type=" + p?.type +
            " merchant=" + (candidate?.merchant != null) +
            " titleMatch=" + (candidate?.merchant?.let { name -> entries.take(8).any { it == name } } == true) +
            " category=" + candidate?.category + " guessed=" + candidate?.guessed +
            " labels=" + field.findAll(compact).map { it.value }.distinct().take(18).joinToString("/") +
            " clues=" + known.findAll(compact).map { it.value }.distinct().take(6).joinToString("/") +
            " date=" + Regex("""20\d{2}[-./年]\d{1,2}[-./月]\d{1,2}""").containsMatchIn(compact))
    }
    summarize(if (root == null) "noNodes" else "nodes", nodes)
    if (!inWallet()) return "changed"
    val source = ui.takeScreenshot() ?: return report.append("no-image").toString()
    val screen = try { source.copy(Bitmap.Config.ARGB_8888, false) } finally { source.recycle() }
    if (!inWallet()) { screen.recycle(); return "changed" }
    var first: PaymentReading? = null
    var second: PaymentReading? = null
    val ready = CountDownLatch(1)
    LocalOcr.readPasses(screen, wallet) { a, b -> first = a; second = b; ready.countDown() }
    if (!ready.await(20, TimeUnit.SECONDS) || !inWallet()) return "changed-or-timeout"
    val image = PaymentReading.imageResult(wallet, first, second)
    summarize("original", first)
    summarize("contrast", second)
    summarize("combined", image)
    val both = if (image != null) nodes.retry(wallet, image, sameImage = false) else nodes
    val n: PaymentInfo? = nodes.payment
    val i: PaymentInfo? = image?.payment
    val a = first?.payment
    val b = second?.payment
    report.append("readOnly skipHistory=" + both.historical + " type=" + both.payment?.type +
        " category=" + both.payment?.category + " merchant=" + (both.payment?.merchant != null) +
        " nodeImageAgree=" + (n != null && i != null && n.type == i.type && n.amount == i.amount) +
        " imageAgree=" + (a != null && b != null && a.type == b.type && a.amount == b.amount) +
        " merchantAgree=" + (a?.merchant != null && a.merchant == b?.merchant))
    return report.toString()
}
