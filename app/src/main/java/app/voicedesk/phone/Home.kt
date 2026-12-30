// SPDX-FileCopyrightText: 2026 communing
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.voicedesk.phone

import android.Manifest
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject

private data class Tab(val icon: ImageVector, val label: String)

/** Gerüst der App: oben Name und Status, unten die fünf Bereiche. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Home(host: MainActivity, access: Store.Access) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var firm by rememberSaveable { mutableStateOf(false) }
    var status by remember { mutableStateOf(false) }
    var pad by remember { mutableStateOf(false) }
    val info = load(access.key) { Api.info(access) }
    val me = load("me${host.tick}", 60_000) { access.obj("/station/me") }
    val people = load("people${me.data != null}${host.granted(Manifest.permission.READ_CONTACTS)}") { loadPeople(host, access, me.data) }
    LaunchedEffect(info.data) { info.data?.let { Store.setDialIn(host, it.optJSONObject("dial_in")) } }
    val isFirm = info.data?.optBoolean("firm") == true
    LaunchedEffect(host.typed) { if (host.typed.isNotEmpty()) { tab = 0; pad = true } }
    LaunchedEffect(host.place) { host.place?.let { tab = it.first; if (it.first != 1) host.place = null } }
    val area = { name: String -> me.data?.optJSONObject("areas")?.let { it.optString(name, "off") != "off" } ?: true }
    val mails = me.data?.items("mailboxes").orEmpty().sumOf { it.optInt("new", 0) } + (me.data?.optInt("mailbox_assigned") ?: 0)
    val tabs = listOf(Tab(Icons.Filled.Call, t("Telefon", "Phone")), Tab(Icons.Filled.DateRange, t("Rückrufe", "Callbacks")), Tab(Icons.Filled.Email, "Mailbox"), Tab(Icons.Filled.Person, t("Kontakte", "Contacts")), Tab(Icons.Filled.Menu, t("Mehr", "More")))

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Column {
                    Text(tabs[tab].label, style = MaterialTheme.typography.titleLarge)
                    val ext = me.data?.optJSONObject("extension")
                    Text(ext?.let { "${it.text("label")} · ${it.text("number")}" } ?: info.data?.text("app") ?: access.app, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                } },
                actions = { me.data?.optJSONObject("extension")?.let { ext -> StatusChip(ext.text("status")) { status = true } } },
            )
        },
        bottomBar = { NavigationBar { tabs.forEachIndexed { i, one ->
            NavigationBarItem(tab == i, { tab = i }, label = { Text(one.label, maxLines = 1) }, icon = {
                if (i == 2 && mails > 0) BadgedBox({ Badge { Text("$mails") } }) { Icon(one.icon, null) } else Icon(one.icon, null)
            })
        } } },
        floatingActionButton = { if (tab == 0) FloatingActionButton({ pad = true }, containerColor = MaterialTheme.colorScheme.primary) { Text("⠿", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(horizontal = 8.dp)) } },
    ) { space ->
        Column(Modifier.padding(space).fillMaxSize()) {
            if (Phone.busy && Phone.lines.isNotEmpty()) Surface(color = Take, contentColor = Color.White, modifier = Modifier.fillMaxWidth().clickable { host.startActivity(android.content.Intent(host, CallActivity::class.java)) }) {
                Text(t("Gespräch läuft, hier tippen", "Call in progress, tap here"), Modifier.padding(12.dp), textAlign = TextAlign.Center)
            }
            if (isFirm && tab < 3) Row(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
                FilterChip(!firm, { firm = false }, { Text(t("Meine Nebenstelle", "My extension")) })
                FilterChip(firm, { firm = true }, { Text(t("Ganze Firma", "Whole company")) })
            }
            val all = isFirm && firm
            when (tab) {
                0 -> if (all || area("calls")) CallsPage(host, access, all) else Closed()
                1 -> if (all || area("followups")) FollowupsPage(host, access, all, me.data) { isFirm.also { if (it) firm = true } } else Closed()
                2 -> if (all || area("mailbox")) MailboxPage(host, access, all, me.data) else Closed()
                3 -> ContactsPage(host, access, people, me.data)
                else -> MorePage(host, access, info, me)
            }
            if (me.error.isNotEmpty() && me.data == null) Text(me.error, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
        }
    }
    if (Phone.offline.isNotEmpty() && !Phone.busy) MobileNetwork(host, info.data)
    if (status) StatusSheet(access, me) { status = false }
    if (pad) DialSheet(host, people.data.orEmpty()) { pad = false; host.typed = "" }
}

/** Kein Internet: über das Mobilfunknetz wählen, wenn möglich über die Einwahl der Firma und damit mit ihrer Nummer. */
@Composable
private fun MobileNetwork(host: MainActivity, info: JSONObject?) {
    val number = Phone.offline
    val dialIn = info?.optJSONObject("dial_in") ?: Store.dialIn(host)
    val direct = number.length < 6                   // Nebenstellen gibt es nur in der Anlage
    fun go(target: String) { Phone.offline = ""; host.need(Manifest.permission.CALL_PHONE) { host.startActivity(android.content.Intent(android.content.Intent.ACTION_CALL, android.net.Uri.fromParts("tel", target, null))) } }
    androidx.compose.material3.AlertDialog({ Phone.offline = "" }, title = { Text(t("Kein Weg übers Internet", "No way via the internet")) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(t("Der Anruf an $number kam nicht zustande. Möchten Sie über das Mobilfunknetz anrufen? Das kann Minuten Ihres Handytarifs kosten.", "The call to $number did not go through. Would you like to call via the mobile network? This may use minutes of your mobile plan."))
            if (dialIn != null) androidx.compose.material3.Button({ go(dialIn.text("number") + ",," + (if (dialIn.optBoolean("pin")) "" else "$number#")) }, Modifier.fillMaxWidth()) { Text(t("Über die Firma, mit Firmennummer", "Via the company, with its number")) }
            if (dialIn?.optBoolean("pin") == true) Text(t("Sie werden nach Ihrer PIN und der Nummer gefragt.", "You will be asked for your PIN and the number."), style = MaterialTheme.typography.bodySmall)
            if (!direct) OutlinedButton({ go(number) }, Modifier.fillMaxWidth()) { Text(t("Direkt, mit Ihrer Handynummer", "Directly, with your mobile number")) }
        } }, confirmButton = {}, dismissButton = { TextButton({ Phone.offline = "" }) { Text(t("Abbrechen", "Cancel")) } })
}

