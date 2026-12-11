package com.chd.academicsniper.ui.screens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chd.academicsniper.core.Classification
import com.chd.academicsniper.core.CreditKey
import com.chd.academicsniper.core.NoticeParser
import com.chd.academicsniper.core.RegistrationService
import com.chd.academicsniper.core.TimeUtil
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

private val CUSTOM_TYPE_PRESETS = listOf(
    "院级讲座" to "院级讲座",
    "校级讲座" to "校级讲座",
    "科创实践活动" to "科创实践",
    "其他活动" to "其他",
    "__custom__" to "自定义"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddCustomAttendanceDialog(
    onDismiss: () -> Unit,
    onConfirm: (
        name: String,
        type: String,
        organizer: String?,
        lecturer: String?,
        theme: String?,
        startTime: String?,
        address: String?,
        remarks: String?
    ) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var name by remember { mutableStateOf("") }
    var selectedPreset by remember { mutableStateOf("院级讲座") }
    var customTypeInput by remember { mutableStateOf("") }
    var organizer by remember { mutableStateOf("") }
    var lecturer by remember { mutableStateOf("") }
    var theme by remember { mutableStateOf("") }
    var startTime by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var remarks by remember { mutableStateOf("") }
    var pasteHint by remember { mutableStateOf<String?>(null) }

    fun applySmartPaste() {
        val raw = clipboard.getText()?.text?.trim().orEmpty()
        if (raw.isEmpty()) {
            pasteHint = "剪贴板为空"
            return
        }
        val parsed = NoticeParser.parse(raw)
        if (!parsed.hasAnyField) {
            pasteHint = "未识别到活动信息"
            return
        }
        if (parsed.name.isNotEmpty()) name = parsed.name
        parsed.type?.let { t ->
            if (CUSTOM_TYPE_PRESETS.any { it.first == t }) {
                selectedPreset = t
                customTypeInput = ""
            }
        }
        if (parsed.startTime.isNotEmpty()) startTime = parsed.startTime
        if (parsed.organizer.isNotEmpty()) organizer = parsed.organizer
        if (parsed.lecturer.isNotEmpty()) lecturer = parsed.lecturer
        if (parsed.theme.isNotEmpty()) theme = parsed.theme
        if (parsed.address.isNotEmpty()) address = parsed.address
        if (parsed.remarks.isNotEmpty()) remarks = parsed.remarks
        pasteHint = null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("手动记录", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(
                        text = "仅本地统计，不写入校方系统",
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilledTonalButton(
                    onClick = { applySmartPaste() },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentPaste,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("智能粘贴", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                pasteHint?.let { msg ->
                    Text(
                        text = msg,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("活动名称 *") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CUSTOM_TYPE_PRESETS.forEach { (key, label) ->
                        val selected = selectedPreset == key
                        FilterChip(
                            selected = selected,
                            onClick = { selectedPreset = key },
                            label = { Text(label, fontSize = 12.sp) },
                            shape = RoundedCornerShape(10.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            ),
                            border = null
                        )
                    }
                }

                if (selectedPreset == "__custom__") {
                    OutlinedTextField(
                        value = customTypeInput,
                        onValueChange = { customTypeInput = it },
                        label = { Text("类别名称") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                DateTimePickerField(
                    value = startTime,
                    onValueChange = { startTime = it },
                    label = "活动时间"
                )

                OutlinedTextField(
                    value = organizer,
                    onValueChange = { organizer = it },
                    label = { Text("主办单位") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = lecturer,
                    onValueChange = { lecturer = it },
                    label = { Text("主讲人") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = theme,
                    onValueChange = { theme = it },
                    label = { Text("学术主题") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("地点") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = remarks,
                    onValueChange = { remarks = it },
                    label = { Text("备注") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val finalType = if (selectedPreset == "__custom__") {
                        customTypeInput.trim().ifEmpty { "其他活动" }
                    } else selectedPreset
                    onConfirm(
                        name.trim(),
                        finalType,
                        organizer.trim().ifEmpty { null },
                        lecturer.trim().ifEmpty { null },
                        theme.trim().ifEmpty { null },
                        startTime.trim().ifEmpty { null },
                        address.trim().ifEmpty { null },
                        remarks.trim().ifEmpty { null }
                    )
                },
                enabled = name.isNotBlank(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
fun DeleteCustomAttendanceDialog(
    record: RegistrationService.AttendanceRecord,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = { Text("删除记录", fontWeight = FontWeight.Bold) },
        text = {
            Text(
                text = "确认删除「${record.academicName.ifEmpty { "未命名活动" }}」？仅移除本地记录。",
                fontSize = 13.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
            ) {
                Text("删除")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
fun CustomAttendanceDetailDialog(
    record: RegistrationService.AttendanceRecord,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    onEdit: (() -> Unit)? = null
) {
    val credit = Classification.creditOf(record.academicName, record.academicType, record.academicCode)
    val creditTitle = when (credit.key) {
        CreditKey.Academic -> "学术学分"
        CreditKey.Practice -> "科创实践学分"
        CreditKey.Other -> "其他"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = {
            Column {
                Text(
                    text = record.academicName.ifEmpty { "活动详情" },
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "本地记录 · 仅本机保存",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                record.academicTheme?.takeIf { it.isNotBlank() && it != record.academicName }?.let {
                    CustomDetailField("主题", it)
                }
                CustomDetailField("学分", creditTitle)
                record.academicType?.takeIf { it.isNotBlank() }?.let {
                    CustomDetailField("类别", it)
                }
                TimeUtil.formatRange(record.startTime, record.endTime).takeIf { it.isNotBlank() }?.let {
                    CustomDetailField("时间", it)
                }
                record.academicOrganizer?.takeIf { it.isNotBlank() }?.let {
                    CustomDetailField("主办单位", it)
                }
                record.academicLecturer?.takeIf { it.isNotBlank() }?.let {
                    CustomDetailField("主讲人", it)
                }
                record.academicAddress?.takeIf { it.isNotBlank() }?.let {
                    CustomDetailField("地点", it)
                }
                record.remarks?.takeIf { it.isNotBlank() }?.let {
                    CustomDetailField("备注", it)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    onDelete()
                },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) {
                Text("删除")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditCustomAttendanceDialog(
    record: RegistrationService.AttendanceRecord,
    onDismiss: () -> Unit,
    onConfirm: (
        name: String,
        type: String,
        organizer: String?,
        lecturer: String?,
        theme: String?,
        startTime: String?,
        address: String?,
        remarks: String?
    ) -> Unit
) {
    var name by remember { mutableStateOf(record.academicName) }
    val initialType = record.academicType.orEmpty()
    val isPreset = initialType in listOf("院级讲座", "校级讲座", "科创实践活动", "其他活动")
    var selectedPreset by remember {
        mutableStateOf(if (isPreset) initialType else if (initialType.isBlank()) "院级讲座" else "__custom__")
    }
    var customTypeInput by remember { mutableStateOf(if (!isPreset) initialType else "") }
    var organizer by remember { mutableStateOf(record.academicOrganizer.orEmpty()) }
    var lecturer by remember { mutableStateOf(record.academicLecturer.orEmpty()) }
    var theme by remember { mutableStateOf(record.academicTheme.orEmpty()) }
    var startTime by remember { mutableStateOf(record.startTime.orEmpty()) }
    var address by remember { mutableStateOf(record.academicAddress.orEmpty()) }
    var remarks by remember { mutableStateOf(record.remarks.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = { Text("编辑活动", fontSize = 17.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("活动名称 *") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CUSTOM_TYPE_PRESETS.forEach { (key, label) ->
                        val selected = selectedPreset == key
                        FilterChip(
                            selected = selected,
                            onClick = { selectedPreset = key },
                            label = { Text(label, fontSize = 12.sp) },
                            shape = RoundedCornerShape(10.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            ),
                            border = null
                        )
                    }
                }

                if (selectedPreset == "__custom__") {
                    OutlinedTextField(
                        value = customTypeInput,
                        onValueChange = { customTypeInput = it },
                        label = { Text("类别名称") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                DateTimePickerField(
                    value = startTime,
                    onValueChange = { startTime = it },
                    label = "活动时间"
                )

                OutlinedTextField(
                    value = organizer,
                    onValueChange = { organizer = it },
                    label = { Text("主办单位") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = lecturer,
                    onValueChange = { lecturer = it },
                    label = { Text("主讲人") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = theme,
                    onValueChange = { theme = it },
                    label = { Text("学术主题") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("地点") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = remarks,
                    onValueChange = { remarks = it },
                    label = { Text("备注") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val finalType = if (selectedPreset == "__custom__") {
                        customTypeInput.trim().ifEmpty { "其他活动" }
                    } else selectedPreset
                    onConfirm(
                        name.trim(),
                        finalType,
                        organizer.trim().ifEmpty { null },
                        lecturer.trim().ifEmpty { null },
                        theme.trim().ifEmpty { null },
                        startTime.trim().ifEmpty { null },
                        address.trim().ifEmpty { null },
                        remarks.trim().ifEmpty { null }
                    )
                },
                enabled = name.isNotBlank(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
private fun CustomDetailField(label: String, value: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            fontSize = 13.5.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
fun DateTimePickerField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "活动时间"
) {
    val context = LocalContext.current

    fun openPicker() {
        val cal = Calendar.getInstance()
        if (value.isNotBlank()) {
            runCatching {
                val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                val d = sdf.parse(value.trim())
                if (d != null) cal.time = d
            }
        }
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH)
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)

        DatePickerDialog(
            context,
            { _, selectedYear, selectedMonth, selectedDay ->
                TimePickerDialog(
                    context,
                    { _, selectedHour, selectedMinute ->
                        val formatted = String.format(
                            Locale.getDefault(),
                            "%04d-%02d-%02d %02d:%02d",
                            selectedYear,
                            selectedMonth + 1,
                            selectedDay,
                            selectedHour,
                            selectedMinute
                        )
                        onValueChange(formatted)
                    },
                    hour,
                    minute,
                    true
                ).show()
            },
            year,
            month,
            day
        ).show()
    }

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (value.isNotEmpty()) {
                    IconButton(onClick = { onValueChange("") }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Outlined.Close, contentDescription = "清空", modifier = Modifier.size(16.dp))
                    }
                } else {
                    IconButton(
                        onClick = {
                            val now = Calendar.getInstance()
                            val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                            onValueChange(sdf.format(now.time))
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(Icons.Outlined.Schedule, contentDescription = "当前时间", modifier = Modifier.size(17.dp))
                    }
                }
                IconButton(onClick = { openPicker() }, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.CalendarToday,
                        contentDescription = "选择日期时间",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        },
        modifier = modifier.fillMaxWidth()
    )
}
