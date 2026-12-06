package com.chd.academicsniper.ui.screens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import com.chd.academicsniper.core.Classification
import com.chd.academicsniper.core.CreditKey
import com.chd.academicsniper.core.RegistrationService
import com.chd.academicsniper.core.TimeUtil
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * 自主登记活动弹窗
 *
 * 规范用语：
 * ⚠️ 登记须知：本活动系个人自主登记，校方活动系统无此记录，仅用于个人修读统计与备忘。
 */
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
    var name by remember { mutableStateOf("") }
    var selectedPreset by remember { mutableStateOf("院级讲座") }
    var customTypeInput by remember { mutableStateOf("") }
    var organizer by remember { mutableStateOf("") }
    var lecturer by remember { mutableStateOf("") }
    var theme by remember { mutableStateOf("") }
    var startTime by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var remarks by remember { mutableStateOf("") }

    val presetOptions = listOf(
        "院级讲座" to "🎓 院级讲座（认定学术学分）",
        "校级讲座" to "🎓 校级讲座（认定学术学分）",
        "科创实践活动" to "💡 科创实践活动（认定科创实践学分）",
        "其他活动" to "📌 其他活动（不计入学分）",
        "__custom__" to "✍️ 自定义类别"
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("➕ 自主登记活动", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 规范声明：活动系统无记录
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0x14F59E0B), RoundedCornerShape(6.dp))
                        .border(0.5.dp, Color(0x40F59E0B), RoundedCornerShape(6.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        text = "⚠️ 登记须知：本活动系个人自主登记，校方活动系统无此记录，仅用于个人修读统计与备忘。",
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = Color(0xFFB45309),
                        fontWeight = FontWeight.Medium
                    )
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("活动名称（必填）") },
                    placeholder = { Text("如：长安大学第X期学术论坛") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "活动类别",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    presetOptions.forEach { (key, label) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedPreset = key }
                                .padding(vertical = 2.dp)
                        ) {
                            RadioButton(
                                selected = selectedPreset == key,
                                onClick = { selectedPreset = key }
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(text = label, fontSize = 13.sp)
                        }
                    }

                    if (selectedPreset == "__custom__") {
                        Spacer(Modifier.height(4.dp))
                        OutlinedTextField(
                            value = customTypeInput,
                            onValueChange = { customTypeInput = it },
                            label = { Text("自定义活动类别名称") },
                            placeholder = { Text("如：文体活动") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                OutlinedTextField(
                    value = organizer,
                    onValueChange = { organizer = it },
                    label = { Text("主办单位 / 学院（选填）") },
                    placeholder = { Text("如：公路学院 / 研工部") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = lecturer,
                    onValueChange = { lecturer = it },
                    label = { Text("主讲人（选填）") },
                    placeholder = { Text("如：张教授") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = theme,
                    onValueChange = { theme = it },
                    label = { Text("学术主题（选填，留空默认同活动名）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                DateTimePickerField(
                    value = startTime,
                    onValueChange = { startTime = it },
                    label = "活动时间（选填）"
                )

                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("活动地点（选填）") },
                    placeholder = { Text("如：南校区学术交流中心") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = remarks,
                    onValueChange = { remarks = it },
                    label = { Text("个人备注（选填）") },
                    placeholder = { Text("如：学院分配名额登记") },
                    singleLine = true,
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
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669))
            ) {
                Text("确认登记", fontSize = 13.sp)
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
            ) {
                Text("取消", fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
    )
}

/**
 * 删除自主登记记录二次确认弹窗
 */
@Composable
fun DeleteCustomAttendanceDialog(
    record: RegistrationService.AttendanceRecord,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("🗑️ 确认删除自主登记？", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = record.academicName.ifEmpty { "（未命名活动）" },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                record.academicType?.let {
                    Text(
                        text = "活动类别：$it",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0x14EF4444), RoundedCornerShape(6.dp))
                        .border(0.5.dp, Color(0x40EF4444), RoundedCornerShape(6.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        text = "⚠️ 注意：本操作仅删除本地保存的自主登记记录，不影响任何校方数据。删除后不可撤销。",
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error
                )
            ) {
                Text("确认删除", fontSize = 13.sp)
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
            ) {
                Text("取消", fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
    )
}

/**
 * 自主登记活动详情弹窗
 *
 * 专为个人自主登记展示，替代官方报名详情弹窗，规避校方原始报文字段、向校方请求报错以及"官方出勤库归档"等不适用说明。
 */
@Composable
fun CustomAttendanceDetailDialog(
    record: RegistrationService.AttendanceRecord,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    onEdit: (() -> Unit)? = null
) {
    val credit = Classification.creditOf(record.academicName, record.academicType, record.academicCode)
    val creditTitle = when (credit.key) {
        CreditKey.Academic -> "🎓 学术学分"
        CreditKey.Practice -> "💡 科创实践学分"
        CreditKey.Other -> "📌 其他（不计学分）"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = record.academicName.ifEmpty { "自主登记活动详情" },
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // 顶部登记须知
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0x14F59E0B), RoundedCornerShape(6.dp))
                        .border(0.5.dp, Color(0x40F59E0B), RoundedCornerShape(6.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        text = "⚠️ 登记须知：本活动系个人自主登记，校方活动系统无此记录，仅用于个人修读统计与备忘。",
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = Color(0xFFB45309),
                        fontWeight = FontWeight.Medium
                    )
                }

                CustomDetailField("活动名称", record.academicName.ifEmpty { "（未命名）" })
                record.academicTheme?.takeIf { it.isNotBlank() && it != record.academicName }?.let {
                    CustomDetailField("活动主题", it)
                }
                CustomDetailField("学分认定", creditTitle)
                record.academicType?.takeIf { it.isNotBlank() }?.let {
                    CustomDetailField("活动类别", it)
                }
                val timeStr = TimeUtil.formatRange(record.startTime, record.endTime).takeIf { it.isNotBlank() }
                if (timeStr != null) {
                    CustomDetailField("活动时间", timeStr)
                }
                record.academicOrganizer?.takeIf { it.isNotBlank() }?.let {
                    CustomDetailField("主办 / 承办单位", it)
                }
                record.academicLecturer?.takeIf { it.isNotBlank() }?.let {
                    CustomDetailField("主讲人 / 负责人", it)
                }
                record.academicAddress?.takeIf { it.isNotBlank() }?.let {
                    CustomDetailField("活动地点", it)
                }
                val note = record.remarks?.takeIf { it.isNotBlank() } ?: "个人自主登记"
                CustomDetailField("登记备注", note)

                Spacer(Modifier.height(6.dp))
                Text(
                    text = "说明：该活动系线下名额分配或自主记录，数据仅保存在本机，不作为校方官方出勤凭据；学分核算以学院或学校综合评定要求为准。",
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
            ) {
                Text("关闭", fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = {
                    onDismiss()
                    onDelete()
                },
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(0.5.dp, Color(0x66EF4444)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = Color(0x14EF4444),
                    contentColor = Color(0xFFDC2626)
                )
            ) {
                Text("🗑️ 删除记录", fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
    )
}

/**
 * 修改自主登记活动弹窗
 */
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
    var selectedPreset by remember { mutableStateOf(if (isPreset) initialType else if (initialType.isBlank()) "院级讲座" else "__custom__") }
    var customTypeInput by remember { mutableStateOf(if (!isPreset) initialType else "") }
    var organizer by remember { mutableStateOf(record.academicOrganizer.orEmpty()) }
    var lecturer by remember { mutableStateOf(record.academicLecturer.orEmpty()) }
    var theme by remember { mutableStateOf(record.academicTheme.orEmpty()) }
    var startTime by remember { mutableStateOf(record.startTime.orEmpty()) }
    var address by remember { mutableStateOf(record.academicAddress.orEmpty()) }
    var remarks by remember { mutableStateOf(record.remarks.orEmpty()) }

    val presetOptions = listOf(
        "院级讲座" to "🎓 院级讲座（认定学术学分）",
        "校级讲座" to "🎓 校级讲座（认定学术学分）",
        "科创实践活动" to "💡 科创实践活动（认定科创实践学分）",
        "其他活动" to "📌 其他活动（不计入学分）",
        "__custom__" to "✍️ 自定义类别"
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("✏️ 修改自主登记活动", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        },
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
                    label = { Text("活动名称（必填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "活动类别",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    presetOptions.forEach { (key, label) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedPreset = key }
                                .padding(vertical = 2.dp)
                        ) {
                            RadioButton(
                                selected = selectedPreset == key,
                                onClick = { selectedPreset = key }
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(text = label, fontSize = 13.sp)
                        }
                    }

                    if (selectedPreset == "__custom__") {
                        Spacer(Modifier.height(4.dp))
                        OutlinedTextField(
                            value = customTypeInput,
                            onValueChange = { customTypeInput = it },
                            label = { Text("自定义活动类别名称") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                OutlinedTextField(
                    value = organizer,
                    onValueChange = { organizer = it },
                    label = { Text("主办单位 / 学院（选填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = lecturer,
                    onValueChange = { lecturer = it },
                    label = { Text("主讲人（选填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = theme,
                    onValueChange = { theme = it },
                    label = { Text("学术主题（选填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                DateTimePickerField(
                    value = startTime,
                    onValueChange = { startTime = it },
                    label = "活动时间（选填）"
                )

                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("活动地点（选填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = remarks,
                    onValueChange = { remarks = it },
                    label = { Text("个人备注（选填）") },
                    singleLine = true,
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
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669))
            ) {
                Text("保存修改", fontSize = 13.sp)
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
            ) {
                Text("取消", fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
    )
}

@Composable
private fun CustomDetailField(label: String, value: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(
            text = label,
            fontSize = 11.sp,
            lineHeight = 15.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(top = 1.dp)
        )
    }
}

/**
 * 活动时间日历与时钟点选组件
 *
 * 点击右侧「📅 选择」或输入框呼出系统日历选择器，默认定位为当天当时的时间；
 * 选完日期后自动呼出时间选择器，确定后格式化为 yyyy-MM-dd HH:mm 写入；
 * 下方提供快捷「🕒 填入当前时间」与一键清空按钮。
 */
@Composable
fun DateTimePickerField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "活动时间（选填）"
) {
    val context = LocalContext.current

    fun openPicker() {
        val cal = Calendar.getInstance()
        // 若当前已有符合格式的值，优先以已有值作为起点；若无则默认此时此刻（当天当时）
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

        val datePicker = DatePickerDialog(
            context,
            { _, selectedYear, selectedMonth, selectedDay ->
                val timePicker = TimePickerDialog(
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
                    true // 24小时制
                )
                timePicker.show()
            },
            year,
            month,
            day
        )
        datePicker.show()
    }

    Column(modifier = modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label) },
            placeholder = { Text("点击右侧日历点选") },
            singleLine = true,
            trailingIcon = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(end = 6.dp)
                ) {
                    if (value.isNotEmpty()) {
                        Text(
                            text = "✕",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .clickable { onValueChange("") }
                                .padding(horizontal = 6.dp, vertical = 6.dp)
                        )
                        Spacer(Modifier.width(2.dp))
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f))
                            .clickable { openPicker() }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "📅 日历",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 3.dp, start = 4.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "点选日历（默认此时此刻）",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "🕒 填入当前时间",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .clickable {
                        val now = Calendar.getInstance()
                        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                        onValueChange(sdf.format(now.time))
                    }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
    }
}

