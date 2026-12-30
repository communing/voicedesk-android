// SPDX-FileCopyrightText: 2026 communing
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.voicedesk.phone

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Etwas am Server ändern: im Hintergrund, Fehler als Text, danach [done]. */
@Composable
fun work(fail: (String) -> Unit): (block: () -> Unit, done: () -> Unit) -> Unit {
    val scope = rememberCoroutineScope()
    return { block, done -> scope.launch { try { withContext(Dispatchers.IO) { block() }; fail(""); done() } catch (e: Exception) { fail(why(e)) } } }
}

@Composable
private fun Small(text: String, modifier: Modifier = Modifier, lines: Int = 1) = Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = lines, overflow = TextOverflow.Ellipsis)

// ── Rückrufe und Termine ─────────────────────────────────────────────────────────────────────────────────────────────

private fun title(f: JSONObject) = f.text("caller_name").ifEmpty { Names.of(number(f)) }.ifEmpty { number(f) }.ifEmpty { t("Unbekannt", "Unknown") }
/** Bestätigte oder übermittelte Nummer, nie eine nur gehörte. */
private fun number(f: JSONObject) = if (f.text("callback_source") == "spoken") f.text("caller_number") else f.text("callback_number").ifEmpty { f.text("caller_number") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FollowupsPage(host: MainActivity, access: Store.Access, firm: Boolean, me: JSONObject?, widen: () -> Boolean) {
    val list = load("followups$firm${host.tick}", 60_000) { access.obj(if (firm) "/followups" else "/station/followups").items("items") }
    var open by remember { mutableStateOf<JSONObject?>(null) }
    LaunchedEffect(list.data, host.place) {            // aus einer Mitteilung: gleich den Vorgang zeigen
        val wanted = host.place?.takeIf { it.first == 1 }?.second ?: return@LaunchedEffect
        val rows = list.data ?: return@LaunchedEffect
        val hit = rows.firstOrNull { it.optInt("id") == wanted }
        if (hit != null) open = hit
        if (hit != null || wanted == 0 || firm || !widen()) host.place = null
    }
    val edit = me?.optJSONObject("areas")?.let { it.optString("followups") == "edit" } ?: true
    Listing(list, t("Nichts offen.", "Nothing open.")) { f ->
        Row(Modifier.fillMaxWidth().clickable { open = f }.padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                if (f.optBoolean("urgent")) Text(t("Dringend", "Urgent"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
                Text(title(f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val date = f.text("starts_at").takeIf { it.isNotEmpty() }?.let { (if (f.text("kind") == "appointment") t("Termin ", "Appointment ") else t("Geplant ", "Planned ")) + whenText(it) }
                if (date != null) Text(date, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                Small(f.text("text").replace("\n", " "), lines = 2)
                Small(listOf(whenText(f.text("created_at")), f.text("case_number")).filter { it.isNotEmpty() }.joinToString(" · "))
            }
            if (number(f).isNotEmpty()) CallButton(title(f)) { host.dial(number(f), title(f)) }
        }
    }
    open?.let { f -> FollowupSheet(host, access, f, firm, edit, me?.optBoolean("photos") == true) { changed -> open = null; if (changed) list.again() } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FollowupSheet(host: MainActivity, access: Store.Access, f: JSONObject, firm: Boolean, edit: Boolean, photos: Boolean, close: (Boolean) -> Unit) {
    var note by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val work = work { error = it }
    val base = (if (firm) "/followups/" else "/station/followups/") + f.optInt("id")
    val wish = f.text("kind") == "appointment" && f.text("source") == "wish" && f.isNull("confirmed_at") && f.isNull("declined_at")
    ModalBottomSheet({ close(false) }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp), Arrangement.spacedBy(12.dp)) {
            Text(title(f), style = MaterialTheme.typography.titleLarge)
            Small(listOf(f.text("case_number"), whenText(f.text("created_at")), f.text("agent_name")).filter { it.isNotEmpty() }.joinToString(" · "))
            if (f.text("text").isNotEmpty()) Text(f.text("text"))
            if (f.text("callback_source") == "spoken" && f.text("callback_number").isNotEmpty()) Text(t("Im Gespräch genannt, bitte prüfen: ", "Mentioned on the call, please check: ") + f.text("callback_number"), color = warn())
            if (number(f).isNotEmpty()) Button({ close(false); host.dial(number(f), title(f)) }, Modifier.fillMaxWidth()) { Text(t("Zurückrufen: ", "Call back: ") + number(f)) }
            if (edit) {
                OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text(t("Notiz", "Note")) }, minLines = 2)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ work({ Api.text(access, "PUT", base, JSONObject().put("note", note)) }) { close(true) } }, Modifier.weight(1f), enabled = note.isNotBlank()) { Text(t("Notiz speichern", "Save note")) }
                    Button({ work({ Api.text(access, "PUT", base, JSONObject().put("stage", "done").apply { if (note.isNotBlank()) put("note", note) }) }) { close(true) } }, Modifier.weight(1f)) { Text(t("Erledigt", "Done")) }
                }
                if (photos) {
                    var state by remember { mutableStateOf("") }
                    val send = { uri: Uri -> state = t("Foto wird geschickt …", "Sending the photo …"); work({ Api.photo(access, "/station/followups/${f.optInt("id")}/photo", Photo.jpeg(host, uri)) }) { state = t("✓ Foto hängt am Vorgang", "✓ Photo is attached to the case") } }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ host.photo(true, send) }, Modifier.weight(1f)) { Text(t("Foto aufnehmen", "Take photo")) }
                        OutlinedButton({ host.photo(false, send) }, Modifier.weight(1f)) { Text(t("Foto auswählen", "Choose photo")) }
                    }
                    if (state.isNotEmpty() && error.isEmpty()) Small(state)
                }
                if (wish && !firm) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ work({ Api.text(access, "POST", "$base/decline", JSONObject()) }) { close(true) } }, Modifier.weight(1f)) { Text(t("Termin ablehnen", "Decline")) }
                    Button({ work({ Api.text(access, "POST", "$base/confirm", JSONObject()) }) { close(true) } }, Modifier.weight(1f)) { Text(t("Termin bestätigen", "Confirm")) }
                }
            }
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        }
    }
}

