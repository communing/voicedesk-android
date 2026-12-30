// SPDX-FileCopyrightText: 2026 communing
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.voicedesk.phone

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import org.json.JSONObject
import org.unifiedpush.android.connector.UnifiedPush
import java.security.MessageDigest
import kotlin.concurrent.thread

/** Neuigkeiten und Rückrufe eines Betriebs auf diesem Handy, nur wenn der Kunde es dort einschaltet. Jeder Betrieb bekommt eine eigene Weck-Adresse. */
object FirmPush {
    private fun prefs(context: Context) = context.getSharedPreferences("firmen-neues", Context.MODE_PRIVATE)
    fun instance(firm: Firms.Firm) = "firma-" + MessageDigest.getInstance("SHA-256").digest("${firm.server}|${firm.token}".toByteArray()).take(12).joinToString("") { "%02x".format(it) }
    fun mine(instance: String) = instance.startsWith("firma-")
    fun find(context: Context, instance: String) = Firms.list(context).firstOrNull { instance(it) == instance }
    fun on(context: Context, firm: Firms.Firm) = prefs(context).getBoolean(instance(firm), false)

    /** Auch bei jedem Öffnen des Betriebs: Die Adresse kann sich ändern, und der Server vergisst Handys, die sich lange nicht melden. */
    fun enable(context: Context, firm: Firms.Firm, serverKey: String) {
        prefs(context).edit().putBoolean(instance(firm), true).apply()
        UnifiedPush.saveDistributor(context, context.packageName)
        UnifiedPush.register(context, instance = instance(firm), vapid = serverKey)
    }

    fun disable(context: Context, firm: Firms.Firm) {
        val app = context.applicationContext
        prefs(app).edit().remove(instance(firm)).apply()
        runCatching { UnifiedPush.unregister(app, instance(firm)) }
        thread { runCatching { post(app, firm, JSONObject()) } }
    }

    fun endpoint(context: Context, instance: String, url: String, key: String, auth: String) {
        val firm = find(context, instance)?.takeIf { on(context, it) } ?: return
        thread {
            for (wait in listOf(0L, 2000L, 5000L, 15000L)) {
                Thread.sleep(wait)
                try { post(context, firm, JSONObject().put("endpoint", url).put("p256dh", key).put("auth", auth)); return@thread } catch (_: Api.Refused) { return@thread } catch (_: Exception) { }
            }
        }
    }

    private fun post(context: Context, firm: Firms.Firm, body: JSONObject) = Api.guest(firm.server, "POST", "/firm/push", firm.token, body, Firms.device(context))

    fun message(context: Context, instance: String, data: JSONObject) {
        val firm = find(context, instance)?.takeIf { on(context, it) } ?: return
        when (data.text("firm")) {
            "news" -> note(context, firm, t("Neuigkeit von ${firm.name}", "News from ${firm.name}"))
            "ring" -> if (Regex("[0-9a-f]{24}").matches(data.text("ring"))) FirmRing.wake(context, firm, data.text("ring"))
        }
    }

    /** Auf dem Sperrbildschirm steht nur der Name des Betriebs, nie worum es geht. */
    @SuppressLint("MissingPermission")
    fun note(context: Context, firm: Firms.Firm, title: String) {
        val id = instance(firm)
        val open = PendingIntent.getActivity(context, id.hashCode(), Intent(context, MainActivity::class.java).setAction(OPEN).putExtra("firma", id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val note = NotificationCompat.Builder(context, CHANNEL_NEWS).setSmallIcon(R.drawable.symbol).setContentTitle(title).setContentIntent(open).setAutoCancel(true).build()
        runCatching { NotificationManagerCompat.from(context).notify(id.hashCode(), note) }
    }

    const val OPEN = "app.voicedesk.FIRMA"
}

/** Rückruf eines Betriebs: klingelt wie ein Anruf. Erst das Annehmen baut ein gewöhnliches Internet-Gespräch auf, wohin, bestimmt der Server. */
object FirmRing {
    data class Call(val firm: Firms.Firm, val ring: String)

    var call by mutableStateOf<Call?>(null)
    private val main = Handler(Looper.getMainLooper())

    fun wake(context: Context, firm: Firms.Firm, ring: String) = main.post {
        if (call != null || Phone.busy || NetCall.state != NetCall.State.IDLE) { missed(context, firm); return@post }
        call = Call(firm, ring)
        try {
            ContextCompat.startForegroundService(context, Intent(context, FirmRingService::class.java))
        } catch (e: Exception) {
            Log.e(TAG, "Rückruf: Dienst durfte nicht starten: ${e.javaClass.simpleName}")
            call = null
            missed(context, firm)
        }
    }

    fun missed(context: Context, firm: Firms.Firm) = FirmPush.note(context, firm, t("${firm.name} hat angerufen", "${firm.name} called"))

    /** Antwort des Servers; nie auf dem Hauptfaden. */
    fun tell(context: Context, c: Call, what: String) = JSONObject(Api.guest(c.firm.server, "POST", "/firm/ring", c.firm.token, JSONObject().put("ring", c.ring).put("what", what), Firms.device(context)))

    fun decline(context: Context) {
        val c = call ?: return
        call = null
        val app = context.applicationContext
        thread { runCatching { tell(app, c, "decline") } }
    }

    fun accept(context: Context) {
        val c = call ?: return
        call = null
        val app = context.applicationContext
        NetCall.start(app, c.firm.server, c.firm.name) {
            tell(app, c, "accept").text("session").ifEmpty { throw Api.Refused(t("Der Anruf ist schon vorbei.", "The call is already over.")) }
        }
    }

    /** Nur für die Bilder der Prüfung. */
    fun pretend(firm: Firms.Firm?) { call = firm?.let { Call(it, "0".repeat(24)) } }
}

/** Klingelt und fragt nach, ob der Betrieb noch wartet. */
class FirmRingService : Service() {
    private var lock: PowerManager.WakeLock? = null
    private var asking: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val c = FirmRing.call
        try {
            ServiceCompat.startForeground(this, 3, if (c != null) ringing(c.firm) else quiet(), ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL)
        } catch (e: Exception) {
            Log.e(TAG, "Rückruf: Anzeige nicht möglich: ${e.javaClass.simpleName}")
        }
        if (intent?.action == DECLINE) FirmRing.decline(this)
        if (FirmRing.call == null) { over(); return START_NOT_STICKY }
        if (lock == null) lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "voicedesk:rueckruf").apply { acquire(60_000L) }
        if (asking == null) asking = thread { ask(FirmRing.call!!) }
        return START_NOT_STICKY
    }

