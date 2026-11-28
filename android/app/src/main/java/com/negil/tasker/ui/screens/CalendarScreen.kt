package com.negil.tasker.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.negil.tasker.ui.components.DragGrip
import com.negil.tasker.ui.components.ScreenHeader
import com.negil.tasker.ui.components.dragHandle
import com.negil.tasker.ui.components.TaskCard
import com.negil.tasker.ui.model.Project
import com.negil.tasker.ui.model.Task
import com.negil.tasker.ui.model.TaskStatus
import com.negil.tasker.ui.theme.TaskerAccent
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class CalendarMode(val label: String) {
    MONTH("Месяц"),
    WEEK("Неделя"),
    WORKWEEK("Без выходных"),
    DAY("День"),
}

private val monthFormatter = DateTimeFormatter.ofPattern("LLLL yyyy", Locale.forLanguageTag("ru"))
private val rangeDayFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("ru"))
private val selectedDayFormatter = DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("ru"))
private val fullDayFormatter = DateTimeFormatter.ofPattern("d MMMM yyyy, EEEE", Locale.forLanguageTag("ru"))
private val weekdayShort = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")
private val weekdayFull = listOf(
    "Понедельник", "Вторник", "Среда", "Четверг",
    "Пятница", "Суббота", "Воскресенье",
)

internal data class PlacedTask(
    val task: Task,
    val startIndex: Int,
    val endIndex: Int,
    val row: Int,
)

private fun startOfWeek(date: LocalDate): LocalDate =
    date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

internal fun packWeekTasks(
    tasks: List<Task>,
    weekStart: LocalDate,
    dayCount: Int,
): List<PlacedTask> {
    val weekEnd = weekStart.plusDays((dayCount - 1).toLong())
    val candidates = tasks
        .filter { task ->
            val start = task.startDate ?: return@filter false
            val end = task.endDate ?: start
            !start.isAfter(weekEnd) && !end.isBefore(weekStart)
        }
        .sortedWith(
            compareBy<Task>(
                { it.startDate },
                { -ChronoUnit.DAYS.between(it.startDate, it.endDate ?: it.startDate) },
                { it.calendarOrder ?: Int.MAX_VALUE },
                { it.title },
            )
        )

    val rowEnds = mutableListOf<Int>()
    return candidates.map { task ->
        val start = task.startDate ?: weekStart
        val end = task.endDate ?: start
        val startIndex = maxOf(0, ChronoUnit.DAYS.between(weekStart, start).toInt())
        val endIndex = minOf(dayCount - 1, ChronoUnit.DAYS.between(weekStart, end).toInt())
        var row = 0
        while (row < rowEnds.size && rowEnds[row] >= startIndex) row++
        if (row == rowEnds.size) rowEnds.add(endIndex) else rowEnds[row] = endIndex
        PlacedTask(task, startIndex, endIndex, row)
    }
}

