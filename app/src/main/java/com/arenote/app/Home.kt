package com.arenote.app

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items as rowItems
import androidx.compose.foundation.lazy.staggeredgrid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable fun noteColor(i: Int): Color {
    val index = i.coerceIn(0, 5)
    return if (LocalDarkTheme.current) {
        listOf(0xFF22202E, 0xFF4A2B33, 0xFF46381B, 0xFF1F3D33, 0xFF1F3550, 0xFF38294F).map { Color(it) }[index]
    } else {
        listOf(0xFFFFFFFF, 0xFFFFDDE1, 0xFFFFEBB8, 0xFFD5F0E2, 0xFFD8E9FF, 0xFFE9DFFF).map { Color(it) }[index]
    }
}

@Composable fun Home(open: (Long, Boolean) -> Unit, openSettings: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as App
    val prefs = app.prefs
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    val flow = remember { app.dao.all().catch { error = "Couldn’t load notes. Restart the app." } }
    val loaded by flow.collectAsState(null)
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("All") }
    var menu by rememberSaveable { mutableStateOf(false) }

    // Keep filter valid if a label was deleted in Settings
    val activeLabels = prefs.labels
    LaunchedEffect(activeLabels, filter) {
        if (filter !in listOf("All", "Pinned", "Archive") && filter !in activeLabels) {
            filter = "All"
        }
    }

    val grid = prefs.defaultGrid
    val columns = if (grid) maxOf(2, LocalConfiguration.current.screenWidthDp / 200) else 1
    val shown = loaded.orEmpty().filter { n ->
        val labels = prefs.noteLabels[n.id].orEmpty()
        val matchesFilter = when (filter) {
            "Archive" -> n.archived
            "All" -> !n.archived
            "Pinned" -> !n.archived && n.pinned
            else -> !n.archived && labels.any { it.equals(filter, ignoreCase = true) }
        }
        val bodyText = if (n.isChecklist) n.body.lines().joinToString("\n") { l -> l.drop(1) } else n.body
        val matchesQuery = query.isBlank() ||
            n.title.contains(query, true) ||
            bodyText.contains(query, true) ||
            labels.any { it.contains(query, true) }
        matchesFilter && matchesQuery
    }

    var importing by remember { mutableStateOf(false) }
    fun create(prepare: () -> String) {
        if (importing) return
        importing = true
        val id = System.currentTimeMillis()
        scope.launch {
            runCatching {
                withContext(app.disk) {
                    val media = prepare()
                    try {
                        app.dao.save(Note(id, media = media, color = prefs.defaultColor))
                    } catch (e: Exception) {
                        media.mediaNames().forEach { app.file(it).delete() }
                        throw e
                    }
                }
            }.onSuccess { error = null; open(id, false) }
                .onFailure { error = "Couldn’t create the note. Check free storage." }
            importing = false
        }
    }

    val picker = rememberLauncherForActivityResult(PickMultipleVisualMedia(10)) { uris ->
        if (uris.isNotEmpty()) create {
            val names = app.importImages(uris)
            check(names.isNotEmpty())
            if (names.size < uris.size) {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    android.widget.Toast.makeText(app, "Some images couldn’t be added", android.widget.Toast.LENGTH_LONG).show()
                }
            }
            names.joinToString("\n")
        }
    }

    BackHandler(menu) { menu = false }
    val turn by animateFloatAsState(if (menu) 45f else 0f, label = "fab")

    Scaffold(floatingActionButton = {
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AnimatedVisibility(
                menu,
                enter = fadeIn() + slideInVertically { it / 3 },
                exit = fadeOut() + slideOutVertically { it / 3 }
            ) {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        Triple("Text note", Icons.Default.Edit) { open(System.currentTimeMillis(), false) },
                        Triple("Checklist", Icons.Default.Check) { open(System.currentTimeMillis(), true) },
                        Triple("Image note", Icons.Default.AccountBox) { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
                        Triple("Drawing note", Icons.Default.Face) { create { "draw-${System.currentTimeMillis()}.png" } }
                    ).forEach { (label, icon, action) ->
                        ExtendedFloatingActionButton({ menu = false; action() }) {
                            Icon(icon, null)
                            Spacer(Modifier.width(8.dp))
                            Text(label)
                        }
                    }
                }
            }
            FloatingActionButton({ menu = !menu }) {
                Icon(Icons.Default.Add, if (menu) "Close menu" else "Create note", Modifier.rotate(turn))
            }
        }
    }) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 16.dp)) {
            Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(color = Color(0xFFF5B83D), shape = RoundedCornerShape(12.dp, 12.dp, 4.dp, 12.dp)) {
                    Text(
                        "A",
                        Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        color = Color(0xFF241A00),
                        fontFamily = FontFamily.Serif,
                        style = MaterialTheme.typography.headlineSmall
                    )
                }
                Text(
                    "Arenote",
                    Modifier.weight(1f).padding(start = 12.dp),
                    fontFamily = FontFamily.Serif,
                    style = MaterialTheme.typography.headlineMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                IconButton({ prefs.updateGrid(!grid) }) {
                    Icon(if (grid) Icons.AutoMirrored.Filled.List else Icons.Default.Menu, "Change layout")
                }
                IconButton(openSettings) {
                    Icon(Icons.Default.Settings, "Settings")
                }
            }

            TextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton({ query = "" }) { Icon(Icons.Default.Close, "Clear search") }
                    }
                },
                placeholder = { Text("Search your notes") },
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                )
            )

            LazyRow(
                modifier = Modifier.padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowItems(listOf("All", "Pinned", "Archive") + activeLabels) { chip ->
                    FilterChip(
                        selected = filter == chip,
                        onClick = { filter = chip },
                        label = { Text(chip, maxLines = 1) }
                    )
                }
            }

            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (importing || (loaded == null && error == null)) LinearProgressIndicator(Modifier.fillMaxWidth())

            if (loaded != null && shown.isEmpty()) {
                EmptyState(
                    if (query.isNotEmpty()) "No matching notes" else when (filter) {
                        "Pinned" -> "Pin a note to keep it here"
                        "Archive" -> "Archived notes appear here"
                        "All" -> "Your first idea starts with +"
                        else -> "No notes labeled \"$filter\" yet"
                    }
                )
            }

            val dark = LocalDarkTheme.current
            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Fixed(columns),
                contentPadding = PaddingValues(bottom = 96.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalItemSpacing = 10.dp
            ) {
                items(shown, key = { it.id }) { n ->
                    val reminder = app.reminders.reminders[n.id]
                    val labels = prefs.noteLabels[n.id].orEmpty()
                    Card(
                        onClick = { open(n.id, n.isChecklist) },
                        modifier = Modifier.animateItem().fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = noteColor(n.color)),
                        border = if (dark) BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)) else null,
                        elevation = CardDefaults.cardElevation(defaultElevation = if (dark) 0.dp else 2.dp)
                    ) {
                        val photos = n.media.mediaNames()
                        if (n.media.isDrawing()) {
                            Media(n.media, n.updatedAt, false)
                        } else if (photos.isNotEmpty()) {
                            Box {
                                Photo(photos[0], Modifier.fillMaxWidth().height(140.dp))
                                if (photos.size > 1) {
                                    Surface(
                                        Modifier.align(Alignment.BottomEnd).padding(8.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                                    ) {
                                        Text("+${photos.size - 1}", Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                                    }
                                }
                            }
                        }

                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (n.pinned) Icon(Icons.Default.Star, "Pinned", Modifier.size(16.dp), tint = Color(0xFFE09A00))
                                    if (reminder != null && !reminder.done) {
                                        Icon(
                                            Icons.Default.Notifications,
                                            "Has reminder",
                                            Modifier.size(15.dp),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                if (n.isChecklist) {
                                    val cItems = checklist(n.body)
                                    if (cItems.isNotEmpty()) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                                        ) {
                                            Text(
                                                "${doneCount(cItems)}/${cItems.size}",
                                                Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        }
                                    }
                                }
                            }

                            if (n.title.isNotBlank()) {
                                Text(
                                    n.title,
                                    fontFamily = FontFamily.Serif,
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            val preview = buildAnnotatedString {
                                if (!n.isChecklist) {
                                    append(n.body)
                                } else if (n.body.isNotEmpty()) {
                                    n.body.split("\n").forEachIndexed { i, line ->
                                        if (i > 0) append("\n")
                                        if (line.startsWith("1")) {
                                            append("☑ ")
                                            withStyle(
                                                SpanStyle(
                                                    textDecoration = TextDecoration.LineThrough,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            ) {
                                                append(line.drop(1))
                                            }
                                        } else {
                                            append("☐ " + line.drop(1))
                                        }
                                    }
                                }
                            }
                            if (preview.isNotBlank()) {
                                Text(preview, maxLines = 8, overflow = TextOverflow.Ellipsis)
                            }

                            if (labels.isNotEmpty()) {
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    labels.take(2).forEach { lbl ->
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                                        ) {
                                            Text(
                                                lbl,
                                                Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    if (labels.size > 2) {
                                        Text(
                                            "+${labels.size - 2}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            Text(
                                DateUtils.getRelativeTimeSpanString(
                                    n.updatedAt,
                                    System.currentTimeMillis(),
                                    DateUtils.DAY_IN_MILLIS
                                ).toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
        if (menu) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.3f)).clickable { menu = false })
    }
}

@Composable private fun EmptyState(message: String) =
    Column(Modifier.fillMaxWidth().padding(top = 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(140.dp), contentAlignment = Alignment.Center) {
            listOf(-14f to 4, 10f to 1, 0f to 2).forEach { (angle, color) ->
                Surface(
                    Modifier.size(90.dp, 110.dp).rotate(angle),
                    color = noteColor(color),
                    shape = RoundedCornerShape(16.dp),
                    shadowElevation = 3.dp
                ) {}
            }
        }
        Text(message, Modifier.padding(top = 16.dp), fontFamily = FontFamily.Serif, style = MaterialTheme.typography.titleMedium)
    }