// ── Mailbox ──────────────────────────────────────────────────────────────────────────────────────────────────────────

@Composable
fun MailboxPage(host: MainActivity, access: Store.Access, firm: Boolean, me: JSONObject?) {
    val boxes = me?.items("mailboxes").orEmpty().associate { it.optInt("id") to it.text("name") }
    val list = load("mail$firm${boxes.keys}${host.tick}", 60_000) {
        if (firm) access.list("/mailboxes/recent") else {
            val own = boxes.flatMap { (id, name) -> access.list("/station/mailboxes/$id/messages").onEach { it.put("mailbox_id", id).put("mailbox_name", name) } }
            (own + runCatching { access.list("/station/mailboxes/assigned") }.getOrDefault(emptyList())).distinctBy { it.optInt("id") }.sortedByDescending { it.text("received_at") }
        }
    }
    var playing by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf("") }
    val player = remember { MediaPlayer() }
    val work = work { error = it }
    val prefix = if (firm) "/mailboxes" else "/station/mailboxes"
    DisposableEffect(Unit) { onDispose { player.release(); File(host.cacheDir, "nachricht.wav").delete() } }
    Column {
        if (error.isNotEmpty()) Text(error, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
        Listing(list, t("Keine Nachrichten.", "No messages.")) { m ->
            val id = m.optInt("id")
            val path = "$prefix/${m.optInt("mailbox_id")}/messages/$id"
            val name = Names.of(m.text("number")).ifEmpty { m.text("caller") }.ifEmpty { t("Unbekannt", "Unknown") }
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text((if (m.optBoolean("heard")) "" else "● ") + name, fontWeight = if (m.optBoolean("heard")) FontWeight.Normal else FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Small(listOf(whenText(m.text("received_at")), seconds(m.optInt("duration")), m.text("mailbox_name")).filter { it.isNotEmpty() }.joinToString(" · "))
                    }
                    if (m.text("number").isNotEmpty()) CallButton(name) { host.dial(m.text("number"), name) }
                }
                if (m.text("transcript").isNotEmpty()) Text(m.text("transcript"), Modifier.padding(end = 12.dp, top = 4.dp), style = MaterialTheme.typography.bodyMedium)
                Row {
                    TextButton({
                        if (playing == id) { player.reset(); playing = 0 } else {
                            val file = File(host.cacheDir, "nachricht.wav")
                            work({ Api.file(access, "$path/audio", file) }) {
                                runCatching {
                                    player.reset(); player.setDataSource(file.path); player.prepare(); player.setOnCompletionListener { playing = 0 }; player.start(); playing = id
                                }.onFailure { error = t("Die Nachricht ließ sich nicht abspielen.", "The message could not be played.") }
                                if (!m.optBoolean("heard")) work({ Api.text(access, "POST", "$path/heard", JSONObject()) }) { list.again() }
                            }
                        }
                    }) { Text(if (playing == id) t("Anhalten", "Stop") else t("Anhören", "Listen")) }
                    if (m.text("status") != "done") TextButton({ work({ Api.text(access, "PUT", path, JSONObject().put("status", "done")) }) { list.again() } }) { Text(t("Erledigt", "Done")) }
                    else Small(t("✓ erledigt", "✓ done"), Modifier.padding(14.dp))
                }
            }
        }
    }
}

