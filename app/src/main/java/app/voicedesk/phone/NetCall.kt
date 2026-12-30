// SPDX-FileCopyrightText: 2026 communing
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.voicedesk.phone

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Gespräch übers Internet mit einem Betrieb, ohne Konto und ohne SIP: derselbe Weg wie im Browser (WebSocket zum Server des Betriebs). Es gibt immer nur eins. */
object NetCall {
    enum class State { IDLE, CONNECTING, RINGING, LIVE }

    var state by mutableStateOf(State.IDLE)
    var title by mutableStateOf("")
    var notice by mutableStateOf("")
    var muted by mutableStateOf(false)
    var speaker by mutableStateOf(false)
    var since by mutableLongStateOf(0L)

    private val main = Handler(Looper.getMainLooper())
    private val client by lazy { OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).pingInterval(15, TimeUnit.SECONDS).followRedirects(false).build() }
    private var socket: WebSocket? = null
    private var recorder: Thread? = null
    private var track: AudioTrack? = null
    private var tone: ToneGenerator? = null
    private var app: Context? = null
    @Volatile private var run = 0                      // jede neue Verbindung zählt hoch, damit späte Meldungen der alten nichts mehr bewirken

    /** Auf dem Hauptfaden. [session] holt die einmalige Kennung beim Server. */
    fun start(context: Context, server: String, name: String, session: () -> String) {
        if (state != State.IDLE || Phone.busy) return
        val me = ++run
        app = context.applicationContext
        state = State.CONNECTING; title = name; notice = ""; muted = false; speaker = false; since = 0
        runCatching { ContextCompat.startForegroundService(context, Intent(context, NetCallService::class.java)) }
        thread {
            try {
                val id = session()
                val url = server.replaceFirst("https://", "wss://").replaceFirst("http://", "ws://") + "/api/widget/ws?s=" + java.net.URLEncoder.encode(id, "UTF-8")
                main.post { if (me == run) socket = client.newWebSocket(Request.Builder().url(url).build(), Listener(me)) }
            } catch (e: Exception) {
                main.post { if (me == run) end(why(e)) }
            }
        }
    }

    fun hangUp() { runCatching { socket?.send(JSONObject().put("type", "hangup").toString()) }; end("") }
    fun key(digit: String) { runCatching { socket?.send(JSONObject().put("type", "dtmf").put("digit", digit).toString()) } }

    fun toggleSpeaker() { speaker = !speaker; route() }

    private fun end(text: String) {
        run++
        socket?.close(1000, null)
        socket = null
        recorder = null                                 // der Faden merkt es an `run`
        track?.let { runCatching { it.pause(); it.flush(); it.release() } }
        track = null
        quiet()
        if (text.isNotEmpty()) notice = text
        state = State.IDLE
        app?.let { c ->
            val audio = c.getSystemService(AudioManager::class.java)
            if (Build.VERSION.SDK_INT >= 31) audio.clearCommunicationDevice()
            audio.mode = AudioManager.MODE_NORMAL
            c.stopService(Intent(c, NetCallService::class.java))
        }
    }

    private fun quiet() { tone?.let { runCatching { it.stopTone(); it.release() } }; tone = null }

    private fun route() {
        val audio = app?.getSystemService(AudioManager::class.java) ?: return
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        if (Build.VERSION.SDK_INT >= 31) {
            val list = audio.availableCommunicationDevices
            val headset = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET)
            val want = if (speaker) list.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER } else list.firstOrNull { it.type in headset } ?: list.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
            want?.let { runCatching { audio.setCommunicationDevice(it) } }
        } else @Suppress("DEPRECATION") { audio.isSpeakerphoneOn = speaker }
    }

    private class Listener(val me: Int) : WebSocketListener() {
        override fun onMessage(webSocket: WebSocket, text: String) {
            val m = runCatching { JSONObject(text) }.getOrNull() ?: return
            main.post {
                if (me != run) return@post
                when (m.optString("type")) {
                    "info" -> notice = m.text("text").take(300)
                    "call" -> if (tone == null && state == State.CONNECTING) {
                        state = State.RINGING
                        tone = runCatching { ToneGenerator(AudioManager.STREAM_VOICE_CALL, 60).apply { startTone(ToneGenerator.TONE_SUP_RINGTONE) } }.getOrNull()
                    }
                    "format" -> if (recorder == null) sound(webSocket, m.optInt("in", 16000), m.optInt("out", 24000), me)
                }
            }
        }

        // Der Server schickt erst Ton, wenn jemand abgenommen hat
        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            if (me != run) return
            if (state != State.LIVE) main.post { if (me == run && state != State.LIVE) { quiet(); state = State.LIVE; since = SystemClock.elapsedRealtime() } }
            val data = bytes.toByteArray()
            runCatching { track?.write(data, 0, data.size, AudioTrack.WRITE_NON_BLOCKING) }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null); main.post { if (me == run) end("") } }
        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { main.post { if (me == run) end("") } }
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { Log.i(TAG, "Internet-Gespräch: ${t.javaClass.simpleName}"); main.post { if (me == run) end(t("Die Verbindung ist abgebrochen.", "The connection was lost.")) } }
    }

    @SuppressLint("MissingPermission")                 // gefragt wird vor dem Start (Firms.kt)
    private fun sound(ws: WebSocket, rateIn: Int, rateOut: Int, me: Int) {
        if (rateIn !in 8000..48000 || rateOut !in 8000..48000) return
        route()
        track = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rateOut).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(maxOf(AudioTrack.getMinBufferSize(rateOut, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), rateOut * 2 / 2))       // eine halbe Sekunde Vorrat
            .build().apply { play() }
        recorder = thread(name = "mikrofon") {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
            val frame = rateIn / 50 * 2                 // 20 ms
            val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, rateIn, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(AudioRecord.getMinBufferSize(rateIn, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), frame * 4))
            if (mic.state != AudioRecord.STATE_INITIALIZED) { mic.release(); main.post { if (me == run) end(t("Das Mikrofon lässt sich gerade nicht nutzen.", "The microphone cannot be used right now.")) }; return@thread }
            if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(mic.audioSessionId)?.enabled = true
            if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(mic.audioSessionId)?.enabled = true
            val buffer = ByteArray(frame)
            try {
                mic.startRecording()
                while (me == run) {
                    var n = 0
                    while (n < frame && me == run) { val k = mic.read(buffer, n, frame - n); if (k <= 0) break; n += k }
                    if (n < frame) break
                    if (muted) buffer.fill(0)
                    if (ws.queueSize() < rateIn * 2) ws.send(buffer.toByteString())      // schwaches Netz: lieber eine Lücke als wachsende Verzögerung
                }
            } finally {
                runCatching { mic.stop() }
                mic.release()
            }
        }
    }

    /** Nur für die Bilder der Prüfung. */
    fun pretend(s: State, name: String, seconds: Long = 0) { state = s; title = name; notice = ""; since = SystemClock.elapsedRealtime() - seconds * 1000 }
}

/** Hält Mikrofon und Verbindung am Leben, wenn der Bildschirm ausgeht. */
class NetCallService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == HANG_UP) { NetCall.hangUp(); return START_NOT_STICKY }
        val stop = PendingIntent.getService(this, 5, Intent(this, NetCallService::class.java).setAction(HANG_UP), PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 6, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        val note = NotificationCompat.Builder(this, CHANNEL_QUIET).setSmallIcon(R.drawable.symbol).setContentTitle(NetCall.title).setContentText(t("Gespräch übers Internet", "Call via the internet")).setOngoing(true).setContentIntent(open).addAction(0, t("Auflegen", "Hang up"), stop).build()
        val mic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        runCatching { ServiceCompat.startForeground(this, 2, note, if (mic && Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL) }.onFailure { Log.e(TAG, "Anzeige nicht möglich: ${it.javaClass.simpleName}") }
        return START_NOT_STICKY
    }

    private companion object { const val HANG_UP = "auflegen" }
}
