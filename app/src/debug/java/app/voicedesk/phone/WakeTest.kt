// SPDX-FileCopyrightText: 2026 communing
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.voicedesk.phone

import android.app.Activity
import android.os.Bundle
import android.util.Log
import org.json.JSONObject
import kotlin.concurrent.thread

/** Nur in der Prüffassung. Weck-Test (pruefung/wecken.py): liest Adresse und Zeiten aus dem Protokoll des Emulators. */
class WakeTestActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        getSharedPreferences("pruefung", MODE_PRIVATE).edit().putBoolean("wecken", true).commit()
        TestApp.arm()
        intent.getStringExtra("vapid")?.let { Endpoints.request(this, it) }
    }
}

class TestApp : App() {
    override fun onCreate() {
        super.onCreate()
        Phone.waitMs = 300_000
        Phone.onCore = {                                    // Wegwerf-Asterisk mit eigenem Zertifikat, Protokoll von Linphone an
            it.verifyServerCertificates(false)
            it.verifyServerCn(false)
            org.linphone.core.Factory.instance().setDebugMode(true, "LIN")
            org.linphone.core.Factory.instance().enableLogcatLogs(true)
        }
        if (getSharedPreferences("pruefung", MODE_PRIVATE).getBoolean("wecken", false)) arm()
    }

    companion object {
        fun arm() {
            CallService.onWake = { text, done ->
                Log.i(TAG, "TEST-DIENST $text ${System.currentTimeMillis()}")
                thread {
                    val ok = runCatching { java.net.Socket().use { it.connect(java.net.InetSocketAddress("fcm.googleapis.com", 443), 5000) } }.isSuccess
                    Log.i(TAG, "TEST-NETZ $text $ok ${System.currentTimeMillis()}")
                    done()
                }
            }
            Endpoints.listener = { url, key, auth -> Log.i(TAG, "TEST-ADRESSE $url $key $auth") }
        }
    }
}

/** Klingel-Test ohne Google (pruefung/klingeln.sh): trägt einen Wegwerf-Zugang ein und spielt den Weckruf. */
class RingTestActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent.getStringExtra("zugang")?.let { Store.save(this, "http://10.0.2.2:8000", JSONObject(it)); Log.i(TAG, "TEST-ZUGANG ${Store.load(this)?.user}") }
        intent.getStringExtra("wake")?.let { CallService.wake(this, JSONObject().put("wake", it).toString()) }
        finish()
    }
}
