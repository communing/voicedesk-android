// SPDX-FileCopyrightText: 2026 communing
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.voicedesk.phone

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import org.json.JSONObject
import kotlin.concurrent.thread

/** Ein Gespräch übers Mobilfunknetz zählt in VoiceDesk als „im Gespräch“, wenn man es eingeschaltet hat. Gemeldet wird nur ja oder nein. */
class MobileCallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED || !Store.flag(context, FLAG, false)) return
        val talking = intent.getStringExtra(TelephonyManager.EXTRA_STATE) != TelephonyManager.EXTRA_STATE_IDLE
        if (Store.flag(context, LAST, false) == talking) return           // Android meldet jeden Wechsel mehrfach
        Store.setFlag(context, LAST, talking)
        val access = Store.load(context) ?: return
        val done = goAsync()
        thread {
            runCatching { Api.text(access, "PUT", "/app/state", JSONObject().put("mobile_call", talking)) }
            done.finish()
        }
    }

    companion object {
        const val FLAG = "handygespraech"
        private const val LAST = "handygespraech_stand"
        fun allowed(context: Context) = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
    }
}
