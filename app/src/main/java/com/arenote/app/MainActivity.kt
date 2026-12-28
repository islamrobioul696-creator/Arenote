package com.arenote.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument

class MainActivity : ComponentActivity() {
    private var pendingNote by mutableStateOf<Pair<Long, Boolean>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        readLaunchIntent(intent)
        val app = application as App

        setContent {
            val systemDark = isSystemInDarkTheme()
            val darkTheme = when (app.prefs.themeMode) {
                THEME_LIGHT -> false
                THEME_DARK -> true
                else -> systemDark
            }
            val colors = if (darkTheme) {
                darkColorScheme(
                    primary = Color(0xFFC3BEFF),
                    background = Color(0xFF14131C),
                    surface = Color(0xFF14131C),
                    surfaceVariant = Color(0xFF262435),
                    onSurface = Color(0xFFF1EFFA),
                    onSurfaceVariant = Color(0xFFB7B3C9)
                )
            } else {
                lightColorScheme(
                    primary = Color(0xFF3B3486),
                    background = Color(0xFFF7F7FC),
                    surface = Color(0xFFF7F7FC),
                    surfaceVariant = Color(0xFFEBEAF4),
                    primaryContainer = Color(0xFFF5B83D),
                    onPrimaryContainer = Color(0xFF241A00)
                )
            }

            CompositionLocalProvider(LocalDarkTheme provides darkTheme) {
                MaterialTheme(colorScheme = colors) {
                    val nav = rememberNavController()

                    // Handle notification tap opening the exact note
                    LaunchedEffect(pendingNote) {
                        val target = pendingNote ?: return@LaunchedEffect
                        pendingNote = null
                        nav.navigate("edit/${target.first}/${target.second}") {
                            launchSingleTop = true
                        }
                    }

                    NavHost(nav, "home") {
                        composable("home") {
                            Home(
                                open = { id, check ->
                                    nav.navigate("edit/$id/$check") { launchSingleTop = true }
                                },
                                openSettings = {
                                    nav.navigate("settings") { launchSingleTop = true }
                                }
                            )
                        }
                        composable(
                            "edit/{id}/{check}",
                            listOf(
                                navArgument("id") { type = NavType.LongType },
                                navArgument("check") { type = NavType.BoolType }
                            )
                        ) {
                            Editor { nav.popBackStack("home", false) }
                        }
                        composable("settings") {
                            SettingsScreen { nav.popBackStack("home", false) }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readLaunchIntent(intent)
    }

    private fun readLaunchIntent(intent: Intent?) {
        val noteId = intent?.getLongExtra(EXTRA_OPEN_NOTE_ID, -1L) ?: -1L
        if (noteId > 0L) {
            val isChecklist = intent?.getBooleanExtra(EXTRA_OPEN_NOTE_CHECK, false) ?: false
            pendingNote = noteId to isChecklist
            intent?.removeExtra(EXTRA_OPEN_NOTE_ID)
        }
    }
}
