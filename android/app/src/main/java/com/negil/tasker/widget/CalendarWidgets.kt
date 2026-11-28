package com.negil.tasker.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.util.TypedValue
import android.widget.RemoteViews
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.negil.tasker.MainActivity
import com.negil.tasker.R
import com.negil.tasker.data.TaskerRepository
import com.negil.tasker.ui.model.Project
import com.negil.tasker.ui.model.Task
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.absoluteValue

const val ACTION_WIDGET_REFRESH = "com.negil.tasker.widget.REFRESH"
const val ACTION_WIDGET_PREV = "com.negil.tasker.widget.PREV"
const val ACTION_WIDGET_NEXT = "com.negil.tasker.widget.NEXT"
const val ACTION_WIDGET_NOOP = "com.negil.tasker.widget.NOOP"
const val ACTION_WIDGET_NEW_TASK = "com.negil.tasker.widget.NEW_TASK"
const val EXTRA_WIDGET_ID = "widget_id"

data class WidgetOpenRequest(
    val taskId: String? = null,
    val newTask: Boolean = false,
)

/**
 * События виджетов передаются в уже запущенное приложение через StateFlow,
 * поэтому клик по задаче открывает редактор и при cold start, и при
 * повторном клике по виджету.
 */
object WidgetOpenRequests {
    const val EXTRA_TASK_ID = "widget_task_id"
    const val EXTRA_NEW_TASK = "widget_new_task"
    val events = MutableStateFlow<WidgetOpenRequest?>(null)

    fun submit(intent: Intent) {
        val taskId = intent.getStringExtra(EXTRA_TASK_ID)
        val newTask = intent.getBooleanExtra(EXTRA_NEW_TASK, false) ||
            intent.action == ACTION_WIDGET_NEW_TASK
        if (taskId == null && !newTask) return
        events.value = WidgetOpenRequest(taskId = taskId, newTask = newTask)
        intent.removeExtra(EXTRA_TASK_ID)
        intent.removeExtra(EXTRA_NEW_TASK)
    }
}

object WidgetRefresh {
    fun request(context: Context) {
        listOf(
            MonthCalendarWidgetProvider::class.java,
            WeekCalendarWidgetProvider::class.java,
        ).forEach { provider ->
            context.sendBroadcast(Intent(context, provider).setAction(ACTION_WIDGET_REFRESH))
        }
    }
}