// ── Kontakte ─────────────────────────────────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactsPage(host: MainActivity, access: Store.Access, people: Loaded<List<Person>>, me: JSONObject?) {
    var search by rememberSaveable { mutableStateOf("") }
    var open by remember { mutableStateOf<Person?>(null) }
    var add by remember { mutableStateOf(false) }
    val words = search.trim().lowercase()
    val shown = remember(words, people.data) { people.data.orEmpty().filter { p -> words.isEmpty() || (p.name + " " + p.company).lowercase().contains(words) || words.any(Char::isDigit) && p.numbers.any { it.second.filter(Char::isDigit).contains(words.filter(Char::isDigit)) } } }
    val state = remember(people) { Loaded<List<Person>>() }.also { it.data = if (people.data == null) null else shown; it.error = people.error }
    Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            OutlinedTextField(search, { search = it }, Modifier.weight(1f), placeholder = { Text(t("Name oder Nummer", "Name or number")) }, singleLine = true)
            if (me?.optBoolean("contacts") == true && (me.optJSONObject("areas")?.let { it.optString("contacts") == "edit" } != false)) TextButton({ add = true }) { Text(t("Neu", "New")) }
        }
        if (!host.granted(Manifest.permission.READ_CONTACTS)) TextButton({ host.need(Manifest.permission.READ_CONTACTS) }, Modifier.padding(horizontal = 8.dp)) { Text(t("Auch die Kontakte dieses Handys zeigen", "Also show this mobile’s contacts")) }
        Listing(state, t("Niemand gefunden.", "Nobody found.")) { p ->
            Row(Modifier.fillMaxWidth().clickable { open = p }.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(p.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Small(listOf(p.company, where(p.source)).filter { it.isNotEmpty() }.joinToString(" · "))
                }
                p.numbers.firstOrNull()?.let { n -> CallButton(p.name) { if (p.numbers.size == 1) host.dial(n.second, p.name) else open = p } }
            }
        }
    }
    open?.let { p -> ModalBottomSheet({ open = null }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp), Arrangement.spacedBy(10.dp)) {
            Text(p.name, style = MaterialTheme.typography.titleLarge)
            if (p.company.isNotEmpty()) Text(p.company)
            p.numbers.forEach { (label, n) -> Button({ open = null; host.dial(n, p.name) }, Modifier.fillMaxWidth()) { Text(listOf(label, n).filter { it.isNotEmpty() }.joinToString(": ")) } }
            if (p.mail.isNotEmpty()) Small(p.mail)
            val keys = p.numbers.map { it.second }
            var vip by remember { mutableStateOf(keys.any { Names.key(it) in Store.important(host) }) }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(t("Klingelt auch bei „Bitte nicht stören“", "Rings even with “Do not disturb”"), Modifier.weight(1f))
                Switch(vip, { on -> vip = on; Store.setImportant(host, keys, on); if (on && !host.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted) host.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) })
            }
            Small(where(p.source))
        }
    } }
    if (add) NewContact(access, { add = false }) { add = false; people.again() }
}

private fun where(s: Source) = when (s) { Source.STAFF -> t("Kollege", "Colleague"); Source.OWN -> t("Mein Adressbuch", "My address book"); Source.FIRM -> t("Firma", "Company"); Source.PHONE -> t("Dieses Handy", "This mobile") }

@Composable
private fun NewContact(access: Store.Access, close: () -> Unit, saved: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var name by rememberSaveable { mutableStateOf("") }
    var number by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val work = work { error = it }
    AlertDialog(close, title = { Text(t("Neuer Kontakt", "New contact")) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
            OutlinedTextField(number, { number = it }, label = { Text(t("Rufnummer", "Phone number")) }, singleLine = true, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone))
            Small(t("Kommt in Ihr VoiceDesk-Adressbuch.", "Goes into your VoiceDesk address book."), lines = 2)
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = { TextButton({ work({ Api.text(access, "POST", "/station/contacts", JSONObject().put("name", name.trim()).put("numbers", JSONArray().put(JSONObject().put("label", "").put("number", number.trim())))) }) { saved(); AddressBook.now(context) } }, enabled = name.isNotBlank() && number.isNotBlank()) { Text(t("Speichern", "Save")) } },
        dismissButton = { TextButton(close) { Text(t("Abbrechen", "Cancel")) } })
}

