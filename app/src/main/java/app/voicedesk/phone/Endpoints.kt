// SPDX-FileCopyrightText: 2026 communing
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.voicedesk.phone

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.unifiedpush.android.connector.UnifiedPush
import kotlin.concurrent.thread

/** Weck-Adresse dieses Handys: bei Google holen, beim eigenen Server hinterlegen. */
object Endpoints {
    var listener: ((String, String, String) -> Unit)? = null     // nur der Weck-Test der Prüffassung
    var state by mutableStateOf("")
    var ready by mutableStateOf(false)

    fun request(context: Context, serverKey: String) {
        if (!ready) state = t("wird eingerichtet", "being set up")
        UnifiedPush.saveDistributor(context, context.packageName)
        UnifiedPush.register(context, vapid = serverKey)
    }

    fun failed(reason: String) { ready = false; state = t("geht nicht ($reason)", "not working ($reason)") }

    fun changed(context: Context, url: String, key: String, auth: String) {
        listener?.let { it(url, key, auth); return }
        val access = Store.load(context) ?: return
        thread {
            for (wait in listOf(0L, 2000L, 5000L, 15000L)) {
                Thread.sleep(wait)
                try {
                    Api.push(access, url, key, auth)
                    state = t("bereit", "ready")
                    ready = true
                    return@thread
                } catch (e: Api.Refused) {
                    state = e.message.orEmpty()
                    return@thread
                } catch (_: Exception) {
                    state = t("Server nicht erreicht", "server not reached")
                }
            }
        }
    }
}
