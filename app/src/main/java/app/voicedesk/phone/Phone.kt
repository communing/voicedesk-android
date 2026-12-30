// SPDX-FileCopyrightText: 2026 communing
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.voicedesk.phone

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import org.linphone.core.Account
import org.linphone.core.Address
import org.linphone.core.AudioDevice
import org.linphone.core.Call
import org.linphone.core.Core
import org.linphone.core.CoreListenerStub
import org.linphone.core.Factory
import org.linphone.core.GlobalState
import org.linphone.core.MediaEncryption
import org.linphone.core.Reason
import org.linphone.core.RegistrationState
import org.linphone.core.TransportType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Der Telefonteil. Linphone läuft nur, wenn es gebraucht wird: vom Weckruf bis zum Ende eines Anrufs und solange die App offen ist.
 * Danach meldet sich das Handy ab, damit es im Schlaf keinen Akku braucht. Alles läuft auf dem Hauptfaden.
 */
object Phone {
    enum class State { DIALING, RINGING, ACTIVE, HELD }

    /** Ein Gespräch, wie es die Oberfläche zeigt. */
    data class Line(val id: Int, val name: String, val number: String, val state: State, val incoming: Boolean, val since: Long = 0)

    var lines by mutableStateOf(emptyList<Line>())
        private set
    var waking by mutableStateOf(false)
        private set
    var muted by mutableStateOf(false)
        private set
    /** Warum der letzte Anruf nicht zustande kam, kurz angezeigt. */
    var problem by mutableStateOf("")
    var registered by mutableStateOf(false)
        private set

    enum class Output { EAR, SPEAKER, HEADSET }
    var output by mutableStateOf(Output.EAR)
        private set
    var outputs by mutableStateOf(listOf(Output.EAR, Output.SPEAKER))
        private set

    val busy get() = waking || lines.isNotEmpty()
    val current get() = lines.firstOrNull { it.state == State.RINGING } ?: lines.firstOrNull { it.state == State.ACTIVE || it.state == State.DIALING } ?: lines.firstOrNull()

    /** Der Dienst zeigt an, was hier geschieht. */
    var onChange: (() -> Unit)? = null
    var onCore: ((Core) -> Unit)? = null         // nur die Prüffassung
    var off = false                               // Bilder-Test auf dem Rechner: ohne Linphone
    fun pretend(shown: List<Line>) { lines = shown }

    /** So lange wartet das wache Handy auf den Anruf. Die Prüffassung im langsamen Emulator braucht mehr. */
    var waitMs = 25_000L
    private val main = Handler(Looper.getMainLooper())
    private var app: Context? = null
    private var core: Core? = null
    private val calls = linkedMapOf<Int, Call>()
    private var nextId = 1
    private var pending: String? = null          // Kennung des Weckrufs, für den noch „bereit“ zu melden ist
    private var toDial: Pair<String, String>? = null
    private var visible = false                  // App ist offen: Linphone bleibt an
    private var stopping = false
    private var woken = 0L
    private var times = StringBuilder()

    private fun mark(what: String) { if (woken > 0) times.append(" · ").append(what).append(" ").append(String.format(Locale.GERMAN, "%.1f s", (SystemClock.elapsedRealtime() - woken) / 1000.0)) }

    private val giveUp = Runnable { if (waking) wakeOver("kein Anruf") }
    private val rest = Runnable { if (!busy && !visible) stop() }

    // ── An und aus ───────────────────────────────────────────────────────────────────────────────────────────────────

    /** Die App ist offen oder nicht: offen bleibt das Handy angemeldet, damit Wählen sofort geht. */
    fun visible(context: Context, now: Boolean) {
        app = context.applicationContext
        visible = now
        main.removeCallbacks(rest)
        if (now) ensure() else main.postDelayed(rest, 8000)
    }

    fun restart() { if (!busy) { stop(); main.postDelayed({ if (visible) ensure() }, 1500) } }

    private fun ensure(): Core? {
        val context = app ?: return null
        if (off) return null
        val access = Store.load(context) ?: return null
        if (stopping) return null                // onGlobalStateChanged startet danach neu
        return core ?: start(context, access)
    }

    private fun stop() {
        val c = core ?: return
        stopping = true
        registered = false
        c.stopAsync()
    }

