package com.simplebook

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import com.simplebook.parser.PaymentInfo
import com.simplebook.data.Capture
import com.simplebook.util.NotificationHelper
import com.simplebook.util.Prefs
import java.util.concurrent.Executors

object Recorder {
    private val worker = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    fun record(context: Context, payment: PaymentInfo, fromNotice: Boolean = false) {
        val app = context.applicationContext
        val time = System.currentTimeMillis()
        worker.execute {
            if (!Prefs.autoRecord || fromNotice && !Prefs.notificationReading) return@execute
            val saved = saveWithRetry(payment, time, fromNotice)
            val result = saved.getOrElse {
                App.recognition.value = "保存失败"
                ui.post { Toast.makeText(app, "自动记账失败，请核对明细", Toast.LENGTH_SHORT).show() }
                return@execute
            }
            if (result.id == com.simplebook.data.Db.PACKET_CONFLICT) {
                val message = "刚记过同额微信转账，已跳过疑似红包收入，请核对"
                App.recognition.value = message
                if (Prefs.showToastOnRecord) ui.post { Toast.makeText(app, message, Toast.LENGTH_LONG).show() }
                return@execute
            }
            val info = result.info ?: return@execute
            val status = when {
                result.updated -> "已补全"
                fromNotice -> "通知记账"
                else -> "已自动记账"
            }
            App.recognition.value = "$status · ${info.source} · ${info.category}"
            App.bump()
            if (Prefs.showToastOnRecord) ui.post {
                if (NotificationManagerCompat.from(app).areNotificationsEnabled()) {
                    NotificationHelper.showRecordNotification(app, info, result.id,
                        !info.guessed || info.basis == "平台", result.updated)
                } else {
                    Toast.makeText(app, "已记账 · ${info.category} ¥%.2f".format(info.amount), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    /** 短暂的 SQLite 锁或系统 I/O 抖动不应直接丢失一笔已识别交易。 */
    private fun saveWithRetry(info: PaymentInfo, time: Long, fromNotice: Boolean): Result<Capture> {
        var last = Result.failure<Capture>(IllegalStateException("save not attempted"))
        repeat(3) { attempt ->
            if (!Prefs.autoRecord || fromNotice && !Prefs.notificationReading)
                return Result.success(Capture(-1L))
            last = runCatching { App.db.capture(Prefs.personalize(info), time) }
            if (last.isSuccess) return last
            if (attempt < 2) {
                try {
                    Thread.sleep(if (attempt == 0) 200L else 600L)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return last
                }
            }
        }
        return last
    }
}
