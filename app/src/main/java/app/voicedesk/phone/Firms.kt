// SPDX-FileCopyrightText: 2026 communing
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.voicedesk.phone

import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** „Meine Firmen“: Betriebe, deren QR-Code gescannt wurde. Eigene Ablage, damit sie bleiben, wenn jemand seinen Arbeitsplatz trennt. */
object Firms {
    data class Firm(val server: String, val token: String, val name: String, val look: String, val version: Int)

    private fun prefs(context: Context) = context.getSharedPreferences("firmen", Context.MODE_PRIVATE)

    fun list(context: Context): List<Firm> = runCatching { JSONArray(prefs(context).getString("liste", "[]")).objects() }.getOrDefault(emptyList())
        .map { Firm(it.text("server"), it.text("token"), it.text("name"), it.text("look"), it.optInt("version")) }

    fun keep(context: Context, firm: Firm) = write(context, list(context).let { all -> if (all.any { it.server == firm.server && it.token == firm.token }) all.map { if (it.server == firm.server && it.token == firm.token) firm else it } else all + firm })
    fun drop(context: Context, firm: Firm) = write(context, list(context).filterNot { it.server == firm.server && it.token == firm.token })
    private fun write(context: Context, all: List<Firm>) = prefs(context).edit().putString("liste", JSONArray(all.map { JSONObject().put("server", it.server).put("token", it.token).put("name", it.name).put("look", it.look).put("version", it.version) }).toString()).apply()

    /** Zufällige Kennung dieses Handys, damit ein Betrieb einen Störer sperren kann. Jeder Betrieb sieht davon eine andere Prüfsumme. */
    fun device(context: Context): String = prefs(context).getString("kennung", null) ?: UUID.randomUUID().toString().also { prefs(context).edit().putString("kennung", it).apply() }
    var Context.guestName: String
        get() = prefs(this).getString("name", "").orEmpty()
        set(v) = prefs(this).edit().putString("name", v.trim().take(40)).apply()

    /** https://<betrieb>/firma#<zeichen> */
    fun read(text: String): Firm? {
        val link = Uri.parse(text.trim())
        val token = link.fragment.orEmpty()
        if (link.scheme != "https" || link.path != "/firma" || !Regex("[A-Za-z0-9_-]{16,40}").matches(token)) return null
        return Api.clean("https://${link.host}" + if (link.port > 0) ":${link.port}" else "")?.let { Firm(it, token, "", "", 0) }
    }
}

private fun icon(name: String): ImageVector = when (name) {
    "people" -> Icons.Filled.Person; "tools" -> Icons.Filled.Build; "calendar", "clock" -> Icons.Filled.DateRange; "message" -> Icons.Filled.Email; "alert" -> Icons.Filled.Warning
    "money", "truck" -> Icons.Filled.ShoppingCart; "home" -> Icons.Filled.Home; "heart" -> Icons.Filled.Favorite; "info" -> Icons.Filled.Info; else -> Icons.Filled.Call
}

@Composable
private fun Logo(firm: Firms.Firm, size: Int = 48) {
    var image by remember(firm.look, firm.version) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(firm.look, firm.version) { if (firm.look.isNotEmpty()) image = withContext(Dispatchers.IO) { runCatching { Api.image("${firm.server}/api/app/look/${firm.look}/icon-192.png?v=${firm.version}")?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }.getOrNull() } }
    Surface(Modifier.size(size.dp).clip(RoundedCornerShape(12.dp)), color = MaterialTheme.colorScheme.primaryContainer) {
        image?.let { Image(it, null) } ?: Box(Modifier.fillMaxSize(), Alignment.Center) { Text(firm.name.take(1).uppercase(), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onPrimaryContainer) }
    }
}

/** Liste der Betriebe. [work] = zurück zum Arbeitsplatz bzw. ihn verbinden. */
@Composable
fun FirmsPage(host: MainActivity, workLabel: String, work: () -> Unit) {
    var round by remember { mutableStateOf(0) }
    val all = remember(round, host.firm) { Firms.list(host) }
    val open = host.firm
    if (NetCall.state != NetCall.State.IDLE) { NetTalk(); return }
    if (open != null) { FirmPage(host, open) { host.firm = null; round++ }; return }
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(12.dp)) {
        Text(t("Meine Firmen", "My companies"), style = MaterialTheme.typography.headlineMedium)
        if (all.isEmpty()) Text(t("Scannen Sie den QR-Code eines Betriebs. Dann haben Sie ihn hier immer griffbereit.", "Scan the QR code of a business. Then you always have it at hand here."))
        all.forEach { f -> Tile({ host.firm = f }) { Logo(f); Text(f.name.ifEmpty { f.server.removePrefix("https://") }, Modifier.weight(1f), fontWeight = FontWeight.Medium); Text("›", style = MaterialTheme.typography.headlineSmall) } }
        Button({ host.scanCode() }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(t("QR-Code scannen", "Scan QR code")) }
        if (host.problem.isNotEmpty()) Text(host.problem, color = MaterialTheme.colorScheme.error)
        TextButton(work) { Text(workLabel) }
        LicenseLink()
    }
}