    private fun start(context: Context, access: Store.Access): Core {
        val factory = Factory.instance()
        factory.setLoggerDomain("LIN")
        factory.enableLogcatLogs(false)
        val c = factory.createCore(null, null, context)
        core = c
        c.addListener(listener)
        c.setUserAgent("VoiceDesk-App", BuildInfo.version(context))
        c.isPushNotificationEnabled = false       // Linphones eigener Weckdienst bleibt aus
        c.autoIterateBackgroundSchedule = 20      // sonst reagiert Linphone im Hintergrund nur alle 500 ms
        c.isNativeRingingEnabled = false          // das Klingeln macht die Mitteilung
        c.isVibrationOnIncomingCallEnabled = false
        c.ring = null
        c.maxCalls = 3
        c.useRfc2833ForDtmf = true
        c.mediaEncryption = MediaEncryption.SRTP
        c.isMediaEncryptionMandatory = true
        c.transports = c.transports.apply { udpPort = 0; tcpPort = 0; tlsPort = -1 }
        onCore?.invoke(c)
        c.start()
        c.addAuthInfo(factory.createAuthInfo(access.user, null, access.password, null, null, access.host))
        val params = c.createAccountParams()
        params.identityAddress = factory.createAddress("sip:${access.user}@${access.host}")
        params.serverAddress = factory.createAddress("sip:${access.host}:${access.port};transport=tls")!!.apply { transport = TransportType.Tls }
        params.expires = 600
        params.isRegisterEnabled = true
        params.pushNotificationAllowed = false
        params.isPublishEnabled = false
        val account = c.createAccount(params)
        c.addAccount(account)
        c.defaultAccount = account
        mark("gestartet")
        return c
    }

    // ── Weckruf ──────────────────────────────────────────────────────────────────────────────────────────────────────

    fun wake(context: Context, text: String) {
        app = context.applicationContext
        val ring = runCatching { JSONObject(text).getString("wake") }.getOrNull()
        if (ring == null || Store.load(context) == null) { onChange?.invoke(); return }
        if (!waking) {
            woken = SystemClock.elapsedRealtime()
            times = StringBuilder()
            waking = true
        }
        pending = ring
        main.removeCallbacks(giveUp)
        main.postDelayed(giveUp, waitMs)
        val running = core
        if (running == null) ensure() else if (!stopping) running.refreshRegisters()
        onChange?.invoke()
    }

    private fun reportReady() {
        val ring = pending ?: return
        val access = app?.let { Store.load(it) } ?: return
        pending = null
        mark("angemeldet")
        thread {
            val ringing = try { Api.ready(access, ring) } catch (e: Exception) { Log.w(TAG, "Bereit-Meldung: ${e.javaClass.simpleName}"); null }
            main.post { if (ringing != true && waking && pending == null) wakeOver(if (ringing == null) "Server nicht erreicht" else "Anruf schon vorbei") }
        }
    }

    private fun wakeOver(why: String) {
        if (!waking) return
        main.removeCallbacks(giveUp)
        waking = false
        pending = null
        app?.let { Store.note(it, SimpleDateFormat("dd.MM. HH:mm:ss", Locale.GERMAN).format(Date()) + times + " · " + why) }
        woken = 0
        changed()
    }

    // ── Wählen ───────────────────────────────────────────────────────────────────────────────────────────────────────

    /** Nur was sich wählen lässt: Ziffern, * und #, vorn auch +. */
    fun clean(number: String): String = number.trim().let { if (it.startsWith("+")) "+" + it.filter(Char::isDigit) else it.filter { c -> c.isDigit() || c == '*' || c == '#' } }

    /** Der letzte Anruf scheiterte am Internet: Dann bietet die App das Mobilfunknetz an. */
    var offline by mutableStateOf("")

    fun dial(context: Context, number: String, name: String = "") {
        app = context.applicationContext
        offline = ""
        val target = clean(number)
        if (target.isEmpty()) return
        problem = ""
        toDial = target to name
        val c = ensure()
        if (c != null && c.globalState == GlobalState.On) placeCall(c)
        // sonst wählt onGlobalStateChanged, sobald Linphone bereit ist
    }

    private fun address(c: Core, number: String): Address? = c.defaultAccount?.params?.identityAddress?.clone()?.apply {
        username = number
        displayName = null
        transport = TransportType.Tls
        Store.load(app!!)?.let { port = it.port }
    }

