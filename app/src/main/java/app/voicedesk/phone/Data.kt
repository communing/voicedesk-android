// SPDX-FileCopyrightText: 2026 communing
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.voicedesk.phone

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

// ── Laden ────────────────────────────────────────────────────────────────────────────────────────────────────────────

/** Was eine Seite gerade zeigt. [again] lädt neu, die alten Daten bleiben so lange stehen. */
class Loaded<T> {
    var data by mutableStateOf<T?>(null)
    var error by mutableStateOf("")
    var round by mutableIntStateOf(0)
    fun again() { round++ }
}

@Composable
fun <T> load(key: Any?, everyMs: Long = 0, active: Boolean = true, fetch: () -> T): Loaded<T> {
    val box = remember(key) { Loaded<T>() }
    LaunchedEffect(key, box.round, active) {
        if (!active) return@LaunchedEffect
        while (true) {
            try { box.data = withContext(Dispatchers.IO) { fetch() }; box.error = "" } catch (e: CancellationException) { throw e } catch (e: Exception) { box.error = why(e) }
            if (everyMs <= 0) break
            delay(everyMs)
        }
    }
    return box
}

fun why(e: Exception): String = if (e is Api.Refused) e.message.orEmpty() else t("Keine Verbindung zum Server.", "No connection to the server.")

fun Store.Access.obj(path: String) = JSONObject(Api.text(this, "GET", path))
fun Store.Access.list(path: String) = JSONArray(Api.text(this, "GET", path)).objects()
fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
fun JSONObject.items(name: String): List<JSONObject> = optJSONArray(name)?.objects().orEmpty()
/** Leer statt „null“. */
fun JSONObject.text(name: String): String = if (isNull(name)) "" else optString(name)

// ── Zeiten: der Server speichert UTC ohne Zone ───────────────────────────────────────────────────────────────────────

fun parseUtc(text: String): ZonedDateTime? = runCatching { LocalDateTime.parse(text.removeSuffix("Z").substringBefore("+")).atZone(ZoneOffset.UTC).withZoneSameInstant(ZoneId.systemDefault()) }.getOrNull()

fun whenText(text: String): String {
    val at = parseUtc(text) ?: return ""
    val clock = at.format(DateTimeFormatter.ofPattern("HH:mm"))
    return when (at.toLocalDate()) {
        LocalDate.now() -> clock
        LocalDate.now().minusDays(1) -> t("gestern $clock", "yesterday $clock")
        LocalDate.now().plusDays(1) -> t("morgen $clock", "tomorrow $clock")
        else -> at.format(DateTimeFormatter.ofPattern(if (at.year == LocalDate.now().year) "dd.MM. HH:mm" else "dd.MM.yyyy"))
    }
}

fun seconds(s: Int): String = if (s < 60) "$s s" else "${s / 60}:${"%02d".format(s % 60)} min"

// ── Anrufe ───────────────────────────────────────────────────────────────────────────────────────────────────────────

enum class Way { IN, OUT, INTERNAL, MISSED, WEB }
data class CallRow(val id: String, val way: Way, val name: String, val number: String, val info: String, val at: String, val length: Int)

fun callRow(c: JSONObject): CallRow {
    val steps = c.items("steps")
    fun data(s: JSONObject) = s.optJSONObject("data") ?: JSONObject()
    val entry = steps.firstOrNull { it.text("kind") == "entry" }
    val out = steps.any { it.text("kind") == "out" || it.text("kind") == "campaign" }
    val internal = entry != null && data(entry).text("dir") == "internal"
    val web = entry != null && data(entry).has("web")
    val agents = c.optJSONArray("agents")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
    val answered = agents.isNotEmpty() || steps.any { it.text("kind") == "talk_end" || it.text("kind") == "out_end" && data(it).text("status") == "ANSWER" }
    val way = when { out -> Way.OUT; web -> Way.WEB; !answered -> Way.MISSED; internal -> Way.INTERNAL; else -> Way.IN }
    val number = if (out) c.text("called_number") else c.text("caller_number")
    val info = when {
        agents.isNotEmpty() -> agents.joinToString(" → ")
        out -> if (answered) t("angenommen", "answered") else t("nicht angenommen", "not answered")
        way == Way.MISSED -> t("verpasst", "missed")
        internal -> t("intern", "internal")
        else -> entry?.let { data(it).text("label") }.orEmpty().ifEmpty { t("von außen", "from outside") }
    }
    val name = (if (out) "" else c.text("caller_name")).ifEmpty { Names.of(number) }.ifEmpty { number }.ifEmpty { t("Unbekannt", "Unknown") }
    return CallRow(c.text("link_id"), way, name, number, info, c.text("started_at"), c.optInt("duration_s", 0))
}

