package com.arenote.app

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(back: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as App
    val prefs = app.prefs

    var newLabelText by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<String?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<String?>(null) }
    var labelError by remember { mutableStateOf<String?>(null) }

    val versionName = remember {
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    android.content.pm.PackageManager.PackageInfoFlags.of(0)
                ).versionName
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0).versionName
            }
        }.getOrNull() ?: "1.0"
    }

    val hasNotifPerm = ReminderManager.hasNotificationPermission(context)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Settings",
                        fontFamily = FontFamily.Serif,
                        style = MaterialTheme.typography.headlineSmall
                    )
                },
                navigationIcon = {
                    IconButton(back) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { pad ->
        Column(
            modifier = Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Appearance & Theme
            SettingsSection(title = "Appearance", icon = Icons.Default.Star) {
                Text(
                    "Theme",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        THEME_SYSTEM to "System",
                        THEME_LIGHT to "Light",
                        THEME_DARK to "Dark"
                    ).forEach { (mode, label) ->
                        FilterChip(
                            selected = prefs.themeMode == mode,
                            onClick = { prefs.updateTheme(mode) },
                            label = { Text(label) }
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                Text(
                    "Default note view",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = prefs.defaultGrid,
                        onClick = { prefs.updateGrid(true) },
                        label = { Text("Grid") }
                    )
                    FilterChip(
                        selected = !prefs.defaultGrid,
                        onClick = { prefs.updateGrid(false) },
                        label = { Text("List") }
                    )
                }

                Spacer(Modifier.height(6.dp))
                Text(
                    "Default note color",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    NOTE_COLOR_NAMES.forEachIndexed { index, name ->
                        val selected = prefs.defaultColor == index
                        Box(
                            Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(noteColor(index))
                                .border(
                                    width = if (selected) 3.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant,
                                    shape = CircleShape
                                )
                                .semantics { contentDescription = name }
                                .clickable { prefs.updateDefaultColor(index) },
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            // Manage Labels
            SettingsSection(title = "Manage labels", icon = Icons.AutoMirrored.Filled.List) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newLabelText,
                        onValueChange = { newLabelText = it; labelError = null },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        placeholder = { Text("New label") },
                        shape = RoundedCornerShape(14.dp)
                    )
                    FilledTonalButton(
                        onClick = {
                            if (prefs.addGlobalLabel(newLabelText)) {
                                newLabelText = ""
                                labelError = null
                            } else {
                                labelError = "Enter a unique label name"
                            }
                        },
                        enabled = newLabelText.isNotBlank()
                    ) {
                        Text("Add")
                    }
                }
                labelError?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                }
                if (prefs.labels.isEmpty()) {
                    Text(
                        "No labels yet. Add one to organize notes offline.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        prefs.labels.forEach { label ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                    .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    label,
                                    Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                IconButton({ renameTarget = label; renameInput = label }) {
                                    Icon(Icons.Default.Edit, "Rename $label", Modifier.size(20.dp))
                                }
                                IconButton({ deleteTarget = label }) {
                                    Icon(Icons.Default.Delete, "Delete $label", Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }
            }

            // Notifications
            SettingsSection(title = "Notifications", icon = Icons.Default.Notifications) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Reminder notifications", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Local device alerts only (no cloud or internet).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = prefs.notificationsEnabled,
                        onCheckedChange = { enabled ->
                            prefs.updateNotificationsEnabled(enabled)
                            app.reminders.rescheduleAll(enabled)
                        }
                    )
                }
                if (!hasNotifPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                }
                                context.startActivity(intent)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Allow notifications in System Settings")
                    }
                }
            }

            // App Info
            SettingsSection(title = "About Arenote", icon = Icons.Default.Info) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(
                        color = Color(0xFFF5B83D),
                        shape = RoundedCornerShape(12.dp, 12.dp, 4.dp, 12.dp)
                    ) {
                        Text(
                            "A",
                            Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            color = Color(0xFF241A00),
                            fontFamily = FontFamily.Serif,
                            style = MaterialTheme.typography.headlineSmall
                        )
                    }
                    Column {
                        Text("Arenote", fontFamily = FontFamily.Serif, style = MaterialTheme.typography.titleLarge)
                        Text(
                            "Version $versionName • Offline & private",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Text(
                    "All notes, checklists, images, drawings, labels, and reminders stay locally on your device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    renameTarget?.let { oldName ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename label") },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    singleLine = true,
                    placeholder = { Text("Label name") }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (prefs.renameGlobalLabel(oldName, renameInput)) {
                            renameTarget = null
                        }
                    },
                    enabled = renameInput.isNotBlank()
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton({ renameTarget = null }) { Text("Cancel") }
            }
        )
    }

    deleteTarget?.let { label ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete \"$label\"?") },
            text = { Text("The label will be removed from all notes. Your notes will not be deleted.") },
            confirmButton = {
                TextButton(onClick = {
                    prefs.deleteGlobalLabel(label)
                    deleteTarget = null
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton({ deleteTarget = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SettingsSection(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    content: @Composable ColumnScope.() -> Unit
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        ),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(icon, null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            content()
        }
    }
}
