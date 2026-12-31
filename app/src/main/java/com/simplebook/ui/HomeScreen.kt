package com.simplebook.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simplebook.App
import com.simplebook.data.Record
import com.simplebook.util.Categories
import com.simplebook.util.Prefs
import kotlin.math.roundToInt

@Composable
fun HomeScreen() {
    var year by rememberSaveable { mutableIntStateOf(currentYear()) }
    var month by rememberSaveable { mutableIntStateOf(currentMonth()) }
    var editing by remember { mutableStateOf<Record?>(null) }

    val ledger = rememberMonthRecords(year, month)
    val records = ledger.rows.orEmpty()
    val batch = remember(year, month, records) { Batch(records.take(30)) }
    val expense = remember(records) { records.filter { it.type == 0 }.sumOf { it.amount } }
    val income = remember(records) { records.filter { it.type == 1 }.sumOf { it.amount } }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 20.dp)) {
            item { MonthSelector("简记账", year, month, brand = true) { y, m -> year = y; month = m } }
            item { SummaryCard(month, expense.takeIf { ledger.rows != null }, income.takeIf { ledger.rows != null }) }
            item { AutoRecordBanner() }
            if (expense > 0) item { TopCategories(records, expense) }
            item { BatchHeader("最近记录", batch) }
            if (ledger.rows == null) {
                item { LedgerStatus(ledger) }
            } else if (records.isEmpty()) {
                item { EmptyHint("本月还没有记录", hint = "点击下方的 ＋ 手动记一笔，或选择支付截图") }
            } else {
                items(batch.rows, key = { it.id }) { r ->
                    RecordRow(r, batch, onClick = { editing = r })
                }
            }
        }
        BatchBar(batch)
    }
    if (editing != null) AddRecordDialog(initial = editing, onDismiss = { editing = null })
}

/** 路径随卡片尺寸生成并缓存。把线纹限制在右侧，留出数字区。 */
private fun Modifier.balanceArt(nightMode: Boolean) = drawWithCache {
    val w = size.width
    val h = size.height
    val bg = Brush.linearGradient(
        if (nightMode) listOf(Color(0xFF183B36), Color(0xFF112C2B), Color(0xFF102223))
        else listOf(Color(0xFFE1F8F0), Color(0xFFD0F1E6), Color(0xFFBFE8DE)),
        Offset.Zero, Offset(w * .65f, h)
    )
    val glow = Brush.radialGradient(
        listOf(if (nightMode) Color(0x8033AF8C) else Color(0x5536C5A0), Color.Transparent),
        Offset(w * .95f, -h * .09f), w * .55f
    )
    val tint = Brush.horizontalGradient(
        .41f to Color.Transparent,
        .69f to if (nightMode) Color(0x507CFADA) else Color(0x35007862),
        1f to if (nightMode) Color(0xA08FFEDF) else Color(0x88007862)
    )
    val line = Stroke(.52.dp.toPx())
    val threads = List(43) { index ->
        val t = index / 42f
        Path().apply {
            moveTo(.29f * w, (.57f - .45f * t) * h)
            cubicTo(.57f * w, (.8f - 1.18f * t) * h, .66f * w, (-.4f + 1.22f * t) * h,
                1.08f * w, (.28f - .66f * t) * h)
        }
    }
    onDrawBehind {
        drawRect(bg)
        drawRect(glow)
        threads.forEach { drawPath(it, brush = tint, style = line) }
    }
}

