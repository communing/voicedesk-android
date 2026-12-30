// SPDX-FileCopyrightText: 2026 communing
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.voicedesk.phone

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.media.AudioAttributes
import android.media.RingtoneManager

const val TAG = "VDAPP"
const val CHANNEL_RING = "klingeln"
const val CHANNEL_QUIET = "leise"
const val CHANNEL_NEWS = "neues"
const val CHANNEL_MISSED = "verpasst"
const val CHANNEL_VIP = "wichtig"

/** Eigener Kanal für wichtige Anrufer: Er darf „Bitte nicht stören“ übergehen, sobald man es dem Handy erlaubt hat. Android liest das nur beim Anlegen, deshalb nach der Erlaubnis noch einmal. */
fun vip(context: android.content.Context) {
    val manager = context.getSystemService(NotificationManager::class.java)
    if (manager.isNotificationPolicyAccessGranted && manager.getNotificationChannel(CHANNEL_VIP)?.canBypassDnd() == false) manager.deleteNotificationChannel(CHANNEL_VIP)
    manager.createNotificationChannel(NotificationChannel(CHANNEL_VIP, t("Wichtige Anrufer", "Important callers"), NotificationManager.IMPORTANCE_HIGH).apply {
        setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        enableVibration(true)
        vibrationPattern = longArrayOf(0, 1000, 1000)
        setBypassDnd(true)
    })
}

open class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL_RING, "Eingehende Anrufe", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
            )
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 1000, 1000)
        })
        vip(this)
        manager.createNotificationChannel(NotificationChannel(CHANNEL_MISSED, t("Verpasste Anrufe", "Missed calls"), NotificationManager.IMPORTANCE_DEFAULT))
        manager.createNotificationChannel(NotificationChannel(CHANNEL_NEWS, t("Rückrufe, Termine, Mailbox", "Callbacks, appointments, mailbox"), NotificationManager.IMPORTANCE_DEFAULT))
        manager.createNotificationChannel(NotificationChannel(CHANNEL_QUIET, "Verbindung", NotificationManager.IMPORTANCE_LOW))
    }
}
