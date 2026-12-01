package com.negil.tasker.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import com.negil.tasker.data.CloudSyncController
import com.negil.tasker.data.SftpConnectionMonitor
import com.negil.tasker.data.SftpSync
import com.negil.tasker.widget.WidgetOpenRequests
import com.negil.tasker.widget.WidgetRefresh
import com.negil.tasker.data.TaskerRepository
import com.negil.tasker.ui.components.NewProjectDialog
import com.negil.tasker.ui.components.ProjectEditorDialog
import com.negil.tasker.ui.components.ProjectNotesSheet
import com.negil.tasker.ui.components.TaskEditorDialog
import com.negil.tasker.ui.model.AttachmentDraft
import com.negil.tasker.ui.model.Note
import com.negil.tasker.ui.model.Project
import com.negil.tasker.ui.model.ServerStatus
import com.negil.tasker.ui.model.SyncState
import com.negil.tasker.ui.model.Task
import com.negil.tasker.ui.model.TaskDraft
import com.negil.tasker.ui.model.TaskStatus
import com.negil.tasker.ui.screens.CalendarScreen
import com.negil.tasker.ui.screens.ProjectBoardScreen
import com.negil.tasker.ui.screens.ProjectsScreen
import com.negil.tasker.ui.screens.SettingsScreen
import com.negil.tasker.ui.theme.TaskerTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private enum class RootTab(val label: String) {
    PROJECTS("Проекты"),
    CALENDAR("Календарь"),
    SETTINGS("Ещё"),
}

