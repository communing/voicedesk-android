// SPDX-FileCopyrightText: 2026 communing
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.voicedesk.phone

import android.Manifest
import android.accounts.AbstractAccountAuthenticator
import android.accounts.Account
import android.accounts.AccountAuthenticatorResponse
import android.accounts.AccountManager
import android.app.Service
import android.content.AbstractThreadedSyncAdapter
import android.content.ContentProviderClient
import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SyncResult
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts
import androidx.core.content.ContextCompat
import org.json.JSONObject
import android.provider.ContactsContract.CommonDataKinds.Phone as Tel

/** VoiceDesk-Adressbuch in den Kontakten des Handys, als eigenes Konto „VoiceDesk“. Eigene Kontakte in beide Richtungen, Firma und Kollegen nur zum Lesen.
 *  Übrige Kontakte des Handys gehen nie an den Server: Gelesen wird hier nur, was in diesem Konto liegt. */
object AddressBook {
    val BOOKS = listOf(Book.OWN, Book.FIRM, Book.STAFF)
    private const val AUTHORITY = ContactsContract.AUTHORITY
    private fun type(context: Context) = context.getString(R.string.konto_art)
    private fun account(context: Context, access: Store.Access) = Account("VoiceDesk ${access.phone}", type(context))
    private fun all(context: Context) = AccountManager.get(context).getAccountsByType(type(context))

