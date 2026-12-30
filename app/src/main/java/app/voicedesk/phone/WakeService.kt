// SPDX-FileCopyrightText: 2026 communing
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.voicedesk.phone

import android.util.Log
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage

/** Weckruf des eigenen Servers. Google sieht nur, dass etwas kommt; der verschlüsselte Inhalt ist nur eine Kennung. */
class WakeService : PushService() {
    override fun onMessage(message: PushMessage, instance: String) {
        if (!message.decrypted) return
        val text = message.content.decodeToString()
        val data = runCatching { org.json.JSONObject(text) }.getOrNull()
        if (FirmPush.mine(instance)) { data?.let { FirmPush.message(this, instance, it) }; return }
        if (data != null && !data.has("wake") && data.text("title").isNotEmpty()) Notes.news(this, data) else CallService.wake(this, text)
    }

    override fun onNewEndpoint(endpoint: PushEndpoint, instance: String) {
        val keys = endpoint.pubKeySet ?: return
        if (FirmPush.mine(instance)) { FirmPush.endpoint(applicationContext, instance, endpoint.url, keys.pubKey, keys.auth); return }
        Endpoints.changed(this, endpoint.url, keys.pubKey, keys.auth)
    }

    override fun onRegistrationFailed(reason: FailedReason, instance: String) {
        Log.w(TAG, "Wecken nicht eingerichtet: $reason")
        if (!FirmPush.mine(instance)) Endpoints.failed(reason.name)
    }
    override fun onUnregistered(instance: String) { Log.i(TAG, "Wecken abgemeldet") }
}
