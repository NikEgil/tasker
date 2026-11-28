package com.negil.tasker.widget

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.negil.tasker.ui.theme.TaskerTheme

class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val widgetId = intent.getIntExtra(
            WidgetSettingsStore.EXTRA_WIDGET_ID,
            android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID,
        )
        val mode = runCatching {
            WidgetMode.valueOf(
                intent.getStringExtra(WidgetSettingsStore.EXTRA_WIDGET_MODE).orEmpty()
            )
        }.getOrDefault(WidgetMode.MONTH)
        if (widgetId == android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        val initial = WidgetSettingsStore.load(this, mode, widgetId)
        setContent {
            TaskerTheme {
                WidgetConfigScreen(
                    initial = initial,
                    onCancel = { finish() },
                    onSave = { settings ->
                        WidgetSettingsStore.save(this, mode, widgetId, settings)
                        WidgetRefresh.request(this)
                        finish()
                    },
                )
            }
        }
    }
}

@Composable
private fun WidgetConfigScreen(
    initial: WidgetSettings,
    onCancel: () -> Unit,
    onSave: (WidgetSettings) -> Unit,
) {
    var scheme by remember { mutableStateOf(initial.scheme) }
    var fontScale by remember { mutableFloatStateOf(initial.fontScale) }
    var adaptiveGrid by remember { mutableStateOf(initial.adaptiveGrid) }
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Настройки виджета", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Цветовая схема и размер текста применяются только к этому виджету.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("Цветовая схема", style = MaterialTheme.typography.titleSmall)
            WidgetScheme.entries.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { item ->
                        FilterChip(
                            selected = scheme == item,
                            onClick = { scheme = item },
                            label = { Text(item.label) },
                        )
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            Text("Размер шрифта", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0.85f to "85%", 1f to "100%", 1.15f to "115%", 1.3f to "130%")
                    .forEach { (value, label) ->
                        FilterChip(
                            selected = kotlin.math.abs(fontScale - value) < 0.01f,
                            onClick = { fontScale = value },
                            label = { Text(label) },
                        )
                    }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Адаптивная сетка", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Показывать столько задач, сколько помещается по высоте виджета.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = adaptiveGrid,
                    onCheckedChange = { adaptiveGrid = it },
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onCancel) { Text("Отмена") }
                TextButton(
                    onClick = {
                        onSave(WidgetSettings(scheme, fontScale, adaptiveGrid))
                    },
                ) {
                    Text("Сохранить")
                }
            }
        }
    }
}
