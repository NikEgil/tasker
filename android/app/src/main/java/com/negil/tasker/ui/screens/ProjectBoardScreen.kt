package com.negil.tasker.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.negil.tasker.ui.components.ProjectPalette
import com.negil.tasker.ui.components.ScreenHeader
import com.negil.tasker.ui.components.StatusDot
import com.negil.tasker.ui.components.DragGrip
import com.negil.tasker.ui.components.TaskCard
import com.negil.tasker.ui.components.dragHandle
import com.negil.tasker.ui.components.statusColor
import com.negil.tasker.ui.model.Project
import com.negil.tasker.ui.model.Task
import com.negil.tasker.ui.model.TaskStatus
import kotlin.math.roundToInt
@Composable
fun ProjectBoardScreen(
    project: Project,
    tasks: List<Task>,
    onBack: () -> Unit,
    onAddTask: () -> Unit,
    onOpenNotes: () -> Unit,
    onRename: () -> Unit,
    onArchive: () -> Unit,
    onTaskClick: (Task) -> Unit,
    onToggleDone: (Task) -> Unit,
    onMoveTaskStatus: (Task, TaskStatus) -> Unit,
) {
    val done = tasks.count { it.isDone }
    var menuOpen by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = project.name,
            subtitle = "${tasks.size} ${tasksWord(tasks.size)} · $done готово",
            leading = {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Назад",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            actions = {
                IconButton(onClick = onOpenNotes) {
                    Icon(
                        Icons.AutoMirrored.Outlined.Notes,
                        contentDescription = "Заметки проекта",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onAddTask) {
                    Icon(
                        Icons.Outlined.Add,
                        contentDescription = "Добавить задачу",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(
                            Icons.Outlined.MoreVert,
                            contentDescription = "Ещё",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("Переименовать") },
                            leadingIcon = {
                                Icon(Icons.Outlined.Edit, contentDescription = null)
                            },
                            onClick = {
                                menuOpen = false
                                onRename()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("В архив") },
                            leadingIcon = {
                                Icon(Icons.Outlined.Archive, contentDescription = null)
                            },
                            onClick = {
                                menuOpen = false
                                onArchive()
                            },
                        )
                    }
                }
            },
        )

        Box(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .horizontalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TaskStatus.entries.forEach { status ->
                    BoardColumn(
                        status = status,
                        project = project,
                        tasks = tasks.filter { it.status == status },
                        onTaskClick = onTaskClick,
                        onToggleDone = onToggleDone,
                        onMoveTaskStatus = onMoveTaskStatus,
                    )
                }
            }
        }

        Surface(
            onClick = onOpenNotes,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Icon(
                    Icons.AutoMirrored.Outlined.Notes,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "Заметки проекта",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun BoardTaskCard(
    task: Task,
    project: Project,
    status: TaskStatus,
    onClick: () -> Unit,
    onToggleDone: () -> Unit,
    onMoveTaskStatus: (Task, TaskStatus) -> Unit,
) {
    val density = LocalDensity.current
    var dragging by remember { mutableStateOf(false) }
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    val offsetX = with(density) { dragX.toDp() }
    val offsetY = with(density) { dragY.toDp() }
    val columnStep = with(density) { 80.dp.toPx() }

    Box(
        modifier = Modifier
            .offset(x = if (dragging) offsetX else 0.dp, y = if (dragging) offsetY else 0.dp)
            .zIndex(if (dragging) 2f else 0f),
    ) {
        TaskCard(
            task = task,
            project = project,
            onClick = onClick,
            onToggleDone = onToggleDone,
        )
        DragGrip(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 8.dp, end = 8.dp)
                .size(24.dp)
                .dragHandle(
                    onDragStart = {
                        dragging = true
                        dragX = 0f
                        dragY = 0f
                    },
                    onDrag = { delta ->
                        dragX += delta.x
                        dragY += delta.y
                    },
                    onDragEnd = {
                        val deltaColumns = when {
                            dragX > columnStep -> 1
                            dragX < -columnStep -> -1
                            else -> 0
                        }
                        dragging = false
                        dragX = 0f
                        dragY = 0f
                        if (deltaColumns != 0) {
                            val targetIndex = (status.ordinal + deltaColumns)
                                .coerceIn(0, TaskStatus.entries.lastIndex)
                            val target = TaskStatus.entries[targetIndex]
                            if (target != status) onMoveTaskStatus(task, target)
                        }
                    },
                ),
        )
    }
}

@Composable
private fun BoardColumn(
    status: TaskStatus,
    project: Project,
    tasks: List<Task>,
    onTaskClick: (Task) -> Unit,
    onToggleDone: (Task) -> Unit,
    onMoveTaskStatus: (Task, TaskStatus) -> Unit,
) {
    Surface(
        modifier = Modifier
            .width(292.dp)
            .fillMaxHeight(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusDot(status, size = 9)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = status.label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = tasks.size.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .background(
                            MaterialTheme.colorScheme.surface,
                            CircleShape,
                        )
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }

            if (tasks.isNotEmpty()) {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(tasks, key = { it.id }) { task ->
                        BoardTaskCard(
                            task = task,
                            project = project,
                            status = status,
                            onClick = { onTaskClick(task) },
                            onToggleDone = { onToggleDone(task) },
                            onMoveTaskStatus = onMoveTaskStatus,
                        )
                    }
                }
            }
        }
    }
}

private fun tasksWord(count: Int): String {
    val mod100 = count % 100
    val mod10 = count % 10
    return when {
        mod100 in 11..14 -> "задач"
        mod10 == 1 -> "задача"
        mod10 in 2..4 -> "задачи"
        else -> "задач"
    }
}
