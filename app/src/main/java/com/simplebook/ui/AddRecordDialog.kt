package com.simplebook.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.simplebook.App
import com.simplebook.data.Record
import com.simplebook.parser.NoteCategory
import com.simplebook.util.Categories
import com.simplebook.util.Prefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 手动记账 / 编辑记录弹窗 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddRecordDialog(initial: Record?, draft: com.simplebook.parser.PaymentInfo? = null, onDismiss: () -> Unit) {
    var type by remember { mutableIntStateOf(initial?.type ?: draft?.type ?: 0) }
    var amountText by remember { mutableStateOf(if (initial != null) fmt(initial.amount) else draft?.let { fmt(it.amount) }.orEmpty()) }
    var category by remember { mutableStateOf(initial?.category ?: draft?.category ?: Categories.namesOf(0).first().first) }
    val merchant = remember(initial, draft) { initial?.let(Prefs::recordMerchant) ?: draft?.merchant?.takeIf(Prefs::canRemember) }
    val previousRule = remember(merchant) { merchant?.let(Prefs::merchantCategory) }
    var rememberShop by remember { mutableStateOf(previousRule != null && previousRule == category) }
    var changedRule by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf(initial?.note ?: draft?.note ?: "") }
    var pickedCategory by remember { mutableStateOf(false) }
    var noteSuggestion by remember { mutableStateOf<String?>(null) }
    val basis by produceState(draft?.basis, initial?.id) {
        if (initial != null) value = withContext(Dispatchers.IO) {
            runCatching { App.db.classificationBasis(initial.id) }.getOrNull()
        }
    }
    var dateMillis by remember { mutableLongStateOf(initial?.time ?: System.currentTimeMillis()) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showError by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val datePickerState = rememberDatePickerState(initialSelectedDateMillis = localDateToPickerMillis(dateMillis))

    fun save() {
        val v = amountText.toDoubleOrNull()
        if (v == null || !v.isFinite() || v <= 0 || v >= 1_000_000.0 ||
            !Regex("""(?:\d+(?:\.\d{0,2})?|\.\d{1,2})""").matches(amountText)) {
            showError = true
            return
        }
        if (saving) return
        saving = true
        saveError = false
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    if (initial == null) {
                        val id = App.db.insert(v, type, category, note.trim(), draft?.source ?: "手动", dateMillis)
                        check(id > 0L)
                    } else {
                        val updated = initial.copy(amount = v, type = type, category = category, note = note.trim(), time = dateMillis)
                        App.db.update(updated, learnCorrection = Prefs.learnCorrections && !changedRule &&
                            !rememberShop && merchant != null, initial = initial, pickedCategory = pickedCategory)
                    }
                    if (merchant != null && type == 0 && (changedRule || rememberShop && previousRule != category)) {
                        Prefs.setMerchantCategory(merchant, category.takeIf { rememberShop })
                    }
                    // Publish the refresh signal on the same side of the commit. If the
                    // dialog is disposed while the write is in flight, other screens
                    // still observe the completed write.
                    App.bump()
                }.isSuccess
            }
            if (ok) {
                onDismiss()
            } else {
                saving = false
                saveError = true
            }
        }
    }

    Dialog(onDismissRequest = { if (!saving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.safeDrawingPadding().imePadding().widthIn(max = 480.dp).fillMaxWidth().padding(12.dp),
            shape = RoundedCornerShape(24.dp), color = SiteSurface) {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (initial == null) "记一笔" else "编辑记录",
                        style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss, enabled = !saving) {
                        Icon(Icons.Rounded.Close, "关闭", Modifier.size(21.dp), tint = SiteMuted)
                    }
                }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    Spacer(Modifier.height(6.dp))
                    TypeSwitch(type, Modifier.fillMaxWidth()) { selected ->
                        if (type != selected) {
                            type = selected
                            pickedCategory = false
                            noteSuggestion = if (initial == null && draft == null) NoteCategory.suggest(note, selected) else null
                            category = noteSuggestion ?: Categories.namesOf(selected).first().first
                            showError = false
                        }
                    }

                    Spacer(Modifier.height(9.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("¥", fontFamily = AmountFont, fontSize = 26.sp, lineHeight = 34.sp,
                            color = if (type == 0) ExpenseRed else IncomeGreen)
                        TextField(
                            value = amountText,
                            onValueChange = { text ->
                                amountText = text.replace('．', '.').replace(',', '.')
                                showError = false
                            },
                            modifier = Modifier.weight(1f).semantics { contentDescription = "金额" },
                            textStyle = TextStyle(fontFamily = AmountFont, fontSize = 32.sp, fontWeight = FontWeight.Bold),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            isError = showError,
                            placeholder = { Text("0.00", fontFamily = AmountFont, fontSize = 32.sp,
                                lineHeight = 40.sp, color = SiteQuiet) },
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                errorContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                errorIndicatorColor = Color.Transparent
                            )
                        )
                    }
                    if (showError) {
                        Text("请输入 0 到 1,000,000 之间的金额，最多两位小数",
                            color = ExpenseRed, style = MaterialTheme.typography.bodySmall)
                    }
                    if (saveError) Text("保存失败，请重试", color = ExpenseRed)
                    HorizontalDivider(color = SiteLine)
                    Spacer(Modifier.height(13.dp))
                    val explanation = when {
                        pickedCategory || type != (initial?.type ?: draft?.type ?: type) -> null
                        noteSuggestion != null -> "按备注归为$category"
                        basis.isNullOrBlank() -> null
                        basis == "平台" -> "按平台估计，可修改"
                        basis == "未知" -> "用途不明确，可修改"
                        basis == "历史纠正" -> "沿用你之前的选择"
                        basis == "记住的分类" -> "已记住这家店"
                        else -> "依据 · $basis"
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("分类", style = MaterialTheme.typography.labelMedium, color = SiteMuted)
                        Spacer(Modifier.weight(1f))
                        if (explanation != null) Text(explanation, style = MaterialTheme.typography.labelMedium,
                            color = SiteMuted)
                    }
                    Spacer(Modifier.height(7.dp))
                    CategoryGrid(type, category) {
                        pickedCategory = true
                        category = it
                    }
                    if (merchant != null && type == 0) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .toggleable(rememberShop, role = Role.Checkbox) { value ->
                                    rememberShop = value
                                    changedRule = true
                                },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = rememberShop, onCheckedChange = null)
                            Spacer(Modifier.width(8.dp))
                            Text("记住「$merchant」的分类", fontSize = 13.sp,
                                modifier = Modifier.weight(1f).padding(vertical = 8.dp))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = note,
                        onValueChange = {
                            note = it
                            if (initial == null && draft == null && !pickedCategory) {
                                noteSuggestion = NoteCategory.suggest(it, type)
                                category = noteSuggestion ?: Categories.namesOf(type).first().first
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(if (initial == null && draft == null && !pickedCategory) "备注（可自动分类）" else "备注（可选）") },
                        leadingIcon = { Icon(Icons.Outlined.EditNote, null) },
                        shape = RoundedCornerShape(14.dp),
                        singleLine = true
                    )
                    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).clickable { showDatePicker = true },
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.DateRange, null, Modifier.size(19.dp), tint = SiteMuted)
                        Spacer(Modifier.width(9.dp))
                        Text(SimpleDateFormat("yyyy年M月d日", Locale.CHINA).format(Date(dateMillis)),
                            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Text("更改", style = MaterialTheme.typography.labelMedium, color = ActionAccent)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Button(onClick = { save() }, enabled = !saving, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
                    Text(if (saving) "保存中…" else if (initial == null) "保存" else "保存修改",
                        style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(5.dp))
            }
        }
    }

    if (showDatePicker) {
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    datePickerState.selectedDateMillis?.let {
                        dateMillis = pickerDateToLocalMillis(it, dateMillis)
                    }
                    showDatePicker = false
                }) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("取消") } }
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

