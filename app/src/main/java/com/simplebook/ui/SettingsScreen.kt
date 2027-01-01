package com.simplebook.ui

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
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
internal fun SettingsScreen(imageExport: ImageExportModel, theme: ThemeTransition) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uiTick by App.uiTick.collectAsState()

    var auto by remember(uiTick) { mutableStateOf(Prefs.autoRecord) }
    var toastOn by remember(uiTick) { mutableStateOf(Prefs.showToastOnRecord) }
    var showImageExport by rememberSaveable { mutableStateOf(false) }
    var showImport by rememberSaveable { mutableStateOf(false) }
    var showClear by remember { mutableStateOf(false) }
    var showHelp by remember { mutableStateOf(false) }
    var learn by remember { mutableStateOf(Prefs.learnCorrections) }
    var count by remember { mutableLongStateOf(-1L) }
    var clearing by remember { mutableStateOf(false) }

    val acc = remember(uiTick) { Prefs.isAccessibilityEnabled(context) }
    val stage by App.recognition.collectAsState()
    val connected by App.connected.collectAsState()
    val notices by App.notificationConnected.collectAsState()
    val version by App.dbVersion.collectAsState()
    LaunchedEffect(version) {
        count = try {
            withContext(Dispatchers.IO) { App.db.count() }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            -1L
        }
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

    LazyColumn(Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 30.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                PageTitle("设置")
                Spacer(Modifier.weight(1f))
                ThemeSwitch(theme)
            }
        }
        item { SectionTitle("自动记账") }
        item {
            SettingsCard {
                SettingSwitchRow(Icons.Outlined.AutoAwesome, "自动识别支付并记账", auto) { v ->
                    auto = v
                    Prefs.setAutoRecord(v)
                    App.bumpUi()
                }
                SettingsDivider()
                SettingSwitchRow(Icons.Outlined.Notifications, "识别成功后弹通知", toastOn) { v ->
                    toastOn = v
                    Prefs.setShowToastOnRecord(v)
                }
                SettingsDivider()
                SettingSwitchRow(Icons.Outlined.School, "参考我改过的商家分类", learn) { v ->
                    learn = v
                    Prefs.learnCorrections = v
                }
                Text("同一家店连续两次改成同一类后，遇到用途不明确的消费就沿用。具体商品和勾选记住的分类优先。",
                    style = MaterialTheme.typography.bodySmall, color = SiteMuted,
                    modifier = Modifier.padding(start = 50.dp, end = 18.dp, bottom = 15.dp))
            }
        }
        item { SectionTitle("支付界面识别") }
        item {
            SettingsCard {
                StatusRow("无障碍服务", connected, when {
                    connected -> "已连接，支付成功后停留约 2 秒"
                    acc -> "开关已开但未连接，请关闭后重新开启"
                    else -> "开启「简记账 · 支付界面识别」"
                }) { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                if (android.os.Build.VERSION.SDK_INT >= 34) {
                    SettingsDivider()
                    WindowImageOption("微信", Prefs.wechatImage) { Prefs.wechatImage = it }
                    SettingsDivider()
                    WindowImageOption("支付宝", Prefs.alipayImage) { Prefs.alipayImage = it }
                }
                Row(Modifier.fillMaxWidth().padding(14.dp, 4.dp, 14.dp, 14.dp)
                    .background(SiteRaised, RoundedCornerShape(12.dp)).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.size(7.dp).background(if ((connected || notices && Prefs.notificationReading) && auto) ActionAccent else SiteQuiet, CircleShape))
                    Spacer(Modifier.width(9.dp))
                    Text(if (auto) stage else "自动记账已暂停", style = MaterialTheme.typography.bodySmall, color = SiteMuted)
                }
            }
        }
        item { SectionTitle("交易通知识别") }
        item { NotificationOption(uiTick, notices, auto) }
        item { SectionTitle("数据") }
        item {
            SettingsCard {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    SettingIcon(Icons.Outlined.Storage)
                    Text(if (count >= 0) "共 $count 条记录 · 全部保存在本机" else "统计中…",
                        style = MaterialTheme.typography.bodyMedium)
                }
                SettingsDivider()
                ActionRow(Icons.Outlined.FileUpload, "从账单补记", "微信、支付宝 · 自动分类和查重") {
                    showImport = true
                }
                SettingsDivider()
                ActionRow(Icons.Outlined.FileDownload, "导出 CSV", "备份到手机文件，可用 Excel 打开") {
                    exportLauncher.launch("简记账_${yearMonthNow()}.csv")
                }
                SettingsDivider()
                ActionRow(Icons.Outlined.Image, "导出为图片", "按月或全部导出收支汇总和明细（PNG）") {
                    showImageExport = true
                }
                SettingsDivider()
                ActionRow(Icons.Outlined.DeleteOutline, "清空所有数据", "不可恢复，请先导出备份", danger = true) { showClear = true }
            }
        }
        item { SectionTitle("关于") }
        item {
            SettingsCard {
                ActionRow(Icons.AutoMirrored.Outlined.HelpOutline, "使用说明与常见问题", "查看自动记账原理") { showHelp = true }
            }
            Column(Modifier.fillMaxWidth().padding(top = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Brand()
                Spacer(Modifier.height(8.dp))
                Text("简记账 v3.1.4", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text("纯本地记账 · 无网络权限 · 数据不离开手机", style = MaterialTheme.typography.bodySmall, color = SiteMuted)
            }
        }
    }

    if (showImageExport) ImageExportDialog(imageExport) { showImageExport = false }
    if (showImport) StatementImportDialog { showImport = false }

    if (showClear) {
        AlertDialog(
            onDismissRequest = { showClear = false },
            title = { Text("清空所有数据？") },
            text = { Text("将删除全部" + (if (count >= 0) " $count 条" else "") + "记录和记住的商家分类。建议先导出 CSV 备份记录。") },
            confirmButton = {
                TextButton(onClick = {
                    if (clearing) return@TextButton
                    clearing = true
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            runCatching {
                                App.db.clearAll()
                                Prefs.clearMerchantCategories()
                                App.bump()
                            }.isSuccess
                        }
                        clearing = false
                        if (ok) {
                            count = 0
                            showClear = false
                        } else {
                            Toast.makeText(context, "清空失败，请重试", Toast.LENGTH_SHORT).show()
                        }
                    }
                }, enabled = !clearing) { Text(if (clearing) "清空中…" else "清空", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(enabled = !clearing, onClick = { showClear = false }) { Text("取消") } }
        )
    }

    if (showHelp) {
        AlertDialog(
            onDismissRequest = { showHelp = false },
            title = { Text("使用说明") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    HelpParagraph("在系统无障碍设置里开启简记账。支付完成后保持结果页可见，识别到明确状态和金额即自动保存，无需悬浮球或通知读取权限。")
                    HelpParagraph("支持微信、支付宝、云闪付、拼多多、京东、淘宝、美团、闲鱼、美团外卖、淘宝闪购、大众点评、滴滴出行、铁路12306、携程旅行、天猫和转转。结算页只用于补全同额支付的商家和分类，不能单独记账。")
                    HelpParagraph("微信转出后出现「待对方确认收款」会按支出记录。有明确的转账用途时会细分，如房租归居住、饭费归餐饮。确认收到的退款单列为退款收入。明确的本人账户划转、提现及还信用卡会跳过。")
                    HelpParagraph("优先参考你记住的分类和明确的商品、账单分类，再看商家和平台。缺少用途时记为「其他」或「其他收入」。点开记录可查看依据和修改分类。")
                    HelpParagraph("开启交易通知识别后，可从支持的钱包、银行应用新发的通知补记交易。系统隐藏正文、没有推送或格式不明时无法识别。不读取短信。")
                    HelpParagraph("点击底部的 ＋ 记一笔。点一条记录可以编辑，长按记录或点左侧的分类图标可以多选，再批量修改分类或删除。")
                    HelpParagraph("Android 14 及以上可在结果文字不完整时对该窗口做本机图片识别，不保留图片。开启微信或支付宝自动图片识别后，也会尝试补齐商家和分类。受保护页面请手动补记。")
                    HelpParagraph("能读到明确交易时间时，会跳过超过 3 分钟的历史记录。核对旧账单时，建议先暂停自动记账，以免未显示时间的旧交易被重复记入。")
                    HelpParagraph("有可比的交易号时会区分同额交易。缺少交易号和店名的同额同方向交易，3 分钟内可能被当成同一笔。点击记录可核对分类。")
                    HelpParagraph("首页「选截图」对明确的单笔结果自动保存。识别出完整交易日期和时间时按原时间记账，否则记到今天。相同图片或已核实的同一流水号会跳过。")
                    HelpParagraph("漏记时，可用「设置 → 从账单补记」选择微信或支付宝导出的 CSV、XLSX 个人账单。先预览分类和合计，再勾选要补记的交易。")
                }
            },
            confirmButton = { TextButton(onClick = { showHelp = false }) { Text("知道了") } }
        )
    }
}