@Composable
fun CalendarScreen(
    projects: List<Project>,
    tasks: List<Task>,
    today: LocalDate,
    openDayRequest: Int = 0,
    onTaskClick: (Task) -> Unit,
    onToggleDone: (Task) -> Unit,
    onMoveTask: (Task, Int) -> Unit,
    onReorderTask: (Task, Int) -> Unit,
    onMoveTaskToDate: (String, LocalDate) -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val configuration = LocalConfiguration.current
    val landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val preferences = remember(context) {
        context.getSharedPreferences("tasker_ui", Context.MODE_PRIVATE)
    }
    var mode by rememberSaveable {
        mutableStateOf(
            CalendarMode.entries.firstOrNull {
                it.name == preferences.getString("calendar_mode", CalendarMode.WEEK.name)
            } ?: CalendarMode.WEEK
        )
    }
    var monthFullTasks by rememberSaveable {
        mutableStateOf(preferences.getBoolean("month_full_tasks", true))
    }
    var anchorEpoch by rememberSaveable {
        mutableIntStateOf(today.toEpochDay().toInt())
    }
    var daySort by rememberSaveable {
        mutableStateOf(
            DaySort.entries.firstOrNull {
                it.name == preferences.getString("calendar_day_sort", DaySort.PROJECT.name)
            } ?: DaySort.PROJECT
        )
    }
    val anchor = LocalDate.ofEpochDay(anchorEpoch.toLong())
    var listSwipe by remember { mutableFloatStateOf(0f) }
    val listSwipeThreshold = with(LocalDensity.current) { 60.dp.toPx() }
    val projectsById = projects.associateBy { it.id }
    val unscheduled = tasks.filter { it.startDate == null }

    fun setMode(next: CalendarMode) {
        mode = next
        preferences.edit().putString("calendar_mode", next.name).apply()
    }

    fun setMonthFullTasks(value: Boolean) {
        monthFullTasks = value
        preferences.edit().putBoolean("month_full_tasks", value).apply()
    }

    LaunchedEffect(openDayRequest) {
        if (openDayRequest > 0) {
            mode = CalendarMode.DAY
            anchorEpoch = today.toEpochDay().toInt()
            preferences.edit().putString("calendar_mode", CalendarMode.DAY.name).apply()
        }
    }

    BackHandler(enabled = landscape) {
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    fun movePeriod(direction: Int) {
        anchorEpoch = when (mode) {
            CalendarMode.MONTH -> anchor.plusMonths(direction.toLong()).toEpochDay().toInt()
            CalendarMode.DAY -> anchor.plusDays(direction.toLong()).toEpochDay().toInt()
            else -> anchor.plusWeeks(direction.toLong()).toEpochDay().toInt()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = if (landscape) 8.dp else 16.dp),
    ) {
        val rotate: () -> Unit = {
            activity?.requestedOrientation = if (landscape) {
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            } else {
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            }
        }
        if (landscape) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 8.dp, top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = {
                        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    },
                ) {
                    Icon(
                        Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "В портретный режим",
                    )
                }
                Text(
                    "Календарь",
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(end = 10.dp),
                )
                ModeSelector(mode = mode, onSelect = ::setMode, compact = true)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = rotate) {
                    Icon(
                        Icons.Outlined.Refresh,
                        contentDescription = "Портретная ориентация",
                    )
                }
            }
        } else {
            ScreenHeader(
                title = "Календарь",
                subtitle = mode.label,
                actions = {
                    if (mode == CalendarMode.MONTH) {
                        TextButton(
                            onClick = { setMonthFullTasks(!monthFullTasks) },
                        ) {
                            Text(if (monthFullTasks) "Кружки" else "Задачи")
                        }
                    }
                    IconButton(onClick = rotate) {
                        Icon(
                            Icons.Outlined.Refresh,
                            contentDescription = "Альбомная ориентация",
                        )
                    }
                },
            )
            ModeSelector(mode = mode, onSelect = ::setMode, compact = false)
        }

        PeriodBar(
            title = periodTitle(mode, anchor),
            onPrev = { movePeriod(-1) },
            onNext = { movePeriod(1) },
            onToday = { anchorEpoch = today.toEpochDay().toInt() },
            compact = landscape,
        )

        when (mode) {
            CalendarMode.MONTH -> MonthView(
                anchor = anchor,
                today = today,
                tasks = tasks,
                projectsById = projectsById,
                onSelectDay = { anchorEpoch = it.toEpochDay().toInt() },
                onMoveTask = onMoveTask,
                onMoveTaskToDate = onMoveTaskToDate,
                onTaskClick = onTaskClick,
                wide = landscape,
                fullTasks = monthFullTasks,
            )

            CalendarMode.WEEK, CalendarMode.WORKWEEK -> WeekView(
                mode = mode,
                anchor = anchor,
                today = today,
                tasks = tasks,
                projectsById = projectsById,
                onSelectDay = { anchorEpoch = it.toEpochDay().toInt() },
                onTaskClick = onTaskClick,
                onMoveTask = onMoveTask,
                onReorderTask = onReorderTask,
                onMoveTaskToDate = onMoveTaskToDate,
                wide = landscape,
            )

            CalendarMode.DAY -> Unit
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 600.dp)
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { delta -> listSwipe += delta },
                    onDragStarted = { listSwipe = 0f },
                    onDragStopped = {
                        if (abs(listSwipe) > listSwipeThreshold) {
                            movePeriod(if (listSwipe < 0f) 1 else -1)
                        }
                        listSwipe = 0f
                    },
                ),
        ) {
        if (mode == CalendarMode.DAY) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Сортировка",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                DaySort.entries.forEach { sort ->
                    FilterChip(
                        selected = daySort == sort,
                        onClick = {
                            daySort = sort
                            preferences.edit()
                                .putString("calendar_day_sort", sort.name)
                                .apply()
                        },
                        label = { Text(sort.label) },
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
            DayAgenda(
                date = anchor,
                tasks = sortDayTasks(tasks.filter { it.covers(anchor) }, daySort, projectsById),
                projectsById = projectsById,
                onTaskClick = onTaskClick,
                onToggleDone = onToggleDone,
                onReorderTask = onReorderTask,
            )
        } else {
            SelectedDayAgenda(
                date = anchor,
                tasks = tasks.filter { it.covers(anchor) },
                projectsById = projectsById,
                onTaskClick = onTaskClick,
                onToggleDone = onToggleDone,
            )
        }

        val visibleUnscheduled = if (mode == CalendarMode.DAY) {
            sortDayTasks(unscheduled, daySort, projectsById)
        } else {
            unscheduled
        }

        if (visibleUnscheduled.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Задачи без даты",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    visibleUnscheduled.size.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(
                modifier = Modifier.padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                visibleUnscheduled.forEach { task ->
                    TaskCard(
                        task = task,
                        project = projectsById[task.projectId],
                        onClick = { onTaskClick(task) },
                        onToggleDone = { onToggleDone(task) },
                    )
                }
            }
        }
        }
    }
}

