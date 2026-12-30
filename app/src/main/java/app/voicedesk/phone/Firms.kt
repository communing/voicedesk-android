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
import android.os.Build
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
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
    @Synchronized
    fun device(context: Context): String = prefs(context).getString("kennung", null) ?: UUID.randomUUID().toString().also { prefs(context).edit().putString("kennung", it).apply() }
    var Context.guestName: String
        get() = prefs(this).getString("name", "").orEmpty()
        set(v) = prefs(this).edit().putString("name", v.trim().take(40)).apply()

    data class Link(val firm: Firm, val claim: String?)
    private val code = Regex("[A-Za-z0-9_-]{16,40}")

    /** Firmenlink vom QR-Code oder vom Knopf im Browser. Der Übernahmecode bleibt nur im Speicher. */
    fun read(text: String): Link? {
        val link = runCatching { java.net.URI(text.trim()) }.getOrNull() ?: return null
        val server: java.net.URI
        val token: String
        val claim: String?
        when (link.scheme) {
            "https" -> {
                if (link.rawPath != "/firma" || link.rawQuery != null) return null
                val parts = link.rawFragment?.split("&handy=", limit = 2) ?: return null
                token = parts.first()
                claim = parts.getOrNull(1)
                server = link
            }
            "voicedesk-app" -> {
                if (link.rawAuthority != "firma" || link.rawPath.isNotEmpty() || link.rawFragment != null) return null
                val uri = Uri.parse(link.toString())
                val address = uri.getQueryParameters("server").singleOrNull() ?: return null
                server = runCatching { java.net.URI(address) }.getOrNull() ?: return null
                if (server.rawPath !in listOf("", "/") || server.rawQuery != null || server.rawFragment != null) return null
                token = uri.getQueryParameters("code").singleOrNull() ?: return null
                val codes = uri.getQueryParameters("handy")
                if (codes.size > 1) return null
                claim = codes.singleOrNull()
            }
            else -> return null
        }
        if (!code.matches(token) || (claim != null && !code.matches(claim))) return null
        if (server.scheme != "https" || server.host.isNullOrEmpty() || server.rawUserInfo != null ||
            server.rawAuthority.endsWith(":") || (server.port != -1 && server.port !in 1..65535)) return null
        return Api.clean("https://${server.rawAuthority}")?.let { Link(Firm(it, token, "", "", 0), claim) }
    }

    fun cases(context: Context, firm: Firm, path: String = "", body: JSONObject? = null): String =
        Api.guest(firm.server, if (body == null) "GET" else "POST", "/firm/cases$path", firm.token, body, device(context))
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
    if (open != null) { key(open.server, open.token) { FirmPage(host, open) { host.firm = null; round++ } }; return }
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
    Surface(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClick = onClick), color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 1.dp) { Row(Modifier.padding(14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically, content) }

@Composable
private fun FirmPage(host: MainActivity, firm: Firms.Firm, close: () -> Unit) {
    val page = load("firma${firm.server}${firm.token}", 300_000) { JSONObject(Api.guest(firm.server, "GET", "/firm", firm.token)) }
    var path by rememberSaveable { mutableStateOf(listOf<String>()) }
    var open by rememberSaveable { mutableStateOf("") }
    var showCases by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf("") }
    val lifecycle by host.lifecycle.currentStateFlow.collectAsState()
    val cases = load(host.claims, 60_000, active = lifecycle.isAtLeast(Lifecycle.State.STARTED)) {
        try { JSONObject(Firms.cases(host, firm)) } catch (e: Api.Refused) {
            if (e.status == 404 || e.status == 405) JSONObject() else throw e
        }
    }
    val requests = cases.data?.items("items").orEmpty()
    val current = requests.firstOrNull { it.text("case") == selected }
    LaunchedEffect(cases.data) {
        if (cases.data != null && current == null) selected = ""
    }
    var seenError by remember(selected) { mutableStateOf("") }
    val markSeen = work { seenError = it }
    val fresh = current?.optBoolean("fresh") == true
    LaunchedEffect(selected, fresh) {
        if (fresh) {
            val path = "/${Uri.encode(selected)}/seen"
            markSeen({ Firms.cases(host, firm, path, JSONObject()) }) { cases.again() }
        }
    }
    val serverKey = cases.data?.optJSONObject("push")?.text("key").orEmpty()
    LaunchedEffect(serverKey) { if (serverKey.isNotEmpty() && FirmPush.on(host, firm)) FirmPush.enable(host, firm, serverKey) }
    var remove by remember { mutableStateOf(false) }
    val d = page.data
    LaunchedEffect(d) { if (d != null) Firms.keep(host, firm.copy(name = d.text("name"), look = d.text("look"), version = d.optInt("version"))) }
    var items = d?.items("items").orEmpty()
    val trail = mutableListOf<JSONObject>()
    for (id in path) { val m = items.firstOrNull { it.text("id") == id } ?: break; trail += m; items = m.items("items") }
    val item = items.firstOrNull { it.text("id") == open }
    val overview = t("Übersicht", "Overview")
    val backLabel = when {
        selected.isNotEmpty() -> t("Meine Anliegen", "My requests")
        showCases -> overview
        item != null -> trail.lastOrNull()?.text("label") ?: overview
        path.isNotEmpty() -> trail.dropLast(1).lastOrNull()?.text("label") ?: overview
        else -> t("Meine Firmen", "My companies")
    }
    val back = {
        when {
            selected.isNotEmpty() -> selected = ""
            showCases -> showCases = false
            item != null -> open = ""
            path.isNotEmpty() -> path = path.dropLast(1)
            else -> close()
        }
    }
    BackHandler(onBack = back)
    val scroll = key(path, open, showCases, selected) { rememberScrollState() }
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(scroll).padding(20.dp), Arrangement.spacedBy(12.dp)) {
        TextButton(back) { Text("‹ $backLabel") }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Logo(firm.copy(name = d?.text("name") ?: firm.name, look = d?.text("look") ?: firm.look, version = d?.optInt("version") ?: firm.version), 56)
            Column { Text(d?.text("name") ?: firm.name, style = MaterialTheme.typography.headlineSmall); if (!d?.text("note").isNullOrEmpty()) Text(d!!.text("note"), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (page.error.isNotEmpty()) Text(page.error, color = MaterialTheme.colorScheme.error)
        if (seenError.isNotEmpty()) Text(seenError, color = MaterialTheme.colorScheme.error)
        if (cases.error.isNotEmpty()) Text(cases.error, color = MaterialTheme.colorScheme.error)
        val push = cases.data?.optJSONObject("push")
        if (push != null && requests.isNotEmpty() && (showCases && selected.isEmpty())) PushSwitch(host, firm, push.text("key"))
        if (showCases) {
            if (selected.isEmpty()) {
                Text(t("Meine Anliegen", "My requests"), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                if (requests.isEmpty() && cases.data != null) Text(t("Noch keine Anliegen. Sobald Sie etwas abgeschickt haben, sehen Sie hier, wie weit es ist.", "No requests yet. Once you have sent something, you can see its status here."))
                requests.forEach { request ->
                    Tile({ selected = request.text("case") }) {
                        Column {
                            Text(request.text("title"), fontWeight = FontWeight.Medium)
                            Text(stage(request))
                            parseUtc(request.text("created_at"))?.let { Text(it.format(day)) }
                            Fresh(request.optBoolean("fresh"))
                        }
                    }
                }
            } else if (current != null) key(selected) { Case(host, firm, d?.text("name") ?: firm.name, current) { cases.again() } }
        } else if (item != null) Offer(host, firm, item, cases.data?.has("items") == true) { cases.again() }
        else {
            // mit Anliegen ganz oben, ohne steht es unter den Angeboten: So findet man es vorher, ohne dass es im Weg ist
            if (path.isEmpty() && requests.isNotEmpty()) CasesTile(requests) { showCases = true }
            items.forEach { x ->
                Tile({ when (x.text("kind")) { "menu" -> path = path + x.text("id"); "link" -> x.text("url").takeIf { it.startsWith("https://") }?.let { host.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) }; else -> { NetCall.notice = ""; open = x.text("id") } } }) {
                    Icon(icon(x.text("icon")), null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f)) { Text(x.text("label"), fontWeight = FontWeight.Medium); val line = if (x.optBoolean("open", true)) x.text("note") else t("Gerade geschlossen", "Closed right now"); if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Text(if (x.text("kind") == "link") "↗" else "›", style = MaterialTheme.typography.headlineSmall)
                }
            }
            if (path.isEmpty() && requests.isEmpty() && cases.data?.has("items") == true && hasMessage(items)) CasesTile(requests) { showCases = true }
        }
        if (!showCases && item == null && path.isEmpty()) TextButton({ remove = true }) { Text(t("Aus „Meine Firmen“ entfernen", "Remove from “My companies”"), color = MaterialTheme.colorScheme.error) }
    }
    if (remove) AlertDialog({ remove = false }, title = { Text(t("Firma entfernen?", "Remove company?")) }, text = { Text(t("Mit dem QR-Code können Sie sie jederzeit wieder hinzufügen.", "You can add it again any time with the QR code.")) },
        confirmButton = { TextButton({ remove = false; FirmPush.disable(host, firm); Firms.drop(host, firm); close() }) { Text(t("Entfernen", "Remove")) } }, dismissButton = { TextButton({ remove = false }) { Text(t("Abbrechen", "Cancel")) } })
}

private fun hasMessage(items: List<JSONObject>): Boolean = items.any { it.text("kind") == "message" || hasMessage(it.items("items")) }

@Composable
private fun CasesTile(requests: List<JSONObject>, open: () -> Unit) = Tile(open) {
    Column {
        Text(t("Meine Anliegen", "My requests"), style = MaterialTheme.typography.titleLarge)
        val count = requests.count { it.text("stage") != "done" }
        Text(if (requests.isEmpty()) t("Noch keine Anliegen", "No requests yet") else t("$count offen", "$count open"))
        Fresh(requests.any { it.optBoolean("fresh") })
    }
}

private val day = DateTimeFormatter.ofPattern("dd.MM.yyyy")
private val clock = DateTimeFormatter.ofPattern("HH:mm")

private fun stage(request: JSONObject) = t(request.text("state"), when (request.text("stage")) {
    "new" -> "Received"
    "working" -> "In progress"
    "waiting" -> "Waiting for you"
    "done" -> "Done"
    else -> request.text("state")
})

@Composable
private fun Fresh(fresh: Boolean) {
    if (fresh) Text(t("Neu", "New"), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun Case(host: MainActivity, firm: Firms.Firm, company: String, request: JSONObject, refresh: () -> Unit) {
    val path = "/" + Uri.encode(request.text("case"))
    var reply by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val work = work { busy = false; error = it }
    Text(request.text("title"), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
    Text(stage(request), style = MaterialTheme.typography.headlineMedium)
    if (request.text("say").isNotEmpty()) Text(request.text("say"))
    if (request.text("stage") == "done") Text(t("Erledigt. Wenn noch etwas ist, schreiben Sie einfach.", "Done. If you need anything else, just write to us."))
    request.items("entries").forEach { entry ->
        val own = entry.text("by") == "customer"
        Box(Modifier.fillMaxWidth().padding(start = if (own) 16.dp else 0.dp, end = if (own) 0.dp else 16.dp), contentAlignment = if (own) Alignment.CenterEnd else Alignment.CenterStart) {
            Surface(shape = RoundedCornerShape(12.dp), color = if (own) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.semantics(mergeDescendants = true) {}.padding(12.dp)) {
                    val author = if (own) t("Sie", "You") else company.ifBlank { t("Betrieb", "Business") }
                    val time = parseUtc(entry.text("at"))?.format(clock)
                    Text(listOfNotNull(author, time).joinToString(" · "), fontWeight = FontWeight.Medium)
                    if (entry.text("text").isNotEmpty()) Text(entry.text("text"))
                    if (entry.text("file").isNotEmpty()) Text(t("Datei: ", "File: ") + entry.text("file"))
                }
            }
        }
    }
    OutlinedTextField(reply, { reply = it }, Modifier.fillMaxWidth(), enabled = !busy, label = { Text(t("Antworten", "Reply")) })
    Button({
        busy = true
        val body = JSONObject().put("text", reply.trim())
        work({ Firms.cases(host, firm, "$path/message", body) }) { reply = ""; refresh() }
    }, Modifier.fillMaxWidth(), enabled = !busy && reply.isNotBlank()) { Text(t("Senden", "Send")) }
    if (request.optBoolean("photos")) OutlinedButton({
        busy = true
        var upload = ""
        work({ upload = JSONObject(Firms.cases(host, firm, "$path/upload", JSONObject())).text("upload") }) {
            val url = Uri.parse(upload)
            if (url.scheme == "https" && !url.host.isNullOrBlank()) host.startActivity(Intent(Intent.ACTION_VIEW, url))
            else error = t("Der Upload-Link ist ungültig.", "The upload link is invalid.")
        }
    }, Modifier.fillMaxWidth(), enabled = !busy) { Text(t("Fotos oder Unterlagen schicken", "Send photos or documents")) }
    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
}

/** Neuigkeiten und Rückrufe: aus, bis der Kunde es hier einschaltet. */
@Composable
private fun PushSwitch(host: MainActivity, firm: Firms.Firm, key: String) {
    var on by remember { mutableStateOf(FirmPush.on(host, firm)) }
    val change = { want: Boolean ->
        if (!want) { FirmPush.disable(host, firm); on = false }
        else {
            val start = { FirmPush.enable(host, firm, key); on = true }
            if (Build.VERSION.SDK_INT >= 33) host.need("android.permission.POST_NOTIFICATIONS") { start() } else start()
        }
    }
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = change).padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(t("Neuigkeiten und Rückrufe hier bekommen", "Get news and callbacks here"), fontWeight = FontWeight.Medium)
            Text(t("Der Betrieb ruft Sie dann kostenlos übers Internet zurück. Sonst nimmt er Ihre Rufnummer.", "The business then calls you back free of charge via the internet. Otherwise it uses your phone number."), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        androidx.compose.material3.Switch(on, null)
    }
}

@Composable
private fun Offer(host: MainActivity, firm: Firms.Firm, x: JSONObject, tracksCases: Boolean, sent: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(with(Firms) { host.guestName }) }
    var number by rememberSaveable { mutableStateOf("") }
    var text by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var done by rememberSaveable { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    val work = work { sending = false; error = it }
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
            if (tracksCases) Text(t("Den Stand sehen Sie unter „Meine Anliegen“.", "You can check the status under “My requests”."))
            if (done.startsWith("https://")) Button({ host.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(done))) }, Modifier.fillMaxWidth()) { Text(t("Fotos dazu schicken", "Send photos with it")) }
        } else {
            nameField()
            OutlinedTextField(number, { number = it }, Modifier.fillMaxWidth(), label = { Text(t("Ihre Rufnummer", "Your phone number")) }, singleLine = true, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone))
            val questions = x.items("questions")
            var answers by rememberSaveable { mutableStateOf(mapOf<String, String>()) }
            if (questions.any { it.optBoolean("required") }) Text(t("* bitte ausfüllen", "* required"))
            questions.forEach { question ->
                val id = question.text("id")
                key(id) { Question(question, answers[id].orEmpty()) { answers = answers + (id to it) } }
            }
            val filled = questions.mapNotNull { q ->
                val id = q.text("id")
                answers[id]?.takeIf { it.isNotBlank() && (q.text("type") != "choice" || it in options(q)) }?.let { id to it }
            }.toMap()
            val ready = name.isNotBlank() && questions.all { !it.optBoolean("required") || it.text("id") in filled } && (text.isNotBlank() || filled.isNotEmpty())
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text(if (questions.isEmpty()) t("Worum geht es?", "What is it about?") else t("Noch etwas?", "Anything else?")) }, minLines = 4)
            if (x.optBoolean("photos")) Text(t("Fotos können Sie im nächsten Schritt dazu schicken.", "You can send photos in the next step."), style = MaterialTheme.typography.bodySmall)
            Button({
                sending = true
                val message = body().put("number", number).put("text", text)
                if (questions.isNotEmpty()) message.put("answers", JSONObject(filled))
                var link = ""
                work({ link = JSONObject(Api.guest(firm.server, "POST", "/firm/message", firm.token, message)).text("upload") }) { done = link.ifEmpty { "ok" }; sent() }
            }, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = !sending && ready) { Text(t("Absenden", "Send")) }
        }
    }
    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
}