@Composable
private fun NotificationOption(uiTick: Int, connected: Boolean, auto: Boolean) {
    val context = LocalContext.current
    val granted = remember(uiTick, connected) { Prefs.hasNotificationAccess(context) }
    var enabled by remember(uiTick) { mutableStateOf(Prefs.notificationReading) }
    var explain by rememberSaveable { mutableStateOf(false) }
    fun openSettings() {
        if (!Prefs.openNotificationAccess(context))
            Toast.makeText(context, "请在系统设置中搜索「通知使用权」", Toast.LENGTH_LONG).show()
    }
    fun change(value: Boolean) {
        enabled = value
        Prefs.notificationReading = value
        App.bumpUi()
    }
    SettingsCard {
        SettingSwitchRow(Icons.Outlined.NotificationsActive, "从交易通知补记", enabled) {
            if (it) explain = true else change(false)
        }
        val description = when {
            !enabled -> "可选。识别微信、支付宝、云闪付和部分银行应用的单笔动账通知。"
            !granted -> "还需在系统中允许简记账读取通知。"
            !auto -> "自动记账已暂停，通知不会入账。"
            !connected -> "已授权，等待系统连接通知服务。"
            else -> "已连接。只处理新通知，同一笔交易会尝试合并。"
        }
        Text(description, style = MaterialTheme.typography.bodySmall, color = SiteMuted,
            modifier = Modifier.padding(start = 50.dp, end = 18.dp, bottom = 14.dp))
        if (enabled || granted) {
            SettingsDivider()
            ActionRow(Icons.Outlined.VerifiedUser, "系统通知使用权",
                if (granted) "已授权 · 点此可撤销" else "前往授权") { openSettings() }
        }
    }
    if (explain) AlertDialog(
        onDismissRequest = { explain = false },
        title = { Text("允许从交易通知补记？") },
        text = { Text("系统通知使用权会让应用接触到通知内容。简记账先筛选钱包和银行应用，跳过会话、汇总和过期通知，只在本机识别明确的单笔交易。不会查询历史通知、读取短信或保存通知原文。\n\n可在这里随时关闭，也可在系统设置中撤销授权。") },
        confirmButton = { TextButton(onClick = {
            explain = false
            change(true)
            if (!granted) openSettings()
        }) { Text(if (granted) "开启" else "去授权") } },
        dismissButton = { TextButton(onClick = { explain = false }) { Text("取消") } }
    )
}

