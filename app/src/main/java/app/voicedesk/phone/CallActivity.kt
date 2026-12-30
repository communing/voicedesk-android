// SPDX-FileCopyrightText: 2026 communing
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.voicedesk.phone

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay

/** Anruf im Vollbild, auch auf dem gesperrten Handy: annehmen, sprechen, halten, Tasten, weiterverbinden. */
class CallActivity : ComponentActivity() {
    private var answering = -1
    private val askMicrophone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) Phone.answer(answering) else Toast.makeText(this, t("Ohne Mikrofon kann der andere Sie nicht hören.", "Without the microphone the other person cannot hear you."), Toast.LENGTH_LONG).show()
    }

    private fun answer(id: Int) {
        answering = id
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) Phone.answer(id)
        else askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun answerFrom(intent: Intent) { if (intent.getBooleanExtra("answer", false)) Phone.lines.firstOrNull { it.state == Phone.State.RINGING }?.let { answer(it.id) } }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); answerFrom(intent) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) answerFrom(intent)
        setContent {
            VoiceDeskTheme(darkAlways = true) {
                val lines = Phone.lines
                LaunchedEffect(lines.isEmpty()) { if (lines.isEmpty()) { delay(if (Phone.problem.isEmpty()) 300 else 2500); finish() } }
                Surface(Modifier.fillMaxSize()) {
                    val line = Phone.current
                    if (line == null) Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) { Text(Phone.problem.ifEmpty { t("Beendet", "Ended") }, style = MaterialTheme.typography.titleLarge) }
                    else if (line.state == Phone.State.RINGING) Ringing(line, lines.size > 1) else Talking(line, lines)
                }
            }
        }
    }

    @Composable
    private fun Ringing(line: Phone.Line, second: Boolean) = Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
        Head(line, if (second) t("Zweiter Anruf", "Second call") else t("Eingehender Anruf", "Incoming call"))
        Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
            if (second) Text(t("Beim Annehmen wird das laufende Gespräch gehalten.", "Accepting puts the current call on hold."), Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                Big(t("Ablehnen", "Decline"), Drop, Modifier.weight(1f)) { Phone.hangUp(line.id) }
                Big(t("Annehmen", "Accept"), Take, Modifier.weight(1f)) { answer(line.id) }
            }
        }
    }

    @Composable
    private fun Talking(line: Phone.Line, lines: List<Phone.Line>) {
        var keys by remember { mutableStateOf(false) }
        var typed by remember { mutableStateOf("") }
        var connect by remember { mutableStateOf(false) }
        val active = line.state == Phone.State.ACTIVE
        val held = lines.firstOrNull { it.state == Phone.State.HELD && it.id != line.id }
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
                Head(line, when (line.state) { Phone.State.DIALING -> t("Wird gewählt …", "Calling …"); Phone.State.HELD -> t("Gehalten", "On hold"); else -> duration(line.since) })
                if (held != null) Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), Arrangement.spacedBy(8.dp)) {
                        Text(t("Gehalten: ${held.name}", "On hold: ${held.name}"))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton({ Phone.hold(held.id) }, Modifier.weight(1f)) { Text(t("Wechseln", "Swap")) }
                            if (active) Button({ Phone.join() }, Modifier.weight(1f)) { Text(t("Verbinden", "Connect")) }
                        }
                    }
                }
                if (keys && active) { Text(typed.ifEmpty { " " }, style = MaterialTheme.typography.headlineSmall); Keys(compact = true) { typed = (typed + it).takeLast(20); Phone.tone(it) } }
            }
            Column(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(10.dp)) {
                if (active) {
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                        Switch(t("Stumm", "Mute"), Phone.muted, Modifier.weight(1f), Phone::toggleMute)
                        Switch(t("Tasten", "Keypad"), keys, Modifier.weight(1f)) { keys = !keys }
                    }
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                        Switch(t("Halten", "Hold"), false, Modifier.weight(1f)) { Phone.hold(line.id) }
                        Switch(t("Weiterverbinden", "Transfer"), false, Modifier.weight(1f)) { connect = true }
                    }
                } else if (line.state == Phone.State.HELD) Switch(t("Gespräch fortsetzen", "Resume the call"), true, Modifier.fillMaxWidth()) { Phone.hold(line.id) }
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { Phone.outputs.forEach { o -> Switch(name(o), o == Phone.output, Modifier.weight(1f)) { Phone.use(o) } } }
                Big(t("Auflegen", "Hang up"), Drop, Modifier.fillMaxWidth()) { Phone.hangUp(line.id) }
            }
        }
        if (connect) TransferDialog(line) { connect = false }
    }

    @Composable
    private fun TransferDialog(line: Phone.Line, close: () -> Unit) {
        var number by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = close,
            title = { Text(t("Weiterverbinden", "Transfer")) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(number, { number = it }, label = { Text(t("Nebenstelle oder Rufnummer", "Extension or number")) }, singleLine = true, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone))
                Colleagues.list.take(6).forEach { c -> TextButton({ number = c.number }) { Text("${c.name} (${c.number})") } }
                Text(t("„Erst fragen“ hält das Gespräch und ruft dort an. Danach tippen Sie auf „Verbinden“.", "“Ask first” holds the call and rings there. Then tap “Connect”."), style = MaterialTheme.typography.bodySmall)
            } },
            confirmButton = { TextButton({ Phone.transfer(line.id, number); close() }, enabled = Phone.clean(number).isNotEmpty()) { Text(t("Sofort verbinden", "Connect now")) } },
            dismissButton = { TextButton({ Phone.dial(this@CallActivity, number); close() }, enabled = Phone.clean(number).isNotEmpty()) { Text(t("Erst fragen", "Ask first")) } },
        )
    }

    private fun name(o: Phone.Output) = when (o) { Phone.Output.EAR -> t("Hörer", "Earpiece"); Phone.Output.SPEAKER -> t("Lautsprecher", "Speaker"); Phone.Output.HEADSET -> t("Headset", "Headset") }

    @Composable
    private fun duration(since: Long): String {
        var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
        LaunchedEffect(since) { while (true) { now = SystemClock.elapsedRealtime(); delay(500) } }
        val s = (now - since).coerceAtLeast(0) / 1000
        return "%d:%02d".format(s / 60, s % 60)
    }
}