@Composable
private fun Tile(onClick: () -> Unit, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) =
    Surface(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick), color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 1.dp) { Row(Modifier.padding(14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically, content) }

@Composable
private fun FirmPage(host: MainActivity, firm: Firms.Firm, close: () -> Unit) {
    val page = load("firma${firm.server}${firm.token}", 300_000) { JSONObject(Api.guest(firm.server, "GET", "/firm", firm.token)) }
    var path by rememberSaveable { mutableStateOf(listOf<String>()) }
    var open by rememberSaveable { mutableStateOf("") }
    var remove by remember { mutableStateOf(false) }
    val d = page.data
    LaunchedEffect(d) { if (d != null) Firms.keep(host, firm.copy(name = d.text("name"), look = d.text("look"), version = d.optInt("version"))) }
    var items = d?.items("items").orEmpty()
    val trail = mutableListOf<JSONObject>()
    for (id in path) { val m = items.firstOrNull { it.text("id") == id } ?: break; trail += m; items = m.items("items") }
    val item = items.firstOrNull { it.text("id") == open }
    val back = { if (item != null) open = "" else if (path.isNotEmpty()) path = path.dropLast(1) else close() }
    BackHandler(onBack = back)
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp), Arrangement.spacedBy(12.dp)) {
        TextButton(back) { Text("‹ " + if (item != null) trail.lastOrNull()?.text("label") ?: t("Übersicht", "Overview") else if (path.isNotEmpty()) trail.dropLast(1).lastOrNull()?.text("label") ?: t("Übersicht", "Overview") else t("Meine Firmen", "My companies")) }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Logo(firm.copy(name = d?.text("name") ?: firm.name, look = d?.text("look") ?: firm.look, version = d?.optInt("version") ?: firm.version), 56)
            Column { Text(d?.text("name") ?: firm.name, style = MaterialTheme.typography.headlineSmall); if (!d?.text("note").isNullOrEmpty()) Text(d!!.text("note"), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (page.error.isNotEmpty()) Text(page.error, color = MaterialTheme.colorScheme.error)
        if (item != null) Offer(host, firm, item)
        else items.forEach { x ->
            Tile({ when (x.text("kind")) { "menu" -> path = path + x.text("id"); "link" -> x.text("url").takeIf { it.startsWith("https://") }?.let { host.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) }; else -> { NetCall.notice = ""; open = x.text("id") } } }) {
                Icon(icon(x.text("icon")), null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) { Text(x.text("label"), fontWeight = FontWeight.Medium); val line = if (x.optBoolean("open", true)) x.text("note") else t("Gerade geschlossen", "Closed right now"); if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Text(if (x.text("kind") == "link") "↗" else "›", style = MaterialTheme.typography.headlineSmall)
            }
        }
        if (item == null && path.isEmpty()) TextButton({ remove = true }) { Text(t("Aus „Meine Firmen“ entfernen", "Remove from “My companies”"), color = MaterialTheme.colorScheme.error) }
    }
    if (remove) AlertDialog({ remove = false }, title = { Text(t("Firma entfernen?", "Remove company?")) }, text = { Text(t("Mit dem QR-Code können Sie sie jederzeit wieder hinzufügen.", "You can add it again any time with the QR code.")) },
        confirmButton = { TextButton({ remove = false; Firms.drop(host, firm); close() }) { Text(t("Entfernen", "Remove")) } }, dismissButton = { TextButton({ remove = false }) { Text(t("Abbrechen", "Cancel")) } })
}

@Composable
private fun Offer(host: MainActivity, firm: Firms.Firm, x: JSONObject) {
    var name by rememberSaveable { mutableStateOf(with(Firms) { host.guestName }) }
    var number by rememberSaveable { mutableStateOf("") }
    var text by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var done by rememberSaveable { mutableStateOf("") }
    val work = work { error = it }
    val body = { JSONObject().put("item", x.text("id")).put("name", name.trim()).put("device", Firms.device(host)) }
    val nameField = @Composable { OutlinedTextField(name, { name = it.take(40); with(Firms) { host.guestName = it } }, Modifier.fillMaxWidth(), label = { Text(t("Ihr Name", "Your name")) }, singleLine = true) }
    Text(x.text("label"), style = MaterialTheme.typography.titleLarge)
    if (x.text("note").isNotEmpty()) Text(x.text("note"), color = MaterialTheme.colorScheme.onSurfaceVariant)
    when (x.text("kind")) {
        "info" -> Text(x.text("text"))
        "call" -> {
            val isOpen = x.optBoolean("open", true)
            if (!isOpen) Text(t("Gerade geschlossen", "Closed right now"), color = warn())
            val normal = x.text("number")
            if (normal.isNotEmpty()) Button({ host.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", normal, null))) }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(t("Anrufen: ", "Call: ") + normal) }
            if (x.optBoolean("internet") && isOpen) {
                Text(t("Oder kostenlos übers Internet, zum Beispiel im WLAN:", "Or free of charge via the internet, for example on Wi-Fi:"))
                nameField()
                OutlinedButton({ host.need(Manifest.permission.RECORD_AUDIO) { val b = body(); NetCall.start(host, firm.server, x.text("label")) { JSONObject(Api.guest(firm.server, "POST", "/firm/call", firm.token, b)).getString("session") } } }, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = name.isNotBlank()) { Text(t("Übers Internet anrufen", "Call via the internet")) }
            }
            if (NetCall.notice.isNotEmpty()) Text(NetCall.notice)
        }
        "message" -> if (done.isNotEmpty()) {
            Text(t("✓ Angekommen. Der Betrieb meldet sich bei Ihnen.", "✓ Received. The business will get back to you."))
            if (done.startsWith("https://")) Button({ host.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(done))) }, Modifier.fillMaxWidth()) { Text(t("Fotos dazu schicken", "Send photos with it")) }
        } else {
            nameField()
            OutlinedTextField(number, { number = it }, Modifier.fillMaxWidth(), label = { Text(t("Ihre Rufnummer", "Your phone number")) }, singleLine = true, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone))
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text(t("Worum geht es?", "What is it about?")) }, minLines = 4)
            if (x.optBoolean("photos")) Text(t("Fotos können Sie im nächsten Schritt dazu schicken.", "You can send photos in the next step."), style = MaterialTheme.typography.bodySmall)
            Button({ var link = ""; work({ link = JSONObject(Api.guest(firm.server, "POST", "/firm/message", firm.token, body().put("number", number).put("text", text))).text("upload") }) { done = link.ifEmpty { "ok" } } }, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = name.isNotBlank() && text.isNotBlank()) { Text(t("Absenden", "Send")) }
        }
    }
    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
}