@Composable
private fun ThemeSwitch(theme: ThemeTransition) {
    val view = LocalView.current
    val nightMode = theme.nightMode
    Row(Modifier.width(IntrinsicSize.Max).selectableGroup().graphicsLayer()
        .onGloballyPositioned { theme.switchBounds = it.boundsInRoot() }
        .drawBehind {
            val progress = theme.nightProgress
            val corner = CornerRadius(size.height / 2f)
            drawRoundRect(lerp(DayScheme.surfaceVariant, NightScheme.surfaceVariant, progress), cornerRadius = corner)
            val inset = 4.dp.toPx()
            val half = size.width / 2f
            val position = if (layoutDirection == LayoutDirection.Ltr) progress else 1f - progress
            drawRoundRect(
                color = lerp(DayScheme.primary, NightScheme.primary, progress),
                topLeft = Offset(inset + half * position, inset),
                size = Size(half - 2 * inset, size.height - 2 * inset),
                cornerRadius = corner
            )
        }) {
        ThemeOption("白天", Icons.Outlined.LightMode, !nightMode,
            { lerp(DayScheme.onPrimary, NightScheme.onSurfaceVariant, theme.nightProgress) }) { theme.select(false, view) }
        ThemeOption("黑夜", Icons.Outlined.DarkMode, nightMode,
            { lerp(DayScheme.onSurfaceVariant, NightScheme.onPrimary, theme.nightProgress) }) { theme.select(true, view) }
    }
}

