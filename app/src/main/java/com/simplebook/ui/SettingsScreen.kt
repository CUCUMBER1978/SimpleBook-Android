package com.simplebook.ui

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simplebook.App
import com.simplebook.data.Record
import com.simplebook.util.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uiTick by App.uiTick.collectAsState()

    var auto by remember { mutableStateOf(Prefs.autoRecord) }
    var toastOn by remember { mutableStateOf(Prefs.showToastOnRecord) }
    var showClear by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    var count by remember { mutableStateOf(-1L) }

    val acc = remember(uiTick) { Prefs.isAccessibilityEnabled(context) }
    var ocrState by remember { mutableStateOf("验证微信转账和支付宝付款示例图") }
    val stage by App.recognition.collectAsState()
    val checking by com.simplebook.service.PaymentAccessibilityService.preview.collectAsState()
    val connected by App.connected.collectAsState()
    val version by App.dbVersion.collectAsState()
    DemoDialog()
    LaunchedEffect(version) {
        count = withContext(Dispatchers.IO) { App.db.count() }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(buildCsv(App.db.all()).toByteArray(Charsets.UTF_8))
                        } ?: error("无法打开输出流")
                    }.isSuccess
                }
                Toast.makeText(context, if (ok) "已导出 CSV（Excel 可直接打开）" else "导出失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { SectionTitle("自动记账") }
        item {
            SettingsCard {
                SettingSwitchRow("自动识别支付并记账", auto) { v ->
                    auto = v
                    Prefs.setAutoRecord(v)
                }
                HorizontalDivider()
                SettingSwitchRow("识别成功后弹通知", toastOn) { v ->
                    toastOn = v
                    Prefs.setShowToastOnRecord(v)
                }
            }
        }
        item { SectionTitle("支付界面识别") }
        item {
            SettingsCard {
                StatusRow("无障碍服务", connected, when {
                    connected -> "已连接，支付成功后停留约 2 秒"
                    acc -> "开关已开但未连接，请关闭后重新开启"
                    else -> "点此开启「简记账 · 支付界面识别」"
                }) { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                HorizontalDivider()
                if (android.os.Build.VERSION.SDK_INT >= 34) {
                    WindowImageOption("微信", Prefs.wechatImage) { Prefs.wechatImage = it }
                    HorizontalDivider()
                    WindowImageOption("支付宝", Prefs.alipayImage) { Prefs.alipayImage = it }
                    Text(if (auto) stage else "自动记账已暂停", fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp))
                    HorizontalDivider()
                }
                ActionRow("图片自检", ocrState) {
                    if (ocrState != "识别中…") {
                        ocrState = "识别中…"
                        com.simplebook.service.LocalOcr.check { ocrState = it }
                    }
                }
                HorizontalDivider()
                ActionRow(if (checking) "停止试识别" else "试识别真实页面",
                    if (checking) "测试中，不写入账本。点此结束后恢复记账" else "切换到支付结果页，查看上方状态，不写入账本") {
                    if (checking || connected && auto) com.simplebook.service.PaymentAccessibilityService.setPreview(!checking)
                    else Toast.makeText(context, "请先启用自动记账并连接无障碍服务", Toast.LENGTH_SHORT).show()
                }
                HorizontalDivider()
                ActionRow("转账自检", "验证窗口图片识别和红包去重，不写入账本") {
                    if (connected) com.simplebook.service.PaymentAccessibilityService.demo.value =
                        com.simplebook.service.PaymentAccessibilityService.TRANSFER_TEST
                    else Toast.makeText(context, "请先连接无障碍服务", Toast.LENGTH_SHORT).show()
                }
                HorizontalDivider()
                ActionRow("识别自检", "模拟拼单成功，验证自动记账和去重") {
                    if (connected) com.simplebook.service.PaymentAccessibilityService.demo.value = "等待识别"
                    else Toast.makeText(context, "请先连接无障碍服务", Toast.LENGTH_SHORT).show()
                }
            }
        }

        item { SectionTitle("数据") }
        item {
            SettingsCard {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (count >= 0) "共 $count 条记录 · 全部保存在本机" else "统计中…",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                HorizontalDivider()
                ActionRow("导出 CSV", "备份到手机文件，可用 Excel 打开") {
                    exportLauncher.launch("简记账_${yearMonthNow()}.csv")
                }
                HorizontalDivider()
                ActionRow("清空所有数据", "不可恢复，请先导出备份", danger = true) { showClear = true }
            }
        }

        item { SectionTitle("关于") }
        item {
            SettingsCard {
                ActionRow("使用说明与常见问题", "查看自动记账原理") { showHelp = true }
                HorizontalDivider()
                Column(Modifier.padding(16.dp)) {
                    Text("简记账 v2.8.7", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "纯本地记账 · 无网络权限 · 数据不离开手机",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (showClear) {
        AlertDialog(
            onDismissRequest = { showClear = false },
            title = { Text("清空所有数据？") },
            text = { Text("将删除全部 $count 条记录，建议先导出 CSV 备份") },
            confirmButton = {
                TextButton(onClick = {
                    App.db.clearAll()
                    App.bump()
                    count = 0
                    showClear = false
                }) { Text("清空", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showClear = false }) { Text("取消") } }
        )
    }

    if (showHelp) {
        AlertDialog(
            onDismissRequest = { showHelp = false },
            title = { Text("使用说明") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    HelpParagraph("在系统无障碍设置里开启简记账。支付完成后保持结果页可见，识别到明确状态和金额即自动保存，无需悬浮球或通知读取权限。")
                    HelpParagraph("支持微信、支付宝、云闪付、拼多多、京东、淘宝、美团和闲鱼。拼单成功页需显示实付金额。微信出现「待对方确认收款」时按转出记支出，若后续退回请核对明细。")
                    HelpParagraph("Android 14 及以上，在结果文字不完整时对该窗口做本地图片识别，不保留图片。开启微信或支付宝自动图片识别后，读屏未能识别出交易就会尝试识别该窗口图片。受保护页面请手动补记。")
                    HelpParagraph("3 分钟内同来源和钱包跳回商家的同额同方向交易可能被去重。两笔相同金额的付款请核对明细。")
                }
            },
            confirmButton = { TextButton(onClick = { showHelp = false }) { Text("知道了") } }
        )
    }
}

@Composable
private fun WindowImageOption(name: String, initial: Boolean, change: (Boolean) -> Unit) {
    var enabled by remember { mutableStateOf(initial) }
    var show by remember { mutableStateOf(false) }
    SettingSwitchRow("${name}自动图片识别", enabled) { on ->
        if (on) show = true else { enabled = false; change(false) }
    }
    if (show) AlertDialog(
        onDismissRequest = { show = false },
        title = { Text("开启${name}自动图片识别？") },
        text = { Text("开启后先读取页面文字，未识别出交易就会对当前${name}窗口做本机图片识别，可能包括非支付页面。仅明确的单笔支付结果会入账。图片不保存、不上传，受保护窗口会跳过。") },
        dismissButton = { TextButton(onClick = { show = false }) { Text("取消") } },
        confirmButton = { TextButton(onClick = { enabled = true; change(true); show = false }) { Text("同意开启") } })
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        fontSize = 13.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(content = content)
    }
}

@Composable
private fun SettingSwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun StatusRow(title: String, enabled: Boolean, desc: String, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(8.dp).clip(RoundedCornerShape(50))
                        .background(if (enabled) IncomeGreen else ExpenseRed)
                )
                Spacer(Modifier.width(6.dp))
                Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(2.dp))
            Text(desc, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        FilledTonalButton(onClick = onOpen) { Text(if (enabled) "已开启" else "去开启", fontSize = 13.sp) }
    }
}

