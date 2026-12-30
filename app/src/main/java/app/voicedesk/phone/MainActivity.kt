// SPDX-FileCopyrightText: 2026 communing
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.voicedesk.phone

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import org.json.JSONObject
import kotlin.concurrent.thread

class MainActivity : ComponentActivity() {
    var access by mutableStateOf<Store.Access?>(null)
    var tick by mutableIntStateOf(0)                 // nach jeder Rückkehr zur App neu nachsehen
    var typed by mutableStateOf("")                  // Nummer aus einem Link, wird ins Wählfeld übernommen
    var place by mutableStateOf<Pair<Int, Int>?>(null)   // aus einer Mitteilung: Reiter und Vorgang
    private var server by mutableStateOf("")
    private var code by mutableStateOf("")
    var firm by mutableStateOf<Firms.Firm?>(null)        // gerade geöffneter Betrieb
    var claims by mutableIntStateOf(0)
        private set
    var guest by mutableStateOf<Boolean?>(null)          // Kundenseite statt Arbeitsplatz; leer = noch nicht gewählt
    private var offered by mutableStateOf<Firms.Link?>(null)   // aus einem Link: erst nach einem Tipp behalten
    var problem by mutableStateOf("")
    private var busy by mutableStateOf(false)
    private var after: (() -> Unit)? = null
    private val ask = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> tick++; val next = after; after = null; if (granted) next?.invoke() }
    private var shot: Uri? = null
    private var taken: ((Uri) -> Unit)? = null
    private val camera = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok -> val done = taken; taken = null; if (ok) shot?.let { done?.invoke(it) } }
    private val gallery = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> val done = taken; taken = null; if (uri != null) done?.invoke(uri) }

    /** Foto aufnehmen oder auswählen. Für die Auswahl braucht Android keine Berechtigung, die App sieht nur das gewählte Bild. */
    fun photo(fresh: Boolean, then: (Uri) -> Unit) {
        if (!fresh) { taken = then; gallery.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)); return }
        need(Manifest.permission.CAMERA) {
            val file = java.io.File(java.io.File(cacheDir, "neu").apply { mkdirs() }, "foto.jpg").apply { delete() }
            shot = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.dateien", file)
            taken = then
            camera.launch(shot!!)
        }
    }

    private val scan = registerForActivityResult(ScanContract()) { result -> result.contents?.let(::scanned) }

    fun granted(permission: String) = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    /** Erst fragen, wenn es gebraucht wird; danach geht es gleich weiter. */
    fun need(permission: String, then: () -> Unit = {}) { if (granted(permission)) then() else { after = then; ask.launch(permission) } }

    fun dial(number: String, name: String = "") {
        val clean = Phone.clean(number)
        if (clean.isEmpty()) return
        // Notruf nie übers Internet: Das Handy kennt seinen Standort und findet immer ein Netz
        if (clean in setOf("110", "112")) { startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$clean"))); return }
        need(Manifest.permission.RECORD_AUDIO) {
            Phone.dial(this, clean, name)
            startActivity(Intent(this, CallActivity::class.java))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        access = Store.load(this)
        access?.let { Endpoints.request(this, it.pushKey); AddressBook.now(this) }
        read(intent)
        setContent {
            VoiceDeskTheme {
                Surface(Modifier.fillMaxSize()) {
                    val work = access
                    val asGuest = guest ?: (work == null && Firms.list(this).isNotEmpty())
                    if (asGuest || NetCall.state != NetCall.State.IDLE) FirmsPage(this, if (work != null) t("Zurück zu meinem Telefon", "Back to my phone") else t("Ich arbeite mit VoiceDesk: Telefon verbinden", "I work with VoiceDesk: connect the phone")) { firm = null; problem = ""; guest = false }
                    else if (work != null) Home(this, work) else Connect()
                    offered?.let { f -> androidx.compose.material3.AlertDialog({ offered = null }, title = { Text(t("Zu „Meine Firmen“ hinzufügen?", "Add to “My companies”?")) }, text = { Text(f.firm.server.removePrefix("https://")) },
                        confirmButton = { androidx.compose.material3.TextButton({ offered = null; show(f) }) { Text(t("Hinzufügen", "Add")) } }, dismissButton = { androidx.compose.material3.TextButton({ offered = null }) { Text(t("Abbrechen", "Cancel")) } }) }
                }
            }
        }
    }

    override fun onStart() { super.onStart(); Phone.visible(this, true) }
    override fun onStop() { Phone.visible(this, false); super.onStop() }
    override fun onResume() { super.onResume(); tick++ }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); read(intent) }

    private fun read(intent: Intent) {
        if (intent.action == FirmPush.OPEN) { FirmPush.find(this, intent.getStringExtra("firma").orEmpty())?.let { guest = true; firm = it; claims++ }; return }
        if (intent.action == Notes.OPEN) {
            val url = intent.getStringExtra("url").orEmpty()
            place = Notes.place(url)
            // Seiten, die es in der App nicht gibt (Fax), öffnet der Browser auf dem eigenen Server
            if (place == null && url.startsWith("/") && !url.startsWith("//")) access?.let { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it.server + url))) }
            return
        }
        val link = intent.data ?: return
        when (link.scheme) {
            "voicedesk-app" -> if (link.host == "firma") offered = Firms.read(link.toString()) else { server = link.getQueryParameter("server").orEmpty().take(200); code = link.getQueryParameter("code").orEmpty().take(20) }
            "https" -> offered = Firms.read(link.toString())
            "content" -> typed = Phone.clean(AddressBook.number(this, link)).take(30)
            "tel" -> typed = Phone.clean(link.schemeSpecificPart.orEmpty()).take(30)
        }
    }

    /** QR-Code der Seite „Telefone“: https://<anlage>/app-verbinden#<code> */
    private fun scanned(text: String) {
        Firms.read(text)?.let { show(it); return }
        val link = Uri.parse(text)
        val found = link.fragment.orEmpty()
        if (link.scheme != "https" || link.path != "/app-verbinden" || !Regex("[A-Z0-9]{4}-[A-Z0-9]{4}").matches(found)) { problem = t("Diesen Code kennt die App nicht. Es geht der Code eines Betriebs oder der aus VoiceDesk, Seite „Telefone“.", "The app does not know this code. Use the code of a business or the one from VoiceDesk, page “Phones”."); return }
        server = "https://${link.host}" + if (link.port > 0 && link.port != 443) ":${link.port}" else ""
        code = found
        connect()
    }

    private fun show(link: Firms.Link) {
        val f = link.firm
        val kept = Firms.list(this).firstOrNull { it.server == f.server && it.token == f.token } ?: f
        Firms.keep(this, kept)
        problem = ""; guest = true; firm = kept
        val claim = link.claim ?: return
        thread {
            val result = try {
                val count = JSONObject(Firms.cases(this, kept, "/claim", JSONObject().put("code", claim))).getInt("count")
                t("Übernommene Anliegen: $count", "Requests transferred: $count")
            } catch (e: Exception) { why(e) }
            runOnUiThread { claims++; Toast.makeText(this, result, Toast.LENGTH_LONG).show() }
        }
    }

    fun scanCode() { problem = ""; scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt(t("QR-Code scannen", "Scan the QR code")).setBeepEnabled(false).setOrientationLocked(true)) }

    private fun connect() {
        val address = Api.clean(server) ?: run { problem = t("Bitte die Adresse Ihres VoiceDesk eintragen.", "Please enter the address of your VoiceDesk."); return }
        busy = true
        problem = ""
        thread {
            try {
                val answer = Api.pair(address, code, "${Build.MANUFACTURER.replaceFirstChar(Char::uppercase)} ${Build.MODEL}")
                Store.save(this, address, answer)
                runOnUiThread { busy = false; code = ""; access = Store.load(this); access?.let { Endpoints.request(this, it.pushKey) }; Phone.visible(this, true) }
            } catch (e: Exception) {
                runOnUiThread { busy = false; problem = if (e is Api.Refused) e.message.orEmpty() else t("Der Server ist nicht erreichbar. Stimmt die Adresse?", "The server cannot be reached. Is the address correct?") }
            }
        }
    }

    fun leave() {
        val current = access ?: return
        thread {
            runCatching { Api.leave(current) }
            AddressBook.remove(this)
            Store.clear(this)
            runOnUiThread { access = null; Phone.restart() }
        }
    }

    @Composable
    private fun Connect() = Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(16.dp)) {
        Text(t("Willkommen", "Welcome"), style = MaterialTheme.typography.headlineMedium)
        OutlinedButton({ guest = true; problem = "" }, Modifier.fillMaxWidth()) { Text(t("Ich bin Kunde und möchte einen Betrieb erreichen", "I am a customer and want to reach a business")) }
        Text(t("Für Ihren Arbeitsplatz", "For your workplace"), style = MaterialTheme.typography.titleMedium)
        Text(t("Verbinden Sie die App mit Ihrem VoiceDesk. Den Code finden Sie dort auf der Seite „Telefone“, als Mitarbeiter in „Mein Bereich“ unter „Anmeldung“.", "Connect the app to your VoiceDesk. You will find the code there on the “Phones” page, or as an employee in your area under sign-in."))
        Button(::scanCode, Modifier.fillMaxWidth(), enabled = !busy) { Text(if (busy) t("Wird verbunden, bitte warten …", "Connecting, please wait …") else t("QR-Code scannen", "Scan QR code")) }
        if (problem.isNotEmpty()) Text(problem, color = MaterialTheme.colorScheme.error)
        Text(t("Oder von Hand eintragen", "Or enter it by hand"), style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(server, { server = it }, Modifier.fillMaxWidth(), label = { Text(t("Adresse Ihres VoiceDesk", "Address of your VoiceDesk")) }, singleLine = true)
        OutlinedTextField(code, { code = it.uppercase() }, Modifier.fillMaxWidth(), label = { Text("Code") }, singleLine = true)
        OutlinedButton(::connect, Modifier.fillMaxWidth(), enabled = !busy && server.isNotBlank() && code.length >= 8) { Text(t("Verbinden", "Connect")) }
    }
}
