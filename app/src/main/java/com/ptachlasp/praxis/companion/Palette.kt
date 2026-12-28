package com.ptachlasp.praxis.companion

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.widget.RemoteViews
import com.ptachlasp.praxis.companion.core.Contrast

/** Praxis's colour names as colours. */
object Colours {
    private val named = mapOf(
        "red" to "#E93147", "orange" to "#EC7500", "yellow" to "#E0AC00", "green" to "#08B94E", "teal" to "#00BFBC",
        "cyan" to "#00BFBC", "blue" to "#086DDD", "purple" to "#7852EE", "pink" to "#D53984", "grey" to "#8A8A8A",
        "gray" to "#8A8A8A", "brown" to "#9B6A3C", "black" to "#444444",
    )

    fun of(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val s = named[raw.lowercase()] ?: raw.trim().let { if (it.startsWith("#")) it else "#$it" }
        return runCatching { Color.parseColor(s) }.getOrNull()
    }
}

/** A row in a project's colour (0.2.0): a pale tint of it, and the same colour made readable on that tint. */
class Tint(val fill: Int, val ink: Int) {
    companion object {
        fun of(colour: Int, surface: Int, text: Int, night: Boolean): Tint {
            val share = if (night) 0.20 else 0.12
            val fill = Color.argb((share * 255).toInt(), Color.red(colour), Color.green(colour), Color.blue(colour))
            return Tint(fill, Contrast.ink(colour, Contrast.mix(colour, surface, share), text))
        }
    }
}

/**
 * The widgets' colours for light and dark. A widget is drawn by the home screen, which may change
 * between the two long after the app last ran, so from Android 12 it's given both.
 */
class WidgetColours(private val context: Context) {
    private fun mode(night: Boolean): Context {
        val c = Configuration(context.resources.configuration)
        c.uiMode = (c.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
            (if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
        return context.createConfigurationContext(c)
    }

    private companion object { val PLAIN = Color.rgb(0x8A, 0x83, 0x78) }

    private val light = mode(false)
    private val dark = mode(true)

    private fun set(v: RemoteViews, id: Int, method: String, day: Int, night: Int) {
        if (Build.VERSION.SDK_INT >= 31) v.setColorInt(id, method, day, night)
        else v.setInt(id, method, if (isNight()) night else day)
    }

    private fun isNight() = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    fun text(v: RemoteViews, id: Int, colour: Int) = set(v, id, "setTextColor", light.getColor(colour), dark.getColor(colour))

    /** The row's tint and its project's name; a row without a project is the plain row colour. */
    fun row(v: RemoteViews, rowId: Int, nameId: Int, colour: Int?) {
        if (colour == null) {
            v.setInt(rowId, "setColorFilter", PLAIN)
            text(v, nameId, R.color.wMuted)
            return
        }
        val day = Tint.of(colour, light.getColor(R.color.wBg), light.getColor(R.color.wText), false)
        val night = Tint.of(colour, dark.getColor(R.color.wBg), dark.getColor(R.color.wText), true)
        // The full colour: w_row.xml makes it as pale as Tint does, for light or dark.
        v.setInt(rowId, "setColorFilter", colour)
        set(v, nameId, "setTextColor", day.ink, night.ink)
    }
}
