package com.simplebook.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.simplebook.App
import com.simplebook.data.StatementPlan
import com.simplebook.data.importStatement
import com.simplebook.data.previewStatement
import com.simplebook.parser.StatementFiles
import com.simplebook.parser.StatementParser
import com.simplebook.util.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 只持有用户选中的文件流。原始表格在后台解析后就释放，界面只保留实际会入账的字段。 */
@Composable
internal fun StatementImportDialog(close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var plan by remember { mutableStateOf<StatementPlan?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        error = ""
        busy = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val rows = context.contentResolver.openInputStream(uri)?.use(StatementFiles::rows)
                        ?: error("No stream")
                    val parsed = StatementParser.parse(rows) ?: return@withContext null
                    App.db.previewStatement(parsed.copy(entries = parsed.entries.map {
                        it.copy(payment = Prefs.personalize(it.payment))
                    }))
                }
                when {
                    result == null -> error = "未找到微信或支付宝的个人账单表头。请选择解压后的原始账单。"
                    result.entries.isEmpty() -> error = "没有需要补记的交易。重复 ${result.duplicates} 笔，未成交、不计收支或信息不完整 ${result.skipped} 笔。"
                    else -> plan = result
                }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                error = "无法读取文件。请使用未加密的 CSV 或 XLSX 原始账单，文件不超过 8 MB，记录不超过 1 万笔。"
            } finally { busy = false }
        }
    }

    val shown = plan
    if (shown == null) {
        AlertDialog(
            onDismissRequest = { if (!busy) close() },
            title = { Text(if (busy) "正在本机分类…" else "从账单补记") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth()) else {
                        Text("选择微信或支付宝导出的个人对账单。支持解压后的 CSV 和 XLSX 文件，只读取第一个工作表。")
                        Text("先按原交易时间分类、查重，确认后才写入。不会覆盖账本中已有的记录。", color = SiteMuted)
                        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !busy) { Text("选择账单") } },
            dismissButton = { TextButton(onClick = close, enabled = !busy) { Text("关闭") } }
        )
        return
    }

    var selected by remember(shown) { mutableStateOf(shown.entries.indices.toSet()) }
    val date = remember { SimpleDateFormat("yyyy.MM.dd HH:mm:ss", Locale.CHINA) }
    val totals = remember(selected, shown) {
        val amounts = selected.map { shown.entries[it].payment }
        listOf(0, 1).map { type -> amounts.filter { it.type == type }.sumOf { it.amount } }
    }
    Dialog(onDismissRequest = { if (!busy) close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth().widthIn(max = 560.dp).padding(14.dp).fillMaxHeight(.88f),
            color = SiteSurface, shape = RoundedCornerShape(24.dp)) {
            Column(Modifier.padding(18.dp)) {
                Text("${shown.source}账单 · 补记预览", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(7.dp))
                Text("跳过重复 ${shown.duplicates} 笔，未成交、不计收支或信息不完整 ${shown.skipped} 笔。请核对同额交易和退款。", color = SiteMuted,
                    style = MaterialTheme.typography.bodySmall)
                val all = selected.size == shown.entries.size
                Row(Modifier.fillMaxWidth().toggleable(all, enabled = !busy, role = Role.Checkbox) {
                    selected = if (it) shown.entries.indices.toSet() else emptySet()
                }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("已选 ${selected.size} / ${shown.entries.size} 笔", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.weight(1f))
                    Text("全选", color = ActionAccent, style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.width(8.dp))
                    Checkbox(all, null)
                }
                HorizontalDivider(color = SiteLine)
                LazyColumn(Modifier.weight(1f)) {
                    itemsIndexed(shown.entries) { index, entry ->
                        val info = entry.payment
                        val checked = index in selected
                        Row(Modifier.fillMaxWidth().toggleable(checked, enabled = !busy, role = Role.Checkbox) {
                            selected = if (it) selected + index else selected - index
                        }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(listOfNotNull(info.category, info.merchant).joinToString(" · "),
                                    style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(date.format(Date(entry.time)), color = SiteMuted, style = MaterialTheme.typography.bodySmall)
                            }
                            Text((if (info.type == 0) "−" else "+") + fmt(info.amount),
                                color = if (info.type == 0) ExpenseRed else IncomeGreen,
                                style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.width(8.dp))
                            Checkbox(checked, null)
                        }
                    }
                }
                HorizontalDivider(color = SiteLine)
                Spacer(Modifier.height(10.dp))
                Text("支出 ¥${fmt(totals[0])}    收入 ¥${fmt(totals[1])}", style = MaterialTheme.typography.bodyMedium)
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = close, enabled = !busy) { Text("取消") }
                    Spacer(Modifier.weight(1f))
                    Button(enabled = !busy && selected.isNotEmpty(), onClick = {
                        if (busy) return@Button
                        busy = true
                        val chosen = selected
                        scope.launch {
                            try {
                                val added = withContext(Dispatchers.IO) {
                                    App.db.importStatement(shown, chosen).also { if (it > 0) App.bump() }
                                }
                                Toast.makeText(context, "已补记 $added 笔，跳过新增重复 ${chosen.size - added} 笔", Toast.LENGTH_LONG).show()
                                close()
                            } catch (c: CancellationException) {
                                throw c
                            } catch (_: Exception) {
                                error = "补记未完成，请重新选择账单。"
                            } finally { busy = false }
                        }
                    }) { Text(if (busy) "保存中…" else "补记 ${selected.size} 笔") }
                }
            }
        }
    }
}
