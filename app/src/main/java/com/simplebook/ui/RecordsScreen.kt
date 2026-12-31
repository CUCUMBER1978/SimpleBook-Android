package com.simplebook.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simplebook.App
import com.simplebook.data.Record
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

@Composable
fun RecordsScreen() {
    var year by rememberSaveable { mutableIntStateOf(currentYear()) }
    var month by rememberSaveable { mutableIntStateOf(currentMonth()) }
    var editing by remember { mutableStateOf<Record?>(null) }
    var pendingDelete by remember { mutableStateOf<Record?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val ledger = rememberMonthRecords(year, month)
    val records = ledger.rows.orEmpty()
    val batch = remember(year, month, records) { Batch(records) }
    val expense = remember(records) { records.filter { it.type == 0 }.sumOf { it.amount } }
    val income = remember(records) { records.filter { it.type == 1 }.sumOf { it.amount } }

    val days = remember(records) {
        records.groupBy { dayKey(it.time) }.map { (day, rows) -> DayHeader(day, rows) }
            .sortedByDescending { it.day }
    }
    val header = @Composable {
        MonthSelector("交易明细", year, month) { y, m -> year = y; month = m }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).background(SiteSurface, RoundedCornerShape(18.dp))
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text("月支出", style = MaterialTheme.typography.bodySmall, color = SiteMuted)
                Money(expense.takeIf { ledger.rows != null }, 20.sp, Modifier.padding(top = 4.dp), color = ExpenseRed)
            }
            Column(Modifier.weight(1f)) {
                Text("月收入", style = MaterialTheme.typography.bodySmall, color = SiteMuted)
                Money(income.takeIf { ledger.rows != null }, 20.sp, Modifier.padding(top = 4.dp), color = IncomeGreen)
            }
        }
        BatchHeader(if (ledger.rows != null) "本月明细 · ${records.size} 笔" else "本月明细", batch)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // 横屏或大字号时让顶部汇总也随列表滚动，避免占满可用高度。
        val scrollHeader = maxHeight < (332 * LocalDensity.current.fontScale).dp
        Column(Modifier.fillMaxSize()) {
            if (!scrollHeader) header()
            LazyColumn(Modifier.weight(1f)) {
                if (scrollHeader) item { Column { header() } }
                if (ledger.rows == null) {
                    item { LedgerStatus(ledger) }
                } else if (days.isEmpty()) {
                    item { EmptyHint("本月还没有记录") }
                } else {
                    days.forEach { day ->
                        item(key = "day-" + day.day) { DayHeaderRow(day) }
                        items(day.records, key = { it.id }) { row ->
                            RecordRow(row, batch, onClick = { editing = row }, trailing = {
                                IconButton(onClick = { pendingDelete = row }) {
                                    Icon(Icons.Outlined.Delete, "删除", Modifier.size(19.dp), tint = SiteQuiet)
                                }
                            })
                        }
                    }
                }
            }
            BatchBar(batch)
        }
    }

    if (editing != null) AddRecordDialog(initial = editing, onDismiss = { editing = null })

    pendingDelete?.let { r ->
        AlertDialog(
            onDismissRequest = { if (!deleting) pendingDelete = null },
            title = { Text("删除这条记录？") },
            text = {
                Column {
                    Text("${r.category} ¥${fmt(r.amount)}，删除后不可恢复")
                    if (deleteError) Text("删除失败，请重试", color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(enabled = !deleting, onClick = {
                    if (deleting) return@TextButton
                    deleting = true
                    deleteError = false
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            runCatching {
                                check(App.db.delete(r.id))
                                App.bump()
                            }.isSuccess
                        }
                        if (ok) {
                            deleting = false
                            pendingDelete = null
                        } else {
                            deleting = false
                            deleteError = true
                        }
                    }
                }) { Text(if (deleting) "删除中…" else "删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(enabled = !deleting, onClick = { pendingDelete = null }) { Text("取消") } }
        )
    }
}

private data class DayHeader(val day: Long, val records: List<Record>)

private fun dayKey(time: Long): Long {
    val cal = Calendar.getInstance().apply { timeInMillis = time }
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}

@Composable
private fun DayHeaderRow(header: DayHeader) {
    val cal = Calendar.getInstance().apply { timeInMillis = header.day }
    val week = arrayOf("日", "一", "二", "三", "四", "五", "六")[cal.get(Calendar.DAY_OF_WEEK) - 1]
    val sum = header.records.sumOf { if (it.type == 0) it.amount else 0.0 }
    val label = "${cal.get(Calendar.MONTH) + 1}月${cal.get(Calendar.DAY_OF_MONTH)}日 · 周$week"
    val date = @Composable { Text(label, style = MaterialTheme.typography.bodySmall,
        fontSize = 13.sp, color = SiteMuted) }
    val total = @Composable {
        if (sum > 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("支出 ", style = MaterialTheme.typography.bodySmall, color = SiteMuted)
                Money(sum, 12.sp, color = SiteMuted)
            }
        }
    }
    val modifier = Modifier.fillMaxWidth().background(SiteSurface).padding(horizontal = 18.dp, vertical = 7.dp)
    if (LocalConfiguration.current.screenWidthDp < 236 * LocalDensity.current.fontScale) {
        Column(modifier) { date(); total() }
    } else {
        Row(modifier, Arrangement.SpaceBetween, Alignment.CenterVertically) { date(); total() }
    }
}
