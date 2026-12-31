package com.simplebook.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.simplebook.App
import com.simplebook.data.Record
import com.simplebook.util.Categories
import kotlinx.coroutines.*

class Batch(val rows: List<Record>) {
    var ids by mutableStateOf(emptySet<Long>())
    fun toggle(id: Long) { ids = if (id in ids) ids - id else ids + id }
}

@Composable
fun BatchHeader(label: String, batch: Batch) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 18.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            style = MaterialTheme.typography.titleMedium, fontSize = 17.sp,
            color = SiteText,
            modifier = Modifier.weight(1f)
        )
        val all = batch.rows.isNotEmpty() && batch.ids.size == batch.rows.size
        if (batch.rows.isNotEmpty()) Row(Modifier.heightIn(min = 48.dp).toggleable(all, role = Role.Checkbox) {
            batch.ids = if (it) batch.rows.map { row -> row.id }.toSet() else emptySet()
        }, verticalAlignment = Alignment.CenterVertically) {
            Text("全选", color = if (all) ActionAccent else SiteMuted, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.width(3.dp))
            Checkbox(all, null, colors = CheckboxDefaults.colors(uncheckedColor = SiteQuiet))
        }
    }
}

@Composable
fun BatchBar(batch: Batch, modifier: Modifier = Modifier) {
    if (batch.ids.isEmpty()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by remember(batch) { mutableStateOf("") }
    var choice by remember(batch) { mutableStateOf("") }
    var busy by remember(batch) { mutableStateOf(false) }
    val type = batch.rows.filter { it.id in batch.ids }.map { it.type }.distinct().singleOrNull()
    BackHandler(enabled = mode.isEmpty()) { batch.ids = emptySet() }
    Surface(
        modifier.fillMaxWidth(), shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = SiteSurface,
        contentColor = SiteText,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        val actions = @Composable {
            TextButton(onClick = { batch.ids = emptySet() }) { Text("取消", color = SiteText) }
            TextButton(onClick = {
                if (type == null) Toast.makeText(context, "请分别选择收入或支出", Toast.LENGTH_SHORT).show()
                else { mode = "改分类"; choice = "" }
            }) { Text("改分类") }
            TextButton(onClick = { mode = "删除" }) { Text("删除", color = MaterialTheme.colorScheme.error) }
        }
        BoxWithConstraints(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            val count = "已选 ${batch.ids.size} 笔"
            if (maxWidth < (280 * LocalDensity.current.fontScale).dp) {
                Column(Modifier.fillMaxWidth()) {
                    Text(count, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 6.dp))
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { actions() }
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(count, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f).padding(start = 6.dp))
                    actions()
                }
            }
        }
    }
    if (mode.isNotEmpty()) {
        val deleting = mode == "删除"
        AlertDialog(onDismissRequest = { if (!busy) mode = "" },
            title = { Text(if (deleting) "删除选中的 ${batch.ids.size} 笔记录？" else "修改 ${batch.ids.size} 笔记录的分类") },
            text = {
                if (deleting) Text("删除后无法恢复，请核对选中的记录。")
                else LazyColumn(Modifier.heightIn(max = 330.dp)) {
                    items(Categories.namesOf(type ?: 0)) { (name, _) ->
                        Row(Modifier.fillMaxWidth().clickable { choice = name }.padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            CategoryIcon(name)
                            Text(name, modifier = Modifier.weight(1f).padding(start = 12.dp),
                                color = if (name == choice) ActionAccent else SiteText)
                            if (name == choice) Icon(Icons.Rounded.Check, "已选", tint = ActionAccent)
                        }
                    }
                }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { mode = "" }) { Text("取消") } },
            confirmButton = {
                TextButton(enabled = !busy && (deleting || choice.isNotEmpty()), onClick = {
                    busy = true
                    val ids = batch.ids
                    val category = if (deleting) null else choice
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            runCatching { App.db.batch(ids, category, type); App.bump() }.isSuccess
                        }
                        if (ok) {
                            batch.ids = emptySet()
                            mode = ""
                        } else {
                            Toast.makeText(context, "未能保存，请重新核对", Toast.LENGTH_SHORT).show()
                        }
                        busy = false
                    }
                }) { Text(if (deleting) "确认删除" else "确认修改",
                    color = if (deleting) ExpenseRed else androidx.compose.ui.graphics.Color.Unspecified) }
            })
    }
}
