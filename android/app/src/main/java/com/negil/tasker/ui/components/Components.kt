package com.negil.tasker.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.negil.tasker.ui.model.Project
import com.negil.tasker.ui.model.Task
import com.negil.tasker.ui.model.TaskStatus
import com.negil.tasker.ui.theme.TaskerAccent
import java.util.UUID

// Та же палитра, что в Windows-версии Tasker.
val ProjectPalette = listOf(
    Color(0xFF4C6EF5),
    Color(0xFF7048E8),
    Color(0xFF0C8599),
    Color(0xFF2F9E44),
    Color(0xFFE8590C),
    Color(0xFFC2255C),
    Color(0xFF5C7CFA),
    Color(0xFF495057),
)

fun statusColor(status: TaskStatus): Color = when (status) {
    TaskStatus.URGENT -> TaskerAccent.urgent
    TaskStatus.LATER -> TaskerAccent.later
    TaskStatus.DONE -> TaskerAccent.done
}

fun statusSoftColor(status: TaskStatus): Color = when (status) {
    TaskStatus.URGENT -> TaskerAccent.urgentSoft
    TaskStatus.LATER -> TaskerAccent.laterSoft
    TaskStatus.DONE -> TaskerAccent.doneSoft
}

@Composable
fun TaskerMark(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(44.dp)
            .background(
                color = MaterialTheme.colorScheme.primary,
                shape = RoundedCornerShape(14.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "T",
            color = MaterialTheme.colorScheme.onPrimary,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
fun ScreenHeader(
    title: String,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    extra: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Spacer(Modifier.height(1.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (extra != null) {
                Spacer(Modifier.height(3.dp))
                extra()
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = actions,
        )
    }
}

@Composable
fun StatusDot(
    status: TaskStatus,
    modifier: Modifier = Modifier,
    size: Int = 8,
) {
    Box(
        modifier = modifier
            .size(size.dp)
            .background(statusColor(status), CircleShape),
    )
}

@Composable
fun StatusChip(
    status: TaskStatus,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Обычный FilterChip: выбранный статус получает тот же фон, что
    // выбранный проект и кнопка «Без даты».
    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        label = {
            Text(
                text = status.label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
        },
        leadingIcon = { StatusDot(status, size = 7) },
    )
}

@Composable
fun TaskCard(
    task: Task,
    project: Project?,
    onClick: () -> Unit,
    onToggleDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(modifier = Modifier.height(IntrinsicSize.Min)) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(project?.color ?: MaterialTheme.colorScheme.primary),
            )
            Row(
                modifier = Modifier.padding(start = 10.dp, end = 12.dp, top = 11.dp, bottom = 11.dp),
                verticalAlignment = Alignment.Top,
            ) {
                IconButton(
                    onClick = onToggleDone,
                    modifier = Modifier.size(27.dp),
                ) {
                    Icon(
                        imageVector = if (task.isDone) {
                            Icons.Outlined.CheckCircle
                        } else {
                            Icons.Outlined.RadioButtonUnchecked
                        },
                        contentDescription = if (task.isDone) "Вернуть в работу" else "Выполнить",
                        tint = if (task.isDone) TaskerAccent.done else MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(21.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = if (task.isDone) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        textDecoration = if (task.isDone) TextDecoration.LineThrough else null,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(5.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .background(project?.color ?: MaterialTheme.colorScheme.primary, CircleShape),
                        )
                        Text(
                            text = project?.name ?: "Без проекта",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "·",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline,
                        )
                        Text(
                            text = task.dateLabel(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AddTaskDialog(
    projects: List<Project>,
    initialProjectId: String?,
    onDismiss: () -> Unit,
    onAdd: (title: String, projectId: String, status: TaskStatus) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var projectId by remember {
        mutableStateOf(initialProjectId ?: projects.firstOrNull()?.id.orEmpty())
    }
    var status by remember { mutableStateOf(TaskStatus.URGENT) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Новая задача") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Что нужно сделать?") },
                    singleLine = true,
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
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onAdd(title.trim(), projectId, status)
                },
                enabled = title.isNotBlank() && projectId.isNotBlank(),
            ) {
                Text("Добавить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@Composable
fun NewProjectDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, color: Color) -> Unit,
) {
    ProjectEditorDialog(
        title = "Новый проект",
        confirmLabel = "Создать",
        initialName = "",
        initialColor = ProjectPalette.first(),
        onDismiss = onDismiss,
        onConfirm = onCreate,
    )
}

@Composable
fun ProjectEditorDialog(
    title: String,
    confirmLabel: String,
    initialName: String,
    initialColor: Color,
    onDismiss: () -> Unit,
    onConfirm: (name: String, color: Color) -> Unit,
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    var color by remember(initialColor) { mutableStateOf(initialColor) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 120) name = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Название") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.small,
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Цвет",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ProjectPalette.chunked(4).forEach { rowColors ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                rowColors.forEach { item ->
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .background(item, CircleShape)
                                            .border(
                                                width = if (item == color) 2.dp else 0.dp,
                                                color = if (item == color) {
                                                    MaterialTheme.colorScheme.onSurface
                                                } else {
                                                    Color.Transparent
                                                },
                                                shape = CircleShape,
                                            )
                                            .clickable { color = item },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (item == color) {
                                            Box(
                                                Modifier
                                                    .size(8.dp)
                                                    .background(Color.White, CircleShape)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim(), color) },
                enabled = name.isNotBlank(),
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@Composable
fun TaskDetailDialog(
    task: Task,
    project: Project?,
    onDismiss: () -> Unit,
    onStatusChange: (TaskStatus) -> Unit,
    onDelete: () -> Unit,
    showDelete: Boolean = true,
    onEdit: (() -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                task.title,
                textDecoration = if (task.isDone) TextDecoration.LineThrough else null,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Box(Modifier.size(7.dp).background(project?.color ?: Color.Gray, CircleShape))
                    Text(
                        project?.name ?: "Без проекта",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    task.dateLabel(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (task.note.isNotBlank()) {
                    Text(task.note, style = MaterialTheme.typography.bodyMedium)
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
                                selected = task.status == item,
                                onClick = { onStatusChange(item) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (onEdit != null) {
                    TextButton(onClick = onEdit) { Text("Редактировать") }
                }
                TextButton(onClick = onDismiss) { Text("Закрыть") }
            }
        },
        dismissButton = if (showDelete) {
            {
                TextButton(onClick = onDelete) { Text("Удалить") }
            }
        } else {
            null
        },
    )
}

fun newId(): String = UUID.randomUUID().toString()