@Composable
private fun NetTalk() {
    var keys by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) { while (true) { now = SystemClock.elapsedRealtime(); delay(500) } }
    val s = (now - NetCall.since).coerceAtLeast(0) / 1000
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
        Column(Modifier.fillMaxWidth().padding(top = 48.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
            Text(when (NetCall.state) { NetCall.State.LIVE -> "%d:%02d".format(s / 60, s % 60); NetCall.State.RINGING -> t("Es klingelt …", "Ringing …"); else -> t("Wird verbunden …", "Connecting …") }, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(NetCall.title, style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
            if (NetCall.notice.isNotEmpty()) Text(NetCall.notice)
        }
        if (keys) Keys(compact = true) { NetCall.key(it.toString()) }
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                listOf(Triple(t("Stumm", "Mute"), NetCall.muted) { NetCall.muted = !NetCall.muted }, Triple(t("Tasten", "Keypad"), keys) { keys = !keys }, Triple(t("Laut", "Speaker"), NetCall.speaker) { NetCall.toggleSpeaker() }).forEach { (label, on, tap) ->
                    if (on) Button(tap, Modifier.weight(1f).heightIn(min = 52.dp)) { Text("✓ $label") } else OutlinedButton(tap, Modifier.weight(1f).heightIn(min = 52.dp)) { Text(label) }
                }
            }
            Button({ NetCall.hangUp() }, Modifier.fillMaxWidth().heightIn(min = 68.dp), colors = ButtonDefaults.buttonColors(containerColor = Drop, contentColor = Color.White)) { Text(t("Auflegen", "Hang up"), style = MaterialTheme.typography.titleMedium) }
        }
    }
}
