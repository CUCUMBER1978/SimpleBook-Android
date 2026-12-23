package com.simplebook.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.simplebook.App
import com.simplebook.data.Record

import com.simplebook.util.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    /** Android 13+ 的通知权限：首次启动向系统发出标准授权弹窗 */
    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            // 用户是否授权都不影响核心功能，无需处理结果
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 首次启动弹出系统标准权限请求框
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        handleEditIntent(intent)
        setContent {
            SimpleBookTheme {
                MainScaffold()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleEditIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // 从系统设置页返回时刷新服务开关状态
        App.bumpUi()
    }

    /** 通知跳转：携带记录 id 时打开该记录的分类编辑框 */
    private fun handleEditIntent(intent: Intent?) {
        val id = intent?.getLongExtra("edit_record_id", -1L) ?: -1L
        if (id > 0) {
            App.editRequest.value = id
        }
    }
}

@Composable
fun MainScaffold() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val context = LocalContext.current
    val uiTick by App.uiTick.collectAsState()

    // 两项系统服务状态（从设置页返回时自动重新检测）
    val accEnabled = remember(uiTick) { Prefs.isAccessibilityEnabled(context) }
    val showRequest = remember(uiTick) { Prefs.showGuideOnLaunch } && !accEnabled

    // 通知跳转 → 打开分类编辑框
    val editRequest by App.editRequest.collectAsState()
    var editing by remember { mutableStateOf<Record?>(null) }
    LaunchedEffect(editRequest) {
        val id = editRequest ?: return@LaunchedEffect
        val record = withContext(Dispatchers.IO) { App.db.getById(id) }
        editing = record
        App.editRequest.value = null
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        icon = { Icon(Icons.Rounded.Home, contentDescription = null) },
                        label = { Text("首页") }
                    )
                    NavigationBarItem(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        icon = { Icon(Icons.Rounded.ReceiptLong, contentDescription = null) },
                        label = { Text("明细") }
                    )
                    NavigationBarItem(
                        selected = tab == 2,
                        onClick = { tab = 2 },
                        icon = { Icon(Icons.Rounded.PieChart, contentDescription = null) },
                        label = { Text("统计") }
                    )
                    NavigationBarItem(
                        selected = tab == 3,
                        onClick = { tab = 3 },
                        icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                        label = { Text("设置") }
                    )
                }
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                when (tab) {
                    0 -> HomeScreen()
                    1 -> RecordsScreen()
                    2 -> StatsScreen()
                    3 -> SettingsScreen()
                }
            }
        }

        if (showRequest) {
            PermissionRequestDialog(

                onDismiss = {
                    Prefs.setShowGuideOnLaunch(false)
                    App.bumpUi()
                }
            )
        }

        if (editing != null) {
            AddRecordDialog(initial = editing, onDismiss = { editing = null })
        }
    }
}
