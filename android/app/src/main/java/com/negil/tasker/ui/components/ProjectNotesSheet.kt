package com.negil.tasker.ui.components

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.InsertPhoto
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.negil.tasker.data.BatchDownloadResult
import com.negil.tasker.data.TaskerRepository
import com.negil.tasker.ui.model.Attachment
import com.negil.tasker.ui.model.AttachmentDraft
import com.negil.tasker.ui.model.Note
import com.negil.tasker.ui.model.Project
import java.io.File
import kotlinx.coroutines.launch

@Composable
fun ProjectNotesSheet(
    project: Project,
    notes: List<Note>,
    filesDir: File,
    onDismiss: () -> Unit,
    onCreate: (String, List<AttachmentDraft>) -> Unit,
    onUpdate: (Note, String) -> Unit,
    onDelete: (Note) -> Unit,
    onDownloadAttachment: suspend (Attachment) -> File,
    onDownloadAttachments: suspend (List<String>, (Int, Int) -> Unit) -> BatchDownloadResult,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val openWithStore = remember(context) { OpenWithStore(context) }
    val listState = rememberLazyListState()
    var body by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<List<AttachmentDraft>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var editingNote by remember { mutableStateOf<Note?>(null) }
    var deletingNote by remember { mutableStateOf<Note?>(null) }
    var downloadingId by remember { mutableStateOf<String?>(null) }
    var downloadedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var bulkDownloading by remember { mutableStateOf(false) }
    var bulkTotal by remember { mutableIntStateOf(0) }
    var bulkDone by remember { mutableIntStateOf(0) }
    var notice by remember { mutableStateOf<String?>(null) }
    var chooserAttachment by remember { mutableStateOf<Attachment?>(null) }

    fun addUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val drafts = mutableListOf<AttachmentDraft>()
        for (uri in uris) {
            val draft = runCatching { readAttachment(context.contentResolver, uri) }.getOrNull()
            if (draft == null) {
                error = "Не удалось прочитать файл"
                continue
            }
            drafts += draft
        }
        val combined = pending + drafts
        if (combined.size > 12) {
            error = "Можно прикрепить не больше 12 файлов"
        } else {
            pending = combined
            error = null
        }
    }

    val filesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> addUris(uris) }
    val photosLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(12)
    ) { uris -> addUris(uris) }

    LaunchedEffect(notes.size) {
        if (notes.isNotEmpty()) listState.animateScrollToItem(notes.lastIndex)
    }

    fun openExisting(attachment: Attachment, file: File) {
        val intent = openIntent(context, file, attachment.mime, attachment.filename)
        val remembered = openWithStore.remembered(attachment)
        if (remembered != null && launchOpenWith(context, intent, remembered)) return
        if (remembered != null) openWithStore.forget(attachment)
        chooserAttachment = attachment
    }

    fun requestOpen(attachment: Attachment) {
        val local = TaskerRepository.safeAttachment(filesDir, attachment.storagePath)
        if (local?.isFile == true) {
            openExisting(attachment, local)
            return
        }
        if (downloadingId != null) return
        scope.launch {
            downloadingId = attachment.id
            error = null
            runCatching { onDownloadAttachment(attachment) }
                .onSuccess { file ->
                    downloadedIds = downloadedIds + attachment.id
                    openExisting(attachment, file)
                }
                .onFailure {
                    error = "Не удалось скачать «${attachment.filename}»: " +
                        (it.message ?: "ошибка")
                }
            downloadingId = null
        }
    }

    fun changeApp(attachment: Attachment) {
        val local = TaskerRepository.safeAttachment(filesDir, attachment.storagePath)
        if (local?.isFile == true) {
            chooserAttachment = attachment
        } else {
            requestOpen(attachment)
        }
    }

    fun downloadAll() {
        if (bulkDownloading) return
        val targets = notes.flatMap { it.attachments }
            .filter { it.id !in downloadedIds }
            .filter { TaskerRepository.safeAttachment(filesDir, it.storagePath)?.isFile != true }
        if (targets.isEmpty()) {
            notice = "Все вложения уже скачаны"
            return
        }
        scope.launch {
            bulkDownloading = true
            bulkDone = 0
            bulkTotal = targets.size
            error = null
            notice = null
            runCatching {
                onDownloadAttachments(targets.map { it.storagePath }) { done, _ ->
                    bulkDone = done
                }
            }.onSuccess { result ->
                downloadedIds = downloadedIds +
                    targets.filter { it.storagePath in result.downloaded }.map { it.id }
                if (result.failed.isNotEmpty()) {
                    error = "Не удалось скачать ${result.failed.size} из ${targets.size} вложений"
                } else {
                    notice = "Скачано вложений: ${result.downloaded.size}"
                }
            }.onFailure {
                error = "Не удалось скачать вложения: ${it.message ?: "ошибка"}"
            }
            bulkDownloading = false
        }
    }

    val missingCount = notes.sumOf { note ->
        note.attachments.count { attachment ->
            attachment.id !in downloadedIds &&
                TaskerRepository.safeAttachment(filesDir, attachment.storagePath)?.isFile != true
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding()
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Заметки проекта", style = MaterialTheme.typography.titleLarge)
                    Text(
                        project.name,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = ::downloadAll,
                    enabled = !bulkDownloading && missingCount > 0,
                ) {
                    Icon(
                        Icons.Outlined.Download,
                        contentDescription = "Скачать все вложения",
                        tint = if (missingCount > 0) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outline
                        },
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = "Закрыть")
                }
            }
            if (bulkDownloading) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                ) {
                    LinearProgressIndicator(
                        progress = {
                            if (bulkTotal > 0) bulkDone.toFloat() / bulkTotal else 0f
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "Скачивание $bulkDone из $bulkTotal…",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (notes.isEmpty()) {
                Spacer(Modifier.weight(1f))
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    state = listState,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 4.dp,
                        bottom = 12.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(notes, key = { it.id }) { note ->
                        NoteCard(
                            note = note,
                            filesDir = filesDir,
                            downloadedIds = downloadedIds,
                            downloadingId = downloadingId,
                            onOpenAttachment = ::requestOpen,
                            onChangeApp = ::changeApp,
                            onEdit = { editingNote = note },
                            onDelete = { deletingNote = note },
                        )
                    }
                }
            }

            if (error != null) {
                Text(
                    error.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            notice?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            if (pending.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    pending.forEachIndexed { index, draft ->
                        Surface(
                            shape = RoundedCornerShape(9.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 9.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    draft.filename,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 150.dp),
                                )
                                IconButton(
                                    onClick = { pending = pending.filterIndexed { i, _ -> i != index } },
                                    modifier = Modifier.size(24.dp),
                                ) {
                                    Icon(
                                        Icons.Outlined.Close,
                                        contentDescription = "Убрать файл",
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = {
                            photosLauncher.launch(
                                PickVisualMediaRequest(
                                    ActivityResultContracts.PickVisualMedia.ImageAndVideo,
                                )
                            )
                        },
                        modifier = Modifier.size(42.dp),
                    ) {
                        Icon(
                            Icons.Outlined.InsertPhoto,
                            contentDescription = "Добавить фото или видео",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = { filesLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier.size(42.dp),
                    ) {
                        Icon(
                            Icons.Outlined.AttachFile,
                            contentDescription = "Добавить файл",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                OutlinedTextField(
                    value = body,
                    onValueChange = { if (it.length <= 20_000) body = it },
                    modifier = Modifier.weight(1f),
                    label = { Text("Заметка") },
                    minLines = 3,
                    maxLines = 8,
                    shape = MaterialTheme.shapes.small,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (body.isNotBlank() || pending.isNotEmpty()) {
                                onCreate(body.trim(), pending)
                                body = ""
                                pending = emptyList()
                                error = null
                            }
                        }
                    ),
                )
                Spacer(Modifier.width(4.dp))
                IconButton(
                    onClick = {
                        if (body.isNotBlank() || pending.isNotEmpty()) {
                            onCreate(body.trim(), pending)
                            body = ""
                            pending = emptyList()
                            error = null
                        }
                    },
                    enabled = body.isNotBlank() || pending.isNotEmpty(),
                    modifier = Modifier.size(46.dp),
                ) {
                    Icon(
                        Icons.AutoMirrored.Outlined.Send,
                        contentDescription = "Сохранить заметку",
                        tint = if (body.isNotBlank() || pending.isNotEmpty()) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outline
                        },
                    )
                }
            }
        }
    }

    if (editingNote != null) {
        val note = editingNote!!
        var text by remember(note.id) { mutableStateOf(note.body) }
        AlertDialog(
            onDismissRequest = { editingNote = null },
            title = { Text("Редактировать заметку") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 4,
                    maxLines = 8,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onUpdate(note, text)
                        editingNote = null
                    },
                    enabled = text.isNotBlank() || note.attachments.isNotEmpty(),
                ) { Text("Сохранить") }
            },
            dismissButton = {
                TextButton(onClick = { editingNote = null }) { Text("Отмена") }
            },
        )
    }

    if (deletingNote != null) {
        val note = deletingNote!!
        AlertDialog(
            onDismissRequest = { deletingNote = null },
            title = { Text("Удалить заметку?") },
            text = { Text("Заметка и все прикреплённые файлы будут удалены.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDelete(note)
                        deletingNote = null
                    }
                ) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deletingNote = null }) { Text("Отмена") }
            },
        )
    }

    val chooser = chooserAttachment
    val chooserFile = chooser?.let { attachment ->
        TaskerRepository.safeAttachment(filesDir, attachment.storagePath)
            ?.takeIf { it.isFile }
    }
    val chooserIntent = remember(chooser?.id, chooserFile?.path) {
        if (chooser != null && chooserFile != null) {
            openIntent(context, chooserFile, chooser.mime, chooser.filename)
        } else {
            null
        }
    }
    if (chooser != null && chooserFile != null && chooserIntent != null) {
        OpenWithDialog(
            filename = chooser.filename,
            intent = chooserIntent,
            onDismiss = { chooserAttachment = null },
            onChoose = { component ->
                openWithStore.remember(chooser, component)
                if (!launchOpenWith(context, chooserIntent, component)) {
                    error = "Не удалось открыть «${chooser.filename}»"
                    openWithStore.forget(chooser)
                }
                chooserAttachment = null
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NoteCard(
    note: Note,
    filesDir: File,
    downloadedIds: Set<String>,
    downloadingId: String?,
    onOpenAttachment: (Attachment) -> Unit,
    onChangeApp: (Attachment) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val media = note.attachments.filter { it.isImage || it.isVideo }
    val files = note.attachments.filterNot { it.isImage || it.isVideo }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Column(modifier = Modifier.padding(13.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    note.timeLabel(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        Icons.Outlined.Edit,
                        contentDescription = "Редактировать",
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = "Удалить",
                        modifier = Modifier.size(17.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (note.body.isNotBlank()) {
                Text(
                    note.body,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 3.dp, bottom = if (note.attachments.isEmpty()) 0.dp else 10.dp),
                )
            }
            if (media.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 3.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    media.chunked(3).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            rowItems.forEach { item ->
                                val file = TaskerRepository.safeAttachment(filesDir, item.storagePath)
                                val available = item.id in downloadedIds || file?.isFile == true
                                if (available && file != null) {
                                    MediaTile(
                                        attachment = item,
                                        file = file,
                                        onClick = { onOpenAttachment(item) },
                                        onLongClick = { onChangeApp(item) },
                                        modifier = Modifier.weight(1f),
                                    )
                                } else {
                                    MissingAttachment(
                                        downloading = downloadingId == item.id,
                                        onClick = { onOpenAttachment(item) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .aspectRatio(1f),
                                    )
                                }
                            }
                            repeat(3 - rowItems.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            files.forEach { file ->
                val local = TaskerRepository.safeAttachment(filesDir, file.storagePath)
                val available = file.id in downloadedIds || local?.isFile == true
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 7.dp)
                        .clickable { onOpenAttachment(file) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            text = file.extension().take(4).ifBlank { "FILE" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            file.filename,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (available) formatSize(file.size) else "Скачать · ${formatSize(file.size)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    when {
                        downloadingId == file.id -> CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                        !available -> Icon(
                            Icons.Outlined.Download,
                            contentDescription = "Скачать",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        else -> IconButton(
                            onClick = { onChangeApp(file) },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                Icons.Outlined.MoreVert,
                                contentDescription = "Открыть с помощью…",
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaTile(
    attachment: Attachment,
    file: File,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (attachment.isImage) {
        AsyncImage(
            model = file,
            contentDescription = attachment.filename,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .aspectRatio(1f)
                .clip(RoundedCornerShape(9.dp))
                .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        )
    } else {
        Box(
            modifier = modifier
                .aspectRatio(1f)
                .clip(RoundedCornerShape(9.dp))
                .background(Color(0xFF1B1B1B))
                .combinedClickable(onClick = onClick, onLongClick = onLongClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Outlined.PlayArrow,
                contentDescription = attachment.filename,
                tint = Color.White,
                modifier = Modifier.size(40.dp),
            )
        }
    }
}

@Composable
private fun MissingAttachment(
    downloading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.clip(RoundedCornerShape(9.dp)).clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(9.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (downloading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(
                    Icons.Outlined.Download,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(Modifier.size(4.dp))
            Text(
                if (downloading) "Загрузка…" else "Скачать",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun readAttachment(resolver: ContentResolver, uri: Uri): AttachmentDraft {
    var name = "file"
    var size = 0L
    resolver.query(
        uri,
        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
        null,
        null,
        null,
    )?.use { cursor ->
        if (cursor.moveToFirst()) {
            name = cursor.getString(0) ?: name
            size = if (cursor.getColumnIndex(OpenableColumns.SIZE) >= 0 && !cursor.isNull(1)) {
                cursor.getLong(1)
            } else {
                0L
            }
        }
    }
    val mime = resolver.getType(uri) ?: "application/octet-stream"
    return AttachmentDraft(name, mime, size, uri.toString())
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> String.format(java.util.Locale.getDefault(), "%.1f МБ", bytes / 1024.0 / 1024.0)
    bytes >= 1024 -> String.format(java.util.Locale.getDefault(), "%.0f КБ", bytes / 1024.0)
    else -> "$bytes Б"
}
