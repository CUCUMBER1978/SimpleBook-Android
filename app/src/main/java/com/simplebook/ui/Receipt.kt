package com.simplebook.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.ui.unit.dp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import com.simplebook.App
import com.simplebook.data.importReceipt
import com.simplebook.data.receiptKey
import com.simplebook.parser.PaymentEvidence
import com.simplebook.parser.PaymentInfo
import com.simplebook.parser.PaymentParser
import com.simplebook.service.LocalOcr
import com.simplebook.util.Prefs
import kotlinx.coroutines.*
import java.util.Calendar

private const val IMPORT_MAX_EDGE = 3200

/**
 * Decode a picker URI in a bounded software bitmap and honour the camera/gallery
 * orientation flag.  Some gallery providers return a stream that can only be
 * opened once, so every pass gets its own stream instead of reusing it.
 */
private fun decodeSelectedBitmap(context: Context, uri: Uri): Bitmap? {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > IMPORT_MAX_EDGE) {
        sample *= 2
    }
    val options = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
        inScaled = false
    }
    val bitmap = resolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, options)
    } ?: return null

    // BitmapFactory does not apply EXIF orientation.  This matters for camera
    // photos that the picker exposes as a portrait image with a rotated stream.
    val orientation = runCatching {
        resolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.setRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.setRotate(-90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
        else -> return bitmap
    }
    val oriented = runCatching {
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }.getOrNull()
    if (oriented == null || oriented === bitmap) return bitmap
    bitmap.recycle()
    return oriented
}

@Composable
fun todayExpense(): Double? {
    val version by App.dbVersion.collectAsState()
    val tick by App.uiTick.collectAsState()
    val today by produceState<Double?>(null, version, tick) {
        while (true) {
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            val start = cal.timeInMillis
            cal.add(Calendar.DATE, 1)
            val end = cal.timeInMillis
            value = try {
                withContext(Dispatchers.IO) {
                    App.db.query(start,end).filter { it.type == 0 }.sumOf { it.amount }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                App.recognition.value = "读取账本失败"
                null
            }
            delay((end - System.currentTimeMillis() + 50).coerceAtLeast(500))
        }
    }
    return today
}

@Composable
fun ImportReceipt() {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var draft by remember { mutableStateOf<PaymentInfo?>(null) }
    var issue by remember { mutableStateOf("") }
    var amounts by remember { mutableStateOf(emptyList<Double>()) }
    var suggestion by remember { mutableStateOf<PaymentInfo?>(null) }
    var ocrPreview by remember { mutableStateOf("") }
    if (issue.isNotBlank()) AlertDialog(
        onDismissRequest = { issue = "" },
        title = { Text("核对截图") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(issue)
            if (ocrPreview.isNotBlank()) {
                Text(
                    "识别到：" + ocrPreview,
                    color = SiteText.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            for (amount in amounts.take(4)) {
                TextButton(onClick = {
                    draft = suggestion?.copy(amount = amount)
                    issue = ""
                }) { Text("选用 ¥" + fmt(amount) + "，核对后保存") }
            }
        } },
        confirmButton = { TextButton(onClick = { issue = "" }) { Text("关闭") } })
    var busy by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            issue = ""
            amounts = emptyList()
            suggestion = null
            ocrPreview = ""
            val input = withContext(Dispatchers.IO) {
                runCatching { decodeSelectedBitmap(context, uri)?.let { it to receiptKey(it) } }.getOrNull()
            }
            if (input == null) {
                busy = false
                Toast.makeText(context, "图片读取失败", Toast.LENGTH_SHORT).show()
            } else LocalOcr.readPayment(input.first, "screenshot") { reading ->
                try {
                    val text = reading?.text
                    val recognized = reading?.payment
                    if (recognized == null) {
                        ocrPreview = text.orEmpty().replace(Regex("\\s+"), " ").trim().take(240)
                        busy = false
                        val conflicts = reading?.conflictingAmounts.orEmpty()
                        amounts = conflicts.ifEmpty { text?.let { PaymentParser.reviewAmounts(it) }.orEmpty() }
                        suggestion = if (text != null && amounts.isNotEmpty()) {
                            Prefs.applyMerchantCategory(PaymentParser.receiptDraft(text, amounts.first(), conflicts.isNotEmpty()))
                        } else null
                        issue = when {
                            text == null -> "无法识别这张图，请换一张清晰的支付截图，或手动记账。"
                            text.isBlank() -> "图中未读到文字，请检查截图是否空白。"
                            conflicts.isNotEmpty() -> "两次识别的金额或收支方向不同，未自动保存。请选择金额后核对。"
                            amounts.isNotEmpty() -> "未能确定唯一的成交结果。请选择实际金额，并核对收支方向和日期。不会自动保存。"
                            else -> "读到了文字，但没有找到明确金额。请裁剪至支付状态和金额区域后重试。"
                        }
                    } else {
                        // 截图识别到唯一有效结果后直接写入账本，不再弹出“核对截图”确认框。
                        // 仍使用 IO 线程写库，保证界面不会因大图识别后的保存操作卡顿。
                        scope.launch {
                            val saved = withContext(Dispatchers.IO) {
                                runCatching {
                                    val info = Prefs.personalize(recognized)
                                    val time = PaymentEvidence.receiptTime(reading.text, info)
                                    val wallet = PaymentEvidence.receiptWallet(reading.text, info)
                                    val id = App.db.importReceipt(info, time ?: System.currentTimeMillis(), input.second, wallet)
                                    if (id > 0) App.bump()
                                    when {
                                        id < 0 -> "这张截图或这笔交易已经记过，未重复保存"
                                        time != null -> {
                                            val date = java.text.SimpleDateFormat("yyyy.MM.dd", java.util.Locale.CHINA)
                                            "已保存到 " + date.format(java.util.Date(time)) + " · ${info.category} ¥" + fmt(info.amount)
                                        }
                                        else -> "已保存到今天 · ${info.category} ¥" + fmt(info.amount)
                                    }
                                }.getOrNull()
                            }
                            busy = false
                            if (saved != null) {
                                draft = null
                                ocrPreview = ""
                                Toast.makeText(context, saved, Toast.LENGTH_SHORT).show()
                            } else {
                                issue = "识别成功，但自动保存失败，请重试或手动录入。"
                            }
                        }
                    }
                } catch (_: Exception) {
                    busy = false
                    issue = "截图识别过程出错，请重试或手动录入。"
                }
            }
        }
    }
    TextButton(
        enabled = !busy,
        onClick = { pick.launch("image/*") },
        contentPadding = PaddingValues(horizontal = 13.dp, vertical = 8.dp),
        colors = ButtonDefaults.textButtonColors(containerColor = SiteRaised, contentColor = SiteText)
    ) {
        Icon(Icons.Outlined.Image, null, Modifier.size(17.dp))
        Spacer(Modifier.width(5.dp))
        Text(if (busy) "识别中" else "选截图", style = MaterialTheme.typography.labelMedium)
    }
    draft?.let { AddRecordDialog(initial = null, draft = it, onDismiss = { draft = null }) }
}
