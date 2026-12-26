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
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.simplebook.App
import com.simplebook.parser.PaymentInfo
import com.simplebook.parser.PaymentParser
import com.simplebook.service.LocalOcr
import com.simplebook.service.PaymentAccessibilityService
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
fun todayExpense(): Double {
    val version by App.dbVersion.collectAsState()
    val tick by App.uiTick.collectAsState()
    val today by produceState(0.0, version, tick) {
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
                0.0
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
    var transfer by remember { mutableStateOf(false) }
    var ocrPreview by remember { mutableStateOf("") }
    if (issue.isNotBlank()) AlertDialog(
        onDismissRequest = { issue = "" },
        title = { Text("核对截图") },
        text = { Column {
            Text(issue)
            if (ocrPreview.isNotBlank()) {
                Text(
                    "识别到：" + ocrPreview,
                    color = SiteWhite.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.bodySmall
                )
            }
            for (amount in amounts.take(4)) {
                TextButton(onClick = {
                    val category = if (transfer) "转账" else "餐饮"
                    draft = PaymentInfo(amount, 0, category, "", "截图导入", false)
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
            val bitmap = withContext(Dispatchers.IO) {
                runCatching { decodeSelectedBitmap(context, uri) }.getOrNull()
            }
            if (bitmap == null) {
                busy = false
                Toast.makeText(context, "图片读取失败", Toast.LENGTH_SHORT).show()
            } else LocalOcr.readPayment(bitmap, "screenshot") { text ->
                try {
                    ocrPreview = text.orEmpty().replace(Regex("\\s+"), " ").trim().take(240)
                    val recognized = text?.let { PaymentParser.parseScreen("screenshot", it) }
                    if (recognized == null) {
                        busy = false
                        amounts = text?.let { PaymentParser.reviewAmounts(it) }.orEmpty()
                        transfer = text?.contains("转账") == true || text?.contains("确认收款") == true
                        issue = when {
                            text == null -> "设备文字识别服务未能处理这张图，请在设置中运行图片自检。"
                            text.isBlank() -> "图中未读到文字，请检查截图是否空白。"
                            amounts.isNotEmpty() -> "未能确定唯一的成交结果。请选择实际金额，并核对收支方向和日期。不会自动保存。"
                            else -> "读到了文字，但没有找到明确金额。请裁剪至支付状态和金额区域后重试。"
                        }
                    } else {
                        // 截图识别到唯一有效结果后直接写入账本，不再弹出“核对截图”确认框。
                        // 仍使用 IO 线程写库，保证界面不会因大图识别后的保存操作卡顿。
                        scope.launch {
                            val saved = withContext(Dispatchers.IO) {
                                runCatching {
                                    val id = App.db.insert(
                                        recognized.amount,
                                        recognized.type,
                                        recognized.category,
                                        recognized.note.trim(),
                                        recognized.source,
                                        System.currentTimeMillis()
                                    )
                                    check(id > 0L)
                                    App.bump()
                                }.isSuccess
                            }
                            busy = false
                            if (saved) {
                                draft = null
                                ocrPreview = ""
                                Toast.makeText(
                                    context,
                                    "识别成功，已自动保存 ¥" + fmt(recognized.amount),
                                    Toast.LENGTH_SHORT
                                ).show()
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
        colors = ButtonDefaults.textButtonColors(contentColor = SiteWhite)
    ) { Text(if (busy) "识别中" else "选截图", color = SiteWhite) }
    draft?.let { AddRecordDialog(initial = null, draft = it, onDismiss = { draft = null }) }
}

@Composable
fun DemoDialog() {
    val demo = PaymentAccessibilityService.demo
    val result by demo.collectAsState()
    DisposableEffect(Unit) { onDispose { demo.value = "" } }
    if (result.isNotEmpty()) {
        val transfer = remember { result == PaymentAccessibilityService.TRANSFER_TEST }
        LaunchedEffect(result) {
            if (result == "等待识别" || result == PaymentAccessibilityService.TRANSFER_TEST) {
                delay(8500)
                demo.compareAndSet(if (transfer) PaymentAccessibilityService.TRANSFER_TEST else "等待识别", "未收到识别结果，请检查无障碍服务")
            }
        }
        AlertDialog(onDismissRequest = { demo.value = "" },
            title = { Text(if (transfer) "模拟转账" else "模拟订单") },
            text = { Column {
                if (transfer) {
                    // 在模拟窗口中只绘制支付信息，不向无障碍树提供这些文字，验证真实的图片回退路径。
                    val visual = if (android.os.Build.VERSION.SDK_INT >= 34)
                        Modifier.clearAndSetSemantics { } else Modifier
                    Column(visual) {
                        Text("¥0.01", style = MaterialTheme.typography.headlineMedium)
                        Text("待对方确认收款", style = MaterialTheme.typography.titleLarge)
                        Text("24小时内未收款，将原路退回")
                    }
                } else {
                    Text("拼单成功", style = MaterialTheme.typography.titleLarge)
                    Text("商品总价 ¥35.90")
                    Text("已优惠 ¥10.00")
                    Text("实付 ¥25.90", style = MaterialTheme.typography.headlineMedium)
                    Text("猜你喜欢")
                    Text("推荐商品 ¥6.90")
                }
                Text(result, color = MaterialTheme.colorScheme.primary)
                Text("仅使用临时账本", style = MaterialTheme.typography.bodySmall)
            } },
            confirmButton = { TextButton(onClick = { demo.value = "" }) { Text("关闭") } })
    }
}