// ── Kontakte ─────────────────────────────────────────────────────────────────────────────────────────────────────────

data class Person(val key: String, val name: String, val company: String, val numbers: List<Pair<String, String>>, val source: Source, val id: Int = 0, val mail: String = "")
enum class Source { STAFF, OWN, FIRM, PHONE }

/** Kollegen aus dem internen Verzeichnis, auch für „Weiterverbinden“. */
object Colleagues {
    data class One(val name: String, val number: String)
    var list by mutableStateOf(emptyList<One>())
}

/** Name zu einer Nummer aus den schon geladenen Kontakten und dem Handy. Verlässt das Handy nie. */
object Names {
    private var known = emptyMap<String, String>()
    fun key(number: String) = number.filter(Char::isDigit).removePrefix("0049").removePrefix("49").removePrefix("0").takeLast(11)
    fun learn(people: List<Person>) { known = known + people.flatMap { p -> p.numbers.map { key(it.second) to p.name } }.filter { it.first.length >= 2 } }
    fun of(number: String): String = if (number.isBlank()) "" else known[key(number)].orEmpty()
}

fun phoneContacts(context: Context): List<Person> {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return emptyList()
    val found = linkedMapOf<String, Pair<String, MutableList<Pair<String, String>>>>()
    val fields = arrayOf(ContactsContract.CommonDataKinds.Phone.CONTACT_ID, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER)
    // Ohne das eigene Konto „VoiceDesk“: Diese Kontakte kommen schon vom Server
    context.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, fields, "${ContactsContract.RawContacts.ACCOUNT_TYPE} IS NULL OR ${ContactsContract.RawContacts.ACCOUNT_TYPE}<>?", arrayOf(context.getString(R.string.konto_art)), ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)?.use { c ->
        while (c.moveToNext()) {
            val number = c.getString(2) ?: continue
            val entry = found.getOrPut(c.getString(0)) { (c.getString(1) ?: number) to mutableListOf() }
            if (entry.second.none { Phone.clean(it.second) == Phone.clean(number) }) entry.second += "" to number
        }
    }
    return found.map { (id, e) -> Person("h$id", e.first, "", e.second, Source.PHONE) }
}

private fun person(c: JSONObject, source: Source) = Person(
    "${source.name}${c.optInt("id")}", c.text("name"), c.text("company"),
    c.items("numbers").map { it.text("label") to it.text("number") }, source, c.optInt("id"), c.text("email"),
)

fun loadPeople(context: Context, access: Store.Access, me: JSONObject?): List<Person> {
    val staff = me?.optJSONArray("directory")?.objects().orEmpty().map { d ->
        Person("d${d.optInt("id")}", d.text("name"), d.text("kind_label"), listOfNotNull(t("intern", "internal") to d.text("number"), d.text("full").takeIf { it.isNotEmpty() }?.let { t("Durchwahl", "direct") to it }), Source.STAFF)
    }
    Colleagues.list = staff.map { Colleagues.One(it.name, it.numbers.first().second) }
    val books = if (me?.optBoolean("contacts") == true) access.obj("/station/contacts") else null
    val all = staff + books?.items("own").orEmpty().map { person(it, Source.OWN) } + books?.items("shared").orEmpty().map { person(it, Source.FIRM) } + phoneContacts(context)
    Names.learn(all.reversed())            // Namen aus VoiceDesk gehen vor
    return all
}
