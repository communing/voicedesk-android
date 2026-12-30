// SPDX-FileCopyrightText: 2026 communing
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.voicedesk.phone

import org.json.JSONArray
import org.json.JSONObject

/** Ein Kontakt, wie ihn das Handy-Adressbuch kennt. */
data class Card(val name: String, val company: String, val numbers: List<Number>, val mails: List<String>) {
    data class Number(val number: String, val label: String)
}

/** Rechenteil des Handy-Adressbuchs, ohne Android und ohne Netz. */
object Book {
    const val OWN = "own"
    const val FIRM = "firm"
    const val STAFF = "staff"

    fun card(c: JSONObject) = Card(c.text("name"), c.text("company"), c.items("numbers").map { Card.Number(it.text("number"), it.text("label")) }.filter { it.number.isNotEmpty() },
        (listOf(c.text("email")) + strings(c.optJSONArray("emails"))).filter { it.isNotEmpty() }.distinct())

    /** Kollegen: Die Durchwahl steht als gewöhnliche Nummer da, die Nebenstelle geht nur über VoiceDesk. */
    fun staff(d: JSONObject) = Card(d.text("name"), "", listOf(Card.Number(d.text("full"), t("Durchwahl", "Direct"))).filter { it.number.isNotEmpty() }, emptyList())

    fun strings(a: JSONArray?): List<String> = a?.let { (0 until it.length()).map { i -> it.optString(i) } }.orEmpty()

    /** Nur was am Handy geändert wurde, kommt in den Stand des Servers. Alles andere (Geburtstag, Notiz, Gruppen) bleibt, wie es dort steht. */
    fun merge(server: JSONObject, before: Card, now: Card): JSONObject {
        val out = JSONObject(server.toString())
        if (now.name != before.name && now.name.isNotBlank()) out.put("name", now.name)
        if (now.company != before.company) out.put("company", now.company)
        if (now.numbers != before.numbers) out.put("numbers", numbers(now))
        if (now.mails != before.mails) { out.put("email", now.mails.firstOrNull().orEmpty()); out.put("emails", JSONArray(now.mails.drop(1))) }
        return out
    }

    fun fresh(now: Card): JSONObject = JSONObject().put("name", now.name.ifBlank { now.company.ifBlank { now.numbers.firstOrNull()?.number.orEmpty() } }).put("company", now.company)
        .put("numbers", numbers(now)).put("email", now.mails.firstOrNull().orEmpty()).put("emails", JSONArray(now.mails.drop(1)))

    private fun numbers(c: Card) = JSONArray(c.numbers.map { JSONObject().put("number", it.number).put("label", it.label) })

    /** Schutz vor einem leer geräumten Handy: Fehlt auf einmal mehr als die Hälfte, wird nichts gelöscht, die Kontakte kommen zurück. */
    fun tooMany(deleted: Int, known: Int) = deleted > 10 && deleted * 2 > known

    fun toText(c: Card): String = JSONObject().put("n", c.name).put("c", c.company).put("p", numbers(c)).put("m", JSONArray(c.mails)).toString()
    fun fromText(text: String?): Card = runCatching { JSONObject(text.orEmpty()) }.getOrDefault(JSONObject()).let { o ->
        Card(o.text("n"), o.text("c"), o.items("p").map { Card.Number(it.text("number"), it.text("label")) }, strings(o.optJSONArray("m")))
    }
}