// ── Mehr ─────────────────────────────────────────────────────────────────────────────────────────────────────────────

@Composable
fun MorePage(host: MainActivity, access: Store.Access, info: Loaded<JSONObject>, me: Loaded<JSONObject>) {
    val seen = host.tick
    var leaving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var percent by remember { mutableIntStateOf(-1) }
    val work = work { error = it; percent = -1 }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(12.dp)) {
        val fresh = info.data?.optJSONObject("package")?.takeIf { it.optInt("number") > BuildInfo.number(host) }
        if (fresh != null) Button({
            val file = File(File(host.cacheDir, "neu").apply { mkdirs() }, "VoiceDesk.apk")
            percent = 0
            work({ Api.file(access, "/app/package", file) { percent = it } }) {
                percent = -1
                host.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(FileProvider.getUriForFile(host, "${host.packageName}.dateien", file), "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            }
        }, Modifier.fillMaxWidth(), enabled = percent < 0) { Text(if (percent >= 0) t("Wird geladen: $percent %", "Loading: $percent %") else t("Neue Fassung ${fresh.optInt("number")} installieren", "Install new version ${fresh.optInt("number")}")) }
        if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)

        Text(t("Damit es klingelt", "So that it rings"), style = MaterialTheme.typography.titleMedium)
        Row { Text(t("Wecken über Google: ", "Waking via Google: ")); Text(Endpoints.state.ifEmpty { "…" }, color = if (Endpoints.ready) good() else warn()) }
        if (!Endpoints.ready) OutlinedButton({ Endpoints.request(host, access.pushKey) }) { Text(t("Noch einmal versuchen", "Try again")) }
        if (seen >= 0) {
            Need(t("Mitteilungen: zeigen den Anruf an", "Notifications: show the call"), Build.VERSION.SDK_INT < 33 || host.granted("android.permission.POST_NOTIFICATIONS")) { host.need("android.permission.POST_NOTIFICATIONS") }
            Need(t("Mikrofon: damit man Sie hört", "Microphone: so that you can be heard"), host.granted(Manifest.permission.RECORD_AUDIO)) { host.need(Manifest.permission.RECORD_AUDIO) }
            Need(t("Vollbild: Anruf auf dem gesperrten Handy", "Full screen: call on the locked mobile"), Build.VERSION.SDK_INT < 34 || host.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()) {
                if (Build.VERSION.SDK_INT >= 34) host.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:${host.packageName}")))
            }
            Need(t("Bluetooth: Ton über Ihr Headset", "Bluetooth: sound via your headset"), Build.VERSION.SDK_INT < 31 || host.granted("android.permission.BLUETOOTH_CONNECT")) { host.need("android.permission.BLUETOOTH_CONNECT") }
        }
        HorizontalDivider()
        Numbers(access, info)
        Text(t("Einstellungen", "Settings"), style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            var on by remember { mutableStateOf(Store.flag(host, MobileCallReceiver.FLAG, false) && MobileCallReceiver.allowed(host)) }
            Column(Modifier.weight(1f)) { Text(t("Handygespräch zählt als „im Gespräch“", "A mobile call counts as “on a call”")); Small(t("Gemeldet wird nur, dass Sie telefonieren, nie mit wem.", "Only reports that you are on a call, never with whom."), lines = 2) }
            Switch(on, { want -> if (want) host.need(Manifest.permission.READ_PHONE_STATE) { Store.setFlag(host, MobileCallReceiver.FLAG, true); on = true } else { Store.setFlag(host, MobileCallReceiver.FLAG, false); on = false } })
        }
        if (me.data?.optBoolean("dav") == true) PhoneBooks(host, access)
        News(access)
        Flag(host, "name", true, t("Name auf dem Sperrbildschirm zeigen", "Show the name on the lock screen"))
        TextButton({ host.startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, host.packageName).putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL_RING)) }) { Text(t("Klingelton und Vibration ändern", "Change ringtone and vibration")) }
        TextButton({ host.guest = true }) { Text(t("Meine Firmen (Betriebe, deren Kunde ich bin)", "My companies (businesses I am a customer of)")) }
        TextButton({ host.startActivity(Intent("android.settings.ZEN_MODE_SETTINGS")) }) { Text(t("Ruhezeiten einstellen („Bitte nicht stören“)", "Set quiet hours (“Do not disturb”)")) }
        TextButton({ host.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(access.server))) }) { Text(t("Alle Einstellungen im Browser öffnen", "Open all settings in the browser")) }
        HorizontalDivider()
        Text(t("Verbindung", "Connection"), style = MaterialTheme.typography.titleMedium)
        Text(t("${info.data?.text("app") ?: access.app}, Telefon „${access.phone}“", "${info.data?.text("app") ?: access.app}, phone “${access.phone}”"))
        Small(access.server)
        Row { Small(t("Telefonanlage: ", "Phone system: ")); Small(if (Phone.registered) t("angemeldet", "signed in") else t("schläft, wird bei Bedarf geweckt", "asleep, woken when needed")) }
        Small(t("App-Fassung ${BuildInfo.version(host)} (${BuildInfo.number(host)}), basiert auf dem Linphone SDK (AGPLv3)", "App version ${BuildInfo.version(host)} (${BuildInfo.number(host)}), based on the Linphone SDK (AGPLv3)"), lines = 2)
        LicenseLink()
        val notes = if (seen >= 0) Store.notes(host) else emptyList()
        if (notes.isNotEmpty()) { Text(t("Letzte Weckrufe", "Latest wake-ups"), style = MaterialTheme.typography.titleSmall); notes.take(5).forEach { Small(it, lines = 3) } }
        TextButton({ leaving = true }) { Text(t("Verbindung trennen", "Disconnect"), color = MaterialTheme.colorScheme.error) }
    }
    if (leaving) AlertDialog({ leaving = false }, title = { Text(t("Verbindung trennen?", "Disconnect?")) }, text = { Text(t("Das Handy klingelt dann nicht mehr. Zum erneuten Verbinden brauchen Sie einen neuen Code.", "The mobile will no longer ring. To connect it again you need a new code.")) },
        confirmButton = { TextButton({ leaving = false; host.leave() }) { Text(t("Trennen", "Disconnect")) } }, dismissButton = { TextButton({ leaving = false }) { Text(t("Abbrechen", "Cancel")) } })
}

