package com.arenote.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Deletes files only when no note refers to them any more. */
suspend fun App.deleteUnused(names: List<String>) {
    if (names.isEmpty()) return
    unusedFiles(names, dao.allMedia()).forEach { file(it).delete() }
}

fun App.importImages(uris: List<Uri>): List<String> = uris.mapIndexedNotNull { i, uri ->
    val name = "image-${System.currentTimeMillis()}-$i.jpg"
    runCatching { importImage(uri, name); name }.getOrNull()
}

@Composable fun Photo(name: String, modifier: Modifier, scale: ContentScale = ContentScale.Crop) {
    val app = LocalContext.current.applicationContext as App
    val state by produceState<Any?>(null, name) { // null = loading, false = unavailable
        value = withContext(Dispatchers.IO) {
            runCatching {
                val path = app.file(name).path
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, o)
                if (o.outWidth <= 0 || o.outHeight <= 0) return@runCatching null
                o.inSampleSize = maxOf(1, maxOf(o.outWidth, o.outHeight) / 1000)
                o.inJustDecodeBounds = false
                BitmapFactory.decodeFile(path, o)
            }.getOrNull() ?: false
        }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        when (val s = state) {
            null -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            is Bitmap -> Image(s.asImageBitmap(), "Note image", Modifier.fillMaxSize(), contentScale = scale)
            else -> Text(
                "Image unavailable",
                Modifier.padding(8.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable fun Images(names: List<String>, remove: (String) -> Unit) {
    var preview by rememberSaveable { mutableStateOf<String?>(null) }
    var doomed by rememberSaveable { mutableStateOf<String?>(null) }
    BoxWithConstraints {
        val width = if (names.size == 1) maxWidth - 32.dp else minOf(maxWidth * 0.7f, 240.dp)
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(names, key = { it }) { name ->
                Box(Modifier.size(width, 160.dp).clip(RoundedCornerShape(16.dp)).clickable { preview = name }) {
                    Photo(name, Modifier.fillMaxSize())
                    FilledTonalIconButton(
                        onClick = { doomed = name },
                        modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(36.dp)
                    ) {
                        Icon(Icons.Default.Close, "Remove image", Modifier.size(18.dp))
                    }
                }
            }
        }
    }
    preview?.let { name ->
        Dialog({ preview = null }, DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.94f)).clickable { preview = null }) {
                Photo(name, Modifier.fillMaxSize(), ContentScale.Fit)
                FilledTonalIconButton(
                    onClick = { preview = null },
                    modifier = Modifier.align(Alignment.TopEnd).padding(16.dp)
                ) {
                    Icon(Icons.Default.Close, "Close preview")
                }
            }
        }
    }
    doomed?.let { name ->
        AlertDialog(
            onDismissRequest = { doomed = null },
            title = { Text("Remove this image?") },
            text = { Text("The image will be removed from this note and deleted if unused.") },
            confirmButton = { TextButton({ doomed = null; remove(name) }) { Text("Remove") } },
            dismissButton = { TextButton({ doomed = null }) { Text("Cancel") } }
        )
    }
}

@Composable fun Checklist(body: String, change: (String) -> Unit) {
    val items = checklist(body)
    var focus by remember { mutableIntStateOf(-1) }
    // A stable key per row, so cursor and menu state move with their item
    val keys = remember { mutableListOf<Any>() }
    while (keys.size < items.size) keys.add(Any())
    while (keys.size > items.size) keys.removeAt(keys.lastIndex)

    fun move(from: Int, to: Int) {
        if (from !in keys.indices || to !in keys.indices || from == to) return
        keys.add(to, keys.removeAt(from))
        change(moveItem(body, from, to))
    }

    fun delete(index: Int) {
        if (index !in keys.indices) return
        keys.removeAt(index)
        change(removeItem(body, index))
    }

    if (items.isEmpty()) {
        Text(
            "No items yet",
            Modifier.padding(16.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else {
        Text(
            "${doneCount(items)} of ${items.size} done",
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    items.forEachIndexed { i, item ->
        key(keys[i]) {
            val done = item.startsWith("1")
            val requester = remember { FocusRequester() }
            var menu by remember { mutableStateOf(false) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(done, { c -> change(setDone(body, i, c)) })
                Field(
                    value = item.drop(1),
                    hint = "List item",
                    modifier = Modifier.weight(1f).focusRequester(requester),
                    style = if (done) LocalTextStyle.current.copy(
                        textDecoration = TextDecoration.LineThrough,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    ) else LocalTextStyle.current
                ) { t ->
                    val added = t.count { it == '\n' }
                    if (added > 0 && i + 1 <= keys.size) {
                        keys.addAll(i + 1, List(added) { Any() })
                        focus = i + added
                    }
                    change(editItem(body, i, t))
                }
                Box {
                    IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "Item options") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("Move up") },
                            onClick = { menu = false; move(i, i - 1) },
                            enabled = i > 0
                        )
                        DropdownMenuItem(
                            text = { Text("Move down") },
                            onClick = { menu = false; move(i, i + 1) },
                            enabled = i < items.lastIndex
                        )
                        DropdownMenuItem(
                            text = { Text("Delete item") },
                            onClick = { menu = false; delete(i) }
                        )
                    }
                }
            }
            if (focus == i) LaunchedEffect(Unit) { requester.requestFocus(); focus = -1 }
        }
    }
    TextButton({ focus = items.size; change(addItem(body)) }) { Text("+ Add item") }
}
