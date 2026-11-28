package com.negil.tasker.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.unit.dp

/**
 * A small explicit drag handle. It consumes the initial pointer down so a
 * surrounding scroll container cannot steal the gesture.
 */
fun Modifier.dragHandle(
    onDragStart: () -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    enabled: Boolean = true,
): Modifier = if (!enabled) this else pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        down.consume()
        var dragged = false
        var distance = 0f
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) break
            if (change.positionChanged()) {
                val delta = change.position - change.previousPosition
                distance += delta.getDistance()
                if (!dragged && distance > viewConfiguration.touchSlop) {
                    dragged = true
                    onDragStart()
                }
                if (dragged) {
                    change.consume()
                    onDrag(delta)
                }
            }
        }
        if (dragged) onDragEnd()
    }
}

@Composable
fun DragGrip(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            repeat(3) {
                Box(
                    Modifier
                        .width(9.dp)
                        .height(1.5.dp)
                        .background(color.copy(alpha = 0.55f), RoundedCornerShape(1.dp))
                )
            }
        }
    }
}