private fun options(question: JSONObject) = question.optJSONArray("options")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()

@Composable
private fun Question(question: JSONObject, value: String, change: (String) -> Unit) {
    val label = question.text("label") + if (question.optBoolean("required")) " *" else ""
    when (question.text("type")) {
        "choice", "yesno" -> {
            Text(label, fontWeight = FontWeight.Medium)
            val yesNo = question.text("type") == "yesno"
            (if (yesNo) listOf("Ja", "Nein") else options(question)).forEach { option ->
                val caption = if (!yesNo) option else if (option == "Ja") t("Ja", "Yes") else t("Nein", "No")
                FilterChip(value == option, { change(if (value == option) "" else option) }, { Text(caption) }, Modifier.fillMaxWidth().semantics { contentDescription = "$label, $caption" })
            }
        }
        "date" -> {
            var pick by rememberSaveable { mutableStateOf(false) }
            val date = value.takeIf { it.isNotEmpty() }?.let { LocalDate.parse(it) }
            OutlinedButton({ pick = true }, Modifier.fillMaxWidth()) { Text("$label\n" + (date?.format(day) ?: t("Datum wählen", "Choose date"))) }
            if (pick) QuestionDate(date, label, { pick = false }) { change(it?.toString().orEmpty()); pick = false }
        }
        else -> {
            val short = question.text("type") != "long"
            Text(label, Modifier.clearAndSetSemantics {}, fontWeight = FontWeight.Medium)
            OutlinedTextField(value, change, Modifier.fillMaxWidth().semantics { contentDescription = label }, singleLine = short, minLines = if (short) 1 else 3)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuestionDate(date: LocalDate?, label: String, close: () -> Unit, choose: (LocalDate?) -> Unit) {
    Dialog(close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth().padding(horizontal = 8.dp), shape = RoundedCornerShape(16.dp)) {
            BoxWithConstraints {
                val compact = maxWidth < 360.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
                val state = rememberDatePickerState(initialSelectedDateMillis = date?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
                    initialDisplayMode = if (compact) DisplayMode.Input else DisplayMode.Picker)
                Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
                    Text(label, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.titleMedium)
                    DatePicker(state, title = null, headline = null, showModeToggle = !compact)
                    TextButton({ state.selectedDateMillis?.let { choose(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) } }, Modifier.fillMaxWidth(), enabled = state.selectedDateMillis != null) { Text(t("Übernehmen", "Select")) }
                    if (date != null) TextButton({ choose(null) }, Modifier.fillMaxWidth()) { Text(t("Datum entfernen", "Clear date")) }
                    TextButton(close, Modifier.fillMaxWidth()) { Text(t("Abbrechen", "Cancel")) }
                }
            }
        }
    }
}

@Composable
internal fun NetTalk() {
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