/** Worüber dieses Handy Bescheid gibt. */
@Composable
private fun News(access: Store.Access) {
    val now = load("notify${access.key}") { access.obj("/app/notify") }
    var error by remember { mutableStateOf("") }
    val work = work { error = it }
    val d = now.data ?: return
    val on = Book.strings(d.optJSONArray("topics"))
    fun save(topics: List<String>, details: Boolean) = work({ Api.text(access, "PUT", "/app/notify", JSONObject().put("topics", JSONArray(topics)).put("details", details)) }) { now.again() }
    Text(t("Mitteilungen", "Notifications"), style = MaterialTheme.typography.titleSmall)
    Book.strings(d.optJSONArray("choices")).forEach { topic ->
        val label = when (topic) { "urgent" -> t("Dringende Rückrufe", "Urgent callbacks"); "callbacks" -> t("Alle Rückrufe", "All callbacks"); "appointments" -> t("Termine", "Appointments"); "mailbox" -> "Mailbox"; "fax" -> "Fax"; else -> return@forEach }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text(label, Modifier.weight(1f)); Switch(topic in on, { want -> save(if (want) on + topic else on - topic, d.optBoolean("details")) }) }
    }
    if (on.isNotEmpty()) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text(t("Mit Namen des Anrufers", "With the caller’s name"), Modifier.weight(1f)); Switch(d.optBoolean("details"), { save(on, it) }) }
    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
}

