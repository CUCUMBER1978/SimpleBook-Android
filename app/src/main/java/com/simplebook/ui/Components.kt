package com.simplebook.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simplebook.App
import com.simplebook.data.Record
import com.simplebook.util.Categories
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Calendar

/** 金额格式化：恒两位小数 */
fun fmt(v: Double): String =
    BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).toPlainString()

fun currentYear(): Int = Calendar.getInstance().get(Calendar.YEAR)
fun currentMonth(): Int = Calendar.getInstance().get(Calendar.MONTH) + 1

fun prevMonth(y: Int, m: Int): Pair<Int, Int> = if (m == 1) (y - 1) to 12 else y to (m - 1)
fun nextMonth(y: Int, m: Int): Pair<Int, Int> = if (m == 12) (y + 1) to 1 else y to (m + 1)

/** 某月记录，数据库变化时自动刷新 */
@Composable
fun rememberMonthRecords(year: Int, month: Int): List<Record> {
    val version by App.dbVersion.collectAsState()
    val records by produceState(emptyList<Record>(), year, month, version) {
        value = emptyList()
        value = withContext(Dispatchers.IO) { App.db.queryMonth(year, month) }
    }
    return records
}

/** 月份切换器：点中间日期可任意跳转月份 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonthSelector(year: Int, month: Int, onChange: (Int, Int) -> Unit) {
    var showPicker by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = { val (y, m) = prevMonth(year, month); onChange(y, m) }) {
            Icon(Icons.Rounded.ChevronLeft, contentDescription = "上个月")
        }
        Text(
            text = "${year}年${month}月  ▾",
            modifier = Modifier.weight(1f).clickable { showPicker = true },
            textAlign = TextAlign.Center,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold
        )
        IconButton(onClick = { val (y, m) = nextMonth(year, month); onChange(y, m) }) {
            Icon(Icons.Rounded.ChevronRight, contentDescription = "下个月")
        }
    }

    if (showPicker) {
        val initMillis = remember(year, month) {
            Calendar.getInstance().apply { set(year, month - 1, 1) }.timeInMillis
        }
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initMillis)
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { ms ->
                        val cal = Calendar.getInstance().apply { timeInMillis = ms }
                        onChange(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1)
                    }
                    showPicker = false
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) { Text("取消") }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }
}

/** 一条记录行：点击编辑，可选尾部操作（如删除按钮） */
@Composable
fun RecordRow(record: Record, batch: Batch, onClick: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    val timeText = remember(record.time) {
        val cal = Calendar.getInstance().apply { timeInMillis = record.time }
        String.format("%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
    }
    val sub = listOfNotNull(
        timeText,
        record.note.takeIf { it.isNotBlank() },
        record.source.takeIf { it.isNotBlank() }
    ).joinToString(" · ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (record.id in batch.ids) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent)
            .clickable { if (batch.ids.isEmpty()) onClick() else batch.toggle(record.id) }
            .padding(start = 4.dp, end = 14.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        androidx.compose.material3.Checkbox(record.id in batch.ids, { batch.toggle(record.id) })
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(Categories.colorOf(record.category).copy(alpha = 0.13f)),
            contentAlignment = Alignment.Center
        ) {
            Text(Categories.emojiOf(record.category), fontSize = 20.sp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(record.category, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(2.dp))
            Text(
                text = sub,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = (if (record.type == 1) "+" else "-") + "¥" + fmt(record.amount),
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = if (record.type == 1) IncomeGreen else ExpenseRed
        )
        if (batch.ids.isEmpty()) trailing?.invoke()
    }
}

/** 空状态提示 */
@Composable
fun EmptyHint(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxWidth().padding(vertical = 60.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
    }
}
