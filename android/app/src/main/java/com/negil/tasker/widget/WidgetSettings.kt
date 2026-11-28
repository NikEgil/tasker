package com.negil.tasker.widget

import android.content.Context
import android.content.res.Configuration
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import com.negil.tasker.R

enum class WidgetScheme(val label: String) {
    SYSTEM("Системная"),
    LIGHT("Светлая"),
    DARK("Тёмная"),
    BLUE("Синяя"),
    GREEN("Зелёная"),
}

data class WidgetSettings(
    val scheme: WidgetScheme = WidgetScheme.SYSTEM,
    val fontScale: Float = 1f,
    val adaptiveGrid: Boolean = true,
)

data class WidgetPalette(
    @param:DrawableRes val background: Int,
    @param:DrawableRes val button: Int,
    @param:DrawableRes val today: Int,
    @param:ColorInt val text: Int,
    @param:ColorInt val muted: Int,
    @param:ColorInt val outside: Int,
    @param:ColorInt val accent: Int,
)

object WidgetSettingsStore {
    const val EXTRA_WIDGET_ID = "widget_config_id"
    const val EXTRA_WIDGET_MODE = "widget_config_mode"

    private const val PREFS = "tasker_widget_settings"

    fun load(context: Context, mode: WidgetMode, widgetId: Int): WidgetSettings {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = key(mode, widgetId)
        val scheme = runCatching {
            WidgetScheme.valueOf(prefs.getString("${key}_scheme", WidgetScheme.SYSTEM.name).orEmpty())
        }.getOrDefault(WidgetScheme.SYSTEM)
        val scale = prefs.getFloat("${key}_font", 1f).coerceIn(0.75f, 1.5f)
        val adaptive = prefs.getBoolean("${key}_adaptive", true)
        return WidgetSettings(scheme, scale, adaptive)
    }

    fun save(context: Context, mode: WidgetMode, widgetId: Int, settings: WidgetSettings) {
        val key = key(mode, widgetId)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString("${key}_scheme", settings.scheme.name)
            .putFloat("${key}_font", settings.fontScale.coerceIn(0.75f, 1.5f))
            .putBoolean("${key}_adaptive", settings.adaptiveGrid)
            .apply()
    }

    fun clear(context: Context, mode: WidgetMode, widgetId: Int) {
        val key = key(mode, widgetId)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove("${key}_scheme")
            .remove("${key}_font")
            .remove("${key}_adaptive")
            .apply()
    }

    fun palette(context: Context, scheme: WidgetScheme): WidgetPalette {
        val night = context.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        return when (scheme) {
            WidgetScheme.SYSTEM -> if (night) darkPalette() else lightPalette()
            WidgetScheme.LIGHT -> lightPalette()
            WidgetScheme.DARK -> darkPalette()
            WidgetScheme.BLUE -> WidgetPalette(
                background = R.drawable.widget_bg_blue,
                button = R.drawable.widget_button_blue,
                today = R.drawable.widget_today_blue,
                text = 0xFFEAF3FF.toInt(),
                muted = 0xFF9DB7D5.toInt(),
                outside = 0xFF5E7894.toInt(),
                accent = 0xFF7CC4FF.toInt(),
            )
            WidgetScheme.GREEN -> WidgetPalette(
                background = R.drawable.widget_bg_green,
                button = R.drawable.widget_button_green,
                today = R.drawable.widget_today_green,
                text = 0xFFE9F7EF.toInt(),
                muted = 0xFF9DBFAD.toInt(),
                outside = 0xFF5F8170.toInt(),
                accent = 0xFF7BE0A4.toInt(),
            )
        }
    }

    private fun lightPalette() = WidgetPalette(
        background = R.drawable.widget_bg_light,
        button = R.drawable.widget_button_light,
        today = R.drawable.widget_today_light,
        text = 0xFF1C1B1F.toInt(),
        muted = 0xFF6B6872.toInt(),
        outside = 0xFFAAA6B2.toInt(),
        accent = 0xFF5B5BD6.toInt(),
    )

    private fun darkPalette() = WidgetPalette(
        background = R.drawable.widget_bg_dark,
        button = R.drawable.widget_button_dark,
        today = R.drawable.widget_today_dark,
        text = 0xFFF0EDF4.toInt(),
        muted = 0xFFAAA4B4.toInt(),
        outside = 0xFF706A7B.toInt(),
        accent = 0xFFC8C5FF.toInt(),
    )

    private fun key(mode: WidgetMode, id: Int): String = "${mode.name.lowercase()}_$id"
}

