package com.simplebook.ui

import android.app.Application
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.simplebook.App
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

internal data class ImageOptions(val all: Boolean, val year: Int, val month: Int, val notes: Boolean) {
    val title = if (all) "全部账单" else "${year}年${month}月账单"
    val name = "简记账_" + if (all) "全部账单" else String.format(Locale.ROOT, "%04d-%02d", year, month)
}

/** 保留选完保存位置前的账本快照。旋转屏幕时不重新写文件，也不把明细放进 saved state。 */
internal class ImageExportModel(app: Application) : AndroidViewModel(app) {
    private data class Destination(val uri: Uri, val folder: Boolean, val selection: ImageOptions)
    private var destination: Destination? = null
    private var options: ImageOptions? = null
    private var images by mutableStateOf<LedgerImages?>(null)
    fun imagesFor(selection: ImageOptions) = images?.takeIf { options == selection }
    var error by mutableStateOf<String?>(null)
        private set
    var progress by mutableIntStateOf(0)
        private set
    var complete by mutableStateOf(false)
        private set
    var stopping by mutableStateOf(false)
        private set

    fun stopAfterPage() {
        stopping = true
    }

    suspend fun prepare(selection: ImageOptions) {
        if (options == selection && images != null) return
        if (destination?.selection != selection) destination = null
        options = selection
        images = null
        error = null
        try {
            images = withContext(Dispatchers.IO) {
                val records = if (selection.all) App.db.all() else App.db.queryMonth(selection.year, selection.month)
                LedgerImages(getApplication(), records, selection.title, selection.notes)
            }
            saveIfReady()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            destination = null
            error = "读取账本失败，请稍后重试"
        } catch (_: OutOfMemoryError) {
            destination = null
            error = "可用内存不足，请尝试按月导出或关闭其他应用"
        }
    }

    fun setDestination(uri: Uri, folder: Boolean, selection: ImageOptions) {
        destination = Destination(uri, folder, selection)
        saveIfReady()
    }

    // 进程在系统文件选择器中被回收时，结果可能早于账本重新加载完成。
    private fun saveIfReady() {
        val (uri, folder, selection) = destination ?: return
        val plan = imagesFor(selection) ?: return
        destination = null
        val name = selection.name
        if (progress != 0 || complete) return
        if (plan.pageCount == 0 || folder != (plan.pageCount > 1)) {
            error = "记录已变化，请重新选择保存位置"
            return
        }
        val app = getApplication<Application>()
        error = null
        viewModelScope.launch {
            var saved = 0
            try {
                val resolver = app.contentResolver
                val parent = if (folder) DocumentsContract.buildDocumentUriUsingTree(uri,
                    DocumentsContract.getTreeDocumentId(uri)) else null
                for (index in 0 until plan.pageCount) {
                    if (stopping) {
                        error = "已停止导出，已保存前 $saved 张图片"
                        return@launch
                    }
                    progress = index + 1
                    withContext(Dispatchers.IO) {
                        val page = (index + 1).toString().padStart(plan.pageCount.toString().length, '0')
                        val target = if (parent == null) uri else checkNotNull(
                            DocumentsContract.createDocument(resolver, parent, "image/png", "${name}_${page}.png")
                        )
                        try {
                            checkNotNull(resolver.openOutputStream(target)).use { plan.writePng(app, index, it) }
                        } catch (e: Throwable) {
                            // 只清理应用在所选目录中新建的失败页，不删除用户直接指定的文件。
                            if (parent != null) runCatching { DocumentsContract.deleteDocument(resolver, target) }
                            throw e
                        }
                    }
                    saved++
                }
                complete = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = (if (saved > 0) "已保存 $saved 张，" else "") + "导出失败，请检查可用空间或更换位置"
            } catch (_: OutOfMemoryError) {
                error = "内存不足，请关闭其他应用后重试"
            } finally {
                progress = 0
                stopping = false
            }
        }
    }

    fun reset() {
        destination = null
        images = null
        options = null
        complete = false
        error = null
    }
}

@Composable
internal fun ImageExportDialog(model: ImageExportModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var all by rememberSaveable { mutableStateOf(true) }
    var year by rememberSaveable { mutableIntStateOf(currentYear()) }
    var month by rememberSaveable { mutableIntStateOf(currentMonth()) }
    var notes by rememberSaveable { mutableStateOf(true) }
    val options = ImageOptions(all, year, month, notes)
    val plan = model.imagesFor(options)
    val pages = plan?.pageCount ?: 0
    val busy = model.progress > 0
    val file = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) model.setDestination(uri, false, options)
    }
    val directory = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) model.setDestination(uri, true, options)
    }
    LaunchedEffect(options) { model.prepare(options) }

    fun close() {
        if (!busy) {
            model.reset()
            onDismiss()
        }
    }
    LaunchedEffect(model.complete) {
        if (model.complete) {
            Toast.makeText(context, "已保存 $pages 张账单图片", Toast.LENGTH_SHORT).show()
            close()
        }
    }

    AlertDialog(
        onDismissRequest = { close() },
        title = { Text("导出为图片") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                if (busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Spacer(Modifier.height(14.dp))
                    Text("正在保存第 ${model.progress} / $pages 张图片…")
                } else {
                    ChoiceSwitch(listOf("全部记录", "按月导出"), if (all) 0 else 1, Modifier.fillMaxWidth()) {
                        all = it == 0
                    }
                    Spacer(Modifier.height(6.dp))
                    if (!all) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        MonthNavigation(year, month) { y, m -> year = y; month = m }
                    }
                    Row(Modifier.fillMaxWidth().toggleable(notes, role = Role.Switch) { notes = it }
                        .heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("包含备注", modifier = Modifier.weight(1f), color = SiteText)
                        Switch(checked = notes, onCheckedChange = null)
                    }
                    HorizontalDivider(color = SiteLine)
                    Spacer(Modifier.height(14.dp))
                    Text(when {
                        plan == null -> if (model.error == null) "正在读取账本…" else ""
                        pages == 0 -> if (all) "暂无记录可导出" else "这个月暂无记录，请选择其他月份"
                        pages == 1 -> "共 ${plan.count} 笔，保存为 1 张 PNG 图片"
                        else -> "共 ${plan.count} 笔，分为 $pages 张 PNG 图片。请选择保存文件夹。"
                    }, style = MaterialTheme.typography.bodyMedium, color = SiteMuted)
                    model.error?.let { Text(it, color = ExpenseRed) }
                }
            }
        },
        confirmButton = {
            if (!busy) Button(enabled = pages > 0, onClick = {
                try {
                    if (pages == 1) file.launch("${options.name}.png") else directory.launch(null)
                } catch (_: android.content.ActivityNotFoundException) {
                    Toast.makeText(context, "未找到可用的文件管理器", Toast.LENGTH_SHORT).show()
                }
            }) { Text(if (pages > 1) "选择文件夹" else "保存图片") }
        },
        dismissButton = {
            if (!busy) TextButton(onClick = { close() }) { Text("取消") }
            else if (model.progress < pages) TextButton(
                enabled = !model.stopping, onClick = model::stopAfterPage
            ) { Text(if (model.stopping) "正在停止…" else "停止导出") }
        }
    )
}
