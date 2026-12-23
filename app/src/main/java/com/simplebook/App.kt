package com.simplebook

import android.app.Application
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import com.simplebook.data.Db
import com.simplebook.util.NotificationHelper
import com.simplebook.util.Prefs
import kotlinx.coroutines.flow.MutableStateFlow

class App : Application() {

    companion object {
        lateinit var db: Db
            private set
        lateinit var prefs: SharedPreferences
            private set

        /** 数据库版本号：每次写操作后自增，界面据此自动刷新 */
        val dbVersion = MutableStateFlow(0)

        /** 界面刷新信号：从系统设置页返回时自增，用于刷新服务开关状态 */
        // 只显示当前进程的处理阶段，不记录页面、金额或对方身份。
        val recognition = MutableStateFlow("等待支付结果")
        val connected = MutableStateFlow(false)
        val uiTick = MutableStateFlow(0)

        /** 编辑请求：通知跳转时携带记录 id，界面据此打开分类编辑框 */
        val editRequest = MutableStateFlow<Long?>(null)

        fun bump() {
            dbVersion.value = dbVersion.value + 1
        }

        /** 界面刷新信号（从系统设置返回、重新检测等场景） */
        fun bumpUi() {
            uiTick.value = uiTick.value + 1
        }
    }

    override fun onCreate() {
        super.onCreate()
        db = Db(this)
        prefs = getSharedPreferences("simplebook", MODE_PRIVATE)

    }
}