@Composable
fun TaskerApp() {
    val context = LocalContext.current
    val repository = remember(context) { TaskerRepository(context) }
    val sftpSync = remember(context, repository) {
        SftpSync(
            context,
            repository,
            context.getSharedPreferences("tasker_cloud", Context.MODE_PRIVATE),
        )
    }
    val uiPreferences = remember(context) {
        context.getSharedPreferences("tasker_ui", Context.MODE_PRIVATE)
    }
    val systemDark = isSystemInDarkTheme()
    var darkTheme by rememberSaveable {
        mutableStateOf(uiPreferences.getBoolean("dark_theme", systemDark))
    }
    var fontScale by rememberSaveable {
        mutableFloatStateOf(uiPreferences.getFloat("font_scale", 1f))
    }
    var today by remember { mutableStateOf(LocalDate.now()) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val widgetRequest by WidgetOpenRequests.events.collectAsState()

    val syncState by CloudSyncController.state.collectAsState()
    val connection by SftpConnectionMonitor.state.collectAsState()
    LaunchedEffect(Unit) { SftpConnectionMonitor.start(context) }
    LaunchedEffect(syncState.completedAt) {
        if (syncState.completedAt > 0L) SftpConnectionMonitor.check(context)
    }
    val serverStatus = run {
        val configured = connection.configured || sftpSync.isConfigured()
        val localVersion = sftpSync.localVersion()
        val hasChanges = sftpSync.hasLocalChanges()
        val cached = syncState.manifest ?: sftpSync.lastManifest
        val remote = connection.version
        val state = when {
            !configured -> SyncState.NOT_CONFIGURED
            connection.online == false -> SyncState.OFFLINE
            connection.online == null -> SyncState.CHECKING
            remote != null && (localVersion < 0 || remote > localVersion) -> SyncState.NEED_RECEIVE
            hasChanges -> SyncState.NEED_SEND
            remote != null -> SyncState.SYNCED
            else -> SyncState.UNKNOWN
        }
        ServerStatus(
            state = state,
            configured = configured,
            online = connection.online,
            localVersion = localVersion.takeIf { it >= 0 },
            remoteVersion = remote,
            device = cached?.device,
            updatedAt = cached?.updatedAt,
            error = connection.error,
        )
    }

    val projects: SnapshotStateList<Project> = remember { mutableStateListOf() }
    val archivedProjects: SnapshotStateList<Project> = remember { mutableStateListOf() }
    val tasks: SnapshotStateList<Task> = remember { mutableStateListOf() }
    var notes by remember { mutableStateOf<List<Note>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    var currentTab by rememberSaveable { mutableStateOf(RootTab.PROJECTS) }
    var openedProjectId by rememberSaveable { mutableStateOf<String?>(null) }
    var editorOpen by remember { mutableStateOf(false) }
    var editingTaskId by remember { mutableStateOf<String?>(null) }
    var addProjectOpen by remember { mutableStateOf(false) }
    var renamingProjectId by rememberSaveable { mutableStateOf<String?>(null) }
    var notesProjectId by rememberSaveable { mutableStateOf<String?>(null) }
    var calendarDayRequest by rememberSaveable { mutableIntStateOf(0) }
    val configuration = LocalConfiguration.current
    val focusCalendar = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
        currentTab == RootTab.CALENDAR && openedProjectId == null
    val activity = context as? Activity
    LaunchedEffect(currentTab, openedProjectId) {
        if (currentTab != RootTab.CALENDAR || openedProjectId != null) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    val openedProject = projects.firstOrNull { it.id == openedProjectId }
    val editingTask = editingTaskId?.let { id -> tasks.firstOrNull { it.id == id } }
    val notesProject = notesProjectId?.let { id -> projects.firstOrNull { it.id == id } }
    val renamingProject = renamingProjectId?.let { id -> projects.firstOrNull { it.id == id } }

    fun reloadProjects() {
        val all = repository.projects(includeArchived = true)
        projects.clear()
        projects.addAll(all.filterNot { it.archived })
        archivedProjects.clear()
        archivedProjects.addAll(all.filter { it.archived })
        WidgetRefresh.request(context)
    }

    fun reloadTasks() {
        tasks.clear()
        tasks.addAll(repository.tasks())
        WidgetRefresh.request(context)
    }

    fun archiveProject(project: Project) {
        if (notesProjectId == project.id) notesProjectId = null
        if (openedProjectId == project.id) openedProjectId = null
        if (renamingProjectId == project.id) renamingProjectId = null
        repository.setProjectArchived(project.id, true)
        reloadProjects()
        reloadTasks()
    }

    fun restoreProject(project: Project) {
        repository.setProjectArchived(project.id, false)
        reloadProjects()
        reloadTasks()
    }

    LaunchedEffect(darkTheme, fontScale) {
        uiPreferences.edit()
            .putBoolean("dark_theme", darkTheme)
            .putFloat("font_scale", fontScale)
            .apply()
    }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) {
            repository.projects(includeArchived = true) to repository.tasks()
        }
        val allProjects = loaded.first
        projects.clear()
        projects.addAll(allProjects.filterNot { it.archived })
        archivedProjects.clear()
        archivedProjects.addAll(allProjects.filter { it.archived })
        tasks.clear()
        tasks.addAll(loaded.second)
        loading = false
        WidgetRefresh.request(context)
    }

    LaunchedEffect(widgetRequest, loading, projects.size, tasks.size) {
        val request = widgetRequest ?: return@LaunchedEffect
        if (loading) return@LaunchedEffect
        if (request.newTask) {
            if (projects.isEmpty()) return@LaunchedEffect
            editingTaskId = null
            editorOpen = true
        } else {
            val task = request.taskId?.let { id -> tasks.firstOrNull { it.id == id } }
            if (task == null) {
                if (loading || tasks.isEmpty()) return@LaunchedEffect
                WidgetOpenRequests.events.value = null
                return@LaunchedEffect
            }
            editingTaskId = task.id
            editorOpen = true
        }
        WidgetOpenRequests.events.value = null
    }

    LaunchedEffect(notesProjectId) {
        notes = withContext(Dispatchers.IO) {
            notesProjectId?.let { repository.notes(it) }.orEmpty()
        }
    }

    DisposableEffect(repository) {
        onDispose { repository.close() }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) today = LocalDate.now()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler(
        enabled = editorOpen || addProjectOpen || renamingProjectId != null ||
            notesProjectId != null || openedProjectId != null ||
            currentTab != RootTab.PROJECTS
    ) {
        when {
            editorOpen -> {
                editorOpen = false
                editingTaskId = null
            }
            addProjectOpen -> addProjectOpen = false
            renamingProjectId != null -> renamingProjectId = null
            notesProjectId != null -> notesProjectId = null
            openedProjectId != null -> openedProjectId = null
            currentTab != RootTab.PROJECTS -> currentTab = RootTab.PROJECTS
        }
    }

    fun toggleTask(task: Task) {
        repository.setTaskStatus(
            task,
            if (task.isDone) TaskStatus.LATER else TaskStatus.DONE,
        )
        reloadTasks()
    }

    fun moveTask(task: Task, days: Int) {
        repository.moveTaskDates(task, days)
        reloadTasks()
    }

    fun moveTaskStatus(task: Task, status: TaskStatus) {
        if (task.status == status) return
        repository.setTaskStatus(task, status)
        reloadTasks()
    }

    fun moveTaskToDate(taskId: String, date: LocalDate) {
        val task = tasks.firstOrNull { it.id == taskId } ?: return
        val start = task.startDate ?: return
        val days = ChronoUnit.DAYS.between(start, date).toInt()
        if (days != 0) {
            repository.moveTaskDates(task, days)
            reloadTasks()
        }
    }

    fun reorderTask(task: Task, deltaRows: Int) {
        if (deltaRows == 0) return
        val ordered = tasks
            .filter { it.startDate != null }
            .sortedBy { it.calendarOrder ?: Int.MAX_VALUE }
            .toMutableList()
        val index = ordered.indexOfFirst { it.id == task.id }
        if (index < 0) return
        val target = (index + deltaRows).coerceIn(0, ordered.lastIndex)
        if (target == index) return
        val moved = ordered.removeAt(index)
        ordered.add(target, moved)
        repository.reorderCalendar(ordered.map { it.id })
        reloadTasks()
    }

    fun saveTask(draft: TaskDraft) {
        if (editingTask != null) {
            repository.updateTask(editingTask, draft)
        } else {
            repository.createTask(draft)
        }
        reloadTasks()
        editorOpen = false
        editingTaskId = null
    }

    fun deleteTask(task: Task) {
        repository.deleteTask(task.id)
        reloadTasks()
        editorOpen = false
        editingTaskId = null
    }

    fun refreshNotes(projectId: String) {
        notes = repository.notes(projectId)
    }

    var importStatus by remember { mutableStateOf<String?>(null) }
    val importScope = rememberCoroutineScope()
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            importStatus = "Импортирую…"
            importScope.launch {
                val result = runCatching {
                    withContext(Dispatchers.IO) { repository.importZip(uri) }
                }
                withContext(Dispatchers.Main) {
                    result.onSuccess { count ->
                        reloadProjects()
                        reloadTasks()
                        notes = emptyList()
                        notesProjectId = null
                        importStatus = "Импортировано файлов: $count"
                    }.onFailure { error ->
                        importStatus = error.message ?: "Не удалось импортировать архив"
                    }
                }
            }
        }
    }

    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(
            density = density.density,
            fontScale = fontScale,
        )
    ) {
        TaskerTheme(darkTheme = darkTheme) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    if (openedProject == null && !focusCalendar) {
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp,
                        ) {
                            RootTab.entries.forEach { tab ->
                                if (tab == RootTab.SETTINGS) {
                                    NavigationBarItem(
                                        selected = false,
                                        onClick = {
                                            if (projects.isNotEmpty()) {
                                                editingTaskId = null
                                                editorOpen = true
                                            }
                                        },
                                        enabled = projects.isNotEmpty(),
                                        icon = {
                                            Icon(
                                                Icons.Outlined.Add,
                                                contentDescription = "Новая задача",
                                            )
                                        },
                                        label = { Text("Задача") },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.primary,
                                            selectedTextColor = MaterialTheme.colorScheme.primary,
                                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        ),
                                    )
                                }
                                val icon = when (tab) {
                                    RootTab.PROJECTS -> Icons.Outlined.Folder
                                    RootTab.CALENDAR -> Icons.Outlined.CalendarMonth
                                    RootTab.SETTINGS -> Icons.Outlined.Tune
                                }
                                NavigationBarItem(
                                    selected = currentTab == tab,
                                    onClick = {
                                        openedProjectId = null
                                        currentTab = tab
                                    },
                                    icon = { Icon(icon, contentDescription = tab.label) },
                                    label = { Text(tab.label) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    ),
                                )
                            }
                        }
                    }
                },
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    when {
                        loading -> Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }

                        openedProject != null -> ProjectBoardScreen(
                            project = openedProject,
                            tasks = tasks.filter { it.projectId == openedProject.id },
                            onBack = { openedProjectId = null },
                            onAddTask = {
                                editingTaskId = null
                                editorOpen = true
                            },
                            onOpenNotes = { notesProjectId = openedProject.id },
                            onRename = { renamingProjectId = openedProject.id },
                            onArchive = { archiveProject(openedProject) },
                            onTaskClick = {
                                editingTaskId = it.id
                                editorOpen = true
                            },
                            onToggleDone = ::toggleTask,
                            onMoveTaskStatus = ::moveTaskStatus,
                        )

                        currentTab == RootTab.PROJECTS -> ProjectsScreen(
                            projects = projects,
                            archivedProjects = archivedProjects,
                            tasks = tasks,
                            today = today,
                            onOpenProject = { openedProjectId = it.id },
                            onOpenSettings = { currentTab = RootTab.SETTINGS },
                            onNewProject = { addProjectOpen = true },
                            onOpenToday = {
                                currentTab = RootTab.CALENDAR
                                openedProjectId = null
                                calendarDayRequest++
                            },
                            onArchiveProject = ::archiveProject,
                            onRestoreProject = ::restoreProject,
                            onRenameProject = { renamingProjectId = it.id },
                            serverStatus = serverStatus,
                        )

                        currentTab == RootTab.CALENDAR -> CalendarScreen(
                            projects = projects,
                            tasks = tasks,
                            today = today,
                            openDayRequest = calendarDayRequest,
                            onTaskClick = {
                                editingTaskId = it.id
                                editorOpen = true
                            },
                            onToggleDone = ::toggleTask,
                            onMoveTask = ::moveTask,
                            onReorderTask = ::reorderTask,
                            onMoveTaskToDate = ::moveTaskToDate,
                        )

                        else -> SettingsScreen(
                            darkTheme = darkTheme,
                            fontScale = fontScale,
                            onDarkThemeChange = { darkTheme = it },
                            onFontScaleChange = {
                                fontScale = it.coerceIn(0.85f, 1.30f)
                            },
                            onImportZip = {
                                importLauncher.launch(
                                    arrayOf("application/zip", "application/octet-stream")
                                )
                            },
                            importStatus = importStatus,
                            repository = repository,
                            onCloudDataChanged = {
                                repository.refresh()
                                reloadProjects()
                                reloadTasks()
                                notes = emptyList()
                                notesProjectId = null
                            },
                        )
                    }
                }
            }

            if (editorOpen) {
                TaskEditorDialog(
                    task = editingTask,
                    projects = projects,
                    initialProjectId = openedProject?.id ?: projects.firstOrNull()?.id,
                    onDismiss = {
                        editorOpen = false
                        editingTaskId = null
                    },
                    onSave = ::saveTask,
                    onDelete = editingTask?.let { task -> { deleteTask(task) } },
                )
            }

            if (addProjectOpen) {
                NewProjectDialog(
                    onDismiss = { addProjectOpen = false },
                    onCreate = { name, color ->
                        repository.createProject(name, color)
                        reloadProjects()
                        addProjectOpen = false
                    },
                )
            }

            if (renamingProject != null) {
                ProjectEditorDialog(
                    title = "Переименовать проект",
                    confirmLabel = "Сохранить",
                    initialName = renamingProject.name,
                    initialColor = renamingProject.color,
                    onDismiss = { renamingProjectId = null },
                    onConfirm = { name, color ->
                        repository.updateProject(renamingProject, name, color)
                        reloadProjects()
                        renamingProjectId = null
                    },
                )
            }

            if (notesProject != null) {
                ProjectNotesSheet(
                    project = notesProject,
                    notes = notes,
                    filesDir = repository.filesDir,
                    onDismiss = { notesProjectId = null },
                    onCreate = { body: String, drafts: List<AttachmentDraft> ->
                        repository.createNote(notesProject.id, body, drafts)
                        refreshNotes(notesProject.id)
                    },
                    onUpdate = { note: Note, body: String ->
                        repository.updateNote(note, body)
                        refreshNotes(notesProject.id)
                    },
                    onDelete = { note: Note ->
                        repository.deleteNote(note)
                        refreshNotes(notesProject.id)
                    },
                    onDownloadAttachment = { attachment ->
                        sftpSync.downloadAttachment(attachment.storagePath)
                    },
                    onDownloadAttachments = { relatives, progress ->
                        sftpSync.downloadMany(relatives, progress)
                    },
                )
            }
        }
    }
}