    fun allowed(context: Context) = listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS).all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
    fun on(context: Context, book: String) = Store.flag(context, "buch_$book", false)
    fun any(context: Context) = BOOKS.any { on(context, it) }

    fun set(context: Context, access: Store.Access, book: String, on: Boolean) {
        Store.setFlag(context, "buch_$book", on)
        if (!any(context)) { remove(context); return }
        val account = account(context, access)
        if (all(context).none { it.name == account.name }) {
            remove(context)
            AccountManager.get(context).addAccountExplicitly(account, null, null)
            // Ohne Gruppen zeigt die Kontakte-App die Einträge sonst nicht
            context.contentResolver.insert(asSync(ContactsContract.Settings.CONTENT_URI, account), ContentValues().apply {
                put(ContactsContract.Settings.ACCOUNT_NAME, account.name); put(ContactsContract.Settings.ACCOUNT_TYPE, account.type); put(ContactsContract.Settings.UNGROUPED_VISIBLE, 1)
            })
            ContentResolver.setIsSyncable(account, AUTHORITY, 1)
            ContentResolver.setSyncAutomatically(account, AUTHORITY, true)
            ContentResolver.addPeriodicSync(account, AUTHORITY, Bundle.EMPTY, 4 * 3600)
        }
        now(context)
    }

    /** Gleich abgleichen: nach einem Schalter, einer Änderung in der App und beim Öffnen. */
    fun now(context: Context) { if (any(context)) all(context).forEach { ContentResolver.requestSync(it, AUTHORITY, Bundle().apply { putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true); putBoolean(ContentResolver.SYNC_EXTRAS_EXPEDITED, true) }) } }

    /** Mit dem Konto verschwinden alle seine Kontakte vom Handy. */
    fun remove(context: Context) = all(context).forEach { AccountManager.get(context).removeAccountExplicitly(it) }

    private fun asSync(uri: Uri, account: Account): Uri = uri.buildUpon().appendQueryParameter(ContactsContract.CALLER_IS_SYNCADAPTER, "true")
        .appendQueryParameter(RawContacts.ACCOUNT_NAME, account.name).appendQueryParameter(RawContacts.ACCOUNT_TYPE, account.type).build()

    // ── Abgleich ─────────────────────────────────────────────────────────────────────────────────────────────────────

    private class Row(val id: Long, val source: String, val base: String, val dirty: Boolean, val deleted: Boolean)

    fun sync(context: Context, account: Account, result: SyncResult) {
        val access = Store.load(context)
        if (access == null || !allowed(context)) return
        if (account.name != account(context, access).name) { AccountManager.get(context).removeAccountExplicitly(account); return }     // von einer früheren Verbindung
        try {
            val me = access.obj("/station/me")
            if (!me.optBoolean("dav")) { remove(context); BOOKS.forEach { Store.setFlag(context, "buch_$it", false) }; return }          // Recht entzogen
            val writes = me.optJSONObject("areas")?.text("contacts").orEmpty() != "view"
            val rows = rows(context, account)
            val own = if (on(context, Book.OWN) || on(context, Book.FIRM)) access.obj("/station/contacts") else JSONObject()
            val books = if (on(context, Book.OWN)) push(context, account, access, own, rows, writes, result) else own
            val want = linkedMapOf<String, Triple<Card, String, Boolean>>()          // Kennung → Kontakt, Nebenstelle, nur lesen
            if (on(context, Book.OWN)) books.items("own").forEach { want["${Book.OWN}:${it.optInt("id")}"] = Triple(Book.card(it), "", !writes) }
            if (on(context, Book.FIRM)) books.items("shared").forEach { want["${Book.FIRM}:${it.optInt("id")}"] = Triple(Book.card(it), "", true) }
            if (on(context, Book.STAFF)) me.items("directory").forEach { want["${Book.STAFF}:${it.optInt("id")}"] = Triple(Book.staff(it), it.text("number"), true) }
            pull(context, account, rows(context, account), want, result)
        } catch (e: Api.Refused) {
            if (e.status == 401) remove(context) else result.stats.numIoExceptions++
        } catch (e: Exception) {
            result.stats.numIoExceptions++
        }
    }

    private fun rows(context: Context, account: Account): List<Row> {
        val out = mutableListOf<Row>()
        context.contentResolver.query(asSync(RawContacts.CONTENT_URI, account), arrayOf(RawContacts._ID, RawContacts.SOURCE_ID, RawContacts.SYNC1, RawContacts.DIRTY, RawContacts.DELETED), null, null, null)?.use { c ->
            while (c.moveToNext()) out += Row(c.getLong(0), c.getString(1).orEmpty(), c.getString(2).orEmpty(), c.getInt(3) != 0, c.getInt(4) != 0)
        }
        return out
    }

    /** Änderungen vom Handy an den Server. Gelöscht heißt dort nur „für diese Nebenstelle weg“, das Konto behält den Kontakt. */
    private fun push(context: Context, account: Account, access: Store.Access, server: JSONObject, rows: List<Row>, writes: Boolean, result: SyncResult): JSONObject {
        val changed = rows.filter { it.dirty || it.deleted }.filter { it.source.isEmpty() || it.source.startsWith("${Book.OWN}:") }
        if (changed.isEmpty() || !writes) return server
        val known = server.items("own").associateBy { it.optInt("id") }
        val gone = changed.filter { it.deleted && it.source.isNotEmpty() }
        val keep = Book.tooMany(gone.size, known.size)
        for (row in changed) {
            val id = row.source.substringAfter(":", "").toIntOrNull()
            try {
                when {
                    row.deleted -> if (id != null && id in known && !keep) Api.text(access, "DELETE", "/station/contacts/$id")
                    id == null -> {
                        val card = read(context, account, row, Card("", "", emptyList(), emptyList()))
                        if (card.name.isBlank() && card.numbers.isEmpty()) continue
                        val made = JSONObject(Api.text(access, "POST", "/station/contacts", Book.fresh(card)))
                        update(context, account, row.id, ContentValues().apply { put(RawContacts.SOURCE_ID, "${Book.OWN}:${made.optInt("id")}") })
                    }
                    id in known -> { val before = Book.fromText(row.base); Api.text(access, "PUT", "/station/contacts/$id", Book.merge(known.getValue(id), before, read(context, account, row, before))) }
                }
                update(context, account, row.id, ContentValues().apply { put(RawContacts.DIRTY, 0); put(RawContacts.SYNC1, "") })
            } catch (e: Api.Refused) {
                if (e.status == 401) throw e
                result.stats.numConflictDetectedExceptions++                  // zum Beispiel eine ungültige Nummer: bleibt am Handy stehen und wird wieder versucht
            }
        }
        return access.obj("/station/contacts")
    }

    private fun update(context: Context, account: Account, id: Long, values: ContentValues) =
        context.contentResolver.update(asSync(ContentUris.withAppendedId(RawContacts.CONTENT_URI, id), account), values, null, null)

    private fun pull(context: Context, account: Account, rows: List<Row>, want: Map<String, Triple<Card, String, Boolean>>, result: SyncResult) {
        val batch = arrayListOf<ContentProviderOperation>()
        fun flush(force: Boolean) { if (batch.size > 300 || force && batch.isNotEmpty()) { context.contentResolver.applyBatch(AUTHORITY, batch); batch.clear() } }
        val here = mutableSetOf<String>()
        for (row in rows) {
            val target = want[row.source]
            if (row.dirty && !row.deleted && (row.source.isEmpty() || target != null)) { here += row.source; continue }     // noch nicht übertragen
            if (target == null || row.deleted || !here.add(row.source)) {
                batch += ContentProviderOperation.newDelete(asSync(ContentUris.withAppendedId(RawContacts.CONTENT_URI, row.id), account)).build()
                if (target != null && row.deleted) here -= row.source                                                       // Löschen abgelehnt: gleich neu anlegen
                result.stats.numDeletes++
            } else if (row.base != mark(target)) {
                batch += ContentProviderOperation.newUpdate(asSync(ContentUris.withAppendedId(RawContacts.CONTENT_URI, row.id), account)).withValue(RawContacts.SYNC1, mark(target)).withValue(RawContacts.RAW_CONTACT_IS_READ_ONLY, if (target.third) 1 else 0).build()
                batch += ContentProviderOperation.newDelete(asSync(Data.CONTENT_URI, account)).withSelection("${Data.RAW_CONTACT_ID}=?", arrayOf(row.id.toString())).build()
                lines(context, target).forEach { batch += ContentProviderOperation.newInsert(asSync(Data.CONTENT_URI, account)).withValues(it).withValue(Data.RAW_CONTACT_ID, row.id).build() }
                result.stats.numUpdates++
            }
            flush(false)
        }
        for ((source, target) in want) if (source !in here) {
            val first = batch.size
            batch += ContentProviderOperation.newInsert(asSync(RawContacts.CONTENT_URI, account)).withValue(RawContacts.ACCOUNT_NAME, account.name).withValue(RawContacts.ACCOUNT_TYPE, account.type)
                .withValue(RawContacts.SOURCE_ID, source).withValue(RawContacts.SYNC1, mark(target)).withValue(RawContacts.RAW_CONTACT_IS_READ_ONLY, if (target.third) 1 else 0).build()
            lines(context, target).forEach { batch += ContentProviderOperation.newInsert(asSync(Data.CONTENT_URI, account)).withValues(it).withValueBackReference(Data.RAW_CONTACT_ID, first).build() }
            result.stats.numInserts++
            flush(false)
        }
        flush(true)
    }

    /** Zuletzt übertragener Stand, daran erkennt der nächste Abgleich Änderungen auf beiden Seiten. */
    private fun mark(x: Triple<Card, String, Boolean>) = JSONObject(Book.toText(x.first)).put("x", x.second).put("r", x.third).toString()

    private fun telType(label: String) = when (label.trim().lowercase()) {
        "mobil", "handy", "mobile" -> Tel.TYPE_MOBILE
        "büro", "arbeit", "geschäftlich", "work" -> Tel.TYPE_WORK
        "privat", "home" -> Tel.TYPE_HOME
        "" -> Tel.TYPE_OTHER
        else -> Tel.TYPE_CUSTOM
    }

    private fun lines(context: Context, x: Triple<Card, String, Boolean>): List<ContentValues> {
        fun line(mime: String, fill: ContentValues.() -> Unit) = ContentValues().apply { put(Data.MIMETYPE, mime); if (x.third) put(Data.IS_READ_ONLY, 1); fill() }
        val c = x.first
        return listOf(line(StructuredName.CONTENT_ITEM_TYPE) { put(StructuredName.DISPLAY_NAME, c.name) }) +
            (if (c.company.isEmpty()) emptyList() else listOf(line(Organization.CONTENT_ITEM_TYPE) { put(Organization.COMPANY, c.company); put(Organization.TYPE, Organization.TYPE_WORK) })) +
            c.numbers.map { n -> line(Tel.CONTENT_ITEM_TYPE) { put(Tel.NUMBER, n.number); put(Tel.TYPE, telType(n.label)); if (telType(n.label) == Tel.TYPE_CUSTOM) put(Tel.LABEL, n.label) } } +
            c.mails.map { m -> line(Email.CONTENT_ITEM_TYPE) { put(Email.ADDRESS, m); put(Email.TYPE, Email.TYPE_WORK) } } +
            (listOf(x.second).filter { it.isNotEmpty() } + c.numbers.map { it.number }).map { n ->
                line(context.getString(R.string.anruf_zeile)) { put(Data.DATA1, n); put(Data.DATA2, t("Mit VoiceDesk anrufen", "Call with VoiceDesk")); put(Data.DATA3, n) }
            }
    }

    private fun read(context: Context, account: Account, row: Row, before: Card): Card {
        var name = ""; var company = ""
        val numbers = mutableListOf<Card.Number>(); val mails = mutableListOf<String>()
        context.contentResolver.query(asSync(Data.CONTENT_URI, account), arrayOf(Data.MIMETYPE, Data.DATA1, Data.DATA2, Data.DATA3), "${Data.RAW_CONTACT_ID}=?", arrayOf(row.id.toString()), Data._ID)?.use { c ->
            while (c.moveToNext()) {
                val value = c.getString(1)?.trim().orEmpty()
                if (value.isEmpty()) continue
                when (c.getString(0)) {
                    StructuredName.CONTENT_ITEM_TYPE -> name = value
                    Organization.CONTENT_ITEM_TYPE -> company = value
                    Email.CONTENT_ITEM_TYPE -> if (value !in mails) mails += value
                    Tel.CONTENT_ITEM_TYPE -> {
                        val type = c.getInt(2)
                        // Die eigene Bezeichnung bleibt, wenn sich die Art der Nummer nicht geändert hat („Büro“ wird nicht zu „Geschäftlich“)
                        val old = before.numbers.firstOrNull { Phone.clean(it.number) == Phone.clean(value) && telType(it.label) == type }
                        val label = if (type == Tel.TYPE_CUSTOM) c.getString(3).orEmpty() else old?.label ?: if (type == Tel.TYPE_OTHER) "" else Tel.getTypeLabel(context.resources, type, "").toString()
                        numbers += Card.Number(old?.number ?: value, label)
                    }
                }
            }
        }
        return Card(name, company, numbers, mails)
    }

    /** Nummer aus der Zeile „Mit VoiceDesk anrufen“ in den Kontakten. */
    fun number(context: Context, line: Uri): String = if (line.authority != AUTHORITY || !allowed(context)) "" else runCatching {
        context.contentResolver.query(line, arrayOf(Data.DATA1, Data.MIMETYPE), null, null, null)?.use { c -> if (c.moveToFirst() && c.getString(1) == context.getString(R.string.anruf_zeile)) c.getString(0) else null }
    }.getOrNull().orEmpty()
}