@Composable
private fun Closed() = Empty(t("Dieser Bereich ist für Ihren Zugang nicht freigegeben.", "This area is not released for your login."))

@Composable
fun Empty(text: String) = Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) { Text(text, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant) }

/** Liste mit Ladezustand, Fehler und leerer Seite. */
@Composable
fun <T> Listing(state: Loaded<List<T>>, empty: String, head: LazyListScope.() -> Unit = {}, row: @Composable (T) -> Unit) {
    val rows = state.data
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
        head()
        if (state.error.isNotEmpty()) item { Row(Modifier.fillMaxWidth().padding(16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { Text(state.error, Modifier.weight(1f), color = MaterialTheme.colorScheme.error); TextButton(state::again) { Text(t("Neu laden", "Reload")) } } }
        if (rows == null) { if (state.error.isEmpty()) item { Text(t("Lädt …", "Loading …"), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) } }
        else if (rows.isEmpty()) item { Text(empty, Modifier.fillMaxWidth().padding(32.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        else items(rows) { row(it); HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) }
    }
}

@Composable
fun CallButton(name: String, onClick: () -> Unit) = IconButton(onClick) { Icon(Icons.Filled.Call, t("$name anrufen", "Call $name"), tint = good()) }

// ── Telefon ──────────────────────────────────────────────────────────────────────────────────────────────────────────

@Composable
private fun CallsPage(host: MainActivity, access: Store.Access, firm: Boolean) {
    val calls = load("calls$firm${host.tick}", 30_000) { access.obj(if (firm) "/calls" else "/station/calls").items("items").map(::callRow) }
    val team = if (firm) load("team", 10_000) { access.obj("/pbx/presence").items("phones") } else null
    val waiting = if (firm) load("waiting", 60_000) { access.obj("/system/waiting") } else null
    Listing(calls, t("Noch keine Anrufe.", "No calls yet."), head = {
        if (firm) item { FirmHead(waiting?.data, team?.data.orEmpty()) }
    }) { c ->
        Row(Modifier.fillMaxWidth().clickable(enabled = c.number.isNotEmpty()) { host.dial(c.number, c.name) }.padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            val missed = c.way == Way.MISSED
            Text(when (c.way) { Way.OUT -> "↗"; Way.INTERNAL -> "⇄"; Way.WEB -> "◎"; Way.MISSED -> "✕"; else -> "↙" }, Modifier.width(22.dp), textAlign = TextAlign.Center, color = if (missed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleMedium)
            Column(Modifier.weight(1f)) {
                Text(c.name, fontWeight = FontWeight.Medium, color = if (missed) MaterialTheme.colorScheme.error else Color.Unspecified, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOf(c.info, if (c.length > 0) seconds(c.length) else "").filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(whenText(c.at), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (c.number.isNotEmpty()) CallButton(c.name) { host.dial(c.number, c.name) } else Spacer(Modifier.size(48.dp))
        }
    }
}

/** Firmensicht: was auf einen Menschen wartet und wer gerade telefoniert. */
@Composable
private fun FirmHead(waiting: JSONObject?, team: List<JSONObject>) = Column(Modifier.fillMaxWidth().padding(16.dp), Arrangement.spacedBy(12.dp)) {
    val names = listOf("callbacks" to t("Rückrufe", "Callbacks"), "confirm" to t("Terminwünsche", "Appointment requests"), "past" to t("Vergangene Termine", "Past appointments"), "mailbox" to t("Mailbox", "Voicemail"), "gaps" to t("Offene Fragen", "Open questions"), "orders" to t("Freigaben", "Approvals"))
    val open = names.mapNotNull { (key, label) -> waiting?.optInt(key, 0)?.takeIf { it > 0 }?.let { "$label: $it" } }
    if (waiting != null) Surface(color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text(t("Wartet auf Sie", "Waiting for you"), style = MaterialTheme.typography.titleSmall)
            Text(if (open.isEmpty()) t("Nichts, alles erledigt.", "Nothing, all done.") else open.joinToString(" · "))
        }
    }
    if (team.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(t("Kollegen", "Colleagues"), style = MaterialTheme.typography.titleSmall)
        team.forEach { p -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val (color, label) = presence(p)
            Surface(Modifier.size(10.dp), CircleShape, color) {}
            Text(listOf(p.text("name"), p.text("extension")).filter { it.isNotEmpty() }.joinToString(" "), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun presence(p: JSONObject): Pair<Color, String> = when {
    p.text("status") == "dnd" -> Drop to t("nicht stören", "do not disturb")
    p.text("status") == "away" -> warn() to t("abwesend", "away")
    p.text("state") == "busy" || p.text("state") == "hold" -> Drop to t("im Gespräch", "on a call")
    p.text("state") == "ringing" -> warn() to t("klingelt", "ringing")
    p.text("state") == "free" -> good() to t("frei", "free")
    p.text("state") == "offline" -> MaterialTheme.colorScheme.outline to t("nicht angemeldet", "not signed in")
    else -> MaterialTheme.colorScheme.outline to t("unbekannt", "unknown")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DialSheet(host: MainActivity, people: List<Person>, close: () -> Unit) {
    var number by remember { mutableStateOf(host.typed) }
    val digits = number.filter(Char::isDigit)
    val hits = if (digits.length < 2) emptyList() else people.flatMap { p -> p.numbers.map { p to it.second } }.filter { (_, n) -> n.filter(Char::isDigit).contains(digits) }.take(3)
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
            Column(Modifier.fillMaxWidth().heightIn(min = 60.dp)) { hits.forEach { (p, n) -> TextButton({ close(); host.dial(n, p.name) }, Modifier.fillMaxWidth()) { Text("${p.name} · $n", maxLines = 1, overflow = TextOverflow.Ellipsis) } } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(number.ifEmpty { t("Nummer eingeben", "Enter a number") }, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.StartEllipsis, color = if (number.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified)
                if (number.isNotEmpty()) TextButton({ number = number.dropLast(1) }) { Text("⌫", style = MaterialTheme.typography.headlineSmall) }
            }
            Keys { number = (number + it).take(30) }
            androidx.compose.material3.Button({ close(); host.dial(number) }, Modifier.fillMaxWidth().heightIn(min = 60.dp), enabled = Phone.clean(number).isNotEmpty(), colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Take, contentColor = Color.White)) { Text(t("Anrufen", "Call"), style = MaterialTheme.typography.titleMedium) }
        }
    }
}

// ── Status ───────────────────────────────────────────────────────────────────────────────────────────────────────────

@Composable
private fun StatusChip(status: String, onClick: () -> Unit) = OutlinedButton(onClick, contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.padding(end = 8.dp)) {
    val (color, label) = when (status) { "away" -> warn() to t("abwesend", "away"); "dnd" -> Drop to t("nicht stören", "do not disturb"); else -> good() to t("verfügbar", "available") }
    Surface(Modifier.size(10.dp), CircleShape, color) {}
    Text(label, Modifier.padding(start = 6.dp))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatusSheet(access: Store.Access, me: Loaded<JSONObject>, close: () -> Unit) {
    var status by remember { mutableStateOf(me.data?.optJSONObject("extension")?.text("status") ?: "available") }
    var hours by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf("") }
    val work = work { error = it }
    ModalBottomSheet(close) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp), Arrangement.spacedBy(12.dp)) {
            Text(t("Ihr Status", "Your status"), style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("available" to t("Verfügbar", "Available"), "away" to t("Abwesend", "Away"), "dnd" to t("Nicht stören", "Do not disturb")).forEach { (key, label) -> FilterChip(status == key, { status = key }, { Text(label) }) }
            }
            if (status != "available") {
                Text(t("Wie lange?", "How long?"), style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(0 to t("bis ich es ändere", "until I change it"), 1 to "1 h", 4 to "4 h", 24 to "24 h").forEach { (h, label) -> FilterChip(hours == h, { hours = h }, { Text(label) }) } }
                Text(t("Ihr Telefon klingelt dann nicht in Rufgruppen mit. Direkte Anrufe folgen den Regeln Ihrer Nebenstelle.", "Your phone then does not ring in ring groups. Direct calls follow the rules of your extension."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            androidx.compose.material3.Button({
                val until: Any = if (status == "available" || hours == 0) JSONObject.NULL else java.time.LocalDateTime.now(java.time.ZoneOffset.UTC).plusHours(hours.toLong()).withNano(0).toString() + "Z"
                work({ Api.text(access, "PUT", "/station/status", JSONObject().put("status", status).put("reason", "").put("until", until)) }) { me.again(); close() }
            }, Modifier.fillMaxWidth()) { Text(t("Übernehmen", "Apply")) }
        }
    }
}