/** DatePicker 返回 UTC 日期，按本地年月日重建并保留原有时间，避免跨时区偏移。 */
private fun pickerDateToLocalMillis(selectedUtcMillis: Long, previousLocalMillis: Long): Long {
    val utc = java.util.Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        timeInMillis = selectedUtcMillis
    }
    val previous = java.util.Calendar.getInstance().apply { timeInMillis = previousLocalMillis }
    return java.util.Calendar.getInstance().apply {
        clear()
        set(
            utc.get(java.util.Calendar.YEAR),
            utc.get(java.util.Calendar.MONTH),
            utc.get(java.util.Calendar.DAY_OF_MONTH),
            previous.get(java.util.Calendar.HOUR_OF_DAY),
            previous.get(java.util.Calendar.MINUTE),
            previous.get(java.util.Calendar.SECOND)
        )
        set(java.util.Calendar.MILLISECOND, previous.get(java.util.Calendar.MILLISECOND))
    }.timeInMillis
}

private fun localDateToPickerMillis(localMillis: Long): Long {
    val local = java.util.Calendar.getInstance().apply { timeInMillis = localMillis }
    return java.util.Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(local.get(java.util.Calendar.YEAR), local.get(java.util.Calendar.MONTH), local.get(java.util.Calendar.DAY_OF_MONTH), 0, 0, 0)
    }.timeInMillis
}

@Composable
private fun CategoryGrid(type: Int, current: String, onSelect: (String) -> Unit) {
    val columns = if (type == 0) 4 else 3
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Categories.namesOf(type).chunked(columns).forEach { group ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                group.forEach { (category, _) ->
                    val selected = category == current
                    val tint = if (selected) AccentInk else SiteMuted
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                        .background(if (selected) ActionAccent else Color.Transparent)
                        .selectable(selected, role = Role.RadioButton) { onSelect(category) }
                        .padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(categoryIcon(category), null, Modifier.size(22.dp), tint = tint)
                        Spacer(Modifier.height(3.dp))
                        Text(category, style = MaterialTheme.typography.labelMedium, color = tint)
                    }
                }
                repeat(columns - group.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
