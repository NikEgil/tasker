package com.negil.tasker.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.negil.tasker.ui.model.Project
import com.negil.tasker.ui.model.Task
import com.negil.tasker.ui.model.TaskDraft
import com.negil.tasker.ui.model.TaskStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private enum class DateTarget { START, END }

private val editorDateFormatter = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag("ru"))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskEditorDialog(
    task: Task?,
    projects: List<Project>,
    initialProjectId: String?,
    onDismiss: () -> Unit,
    onSave: (TaskDraft) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    val today = remember { LocalDate.now() }
    var title by remember { mutableStateOf(task?.title.orEmpty()) }
    var description by remember { mutableStateOf(task?.note.orEmpty()) }
    var projectId by remember {
        mutableStateOf(
            task?.projectId
                ?: initialProjectId
                ?: projects.firstOrNull()?.id.orEmpty()
        )
    }
    var status by remember { mutableStateOf(task?.status ?: TaskStatus.URGENT) }
    var noDate by remember { mutableStateOf(task != null && task.startDate == null) }
    var startDate by remember { mutableStateOf(task?.startDate ?: today) }
    var endDate by remember { mutableStateOf(task?.endDate) }
    var pickerTarget by remember { mutableStateOf<DateTarget?>(null) }

    val duration = if (noDate) 0 else {
        (ChronoUnit.DAYS.between(startDate, endDate ?: startDate) + 1).toInt()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    Text(
                        if (task == null) "Новая задача" else "Редактировать задачу",
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = "Закрыть")
                    }
                }
                HorizontalDivider()
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { if (it.length <= 300) title = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Название") },
                    minLines = 1,
                    shape = MaterialTheme.shapes.small,
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { if (it.length <= 20_000) description = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Описание") },
                    minLines = 2,
                    shape = MaterialTheme.shapes.small,
                )

                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(
                        "Проект",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        projects.forEach { project ->
                            FilterChip(
                                selected = project.id == projectId,
                                onClick = { projectId = project.id },
                                label = { Text(project.name) },
                                leadingIcon = {
                                    Box(
                                        Modifier
                                            .size(7.dp)
                                            .background(project.color, CircleShape)
                                    )
                                },
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(
                        "Статус",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        TaskStatus.entries.forEach { item ->
                            StatusChip(
                                status = item,
                                selected = item == status,
                                onClick = { status = item },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(
                            "Даты",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        FilterChip(
                            selected = noDate,
                            onClick = {
                                noDate = !noDate
                                if (!noDate) {
                                    startDate = today
                                    endDate = null
                                }
                            },
                            label = { Text("Без даты") },
                        )
                    }

                    if (!noDate) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DateField(
                                label = "Начало",
                                date = startDate,
                                modifier = Modifier.weight(1f),
                                onClick = { pickerTarget = DateTarget.START },
                            )
                            DateField(
                                label = "Конец",
                                date = endDate,
                                emptyLabel = "Как начало",
                                modifier = Modifier.weight(1f),
                                onClick = { pickerTarget = DateTarget.END },
                            )
                        }
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text(
                                "Длительность, дней",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                if (duration <= 1) "1" else "$duration",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (days in 1..6) {
                                DurationChip(
                                    days = days,
                                    selected = duration == days,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        endDate = if (days == 1) null
                                        else startDate.plusDays((days - 1).toLong())
                                    },
                                )
                            }
                        }
                    }
                }
            }
                }
                HorizontalDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    if (task != null && onDelete != null) {
                        TextButton(onClick = onDelete) {
                            Text("Удалить", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("Отмена") }
                    Button(
                        onClick = {
                            onSave(
                                TaskDraft(
                                    title = title.trim(),
                                    description = description.trim(),
                                    projectId = projectId,
                                    status = status,
                                    startDate = if (noDate) null else startDate,
                                    endDate = if (noDate) null else endDate,
                                )
                            )
                        },
                        enabled = title.isNotBlank() && projectId.isNotBlank(),
                    ) {
                        Text(if (task == null) "Добавить" else "Сохранить")
                    }
                }
            }
        }
    }

    if (pickerTarget != null) {
        val target = pickerTarget!!
        val initialDate = if (target == DateTarget.START) startDate else endDate ?: startDate
        key(target) {
            val pickerState = rememberDatePickerState(
                initialSelectedDateMillis = initialDate
                    .atStartOfDay(ZoneOffset.UTC)
                    .toInstant()
                    .toEpochMilli()
            )
            DatePickerDialog(
                onDismissRequest = { pickerTarget = null },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val selected = pickerState.selectedDateMillis
                                ?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                            if (selected != null) {
                                if (target == DateTarget.START) {
                                    startDate = selected
                                    if (endDate != null && endDate!!.isBefore(selected)) {
                                        endDate = null
                                    }
                                } else {
                                    val normalized = if (selected.isBefore(startDate)) startDate else selected
                                    endDate = if (normalized == startDate) null else normalized
                                }
                            }
                            pickerTarget = null
                        }
                    ) {
                        Text("Готово")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pickerTarget = null }) { Text("Отмена") }
                },
            ) {
                DatePicker(state = pickerState)
            }
        }
    }
}

@Composable
private fun DateField(
    label: String,
    date: LocalDate?,
    modifier: Modifier = Modifier,
    emptyLabel: String = "Один день",
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = date?.format(editorDateFormatter) ?: emptyLabel,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = if (date == null) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
        }
    }
}

@Composable
private fun DurationChip(
    days: Int,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 7.dp),
            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
        ) {
            Text(
                days.toString(),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
