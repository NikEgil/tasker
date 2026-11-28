package com.negil.tasker.data

import java.io.File

class CloudException(message: String, val statusCode: Int? = null) : Exception(message)

data class CloudManifest(
    val version: Int,
    val device: String,
    val updatedAt: String?,
    val sha256: String?,
    val size: Long,
    val schema: Int,
    val attachments: Int,
    val attachmentsSize: Long = 0,
    val provider: String,
    val files: List<CloudFileEntry> = emptyList(),
)

data class CloudFileEntry(
    val storagePath: String,
    val remotePath: String,
    val size: Long,
)

data class CloudReceiveResult(
    val downloaded: Int,
    val total: Int,
    val lazy: Boolean,
)

data class SyncProgressInfo(
    val stage: String,
    val done: Int = 0,
    val total: Int = 0,
    val bytesDone: Long = 0L,
    val bytesTotal: Long = 0L,
)

internal fun CloudManifest.validated(): CloudManifest {
    if (version <= 0) {
        throw CloudException("Повреждён манифест синхронизации: нет номера версии")
    }
    if (schema > TaskerDatabase.SCHEMA_VERSION) {
        throw CloudException(
            "База на сервере новее приложения (схема $schema, поддерживается " +
                "${TaskerDatabase.SCHEMA_VERSION}). Обновите Tasker.",
        )
    }
    val checksum = sha256
    if (checksum != null && !checksum.matches(Regex("[0-9a-fA-F]{64}"))) {
        throw CloudException("Повреждён манифест синхронизации: неверная контрольная сумма")
    }
    if (size < 0 || attachments < 0 || attachmentsSize < 0) {
        throw CloudException("Повреждён манифест синхронизации: отрицательный размер")
    }
    if (files.isNotEmpty()) {
        val storage = files.map { it.storagePath }
        val remote = files.map { it.remotePath }
        if (storage.toSet().size != storage.size || remote.toSet().size != remote.size) {
            throw CloudException("Повреждён манифест синхронизации: повторяющиеся файлы")
        }
        if (files.any {
                it.storagePath.isBlank() || it.remotePath.isBlank() ||
                    it.storagePath.contains("..") || it.remotePath.contains("..") ||
                    it.size < 0
            }
        ) {
            throw CloudException("Повреждён манифест синхронизации: неверный путь файла")
        }
    }
    return this
}

internal data class PlannedFile(
    val attachment: TaskerRepository.SnapshotAttachment,
    val local: File?,
    val remotePath: String,
)

internal fun planFiles(
    previous: CloudManifest?,
    snapshot: TaskerRepository.Snapshot,
): List<PlannedFile> {
    val known = previous?.files.orEmpty().associateBy { it.storagePath }
    val used = mutableSetOf<String>()
    return snapshot.attachments.map { attachment ->
        val local = snapshot.files[attachment.storagePath]
        val previousPath = known[attachment.storagePath]?.remotePath
        val desired = when {
            local == null && previousPath != null -> previousPath
            local == null -> File(attachment.storagePath).name
            previousPath != null && previousPath.contains('/') -> previousPath
            else -> displayPath(attachment)
        }
        val remote = uniqueRemotePath(desired, used)
        PlannedFile(attachment, local, remote)
    }
}

private fun uniqueRemotePath(desired: String, used: MutableSet<String>): String {
    if (used.add(desired)) return desired
    val folder = desired.substringBeforeLast('/', "")
    val name = desired.substringAfterLast('/')
    val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
    val base = name.substring(0, dot)
    val extension = name.substring(dot)
    var index = 2
    while (true) {
        val candidate = if (folder.isBlank()) {
            "${base}_$index$extension"
        } else {
            "$folder/${base}_$index$extension"
        }
        if (used.add(candidate)) return candidate
        index++
    }
}

private fun displayPath(attachment: TaskerRepository.SnapshotAttachment): String {
    val project = sanitizeSegment(attachment.projectName, "Без проекта")
    val original = sanitizeSegment(attachment.filename, "file")
    val dot = original.lastIndexOf('.').takeIf { it > 0 } ?: original.length
    val base = original.substring(0, dot).ifBlank { "file" }.take(70)
    val extension = original.substring(dot).take(16)
    val date = attachment.createdAt.take(10)
        .replace(Regex("[^0-9-]"), "")
        .ifBlank { "unknown" }
    return "$project/${base}_${date}$extension"
}

private fun sanitizeSegment(value: String, fallback: String): String {
    val cleaned = value
        .replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_")
        .trim()
        .trim('.')
        .take(80)
    return cleaned.ifBlank { fallback }
}
