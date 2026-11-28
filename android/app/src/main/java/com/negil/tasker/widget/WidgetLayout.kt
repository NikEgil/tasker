package com.negil.tasker.widget

import com.negil.tasker.ui.model.Task
import java.time.LocalDate
import java.time.temporal.ChronoUnit

internal data class WidgetPlaced(
    val task: Task,
    val startIndex: Int,
    val endIndex: Int,
    val row: Int,
)

/** Чистая геометрия виджетов: раскладка задач по строкам и высотам недель. */
internal object WidgetLayout {
    /**
     * Раскладывает задачи недели по непересекающимся строкам тем же способом,
     * что и календарь приложения.
     */
    fun packWeek(tasks: List<Task>, weekStart: LocalDate): List<WidgetPlaced> {
        val weekEnd = weekStart.plusDays(6)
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
            val endIndex = minOf(6, ChronoUnit.DAYS.between(weekStart, end).toInt())
            var row = 0
            while (row < rowEnds.size && rowEnds[row] >= startIndex) row++
            if (row == rowEnds.size) rowEnds.add(endIndex) else rowEnds[row] = endIndex
            WidgetPlaced(task, startIndex, endIndex, row)
        }
    }

    /**
     * Распределяет строки задач по неделям. Сначала по одной строке получают
     * все занятые недели, затем место отдаётся неделям с меньшим спросом,
     * чтобы маленькие недели не страдали из-за перегруженных.
     */
    fun rowBudgets(demandRows: IntArray, capacityRows: Int): IntArray {
        val budgets = IntArray(demandRows.size)
        val busy = demandRows.indices.filter { demandRows[it] > 0 }
        var remaining = capacityRows
        busy.forEach { index ->
            if (remaining > 0) {
                budgets[index] = 1
                remaining--
            }
        }
        while (remaining > 0) {
            var assigned = false
            busy.sortedBy { demandRows[it] }.forEach { index ->
                if (remaining > 0 && budgets[index] < demandRows[index]) {
                    budgets[index]++
                    remaining--
                    assigned = true
                }
            }
            if (!assigned) break
        }
        return budgets
    }

    /**
     * Поднимает низкие недели к высоким, пока хватает места. Высокая неделя
     * остаётся выше только настолько, сколько требуют её строки задач.
     */
    fun distributeHeightEvenly(base: FloatArray, available: Float): FloatArray {
        val heights = base.copyOf()
        val total = heights.sum()
        if (total > available) {
            val scale = available / total
            for (index in heights.indices) heights[index] *= scale
            return heights
        }
        var extra = available - total
        var guard = 0
        while (extra > 0.01f && guard++ < 64) {
            val minHeight = heights.min()
            val lowest = heights.indices.filter {
                kotlin.math.abs(heights[it] - minHeight) < 0.01f
            }
            val nextHeight = heights.filter { it > minHeight + 0.01f }.minOrNull()
            if (nextHeight == null) {
                val add = extra / lowest.size
                lowest.forEach { heights[it] += add }
                break
            }
            val needed = (nextHeight - minHeight) * lowest.size
            if (extra >= needed) {
                lowest.forEach { heights[it] = nextHeight }
                extra -= needed
            } else {
                val add = extra / lowest.size
                lowest.forEach { heights[it] += add }
                break
            }
        }
        return heights
    }
}
