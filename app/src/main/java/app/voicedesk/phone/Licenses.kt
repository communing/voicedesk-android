// SPDX-FileCopyrightText: 2026 communing
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.voicedesk.phone

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** Wo der vollständige Quelltext dieser App steht. Wer eine geänderte Fassung weitergibt, trägt hier seine Adresse ein (AGPL, Abschnitt 6). */
const val SOURCE = "https://github.com/communing/voicedesk-android"

/** Lizenzhinweise der App: für alle erreichbar, auch ohne verbundenes Telefon. */
@Composable
fun LicenseLink() {
    var open by remember { mutableStateOf(false) }
    TextButton({ open = true }) { Text(t("Lizenzen und Quelltext", "Licenses and source code")) }
    if (open) Licenses { open = false }
}

@Composable
private fun Licenses(close: () -> Unit) {
    val context = LocalContext.current
    var file by remember { mutableStateOf("") }
    fun web(url: String) { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
    AlertDialog({ if (file.isEmpty()) close() else file = "" }, title = { Text(t("Lizenzen und Quelltext", "Licenses and source code")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                if (file.isNotEmpty()) {
                    val parts = remember(file) { context.assets.open(file).bufferedReader().use { it.readText() }.split("\n\n") }
                    parts.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                } else {
                    Text(t("Diese App ist freie Software. Sie dürfen sie nutzen, untersuchen, ändern und weitergeben, zu den Bedingungen der GNU Affero General Public License, Version 3 oder neuer. Sie kommt ohne jede Gewährleistung.",
                        "This app is free software. You may use, study, change and share it under the terms of the GNU Affero General Public License, version 3 or later. It comes with absolutely no warranty."))
                    Text("Copyright © 2026 communing")
                    TextButton({ web("$SOURCE/tree/v${BuildInfo.number(context)}") }) { Text(t("Quelltext dieser Fassung", "Source code of this version")) }
                    TextButton({ file = "LICENSE.txt" }) { Text(t("Lizenztext der App", "License text of the app")) }
                    Text(t("Der Telefonteil ist das Linphone SDK, © Belledonne Communications, ebenfalls unter der GNU AGPL Version 3. Diese App stammt nicht von Belledonne Communications.",
                        "The phone part is the Linphone SDK, © Belledonne Communications, also under the GNU AGPL version 3. This app is not made by Belledonne Communications."))
                    TextButton({ web("https://github.com/BelledonneCommunications/linphone-sdk/tree/$LINPHONE") }) { Text(t("Quelltext des Linphone SDK", "Source code of the Linphone SDK")) }
                    TextButton({ file = "THIRD_PARTY.txt" }) { Text(t("Weitere Bausteine", "Other components")) }
                }
            }
        },
        confirmButton = { TextButton({ if (file.isEmpty()) close() else file = "" }) { Text(if (file.isEmpty()) t("Schließen", "Close") else t("Zurück", "Back")) } })
}

/** Genutzte Fassung des Linphone SDK, gleich wie in app/build.gradle.kts */
private const val LINPHONE = "5.5.52"
