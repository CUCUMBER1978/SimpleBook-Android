package com.simplebook.service

import android.app.Notification
import android.os.Process
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.simplebook.App
import com.simplebook.Recorder
import com.simplebook.parser.PaymentEvidence
import com.simplebook.parser.PaymentInfo
import com.simplebook.parser.PaymentNotice
import com.simplebook.parser.PaymentParser
import com.simplebook.util.Prefs

/** 只处理系统刚推送的单条通知。不查询通知历史、不删除通知、不执行通知里的操作。 */
class PaymentNotificationService : NotificationListenerService() {
    override fun onListenerConnected() {
        App.notificationConnected.value = true
    }

    override fun onListenerDisconnected() {
        App.notificationConnected.value = false
    }

    override fun onDestroy() {
        App.notificationConnected.value = false
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || !Prefs.autoRecord || !Prefs.notificationReading ||
            !App.notificationConnected.value || sbn.user != Process.myUserHandle() ||
            !PaymentNotice.accepts(sbn.packageName)) return
        val payment = runCatching {
            decode(sbn.packageName, sbn.notification, sbn.postTime, System.currentTimeMillis())
        }.getOrNull() ?: return
        Recorder.record(this, payment, fromNotice = true)
    }

    companion object {
        /** 在来源和消息类型筛选之后才读取标题与单笔正文。 */
        internal fun decode(pkg: String, notification: Notification, posted: Long, now: Long): PaymentInfo? {
            if (!PaymentNotice.accepts(pkg) || posted !in (now - 90_000)..(now + 5_000) ||
                notification.`when`.let { it > 0 && it !in (now - 180_000)..(now + 5_000) } ||
                notification.flags and (Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_ONGOING_EVENT or
                    Notification.FLAG_FOREGROUND_SERVICE) != 0 ||
                notification.category == Notification.CATEGORY_MESSAGE ||
                notification.category == Notification.CATEGORY_EMAIL ||
                notification.category == Notification.CATEGORY_PROMO ||
                notification.actions?.any { !it.remoteInputs.isNullOrEmpty() } == true) return null

            val extras = notification.extras ?: return null
            if (extras.containsKey(Notification.EXTRA_MESSAGES) || extras.containsKey(Notification.EXTRA_TEXT_LINES) ||
                extras.containsKey(Notification.EXTRA_CONVERSATION_TITLE)) return null
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
            val body = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.takeIf { it.isNotBlank() }
                ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
            if (title.length > 80 || body.length > 640 || body.isBlank()) return null
            val text = "$title\n$body"
            if (PaymentParser.isHistoricalResult(text, now)) return null
            val result = PaymentNotice.parseAt(pkg, title, body, now) ?: return null
            return result.copy(reference = result.reference ?: PaymentEvidence.reference(text, result))
        }
    }
}
