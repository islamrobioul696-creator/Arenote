package com.arenote.app

import android.app.Application
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.net.Uri
import android.os.Build
import android.widget.EditText
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.*
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Calendar

class EditorModel(application: Application, state: SavedStateHandle) : AndroidViewModel(application) {
    private val app = application as App
    private val id: Long = state["id"]!!
    private val writes = Channel<Unit>(Channel.CONFLATED)
    var note by mutableStateOf<Note?>(null); private set
    var error by mutableStateOf<String?>(null); private set
    var busy by mutableStateOf(false); private set
    @Volatile private var stored = false
    @Volatile private var deleted = false

    init {
        app.scope.launch {
            for (signal in writes) {
                kotlinx.coroutines.delay(400) // debounce
                writes.tryReceive()
                persist()
            }
        }
        viewModelScope.launch {
            runCatching { app.lock.withLock { app.dao.get(id) } }
                .onSuccess { found ->
                    val check: Boolean = state["check"]!!
                    stored = found != null
                    note = found ?: Note(
                        id = id,
                        isChecklist = check,
                        color = app.prefs.defaultColor,
                        body = if (check) "0" else ""
                    )
                }
                .onFailure { error = "Couldn’t open this note." }
        }
    }

    /** All writes are serialized and always save the newest state, never an older copy. */
    private suspend fun persist(dropped: List<String> = emptyList()) {
        runCatching {
            app.lock.withLock {
                val n = note
                if (n != null && stored && !deleted) {
                    app.dao.save(n)
                    app.deleteUnused(dropped)
                }
            }
        }.onSuccess { error = null }
            .onFailure { error = "Not saved. Free up storage, then edit again." }
    }

    fun edit(change: (Note) -> Note) {
        val old = note ?: return
        val changed = change(old)
        if (deleted || changed == old) return
        val new = changed.copy(updatedAt = System.currentTimeMillis())
        note = new
        if (new.title != old.title || new.isChecklist != old.isChecklist) {
            app.reminders.updateTitle(id, new.title, new.isChecklist)
        }
        if (!new.isBlank || !old.isBlank || stored) {
            stored = true
            writes.trySend(Unit)
        }
    }

    fun ensureStored() {
        if (!stored && note != null && !deleted) {
            stored = true
            writes.trySend(Unit)
        }
    }

    fun addImages(uris: List<Uri>) {
        busy = true
        viewModelScope.launch {
            while (note == null && error == null) kotlinx.coroutines.delay(50)
            val names = withContext(app.disk) { app.importImages(uris) }
            if (note == null) names.forEach { app.file(it).delete() }
            else if (names.isNotEmpty()) edit {
                it.copy(media = (it.media.mediaNames() + names).joinToString("\n"))
            }
            if (names.size < uris.size) {
                Toast.makeText(app, "Some images couldn’t be added", Toast.LENGTH_LONG).show()
            }
            busy = false
        }
    }

    fun removeImage(name: String) {
        edit { it.copy(media = (it.media.mediaNames() - name).joinToString("\n")) }
        app.scope.launch { persist(listOf(name)) }
    }

    fun flush() { app.scope.launch { persist() } }

    fun delete() {
        val files = note?.media?.mediaNames().orEmpty()
        deleted = true
        writes.close()
        app.reminders.removeReminder(id)
        app.prefs.removeNoteLabels(id)
        app.scope.launch {
            runCatching { app.lock.withLock { app.dao.delete(id); app.deleteUnused(files) } }
                .onFailure { android.util.Log.e("Arenote", "Delete failed", it) }
        }
    }

    override fun onCleared() { writes.close() }
}

@Composable fun Field(
    value: String,
    hint: String,
    modifier: Modifier,
    single: Boolean = false,
    style: TextStyle = LocalTextStyle.current,
    change: (String) -> Unit
) = TextField(
    value = value,
    onValueChange = change,
    modifier = modifier,
    placeholder = { Text(hint) },
    singleLine = single,
    textStyle = style,
    colors = TextFieldDefaults.colors(
        focusedContainerColor = Color.Transparent,
        unfocusedContainerColor = Color.Transparent,
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent
    )
)

