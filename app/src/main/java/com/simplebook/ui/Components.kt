package com.simplebook.ui

import android.graphics.BitmapFactory
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.simplebook.App
import com.simplebook.R
import com.simplebook.data.Record
import com.simplebook.util.Categories
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** 金额格式化：恒两位小数 */
fun fmt(v: Double): String =
    BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).toPlainString()

fun currentYear(): Int = Calendar.getInstance().get(Calendar.YEAR)
fun currentMonth(): Int = Calendar.getInstance().get(Calendar.MONTH) + 1

fun prevMonth(y: Int, m: Int): Pair<Int, Int> = if (m == 1) (y - 1) to 12 else y to (m - 1)
fun nextMonth(y: Int, m: Int): Pair<Int, Int> = if (m == 12) (y + 1) to 1 else y to (m + 1)

/** 首次查询和换月时不显示旧月份或虚假的零金额，同月更新时保留现有内容。 */
data class MonthLedger(val rows: List<Record>? = null, val failed: Boolean = false)

@Composable
fun rememberMonthRecords(year: Int, month: Int): MonthLedger = key(year, month) {
    val version by App.dbVersion.collectAsState()
    val ledger by produceState(MonthLedger(), version) {
        value = try {
            MonthLedger(withContext(Dispatchers.IO) { App.db.queryMonth(year, month) })
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            App.recognition.value = "读取账本失败"
            MonthLedger(failed = true)
        }
    }
    ledger
}

@Composable
fun LedgerStatus(ledger: MonthLedger) {
    if (ledger.failed) {
        EmptyHint("读取账本失败", hint = "请稍后重新打开此页面")
    } else {
        Box(Modifier.fillMaxWidth().padding(vertical = 42.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(25.dp), strokeWidth = 2.dp)
        }
    }
}

/** 展示和账单图片使用分组，编辑、识别和 CSV 使用原始金额格式。 */
fun displayMoney(v: Double): String = displayMoney(BigDecimal.valueOf(v))

internal fun displayMoney(v: BigDecimal): String {
    val value = v.setScale(2, RoundingMode.HALF_UP)
    return (if (value.signum() < 0) "-¥" else "¥") + String.format(Locale.ROOT, "%,.2f", value.abs())
}

@Composable
fun Money(
    amount: Double?, size: TextUnit, modifier: Modifier = Modifier,
    color: Color = SiteText, sign: String = "", emphasize: Boolean = false
) {
    val text = remember(amount, sign, emphasize) {
        if (amount == null) return@remember AnnotatedString("—")
        val display = sign + displayMoney(amount)
        if (!emphasize) AnnotatedString(display) else AnnotatedString(
            display, spanStyles = listOf(
                AnnotatedString.Range(SpanStyle(fontSize = .68.em, letterSpacing = .08.em), 0, display.indexOf('¥') + 1),
                AnnotatedString.Range(SpanStyle(fontSize = .78.em), display.lastIndexOf('.'), display.length)
            )
        )
    }
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val limit = (constraints.maxWidth - 2).coerceAtLeast(1)
        val style = remember(text, size, limit, density, measurer) {
            // Android 14 起系统大字号使用非线性缩放，按实际像素宽度调整后再测量。
            var fitted = TextStyle(fontFamily = AmountFont, fontWeight = FontWeight.Bold, fontSize = size)
            for (attempt in 1..5) {
                val width = measurer.measure(text, fitted, maxLines = 1, softWrap = false).size.width
                if (width <= limit) break
                val smaller = with(density) { (fitted.fontSize.toPx() * limit / width * .985f).toSp() }
                fitted = fitted.copy(fontSize = smaller)
            }
            fitted
        }
        Text(text, color = color, style = style, softWrap = false, maxLines = 1)
    }
}

fun categoryIcon(category: String): ImageVector = when (category) {
    "餐饮" -> Icons.Outlined.Restaurant
    "购物" -> Icons.Outlined.ShoppingBag
    "交通" -> Icons.Outlined.DirectionsCar
    "娱乐" -> Icons.Outlined.SportsEsports
    "居住" -> Icons.Outlined.Cottage
    "通讯" -> Icons.Outlined.Smartphone
    "医疗" -> Icons.Outlined.MedicalServices
    "教育" -> Icons.Outlined.School
    "人情" -> Icons.Outlined.CardGiftcard
    "转账" -> Icons.Outlined.SwapHoriz
    "工资" -> Icons.Outlined.AccountBalanceWallet
    "红包" -> Icons.Outlined.Redeem
    "退款" -> Icons.AutoMirrored.Outlined.Undo
    else -> Icons.AutoMirrored.Outlined.ReceiptLong
}

