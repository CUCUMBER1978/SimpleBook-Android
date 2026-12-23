package com.simplebook

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat
import com.simplebook.parser.PaymentInfo
import com.simplebook.util.NotificationHelper
import com.simplebook.util.Prefs
import java.util.concurrent.Executors

object Recorder {
    private val worker = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())

    fun record(context: Context, info: PaymentInfo) {
        val app = context.applicationContext
        worker.execute {
            if (!Prefs.autoRecord) return@execute
            val id = runCatching { App.db.automatic(info) }.getOrElse {
                App.recognition.value = "保存失败"
                ui.post { Toast.makeText(app, "自动记账失败，请核对明细", Toast.LENGTH_SHORT).show() }
                return@execute
            }
            if (id == com.simplebook.data.Db.PACKET_CONFLICT) {
                val message = "刚记过同额微信转账，已跳过疑似红包收入，请核对"
                App.recognition.value = message
                if (Prefs.showToastOnRecord) ui.post { Toast.makeText(app, message, Toast.LENGTH_LONG).show() }
                return@execute
            }
            if (id <= 0L) {
                App.recognition.value = "检测到重复交易，已跳过"
                return@execute
            }
            App.recognition.value = "已自动记账"
            App.bump()
            if (Prefs.showToastOnRecord) ui.post {
                if (NotificationManagerCompat.from(app).areNotificationsEnabled()) {
                    NotificationHelper.showRecordNotification(app, info, id, !info.guessed)
                } else {
                    Toast.makeText(app, "已记账 ¥%.2f".format(info.amount), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}
