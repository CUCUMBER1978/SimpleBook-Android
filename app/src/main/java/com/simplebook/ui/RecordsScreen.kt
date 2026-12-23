package com.simplebook.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simplebook.App
import com.simplebook.data.Record
import java.util.Calendar

@Composable
fun RecordsScreen() {
    var year by rememberSaveable { mutableIntStateOf(currentYear()) }
    var month by rememberSaveable { mutableIntStateOf(currentMonth()) }
    var editing by remember { mutableStateOf<Record?>(null) }
    var pendingDelete by remember { mutableStateOf<Record?>(null) }

    val records = rememberMonthRecords(year, month)
    val batch = remember(year, month, records) { Batch(records) }
    val expense = remember(records) { records.filter { it.type == 0 }.sumOf { it.amount } }
    val income = remember(records) { records.filter { it.type == 1 }.sumOf { it.amount } }

    // 按天分组并扁平化为列表（天头 + 记录）
    val flat: List<Any> = remember(records) {
        buildList {
            records.groupBy { dayKey(it.time) }
                .toList()
                .sortedByDescending { it.first }
                .forEach { (day, list) ->
                    add(DayHeader(day, list))
                    addAll(list)
                }
        }
    }

    Column(Modifier.fillMaxSize()) {
        MonthSelector(year, month) { y, m -> year = y; month = m }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("支出 ¥${fmt(expense)}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = ExpenseRed)
            Text("收入 ¥${fmt(income)}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = IncomeGreen)
            Text("${records.size}笔", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        BatchHeader("本月明细", batch)
        if (records.isEmpty()) {
            EmptyHint("本月还没有记录")
        } else {
            LazyColumn(Modifier.weight(1f)) {
                items(flat.size) { i ->
                    when (val item = flat[i]) {
                        is DayHeader -> DayHeaderRow(item)
                        is Record -> RecordRow(
                            record = item, batch = batch,
                            onClick = { editing = item },
                            trailing = {
                                IconButton(onClick = { pendingDelete = item }) {
                                    Icon(
                                        Icons.Outlined.Delete,
                                        contentDescription = "删除",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }
        BatchBar(batch)
    }

    if (editing != null) AddRecordDialog(initial = editing, onDismiss = { editing = null })

    pendingDelete?.let { r ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这条记录？") },
            text = { Text("${r.category} ¥${fmt(r.amount)}，删除后不可恢复") },
            confirmButton = {
                TextButton(onClick = {
                    App.db.delete(r.id)
                    App.bump()
                    pendingDelete = null
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } }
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
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 14.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "${cal.get(Calendar.MONTH) + 1}月${cal.get(Calendar.DAY_OF_MONTH)}日 · 周$week",
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (sum > 0) {
            Text("支出 ¥${fmt(sum)}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
