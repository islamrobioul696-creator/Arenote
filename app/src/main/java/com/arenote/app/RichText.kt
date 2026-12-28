package com.arenote.app

import android.content.Context
import android.graphics.Typeface
import android.text.*
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.widget.EditText

// Own span classes, so keyboard composing underlines are never saved
class Bold : StyleSpan(Typeface.BOLD)
class Italic : StyleSpan(Typeface.ITALIC)
class Under : UnderlineSpan()

private fun span(kind: String): Any = when (kind) { "b" -> Bold(); "i" -> Italic(); else -> Under() }
private fun Editable.spans(kind: String): List<Any> = getSpans(0, length, span(kind).javaClass).toList()
private val marker = Regex("^(• |\\d+\\. )")

fun EditText.format(): String = listOf("b", "i", "u").flatMap { k ->
    editableText.spans(k).map { Triple(k, editableText.getSpanStart(it), editableText.getSpanEnd(it)) }
}.filter { it.third > it.second }.joinToString(";") { "${it.first},${it.second},${it.third}" }

fun EditText.toggle(kind: String) {
    val s = editableText
    val a = minOf(selectionStart, selectionEnd).coerceAtLeast(0)
    val b = maxOf(selectionStart, selectionEnd).coerceAtLeast(0)
    val hits = s.spans(kind).filter { s.getSpanStart(it) <= a && s.getSpanEnd(it) >= b }
    hits.forEach {
        val start = s.getSpanStart(it); val end = s.getSpanEnd(it)
        s.removeSpan(it)
        if (start < a) s.setSpan(span(kind), start, a, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (end > b) s.setSpan(span(kind), b, end, Spanned.SPAN_EXCLUSIVE_INCLUSIVE)
    }
    if (hits.isEmpty()) s.setSpan(span(kind), a, b,
        if (a == b) Spanned.SPAN_INCLUSIVE_INCLUSIVE else Spanned.SPAN_EXCLUSIVE_INCLUSIVE)
}

fun EditText.toggleList(numbered: Boolean) {
    val s = editableText
    val a = minOf(selectionStart, selectionEnd).coerceAtLeast(0)
    val b = maxOf(selectionStart, selectionEnd).coerceAtLeast(0)
    var pos = s.lastIndexOf('\n', a - 1) + 1
    val end = s.indexOf('\n', b).let { if (it < 0) s.length else it }
    val lines = s.substring(pos, end).split("\n")
    val target = Regex(if (numbered) "^\\d+\\. " else "^• ")
    val remove = lines.all { target.containsMatchIn(it) }
    lines.forEachIndexed { i, line ->
        val old = marker.find(line)?.value?.length ?: 0
        s.replace(pos, pos + old, if (remove) "" else if (numbered) "${i + 1}. " else "• ")
        pos = s.indexOf('\n', pos) + 1
    }
}

fun richEditor(context: Context, text: String, format: String, color: Int, changed: (String, String) -> Unit) =
    EditText(context).apply {
        background = null
        gravity = android.view.Gravity.TOP
        hint = "Start writing"
        textSize = 17f
        setTextColor(color)
        setHintTextColor((color and 0x00FFFFFF) or (0x80 shl 24))
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        val pad = (16 * resources.displayMetrics.density).toInt()
        setPadding(pad, pad / 2, pad, pad)
        setText(text)
        format.split(";").forEach {
            val p = it.split(",")
            if (p.size == 3) runCatching {
                editableText.setSpan(span(p[0]), p[1].toInt(), p[2].toInt(), Spanned.SPAN_EXCLUSIVE_INCLUSIVE)
            }
        }
        addTextChangedListener(object : TextWatcher {
            var newline = -1
            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                newline = if (count == before + 1 && s[start + count - 1] == '\n') start + count - 1 else -1
            }
            override fun afterTextChanged(s: Editable) {
                val at = newline
                newline = -1
                if (at >= 0) { // continue a list, or end it on an empty item
                    val from = s.lastIndexOf('\n', at - 1) + 1
                    val line = s.substring(from, at)
                    marker.find(line)?.value?.let { m ->
                        if (line == m) s.delete(from, at + 1)
                        else s.insert(at + 1, if (m == "• ") m else "${(m.substringBefore('.').toIntOrNull() ?: 0) + 1}. ")
                    }
                }
                changed(s.toString(), format())
            }
        })
    }
