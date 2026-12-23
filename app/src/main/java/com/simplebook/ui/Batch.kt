package com.simplebook.ui

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        val all = batch.rows.isNotEmpty() && batch.ids.size == batch.rows.size
        Row(Modifier.height(46.dp).toggleable(all, enabled = batch.rows.isNotEmpty()) {
            batch.ids = if (it) batch.rows.map { row -> row.id }.toSet() else emptySet()
        }, verticalAlignment = Alignment.CenterVertically) {
            Text("全选", color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Checkbox(all, null, enabled = batch.rows.isNotEmpty())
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
    Surface(modifier.fillMaxWidth(), tonalElevation = 3.dp, shadowElevation = 3.dp) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("已选 ${batch.ids.size} 笔", modifier = Modifier.weight(1f))
            TextButton(onClick = { batch.ids = emptySet() }) { Text("取消") }
            TextButton(onClick = {
                if (type == null) Toast.makeText(context, "请分别选择收入或支出", Toast.LENGTH_SHORT).show()
                else { mode = "改分类"; choice = "" }
            }) { Text("改分类") }
            TextButton(onClick = { mode = "删除" }) { Text("删除", color = MaterialTheme.colorScheme.error) }
        }
    }
    if (mode.isNotEmpty()) {
        val deleting = mode == "删除"
        AlertDialog(onDismissRequest = { if (!busy) mode = "" },
            title = { Text(if (deleting) "删除选中的 ${batch.ids.size} 笔记录？" else "修改 ${batch.ids.size} 笔记录的分类") },
            text = {
                if (deleting) Text("删除后无法恢复，请核对选中的记录。")
                else LazyColumn(Modifier.heightIn(max = 330.dp)) {
                    items(Categories.namesOf(type ?: 0)) { (name, emoji) ->
                        TextButton(modifier = Modifier.fillMaxWidth(), onClick = { choice = name }) {
                            Text("$emoji $name" + if (name == choice) "   ✓" else "")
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
                        if (ok) batch.ids = emptySet()
                        else Toast.makeText(context, "未能保存，请重新核对", Toast.LENGTH_SHORT).show()
                        busy = false
                        mode = ""
                    }
                }) { Text(if (deleting) "确认删除" else "确认修改") }
            })
    }
}
