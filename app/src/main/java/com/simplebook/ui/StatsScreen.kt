package com.simplebook.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simplebook.util.Categories
import kotlin.math.roundToInt

@Composable
fun StatsScreen() {
    var year by rememberSaveable { mutableIntStateOf(currentYear()) }
    var month by rememberSaveable { mutableIntStateOf(currentMonth()) }
    var type by rememberSaveable { mutableIntStateOf(0) }
    val ledger = rememberMonthRecords(year, month)
    val records = ledger.rows.orEmpty()
    val data = remember(records, type) {
        records.filter { it.type == type }
            .groupBy { it.category }
            .map { (c, list) -> c to list.sumOf { it.amount } }
            .sortedByDescending { it.second }
    }
    val total = remember(data) { data.sumOf { it.second } }
    val title = if (type == 0) "本月支出" else "本月收入"
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { MonthSelector("收支统计", year, month) { y, m -> year = y; month = m } }
        item { TypeSwitch(type, Modifier.fillMaxWidth().padding(horizontal = 18.dp)) { type = it } }
        if (ledger.rows == null) {
            item { LedgerStatus(ledger) }
        } else if (data.isEmpty()) {
            item { EmptyHint(if (type == 0) "本月还没有支出记录" else "本月还没有收入记录") }
        } else {
            item { DonutChart(data, total, title) }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("分类排行", style = MaterialTheme.typography.titleMedium, fontSize = 17.sp,
                        modifier = Modifier.weight(1f))
                    Text("共 ${data.size} 类", style = MaterialTheme.typography.bodySmall, color = SiteMuted)
                }
            }
            items(data, key = { it.first }) { (cat, amt) -> CategoryBar(cat, amt, total) }
        }
    }
}

@Composable
private fun DonutChart(data: List<Pair<String, Double>>, total: Double, title: String) {
    val nightMode = LocalNightMode.current
    val reveal = remember(data) { Animatable(0f) }
    LaunchedEffect(reveal) { reveal.animateTo(360f, tween(420)) }
    Box(Modifier.fillMaxWidth().padding(vertical = 26.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(210.dp)) {
            val width = 20.dp.toPx()
            val diameter = size.minDimension - width
            var start = -90f
            data.forEach { (cat, amt) ->
                val sweep = if (total > 0) (amt / total * 360).toFloat() else 0f
                val gap = if (data.size > 1) minOf(2.2f, sweep * .22f) else 0f
                val visible = minOf(sweep - gap, reveal.value - (start + 90f) - gap / 2)
                if (visible > 0f) drawArc(
                    color = Categories.colorOf(cat, nightMode), startAngle = start + gap / 2,
                    sweepAngle = visible, useCenter = false,
                    topLeft = Offset(width / 2, width / 2), size = Size(diameter, diameter),
                    style = Stroke(width)
                )
                start += sweep
            }
        }
        Column(Modifier.widthIn(max = 147.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = SiteMuted)
            Spacer(Modifier.height(4.dp))
            Money(total, 24.sp)
        }
    }
}

@Composable
private fun CategoryBar(cat: String, amt: Double, total: Double) {
    val fraction = if (total > 0) (amt / total).toFloat().coerceIn(0f, 1f) else 0f
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        CategoryIcon(cat)
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(cat, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.width(8.dp))
                Text("${(fraction * 100).roundToInt()}%", style = MaterialTheme.typography.bodySmall, color = SiteMuted)
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    Money(amt, 16.sp)
                }
            }
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(SiteRaised)) {
                Spacer(Modifier.fillMaxWidth(fraction).fillMaxHeight()
                    .background(Categories.colorOf(cat, LocalNightMode.current), CircleShape))
            }
        }
    }
}
