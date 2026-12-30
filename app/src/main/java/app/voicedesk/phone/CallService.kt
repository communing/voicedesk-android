// SPDX-FileCopyrightText: 2026 communing
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.voicedesk.phone

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/** Hält die App vom Weckruf bis zum Ende des Gesprächs wach und zeigt an, was geschieht. */
class CallService : Service() {
    private var lock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val text = intent?.getStringExtra("wake")
        if (Phone.lines.isEmpty()) show(quiet(t("Verbindung wird aufgebaut", "Connecting")), false)
        onWake?.let { it(text.orEmpty()) { stopSelf() }; return START_NOT_STICKY }
        if (lock == null) lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "voicedesk:anruf").apply { acquire(4 * 3600_000L) }
        Phone.onChange = ::changed
        if (text != null) Phone.wake(this, text)
        if (intent?.action == HANG_UP) Phone.current?.let { Phone.hangUp(it.id) }
        changed()
        return START_NOT_STICKY
    }

    private fun changed() {
        val line = Phone.current
        when {
            !Phone.busy -> { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE); stopSelf() }
            line == null -> show(quiet(t("Anruf wird geholt", "Fetching the call")), false)
            line.state == Phone.State.RINGING -> show(ringing(line), Phone.lines.size > 1)
            else -> show(active(line), true)
        }
    }

    private fun show(note: Notification, talking: Boolean) {
        val microphone = talking && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val type = ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL or if (microphone && android.os.Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        try {
            ServiceCompat.startForeground(this, 1, note, type)
        } catch (e: Exception) {
            Log.e(TAG, "Anzeige nicht möglich: ${e.javaClass.simpleName}")
        }
    }

    private fun screen(answer: Boolean) = PendingIntent.getActivity(
        this, if (answer) 2 else 1, Intent(this, CallActivity::class.java).putExtra("answer", answer).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun hangUp() = PendingIntent.getService(this, 3, Intent(this, CallService::class.java).setAction(HANG_UP), PendingIntent.FLAG_IMMUTABLE)

    private fun quiet(text: String) = NotificationCompat.Builder(this, CHANNEL_QUIET).setSmallIcon(R.drawable.symbol).setContentTitle(text).setOngoing(true).build()

    private fun person(line: Phone.Line) = Person.Builder().setName(if (Store.flag(this, "name", true) || line.state != Phone.State.RINGING) line.name else t("Eingehender Anruf", "Incoming call")).setImportant(true).build()

    private fun ringing(line: Phone.Line): Notification = NotificationCompat.Builder(this, if (line.number.isNotEmpty() && Names.key(line.number) in Store.important(this)) CHANNEL_VIP else CHANNEL_RING).setSmallIcon(R.drawable.symbol).setContentText(t("Eingehender Anruf", "Incoming call"))
        .setCategory(NotificationCompat.CATEGORY_CALL).setPriority(NotificationCompat.PRIORITY_MAX).setOngoing(true).setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setStyle(NotificationCompat.CallStyle.forIncomingCall(person(line), hangUp(), screen(true)))
        .setContentIntent(screen(false)).setFullScreenIntent(screen(false), true).build().apply { this.flags = this.flags or Notification.FLAG_INSISTENT }

    private fun active(line: Phone.Line): Notification = NotificationCompat.Builder(this, CHANNEL_QUIET).setSmallIcon(R.drawable.symbol).setContentText(if (line.state == Phone.State.DIALING) t("Wird gewählt", "Calling") else t("Im Gespräch", "On a call"))
        .setCategory(NotificationCompat.CATEGORY_CALL).setOngoing(true).setUsesChronometer(line.since > 0).setWhen(System.currentTimeMillis() - (android.os.SystemClock.elapsedRealtime() - line.since)).setStyle(NotificationCompat.CallStyle.forOngoingCall(person(line), hangUp()))
        .setContentIntent(screen(false)).build()

    override fun onDestroy() {
        Phone.onChange = null
        lock?.let { if (it.isHeld) it.release() }
        lock = null
        super.onDestroy()
    }

    companion object {
        const val HANG_UP = "auflegen"
        var onWake: ((String, () -> Unit) -> Unit)? = null       // nur der Weck-Test der Prüffassung

        /** Gespräch läuft oder wird gewählt: Dienst starten bzw. Anzeige auffrischen. */
        fun show(context: Context) {
            if (Phone.onChange != null) return
            runCatching { ContextCompat.startForegroundService(context, Intent(context, CallService::class.java)) }
        }

        fun wake(context: Context, text: String) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, CallService::class.java).putExtra("wake", text))
            } catch (e: Exception) {
                Log.e(TAG, "Dienst durfte nicht starten: ${e.javaClass.simpleName}")
                Store.note(context, "Weckruf kam an, aber Android ließ die App nicht starten (${e.javaClass.simpleName})")
            }
        }
    }
}
