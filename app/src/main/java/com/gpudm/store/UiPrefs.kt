package com.gpudm.store

import android.content.Context
import org.json.JSONObject
import java.io.File

/** Preferensi tampilan. mode: 0 otomatis, 1 terang, 2 gelap. font: 0 bawaan, 1 serif, 2 mono, 3 cursive. */
data class UiPrefs(
    val mode: Int = 0,
    val accent: Long = 0xFF0A84FF,
    val font: Int = 0,
    val fontScale: Float = 1f,
    val radius: Int = 14,
    val textColor: Long = 0L, // 0 = otomatis
    val compact: Boolean = false
)

object UiPrefsStore {
    private fun file(ctx: Context) = File(ctx.filesDir, "vortex_ui.json")

    fun load(ctx: Context): UiPrefs = try {
        val f = file(ctx)
        if (!f.exists()) UiPrefs() else {
            val o = JSONObject(f.readText())
            val d = UiPrefs()
            UiPrefs(
                mode = o.optInt("mode", d.mode).coerceIn(0, 2),
                accent = o.optLong("accent", d.accent),
                font = o.optInt("font", d.font).coerceIn(0, 3),
                fontScale = o.optDouble("fontScale", d.fontScale.toDouble()).toFloat().coerceIn(0.8f, 1.4f),
                radius = o.optInt("radius", d.radius).coerceIn(4, 28),
                textColor = o.optLong("textColor", d.textColor),
                compact = o.optBoolean("compact", d.compact)
            )
        }
    } catch (e: Exception) { UiPrefs() }

    fun save(ctx: Context, p: UiPrefs) {
        try {
            file(ctx).writeText(
                JSONObject().put("mode", p.mode).put("accent", p.accent).put("font", p.font)
                    .put("fontScale", p.fontScale.toDouble()).put("radius", p.radius)
                    .put("textColor", p.textColor).put("compact", p.compact).toString()
            )
        } catch (e: Exception) { /* abaikan */ }
    }
}
