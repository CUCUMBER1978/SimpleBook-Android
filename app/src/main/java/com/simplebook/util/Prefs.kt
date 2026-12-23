package com.simplebook.util

import android.content.Context
import android.provider.Settings
import com.simplebook.App

/** 应用偏好设置与系统服务开关状态 */
object Prefs {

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