@Composable
private fun ActionRow(title: String, desc: String, danger: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 14.sp,
                color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(2.dp))
            Text(desc, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(
            Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun HintLine(text: String) {
    Text("· $text", fontSize = 12.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun HelpParagraph(text: String) {
    Text(text, fontSize = 13.sp, lineHeight = 20.sp, color = MaterialTheme.colorScheme.onSurface)
    Spacer(Modifier.height(10.dp))
}

/** 生成 CSV（带 BOM，Excel 打开中文不乱码） */
private fun buildCsv(records: List<Record>): String {
    val sb = StringBuilder("\uFEFF")
    sb.appendLine("时间,类型,金额,分类,备注,来源")
    val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
    records.sortedBy { it.time }.forEach { r ->
        val line = listOf(
            sdf.format(Date(r.time)),
            if (r.type == 0) "支出" else "收入",
            fmt(r.amount),
            csvField(r.category),
            csvField(r.note),
            csvField(r.source)
        ).joinToString(",")
        sb.appendLine(line)
    }
    return sb.toString()
}

private fun csvField(s: String): String = "\"" + s.replace("\"", "\"\"") + "\""

private fun yearMonthNow(): String {
    val cal = Calendar.getInstance()
    return String.format(Locale.CHINA, "%d-%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1)
}
