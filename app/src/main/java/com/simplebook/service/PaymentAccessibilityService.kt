package com.simplebook.service

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.simplebook.App
import com.simplebook.Recorder
import com.simplebook.parser.CheckoutTrail
import com.simplebook.parser.PaymentEvidence
import com.simplebook.parser.PendingPayment
import com.simplebook.parser.PaymentInfo
import com.simplebook.parser.PaymentParser
import com.simplebook.parser.PaymentReading
import com.simplebook.parser.ScreenLine
import com.simplebook.parser.WalletHistory
import com.simplebook.parser.needsDetails
import com.simplebook.parser.withDetailsFrom
import com.simplebook.util.Prefs

@SuppressLint("NewApi")
@TargetApi(34)
class PaymentAccessibilityService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var pending = false
    private var generation = 0
    private var current = ""
    private var eventWindow = -1
    private var windowClass = ""
    private var scanRound = 0L
    private var lastImageWindow = -1
    private var lastImage = -5000L
    private var processingImage = false
    private var imageVersion = 0L
    private var imageRequest = 0L
    private var lastNodePayment: PaymentInfo? = null
    private var lastSaved: PaymentInfo? = null
    private var lastSavedAt = 0L
    private var diagnostic = "idle"
    private val checkout = CheckoutTrail()
    private val discardCheckout = Runnable { checkout.clear() }
    private val prefsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "auto_record") onInterrupt()
    }
    private var waiting: PendingPayment? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        App.prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        App.connected.value = true
        handler.postDelayed({ if (App.connected.value) Prefs.ensureNoticeConnection(applicationContext) }, 2500L)
        // 仅从下一次前台界面事件开始，避免重连时重复记入旧页面。
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        // 关闭自动记账时使所有延迟回调和窗口上下文立即失效。否则用户重新开启后，
        // 第一条事件可能继续处理关闭前残留的支付结果页。
        if (!Prefs.autoRecord) {
            resetTracking()
            return
        }
        if (pkg !in PaymentParser.sources) return
        val incomingClass = if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
            event.className?.toString().orEmpty() else ""
        val newWindow = pkg != current || (event.windowId >= 0 && eventWindow != event.windowId)
        val changed = newWindow || (incomingClass.isNotEmpty() && incomingClass != windowClass)
        if (changed) {
            // 同一窗口的类名可能晚于第一批节点到达，不能因此抢先写入加载中的数值。
            if (newWindow) {
                finishWaiting()
                current = pkg
                eventWindow = event.windowId
                lastNodePayment = null
            } else imageVersion++
            generation++
            pending = false
            windowClass = ""
        }
        if (incomingClass.isNotEmpty()) windowClass = incomingClass
        // 先读节点。后续事件只合并这一次短延时，不会压掉结果页加载完成的事件。
        if (pending) return
        val token = generation
        pending = true
        handler.postDelayed({
            if (generation != token) return@postDelayed
            pending = false
            if (!active(pkg)) return@postDelayed
            val round = ++scanRound
            fun check(pass: Int) {
                if (token != generation || scanRound != round) return
                if (scan(pkg, token) || pass >= 2) return
                handler.postDelayed({ check(pass + 1) }, if (pass == 0) 740L else 1200L)
            }
            check(0)
        }, when {
            changed -> 180L
            waiting != null -> 85L
            else -> 340L
        })
    }

    private fun active(pkg: String) = App.connected.value && Prefs.autoRecord && pkg in PaymentParser.sources

    private fun status(pkg: String, stage: String) {
        App.recognition.value = (PaymentParser.sources[pkg] ?: "支付") + " · " + stage
    }

    @SuppressLint("NewApi")
    @Suppress("DEPRECATION")
    @TargetApi(34)
    private fun scan(pkg: String, token: Int, confirmOnly: Boolean = false): Boolean {
        if (!active(pkg) || PaymentParser.isPrivateWindow(windowClass)) return true
        val root = runCatching { rootInActiveWindow }.getOrNull()
        if (root == null || root.packageName.isNullOrEmpty()) {
            root?.recycle()
            if (confirmOnly) return false
            // 无根节点时必须由刚刚的包名事件和当前聚焦的应用窗口共同确认。
            if (Prefs.allowsWindowImage(pkg) && PaymentParser.needsWalletImage(pkg, emptyList(), windowClass) && eventWindow >= 0 && Build.VERSION.SDK_INT >= 34) {
                val foreground = runCatching { windows.any { it.id == eventWindow && it.isActive && it.isFocused &&
                    it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION } }.getOrDefault(false)
                if (foreground) tryImage(pkg, eventWindow, token, true)
            }
            return false
        }
        try {
            if (root.packageName?.toString() != pkg || eventWindow >= 0 && root.windowId != eventWindow) return false
            val blocks = arrayListOf<ScreenLine>()
            val bounds = android.graphics.Rect()
            var visited = 0
            var sensitive = false
            var editable = false
            fun read(node: AccessibilityNodeInfo, depth: Int) {
                if (depth > 26 || ++visited > 280 || blocks.size > 100 || sensitive) return
                if (node.isPassword) { if (node.isVisibleToUser) sensitive = true; return }
                if (node.isEditable) { if (node.isFocused && node.isVisibleToUser) editable = true; return }
                if (node.isVisibleToUser) {
                    val value = (node.text?.takeIf { it.isNotBlank() } ?: node.contentDescription)?.toString()?.trim().orEmpty()
                    if (value.isNotEmpty()) {
                        node.getBoundsInScreen(bounds)
                        blocks.add(ScreenLine(value.take(500), bounds.left, bounds.top, bounds.bottom))
                    }
                }
                for (i in 0 until minOf(280, node.childCount)) {
                    if (visited > 280 || sensitive || blocks.size > 100) break
                    val child = node.getChild(i) ?: continue
                    try { read(child, depth + 1) } finally { child.recycle() }
                }
            }
            read(root, 0)
            if (sensitive || editable) {
                imageVersion++
                return false
            }
            val rows = ScreenLine.inReadingOrder(blocks)
            val text = rows.joinToString("\n")
            val result = PaymentParser.inspect(pkg, text)
            val info = result.payment?.let { it.copy(reference = PaymentEvidence.reference(text, it)) }
            if (skipHistory(pkg, WalletHistory.isHistorical(text))) return true
            if (info == null && !confirmOnly) {
                val expires = checkout.expiresAt
                checkout.observe(pkg, text, SystemClock.elapsedRealtime())
                if (expires != checkout.expiresAt) {
                    handler.removeCallbacks(discardCheckout)
                    if (checkout.expiresAt > 0L) handler.postDelayed(discardCheckout, 45_000L)
                }
            }
            if (result.blocked) {
                if (waiting != null || processingImage && lastImageWindow == root.windowId)
                    status(pkg, "未确认本次交易，已跳过")
                waiting = null
                lastNodePayment = null
                imageVersion++
                return true
            }
            if (info != null) {
                if (lastNodePayment != info && processingImage && lastImageWindow == root.windowId) imageVersion++
                lastNodePayment = info
                accept(info, fromNodes = true)
                if (!info.needsDetails) return true
            }
            if (confirmOnly) return true
            if (Build.VERSION.SDK_INT >= 34) {
                val direct = Prefs.allowsWindowImage(pkg) && PaymentParser.needsWalletImage(pkg, rows, windowClass)
                if (direct) tryImage(pkg, root.windowId, token, true, PaymentReading(text, info))
                else if (info == null && !Prefs.allowsWindowImage(pkg) &&
                    PaymentParser.canReadImage(text, windowClass) && PaymentParser.resultHint(pkg, text))
                    tryImage(pkg, root.windowId, token, false, PaymentReading(text, null))
            }
            return false
        } catch (_: Exception) {
            return false
        } finally { root.recycle() }
    }

    @TargetApi(34)
    private fun tryImage(pkg: String, windowId: Int, token: Int, blank: Boolean, nodes: PaymentReading? = null) {
        if (windowId < 0 || processingImage || (blank && !Prefs.allowsWindowImage(pkg))) return
        // 新窗口独立限频，加载动画、上一个页面和聊天窗口不会耗尽支付页的识别机会。
        val elapsed = SystemClock.elapsedRealtime() - lastImage
        if (elapsed < (if (lastImageWindow == windowId) 650L else 340L)) return
        lastImageWindow = windowId
        recognizeWindow(pkg, windowId, token, blank, nodes)
    }

    override fun dump(fd: java.io.FileDescriptor, writer: java.io.PrintWriter, args: Array<out String>) {
        writer.println("SimpleBook: " + App.recognition.value + " / " + diagnostic)
    }

    private fun skipHistory(pkg: String, historical: Boolean): Boolean {
        if (!historical) return false
        checkout.clear()
        waiting = null
        imageVersion++
        status(pkg, "已跳过历史交易")
        return true
    }

    // 支付状态和金额往往先于商户加载。短暂等待同一窗口的后续节点或图片，
    // 超时或离开结果页时保留已确认的支付。
    private fun accept(info: PaymentInfo, fromNodes: Boolean) {
        when (waiting?.observe(info, fromNodes)) {
            PendingPayment.Change.KEEP -> return
            PendingPayment.Change.NEXT -> finishWaiting()
            PendingPayment.Change.REPLACE -> imageVersion++
            null -> Unit
        }
        val candidate = PendingPayment(info, fromNodes)
        waiting = candidate
        // 确认前只复读当前窗口的节点。此时可能已有撤销、折后实付等更新，
        // 而相应的内容变化事件仍在队列中。复核不截图，也不刷新结算页线索。
        handler.postDelayed({
            if (waiting !== candidate) return@postDelayed
            if (active(current)) scan(current, generation, confirmOnly = true)
            if (waiting === candidate) finishWaiting()
        }, if (info.needsDetails) 1450L else 850L)
    }

    private fun finishWaiting() {
        val result = waiting ?: return
        waiting = null
        if (Prefs.autoRecord) save(result.info)
    }

    private fun save(result: PaymentInfo) {
        val now = SystemClock.elapsedRealtime()
        val info = checkout.complete(result, now)
        // Recorder 在后台线程写库。只做很短的窗口级抑制，避免同一批 OCR
        // 事件重复排队，同时让写库失败的记录能在几秒后再次尝试。真正的
        // 三分钟同额去重由 Db.automatic 的事务完成，不能在异步写入前锁死。
        val previous = lastSaved
        if (previous != null && now - lastSavedAt < 2500L && previous.amount == info.amount &&
            previous.type == info.type && previous.source == info.source && previous.reference == info.reference &&
            !PaymentEvidence.differentMerchants(previous, info) && !PaymentEvidence.differentPurpose(previous, info) &&
            previous.withDetailsFrom(info) == previous) return
        lastSaved = info
        lastSavedAt = now
        Recorder.record(this, info)
    }

    @TargetApi(34)
    private fun recognizeWindow(pkg: String, windowId: Int, token: Int, blank: Boolean, nodes: PaymentReading?) {
        val request = ++imageRequest
        val imageAtStart = imageVersion
        val round = scanRound
        val originalCheckout = checkout.expiresAt
        status(pkg, "正在识别窗口图片")
        val started = SystemClock.elapsedRealtime()
        lastImage = started
        processingImage = true
        try {
            takeScreenshotOfWindow(windowId, mainExecutor, object : TakeScreenshotCallback {
                override fun onFailure(errorCode: Int) {
                    if (request != imageRequest) return
                    processingImage = false
                    if (token != generation || imageAtStart != imageVersion) return
                    if (errorCode == ERROR_TAKE_SCREENSHOT_SECURE_WINDOW) {
                        status(pkg, "当前窗口受保护，已跳过图片识别")
                    } else status(pkg, "系统未提供窗口图像（$errorCode）")
                }
                override fun onSuccess(result: ScreenshotResult) {
                    val bitmap = runCatching {
                        result.hardwareBuffer.use { buffer ->
                            if (request != imageRequest || imageAtStart != imageVersion || !active(pkg) ||
                                generation != token || (blank && !Prefs.allowsWindowImage(pkg))) null else
                                Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                        }
                    }.getOrNull()
                    if (bitmap == null) {
                        if (request == imageRequest) processingImage = false
                        return
                    }
                    LocalOcr.readPayment(bitmap, pkg) { reading ->
                        if (request != imageRequest) return@readPayment
                        processingImage = false
                        if (imageAtStart != imageVersion || !active(pkg) ||
                            (blank && !Prefs.allowsWindowImage(pkg))) return@readPayment
                        if (token != generation) {
                            // 用户退出或支付应用自动返回商家时，已取得的结果图可能刚完成识别。
                            // 失败、取消、历史结果、暂停等已经通过 imageVersion 使旧回调失效。
                            val now = SystemClock.elapsedRealtime()
                            val late = reading?.completedAfterExit(pkg, nodes, now - started) ?: return@readPayment
                            val confirmed = if (originalCheckout != 0L && checkout.expiresAt == originalCheckout)
                                checkout.complete(late, now) else late
                            Recorder.record(this@PaymentAccessibilityService, confirmed)
                            return@readPayment
                        }
                        val text = reading?.text
                        if (skipHistory(pkg, reading?.historical == true)) return@readPayment
                        if (reading != null && reading.payment == null && round == scanRound &&
                            PaymentParser.blocksAutomaticResult(pkg, reading.text)) {
                            waiting = null
                            imageVersion++
                            diagnostic = PaymentParser.diagnostics(pkg, reading.text)
                            status(pkg, "未确认本次交易，已跳过")
                            return@readPayment
                        }
                        val payment = when {
                            nodes == null -> reading?.payment
                            reading == null -> nodes.payment
                            else -> nodes.retry(pkg, reading, sameImage = false).payment
                        }
                        diagnostic = if (text == null) "engine-error" else PaymentParser.diagnostics(pkg, text)
                        if (payment != null) {
                            if (!payment.needsDetails && round == scanRound) scanRound++
                            accept(payment, fromNodes = false)
                        } else status(pkg, when {
                            text == null -> "本机识别引擎不可用"
                            text.isBlank() -> "窗口没有可读文字"
                            PaymentParser.resultHint(pkg, text) -> "已读到交易提示，未确认唯一金额"
                            PaymentParser.reviewAmounts(text).isNotEmpty() -> "读到金额，未确认支付状态"
                            else -> "未发现明确的单笔支付结果"
                        })
                    }
                }
            })
        } catch (_: Exception) { processingImage = false; status(pkg, "系统未提供窗口图像") }
    }

    override fun onInterrupt() {
        resetTracking()
        handler.removeCallbacksAndMessages(null)
    }

    private fun resetTracking() {
        waiting = null
        checkout.clear()
        lastSaved = null
        lastNodePayment = null
        imageRequest++
        imageVersion++
        generation++
        pending = false
        current = ""
        eventWindow = -1
        windowClass = ""
        scanRound++
        processingImage = false
        lastImageWindow = -1
        lastImage = -5000L
    }

    override fun onDestroy() {
        App.prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
        onInterrupt()
        App.connected.value = false
        super.onDestroy()
    }
}
