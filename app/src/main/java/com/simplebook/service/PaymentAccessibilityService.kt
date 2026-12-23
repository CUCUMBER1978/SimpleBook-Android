package com.simplebook.service

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.simplebook.App
import com.simplebook.Recorder
import com.simplebook.data.Db
import com.simplebook.parser.PaymentParser
import com.simplebook.util.Prefs
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow

class PaymentAccessibilityService : AccessibilityService() {
    companion object {
        // 测试期间即使服务重连或应用重启，也不能静默恢复向真实账本写入。
        val preview by lazy { MutableStateFlow(App.prefs.getBoolean("preview_only", false)) }
        private var modeVersion = 0L
        fun setPreview(enable: Boolean) {
            if (enable == preview.value) return
            modeVersion++
            App.prefs.edit().putBoolean("preview_only", enable).apply()
            preview.value = enable
            App.recognition.value = if (enable) "等待切换到支付结果页" else "已退出试识别"
        }

        val demo = MutableStateFlow("")
        private const val TEST = "等待识别"
        const val TRANSFER_TEST = "正在识别模拟转账"
        private fun testing() = demo.value == TEST || demo.value == TRANSFER_TEST
    }
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private var pending = false
    private var generation = 0
    private var current = ""
    private var eventWindow = -1
    private var windowClass = ""
    private var scanRound = 0L
    private var lastImageWindow = -1
    private var lastImage = -5000L
    private var processingImage = false
    private var lastSaved = ""
    private var lastSavedAt = 0L
    private var lastSavedGeneration = -1
    private var diagnostic = "idle"