private enum class DaySort(val label: String) {
    PROJECT("По проектам"),
    URGENT("По срочности"),
}

private fun sortDayTasks(
    tasks: List<Task>,
    sort: DaySort,
    projectsById: Map<String, Project>,
): List<Task> {
    fun projectRank(task: Task): Int =
        projectsById[task.projectId]?.position ?: Int.MAX_VALUE

    fun urgencyRank(task: Task): Int = when (task.status) {
        TaskStatus.URGENT -> 0
        TaskStatus.LATER -> 1
        TaskStatus.DONE -> 2
    }
    return when (sort) {
        DaySort.PROJECT -> tasks.sortedWith(
            compareBy<Task>(
                { projectRank(it) },
                { projectsById[it.projectId]?.name.orEmpty() },
                { urgencyRank(it) },
                { it.position },
            )
        )
        DaySort.URGENT -> tasks.sortedWith(
            compareBy<Task>({ urgencyRank(it) }, { projectRank(it) }, { it.position })
        )
    }
}

private fun periodTitle(mode: CalendarMode, anchor: LocalDate): String = when (mode) {
    CalendarMode.MONTH -> anchor.format(monthFormatter).replaceFirstChar { it.titlecase() }
    CalendarMode.DAY -> anchor.format(fullDayFormatter).replaceFirstChar { it.titlecase() }
    else -> {
        val start = startOfWeek(anchor)
        val end = start.plusDays(if (mode == CalendarMode.WORKWEEK) 4 else 6)
        "${start.format(rangeDayFormatter)} — ${end.format(rangeDayFormatter)}"
    }
}