abstract class BaseCalendarWidgetProvider : AppWidgetProvider() {
    protected abstract val widgetMode: WidgetMode
    protected abstract val layoutId: Int
    protected abstract val providerClass: Class<out BaseCalendarWidgetProvider>

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        refresh(context, appWidgetManager, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_WIDGET_REFRESH -> {
                val manager = AppWidgetManager.getInstance(context)
                refresh(context, manager, widgetIds(context, manager))
            }
            ACTION_WIDGET_PREV, ACTION_WIDGET_NEXT -> {
                val id = intent.getIntExtra(EXTRA_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return
                val step = if (intent.action == ACTION_WIDGET_PREV) -1 else 1
                val current = anchor(context, id)
                val next = when (widgetMode) {
                    WidgetMode.MONTH -> current.plusMonths(step.toLong())
                    WidgetMode.WEEK -> current.plusWeeks(step.toLong())
                }
                saveAnchor(context, id, next)
                val manager = AppWidgetManager.getInstance(context)
                refresh(context, manager, intArrayOf(id))
            }
            else -> super.onReceive(context, intent)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: android.os.Bundle,
    ) {
        refresh(context, appWidgetManager, intArrayOf(appWidgetId))
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        appWidgetIds.forEach { id ->
            editor.remove(anchorKey(id))
            WidgetSettingsStore.clear(context, widgetMode, id)
        }
        editor.apply()
    }

    private fun widgetIds(context: Context, manager: AppWidgetManager): IntArray =
        manager.getAppWidgetIds(ComponentName(context, providerClass))

    private fun refresh(
        context: Context,
        manager: AppWidgetManager,
        ids: IntArray,
    ) {
        if (ids.isEmpty()) return
        val result = goAsync()
        Thread {
            val repository = TaskerRepository(context)
            try {
                val projects = repository.projects()
                val tasks = repository.tasks()
                ids.forEach { id ->
                    manager.updateAppWidget(
                        id,
                        buildViews(context, id, anchor(context, id), projects, tasks),
                    )
                }
            } catch (error: Exception) {
                android.util.Log.w("TaskerWidget", "Не удалось обновить виджет", error)
            } finally {
                repository.close()
                result.finish()
            }
        }.start()
    }

    private fun buildViews(
        context: Context,
        widgetId: Int,
        anchor: LocalDate,
        projects: List<Project>,
        tasks: List<Task>,
    ): RemoteViews {
        val views = RemoteViews(context.packageName, layoutId)
        val settings = WidgetSettingsStore.load(context, widgetMode, widgetId)
        val palette = WidgetSettingsStore.palette(context, settings.scheme)
        val options = AppWidgetManager.getInstance(context).getAppWidgetOptions(widgetId)
        val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
        val maxHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
        val heightDp = maxOf(minHeight, maxHeight).takeIf { it > 0 }?.toFloat()
            ?: if (widgetMode == WidgetMode.MONTH) 300f else 190f
        val title = when (widgetMode) {
            WidgetMode.MONTH -> anchor.format(monthFormatter)
                .replaceFirstChar { it.titlecase() }
            WidgetMode.WEEK -> periodWeekLabel(anchor)
        }
        views.setInt(R.id.widget_root, "setBackgroundResource", palette.background)
        listOf(R.id.widget_prev, R.id.widget_next, R.id.widget_settings, R.id.widget_add)
            .forEach { id ->
                views.setInt(id, "setBackgroundResource", palette.button)
                views.setViewLayoutWidth(
                    id, 34f * settings.fontScale, TypedValue.COMPLEX_UNIT_DIP,
                )
                views.setViewLayoutHeight(
                    id, 34f * settings.fontScale, TypedValue.COMPLEX_UNIT_DIP,
                )
            }
        listOf(
            R.id.widget_prev to 24f,
            R.id.widget_next to 24f,
            R.id.widget_settings to 17f,
            R.id.widget_add to 23f,
        ).forEach { (id, size) ->
            views.setTextColor(id, palette.accent)
            views.setTextViewTextSize(
                id,
                TypedValue.COMPLEX_UNIT_SP,
                size * settings.fontScale,
            )
        }
        views.setOnClickPendingIntent(R.id.widget_root, noopIntent(context, widgetId))
        views.setTextViewText(R.id.widget_period, title)
        views.setTextColor(R.id.widget_period, palette.text)
        views.setTextViewTextSize(
            R.id.widget_period,
            TypedValue.COMPLEX_UNIT_SP,
            15f * settings.fontScale,
        )
        if (widgetMode == WidgetMode.MONTH) {
            weekdayIds.forEach { id ->
                views.setTextColor(id, palette.muted)
                views.setTextViewTextSize(
                    id,
                    TypedValue.COMPLEX_UNIT_SP,
                    10f * settings.fontScale,
                )
            }
        }
        views.setOnClickPendingIntent(
            R.id.widget_prev,
            controlIntent(context, widgetId, ACTION_WIDGET_PREV, 1),
        )
        views.setOnClickPendingIntent(
            R.id.widget_next,
            controlIntent(context, widgetId, ACTION_WIDGET_NEXT, 2),
        )
        views.setOnClickPendingIntent(
            R.id.widget_settings,
            settingsIntent(context, widgetId),
        )
        views.setOnClickPendingIntent(R.id.widget_add, addTaskIntent(context, widgetId))
        val projectsById = projects.associateBy { it.id }
        when (widgetMode) {
            WidgetMode.MONTH -> fillMonth(
                context, views, widgetId, anchor, projectsById, tasks, settings, palette, heightDp,
            )
            WidgetMode.WEEK -> fillWeek(
                context, views, widgetId, anchor, projectsById, tasks, settings, palette, heightDp,
            )
        }
        return views
    }

    private fun fillMonth(
        context: Context,
        views: RemoteViews,
        widgetId: Int,
        anchor: LocalDate,
        projectsById: Map<String, Project>,
        tasks: List<Task>,
        settings: WidgetSettings,
        palette: WidgetPalette,
        heightDp: Float,
    ) {
        val first = anchor.withDayOfMonth(1)
        val gridStart = first.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val monthEnd = first.withDayOfMonth(first.lengthOfMonth())
        val gridEnd = gridStart.plusDays(
            ((ChronoUnit.DAYS.between(gridStart, monthEnd).toInt() / 7 + 1) * 7L) - 1
        )
        val weekCount = (ChronoUnit.DAYS.between(gridStart, gridEnd).toInt() + 1) / 7
        val scale = settings.fontScale
        val barStep = 19f * scale
        val barHeight = 17f * scale
        val dayTitle = 18f * scale
        val headerHeight = 10f + 34f * scale + 6f + 12f * scale + 2f
        val available = (heightDp - headerHeight - 10f).coerceAtLeast(weekCount * dayTitle)
        val packedWeeks = (0 until weekCount).map { index ->
            WidgetLayout.packWeek(tasks, gridStart.plusWeeks(index.toLong()))
        }
        val demandRows = packedWeeks.map { packed ->
            if (packed.isEmpty()) 0 else packed.maxOf { it.row } + 1
        }
        val budgets = if (!settings.adaptiveGrid) {
            IntArray(weekCount) { minOf(demandRows[it], 2) }
        } else {
            val capacityRows = ((available - weekCount * dayTitle) / barStep)
                .toInt().coerceAtLeast(0)
            WidgetLayout.rowBudgets(demandRows.toIntArray(), capacityRows)
        }
        val baseHeights = FloatArray(weekCount) { index ->
            dayTitle + budgets[index] * barStep
        }
        val rowHeights = WidgetLayout.distributeHeightEvenly(baseHeights, available)

        views.removeAllViews(R.id.widget_month_grid)
        var date = gridStart
        var weekIndex = 0
        while (!date.isAfter(gridEnd)) {
            val row = RemoteViews(context.packageName, R.layout.widget_month_week)
            row.setViewLayoutHeight(
                R.id.widget_month_week_root,
                rowHeights[weekIndex],
                TypedValue.COMPLEX_UNIT_DIP,
            )
            weekDayIds.forEach { id ->
                row.setOnClickPendingIntent(id, noopIntent(context, widgetId))
            }
            for (index in 0..6) {
                val day = date.plusDays(index.toLong())
                val isToday = day == LocalDate.now()
                row.setTextViewText(dayTitleIds[index], day.dayOfMonth.toString())
                row.setInt(
                    dayTitleIds[index],
                    "setBackgroundResource",
                    if (isToday) palette.today else 0,
                )
                row.setTextColor(
                    dayTitleIds[index],
                    when {
                        isToday -> palette.accent
                        day.month == first.month -> palette.text
                        else -> palette.outside
                    },
                )
                row.setTextViewTextSize(
                    dayTitleIds[index],
                    TypedValue.COMPLEX_UNIT_SP,
                    10f * scale,
                )
            }
            row.removeAllViews(R.id.widget_month_week_tasks)
            val packed = packedWeeks[weekIndex]
            val visibleLimit = budgets[weekIndex]
            val visible = packed.filter { it.row < visibleLimit }
            visible.groupBy { it.row }.toSortedMap().values.forEach { items ->
                row.addView(
                    R.id.widget_month_week_tasks,
                    packedTaskRow(
                        context, widgetId, items, projectsById, settings, palette, barHeight,
                    ),
                )
            }
            for (dayIndex in 0..6) {
                val day = date.plusDays(dayIndex.toLong())
                val total = tasksForDay(tasks, day).size
                val shown = visible.count { item ->
                    dayIndex >= item.startIndex && dayIndex <= item.endIndex
                }
                setMoreLabel(row, dayIndex, total, shown, settings, palette)
            }
            views.addView(R.id.widget_month_grid, row)
            date = date.plusDays(7)
            weekIndex++
        }
    }

    private fun fillWeek(
        context: Context,
        views: RemoteViews,
        widgetId: Int,
        anchor: LocalDate,
        projectsById: Map<String, Project>,
        tasks: List<Task>,
        settings: WidgetSettings,
        palette: WidgetPalette,
        heightDp: Float,
    ) {
        val start = anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val scale = settings.fontScale
        val barStep = 19f * scale
        val barHeight = 17f * scale
        weekDayIds.forEach { id ->
            views.setOnClickPendingIntent(id, noopIntent(context, widgetId))
        }
        for (index in 0..6) {
            val day = start.plusDays(index.toLong())
            val isToday = day == LocalDate.now()
            views.setTextViewText(
                dayTitleIds[index],
                "${weekdayShort[day.dayOfWeek.value - 1]}\n${day.dayOfMonth}",
            )
            views.setInt(
                dayTitleIds[index],
                "setBackgroundResource",
                if (isToday) palette.today else 0,
            )
            views.setTextColor(
                dayTitleIds[index],
                if (isToday) palette.accent else palette.text,
            )
            views.setTextViewTextSize(
                dayTitleIds[index],
                TypedValue.COMPLEX_UNIT_SP,
                11f * scale,
            )
        }
        views.removeAllViews(R.id.widget_week_tasks)
        val packed = WidgetLayout.packWeek(tasks, start)
        val dayHeaderHeight = 22f * scale + 6f
        val available = (heightDp - 50f - dayHeaderHeight - 10f).coerceAtLeast(20f)
        val visibleLimit = if (settings.adaptiveGrid) {
            (available / barStep).toInt().coerceAtLeast(1)
        } else {
            4
        }
        val visible = packed.filter { it.row < visibleLimit }
        visible.groupBy { it.row }.toSortedMap().values.forEach { items ->
            views.addView(
                R.id.widget_week_tasks,
                packedTaskRow(
                    context, widgetId, items, projectsById, settings, palette, barHeight,
                ),
            )
        }
        for (dayIndex in 0..6) {
            val day = start.plusDays(dayIndex.toLong())
            val total = tasksForDay(tasks, day).size
            val shown = visible.count { item ->
                dayIndex >= item.startIndex && dayIndex <= item.endIndex
            }
            setMoreLabel(views, dayIndex, total, shown, settings, palette)
        }
    }

    private fun packedTaskRow(
        context: Context,
        widgetId: Int,
        items: List<WidgetPlaced>,
        projectsById: Map<String, Project>,
        settings: WidgetSettings,
        palette: WidgetPalette,
        barHeight: Float,
    ): RemoteViews {
        val row = RemoteViews(context.packageName, R.layout.widget_task_row)
        var cursor = 0
        items.sortedBy { it.startIndex }.forEach { item ->
            val gap = item.startIndex - cursor
            if (gap > 0) {
                row.addView(R.id.widget_task_row, gapSegment(context, gap))
            }
            val span = item.endIndex - item.startIndex + 1
            row.addView(
                R.id.widget_task_row,
                barSegment(
                    context, widgetId, item.task, projectsById[item.task.projectId],
                    settings, palette, span, barHeight,
                ),
            )
            cursor = maxOf(cursor, item.endIndex + 1)
        }
        val trailing = 7 - cursor
        if (trailing > 0) {
            row.addView(R.id.widget_task_row, gapSegment(context, trailing))
        }
        return row
    }

    private fun gapSegment(context: Context, weight: Int): RemoteViews {
        val index = weight.coerceIn(1, 7) - 1
        return RemoteViews(context.packageName, gapSegmentLayouts[index])
    }

    private fun barSegment(
        context: Context,
        widgetId: Int,
        task: Task,
        project: Project?,
        settings: WidgetSettings,
        palette: WidgetPalette,
        span: Int,
        barHeight: Float,
    ): RemoteViews {
        val index = span.coerceIn(1, 7) - 1
        val barId = barSegmentIds[index]
        val segment = RemoteViews(context.packageName, barSegmentLayouts[index])
        segment.setTextViewText(barId, task.title)
        segment.setTextViewTextSize(
            barId,
            TypedValue.COMPLEX_UNIT_SP,
            9f * settings.fontScale,
        )
        val projectColor = project?.color?.toArgb() ?: palette.accent
        val backgroundRes = if (task.isDone) {
            if (androidx.compose.ui.graphics.Color(palette.text).luminance() > 0.5f) {
                R.drawable.widget_task_bg_done_dark
            } else {
                R.drawable.widget_task_bg_done
            }
        } else {
            nearestBarBackground(projectColor)
        }
        segment.setInt(barId, "setBackgroundResource", backgroundRes)
        segment.setTextColor(
            barId,
            if (task.isDone) palette.text else contrastColor(projectColor),
        )
        segment.setInt(
            barId,
            "setPaintFlags",
            Paint.ANTI_ALIAS_FLAG or if (task.isDone) Paint.STRIKE_THRU_TEXT_FLAG else 0,
        )
        segment.setViewLayoutHeight(barId, barHeight, TypedValue.COMPLEX_UNIT_DIP)
        segment.setOnClickPendingIntent(
            barId,
            taskIntent(context, widgetId, task.id),
        )
        return segment
    }

    private fun setMoreLabel(
        container: RemoteViews,
        index: Int,
        total: Int,
        shown: Int,
        settings: WidgetSettings,
        palette: WidgetPalette,
    ) {
        val remaining = (total - shown).coerceAtLeast(0)
        val more = localMoreIds[index]
        if (remaining > 0) {
            container.setTextViewText(more, "+$remaining")
            container.setTextColor(more, palette.muted)
            container.setTextViewTextSize(
                more,
                TypedValue.COMPLEX_UNIT_SP,
                7f * settings.fontScale,
            )
            container.setViewVisibility(more, android.view.View.VISIBLE)
        } else {
            container.setViewVisibility(more, android.view.View.GONE)
        }
    }

    private fun tasksForDay(tasks: List<Task>, day: LocalDate): List<Task> =
        tasks.filter { it.covers(day) }
            .sortedWith(compareBy<Task>({ it.isDone }, { statusRank(it) }, { it.title }))

    private fun statusRank(task: Task): Int = when (task.status.name) {
        "URGENT" -> 0
        "LATER" -> 1
        else -> 2
    }

    private fun contrastColor(argb: Int): Int {
        val luminance = Color(argb).luminance()
        return if (luminance > 0.55f) 0xFF17171C.toInt() else AndroidColor.WHITE
    }

    private fun noopIntent(context: Context, widgetId: Int): PendingIntent {
        val intent = Intent(context, providerClass).apply {
            action = ACTION_WIDGET_NOOP
            putExtra(EXTRA_WIDGET_ID, widgetId)
        }
        return PendingIntent.getBroadcast(
            context,
            9000 + widgetId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun controlIntent(
        context: Context,
        widgetId: Int,
        action: String,
        code: Int,
    ): PendingIntent {
        val intent = Intent(context, providerClass).apply {
            this.action = action
            putExtra(EXTRA_WIDGET_ID, widgetId)
        }
        return PendingIntent.getBroadcast(
            context,
            widgetId * 10 + code,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun settingsIntent(context: Context, widgetId: Int): PendingIntent {
        val intent = Intent(context, WidgetConfigActivity::class.java).apply {
            putExtra(WidgetSettingsStore.EXTRA_WIDGET_ID, widgetId)
            putExtra(WidgetSettingsStore.EXTRA_WIDGET_MODE, widgetMode.name)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_MULTIPLE_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
        }
        return PendingIntent.getActivity(
            context,
            8000 + widgetId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun addTaskIntent(context: Context, widgetId: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            data = android.net.Uri.parse("tasker://widget/$widgetId/new-task")
            putExtra(WidgetOpenRequests.EXTRA_NEW_TASK, true)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
        return PendingIntent.getActivity(
            context,
            20000 + widgetId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun taskIntent(context: Context, widgetId: Int, taskId: String): PendingIntent {
        val intent = Intent(context, WidgetTaskDialogActivity::class.java).apply {
            data = android.net.Uri.parse("tasker://widget/$widgetId/task/$taskId")
            putExtra(WidgetOpenRequests.EXTRA_TASK_ID, taskId)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_MULTIPLE_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
        return PendingIntent.getActivity(
            context,
            10000 + widgetId * 31 + taskId.hashCode().absoluteValue % 1000,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun anchorKey(widgetId: Int): String = "${widgetMode.name.lowercase()}_$widgetId"

    private fun anchor(context: Context, widgetId: Int): LocalDate {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return LocalDate.ofEpochDay(
            prefs.getLong(anchorKey(widgetId), LocalDate.now().toEpochDay())
        )
    }

    private fun saveAnchor(context: Context, widgetId: Int, date: LocalDate) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putLong(anchorKey(widgetId), date.toEpochDay())
            .apply()
    }

    companion object {
        private const val PREFS = "tasker_widgets"
        private val monthFormatter = DateTimeFormatter.ofPattern("LLLL yyyy", Locale.forLanguageTag("ru"))
        private val weekDayFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("ru"))
        private val weekdayShort = arrayOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")

        private val weekdayIds = intArrayOf(
            R.id.widget_weekday_0, R.id.widget_weekday_1, R.id.widget_weekday_2,
            R.id.widget_weekday_3, R.id.widget_weekday_4, R.id.widget_weekday_5,
            R.id.widget_weekday_6,
        )
        private val weekDayIds = intArrayOf(
            R.id.week_day_0, R.id.week_day_1, R.id.week_day_2, R.id.week_day_3,
            R.id.week_day_4, R.id.week_day_5, R.id.week_day_6,
        )
        private val dayTitleIds = intArrayOf(
            R.id.week_day_title_0, R.id.week_day_title_1, R.id.week_day_title_2,
            R.id.week_day_title_3, R.id.week_day_title_4, R.id.week_day_title_5,
            R.id.week_day_title_6,
        )
        private val localMoreIds = intArrayOf(
            R.id.week_day_more_0, R.id.week_day_more_1, R.id.week_day_more_2,
            R.id.week_day_more_3, R.id.week_day_more_4, R.id.week_day_more_5,
            R.id.week_day_more_6,
        )

private val pcBarColors = intArrayOf(
    0xFF4C6EF5.toInt(), 0xFF7048E8.toInt(), 0xFF0C8599.toInt(), 0xFF2F9E44.toInt(),
    0xFFE8590C.toInt(), 0xFFC2255C.toInt(), 0xFF5C7CFA.toInt(), 0xFF495057.toInt(),
)
private val barBackgrounds = intArrayOf(
    R.drawable.widget_task_bg_0, R.drawable.widget_task_bg_1,
    R.drawable.widget_task_bg_2, R.drawable.widget_task_bg_3,
    R.drawable.widget_task_bg_4, R.drawable.widget_task_bg_5,
    R.drawable.widget_task_bg_6, R.drawable.widget_task_bg_7,
)

private fun nearestBarBackground(color: Int): Int {
    val index = pcBarColors.indices.minBy { i ->
        val other = pcBarColors[i]
        val dr = android.graphics.Color.red(color) - android.graphics.Color.red(other)
        val dg = android.graphics.Color.green(color) - android.graphics.Color.green(other)
        val db = android.graphics.Color.blue(color) - android.graphics.Color.blue(other)
        dr * dr + dg * dg + db * db
    }
    return barBackgrounds[index]
}

private val barSegmentLayouts = intArrayOf(
    R.layout.widget_segment_bar_1, R.layout.widget_segment_bar_2,
    R.layout.widget_segment_bar_3, R.layout.widget_segment_bar_4,
    R.layout.widget_segment_bar_5, R.layout.widget_segment_bar_6,
    R.layout.widget_segment_bar_7,
)
private val barSegmentIds = intArrayOf(
    R.id.widget_segment_bar_1, R.id.widget_segment_bar_2,
    R.id.widget_segment_bar_3, R.id.widget_segment_bar_4,
    R.id.widget_segment_bar_5, R.id.widget_segment_bar_6,
    R.id.widget_segment_bar_7,
)
private val gapSegmentLayouts = intArrayOf(
    R.layout.widget_segment_gap_1, R.layout.widget_segment_gap_2,
    R.layout.widget_segment_gap_3, R.layout.widget_segment_gap_4,
    R.layout.widget_segment_gap_5, R.layout.widget_segment_gap_6,
    R.layout.widget_segment_gap_7,
)
private fun periodWeekLabel(anchor: LocalDate): String {
            val start = anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val end = start.plusDays(6)
            return "${start.format(weekDayFormatter)} — ${end.format(weekDayFormatter)}"
        }
    }
}

enum class WidgetMode { MONTH, WEEK }

class MonthCalendarWidgetProvider : BaseCalendarWidgetProvider() {
    override val widgetMode = WidgetMode.MONTH
    override val layoutId = R.layout.widget_month
    override val providerClass = MonthCalendarWidgetProvider::class.java
}

class WeekCalendarWidgetProvider : BaseCalendarWidgetProvider() {
    override val widgetMode = WidgetMode.WEEK
    override val layoutId = R.layout.widget_week
    override val providerClass = WeekCalendarWidgetProvider::class.java
}
