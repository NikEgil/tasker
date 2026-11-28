package com.negil.tasker.ui.components

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.negil.tasker.ui.model.Attachment
import java.io.File

data class OpenWithTarget(
    val component: ComponentName,
    val label: String,
    val packageName: String,
    val isDefault: Boolean,
)

/**
 * Запоминает выбранное приложение отдельно для файла и для его типа.
 * Если сохранённое приложение удалили, возвращается null и показывается выбор.
 */
class OpenWithStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("tasker_open_with", Context.MODE_PRIVATE)

    fun remembered(attachment: Attachment): ComponentName? {
        val raw = prefs.getString(fileKey(attachment), null)
            ?: prefs.getString(typeKey(attachment), null)
            ?: return null
        val component = ComponentName.unflattenFromString(raw) ?: return null
        return component.takeIf { isInstalled(it) }
    }

    fun remember(attachment: Attachment, component: ComponentName) {
        val value = component.flattenToString()
        prefs.edit()
            .putString(fileKey(attachment), value)
            .putString(typeKey(attachment), value)
            .apply()
    }

    fun forget(attachment: Attachment) {
        prefs.edit()
            .remove(fileKey(attachment))
            .remove(typeKey(attachment))
            .apply()
    }

    private fun isInstalled(component: ComponentName): Boolean = runCatching {
        appContext.packageManager.getActivityInfo(component, 0)
    }.isSuccess

    private fun fileKey(attachment: Attachment): String = "file:${attachment.id}"

    private fun typeKey(attachment: Attachment): String {
        val extension = attachment.filename.substringAfterLast('.', "").lowercase()
        return "type:${attachment.mime.lowercase()}:$extension"
    }
}

fun openIntent(context: Context, file: File, mime: String, title: String): Intent {
    val uri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file,
    )
    return Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mime.ifBlank { "application/octet-stream" })
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        clipData = android.content.ClipData.newRawUri(title, uri)
    }
}

fun openWithTargets(context: Context, intent: Intent): List<OpenWithTarget> {
    val manager = context.packageManager
    // Показываем все установленные обработчики, а не только выбранный
    // системой по умолчанию: пользователь должен видеть альтернативы.
    val infos = manager.queryIntentActivities(
        intent,
        PackageManager.ResolveInfoFlags.of(0L),
    )
    val default = manager.resolveActivity(
        intent,
        PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()),
    )?.activityInfo?.let { ComponentName(it.packageName, it.name) }
    return infos.mapNotNull { info ->
        val activity = info.activityInfo ?: return@mapNotNull null
        val component = ComponentName(activity.packageName, activity.name)
        OpenWithTarget(
            component = component,
            label = info.loadLabel(manager).toString().ifBlank { activity.packageName },
            packageName = activity.packageName,
            isDefault = component == default,
        )
    }.distinctBy { it.component.flattenToString() }
        .sortedWith(compareByDescending<OpenWithTarget> { it.isDefault }.thenBy { it.label })
}

fun launchOpenWith(context: Context, intent: Intent, component: ComponentName): Boolean = try {
    context.startActivity(
        Intent(intent)
            .setComponent(component)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    )
    true
} catch (_: Exception) {
    false
}

fun launchSystemChooser(context: Context, intent: Intent, title: String) {
    context.startActivity(Intent.createChooser(intent, title))
}

@Composable
fun OpenWithDialog(
    filename: String,
    intent: Intent,
    onDismiss: () -> Unit,
    onChoose: (ComponentName) -> Unit,
) {
    val context = LocalContext.current
    val targets = remember(intent) { openWithTargets(context, intent) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Открыть файл") },
        text = {
            Column {
                Text(
                    filename,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.size(8.dp))
                if (targets.isEmpty()) {
                    Text(
                        "Нет приложений, которые открывают этот тип файлов.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                        items(targets, key = { it.component.flattenToString() }) { target ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onChoose(target.component) }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Surface(
                                    modifier = Modifier.size(36.dp),
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ) {
                                    Text(
                                        target.label.take(1).uppercase(),
                                        modifier = Modifier.padding(9.dp),
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        target.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        if (target.isDefault) {
                                            "По умолчанию в системе"
                                        } else {
                                            target.packageName
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.size(4.dp))
                    Text(
                        "Выбор запомнится для этого файла и похожих файлов.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    launchSystemChooser(context, intent, filename)
                    onDismiss()
                },
            ) { Text("Выбрать в системе") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}
