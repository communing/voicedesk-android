// SPDX-FileCopyrightText: 2026 communing
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.voicedesk.phone

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Aufrufe an den eigenen Server. Nie auf dem Hauptfaden. */
object Api {
    class Refused(message: String, val status: Int = 0) : Exception(message)

    /** Eingetippte Adresse → https-Adresse ohne Pfad, oder null. */
    fun clean(server: String): String? {
        val text = server.trim().removeSuffix("/").let { if (it.contains("://")) it else "https://$it" }
        val url = runCatching { URL(text) }.getOrNull() ?: return null
        if (url.protocol != "https" || url.host.isNullOrBlank() || url.userInfo != null) return null
        return "https://${url.host}" + if (url.port in 1..65535 && url.port != 443) ":${url.port}" else ""
    }

    /** Seiten der App: Antwort als Text, weil manche Listen sind. */
    fun text(access: Store.Access, method: String, path: String, body: JSONObject? = null): String = raw(access.server, method, path, body, access.key, 20_000)

    /** Datei (Mailbox-Nachricht, neue Fassung) in den eigenen Speicher laden. */
    fun file(access: Store.Access, path: String, to: java.io.File, progress: (Int) -> Unit = {}) {
        val con = URL("${access.server}/api$path").openConnection() as HttpURLConnection
        try {
            con.connectTimeout = 8000
            con.readTimeout = 30_000
            con.instanceFollowRedirects = false
            con.setRequestProperty("X-VoiceDesk-App", access.key)
            if (con.responseCode != 200) throw Refused(t("Die Datei ließ sich nicht laden (${con.responseCode}).", "The file could not be loaded (${con.responseCode})."))
            val total = con.contentLength
            var done = 0L
            con.inputStream.use { input -> to.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    done += n
                    if (total > 0) progress((done * 100 / total).toInt())
                }
            } }
        } finally {
            con.disconnect()
        }
    }

    /** Verkleinertes Foto als Inhalt der Anfrage. */
    fun photo(access: Store.Access, path: String, jpeg: ByteArray) {
        val con = URL("${access.server}/api$path").openConnection() as HttpURLConnection
        try {
            con.requestMethod = "POST"
            con.connectTimeout = 8000
            con.readTimeout = 60_000
            con.instanceFollowRedirects = false
            con.doOutput = true
            con.setRequestProperty("X-VoiceDesk-App", access.key)
            con.setRequestProperty("X-VD-Lang", if (java.util.Locale.getDefault().language == "de") "de" else "en")
            con.setRequestProperty("Content-Type", "image/jpeg")
            con.setFixedLengthStreamingMode(jpeg.size)
            con.outputStream.use { it.write(jpeg) }
            val status = con.responseCode
            if (status !in 200..299) throw Refused(runCatching { JSONObject(con.errorStream.use { it.readBytes().decodeToString() }).getString("detail") }.getOrDefault(t("Das Foto wurde nicht angenommen ($status).", "The photo was not accepted ($status).")), status)
        } finally {
            con.disconnect()
        }
    }

    private fun call(server: String, method: String, path: String, body: JSONObject?, key: String? = null, patience: Int = 8000): JSONObject =
        raw(server, method, path, body, key, patience).let { if (it.isBlank()) JSONObject() else JSONObject(it) }

    /** Anfrage als Kunde eines Betriebs: ohne Konto, nur mit dem Zeichen aus dem QR-Code. */
    fun guest(server: String, method: String, path: String, token: String, body: JSONObject? = null, device: String? = null): String = raw(server, method, path, body, token, 20_000, "X-Link-Token", device)

    /** Logo eines Betriebs, höchstens 1 MB. */
    fun image(url: String): ByteArray? {
        val con = URL(url).openConnection() as HttpURLConnection
        return try {
            con.connectTimeout = 8000
            con.readTimeout = 15_000
            con.instanceFollowRedirects = false
            if (con.responseCode != 200) null else con.inputStream.use { it.readNBytes(1_000_000) }
        } finally {
            con.disconnect()
        }
    }

    private fun raw(server: String, method: String, path: String, body: JSONObject?, key: String?, patience: Int, header: String = "X-VoiceDesk-App", device: String? = null): String {
        val con = URL("$server/api$path").openConnection() as HttpURLConnection
        try {
            con.requestMethod = method
            con.setRequestProperty("X-VD-Lang", if (java.util.Locale.getDefault().language == "de") "de" else "en")
            con.connectTimeout = 8000
            con.readTimeout = patience
            con.instanceFollowRedirects = false
            key?.let { con.setRequestProperty(header, it) }
            device?.let { con.setRequestProperty("X-Device", it) }
            if (body != null) {
                con.doOutput = true
                con.setRequestProperty("Content-Type", "application/json")
                con.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val status = con.responseCode
            val text = (if (status < 400) con.inputStream else con.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
            if (status !in 200..299) throw Refused(runCatching { JSONObject(text).getString("detail") }.getOrDefault(t("Der Server hat die Anfrage abgelehnt ($status).", "The server refused the request ($status).")), status)
            return text
        } finally {
            con.disconnect()
        }
    }

    /** Der Server richtet dabei einen Anschluss ein, das kann eine halbe Minute dauern. Ein Abbruch verbrauchte den Code. */
    fun pair(server: String, code: String, name: String) = call(server, "POST", "/app/pair", JSONObject().put("code", code).put("name", name), patience = 60_000)
    fun push(access: Store.Access, url: String, p256dh: String, auth: String) =
        call(access.server, "PUT", "/app/push", JSONObject().put("endpoint", url).put("p256dh", p256dh).put("auth", auth), access.key)
    fun ready(access: Store.Access, ring: String): Boolean = call(access.server, "POST", "/app/ready", JSONObject().put("ring", ring), access.key).optString("state") == "ringing"
    fun info(access: Store.Access) = call(access.server, "GET", "/app/info", null, access.key)
    fun leave(access: Store.Access) = call(access.server, "DELETE", "/app/me", null, access.key, 60_000)
}