/** VoiceDesk-Adressbuch in den Kontakten des Handys (AddressBook.kt). */
@Composable
private fun PhoneBooks(host: MainActivity, access: Store.Access) {
    var ask by remember { mutableStateOf("") }
    var round by remember { mutableIntStateOf(0) }
    fun set(book: String, on: Boolean) = host.need(Manifest.permission.READ_CONTACTS) { host.need(Manifest.permission.WRITE_CONTACTS) { AddressBook.set(host, access, book, on); round++ } }
    Text(t("In den Kontakten dieses Handys zeigen", "Show in this mobile’s contacts"), style = MaterialTheme.typography.titleSmall)
    listOf(Book.OWN to t("Mein Adressbuch, auch zum Ändern", "My address book, editable"), Book.FIRM to t("Kontakte der Firma", "Company contacts"), Book.STAFF to t("Kolleginnen und Kollegen", "Colleagues")).forEach { (book, label) ->
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f))
            Switch(round >= 0 && AddressBook.on(host, book), { on -> if (on && !AddressBook.any(host)) ask = book else set(book, on) })
        }
    }
    Small(t("An jedem dieser Kontakte steht dann „Mit VoiceDesk anrufen“. Ausschalten nimmt sie wieder vom Handy.", "Each of these contacts then offers “Call with VoiceDesk”. Switching off removes them from the mobile."), lines = 3)
    if (ask.isNotEmpty()) AlertDialog({ ask = "" }, title = { Text(t("Kontakte aufs Handy holen?", "Bring contacts to the mobile?")) },
        text = { Text(t("Andere Apps, denen Sie Zugriff auf Ihre Kontakte gegeben haben, zum Beispiel WhatsApp, können diese Kontakte dann auch lesen. Ihre übrigen Handy-Kontakte gehen nicht an VoiceDesk.", "Other apps that you allowed to access your contacts, WhatsApp for example, can then read these contacts too. Your other mobile contacts are not sent to VoiceDesk.")) },
        confirmButton = { TextButton({ val book = ask; ask = ""; set(book, true) }) { Text(t("Einschalten", "Switch on")) } }, dismissButton = { TextButton({ ask = "" }) { Text(t("Abbrechen", "Cancel")) } })
}

/** „Erreichbar“ und welche Rufnummern zuerst in der App klingeln. */
@Composable
private fun Numbers(access: Store.Access, info: Loaded<JSONObject>) {
    val list = load("numbers${access.key}") { access.obj("/app/numbers") }
    var error by remember { mutableStateOf("") }
    val work = work { error = it }
    val reachable = info.data?.optBoolean("reachable", true) ?: true
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(t("Erreichbar", "Reachable"), style = MaterialTheme.typography.titleMedium); Small(if (reachable) t("Dieses Handy klingelt bei Anrufen.", "This mobile rings for calls.") else t("Dieses Handy klingelt nicht. Ihr Tischtelefon klingelt weiter.", "This mobile does not ring. Your desk phone still does."), lines = 2) }
        Switch(reachable, { on -> work({ Api.text(access, "PUT", "/app/state", JSONObject().put("reachable", on)) }) { info.again() } }, enabled = info.data != null)
    }
    val rows = list.data?.items("numbers").orEmpty()
    val edit = list.data?.optBoolean("edit") == true
    if (rows.isNotEmpty()) {
        Text(t("Diese Nummern klingeln zuerst hier", "These numbers ring here first"), style = MaterialTheme.typography.titleSmall)
        Small(t("Ist die App nicht erreichbar, geht der Anruf weiter wie an der Nummer eingestellt, oder er wird abgewiesen.", "If the app cannot be reached, the call continues as set for the number, or it is rejected."), lines = 3)
        rows.forEach { n ->
            val put = { on: Boolean, other: String -> work({ Api.text(access, "PUT", "/app/numbers/${n.optInt("id")}", JSONObject().put("on", on).put("otherwise", other)) }) { list.again() } }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(n.text("number")); if (n.optBoolean("elsewhere")) Small(t("klingelt zuerst auf einem anderen Handy", "rings on another mobile first")) }
                Switch(n.optBoolean("here"), { put(it, n.text("else")) }, enabled = edit)
            }
            if (n.optBoolean("here") && edit) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.FilterChip(n.text("else") != "reject", { put(true, "same") }, { Text(t("sonst weiter", "else continue")) })
                androidx.compose.material3.FilterChip(n.text("else") == "reject", { put(true, "reject") }, { Text(t("sonst abweisen", "else reject")) })
            }
        }
    }
    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
    HorizontalDivider()
}

@Composable
private fun Need(text: String, ok: Boolean, onClick: () -> Unit) {
    if (ok) Row { Text("✓ ", color = good()); Text(text) } else OutlinedButton(onClick, Modifier.fillMaxWidth()) { Text(t("Erlauben – ", "Allow – ") + text) }
}

@Composable
private fun Flag(host: MainActivity, name: String, default: Boolean, text: String) {
    var on by remember { mutableStateOf(Store.flag(host, name, default)) }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text(text, Modifier.weight(1f)); Switch(on, { on = it; Store.setFlag(host, name, it) }) }
}