@OptIn(ExperimentalLayoutApi::class)
@Composable fun Editor(vm: EditorModel = viewModel(), back: () -> Unit) {
    var confirmDelete by remember { mutableStateOf(false) }
    var showReminderDialog by remember { mutableStateOf(false) }
    var showLabelDialog by remember { mutableStateOf(false) }
    var newLabelInput by remember { mutableStateOf("") }

    val n = vm.note
    val context = LocalContext.current
    val app = context.applicationContext as App
    var input by remember { mutableStateOf<EditText?>(null) }
    val ink = MaterialTheme.colorScheme.onSurface.toArgb()
    val close = { if (!vm.busy) { vm.flush(); back() } }
    val picker = rememberLauncherForActivityResult(PickMultipleVisualMedia(10)) {
        if (it.isNotEmpty()) vm.addImages(it)
    }
    val typing = WindowInsets.isImeVisible
    val reminder = n?.let { app.reminders.reminders[it.id] }
    val noteLabels = n?.let { app.prefs.noteLabels[it.id].orEmpty() }.orEmpty()

    fun openDateTimePicker() {
        val currentNote = n ?: return
        val cal = Calendar.getInstance()
        val existing = app.reminders.get(currentNote.id)
        if (existing != null && existing.timeMillis > System.currentTimeMillis()) {
            cal.timeInMillis = existing.timeMillis
        } else {
            cal.add(Calendar.HOUR_OF_DAY, 1)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
        }
        DatePickerDialog(
            context,
            { _, year, month, day ->
                TimePickerDialog(
                    context,
                    { _, hour, minute ->
                        val chosen = Calendar.getInstance().apply {
                            set(year, month, day, hour, minute, 0)
                            set(Calendar.MILLISECOND, 0)
                        }.timeInMillis
                        if (chosen <= System.currentTimeMillis()) {
                            Toast.makeText(context, "Please choose a future time", Toast.LENGTH_SHORT).show()
                        } else {
                            vm.ensureStored()
                            app.reminders.setReminder(
                                currentNote.id,
                                chosen,
                                currentNote.title,
                                currentNote.isChecklist
                            )
                            Toast.makeText(
                                context,
                                "Reminder set for ${ReminderManager.formatReminderTime(context, chosen)}",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    cal.get(Calendar.HOUR_OF_DAY),
                    cal.get(Calendar.MINUTE),
                    false
                ).show()
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).apply {
            datePicker.minDate = System.currentTimeMillis() - 1000L
        }.show()
    }

    val notifPermLauncher = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        if (granted) {
            if (!app.prefs.notificationsEnabled) app.prefs.updateNotificationsEnabled(true)
            openDateTimePicker()
        } else {
            Toast.makeText(context, "Allow notifications to receive reminders", Toast.LENGTH_LONG).show()
        }
    }

    fun requestReminderPicker() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !ReminderManager.hasNotificationPermission(context)
        ) {
            notifPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else {
            if (!app.prefs.notificationsEnabled) {
                Toast.makeText(context, "Enable notifications in Settings for alerts", Toast.LENGTH_SHORT).show()
            }
            openDateTimePicker()
        }
    }

    BackHandler(onBack = close)
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.flush() }

    Scaffold(containerColor = noteColor(n?.color ?: 0)) { pad ->
        Column(Modifier.padding(pad).consumeWindowInsets(pad).imePadding().fillMaxSize()) {
            // Top bar (compact & safe on small phones)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                Spacer(Modifier.weight(1f))
                if (n != null) {
                    IconToggleButton(n.pinned, { v -> vm.edit { it.copy(pinned = v) } }) {
                        Icon(
                            Icons.Default.Star,
                            if (n.pinned) "Unpin" else "Pin",
                            tint = if (n.pinned) Color(0xFFE09A00) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton({
                        if (reminder != null) showReminderDialog = true
                        else requestReminderPicker()
                    }) {
                        Icon(
                            Icons.Default.Notifications,
                            "Reminder",
                            tint = if (reminder != null && !reminder.done) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton({ vm.edit { it.copy(archived = !it.archived) } }) {
                        Text(if (n.archived) "Unarchive" else "Archive")
                    }
                    IconButton({ confirmDelete = true }, enabled = !vm.busy) {
                        Icon(Icons.Default.Delete, "Delete")
                    }
                    IconButton(close) { Icon(Icons.Default.Check, "Save") }
                }
            }

            vm.error?.let {
                Text(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.error)
            }
            if (n == null) return@Column

            // Reminder & label chips strip
            if (reminder != null || noteLabels.isNotEmpty()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    reminder?.let { r ->
                        val isPast = r.done || r.timeMillis <= System.currentTimeMillis()
                        AssistChip(
                            onClick = { showReminderDialog = true },
                            label = {
                                Text(
                                    (if (isPast) "Past: " else "") +
                                        ReminderManager.formatReminderTime(context, r.timeMillis),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            },
                            leadingIcon = {
                                Icon(Icons.Default.Notifications, null, Modifier.size(16.dp))
                            }
                        )
                    }
                    noteLabels.forEach { label ->
                        AssistChip(
                            onClick = { showLabelDialog = true },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }

            Column(
                Modifier
                    .weight(1f)
                    .then(if (n.isChecklist) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            ) {
                if (n.media.isDrawing()) {
                    Box(Modifier.heightIn(max = 280.dp)) {
                        Media(n.media, n.updatedAt, true) { vm.edit { it } }
                    }
                } else if (n.media.isNotEmpty()) {
                    Images(n.media.mediaNames(), vm::removeImage)
                }
                Field(
                    value = n.title,
                    hint = "Title",
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.titleLarge.copy(color = MaterialTheme.colorScheme.onSurface)
                ) { t -> vm.edit { it.copy(title = t) } }
                if (!n.isChecklist) {
                    AndroidView(
                        factory = { c ->
                            richEditor(c, n.body, n.format, ink) { t, f ->
                                vm.edit { it.copy(body = t, format = f) }
                            }.also { input = it }
                        },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        update = { it.setTextColor(ink) }
                    )
                } else {
                    Checklist(n.body) { body -> vm.edit { it.copy(body = body) } }
                }
            }

            if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())

            // Action row (images & labels)
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!n.media.isDrawing()) {
                    TextButton(
                        onClick = { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
                        enabled = !vm.busy
                    ) { Text("+ Add images") }
                }
                TextButton(onClick = { showLabelDialog = true }) {
                    Text("+ Labels")
                }
            }

            if (!n.isChecklist) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    fun style(kind: String) = input?.let { e ->
                        e.toggle(kind)
                        vm.edit { it.copy(format = e.format()) }
                    }
                    TextButton({ style("b") }) { Text("B", fontWeight = FontWeight.Bold) }
                    TextButton({ style("i") }) { Text("I", fontStyle = FontStyle.Italic) }
                    TextButton({ style("u") }) { Text("U", textDecoration = TextDecoration.Underline) }
                    TextButton({ input?.toggleList(false) }) { Text("• List") }
                    TextButton({ input?.toggleList(true) }) { Text("1. List") }
                }
            }

            if (!typing) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    NOTE_COLOR_NAMES.forEachIndexed { i, name ->
                        Box(
                            Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(noteColor(i))
                                .border(
                                    if (n.color == i) 3.dp else 1.dp,
                                    MaterialTheme.colorScheme.primary,
                                    CircleShape
                                )
                                .semantics { contentDescription = name }
                                .clickable { vm.edit { it.copy(color = i) } }
                        )
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this note?") },
            text = { Text("This can’t be undone.") },
            confirmButton = {
                TextButton({ confirmDelete = false; vm.delete(); back() }) { Text("Delete") }
            },
            dismissButton = {
                TextButton({ confirmDelete = false }) { Text("Cancel") }
            }
        )
    }

    if (showReminderDialog && n != null && reminder != null) {
        AlertDialog(
            onDismissRequest = { showReminderDialog = false },
            title = { Text("Reminder") },
            text = {
                val status = if (reminder.done || reminder.timeMillis <= System.currentTimeMillis()) {
                    "Past / completed reminder"
                } else {
                    "Scheduled alert"
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(ReminderManager.formatReminderTime(context, reminder.timeMillis))
                    Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(onClick = { showReminderDialog = false; requestReminderPicker() }) {
                    Text("Edit time")
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        app.reminders.removeReminder(n.id)
                        showReminderDialog = false
                        Toast.makeText(context, "Reminder removed", Toast.LENGTH_SHORT).show()
                    }) { Text("Remove") }
                    TextButton(onClick = { showReminderDialog = false }) { Text("Close") }
                }
            }
        )
    }

    if (showLabelDialog && n != null) {
        AlertDialog(
            onDismissRequest = { showLabelDialog = false },
            title = { Text("Labels") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = newLabelInput,
                            onValueChange = { newLabelInput = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            placeholder = { Text("New label") }
                        )
                        TextButton(
                            onClick = {
                                val clean = normalizeLabel(newLabelInput)
                                if (clean.isNotEmpty()) {
                                    app.prefs.addGlobalLabel(clean)
                                    app.prefs.toggleNoteLabel(n.id, clean)
                                    newLabelInput = ""
                                }
                            },
                            enabled = newLabelInput.isNotBlank()
                        ) { Text("Add") }
                    }
                    if (app.prefs.labels.isEmpty()) {
                        Text(
                            "Add a label above to organize this note.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                            app.prefs.labels.forEach { label ->
                                val selected = noteLabels.any { it.equals(label, ignoreCase = true) }
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable { app.prefs.toggleNoteLabel(n.id, label) }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = selected,
                                        onCheckedChange = { app.prefs.toggleNoteLabel(n.id, label) }
                                    )
                                    Text(label, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLabelDialog = false }) { Text("Done") }
            }
        )
    }
}
