package com.simplebook.util

import android.content.Context
import android.provider.Settings
import com.simplebook.App
import com.simplebook.data.Record
import com.simplebook.parser.PaymentInfo
import com.simplebook.parser.PaymentParser
import com.simplebook.parser.PaymentNotice
import com.simplebook.parser.MerchantClassifier
import com.simplebook.parser.isPurchase
import com.simplebook.service.PaymentNotificationService
import android.content.ComponentName
import android.content.Intent

/** 应用偏好设置与系统服务开关状态 */
object Prefs {

    // 只在用户主动勾选时保存精确店名。不给支付渠道或综合平台设置通用规则。
    private const val MERCHANT_PREFIX = "merchant_category."
    private val autoNote = Regex("""(.{2,40}) ¥\d+\.\d{2}""")

    fun canRemember(name: String) = !MerchantClassifier.isGeneric(name) &&
        name !in PaymentNotice.bankSources && name !in PaymentParser.sources.values && name != "截图导入"

    fun recordMerchant(record: Record): String? {
        if (record.type != 0 || record.source !in PaymentParser.sources.values &&
            record.source !in PaymentNotice.bankSources && record.source != "截图导入") return null
        val name = autoNote.matchEntire(record.note)?.groupValues?.get(1) ?: return null
        return name.takeIf { canRemember(it) && PaymentParser.extractMerchant("商户名称：$it") == it }
    }

    fun merchantCategory(name: String): String? = App.prefs.getString(MERCHANT_PREFIX + name, null)

    fun setMerchantCategory(name: String, category: String?) {
        if (!canRemember(name)) return
        App.prefs.edit().putString(MERCHANT_PREFIX + name, category).apply()
    }

    fun applyMerchantCategory(info: PaymentInfo) = applyMerchantCategory(info, ::merchantCategory)

    /** 在写库线程中使用。用户主动记住的分类优先，避免让模型输出训练自己。 */
    internal fun personalize(info: PaymentInfo): PaymentInfo {
        val saved = applyMerchantCategory(info)
        if (!saved.isPurchase || saved.basis == "记住的分类" || !learnCorrections ||
            saved.merchant?.let(::canRemember) != true) return saved
        return App.db.applyHistory(saved)
    }

    internal fun applyMerchantCategory(info: PaymentInfo, lookup: (String) -> String?): PaymentInfo {
        if (!info.isPurchase) return info
        val name = info.merchant?.takeIf(::canRemember) ?: return info
        val category = lookup(name) ?: return info
        return info.copy(category = category, guessed = true, basis = "记住的分类")
    }

    fun clearMerchantCategories() {
        val edit = App.prefs.edit()
        App.prefs.all.keys.filter { it.startsWith(MERCHANT_PREFIX) }.forEach { edit.remove(it) }
        edit.apply()
    }

    var nightMode: Boolean
        get() = App.prefs.getBoolean("night_mode", true)
        set(enabled) { App.prefs.edit().putBoolean("night_mode", enabled).apply() }

    var wechatImage: Boolean
        get() = App.prefs.getBoolean("wechat_empty_window", false)
        set(enabled) { App.prefs.edit().putBoolean("wechat_empty_window", enabled).apply() }

    var alipayImage: Boolean
        get() = App.prefs.getBoolean("alipay_empty_window", false)
        set(enabled) { App.prefs.edit().putBoolean("alipay_empty_window", enabled).apply() }

    fun allowsWindowImage(pkg: String): Boolean = when (pkg) {
        "com.tencent.mm" -> wechatImage
        "com.eg.android.AlipayGphone" -> alipayImage
        else -> false
    }

    val autoRecord: Boolean
        get() = App.prefs.getBoolean("auto_record", true)

    fun setAutoRecord(v: Boolean) {
        App.prefs.edit().putBoolean("auto_record", v).apply()
    }

    var notificationReading: Boolean
        get() = App.prefs.getBoolean("notification_reading", false)
        set(v) { App.prefs.edit().putBoolean("notification_reading", v).apply() }

    var learnCorrections: Boolean
        get() = App.prefs.getBoolean("learn_corrections", true)
        set(v) { App.prefs.edit().putBoolean("learn_corrections", v).apply() }

    private fun listener(context: Context) = ComponentName(context, PaymentNotificationService::class.java)

    fun hasNotificationAccess(context: Context): Boolean = runCatching {
        if (android.os.Build.VERSION.SDK_INT >= 27)
            context.getSystemService(android.app.NotificationManager::class.java)
                .isNotificationListenerAccessGranted(listener(context))
        else context.packageName in androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(context)
    }.getOrDefault(false)

    fun openNotificationAccess(context: Context): Boolean {
        if (android.os.Build.VERSION.SDK_INT >= 30 && runCatching {
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                    .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, listener(context).flattenToString()))
            }.isSuccess) return true
        return runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }.isSuccess
    }

    val showToastOnRecord: Boolean
        get() = App.prefs.getBoolean("toast_on_record", true)

    fun setShowToastOnRecord(v: Boolean) {
        App.prefs.edit().putBoolean("toast_on_record", v).apply()
    }

    /** 启动时是否展示权限引导（两项系统服务未开启时） */
    val showGuideOnLaunch: Boolean
        get() = App.prefs.getBoolean("show_guide_on_launch", true)

    fun setShowGuideOnLaunch(v: Boolean) {
        App.prefs.edit().putBoolean("show_guide_on_launch", v).apply()
    }

    /** 无障碍服务是否已开启 */
    fun isAccessibilityEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(":").any { android.content.ComponentName.unflattenFromString(it)?.className == "com.simplebook.service.PaymentAccessibilityService" }
    }

}
