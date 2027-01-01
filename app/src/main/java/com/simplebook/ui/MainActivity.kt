package com.simplebook.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.simplebook.App
import com.simplebook.data.Record
import com.simplebook.util.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val imageExport by viewModels<ImageExportModel>()

    /** Android 13+ 的通知权限：首次启动向系统发出标准授权弹窗 */
    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            // 用户是否授权都不影响核心功能，无需处理结果
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initialNightMode = Prefs.nightMode
        applyWindowTheme(initialNightMode)
        // 首次启动弹出系统标准权限请求框
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        handleEditIntent(intent)
        setContent {
            val theme = remember { ThemeTransition(initialNightMode) }
            SimpleBookTheme(theme.displayNightMode) {
                Box(Modifier.fillMaxSize()) {
                    MainScaffold(imageExport, theme)
                    theme.Overlay(::applyWindowTheme)
                }
            }
        }
    }

    private fun applyWindowTheme(nightMode: Boolean) {
        val scheme = if (nightMode) NightScheme else DayScheme
        window.setBackgroundDrawable(ColorDrawable(scheme.background.toArgb()))
        val bars = if (nightMode) SystemBarStyle.dark(Color.TRANSPARENT)
            else SystemBarStyle.light(Color.TRANSPARENT, Color.BLACK)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleEditIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // 从系统设置页返回时刷新服务开关状态
        Prefs.ensureNoticeConnection(applicationContext)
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
internal fun MainScaffold(imageExport: ImageExportModel, theme: ThemeTransition) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val context = LocalContext.current
    val uiTick by App.uiTick.collectAsState()

    // 两项系统服务状态（从设置页返回时自动重新检测）
    val accEnabled = remember(uiTick) { Prefs.isAccessibilityEnabled(context) }
    val showRequest = remember(uiTick) { Prefs.showGuideOnLaunch } && !accEnabled

    // 通知跳转 → 打开分类编辑框
    val editRequest by App.editRequest.collectAsState()
    var editing by remember { mutableStateOf<Record?>(null) }
    var adding by remember { mutableStateOf(false) }
    LaunchedEffect(editRequest, editing?.id, adding) {
        val id = editRequest ?: return@LaunchedEffect
        if (editing?.id == id) { App.editRequest.value = null; return@LaunchedEffect }
        if (editing != null || adding) return@LaunchedEffect
        val record = try {
            withContext(Dispatchers.IO) { App.db.getById(id) }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        editing = record
        if (record == null) App.recognition.value = "记录不存在或读取失败"
        App.editRequest.value = null
    }

    Scaffold(
        containerColor = SiteBackground,
        bottomBar = {
            Column(Modifier.fillMaxWidth().background(SiteBackground).navigationBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally) {
                HorizontalDivider(thickness = .5.dp, color = SiteLine)
                Row(Modifier.widthIn(max = 650.dp).fillMaxWidth().selectableGroup()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    TabItem("首页", Icons.Outlined.Home, Icons.Rounded.Home, tab == 0) { tab = 0 }
                    TabItem("明细", Icons.AutoMirrored.Outlined.ReceiptLong, Icons.AutoMirrored.Rounded.ReceiptLong, tab == 1) { tab = 1 }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        FilledIconButton(onClick = { adding = true }, shape = CircleShape,
                            modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Rounded.Add, "手动记账", Modifier.size(29.dp))
                        }
                    }
                    TabItem("统计", Icons.Outlined.PieChart, Icons.Rounded.PieChart, tab == 2) { tab = 2 }
                    TabItem("设置", Icons.Outlined.Settings, Icons.Rounded.Settings, tab == 3) { tab = 3 }
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 640.dp).fillMaxSize()) {
                when (tab) {
                    0 -> HomeScreen()
                    1 -> RecordsScreen()
                    2 -> StatsScreen()
                    3 -> SettingsScreen(imageExport, theme)
                }
            }
        }
    }

    if (showRequest) {
        PermissionRequestDialog(onDismiss = {
            Prefs.setShowGuideOnLaunch(false)
            App.bumpUi()
        })
    }

    if (editing != null || adding) {
        key(editing?.id, adding) {
            AddRecordDialog(initial = editing, onDismiss = { editing = null; adding = false })
        }
    }
}

@Composable
private fun RowScope.TabItem(name: String, outline: ImageVector, filled: ImageVector, active: Boolean, select: () -> Unit) {
    val tint = if (active) ActionAccent else SiteMuted
    Column(Modifier.weight(1f).heightIn(min = 56.dp).selectable(active, role = Role.Tab, onClick = select),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(if (active) filled else outline, null, tint = tint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(2.dp))
        Text(name, color = tint, style = MaterialTheme.typography.labelSmall)
    }
}