@Composable
fun CategoryIcon(category: String, checked: Boolean = false) {
    val color = Categories.colorOf(category, LocalNightMode.current)
    Box(
        Modifier.size(40.dp).background(if (checked) ActionAccent else color.copy(alpha = .13f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(if (checked) Icons.Rounded.Check else categoryIcon(category), null,
            Modifier.size(21.dp), if (checked) AccentInk else color)
    }
}

@Composable
fun Brand() {
    val resources = LocalContext.current.resources
    val mark = remember(resources) {
        BitmapFactory.decodeResource(resources, R.drawable.ic_launcher_premium,
            BitmapFactory.Options().apply { inSampleSize = 8 }).asImageBitmap()
    }
    Box(Modifier.size(32.dp).clip(CircleShape)) {
        Image(mark, null, Modifier.fillMaxSize().scale(1.34f))
    }
}

@Composable
fun PageTitle(title: String, brand: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (brand) {
            Brand()
            Spacer(Modifier.width(8.dp))
        }
        Text(title, style = MaterialTheme.typography.headlineSmall, color = SiteText)
    }
}

/** 月份切换器，点日期可任意跳转月份。 */
@Composable
fun MonthSelector(title: String, year: Int, month: Int, brand: Boolean = false, onChange: (Int, Int) -> Unit) {
    val selector = @Composable { MonthNavigation(year, month, onChange) }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 5.dp, bottom = 8.dp)) {
        if (maxWidth < (137 + 167 * LocalDensity.current.fontScale).dp) {
            Column {
                PageTitle(title, brand)
                selector()
            }
        } else {
            Row(Modifier.fillMaxWidth().heightIn(min = 50.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                PageTitle(title, brand)
                selector()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MonthNavigation(year: Int, month: Int, onChange: (Int, Int) -> Unit) {
    var showPicker by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { val (y, m) = prevMonth(year, month); onChange(y, m) }) {
            Icon(Icons.Rounded.ChevronLeft, "上个月", tint = SiteMuted, modifier = Modifier.size(21.dp))
        }
        Row(Modifier.heightIn(min = 48.dp).clickable { showPicker = true },
            verticalAlignment = Alignment.CenterVertically) {
            Text("${year}年${month}月", style = MaterialTheme.typography.titleSmall)
            Icon(Icons.Rounded.ExpandMore, null, Modifier.size(16.dp), tint = SiteMuted)
        }
        IconButton(onClick = { val (y, m) = nextMonth(year, month); onChange(y, m) }) {
            Icon(Icons.Rounded.ChevronRight, "下个月", tint = SiteMuted, modifier = Modifier.size(21.dp))
        }
    }
    if (showPicker) {
        val initMillis = remember(year, month) {
            Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                clear()
                set(year, month - 1, 1, 0, 0, 0)
            }.timeInMillis
        }
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initMillis)
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { ms ->
                        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = ms }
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

@Composable
fun TypeSwitch(type: Int, modifier: Modifier = Modifier, onChange: (Int) -> Unit) {
    ChoiceSwitch(listOf("支出", "收入"), type, modifier, onChange)
}

@Composable
internal fun ChoiceSwitch(labels: List<String>, selected: Int, modifier: Modifier, onChange: (Int) -> Unit) {
    Row(modifier.selectableGroup().background(SiteRaised, CircleShape).padding(4.dp)) {
        labels.forEachIndexed { index, name ->
            val active = selected == index
            val shade by animateColorAsState(if (active) SiteText else SiteRaised, tween(135), label = "typeBackground")
            val tint by animateColorAsState(if (active) SiteBackground else SiteMuted, tween(135), label = "typeText")
            Box(Modifier.weight(1f).heightIn(min = 38.dp).clip(CircleShape)
                .background(shade)
                .selectable(active, role = Role.Tab, onClick = { onChange(index) }),
                contentAlignment = Alignment.Center) {
                Text(name, color = tint, style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}

/** 只去掉自动备注末尾重复的金额，账本内容原样保留。 */
internal fun Record.displayNote(): String =
    if (source == "手动") note else note.removeSuffix(" ¥" + fmt(amount))

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RecordRow(record: Record, batch: Batch, onClick: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    val (title, detail) = remember(record) {
        val cal = Calendar.getInstance().apply { timeInMillis = record.time }
        val time = String.format(Locale.ROOT, "%02d:%02d", cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
        val main = record.displayNote().trim().takeIf { it.isNotEmpty() && it != record.source } ?: record.category
        main to listOf(record.category, record.source, time).filter { it.isNotBlank() && it != main }.joinToString(" · ")
    }
    val checked = record.id in batch.ids
    val showAction = trailing != null && batch.ids.isEmpty()
    val stack = LocalConfiguration.current.screenWidthDp < 305f * LocalDensity.current.fontScale
    val income = record.type == 1
    val value = @Composable {
        Money(record.amount, 17.sp,
            if (stack) Modifier.padding(top = 3.dp) else Modifier.widthIn(max = if (showAction) 122.dp else 148.dp),
            if (income) IncomeGreen else SiteText, if (income) "+" else "-")
    }
    Column(Modifier.fillMaxWidth().background(if (checked) ActionAccent.copy(.07f) else Color.Transparent)) {
        Row(
            Modifier.fillMaxWidth()
                .combinedClickable(
                    onClickLabel = if (batch.ids.isEmpty()) "编辑记录" else "切换选择",
                    onLongClickLabel = "选择记录", onLongClick = { batch.toggle(record.id) }
                ) {
                    if (batch.ids.isEmpty()) onClick() else batch.toggle(record.id)
                }
                .padding(start = 14.dp, end = if (showAction) 2.dp else 18.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(48.dp).clip(CircleShape)
                .toggleable(checked, role = Role.Checkbox) { batch.toggle(record.id) }
                .semantics { contentDescription = "选择$title" }, contentAlignment = Alignment.Center) {
                CategoryIcon(record.category, checked)
            }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontSize = 15.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(detail, style = MaterialTheme.typography.bodySmall, color = SiteMuted, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
                if (stack) value()
            }
            Spacer(Modifier.width(6.dp))
            if (!stack) value()
            if (showAction) trailing?.invoke()
        }
        HorizontalDivider(Modifier.padding(start = 71.dp, end = 18.dp), thickness = .5.dp, color = SiteLine)
    }
}

@Composable
fun EmptyHint(text: String, modifier: Modifier = Modifier, hint: String? = null) {
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 46.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(58.dp).background(SiteSurface, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Outlined.ReceiptLong, null, Modifier.size(27.dp), tint = SiteMuted)
        }
        Spacer(Modifier.height(14.dp))
        Text(text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        hint?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, color = SiteMuted, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        }
    }
}
