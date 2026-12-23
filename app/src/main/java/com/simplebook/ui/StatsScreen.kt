package com.simplebook.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simplebook.util.Categories
import kotlin.math.roundToInt

@Composable
fun StatsScreen() {
    var year by rememberSaveable { mutableIntStateOf(currentYear()) }
    var month by rememberSaveable { mutableIntStateOf(currentMonth()) }
    var type by rememberSaveable { mutableIntStateOf(0) }

    val records = rememberMonthRecords(year, month)
    val data = remember(records, type) {
        records.filter { it.type == type }
            .groupBy { it.category }
            .map { (c, list) -> c to list.sumOf { it.amount } }
            .sortedByDescending { it.second }
    }
    val total = remember(data) { data.sumOf { it.second } }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { MonthSelector(year, month) { y, m -> year = y; month = m } }
        item {
            Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = type == 0, onClick = { type = 0 }, label = { Text("支出") })
                FilterChip(selected = type == 1, onClick = { type = 1 }, label = { Text("收入") })
            }
        }
        if (data.isEmpty()) {
            item { EmptyHint(if (type == 0) "本月还没有支出记录" else "本月还没有收入记录") }
        } else {
            item {
                DonutChart(
                    data = data,
                    total = total,
                    centerTitle = if (type == 0) "本月支出" else "本月收入",
                    modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)
                )
            }
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)
                ) {
                    Column(Modifier.padding(16.dp)) {
                        data.forEach { (cat, amt) ->
                            CategoryBar(cat, amt, total)
                        }
                    }
                }
            }
        }
    }
}

/** 环形占比图 */
@Composable
private fun DonutChart(
    data: List<Pair<String, Double>>,
    total: Double,
    centerTitle: String,
    modifier: Modifier
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(190.dp)) {
            var start = -90f
            data.forEach { (cat, amt) ->
                val sweep = if (total > 0) (amt / total * 360f).toFloat() else 0f
                drawArc(
                    color = Categories.colorOf(cat),
                    startAngle = start,
                    sweepAngle = sweep,
                    useCenter = false,
                    style = Stroke(width = 26.dp.toPx(), cap = StrokeCap.Butt)
                )
                start += sweep
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(centerTitle, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(2.dp))
            Text("¥" + fmt(total), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** 分类金额条 */
@Composable
private fun CategoryBar(cat: String, amt: Double, total: Double) {
    val pct = if (total > 0) (amt / total).toFloat() else 0f
    Column(Modifier.padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(10.dp).clip(RoundedCornerShape(50)).background(Categories.colorOf(cat))
            )
            Spacer(Modifier.width(8.dp))
            Text(
                Categories.emojiOf(cat) + " " + cat,
                fontSize = 14.sp,
                modifier = Modifier.weight(1f)
            )
            Text("¥" + fmt(amt), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(8.dp))
            Text(
                "${(pct * 100).roundToInt()}%",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Box(
                Modifier.fillMaxWidth(pct.coerceIn(0f, 1f)).height(6.dp)
                    .clip(RoundedCornerShape(50)).background(Categories.colorOf(cat))
            )
        }
    }
}
