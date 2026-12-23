package com.simplebook.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.simplebook.R
import com.simplebook.parser.PaymentInfo
import com.simplebook.ui.MainActivity
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 通知工具：
 * 1. 支付成功后的记账提醒（通知栏 + 顶部横幅，像普通消息通知一样）；
 *    分类识别失败时（落为"其他"），点按通知直接打开编辑框让用户自己选择分类。
 * 2. 无障碍服务被系统关闭时的状态提醒（点击一键恢复）。
 */
object NotificationHelper {

    private const val CHANNEL_RECORD = "record"
    private const val CHANNEL_STATUS = "status"
    private const val ID_RECORD = 3000
    private const val ID_STATUS = 2001

    fun ensureChannels(context: Context) {
        if (android.os.Build.VERSION.SDK_INT < 26) return
        try {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_RECORD, "记账提醒", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "支付自动记账成功时弹出提醒"
                    enableVibration(true)
                    setSound(null, null)
                }
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_STATUS, "服务状态", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    setShowBadge(true)
                    enableVibration(false)
                    setSound(null, null)
                }
            )
        } catch (_: Exception) {
        }
    }

    /**
     * 支付记账成功：弹一条普通通知（覆盖式，不堆积）。
     * @param uncertain 分类是否识别失败：true 时点按通知直接打开该记录的编辑框选分类
     */
    fun showRecordNotification(context: Context, info: PaymentInfo, recordId: Long, uncertain: Boolean) {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            return
        }
        ensureChannels(context)
        val launchIntent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (uncertain && recordId > 0) {
            launchIntent.putExtra("edit_record_id", recordId)
        }
        val pi = PendingIntent.getActivity(
            context, 1, launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val typeText = if (info.type == 1) "收入" else "支出"
        val title = if (uncertain) "简记账已记录 ¥${fmt(info.amount)}（默认餐饮）" else "简记账已记录 ¥${fmt(info.amount)}"
        val content = if (uncertain) "点按选择这笔交易的类型" else "$typeText · ${info.category} · ${info.source}"
        val notification = NotificationCompat.Builder(context, CHANNEL_RECORD)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(title)
            .setContentText(content)
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    if (uncertain) {
                        "$typeText · 默认餐饮\n${info.note}\n点按选择这笔交易的类型"
                    } else {
                        "$typeText · ${info.category} · ${info.source}\n${info.note}"
                    }
                )
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(ID_RECORD, notification)
        } catch (_: Exception) {
        }
    }

    private fun fmt(v: Double): String =
        BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).toPlainString()
}