    private fun ask(c: FirmRing.Call) {
        val until = System.currentTimeMillis() + 50_000
        var over = false
        while (!over && FirmRing.call == c && System.currentTimeMillis() < until) {
            over = try { FirmRing.tell(this, c, "look").text("state") == "over" } catch (_: Api.Refused) { true } catch (_: Exception) { false }
            if (!over) Thread.sleep(1500)
        }
        Handler(Looper.getMainLooper()).post {
            if (FirmRing.call == c) { FirmRing.call = null; FirmRing.missed(this, c.firm) }
            over()
        }
    }

    private fun over() { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE); stopSelf() }

    private fun screen(answer: Boolean) = PendingIntent.getActivity(this, if (answer) 12 else 11, Intent(this, FirmRingActivity::class.java).putExtra("answer", answer).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun quiet() = NotificationCompat.Builder(this, CHANNEL_QUIET).setSmallIcon(R.drawable.symbol).setContentTitle(t("Anruf beendet", "Call ended")).build()

    private fun ringing(firm: Firms.Firm): Notification = NotificationCompat.Builder(this, CHANNEL_RING).setSmallIcon(R.drawable.symbol).setContentText(t("Rückruf übers Internet", "Callback via the internet"))
        .setCategory(NotificationCompat.CATEGORY_CALL).setPriority(NotificationCompat.PRIORITY_MAX).setOngoing(true).setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setStyle(NotificationCompat.CallStyle.forIncomingCall(Person.Builder().setName(firm.name.ifEmpty { t("Betrieb", "Business") }).setImportant(true).build(),
            PendingIntent.getService(this, 13, Intent(this, FirmRingService::class.java).setAction(DECLINE), PendingIntent.FLAG_IMMUTABLE), screen(true)))
        .setContentIntent(screen(false)).setFullScreenIntent(screen(false), true).build().apply { this.flags = this.flags or Notification.FLAG_INSISTENT }

    override fun onDestroy() { lock?.let { if (it.isHeld) it.release() }; lock = null; super.onDestroy() }

    private companion object { const val DECLINE = "ablehnen" }
}

/** Anruf eines Betriebs im Vollbild, auch auf dem gesperrten Handy. */
class FirmRingActivity : ComponentActivity() {
    private val askMicrophone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) FirmRing.accept(this) else Toast.makeText(this, t("Ohne Mikrofon kann der andere Sie nicht hören.", "Without the microphone the other person cannot hear you."), Toast.LENGTH_LONG).show()
    }

    private fun answer() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) FirmRing.accept(this) else askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); if (intent.getBooleanExtra("answer", false)) answer() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null && intent.getBooleanExtra("answer", false)) answer()
        setContent {
            VoiceDeskTheme(darkAlways = true) {
                val call = FirmRing.call
                val over = call == null && NetCall.state == NetCall.State.IDLE
                LaunchedEffect(over) { if (over) { delay(if (NetCall.notice.isEmpty()) 600 else 3000); finish() } }
                Surface(Modifier.fillMaxSize()) {
                    if (call != null) Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
                        Column(Modifier.fillMaxWidth().padding(top = 40.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                            Text(t("Rückruf übers Internet", "Callback via the internet"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(call.firm.name.ifEmpty { t("Betrieb", "Business") }, style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
                        }
                        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                            Big(t("Ablehnen", "Decline"), Drop, Modifier.weight(1f)) { FirmRing.decline(this@FirmRingActivity) }
                            Big(t("Annehmen", "Accept"), Take, Modifier.weight(1f)) { answer() }
                        }
                    } else if (!over) NetTalk()
                    else Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) { Text(NetCall.notice.ifEmpty { t("Beendet", "Ended") }, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center) }
                }
            }
        }
    }
}