@Composable
private fun SummaryCard(month: Int, expense: Double?, income: Double?) {
    val today = todayExpense()
    val shape = RoundedCornerShape(22.dp)
    val nightMode = LocalNightMode.current
    val secondary = if (nightMode) Color(0xFFB6D3CC) else Color(0xFF315E55)
    val line = if (nightMode) Color.White else Color(0xFF005C49)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(shape)
        .balanceArt(nightMode).border(.7.dp, line.copy(.09f), shape)
        .padding(horizontal = 18.dp, vertical = 15.dp)) {
        Text("${month}月结余", style = MaterialTheme.typography.bodyMedium, color = secondary)
        Spacer(Modifier.height(3.dp))
        Money(if (income != null && expense != null) income - expense else null, 36.sp, emphasize = true)
        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = line.copy(.13f), thickness = .6.dp)
        Spacer(Modifier.height(12.dp))
        val metrics = listOf("月支出" to expense, "月收入" to income, "今日支出" to today)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < (218 * LocalDensity.current.fontScale).dp) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    metrics.forEach { (label, amount) ->
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Text(label, style = MaterialTheme.typography.bodySmall, color = secondary)
                            Money(amount, 15.sp)
                        }
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    metrics.forEach { (label, amount) ->
                        Column(Modifier.weight(1f)) {
                            Text(label, style = MaterialTheme.typography.bodySmall, color = secondary)
                            Spacer(Modifier.height(3.dp))
                            Money(amount, 15.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopCategories(records: List<Record>, total: Double) {
    val top = remember(records) {
        records.filter { it.type == 0 }.groupBy { it.category }
            .map { (c, list) -> c to list.sumOf { it.amount } }
            .sortedByDescending { it.second }.take(3)
    }
    if (top.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(top = 14.dp, bottom = 8.dp)) {
        Text("支出分布", style = MaterialTheme.typography.titleMedium, fontSize = 17.sp)
        Spacer(Modifier.height(13.dp))
        Row(Modifier.fillMaxWidth().height(7.dp).clip(CircleShape), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            top.forEach { (cat, amt) ->
                if (amt > 0) Spacer(Modifier.fillMaxHeight().weight((amt / total).toFloat())
                    .background(Categories.colorOf(cat, LocalNightMode.current)))
            }
            val rest = total - top.sumOf { it.second }
            if (rest > .005) Spacer(Modifier.fillMaxHeight().weight((rest / total).toFloat()).background(SiteRaised))
        }
        Spacer(Modifier.height(13.dp))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (top.size == 1 || maxWidth < (top.size * (32 + 60 * LocalDensity.current.fontScale)).dp) {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    top.forEach { (cat, amt) ->
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            CategoryLabel(cat, amt, total)
                            Spacer(Modifier.width(8.dp))
                            Money(amt, 15.sp)
                        }
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    top.forEach { (cat, amt) ->
                        Column(Modifier.weight(1f)) {
                            CategoryLabel(cat, amt, total)
                            Spacer(Modifier.height(5.dp))
                            Money(amt, 15.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryLabel(cat: String, amt: Double, total: Double) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(categoryIcon(cat), null, Modifier.size(16.dp), tint = Categories.colorOf(cat, LocalNightMode.current))
        Spacer(Modifier.width(5.dp))
        Text(cat, color = SiteText, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.width(5.dp))
        Text("${(amt / total * 100).roundToInt()}%", style = MaterialTheme.typography.bodySmall, color = SiteMuted)
    }
}

@Composable
private fun AutoRecordBanner() {
    val context = LocalContext.current
    val uiTick by App.uiTick.collectAsState()
    val auto = Prefs.autoRecord
    val acc = remember(uiTick) { Prefs.isAccessibilityEnabled(context) }
    val connected by App.connected.collectAsState()
    val noticeConnected by App.notificationConnected.collectAsState()
    val notice = noticeConnected && Prefs.notificationReading
    val live = auto && (connected || notice)
    val status = when {
        !auto -> "自动记账已暂停"
        live -> if (connected) "已开启自动记账" else "已开启通知记账"
        acc -> "服务未连接，请重新开关无障碍"
        else -> "开启支付界面识别"
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        val description = @Composable { modifier: Modifier ->
            Column(modifier) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val statusColor = if (live) ActionAccent else if (LocalNightMode.current) Color(0xFFFFB779) else Color(0xFFB35411)
                    Spacer(Modifier.size(7.dp).background(statusColor, CircleShape))
                    Spacer(Modifier.width(7.dp))
                    Text(status, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                if (live) Text(
                    when {
                        connected && notice -> "支付界面和交易通知均已连接"
                        connected -> "支付成功后停留约 2 秒即可"
                        else -> "仅识别支持的交易通知"
                    },
                    style = MaterialTheme.typography.bodySmall, color = SiteMuted
                )
            }
        }
        val actions = @Composable {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (auto && !connected) {
                    TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) {
                        Text("去设置", style = MaterialTheme.typography.labelMedium)
                    }
                }
                ImportReceipt()
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
            if (maxWidth < ((if (live) 245 else 272) * LocalDensity.current.fontScale).dp) {
                Column(Modifier.fillMaxWidth().padding(top = 7.dp)) {
                    description(Modifier.fillMaxWidth())
                    actions()
                }
            } else {
                Row(Modifier.fillMaxWidth().heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) {
                    description(Modifier.weight(1f))
                    actions()
                }
            }
        }
        HorizontalDivider(thickness = .5.dp, color = SiteLine)
    }
}