@Composable
private fun Head(line: Phone.Line, over: String) = Column(Modifier.fillMaxWidth().padding(top = 40.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
    Text(over, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(line.name, style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
    if (line.number.isNotEmpty() && line.number != line.name) Text(line.number, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Switch(text: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = modifier.heightIn(min = 52.dp)
    if (on) Button(onClick, shape) { Text("✓ $text", textAlign = TextAlign.Center) } else OutlinedButton(onClick, shape) { Text(text, textAlign = TextAlign.Center) }
}

@Composable
internal fun Big(text: String, color: Color, modifier: Modifier, onClick: () -> Unit) =
    Button(onClick, modifier.heightIn(min = 68.dp), colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White)) { Text(text, style = MaterialTheme.typography.titleMedium) }

/** Tastenfeld, beim Wählen und im Gespräch dasselbe. Langer Druck auf 0 = +. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun Keys(compact: Boolean = false, onKey: (Char) -> Unit) {
    val letters = mapOf('2' to "ABC", '3' to "DEF", '4' to "GHI", '5' to "JKL", '6' to "MNO", '7' to "PQRS", '8' to "TUV", '9' to "WXYZ", '0' to "+")
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        listOf("123", "456", "789", "*0#").forEach { row ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                row.forEach { key ->
                    Surface(
                        Modifier.weight(1f).heightIn(min = if (compact) 52.dp else 62.dp).then(
                            Modifier.combinedClickableKey(key, onKey),
                        ),
                        shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Column(Modifier.padding(vertical = 6.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                            Text(key.toString(), style = MaterialTheme.typography.headlineSmall)
                            if (!compact) Text(letters[key] ?: " ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableKey(key: Char, onKey: (Char) -> Unit): Modifier =
    this.then(Modifier.combinedClickable(onLongClick = if (key == '0') ({ onKey('+') }) else null, onClick = { onKey(key) }))