@Composable
private fun MonthView(
    anchor: LocalDate,
    today: LocalDate,
    tasks: List<Task>,
    projectsById: Map<String, Project>,
    onSelectDay: (LocalDate) -> Unit,
    onMoveTask: (Task, Int) -> Unit,
    onMoveTaskToDate: (String, LocalDate) -> Unit,
    onTaskClick: (Task) -> Unit,
    wide: Boolean,
    fullTasks: Boolean,
) {
    val first = anchor.withDayOfMonth(1)
    val gridStart = startOfWeek(first)
    val monthEnd = first.withDayOfMonth(first.lengthOfMonth())
    val gridEnd = gridStart.plusDays(
        (ChronoUnit.DAYS.between(gridStart, monthEnd).toInt() / 7 + 1) * 7L - 1
    )
    val days = generateSequence(gridStart) { it.plusDays(1) }
        .takeWhile { !it.isAfter(gridEnd) }
        .toList()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 5.dp),
    ) {
        weekdayShort.forEach { label ->
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
            )
        }
    }

    if (wide || fullTasks) {
        MonthWideGrid(
            days = days,
            first = first,
            today = today,
            anchor = anchor,
            tasks = tasks,
            projectsById = projectsById,
            onSelectDay = onSelectDay,
            onMoveTask = onMoveTask,
            onTaskClick = onTaskClick,
        )
        return
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface),
    ) {
        val cellWidth = maxWidth / 7
        Column {
            days.chunked(7).forEach { week ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    week.forEach { date ->
                        MonthDayCell(
                            date = date,
                            anchor = anchor,
                            today = today,
                            currentMonth = date.month == first.month,
                            tasks = tasks.filter { it.covers(date) },
                            projectsById = projectsById,
                            cellWidth = cellWidth,
                            onSelectDay = onSelectDay,
                            onMoveTask = onMoveTask,
                            onMoveTaskToDate = onMoveTaskToDate,
                            wide = wide,
                            dragEnabled = false,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthDayCell(
    date: LocalDate,
    anchor: LocalDate,
    today: LocalDate,
    currentMonth: Boolean,
    tasks: List<Task>,
    projectsById: Map<String, Project>,
    cellWidth: Dp,
    onSelectDay: (LocalDate) -> Unit,
    onMoveTask: (Task, Int) -> Unit,
    onMoveTaskToDate: (String, LocalDate) -> Unit,
    wide: Boolean,
    dragEnabled: Boolean,
) {
    val density = LocalDensity.current
    val isSelected = date == anchor
    val isToday = date == today
    val cellHeight = if (wide) 72.dp else 58.dp
    val cellWidthPx = with(density) { cellWidth.toPx() }
    val cellHeightPx = with(density) { cellHeight.toPx() }
    var draggingTaskId by remember { mutableStateOf<String?>(null) }
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    val dragOffsetX = with(density) { dragX.toDp() }
    val dragOffsetY = with(density) { dragY.toDp() }

    fun taskDragModifier(task: Task): Modifier = Modifier
        .offset(
            x = if (draggingTaskId == task.id) dragOffsetX else 0.dp,
            y = if (draggingTaskId == task.id) dragOffsetY else 0.dp,
        )
        .zIndex(if (draggingTaskId == task.id) 3f else 0f)
        .dragHandle(
            enabled = dragEnabled,
            onDragStart = {
                draggingTaskId = task.id
                dragX = 0f
                dragY = 0f
            },
            onDrag = { delta ->
                dragX += delta.x
                dragY += delta.y
            },
            onDragEnd = {
                val daysX = (dragX / cellWidthPx).roundToInt()
                val rows = (dragY / cellHeightPx).roundToInt()
                val total = daysX + rows * 7
                val id = task.id
                draggingTaskId = null
                dragX = 0f
                dragY = 0f
                if (total != 0) onMoveTaskToDate(id, date.plusDays(total.toLong()))
            },
        )

    Column(
        modifier = Modifier
            .width(cellWidth)
            .height(cellHeight)
            .background(
                when {
                    isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                    isToday -> MaterialTheme.colorScheme.primary.copy(alpha = 0.04f)
                    else -> Color.Transparent
                }
            )
            .clickable { onSelectDay(date) }
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            date.dayOfMonth.toString(),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Normal,
            color = when {
                isToday -> MaterialTheme.colorScheme.primary
                !currentMonth -> MaterialTheme.colorScheme.outline
                else -> MaterialTheme.colorScheme.onSurface
            },
        )
        Spacer(Modifier.height(3.dp))
        if (wide) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                tasks.take(2).forEach { task ->
                    val color = projectsById[task.projectId]?.color
                        ?: MaterialTheme.colorScheme.primary
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(17.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(color.copy(alpha = if (task.isDone) 0.08f else 0.16f))
                            .then(taskDragModifier(task))
                            .padding(horizontal = 3.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            task.title,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                            color = if (task.isDone) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            textDecoration = if (task.isDone) TextDecoration.LineThrough else null,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (tasks.size > 2) {
                    Text(
                        "+${tasks.size - 2}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                tasks.take(3).forEach { task ->
                    val color = projectsById[task.projectId]?.color
                        ?: MaterialTheme.colorScheme.primary
                    Box(
                        modifier = Modifier
                            .size(15.dp)
                            .then(taskDragModifier(task)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .size(5.dp)
                                .background(
                                    if (task.isDone) TaskerAccent.done else color,
                                    CircleShape,
                                )
                        )
                    }
                }
                if (tasks.size > 3) {
                    Text(
                        "+${tasks.size - 3}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun WeekView(
    mode: CalendarMode,
    anchor: LocalDate,
    today: LocalDate,
    tasks: List<Task>,
    projectsById: Map<String, Project>,
    onSelectDay: (LocalDate) -> Unit,
    onTaskClick: (Task) -> Unit,
    onMoveTask: (Task, Int) -> Unit,
    onReorderTask: (Task, Int) -> Unit,
    onMoveTaskToDate: (String, LocalDate) -> Unit,
    wide: Boolean,
) {
    val weekStart = startOfWeek(anchor)
    val dayCount = if (mode == CalendarMode.WORKWEEK) 5 else 7
    val days = (0 until dayCount).map { weekStart.plusDays(it.toLong()) }
    val placed = packWeekTasks(tasks, weekStart, dayCount)
    val scrollState = rememberScrollState()
    val density = LocalDensity.current

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val dayWidth = if (wide) maxWidth / dayCount else 132.dp
        val totalWidth = dayWidth * dayCount

        LaunchedEffect(mode, weekStart, anchor) {
            val index = days.indexOf(anchor).coerceAtLeast(0)
            scrollState.animateScrollTo(
                with(density) { (dayWidth * index).roundToPx() }
                    .coerceAtMost(scrollState.maxValue)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(scrollState),
        ) {
            WeekHeader(
                days = days,
                selectedDate = anchor,
                today = today,
                dayWidth = dayWidth,
                onSelectDay = onSelectDay,
            )
            WeekGrid(
                days = days,
                placed = placed,
                projectsById = projectsById,
                today = today,
                dayWidth = dayWidth,
                totalWidth = totalWidth,
                onTaskClick = onTaskClick,
                onMoveTask = onMoveTask,
                onReorderTask = onReorderTask,
                onMoveTaskToDate = onMoveTaskToDate,
            )
        }
    }
}

@Composable
private fun WeekHeader(
    days: List<LocalDate>,
    selectedDate: LocalDate,
    today: LocalDate,
    dayWidth: Dp,
    onSelectDay: (LocalDate) -> Unit,
) {
    Row(
        modifier = Modifier
            .width(dayWidth * days.size)
            .padding(vertical = 4.dp),
    ) {
        days.forEach { date ->
            val isToday = date == today
            val isSelected = date == selectedDate
            Column(
                modifier = Modifier
                    .width(dayWidth)
                    .padding(horizontal = 3.dp)
                    .background(
                        if (isSelected && !isToday) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.07f)
                        } else Color.Transparent,
                        RoundedCornerShape(10.dp),
                    )
                    .clickable { onSelectDay(date) }
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    weekdayShort[date.dayOfWeek.value - 1],
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isToday) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(2.dp))
                Box(
                    modifier = Modifier
                        .size(27.dp)
                        .background(
                            if (isToday) MaterialTheme.colorScheme.primary else Color.Transparent,
                            CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        date.dayOfMonth.toString(),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Normal,
                        color = if (isToday) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun WeekGrid(
    days: List<LocalDate>,
    placed: List<PlacedTask>,
    projectsById: Map<String, Project>,
    today: LocalDate,
    dayWidth: Dp,
    totalWidth: Dp,
    onTaskClick: (Task) -> Unit,
    onMoveTask: (Task, Int) -> Unit,
    onReorderTask: (Task, Int) -> Unit,
    onMoveTaskToDate: (String, LocalDate) -> Unit,
) {
    val maxRow = placed.maxOfOrNull { it.row } ?: -1
    val rows = maxOf(1, maxRow + 1)
    val headerHeight = 10.dp
    val rowHeight = 36.dp
    val gridHeight = headerHeight + rowHeight * rows + 8.dp
    val density = LocalDensity.current
    val dayWidthPx = with(density) { dayWidth.toPx() }
    val rowHeightPx = with(density) { rowHeight.toPx() }
    var draggingTaskId by remember { mutableStateOf<String?>(null) }
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    val dragOffsetX = with(density) { dragX.toDp() }
    val dragOffsetY = with(density) { dragY.toDp() }

    Box(
        modifier = Modifier
            .width(totalWidth)
            .height(gridHeight)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface),
    ) {
        val lineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        Row(modifier = Modifier.fillMaxSize()) {
            days.forEachIndexed { index, date ->
                val weekend = date.dayOfWeek == DayOfWeek.SATURDAY ||
                    date.dayOfWeek == DayOfWeek.SUNDAY
                Box(
                    modifier = Modifier
                        .width(dayWidth)
                        .fillMaxSize()
                        .background(
                            when {
                                date == today -> MaterialTheme.colorScheme.primary.copy(alpha = 0.05f)
                                weekend -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.30f)
                                else -> Color.Transparent
                            }
                        )
                            .drawBehind {
                            if (index < days.lastIndex) {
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

        placed.forEach { item ->
            val project = projectsById[item.task.projectId]
            val span = item.endIndex - item.startIndex + 1
            val color = project?.color ?: MaterialTheme.colorScheme.primary
            val dragging = draggingTaskId == item.task.id
            val taskEnd = item.task.endDate ?: item.task.startDate
            val showGrip = taskEnd != null &&
                !taskEnd.isBefore(days.first()) && !taskEnd.isAfter(days.last())
            Surface(
                onClick = { onTaskClick(item.task) },
                shadowElevation = if (dragging) 5.dp else 0.dp,
                modifier = Modifier
                    .offset(
                        x = dayWidth * item.startIndex + 2.dp + if (dragging) dragOffsetX else 0.dp,
                        y = headerHeight + rowHeight * item.row + 3.dp + if (dragging) dragOffsetY else 0.dp,
                    )
                    .width((dayWidth * span) - 4.dp)
                    .height(34.dp)
                    .zIndex(if (dragging) 3f else 0f),
                shape = RoundedCornerShape(9.dp),
                color = color.copy(alpha = if (item.task.isDone) 0.10f else 0.17f),
                border = BorderStroke(
                    1.dp,
                    color.copy(alpha = if (item.task.isDone) 0.16f else 0.28f),
                ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .background(
                                if (item.task.isDone) TaskerAccent.done else color,
                                CircleShape,
                            )
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = item.task.title,
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                        color = if (item.task.isDone) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        textDecoration = if (item.task.isDone) TextDecoration.LineThrough else null,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (span > 1) {
                        Text(
                            "${span} дн.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (showGrip) {
                        DragGrip(
                            modifier = Modifier
                                .width(24.dp)
                                .fillMaxHeight()
                                .dragHandle(
                                    onDragStart = {
                                        draggingTaskId = item.task.id
                                        dragX = 0f
                                        dragY = 0f
                                    },
                                    onDrag = { delta ->
                                        dragX += delta.x
                                        dragY += delta.y
                                    },
                                    onDragEnd = {
                                        val movedDays = (dragX / dayWidthPx).roundToInt()
                                        val movedRows = (dragY / rowHeightPx).roundToInt()
                                        val vertical = abs(dragY) > abs(dragX) && movedRows != 0
                                        draggingTaskId = null
                                        dragX = 0f
                                        dragY = 0f
                                        if (vertical) {
                                            onReorderTask(item.task, movedRows)
                                        } else if (movedDays != 0) {
                                            onMoveTask(item.task, movedDays)
                                        }
                                    },
                                ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectedDayAgenda(
    date: LocalDate,
    tasks: List<Task>,
    projectsById: Map<String, Project>,
    onTaskClick: (Task) -> Unit,
    onToggleDone: (Task) -> Unit,
    showHeader: Boolean = true,
) {
    if (showHeader) {
        AgendaHeader(date, tasks.size)
    }
    if (tasks.isNotEmpty()) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = if (showHeader) 0.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            tasks.sortedWith(compareBy<Task>({ it.isDone }, { it.startDate }, { it.title }))
                .forEach { task ->
                    TaskCard(
                        task = task,
                        project = projectsById[task.projectId],
                        onClick = { onTaskClick(task) },
                        onToggleDone = { onToggleDone(task) },
                    )
                }
        }
    }
}

@Composable
private fun DayAgenda(
    date: LocalDate,
    tasks: List<Task>,
    projectsById: Map<String, Project>,
    onTaskClick: (Task) -> Unit,
    onToggleDone: (Task) -> Unit,
    onReorderTask: (Task, Int) -> Unit,
) {
    if (tasks.isNotEmpty()) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            tasks.sortedWith(compareBy<Task>({ it.isDone }, { it.startDate }, { it.title }))
                .forEach { task ->
                    ReorderableTaskCard(
                        task = task,
                        project = projectsById[task.projectId],
                        onClick = { onTaskClick(task) },
                        onToggleDone = { onToggleDone(task) },
                        onReorder = { delta -> onReorderTask(task, delta) },
                    )
                }
        }
    }
}

@Composable
private fun ReorderableTaskCard(
    task: Task,
    project: Project?,
    onClick: () -> Unit,
    onToggleDone: () -> Unit,
    onReorder: (Int) -> Unit,
) {
    var dragY by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val offsetY = with(density) { dragY.toDp() }
    val rowHeight = with(density) { 84.dp.toPx() }

    Box(
        modifier = Modifier
            .offset(y = if (dragging) offsetY else 0.dp)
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
                        dragY = 0f
                    },
                    onDrag = { delta ->
                        dragY += delta.y
                    },
                    onDragEnd = {
                        val rows = (dragY / rowHeight).roundToInt()
                        dragging = false
                        dragY = 0f
                        if (rows != 0) onReorder(rows)
                    },
                ),
        )
    }
}

@Composable
private fun AgendaHeader(date: LocalDate, count: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                date.format(selectedDayFormatter).replaceFirstChar { it.titlecase() },
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                weekdayFull[date.dayOfWeek.value - 1],
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            count.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun ModeSelector(
    mode: CalendarMode,
    onSelect: (CalendarMode) -> Unit,
    compact: Boolean,
) {
    Row(
        modifier = (if (compact) Modifier else Modifier.fillMaxWidth())
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = if (compact) 0.dp else 16.dp),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp),
    ) {
        CalendarMode.entries.forEach { item ->
            Surface(
                onClick = { onSelect(item) },
                shape = RoundedCornerShape(9.dp),
                color = if (item == mode) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    Color.Transparent
                },
                border = BorderStroke(
                    1.dp,
                    if (item == mode) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
                ),
            ) {
                Text(
                    text = item.label,
                    style = if (compact) {
                        MaterialTheme.typography.labelSmall
                    } else {
                        MaterialTheme.typography.labelMedium
                    },
                    fontWeight = if (item == mode) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.padding(
                        horizontal = if (compact) 7.dp else 10.dp,
                        vertical = if (compact) 5.dp else 7.dp,
                    ),
                )
            }
        }
    }
}

@Composable
private fun PeriodBar(
    title: String,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
    compact: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (compact) 4.dp else 12.dp, vertical = if (compact) 0.dp else 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onPrev, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Outlined.ChevronLeft, contentDescription = "Назад")
        }
        Text(
            text = title,
            style = if (compact) {
                MaterialTheme.typography.bodyMedium
            } else {
                MaterialTheme.typography.titleMedium
            },
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.Center,
        )
        IconButton(onClick = onNext, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Outlined.ChevronRight, contentDescription = "Вперёд")
        }
        TextButton(onClick = onToday) {
            Text("Сегодня", style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge)
        }
    }
}
