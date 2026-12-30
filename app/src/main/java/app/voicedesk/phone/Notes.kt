// SPDX-FileCopyrightText: 2026 communing
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.voicedesk.phone

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.json.JSONObject

/** Mitteilungen außerhalb eines Gesprächs. Das Anliegen eines Anrufers steht nie darin, der Name nur, wenn man es eingeschaltet hat. */
object Notes {
    /** Vom Server: {"title", "body", "url", "urgent"}. */
    fun news(context: Context, d: JSONObject) {
        val url = d.text("url")
        show(context, url.ifEmpty { "neu" }.hashCode(), builder(context, CHANNEL_NEWS, d.text("title"), d.text("body"), open(context, url)).setPriority(if (d.optBoolean("urgent")) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT))
    }

    fun missed(context: Context, line: Phone.Line) {
        val name = if (Store.flag(context, "name", true)) line.name else ""
        val note = builder(context, CHANNEL_MISSED, t("Verpasster Anruf", "Missed call"), name, open(context, "/calls"))
        if (line.number.length > 1 && line.number.all { it.isDigit() || it == '+' }) note.addAction(0, t("Zurückrufen", "Call back"),
            PendingIntent.getActivity(context, line.number.hashCode(), Intent(context, MainActivity::class.java).setData(Uri.fromParts("tel", line.number, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE))
        show(context, "a${line.number}".hashCode(), note)
    }

    private fun open(context: Context, url: String) = PendingIntent.getActivity(context, url.hashCode(), Intent(context, MainActivity::class.java).setAction(OPEN).putExtra("url", url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun builder(context: Context, channel: String, title: String, text: String, tap: PendingIntent) = NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.symbol)
        .setContentTitle(title).setContentText(text.ifEmpty { null }).setContentIntent(tap).setAutoCancel(true)

    @SuppressLint("MissingPermission")                   // ohne Erlaubnis zeigt Android einfach nichts
    private fun show(context: Context, id: Int, note: NotificationCompat.Builder) { runCatching { NotificationManagerCompat.from(context).notify(id or 0x1000, note.build()) } }

    const val OPEN = "app.voicedesk.OPEN"

    /** Seite einer Mitteilung → Reiter und Vorgang. Nur eigene Pfade, nie eine fremde Adresse. */
    fun place(url: String): Pair<Int, Int>? = when {
        url.startsWith("/followups") -> 1 to (url.removePrefix("/followups/").toIntOrNull() ?: 0)
        url.startsWith("/mailboxes") -> 2 to 0
        url.startsWith("/calls") -> 0 to 0
        else -> null
    }
}
