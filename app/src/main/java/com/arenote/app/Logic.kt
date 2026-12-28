package com.arenote.app

// Pure encoding rules for the existing body, media, reminder, and label formats (unit tested).
// Checklist: one item per line, first char '1' = done. Media: one file name per line.

fun checklist(body: String): List<String> = if (body.isEmpty()) emptyList() else body.split("\n")
fun doneCount(items: List<String>) = items.count { it.startsWith("1") }

private fun change(body: String, i: Int, edit: MutableList<String>.() -> Unit): String {
    val items = checklist(body).toMutableList()
    if (i !in items.indices) return body
    items.edit()
    return items.joinToString("\n")
}

fun setDone(body: String, i: Int, done: Boolean) =
    change(body, i) { set(i, (if (done) "1" else "0") + get(i).drop(1)) }

/** New text for item i. Line breaks (Enter or paste) split it into new, unchecked items. */
fun editItem(body: String, i: Int, text: String) = change(body, i) {
    val parts = text.replace("\r", "").split("\n")
    set(i, get(i).take(1).ifEmpty { "0" } + parts[0])
    addAll(i + 1, parts.drop(1).map { "0$it" })
}

fun moveItem(body: String, from: Int, to: Int) = change(body, from) {
    if (to in indices) add(to, removeAt(from))
}

fun removeItem(body: String, i: Int) = change(body, i) { removeAt(i) }
fun addItem(body: String) = if (body.isEmpty()) "0" else "$body\n0"

fun String.mediaNames() = split("\n").filter { it.isNotEmpty() }.distinct()
fun String.isDrawing() = endsWith(".png")
fun unusedFiles(candidates: List<String>, allMedia: List<String>): List<String> {
    val used = allMedia.flatMap { it.mediaNames() }.toSet()
    return candidates.filter { it !in used }
}

/** Pure local reminder record encoded without touching the Room database schema. */
data class ReminderRecord(
    val noteId: Long,
    val timeMillis: Long,
    val title: String,
    val isChecklist: Boolean,
    val done: Boolean = false
)

fun encodeReminder(record: ReminderRecord): String {
    val safeTitle = record.title.replace("\n", " ").replace("|", " ").trim()
    return "${record.timeMillis}|${if (record.isChecklist) 1 else 0}|${if (record.done) 1 else 0}|$safeTitle"
}

fun decodeReminder(noteId: Long, raw: String?): ReminderRecord? {
    if (raw.isNullOrBlank()) return null
    val parts = raw.split("|", limit = 4)
    if (parts.size < 4) return null
    val time = parts[0].toLongOrNull() ?: return null
    if (time <= 0L) return null
    val isChecklist = parts[1] == "1"
    val done = parts[2] == "1"
    return ReminderRecord(noteId, time, parts[3], isChecklist, done)
}

fun shouldScheduleReminder(record: ReminderRecord, nowMillis: Long): Boolean =
    !record.done && record.timeMillis > nowMillis

/** Pure label normalization helpers. */
fun normalizeLabel(raw: String): String = raw.trim().replace("\n", " ").take(32)
fun toggleLabelInList(current: List<String>, label: String): List<String> {
    val clean = normalizeLabel(label)
    if (clean.isEmpty()) return current
    return if (current.any { it.equals(clean, ignoreCase = true) }) {
        current.filterNot { it.equals(clean, ignoreCase = true) }
    } else {
        (current + clean).distinct()
    }
}
