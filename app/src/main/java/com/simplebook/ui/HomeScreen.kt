package com.simplebook.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
    var showAdd by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Record?>(null) }

    val records = rememberMonthRecords(year, month)
    val batch = remember(year, month, records) { Batch(records.take(30)) }
    val expense = remember(records) { records.filter { it.type == 0 }.sumOf { it.amount } }
    val income = remember(records) { records.filter { it.type == 1 }.sumOf { it.amount } }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 96.dp)
        ) {
            item { Spacer(Modifier.height(8.dp)) }
            item { MonthSelector(year, month) { y, m -> year = y; month = m } }
            item { SummaryCard(month, expense, income) }
            if (expense > 0) item { TopCategories(records) }
            item { AutoRecordBanner() }
            item { BatchHeader("最近记录", batch) }
            if (records.isEmpty()) {
                item { EmptyHint("本月还没有记录，支付后会自动记一笔，也可以点右下角按钮手动记") }
            } else {
                items(batch.rows, key = { it.id }) { r ->
                    RecordRow(r, batch, onClick = { editing = r })
                }
            }
        }

        if (batch.ids.isNotEmpty()) BatchBar(batch, Modifier.align(Alignment.BottomCenter))
        else FloatingActionButton(
            onClick = { showAdd = true },
            modifier = Modifier.align(Alignment.BottomEnd).padding(24.dp),
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = Color.White
        ) {
            Icon(Icons.Rounded.Add, contentDescription = "手动记账")
        }
    }

    if (showAdd) AddRecordDialog(initial = null, onDismiss = { showAdd = false })
    if (editing != null) AddRecordDialog(initial = editing, onDismiss = { editing = null })
}

/** 月度结余卡片 */
@Composable
private fun SummaryCard(month: Int, expense: Double, income: Double) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF2E7D67), Color(0xFF45A184))))
            .padding(22.dp)
    ) {
        Column {
            val today = todayExpense()
            Row {
                listOf("${month}月结余" to income - expense, "今日支出" to today).forEach { (label, amount) ->
                    Column(Modifier.weight(1f)) {
                        Text(label, color = Color.White.copy(alpha = 0.9f), fontSize = 13.sp)
                        val value = "¥" + fmt(amount)
                        Text(value, color = Color.White, fontSize = when {
                            value.length > 11 -> 14.sp
                            value.length > 8 -> 19.sp
                            else -> 25.sp
                        }, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Row {
                Column(Modifier.weight(1f)) {
                    Text("月支出", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                    Spacer(Modifier.height(2.dp))
                    Text("¥" + fmt(expense), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }
                Column(Modifier.weight(1f)) {
                    Text("月收入", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                    Spacer(Modifier.height(2.dp))
                    Text("¥" + fmt(income), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** 支出前三分类 */
@Composable
private fun TopCategories(records: List<Record>) {
    val top = remember(records) {
        records.filter { it.type == 0 }
            .groupBy { it.category }
            .map { (c, list) -> c to list.sumOf { it.amount } }
            .sortedByDescending { it.second }
            .take(3)
    }
    if (top.isEmpty()) return
    val total = records.filter { it.type == 0 }.sumOf { it.amount }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        top.forEach { (cat, amt) ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.weight(1f)
            ) {
                Column(Modifier.padding(14.dp)) {
                    Text(Categories.emojiOf(cat), fontSize = 20.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(cat, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${(amt / total * 100).roundToInt()}%",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Categories.colorOf(cat)
                    )
                    Text("¥" + fmt(amt), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** 自动记账状态提示条 */
@Composable
private fun AutoRecordBanner() {
    val context = LocalContext.current
    val uiTick by App.uiTick.collectAsState()
    val auto = Prefs.autoRecord
    val acc = remember(uiTick) { Prefs.isAccessibilityEnabled(context) }
    val preview by com.simplebook.service.PaymentAccessibilityService.preview.collectAsState()
    val connected by App.connected.collectAsState()
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(when {
                    !auto -> "自动记账已暂停"
                    connected && preview -> "试识别中，暂不写入账本"
                    connected -> "已开启自动记账"
                    acc -> "服务未连接，请重新开关无障碍"
                    else -> "开启支付界面识别"
                }, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                if (connected && auto) Text(if (preview) "结束试识别后恢复自动记账" else "支付成功后停留约 2 秒即可", fontSize = 12.sp)
            }
            if (preview && auto && connected) TextButton(onClick = {
                com.simplebook.service.PaymentAccessibilityService.setPreview(false)
            }) { Text("恢复记账") }
            if (auto && !connected) TextButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }) { Text("去设置") }
            ImportReceipt()
        }
    }
}
