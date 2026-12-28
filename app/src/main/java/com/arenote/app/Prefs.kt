package com.arenote.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import org.json.JSONArray
import org.json.JSONObject

const val THEME_SYSTEM = "system"
const val THEME_LIGHT = "light"
const val THEME_DARK = "dark"

val NOTE_COLOR_NAMES = listOf("White", "Rose", "Marigold", "Mint", "Sky", "Lavender")

val LocalDarkTheme = staticCompositionLocalOf { false }

/**
 * Local settings & label store backed strictly by SharedPreferences.
 * Zero backend, zero internet, and zero changes to the Room v3 notes schema.
 */
class AppPrefs(context: Context) {
    private val settings = context.getSharedPreferences("arenote_prefs", Context.MODE_PRIVATE)
    private val legacyUi = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
    private val labelPrefs = context.getSharedPreferences("arenote_labels", Context.MODE_PRIVATE)

    var themeMode by mutableStateOf(settings.getString("theme_mode", THEME_SYSTEM) ?: THEME_SYSTEM)
        private set

    var defaultGrid by mutableStateOf(
        if (settings.contains("grid")) settings.getBoolean("grid", true)
        else legacyUi.getBoolean("grid", true)
    )
        private set

    var defaultColor by mutableIntStateOf(settings.getInt("default_color", 0).coerceIn(0, 5))
        private set

    var notificationsEnabled by mutableStateOf(settings.getBoolean("notifications_enabled", true))
        private set

    var labels by mutableStateOf(loadLabels())
        private set

    val noteLabels = mutableStateMapOf<Long, List<String>>().apply {
        putAll(loadNoteLabels())
    }

    fun updateTheme(mode: String) {
        val valid = if (mode in setOf(THEME_SYSTEM, THEME_LIGHT, THEME_DARK)) mode else THEME_SYSTEM
        themeMode = valid
        settings.edit().putString("theme_mode", valid).apply()
    }

    fun updateGrid(grid: Boolean) {
        defaultGrid = grid
        settings.edit().putBoolean("grid", grid).apply()
        legacyUi.edit().putBoolean("grid", grid).apply()
    }

    fun updateDefaultColor(colorIndex: Int) {
        val clamped = colorIndex.coerceIn(0, 5)
        defaultColor = clamped
        settings.edit().putInt("default_color", clamped).apply()
    }

    fun updateNotificationsEnabled(enabled: Boolean) {
        notificationsEnabled = enabled
        settings.edit().putBoolean("notifications_enabled", enabled).apply()
    }

    fun addGlobalLabel(raw: String): Boolean {
        val clean = normalizeLabel(raw)
        if (clean.isEmpty() || labels.any { it.equals(clean, ignoreCase = true) }) return false
        val updated = (labels + clean).sortedBy { it.lowercase() }
        labels = updated
        saveLabels(updated)
        return true
    }

    fun renameGlobalLabel(oldName: String, newRaw: String): Boolean {
        val clean = normalizeLabel(newRaw)
        if (clean.isEmpty()) return false
        if (clean != oldName && labels.any { it.equals(clean, ignoreCase = true) && !it.equals(oldName, ignoreCase = true) }) {
            return false
        }
        val updated = labels.map { if (it.equals(oldName, ignoreCase = true)) clean else it }
            .distinctBy { it.lowercase() }
            .sortedBy { it.lowercase() }
        labels = updated
        saveLabels(updated)

        noteLabels.keys.toList().forEach { noteId ->
            val current = noteLabels[noteId].orEmpty()
            if (current.any { it.equals(oldName, ignoreCase = true) }) {
                val mapped = current.map { if (it.equals(oldName, ignoreCase = true)) clean else it }.distinct()
                noteLabels[noteId] = mapped
            }
        }
        saveNoteLabels()
        return true
    }

    fun deleteGlobalLabel(name: String) {
        val updated = labels.filterNot { it.equals(name, ignoreCase = true) }
        labels = updated
        saveLabels(updated)

        noteLabels.keys.toList().forEach { noteId ->
            val current = noteLabels[noteId].orEmpty()
            val filtered = current.filterNot { it.equals(name, ignoreCase = true) }
            if (filtered.isEmpty()) noteLabels.remove(noteId) else noteLabels[noteId] = filtered
        }
        saveNoteLabels()
    }

    fun labelsFor(noteId: Long): List<String> = noteLabels[noteId].orEmpty()

    fun toggleNoteLabel(noteId: Long, label: String) {
        val clean = normalizeLabel(label)
        if (clean.isEmpty()) return
        if (labels.none { it.equals(clean, ignoreCase = true) }) {
            addGlobalLabel(clean)
        }
        val updated = toggleLabelInList(labelsFor(noteId), clean)
        if (updated.isEmpty()) noteLabels.remove(noteId) else noteLabels[noteId] = updated
        saveNoteLabels()
    }

    fun removeNoteLabels(noteId: Long) {
        if (noteLabels.remove(noteId) != null) saveNoteLabels()
    }

    private fun loadLabels(): List<String> = runCatching {
        val raw = labelPrefs.getString("all_labels", "[]") ?: "[]"
        val arr = JSONArray(raw)
        List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }.distinct()
    }.getOrDefault(emptyList())

    private fun saveLabels(list: List<String>) {
        val arr = JSONArray()
        list.forEach { arr.put(it) }
        labelPrefs.edit().putString("all_labels", arr.toString()).apply()
    }

    private fun loadNoteLabels(): Map<Long, List<String>> = runCatching {
        val raw = labelPrefs.getString("note_labels", "{}") ?: "{}"
        val obj = JSONObject(raw)
        val out = mutableMapOf<Long, List<String>>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val id = k.toLongOrNull() ?: continue
            val arr = obj.optJSONArray(k) ?: continue
            val list = List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }.distinct()
            if (list.isNotEmpty()) out[id] = list
        }
        out
    }.getOrDefault(emptyMap())

    private fun saveNoteLabels() {
        val obj = JSONObject()
        noteLabels.forEach { (id, list) ->
            if (list.isNotEmpty()) {
                val arr = JSONArray()
                list.forEach { arr.put(it) }
                obj.put(id.toString(), arr)
            }
        }
        labelPrefs.edit().putString("note_labels", obj.toString()).apply()
    }
}
