package com.negil.tasker.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.graphics.Color as AndroidColor
import android.net.Uri
import com.negil.tasker.ui.model.Attachment
import com.negil.tasker.ui.model.AttachmentDraft
import com.negil.tasker.ui.model.AttachmentStats
import com.negil.tasker.ui.model.Note
import com.negil.tasker.ui.model.Project
import com.negil.tasker.ui.model.Task
import com.negil.tasker.ui.model.TaskDraft
import com.negil.tasker.ui.model.TaskStatus
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.zip.ZipInputStream

class TaskerRepository(context: Context) {
    private val appContext = context.applicationContext
    private val database = TaskerDatabase(appContext)

    val filesDir: File
        get() = database.filesDir

    private val databaseFile: File
        get() = database.databaseFile

    fun projects(includeArchived: Boolean = false): List<Project> =
        database.readableDatabase.query(
            "projects",
            null,
            if (includeArchived) null else "archived = 0",
            null,
            null,
            null,
            "position, created_at",
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(cursor.toProject())
                }
            }
        }

    fun tasks(): List<Task> =
        database.readableDatabase.rawQuery(
            "SELECT t.* FROM tasks t " +
                "JOIN projects p ON p.id = t.project_id " +
                "WHERE p.archived = 0 " +
                "ORDER BY t.project_id, " +
                "CASE t.status WHEN 'urgent' THEN 0 WHEN 'later' THEN 1 ELSE 2 END, " +
                "t.position, t.created_at",
            null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(cursor.toTask())
                }
            }
        }

    fun setProjectArchived(projectId: String, archived: Boolean) {
        database.writableDatabase.update(
            "projects",
            ContentValues().apply {
                put("archived", if (archived) 1 else 0)
                put("updated_at", nowIso())
            },
            "id = ?",
            arrayOf(projectId),
        )
    }

    fun calendarTasks(start: LocalDate, end: LocalDate): List<Task> {
        val db = database.readableDatabase
        return db.rawQuery(
            "SELECT * FROM tasks WHERE scheduled_date IS NOT NULL " +
                "AND scheduled_date <= ? " +
                "AND COALESCE(scheduled_end_date, scheduled_date) >= ? " +
                "ORDER BY COALESCE(calendar_order, 0), scheduled_date, position",
            arrayOf(end.toString(), start.toString()),
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.toTask())
            }
        }
    }

    fun createProject(name: String, color: Color): Project {
        val titleValue = cleanTitle(name, "Название проекта", MAX_PROJECT_NAME)
        val db = database.writableDatabase
        val id = newId()
        val timestamp = nowIso()
        val position = scalar(
            db.rawQuery("SELECT COALESCE(MAX(position), -1) + 1 FROM projects", null)
        )
        db.insertOrThrow(
            "projects",
            null,
            ContentValues().apply {
                put("id", id)
                put("name", titleValue)
                put("color", colorToHex(color))
                put("position", position)
                put("created_at", timestamp)
                put("updated_at", timestamp)
            },
        )
        return Project(
            id = id,
            name = titleValue,
            color = color,
            position = position,
            createdAt = timestamp,
            updatedAt = timestamp,
        )
    }

    fun updateProject(project: Project, name: String, color: Color) {
        val titleValue = cleanTitle(name, "Название проекта", MAX_PROJECT_NAME)
        val timestamp = nowIso()
        database.writableDatabase.update(
            "projects",
            ContentValues().apply {
                put("name", titleValue)
                put("color", colorToHex(color))
                put("updated_at", timestamp)
            },
            "id = ?",
            arrayOf(project.id),
        )
    }

    fun attachmentStats(): AttachmentStats = database.readableDatabase.rawQuery(
        "SELECT COUNT(*), COALESCE(SUM(size), 0) FROM attachments",
        null,
    ).use { cursor ->
        if (cursor.moveToFirst()) {
            AttachmentStats(count = cursor.getInt(0), bytes = cursor.getLong(1))
        } else {
            AttachmentStats(0, 0)
        }
    }

    fun deleteProject(projectId: String) {
        val db = database.writableDatabase
        val paths = attachmentPathsForProject(db, projectId)
        db.delete("projects", "id = ?", arrayOf(projectId))
        paths.forEach { deleteAttachmentFile(it) }
    }

    fun createTask(draft: TaskDraft): Task {
        val titleValue = cleanTitle(draft.title, "Название задачи", MAX_TITLE)
        val descriptionValue = cleanDescription(draft.description)
        val db = database.writableDatabase
        require(projectExists(db, draft.projectId)) { "Проект не найден" }
        val id = newId()
        val timestamp = nowIso()
        val status = statusToDb(draft.status)
        val position = scalar(
            db.rawQuery(
                "SELECT COALESCE(MAX(position), -1) + 1 FROM tasks " +
                    "WHERE project_id = ? AND status = ?",
                arrayOf(draft.projectId, status),
            )
        )
        val start = draft.startDate
        val end = normalizedEnd(start, draft.endDate)
        val calendarOrder = if (start == null) null else nextCalendarOrder(db, end != null)
        db.insertOrThrow(
            "tasks",
            null,
            ContentValues().apply {
                put("id", id)
                put("project_id", draft.projectId)
                put("title", titleValue)
                put("description", descriptionValue)
                put("status", status)
                put("position", position)
                put("created_at", timestamp)
                put("updated_at", timestamp)
                put("done_at", if (draft.status == TaskStatus.DONE) timestamp else null)
                put("scheduled_date", start?.toString())
                put("scheduled_end_date", end?.toString())
                put("calendar_order", calendarOrder)
            },
        )
        return Task(
            id = id,
            projectId = draft.projectId,
            title = titleValue,
            status = draft.status,
            startDate = start,
            endDate = end,
            note = descriptionValue,
            position = position,
            createdAt = timestamp,
            updatedAt = timestamp,
            doneAt = if (draft.status == TaskStatus.DONE) timestamp else null,
            calendarOrder = calendarOrder,
        )
    }

    fun updateTask(task: Task, draft: TaskDraft) {
        val titleValue = cleanTitle(draft.title, "Название задачи", MAX_TITLE)
        val descriptionValue = cleanDescription(draft.description)
        val db = database.writableDatabase
        require(projectExists(db, draft.projectId)) { "Проект не найден" }
        val timestamp = nowIso()
        val start = draft.startDate
        val end = normalizedEnd(start, draft.endDate)
        var calendarOrder = task.calendarOrder
        if (start != null && calendarOrder == null) {
            calendarOrder = nextCalendarOrder(db, end != null)
        }
        val doneAt = when {
            draft.status == TaskStatus.DONE -> task.doneAt ?: timestamp
            else -> null
        }
        val statusDb = statusToDb(draft.status)
        val position = if (task.projectId != draft.projectId || task.status != draft.status) {
            nextPosition(db, draft.projectId, statusDb)
        } else {
            task.position
        }
        db.update(
            "tasks",
            ContentValues().apply {
                put("project_id", draft.projectId)
                put("title", titleValue)
                put("description", descriptionValue)
                put("status", statusDb)
                put("position", position)
                put("updated_at", timestamp)
                put("done_at", doneAt)
                put("scheduled_date", start?.toString())
                put("scheduled_end_date", end?.toString())
                put("calendar_order", calendarOrder)
            },
            "id = ?",
            arrayOf(task.id),
        )
    }

    fun moveTaskDates(task: Task, days: Int) {
        if (days == 0) return
        val start = task.startDate ?: return
        val end = task.endDate
        database.writableDatabase.update(
            "tasks",
            ContentValues().apply {
                put("scheduled_date", start.plusDays(days.toLong()).toString())
                put("scheduled_end_date", end?.plusDays(days.toLong())?.toString())
                put("updated_at", nowIso())
            },
            "id = ?",
            arrayOf(task.id),
        )
    }

    fun setTaskStatus(task: Task, status: TaskStatus) {
        if (task.status == status) return
        val db = database.writableDatabase
        val doneAt = if (status == TaskStatus.DONE) nowIso() else null
        val statusDb = statusToDb(status)
        val position = nextPosition(db, task.projectId, statusDb)
        db.update(
            "tasks",
            ContentValues().apply {
                put("status", statusDb)
                put("position", position)
                put("done_at", doneAt)
                put("updated_at", nowIso())
            },
            "id = ?",
            arrayOf(task.id),
        )
    }

    fun deleteTask(taskId: String) {
        database.writableDatabase.delete("tasks", "id = ?", arrayOf(taskId))
    }

    fun reorderCalendar(taskIds: List<String>) {
        val db = database.writableDatabase
        db.beginTransaction()
        try {
            taskIds.forEachIndexed { index, id ->
                db.update(
                    "tasks",
                    ContentValues().apply { put("calendar_order", index) },
                    "id = ?",
                    arrayOf(id),
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun notes(projectId: String): List<Note> {
        val db = database.readableDatabase
        val notes = mutableListOf<Note>()
        db.rawQuery(
            "SELECT * FROM messages WHERE project_id = ? ORDER BY created_at, rowid",
            arrayOf(projectId),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                notes += Note(
                    id = cursor.string("id"),
                    projectId = cursor.string("project_id"),
                    body = cursor.string("body"),
                    createdAt = cursor.string("created_at"),
                    updatedAt = cursor.string("updated_at"),
                )
            }
        }
        if (notes.isEmpty()) return notes
        val grouped = mutableMapOf<String, MutableList<Attachment>>()
        db.rawQuery(
            "SELECT * FROM attachments WHERE project_id = ? ORDER BY rowid",
            arrayOf(projectId),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val attachment = cursor.toAttachment()
                grouped.getOrPut(attachment.messageId) { mutableListOf() } += attachment
            }
        }
        return notes.map { it.copy(attachments = grouped[it.id].orEmpty()) }
    }

    fun createNote(projectId: String, body: String, drafts: List<AttachmentDraft>): Note {
        require(body.length <= 20_000) { "Текст заметки слишком длинный" }
        require(drafts.size <= 12) { "Можно прикрепить не больше 12 файлов" }
        require(body.isNotBlank() || drafts.isNotEmpty()) {
            "Добавьте текст или прикрепите файл"
        }

        val db = database.writableDatabase
        require(projectExists(db, projectId)) { "Проект не найден" }
        val noteId = newId()
        val timestamp = nowIso()
        val written = mutableListOf<File>()
        db.beginTransaction()
        try {
            db.insertOrThrow(
                "messages",
                null,
                ContentValues().apply {
                    put("id", noteId)
                    put("project_id", projectId)
                    put("body", body)
                    put("created_at", timestamp)
                    put("updated_at", timestamp)
                },
            )
            val attachments = drafts.map { draft ->
                val attachmentId = newId()
                val relative = "${attachmentId.take(2)}/$attachmentId.bin"
                val target = File(filesDir, relative)
                target.parentFile?.mkdirs()
                var copied = 0L
                val input = appContext.contentResolver.openInputStream(Uri.parse(draft.uri))
                    ?: error("Не удалось прочитать файл ${draft.filename}")
                input.use { stream ->
                    FileOutputStream(target).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = stream.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            copied += read
                        }
                    }
                }
                written += target
                db.insertOrThrow(
                    "attachments",
                    null,
                    ContentValues().apply {
                        put("id", attachmentId)
                        put("message_id", noteId)
                        put("project_id", projectId)
                        put("filename", draft.filename)
                        put("mime", draft.mime)
                        put("size", copied)
                        put("storage_path", relative)
                        put("created_at", timestamp)
                    },
                )
                Attachment(
                    id = attachmentId,
                    messageId = noteId,
                    projectId = projectId,
                    filename = draft.filename,
                    mime = draft.mime,
                    size = copied,
                    storagePath = relative,
                    createdAt = timestamp,
                )
            }
            db.setTransactionSuccessful()
            return Note(noteId, projectId, body, timestamp, timestamp, attachments)
        } catch (error: Throwable) {
            written.forEach { it.delete() }
            throw error
        } finally {
            db.endTransaction()
        }
    }

    fun updateNote(note: Note, body: String) {
        require(body.length <= 20_000) { "Текст заметки слишком длинный" }
        require(body.isNotBlank() || note.attachments.isNotEmpty()) {
            "Добавьте текст или прикрепите файл"
        }
        database.writableDatabase.update(
            "messages",
            ContentValues().apply {
                put("body", body)
                put("updated_at", nowIso())
            },
            "id = ?",
            arrayOf(note.id),
        )
    }

    fun deleteNote(note: Note) {
        val db = database.writableDatabase
        val paths = db.rawQuery(
            "SELECT storage_path FROM attachments WHERE message_id = ?",
            arrayOf(note.id),
        ).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }
        db.delete("messages", "id = ?", arrayOf(note.id))
        paths.forEach { deleteAttachmentFile(it) }
    }

    fun attachmentFile(attachment: Attachment): File? =
        safeAttachment(filesDir, attachment.storagePath)

    private fun migrateImportedDatabase(databaseFile: File, attachmentsDir: File) {
        val db = SQLiteDatabase.openDatabase(
            databaseFile.absolutePath,
            null,
            SQLiteDatabase.OPEN_READWRITE,
        )
        try {
            val version = db.rawQuery(
                "SELECT value FROM meta WHERE key = 'schema_version'",
                null,
            ).use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0).toIntOrNull() else null
            }
            if (version != null && version > TaskerDatabase.SCHEMA_VERSION) {
                throw IllegalArgumentException("Версия базы новее, чем поддерживает Tasker")
            }
            addColumnIfMissing(db, "projects", "archived", "INTEGER NOT NULL DEFAULT 0")
            if (version == TaskerDatabase.SCHEMA_VERSION) return

            addColumnIfMissing(db, "tasks", "scheduled_end_date", "TEXT")
            addColumnIfMissing(db, "tasks", "calendar_order", "INTEGER")
            migrateAttachments(db, attachmentsDir)

            val pending = db.rawQuery(
                "SELECT id FROM tasks WHERE scheduled_date IS NOT NULL " +
                    "AND calendar_order IS NULL " +
                    "ORDER BY CASE WHEN scheduled_end_date IS NOT NULL " +
                    "AND scheduled_end_date > scheduled_date THEN 0 ELSE 1 END, " +
                    "scheduled_date, CASE status WHEN 'urgent' THEN 0 " +
                    "WHEN 'later' THEN 1 ELSE 2 END, position, created_at",
                null,
            ).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) add(cursor.getString(0))
                }
            }
            pending.forEachIndexed { index, id ->
                db.execSQL(
                    "UPDATE tasks SET calendar_order = ? WHERE id = ?",
                    arrayOf(index, id),
                )
            }
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_tasks_scheduled ON tasks(scheduled_date)")
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_tasks_scheduled_end ON tasks(scheduled_end_date)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_tasks_calendar_order ON tasks(calendar_order)"
            )
            db.execSQL(
                "INSERT INTO meta(key, value) VALUES ('schema_version', '5') " +
                    "ON CONFLICT(key) DO UPDATE SET value = excluded.value"
            )
            db.execSQL("PRAGMA user_version = 5")
        } finally {
            db.close()
        }
    }

    private fun addColumnIfMissing(
        db: SQLiteDatabase,
        table: String,
        column: String,
        type: String,
    ) {
        val exists = db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
            val nameIndex = cursor.getColumnIndex("name")
            var found = false
            while (cursor.moveToNext()) {
                if (nameIndex >= 0 && cursor.getString(nameIndex) == column) {
                    found = true
                    break
                }
            }
            found
        }
        if (!exists) db.execSQL("ALTER TABLE $table ADD COLUMN $column $type")
    }

    private fun migrateAttachments(db: SQLiteDatabase, attachmentsDir: File) {
        val columns = db.rawQuery("PRAGMA table_info(attachments)", null).use { cursor ->
            buildSet {
                val nameIndex = cursor.getColumnIndex("name")
                while (cursor.moveToNext()) {
                    if (nameIndex >= 0) add(cursor.getString(nameIndex))
                }
            }
        }
        if ("data" !in columns && "storage_path" in columns) return

        val rows = db.rawQuery(
            "SELECT id, message_id, project_id, filename, mime, size, " +
                (if ("data" in columns) "data" else "NULL AS data") + ", " +
                (if ("storage_path" in columns) "storage_path" else "NULL AS storage_path") +
                ", created_at FROM attachments",
            null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        ImportedAttachment(
                            id = cursor.getString(0),
                            messageId = cursor.getString(1),
                            projectId = cursor.getString(2),
                            filename = cursor.getString(3),
                            mime = cursor.getString(4),
                            size = cursor.getLong(5),
                            data = cursor.getBlob(6),
                            storagePath = cursor.getString(7),
                            createdAt = cursor.getString(8),
                        )
                    )
                }
            }
        }

        db.execSQL("PRAGMA foreign_keys = OFF")
        db.beginTransaction()
        try {
            db.execSQL("DROP TABLE IF EXISTS attachments_v5")
            db.execSQL(
                "CREATE TABLE attachments_v5 (" +
                    "id TEXT PRIMARY KEY, " +
                    "message_id TEXT NOT NULL REFERENCES messages(id) ON DELETE CASCADE, " +
                    "project_id TEXT NOT NULL REFERENCES projects(id) ON DELETE CASCADE, " +
                    "filename TEXT NOT NULL, mime TEXT NOT NULL, size INTEGER NOT NULL, " +
                    "storage_path TEXT NOT NULL, created_at TEXT NOT NULL)"
            )
            rows.forEach { item ->
                var relative = item.storagePath.orEmpty()
                if (relative.isBlank()) {
                    relative = "${item.id.take(2)}/${item.id}.bin"
                    val target = safeAttachment(attachmentsDir, relative)
                        ?: throw IllegalStateException("Некорректный путь вложения")
                    target.parentFile?.mkdirs()
                    FileOutputStream(target).use { it.write(item.data ?: ByteArray(0)) }
                }
                db.execSQL(
                    "INSERT INTO attachments_v5" +
                        "(id, message_id, project_id, filename, mime, size, storage_path, created_at) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    arrayOf<Any?>(
                        item.id,
                        item.messageId,
                        item.projectId,
                        item.filename,
                        item.mime,
                        item.size,
                        relative,
                        item.createdAt,
                    ),
                )
            }
            db.execSQL("DROP TABLE attachments")
            db.execSQL("ALTER TABLE attachments_v5 RENAME TO attachments")
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_attachments_message ON attachments(message_id)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_attachments_project ON attachments(project_id)"
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            db.execSQL("PRAGMA foreign_keys = ON")
        }
    }

    private data class ImportedAttachment(
        val id: String,
        val messageId: String,
        val projectId: String,
        val filename: String,
        val mime: String,
        val size: Long,
        val data: ByteArray?,
        val storagePath: String?,
        val createdAt: String,
    )

    /**
     * Импортирует ZIP-архив ПК-версии: tasker.db + tasker_files/...
     * Текущая база сохраняется в files/backups перед заменой.
     */
    fun importZip(uri: Uri): Int {
        val tempRoot = File(appContext.cacheDir, "tasker-import-${System.currentTimeMillis()}")
        val tempDb = File(tempRoot, TaskerDatabase.DB_NAME)
        val tempFiles = File(tempRoot, TaskerDatabase.FILES_DIR)
        tempRoot.mkdirs()
        var totalBytes = 0L
        try {
            appContext.contentResolver.openInputStream(uri)?.use { stream ->
                ZipInputStream(stream.buffered()).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        val name = entry.name.replace('\\', '/').removePrefix("./")
                        if (entry.isDirectory) {
                            zip.closeEntry()
                            continue
                        }
                        if (name.contains("..") || name.startsWith("/")) {
                            throw IllegalArgumentException("Некорректный путь в архиве")
                        }
                        if (name == TaskerDatabase.DB_NAME) {
                            tempDb.parentFile?.mkdirs()
                            FileOutputStream(tempDb).use { output ->
                                totalBytes += zip.copyTo(output)
                            }
                        } else if (name.startsWith("${TaskerDatabase.FILES_DIR}/")) {
                            val relative = name.removePrefix("${TaskerDatabase.FILES_DIR}/")
                            if (relative.isBlank()) {
                                zip.closeEntry()
                                continue
                            }
                            val target = File(tempFiles, relative)
                            target.parentFile?.mkdirs()
                            FileOutputStream(target).use { output ->
                                totalBytes += zip.copyTo(output)
                            }
                        }
                        if (totalBytes > 512L * 1024 * 1024) {
                            throw IllegalArgumentException("Архив больше 512 МБ")
                        }
                        zip.closeEntry()
                    }
                }
            } ?: throw IllegalArgumentException("Не удалось открыть архив")

            if (!tempDb.isFile) {
                throw IllegalArgumentException("В архиве нет tasker.db")
            }
            return replaceFromSnapshot(tempDb, tempFiles)
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    /**
     * Заменяет базу и вложения готовым снимком (ZIP или облачная синхронизация).
     */
    fun replaceFromSnapshot(sourceDb: File, sourceFiles: File): Int {
        migrateImportedDatabase(sourceDb, sourceFiles)

        val check = SQLiteDatabase.openDatabase(
            sourceDb.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY,
        )
        try {
            val version = check.rawQuery(
                "SELECT value FROM meta WHERE key = 'schema_version'",
                null,
            ).use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
            if (version != TaskerDatabase.SCHEMA_VERSION.toString()) {
                throw IllegalArgumentException("Нужна база Tasker версии ${TaskerDatabase.SCHEMA_VERSION}")
            }
            check.rawQuery("SELECT COUNT(*) FROM tasks", null).use { it.moveToFirst() }
        } finally {
            check.close()
        }

        val stamp = nowIso().replace(':', '-')
        val backupDir = File(appContext.filesDir, "backups").apply { mkdirs() }
        val backupDb = uniqueFile(File(backupDir, "before-import-$stamp.db"))
        val oldFiles = File(appContext.filesDir, TaskerDatabase.FILES_DIR)
        val oldFilesBackup = uniqueFile(File(backupDir, "before-import-$stamp-files"))
        if (databaseFile.isFile) {
            databaseFile.copyTo(backupDb, overwrite = true)
        }
        if (oldFiles.exists() && !oldFiles.renameTo(oldFilesBackup)) {
            oldFiles.copyRecursively(oldFilesBackup, overwrite = true)
            oldFiles.deleteRecursively()
        }

        // Готовим новый файл рядом с базой: до последнего момента старая база
        // остаётся на месте, а при ошибке её можно восстановить из backup.
        databaseFile.parentFile?.mkdirs()
        val incoming = File(databaseFile.parentFile, "${databaseFile.name}.incoming")
        sourceDb.copyTo(incoming, overwrite = true)

        database.close()
        listOf("", "-wal", "-shm", "-journal").forEach { suffix ->
            File(databaseFile.path + suffix).delete()
        }
        try {
            Files.move(
                incoming.toPath(),
                databaseFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
            if (sourceFiles.exists()) {
                sourceFiles.copyRecursively(filesDir, overwrite = true)
            }
            filesDir.mkdirs()
        } catch (error: Exception) {
            incoming.delete()
            if (backupDb.isFile) {
                backupDb.copyTo(databaseFile, overwrite = true)
            }
            if (oldFilesBackup.exists()) {
                filesDir.deleteRecursively()
                oldFilesBackup.renameTo(filesDir)
            }
            throw error
        }
        return sourceFiles.walkTopDown().count { it.isFile }
    }


    data class SnapshotAttachment(
        val storagePath: String,
        val filename: String,
        val projectName: String,
        val createdAt: String,
        val size: Long,
    )

    data class Snapshot(
        val root: File,
        val database: File,
        val files: Map<String, File>,
        val missingFiles: Set<String> = emptySet(),
        val attachments: List<SnapshotAttachment> = emptyList(),
    ) {
        fun cleanup() {
            root.deleteRecursively()
        }
    }

    /**
     * Консистентный снимок для облачной синхронизации: база + вложения.
     */
    fun createSnapshot(): Snapshot {
        val root = File(appContext.cacheDir, "tasker-sync-${System.currentTimeMillis()}")
        root.mkdirs()
        val dbCopy = File(root, TaskerDatabase.DB_NAME)
        val writable = database.writableDatabase
        try {
            writable.execSQL("VACUUM INTO ?", arrayOf(dbCopy.absolutePath))
        } catch (_: Exception) {
            writable.rawQuery("PRAGMA wal_checkpoint(FULL)", null).use { it.moveToFirst() }
            databaseFile.copyTo(dbCopy, overwrite = true)
        }
        val attachments = mutableListOf<SnapshotAttachment>()
        database.readableDatabase.rawQuery(
            "SELECT a.storage_path, a.filename, a.created_at, a.size, " +
                "COALESCE(p.name, 'Без проекта') " +
                "FROM attachments a LEFT JOIN projects p ON p.id = a.project_id " +
                "ORDER BY a.id",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                attachments += SnapshotAttachment(
                    storagePath = cursor.getString(0),
                    filename = cursor.getString(1),
                    createdAt = cursor.getString(2),
                    size = cursor.getLong(3),
                    projectName = cursor.getString(4),
                )
            }
        }
        val files = linkedMapOf<String, File>()
        val missing = linkedSetOf<String>()
        val filesRoot = File(root, TaskerDatabase.FILES_DIR)
        database.readableDatabase.rawQuery(
            "SELECT storage_path FROM attachments ORDER BY id",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val relative = cursor.getString(0)
                val source = safeAttachment(filesDir, relative)
                    ?: throw IllegalStateException("Некорректный путь вложения: $relative")
                if (!source.isFile) {
                    // Ленивый режим: байты остались только в облаке. Отправка
                    // должна сохранить такую запись, а не падать на снимке.
                    missing += relative
                    continue
                }
                val target = safeAttachment(filesRoot, relative)
                    ?: throw IllegalStateException("Некорректный путь вложения: $relative")
                target.parentFile?.mkdirs()
                source.copyTo(target, overwrite = true)
                files[relative] = target
            }
        }
        return Snapshot(root, dbCopy, files, missing, attachments)
    }

    /**
     * Отпечаток содержимого, не зависящий от времени открытия базы и
     * WAL-чекпоинтов. Используется для статуса «есть неотправленные изменения».
     */
    fun localDataFingerprint(): String =
        database.readableDatabase.rawQuery(
            """
            SELECT
              (SELECT COUNT(*) || ':' || COALESCE(MAX(updated_at), '') ||
                      ':' || COALESCE(SUM(position), 0) FROM projects),
              (SELECT COUNT(*) || ':' || COALESCE(MAX(updated_at), '') ||
                      ':' || COALESCE(SUM(position), 0) FROM tasks),
              (SELECT COUNT(*) || ':' || COALESCE(MAX(updated_at), '') FROM messages),
              (SELECT COUNT(*) || ':' || COALESCE(MAX(created_at), '') FROM attachments),
              (SELECT COALESCE(SUM(calendar_order), 0) || ':' ||
                      COALESCE(MIN(calendar_order), 0) ||
                      ':' || COALESCE(MAX(calendar_order), 0) FROM tasks)
            """.trimIndent(),
            null,
        ).use { cursor ->
            if (!cursor.moveToFirst()) return@use ""
            buildString {
                for (index in 0 until cursor.columnCount) {
                    if (index > 0) append('|')
                    append(cursor.getString(index))
                }
            }
        }

    /**
     * Самое позднее изменение локальных данных: база, WAL/SHM и вложения.
     * Папка backups исключается — она создаётся самим импортом/синхронизацией.
     */
    fun latestLocalChangeAt(): Long {
        val db = databaseFile
        val candidates = listOf(
            db,
            File("${db.path}-wal"),
            File("${db.path}-shm"),
        )
        var latest = candidates.filter { it.exists() }.maxOfOrNull { it.lastModified() } ?: 0L
        val backupRoot = File(filesDir, "backups").canonicalPath
        filesDir.walkTopDown()
            .onEnter { it.canonicalPath != backupRoot }
            .filter { it.isFile }
            .forEach { latest = maxOf(latest, it.lastModified()) }
        return latest
    }

    fun close() = database.close()

    /** Закрыть соединение, чтобы после замены базы данные читались заново. */
    fun refresh() = database.close()

    private fun nextCalendarOrder(db: SQLiteDatabase, multiDay: Boolean): Int =
        if (multiDay) {
            scalar(
                db.rawQuery(
                    "SELECT COALESCE(MIN(calendar_order), 0) - 1 FROM tasks " +
                        "WHERE scheduled_date IS NOT NULL",
                    null,
                )
            )
        } else {
            scalar(
                db.rawQuery(
                    "SELECT COALESCE(MAX(calendar_order), -1) + 1 FROM tasks " +
                        "WHERE scheduled_date IS NOT NULL",
                    null,
                )
            )
        }

    private fun scalar(cursor: Cursor): Int = cursor.use {
        if (it.moveToFirst()) it.getInt(0) else 0
    }

    private fun normalizedEnd(start: LocalDate?, end: LocalDate?): LocalDate? {
        if (start == null || end == null || !end.isAfter(start)) return null
        return end
    }

    private fun attachmentPathsForProject(db: SQLiteDatabase, projectId: String): List<String> =
        db.rawQuery(
            "SELECT storage_path FROM attachments WHERE project_id = ?",
            arrayOf(projectId),
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.getString(0))
            }
        }

    private fun deleteAttachmentFile(relative: String) {
        safeAttachment(filesDir, relative)?.let { runCatching { it.delete() } }
    }

    private fun uniqueFile(base: File): File {
        if (!base.exists()) return base
        var index = 1
        while (true) {
            val candidate = File(
                base.parentFile,
                "${base.nameWithoutExtension}-$index.${base.extension}",
            )
            if (!candidate.exists()) return candidate
            index++
        }
    }

    private fun Cursor.toProject(): Project = Project(
        id = string("id"),
        name = string("name"),
        color = parseColor(string("color")),
        archived = int("archived") != 0,
        position = int("position"),
        createdAt = string("created_at"),
        updatedAt = string("updated_at"),
    )

    private fun Cursor.toTask(): Task = Task(
        id = string("id"),
        projectId = string("project_id"),
        title = string("title"),
        status = statusFromDb(string("status")),
        startDate = optionalDate("scheduled_date"),
        endDate = optionalDate("scheduled_end_date"),
        note = string("description"),
        position = int("position"),
        createdAt = string("created_at"),
        updatedAt = string("updated_at"),
        doneAt = optionalString("done_at"),
        calendarOrder = optionalInt("calendar_order"),
    )

    private fun Cursor.toAttachment(): Attachment = Attachment(
        id = string("id"),
        messageId = string("message_id"),
        projectId = string("project_id"),
        filename = string("filename"),
        mime = string("mime"),
        size = getLong(getColumnIndexOrThrow("size")),
        storagePath = string("storage_path"),
        createdAt = string("created_at"),
    )

    private fun Cursor.string(column: String): String =
        getString(getColumnIndexOrThrow(column))

    private fun Cursor.optionalString(column: String): String? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getString(index)
    }

    private fun Cursor.int(column: String): Int =
        getInt(getColumnIndexOrThrow(column))

    private fun Cursor.optionalInt(column: String): Int? {
        val index = getColumnIndexOrThrow(column)
        return if (isNull(index)) null else getInt(index)
    }

    private fun Cursor.optionalDate(column: String): LocalDate? =
        optionalString(column)?.takeIf { it.isNotBlank() }?.let { LocalDate.parse(it) }

    companion object {
        const val MAX_PROJECT_NAME = 120
        const val MAX_TITLE = 300
        const val MAX_DESCRIPTION = 20_000

        fun safeAttachment(root: File, relative: String): File? {
            if (relative.isBlank()) return null
            val canonicalRoot = root.canonicalFile
            val target = File(canonicalRoot, relative).canonicalFile
            return target.takeIf {
                it.path == canonicalRoot.path ||
                    it.path.startsWith(canonicalRoot.path + File.separator)
            }
        }

        private fun cleanTitle(value: String, field: String, max: Int): String {
            val clean = value.trim()
            require(clean.isNotEmpty()) { "$field не может быть пустым" }
            require(clean.length <= max) { "$field: не больше $max символов" }
            return clean
        }

        private fun cleanDescription(value: String): String {
            require(value.length <= MAX_DESCRIPTION) {
                "Описание: не больше $MAX_DESCRIPTION символов"
            }
            return value
        }

        private fun projectExists(db: SQLiteDatabase, projectId: String): Boolean =
            db.rawQuery("SELECT 1 FROM projects WHERE id = ? LIMIT 1", arrayOf(projectId)).use {
                it.moveToFirst()
            }

        private fun nextPosition(db: SQLiteDatabase, projectId: String, status: String): Int =
            db.rawQuery(
                "SELECT COALESCE(MAX(position), -1) + 1 FROM tasks WHERE project_id = ? AND status = ?",
                arrayOf(projectId, status),
            ).use { if (it.moveToFirst()) it.getInt(0) else 0 }

        private val timestampFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
                .withZone(ZoneOffset.UTC)

        fun nowIso(): String = timestampFormatter.format(Instant.now())

        fun newId(): String = UUID.randomUUID().toString().replace("-", "")

        fun parseColor(value: String): Color = runCatching {
            Color(AndroidColor.parseColor(value))
        }.getOrDefault(Color(0xFF5B5BD6))

        fun colorToHex(color: Color): String =
            String.format("#%06X", color.toArgb() and 0xFFFFFF)

        private fun statusToDb(status: TaskStatus): String = when (status) {
            TaskStatus.URGENT -> "urgent"
            TaskStatus.LATER -> "later"
            TaskStatus.DONE -> "done"
        }

        private fun statusFromDb(value: String): TaskStatus = when (value) {
            "done" -> TaskStatus.DONE
            "later" -> TaskStatus.LATER
            else -> TaskStatus.URGENT
        }
    }
}
