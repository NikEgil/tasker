package com.negil.tasker.widget

import com.negil.tasker.ui.model.Task
import com.negil.tasker.ui.model.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WidgetLayoutTest {
    private fun task(
        id: String,
        start: LocalDate,
        end: LocalDate = start,
        order: Int? = null,
    ) = Task(
        id = id,
        projectId = "project",
        title = id,
        status = TaskStatus.URGENT,
        startDate = start,
        endDate = end,
        calendarOrder = order,
    )

    @Test
    fun `tasks without overlapping days share a row`() {
        val monday = LocalDate.of(2026, 11, 16)
        val placed = WidgetLayout.packWeek(
            listOf(
                task("a", monday.plusDays(1), monday.plusDays(2)),
                task("b", monday.plusDays(3), monday.plusDays(4)),
                task("c", monday.plusDays(2), monday.plusDays(3)),
            ),
            monday,
        )

        assertEquals(0, placed.single { it.task.id == "a" }.row)
        assertEquals(0, placed.single { it.task.id == "b" }.row)
        assertEquals(1, placed.single { it.task.id == "c" }.row)
    }

    @Test
    fun `multi day task is clipped to week columns`() {
        val monday = LocalDate.of(2026, 11, 16)
        val placed = WidgetLayout.packWeek(
            listOf(task("long", monday.minusDays(4), monday.plusDays(10))),
            monday,
        ).single()

        assertEquals(0, placed.startIndex)
        assertEquals(6, placed.endIndex)
    }

    @Test
    fun `small weeks get rows before loaded weeks`() {
        val budgets = WidgetLayout.rowBudgets(
            demandRows = intArrayOf(1, 5, 0, 3),
            capacityRows = 7,
        )

        assertEquals(1, budgets[0])
        assertEquals(3, budgets[3])
        assertEquals(3, budgets[1])
        assertEquals(0, budgets[2])
        assertEquals(7, budgets.sum())
    }

    @Test
    fun `budgets are limited when there is no free space`() {
        val budgets = WidgetLayout.rowBudgets(
            demandRows = intArrayOf(4, 4),
            capacityRows = 1,
        )

        assertEquals(1, budgets.sum())
        assertTrue(budgets.any { it == 0 })
    }

    @Test
    fun `heights are equalized over the whole widget`() {
        val heights = WidgetLayout.distributeHeightEvenly(
            base = floatArrayOf(20f, 50f, 20f),
            available = 210f,
        )

        assertEquals(210f, heights.sum(), 0.01f)
        assertEquals(heights[0], heights[1], 0.01f)
        assertEquals(heights[1], heights[2], 0.01f)
    }

    @Test
    fun `tall week is not stretched more than its tasks need`() {
        val heights = WidgetLayout.distributeHeightEvenly(
            base = floatArrayOf(20f, 100f, 20f),
            available = 200f,
        )

        assertEquals(200f, heights.sum(), 0.01f)
        assertEquals(50f, heights[0], 0.01f)
        assertEquals(100f, heights[1], 0.01f)
        assertEquals(50f, heights[2], 0.01f)
    }
}
