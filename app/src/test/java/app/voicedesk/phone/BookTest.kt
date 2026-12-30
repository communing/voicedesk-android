// SPDX-FileCopyrightText: 2026 communing
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.voicedesk.phone

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class BookTest {
    private val server = JSONObject("""{"id":7,"name":"Elektro Müller","company":"GmbH","email":"a@example.org","emails":["b@example.org"],"note":"Schlüssel beim Nachbarn","birthday":"1970-01-02","groups":["Handwerker"],"numbers":[{"label":"Büro","number":"0551 987"}]}""")

    @Test fun onlyChangesFromTheMobileReachTheServer() {
        val before = Book.card(server)
        val same = Book.merge(server, before, before)
        assertEquals(server.toString(), same.toString())
        val out = Book.merge(server, before, before.copy(numbers = before.numbers + Card.Number("0171 22", "Mobil")))
        assertEquals(2, out.getJSONArray("numbers").length())
        for (untouched in listOf("note", "birthday", "company", "email")) assertEquals(server.getString(untouched), out.getString(untouched))
        assertEquals("[\"Handwerker\"]", out.getJSONArray("groups").toString())
        assertEquals("Elektro Müller", Book.merge(server, before, before.copy(name = " ")).getString("name"))        // ohne Namen nimmt der Server nichts an
    }

    @Test fun aChangeOnTheServerSurvivesAChangeOnTheMobile() {
        val before = Book.card(server)
        val newer = JSONObject(server.toString()).put("company", "Müller & Sohn")
        val out = Book.merge(newer, before, before.copy(name = "Müller Elektro"))
        assertEquals("Müller & Sohn", out.getString("company")); assertEquals("Müller Elektro", out.getString("name"))
    }

    @Test fun cardsSurviveStorage() { val c = Book.card(server); assertEquals(c, Book.fromText(Book.toText(c))); assertEquals(Card("", "", emptyList(), emptyList()), Book.fromText("")) }

    @Test fun anEmptiedMobileDeletesNothing() { assertTrue(Book.tooMany(30, 40)); assertFalse(Book.tooMany(3, 4)); assertFalse(Book.tooMany(15, 200)) }
}
