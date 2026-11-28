package com.negil.tasker.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.negil.tasker.ui.components.DragGrip
import com.negil.tasker.ui.components.dragHandle
import com.negil.tasker.ui.model.Project
import com.negil.tasker.ui.model.Task
import com.negil.tasker.ui.theme.TaskerAccent
import java.time.LocalDate
import kotlin.math.roundToInt

@Composable
fun MonthWideGrid(
    days: List<LocalDate>,
    first: LocalDate,
    today: LocalDate,
    anchor: LocalDate,
    tasks: List<Task>,
    projectsById: Map<String, Project>,
    onSelectDay: (LocalDate) -> Unit,
    onMoveTask: (Task, Int) -> Unit,
    onTaskClick: (Task) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        days.chunked(7).forEach { week ->
            MonthWeekRow(
                week = week,
                first = first,
                today = today,
                anchor = anchor,
                tasks = tasks,
                projectsById = projectsById,
                onSelectDay = onSelectDay,
                onMoveTask = onMoveTask,
                onTaskClick = onTaskClick,
            )
        }
    }
}

@Composable
private fun MonthWeekRow(
    week: List<LocalDate>,
    first: LocalDate,
    today: LocalDate,
    anchor: LocalDate,
    tasks: List<Task>,
    projectsById: Map<String, Project>,
    onSelectDay: (LocalDate) -> Unit,
    onMoveTask: (Task, Int) -> Unit,
    onTaskClick: (Task) -> Unit,
) {
    val weekStart = week.first()
    val placed = packWeekTasks(tasks, weekStart, 7)
    val rows = (placed.maxOfOrNull { it.row } ?: -1) + 1
    val headerHeight = 27.dp
    val rowHeight = 20.dp
    val bodyHeight = if (rows == 0) 2.dp else rowHeight * rows + 3.dp
    val height = headerHeight + bodyHeight

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(10.dp)),
    ) {
        val cellWidth = maxWidth / 7
        val lineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)

        Row(modifier = Modifier.fillMaxSize()) {
            week.forEachIndexed { index, date ->
                val isSelected = date == anchor
                val isToday = date == today
                Box(
                    modifier = Modifier
                        .width(cellWidth)
                        .fillMaxHeight()
                        .background(
                            when {
                                isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                                isToday -> MaterialTheme.colorScheme.primary.copy(alpha = 0.04f)
                                else -> MaterialTheme.colorScheme.surface
                            }
                        )
                        .clickable { onSelectDay(date) }
                        .drawBehind {
                            if (index < week.lastIndex) {
                                drawLine(
                                    lineColor,
                                    Offset(size.width - 1f, 0f),
                                    Offset(size.width - 1f, size.height),
                                    1f,
                                )
                            }
                        },
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth().height(headerHeight)) {
            week.forEach { date ->
                val isSelected = date == anchor
                val isToday = date == today
                Box(
                    modifier = Modifier
                        .width(cellWidth)
                        .fillMaxHeight()
                        .clickable { onSelectDay(date) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        date.dayOfMonth.toString(),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Normal,
                        color = when {
                            isToday -> MaterialTheme.colorScheme.primary
                            date.month != first.month -> MaterialTheme.colorScheme.outline
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier
                            .background(
                                if (isToday) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f) else Color.Transparent,
                                CircleShape,
                            )
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                }
            }
        }

        placed.forEach { item ->
            val project = projectsById[item.task.projectId]
            val color = project?.color ?: MaterialTheme.colorScheme.primary
            val span = item.endIndex - item.startIndex + 1
            val taskEnd = item.task.endDate ?: item.task.startDate
            val showGrip = taskEnd != null &&
                !taskEnd.isBefore(week.first()) && !taskEnd.isAfter(week.last())
            MonthWideBar(
                task = item.task,
                color = color,
                span = span,
                cellWidth = cellWidth,
                x = cellWidth * item.startIndex + 2.dp,
                y = headerHeight + rowHeight * item.row,
                onMoveTask = onMoveTask,
                onTaskClick = onTaskClick,
                weekHeightPx = with(LocalDensity.current) { (height + 5.dp).toPx() },
                showGrip = showGrip,
            )
        }
    }
}

@Composable
private fun MonthWideBar(
    task: Task,
    color: Color,
    span: Int,
    cellWidth: Dp,
    x: Dp,
    y: Dp,
    onMoveTask: (Task, Int) -> Unit,
    onTaskClick: (Task) -> Unit,
    weekHeightPx: Float,
    showGrip: Boolean,
) {
    val density = LocalDensity.current
    val cellWidthPx = with(density) { cellWidth.toPx() }
    var dragging by remember { mutableStateOf(false) }
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    val dx = with(density) { dragX.toDp() }
    val dy = with(density) { dragY.toDp() }

    Surface(
        onClick = { onTaskClick(task) },
        modifier = Modifier
            .offset(x = x + if (dragging) dx else 0.dp, y = y + if (dragging) dy else 0.dp)
            .width((cellWidth * span) - 2.dp)
            .height(18.dp)
            .zIndex(if (dragging) 2f else 0f),
        shape = RoundedCornerShape(5.dp),
        color = color.copy(alpha = if (task.isDone) 0.09f else 0.17f),
        border = BorderStroke(1.dp, color.copy(alpha = if (task.isDone) 0.14f else 0.26f)),
    ) {
        Row(
            modifier = Modifier.padding(start = 5.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .width(3.dp)
                    .height(10.dp)
                    .background(if (task.isDone) TaskerAccent.done else color, CircleShape)
            )
            Text(
                text = task.title,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = if (task.isDone) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                textDecoration = if (task.isDone) TextDecoration.LineThrough else null,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp),
            )
            if (showGrip) {
                DragGrip(
                    modifier = Modifier
                        .width(14.dp)
                        .fillMaxHeight()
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
                                val daysX = (dragX / cellWidthPx).roundToInt()
                                val weeksY = (dragY / weekHeightPx).roundToInt()
                                val days = daysX + weeksY * 7
                                dragging = false
                                dragX = 0f
                                dragY = 0f
                                if (days != 0) onMoveTask(task, days)
                            },
                        ),
                    color = color,
                )
            }
        }
    }
}