    private fun placeCall(c: Core) {
        val (number, name) = toDial ?: return
        toDial = null
        val to = address(c, number) ?: return
        val params = c.createCallParams(null) ?: return
        val call = c.inviteAddressWithParams(to, params)
        if (call == null) { problem = t("Der Anruf ließ sich nicht starten.", "The call could not be started."); return }
        put(call, Line(idOf(call), name.ifBlank { number }, number, State.DIALING, false))
        route(true)
    }

    // ── Gespräche ────────────────────────────────────────────────────────────────────────────────────────────────────

    private fun idOf(call: Call): Int = calls.entries.firstOrNull { it.value == call }?.key ?: nextId++.also { calls[it] = call }

    private fun put(call: Call, line: Line) {
        calls[line.id] = call
        lines = if (lines.any { it.id == line.id }) lines.map { if (it.id == line.id) line else it } else lines + line
        changed()
    }

    private fun changed() {
        onChange?.invoke()
        if (busy) app?.let { CallService.show(it) } else if (!visible) { main.removeCallbacks(rest); main.postDelayed(rest, 1000) }
    }

    private val listener = object : CoreListenerStub() {
        override fun onAccountRegistrationStateChanged(core: Core, account: Account, state: RegistrationState, message: String) {
            Log.i(TAG, "Anmeldung: $state $message")
            registered = state == RegistrationState.Ok
            if (state == RegistrationState.Ok) reportReady()
        }

        override fun onGlobalStateChanged(core: Core, state: GlobalState, message: String) {
            if (state == GlobalState.On && core == this@Phone.core) placeCall(core)
            if (state == GlobalState.Off && core == this@Phone.core) {
                core.removeListener(this)
                this@Phone.core = null
                stopping = false
                if (waking || visible || toDial != null) ensure()      // während des Beendens kam schon das Nächste
            }
        }

        override fun onAudioDevicesListUpdated(core: Core) = route(false)

        override fun onCallStateChanged(core: Core, call: Call, state: Call.State?, message: String) {
            Log.i(TAG, "Gespräch: $state $message")
            val known = lines.firstOrNull { calls[it.id] == call }
            when (state) {
                Call.State.IncomingReceived, Call.State.PushIncomingReceived -> {
                    if (lines.size >= 2) { call.decline(Reason.Busy); return }
                    val from = call.remoteAddress
                    val number = from.username.orEmpty()
                    mark("klingelt")
                    put(call, Line(idOf(call), from.displayName?.takeIf { it.isNotBlank() } ?: number.ifBlank { t("Unbekannt", "Unknown") }, number, State.RINGING, true))
                    wakeOver("klingelt")
                }
                Call.State.StreamsRunning -> known?.let {
                    val first = it.state == State.DIALING || it.state == State.RINGING
                    put(call, it.copy(state = State.ACTIVE, since = if (it.since == 0L) SystemClock.elapsedRealtime() else it.since))
                    route(first)
                }
                Call.State.Paused, Call.State.PausedByRemote -> known?.let { put(call, it.copy(state = State.HELD)) }
                Call.State.Error -> {
                    problem = reason(call.reason)
                    if (known?.incoming == false && call.reason in setOf(Reason.IOError, Reason.NoResponse, Reason.None, Reason.Unknown)) offline = known.number
                    drop(call)
                }
                Call.State.End, Call.State.Released -> {
                    // „Woanders angenommen“ meldet Linphone eigens, das ist kein verpasster Anruf
                    if (known?.incoming == true && known.state == State.RINGING && call.callLog.status == Call.Status.Missed) app?.let { Notes.missed(it, known) }
                    drop(call)
                }
                else -> Unit
            }
        }
    }

    private fun drop(call: Call) {
        val id = calls.entries.firstOrNull { it.value == call }?.key ?: return
        calls.remove(id)
        if (lines.none { it.id == id }) return
        lines = lines.filter { it.id != id }
        if (lines.isEmpty()) {
            muted = false
            core?.isMicEnabled = true
            output = Output.EAR
        }
        changed()
    }

    private fun reason(why: Reason?): String = when (why) {
        Reason.Busy -> t("Besetzt.", "Busy.")
        Reason.NotAnswered, Reason.TemporarilyUnavailable -> t("Nicht erreichbar.", "Not available.")
        Reason.NotFound, Reason.AddressIncomplete -> t("Diese Nummer gibt es nicht.", "This number does not exist.")
        Reason.Declined -> t("Abgelehnt.", "Declined.")
        Reason.Forbidden, Reason.Unauthorized -> t("Diese Nummer dürfen Sie nicht wählen.", "You may not dial this number.")
        Reason.IOError, Reason.NoResponse -> t("Der Server ist nicht erreichbar.", "The server cannot be reached.")
        else -> t("Der Anruf kam nicht zustande.", "The call did not go through.")
    }

