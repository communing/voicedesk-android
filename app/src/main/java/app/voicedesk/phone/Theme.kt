// SPDX-FileCopyrightText: 2026 communing
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.voicedesk.phone

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Farben wie in VoiceDesk: Indigo führt, Grün nimmt an, Rot legt auf
private val light = lightColorScheme(
    primary = Color(0xFF4338CA), onPrimary = Color.White, primaryContainer = Color(0xFFE0E7FF), onPrimaryContainer = Color(0xFF312E81),
    secondaryContainer = Color(0xFFE0E7FF), onSecondaryContainer = Color(0xFF312E81), background = Color(0xFFF8FAFC), onBackground = Color(0xFF0F172A),
    surface = Color(0xFFF8FAFC), onSurface = Color(0xFF0F172A), surfaceVariant = Color(0xFFE2E8F0), onSurfaceVariant = Color(0xFF475569),
    surfaceContainer = Color.White, surfaceContainerHigh = Color.White, surfaceContainerLow = Color.White, outline = Color(0xFF94A3B8), outlineVariant = Color(0xFFE2E8F0), error = Color(0xFFB91C1C),
)
private val dark = darkColorScheme(
    primary = Color(0xFFA5B4FC), onPrimary = Color(0xFF1E1B4B), primaryContainer = Color(0xFF3730A3), onPrimaryContainer = Color(0xFFE0E7FF),
    secondaryContainer = Color(0xFF312E81), onSecondaryContainer = Color(0xFFE0E7FF), background = Color(0xFF0B1120), onBackground = Color(0xFFE2E8F0),
    surface = Color(0xFF0B1120), onSurface = Color(0xFFE2E8F0), surfaceVariant = Color(0xFF1E293B), onSurfaceVariant = Color(0xFFA3B1C6),
    surfaceContainer = Color(0xFF141C2E), surfaceContainerHigh = Color(0xFF1A2438), surfaceContainerLow = Color(0xFF111827), outline = Color(0xFF64748B), outlineVariant = Color(0xFF243047), error = Color(0xFFFCA5A5),
)
val Take = Color(0xFF15803D)
val Drop = Color(0xFFB91C1C)

@Composable
fun VoiceDeskTheme(darkAlways: Boolean = false, content: @Composable () -> Unit) = MaterialTheme(colorScheme = if (darkAlways || isSystemInDarkTheme()) dark else light, content = content)

/** Für Punkte und Hinweise: in beiden Anzeigen gut zu sehen. */
@Composable
fun good() = if (isSystemInDarkTheme()) Color(0xFF4ADE80) else Color(0xFF15803D)

@Composable
fun warn() = if (isSystemInDarkTheme()) Color(0xFFFBBF24) else Color(0xFFB45309)