    override fun onServiceConnected() {
        super.onServiceConnected()
        App.connected.value = true
        // 仅从下一次前台界面事件开始，避免重连时重复记入旧页面。
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg == packageName && !testing()) {
            if (current.isNotEmpty()) {
                current = ""
                generation++
                pending = false
            }
            return
        }
        if (pkg != packageName && (pkg !in PaymentParser.sources || !Prefs.autoRecord)) return
        val changed = pkg != current || (event.windowId >= 0 && eventWindow != event.windowId)
        if (changed) {
            current = pkg
            eventWindow = event.windowId
            generation++
            pending = false
            windowClass = ""
        }
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
            windowClass = event.className?.toString().orEmpty()
        // 先读节点。后续事件只合并这一次短延时，不会压掉结果页加载完成的事件。
        if (pending) return
        val token = generation
        val mode = modeVersion
        pending = true
        handler.postDelayed({
            if (generation != token) return@postDelayed
            pending = false
            if (mode != modeVersion || !active(pkg)) return@postDelayed
            val round = ++scanRound
            fun check(pass: Int) {
                if (token != generation || mode != modeVersion || scanRound != round) return
                if (scan(pkg, token) || pass >= 2) return
                handler.postDelayed({ check(pass + 1) }, if (pass == 0) 740L else 1200L)
            }
            check(0)
        }, if (changed) 180L else 340L)
    }

    private fun active(pkg: String) = if (pkg == packageName) testing()
        else App.connected.value && Prefs.autoRecord && pkg in PaymentParser.sources

    private fun status(pkg: String, stage: String) {
        val sameSuccess = App.recognition.value.startsWith("试识别成功 · ${PaymentParser.sources[pkg]} · ")
        if (pkg != packageName && (!preview.value || !sameSuccess)) {
            App.recognition.value = (PaymentParser.sources[pkg] ?: "支付") + " · " + stage
        }
    }

    private fun scan(pkg: String, token: Int): Boolean {
        if (!active(pkg)) return true
        val root = runCatching { rootInActiveWindow }.getOrNull()
        if (root == null || root.packageName.isNullOrEmpty()) {
            root?.recycle()
            // 无根节点时必须由刚刚的包名事件和当前聚焦的应用窗口共同确认。
            if (Prefs.allowsWindowImage(pkg) && PaymentParser.needsWalletImage(pkg, emptyList(), windowClass) && eventWindow >= 0 && Build.VERSION.SDK_INT >= 34) {
                val foreground = runCatching { windows.any { it.id == eventWindow && it.isActive && it.isFocused &&
                    it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION } }.getOrDefault(false)
                if (foreground) tryImage(pkg, eventWindow, token, true)
            }
            return false
        }
        try {
            if (root.packageName?.toString() != pkg) return false
            val rows = arrayListOf<String>()
            var visited = 0
            var sensitive = false
            var editable = false
            fun read(node: AccessibilityNodeInfo, depth: Int) {
                if (depth > 26 || ++visited > 280 || rows.size > 100 || sensitive) return
                if (node.isPassword) { if (node.isVisibleToUser) sensitive = true; return }
                if (node.isEditable) { if (node.isFocused && node.isVisibleToUser) editable = true; return }
                if (node.isVisibleToUser) {
                    val value = (node.text?.takeIf { it.isNotBlank() } ?: node.contentDescription)?.toString()?.trim().orEmpty()
                    if (value.isNotEmpty() && rows.lastOrNull() != value) rows.add(value.take(500))
                }
                for (i in 0 until minOf(280, node.childCount)) {
                    if (visited > 280 || sensitive || rows.size > 100) break
                    val child = node.getChild(i) ?: continue
                    try { read(child, depth + 1) } finally { child.recycle() }
                }
            }
            read(root, 0)
            if (sensitive || editable) return false
            val text = rows.joinToString("\n")
            val test = pkg == packageName
            val transfer = test && demo.value == TRANSFER_TEST
            val title = if (transfer) "模拟转账" else "模拟订单"
            if (test && !text.contains(title)) return false
            val source = when {
                transfer -> "com.tencent.mm"
                test -> "com.xunmeng.pinduoduo"
                else -> pkg
            }
            val info = PaymentParser.parseScreen(source, text)
            if (info != null) {
                if (test) finishDemo(info, transfer, false) else save(info)
                return true
            }
            if (Build.VERSION.SDK_INT >= 34) {
                val direct = (test && transfer || Prefs.allowsWindowImage(pkg)) &&
                    PaymentParser.needsWalletImage(source, rows, windowClass)
                if (direct) tryImage(pkg, root.windowId, token, !test)
                else if (!test && !Prefs.allowsWindowImage(pkg) && PaymentParser.resultHint(pkg, text))
                    tryImage(pkg, root.windowId, token, false)
            }
            return false
        } catch (_: Exception) {
            return false
        } finally { root.recycle() }
    }

    private fun finishDemo(info: com.simplebook.parser.PaymentInfo, transfer: Boolean, viaImage: Boolean) {
        demo.value = "核对中"
        worker.execute {
            val ok = runCatching {
                Db(applicationContext, null).use { db ->
                    val expected = if (transfer) 0.01 else 25.90
                    val category = if (transfer) "转账" else "购物"
                    info.amount == expected && info.category == category && info.type == 0 &&
                        db.automatic(info) > 0 && db.automatic(info) < 0 &&
                        (!transfer || checkPacketConflict(db, info)) && db.all().single().let {
                            it.amount == expected && it.type == 0 && it.category == category
                        }
                }
            }.getOrDefault(false)
            val label = when {
                viaImage -> "窗口图片识别 ¥0.01，已拦截误报的红包"
                transfer -> "转账支出 ¥0.01，已拦截误报的红包"
                else -> "实付 ¥25.90"
            }
            demo.compareAndSet("核对中", if (ok) "自检通过，$label，重复识别只记 1 笔" else "自检未通过")
        }
    }

    // 仅由转账自检调用，使用独立的内存数据库。
    private fun checkPacketConflict(db: Db, info: com.simplebook.parser.PaymentInfo): Boolean {
        val packet = info.copy(type = 1, category = "红包")
        val first = db.all().single().time
        if (db.automatic(packet, first + 1908) != Db.PACKET_CONFLICT) return false
        // 退款和红包同为收入，需分别测试，避免相互触发普通的三分钟同向去重。
        val outside = Db(applicationContext, null).use { other ->
            other.automatic(info, first) > 0 &&
                other.automatic(packet, first + 10000) == Db.PACKET_CONFLICT &&
                other.automatic(packet, first + 10001) > 0
        }
        return outside && Db(applicationContext, null).use { other ->
            other.automatic(info, first) > 0 &&
                other.automatic(packet.copy(amount = 2.0), first + 1908) > 0 &&
                other.automatic(info.copy(type = 1, category = "退款"), first + 1908) > 0
        }
    }

    @androidx.annotation.RequiresApi(34)
    private fun tryImage(pkg: String, windowId: Int, token: Int, blank: Boolean) {
        if (windowId < 0 || processingImage || (blank && !Prefs.allowsWindowImage(pkg))) return
        // 新窗口独立限频，加载动画、上一个页面和聊天窗口不会耗尽支付页的识别机会。
        val elapsed = SystemClock.elapsedRealtime() - lastImage
        if (elapsed < (if (lastImageWindow == windowId) 650L else 340L)) return
        lastImageWindow = windowId
        recognizeWindow(pkg, windowId, token, blank)
    }

    override fun dump(fd: java.io.FileDescriptor, writer: java.io.PrintWriter, args: Array<out String>) {
        writer.println("SimpleBook: " + App.recognition.value + " / " + diagnostic)
    }

    private fun save(info: com.simplebook.parser.PaymentInfo, testOnly: Boolean = preview.value) {
        if (testOnly || preview.value) {
            if (!preview.value) return
            val channel = info.source
            worker.execute {
                val ok = runCatching {
                    Db(applicationContext, null).use { db ->
                        db.automatic(info) > 0 && db.automatic(info) < 0 &&
                            db.all().single().let { it.amount == info.amount && it.type == info.type }
                    }
                }.getOrDefault(false)
                if (preview.value) App.recognition.value = if (ok) {
                    "试识别成功 · $channel · " + (if (info.type == 0) "支出" else "收入") + " · 未写入账本"
                } else "试识别写入检查失败"
            }
            return
        }
        val key = "${info.source}/${info.type}/${info.amount}"
        val now = SystemClock.elapsedRealtime()
        // 同一窗口只在去重期内抑制同额刷新，避免长期漏记后续交易。
        if (lastSaved == key && now - lastSavedAt < (if (lastSavedGeneration == generation) 180000L else 2500L)) {
            App.recognition.value = "已识别同一笔交易，未重复记账"
            return
        }
        lastSavedGeneration = generation
        lastSaved = key
        lastSavedAt = now
        Recorder.record(this, info)
    }

    @androidx.annotation.RequiresApi(34)
    private fun recognizeWindow(pkg: String, windowId: Int, token: Int, blank: Boolean) {
        val testOnly = preview.value
        val mode = modeVersion
        val test = pkg == packageName
        val source = if (test) "com.tencent.mm" else pkg
        val round = scanRound
        status(pkg, "正在识别窗口图片")
        lastImage = SystemClock.elapsedRealtime()
        processingImage = true
        try {
            takeScreenshotOfWindow(windowId, mainExecutor, object : TakeScreenshotCallback {
                override fun onFailure(errorCode: Int) {
                    processingImage = false
                    if (token != generation || mode != modeVersion) return
                    if (errorCode == ERROR_TAKE_SCREENSHOT_SECURE_WINDOW) {
                        status(pkg, "当前窗口受保护，已跳过图片识别")
                    } else status(pkg, "系统未提供窗口图像（$errorCode）")
                }
                override fun onSuccess(result: ScreenshotResult) {
                    val bitmap = runCatching {
                        result.hardwareBuffer.use { buffer ->
                            if (mode != modeVersion || !active(pkg) || generation != token || (blank && !Prefs.allowsWindowImage(pkg))) null else
                                Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                        }
                    }.getOrNull()
                    if (bitmap == null) { processingImage = false; return }
                    LocalOcr.readPayment(bitmap, source) { text ->
                        processingImage = false
                        if (mode != modeVersion || token != generation || !active(pkg) || (blank && !Prefs.allowsWindowImage(pkg))) return@readPayment
                        val payment = text?.let { PaymentParser.parseScreen(source, it) }
                        diagnostic = if (text == null) "engine-error" else PaymentParser.diagnostics(source, text)
                        if (payment != null) {
                            if (round == scanRound) scanRound++
                            if (test) {
                                if (demo.value == TRANSFER_TEST) finishDemo(payment, true, true)
                            } else save(payment, testOnly)
                        } else status(pkg, when {
                            text == null -> "本机识别引擎不可用"
                            text.isBlank() -> "窗口没有可读文字"
                            PaymentParser.resultHint(source, text) -> "已读到交易提示，未确认唯一金额"
                            PaymentParser.reviewAmounts(text).isNotEmpty() -> "读到金额，未确认支付状态"
                            else -> "未发现明确的单笔支付结果"
                        })
                    }
                }
            })
        } catch (_: Exception) { processingImage = false; status(pkg, "系统未提供窗口图像") }
    }

    override fun onInterrupt() {
        generation++
        pending = false
        handler.removeCallbacksAndMessages(null)
    }

    override fun onDestroy() {
        onInterrupt()
        App.connected.value = false
        worker.shutdown()
        super.onDestroy()
    }
}