    fun answer(id: Int) { calls[id]?.accept() }

    fun hangUp(id: Int) {
        val call = calls[id] ?: return
        if (lines.firstOrNull { it.id == id }?.state == State.RINGING) call.decline(Reason.Declined) else call.terminate()
    }

    fun hold(id: Int) {
        val call = calls[id] ?: return
        if (lines.firstOrNull { it.id == id }?.state == State.HELD) { calls.values.filter { it != call && it.state == Call.State.StreamsRunning }.forEach { it.pause() }; call.resume() } else call.pause()
    }

    fun tone(key: Char) { lines.firstOrNull { it.state == State.ACTIVE }?.let { calls[it.id]?.sendDtmf(key) } }

    /** Ohne Rückfrage: der Gesprächspartner wird gleich zu [number] verbunden. */
    fun transfer(id: Int, number: String) {
        val c = core ?: return
        val to = address(c, clean(number)) ?: return
        calls[id]?.transferTo(to)
    }

    /** Mit Rückfrage: die beiden Gespräche miteinander verbinden. */
    fun join() {
        val held = lines.firstOrNull { it.state == State.HELD }?.let { calls[it.id] } ?: return
        val active = lines.firstOrNull { it.state == State.ACTIVE }?.let { calls[it.id] } ?: return
        held.transferToAnother(active)
    }

    fun toggleMute() {
        val c = core ?: return
        c.isMicEnabled = !c.isMicEnabled
        muted = !c.isMicEnabled
    }

    // ── Wo der Ton herauskommt ───────────────────────────────────────────────────────────────────────────────────────

    private val headsets = listOf(AudioDevice.Type.Bluetooth, AudioDevice.Type.HearingAid, AudioDevice.Type.Headset, AudioDevice.Type.Headphones, AudioDevice.Type.GenericUsb)

    private fun device(kind: Output, capability: AudioDevice.Capabilities): AudioDevice? {
        val types = when (kind) { Output.EAR -> listOf(AudioDevice.Type.Earpiece); Output.SPEAKER -> listOf(AudioDevice.Type.Speaker); Output.HEADSET -> headsets }
        val all = core?.audioDevices.orEmpty()
        return types.firstNotNullOfOrNull { type -> all.firstOrNull { it.type == type && it.hasCapability(capability) } }
    }

    fun use(kind: Output) {
        val out = device(kind, AudioDevice.Capabilities.CapabilityPlay) ?: return
        // Ein Kopfhörer ohne Mikrofon nimmt das des Handys
        val mic = (if (kind == Output.HEADSET) device(kind, AudioDevice.Capabilities.CapabilityRecord) else null)
            ?: core?.audioDevices?.firstOrNull { it.type == AudioDevice.Type.Microphone && it.hasCapability(AudioDevice.Capabilities.CapabilityRecord) }
        calls.values.forEach { it.outputAudioDevice = out; if (mic != null) it.inputAudioDevice = mic }
        output = kind
        Log.i(TAG, "Ton über ${out.type}, Mikrofon ${mic?.type}")
    }

    /** Ein verbundenes Headset hat Vorrang, auch wenn es erst im Gespräch dazukommt. Ohne geht es zurück zum Hörer. */
    private fun route(fresh: Boolean) {
        val had = Output.HEADSET in outputs
        outputs = Output.entries.filter { device(it, AudioDevice.Capabilities.CapabilityPlay) != null }
        val has = Output.HEADSET in outputs
        if (lines.none { it.state == State.ACTIVE || it.state == State.DIALING }) return
        when {
            has && (fresh || !had) -> use(Output.HEADSET)
            !has && output == Output.HEADSET -> use(Output.EAR)
            fresh -> use(output)
        }
    }
}

object BuildInfo {
    fun version(context: Context): String = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    fun number(context: Context): Int = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toInt()
}

/** Text in der Sprache des Handys: deutsch oder englisch. */
fun t(de: String, en: String): String = if (Locale.getDefault().language == "de") de else en
