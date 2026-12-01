package com.negil.tasker.ui.model

import androidx.compose.ui.graphics.Color
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

enum class TaskStatus(val label: String) {
    URGENT("Срочно"),
    LATER("Потом"),
    DONE("Сделано"),
}

data class Project(
    val id: String,
    val name: String,
    val color: Color,
    val archived: Boolean = false,
    val note: String = "",
    val position: Int = 0,
    val createdAt: String = "",
    val updatedAt: String = "",
)

data class Attachment(
    val id: String,
    val messageId: String,
    val projectId: String,
    val filename: String,
    val mime: String,
    val size: Long,
    val storagePath: String,
    val createdAt: String,
) {
    val isImage: Boolean
        get() = mime.startsWith("image/")

    val isVideo: Boolean
        get() = mime.startsWith("video/")

    fun extension(): String =
        filename.substringAfterLast('.', "").uppercase(Locale.forLanguageTag("ru"))
}

data class Note(
    val id: String,
    val projectId: String,
    val body: String,
    val createdAt: String,
    val updatedAt: String,
    val attachments: List<Attachment> = emptyList(),
) {
    fun timeLabel(): String = runCatching {
        Instant.parse(createdAt)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.forLanguageTag("ru")))
    }.getOrDefault("")
}

data class AttachmentDraft(
    val filename: String,
    val mime: String,
    val size: Long,
    val uri: String,
)

data class TaskDraft(
    val title: String,
    val description: String,
    val projectId: String,
    val status: TaskStatus,
    val startDate: LocalDate?,
    val endDate: LocalDate?,
)

data class Task(
    val id: String,
    val projectId: String,
    val title: String,
    val status: TaskStatus,
    val startDate: LocalDate? = null,
    val endDate: LocalDate? = null,
    val note: String = "",
    val position: Int = 0,
    val createdAt: String = "",
    val updatedAt: String = "",
    val doneAt: String? = null,
    val calendarOrder: Int? = null,
) {
    val isDone: Boolean
        get() = status == TaskStatus.DONE

    fun dateLabel(): String {
        val start = startDate ?: return "Без даты"
        val end = endDate
        return if (end != null && end.isAfter(start)) {
            "${start.format(SHORT_DATE)} — ${end.format(SHORT_DATE)}"
        } else {
            start.format(FULL_DATE)
        }
    }

    fun durationDays(): Int {
        val start = startDate ?: return 0
        return (ChronoUnit.DAYS.between(start, endDate ?: start) + 1).toInt()
    }

    fun covers(date: LocalDate): Boolean {
        val start = startDate ?: return false
        val end = endDate ?: start
        return !date.isBefore(start) && !date.isAfter(end)
    }

    companion object {
        val SHORT_DATE: DateTimeFormatter =
            DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("ru"))
        val FULL_DATE: DateTimeFormatter =
            DateTimeFormatter.ofPattern("d MMMM", Locale.forLanguageTag("ru"))
    }
}

data class AttachmentStats(val count: Int, val bytes: Long)

enum class SyncState {
    NOT_CONFIGURED,
    OFFLINE,
    CHECKING,
    NEED_SEND,
    NEED_RECEIVE,
    SYNCED,
    UNKNOWN,
}

data class ServerStatus(
    val state: SyncState = SyncState.UNKNOWN,
    val configured: Boolean = false,
    val online: Boolean? = null,
    val localVersion: Int? = null,
    val remoteVersion: Int? = null,
    val device: String? = null,
    val updatedAt: String? = null,
    val error: String? = null,
)
