// SPDX-FileCopyrightText: 2026 communing
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.voicedesk.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class FirmsTest {
    private val origin = "https://example.invalid"
    private val token = "aB_0".repeat(4)
    private val claim = "cD-1".repeat(10)
    private val web = "$origin/firma#$token"
    private val app = "voicedesk-app://firma?server=https%3A%2F%2Fexample.invalid&code=$token"
    private val firm = Firms.Firm(origin, token, "", "", 0)

    @Test fun oldAndNewLinks() {
        for (link in listOf(web, app)) {
            assertEquals(Firms.Link(firm, null), Firms.read(link))
            assertEquals(Firms.Link(firm, claim), Firms.read("$link&handy=$claim"))
        }
    }

    @Test fun rejectsForeignAndBrokenLinks() {
        for (link in listOf("https:///firma#$token", web.replace("https:", "http:"), web.replace("/firma", "/andere"),
            web.dropLast(1), "$web&handy=", "$web&handy=${claim}x", "$web&handy=!$token",
            "$web&handy=$claim&handy=$claim", app.replace("//firma", "//verbinden"), app.replace("https%3A", "http%3A"),
            "$app&handy=kurz", "$app&code=$token", "$origin/firma?handy=$claim#$token")) {
            assertNull(link, Firms.read(link))
        }
    }
}
