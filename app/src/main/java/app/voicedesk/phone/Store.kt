// SPDX-FileCopyrightText: 2026 communing
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.voicedesk.phone

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Zugang dieses Handys. Verschlüsselt mit einem Schlüssel, den Android im gesicherten Speicher hält und nie herausgibt. */
object Store {
    data class Access(val server: String, val key: String, val pushKey: String, val phone: String, val app: String, val host: String, val port: Int, val user: String, val password: String)

    private const val ALIAS = "zugang"
    private fun prefs(context: Context) = context.getSharedPreferences("app", Context.MODE_PRIVATE)

    private fun secret(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build(),
            )
        }.generateKey()
    }

    fun save(context: Context, server: String, answer: JSONObject) {
        val plain = JSONObject(answer.toString()).put("server", server).toString().toByteArray()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, secret()) }
        prefs(context).edit().putString("zugang", Base64.encodeToString(cipher.iv + cipher.doFinal(plain), Base64.NO_WRAP)).apply()
    }

    fun load(context: Context): Access? = runCatching {
        val raw = Base64.decode(prefs(context).getString("zugang", null) ?: return null, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, raw, 0, 12)) }
        val data = JSONObject(String(cipher.doFinal(raw, 12, raw.size - 12)))
        val sip = data.getJSONObject("sip")
        Access(
            data.getString("server"), data.getString("key"), data.getString("push_key"), data.getString("phone"), data.getString("app"),
            sip.getString("host"), sip.getInt("port"), sip.getString("user"), sip.getString("password"),
        )
    }.getOrNull()

    fun flag(context: Context, name: String, default: Boolean): Boolean = prefs(context).getBoolean("schalter_$name", default)
    fun setFlag(context: Context, name: String, on: Boolean) = prefs(context).edit().putBoolean("schalter_$name", on).apply()

    /** Einwahl der Firma, gemerkt für den Fall ohne Internet. */
    fun dialIn(context: Context): JSONObject? = prefs(context).getString("einwahl", null)?.let { JSONObject(it) }
    fun setDialIn(context: Context, value: JSONObject?) = prefs(context).edit().putString("einwahl", value?.toString()).apply()

    /** Nummern, die auch bei „Bitte nicht stören“ klingeln. Bleiben auf dem Handy. */
    fun important(context: Context): Set<String> = prefs(context).getStringSet("wichtig", emptySet()).orEmpty()
    fun setImportant(context: Context, numbers: List<String>, on: Boolean) = prefs(context).edit().putStringSet("wichtig", numbers.map(Names::key).toSet().let { if (on) important(context) + it else important(context) - it }).apply()

    fun clear(context: Context) = prefs(context).edit().clear().apply()

    /** Die letzten Weckrufe mit ihren Zeiten, nur für die Auswertung der Probe. Ohne Nummern. */
    fun note(context: Context, line: String) {
        val list = JSONArray(prefs(context).getString("verlauf", "[]"))
        val all = listOf(line) + (0 until list.length()).map { list.getString(it) }
        prefs(context).edit().putString("verlauf", JSONArray(all.take(20)).toString()).apply()
    }

    fun notes(context: Context): List<String> = JSONArray(prefs(context).getString("verlauf", "[]")).let { a -> (0 until a.length()).map { a.getString(it) } }
}