/** Android verlangt für ein eigenes Konto in den Kontakten diesen Dienst. Anmelden kann man sich darüber nicht, das geschieht in der App. */
class AccountService : Service() {
    private val helper by lazy {
        object : AbstractAccountAuthenticator(this) {
            override fun editProperties(r: AccountAuthenticatorResponse?, type: String?): Bundle = throw UnsupportedOperationException()
            override fun addAccount(r: AccountAuthenticatorResponse?, type: String?, token: String?, features: Array<out String>?, options: Bundle?) =
                Bundle().apply { putParcelable(AccountManager.KEY_INTENT, Intent(this@AccountService, MainActivity::class.java)) }
            override fun confirmCredentials(r: AccountAuthenticatorResponse?, a: Account?, o: Bundle?): Bundle? = null
            override fun getAuthToken(r: AccountAuthenticatorResponse?, a: Account?, type: String?, o: Bundle?): Bundle = throw UnsupportedOperationException()
            override fun getAuthTokenLabel(type: String?): String = ""
            override fun updateCredentials(r: AccountAuthenticatorResponse?, a: Account?, type: String?, o: Bundle?): Bundle? = null
            override fun hasFeatures(r: AccountAuthenticatorResponse?, a: Account?, f: Array<out String>?) = Bundle().apply { putBoolean(AccountManager.KEY_BOOLEAN_RESULT, false) }
        }
    }
    override fun onBind(intent: Intent?) = helper.iBinder
}

class SyncService : Service() {
    private val adapter by lazy {
        object : AbstractThreadedSyncAdapter(applicationContext, true) {
            override fun onPerformSync(account: Account, extras: Bundle, authority: String, provider: ContentProviderClient, result: SyncResult) = AddressBook.sync(context, account, result)
        }
    }
    override fun onBind(intent: Intent?) = adapter.syncAdapterBinder
}