@Composable
private fun RowScope.ThemeOption(
    label: String, icon: ImageVector, selected: Boolean, tint: () -> Color, onSelect: () -> Unit
) {
    Row(Modifier.weight(1f).clip(CircleShape)
        .selectable(selected, role = Role.RadioButton) { if (!selected) onSelect() }
        .heightIn(min = 48.dp).padding(horizontal = 17.dp, vertical = 8.dp)
        // 仅在绘制阶段更新图标和文字颜色，避免逐帧测量文字。
        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        .drawWithContent {
            drawContent()
            drawRect(tint(), blendMode = BlendMode.SrcIn)
        },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp), tint = Color.White)
        Spacer(Modifier.width(5.dp))
        Text(label, color = Color.White, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun WindowImageOption(name: String, initial: Boolean, change: (Boolean) -> Unit) {
    var enabled by remember(initial) { mutableStateOf(initial) }
    var show by remember { mutableStateOf(false) }
    SettingSwitchRow(if (name == "微信") Icons.Outlined.Forum else Icons.Outlined.AccountBalanceWallet, "${name}自动图片识别", enabled) { on ->
        if (on) show = true else { enabled = false; change(false) }
    }
    if (show) AlertDialog(
        onDismissRequest = { show = false },
        title = { Text("开启${name}自动图片识别？") },
        text = { Text("先读取页面文字。未识别出交易或缺少商家、分类时，会在本机识别当前${name}窗口图片，可能包括非支付页面。只记录明确的单笔支付结果。图片不保存、不上传，受保护窗口会跳过。") },
        dismissButton = { TextButton(onClick = { show = false }) { Text("取消") } },
        confirmButton = { TextButton(onClick = { enabled = true; change(true); show = false }) { Text("同意开启") } })
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = SiteMuted,
        modifier = Modifier.padding(start = 3.dp, top = 20.dp, bottom = 9.dp))
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = SiteSurface) {
        Column(content = content)
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(Modifier.padding(start = 50.dp, end = 14.dp), thickness = .5.dp, color = SiteLine)
}

@Composable
private fun SettingIcon(icon: ImageVector, danger: Boolean = false) {
    Icon(icon, null, Modifier.size(21.dp), tint = if (danger) ExpenseRed else SiteMuted)
    Spacer(Modifier.width(13.dp))
}

@Composable
private fun SettingSwitchRow(icon: ImageVector, title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange)
        .heightIn(min = 58.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        SettingIcon(icon)
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(6.dp))
        Switch(
            checked = checked, onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = AccentInk, checkedTrackColor = ActionAccent,
                checkedBorderColor = ActionAccent, uncheckedThumbColor = SiteMuted,
                uncheckedTrackColor = SiteRaised, uncheckedBorderColor = SiteQuiet
            )
        )
    }
}

@Composable
private fun StatusRow(title: String, enabled: Boolean, desc: String, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        SettingIcon(Icons.Outlined.AccessibilityNew)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(3.dp))
            Text(desc, style = MaterialTheme.typography.bodySmall, color = SiteMuted)
        }
        Spacer(Modifier.width(6.dp))
        FilledTonalButton(onClick = onOpen, contentPadding = PaddingValues(horizontal = 13.dp),
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = if (enabled) MaterialTheme.colorScheme.primaryContainer else SiteRaised,
                contentColor = ActionAccent
            )) { Text(if (enabled) "已开启" else "去开启", style = MaterialTheme.typography.labelMedium) }
    }
}

@Composable
private fun ActionRow(icon: ImageVector, title: String, desc: String, danger: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        SettingIcon(icon, danger)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = if (danger) ExpenseRed else SiteText)
            Spacer(Modifier.height(3.dp))
            Text(desc, style = MaterialTheme.typography.bodySmall, color = SiteMuted)
        }
        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp), tint = SiteQuiet)
    }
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
