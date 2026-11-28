package com.negil.tasker.widget

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.negil.tasker.MainActivity
import com.negil.tasker.data.TaskerRepository
import com.negil.tasker.ui.components.TaskDetailDialog
import com.negil.tasker.ui.model.Project
import com.negil.tasker.ui.model.Task
import com.negil.tasker.ui.theme.TaskerTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Показывает тот же компактный диалог задачи, что и приложение, но поверх
 * домашнего экрана. Приложение при клике на задачу виджета не запускается.
 */
class WidgetTaskDialogActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val taskId = intent.getStringExtra(WidgetOpenRequests.EXTRA_TASK_ID)
        if (taskId.isNullOrBlank()) {
            finish()
            return
        }
        setContent {
            TaskerTheme {
                WidgetTaskOverlay(taskId = taskId, onClose = { finish() })
            }
        }
    }
}

@Composable
private fun WidgetTaskOverlay(taskId: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val repository = remember(context) { TaskerRepository(context) }
    val scope = rememberCoroutineScope()
    var task by remember { mutableStateOf<Task?>(null) }
    var project by remember { mutableStateOf<Project?>(null) }

    LaunchedEffect(taskId) {
        val loaded = withContext(Dispatchers.IO) {
            val tasks = repository.tasks()
            tasks.firstOrNull { it.id == taskId } to repository.projects()
        }
        if (loaded.first == null) {
            onClose()
            return@LaunchedEffect
        }
        task = loaded.first
        project = loaded.second.firstOrNull { it.id == loaded.first?.projectId }
    }

    DisposableEffect(Unit) {
        onDispose { repository.close() }
    }

    val current = task ?: return
    TaskDetailDialog(
        task = current,
        project = project,
        onDismiss = onClose,
        onStatusChange = { status ->
            scope.launch {
                withContext(Dispatchers.IO) {
                    repository.setTaskStatus(current, status)
                }
                task = current.copy(status = status)
                WidgetRefresh.request(context)
            }
        },
        onDelete = {},
        showDelete = false,
        onEdit = {
            context.startActivity(
                Intent(context, MainActivity::class.java).apply {
                    putExtra(WidgetOpenRequests.EXTRA_TASK_ID, current.id)
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
                }
            )
            onClose()
        },
    )
}
