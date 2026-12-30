// SPDX-FileCopyrightText: 2026 communing
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.voicedesk.phone

import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.sun.net.httpserver.HttpServer
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.net.InetSocketAddress
import java.time.LocalDateTime
import java.time.ZoneOffset

/** Zeichnet jede Seite mit Beispieldaten (Ordner app/bilder) und merkt so auch Abstürze und falsch gelesene Antworten. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "de-w400dp-h860dp-xhdpi", application = android.app.Application::class)
class ScreensTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var server: HttpServer
    @Volatile private var seen = false
    @Volatile private var none = false
    @Volatile private var device = ""
    private fun ago(minutes: Long) = LocalDateTime.now(ZoneOffset.UTC).minusMinutes(minutes).withNano(0).toString()

    private fun answers(): Map<String, String> {
        val call = { dir: String, name: String, number: String, min: Long, len: Int, steps: String, agents: String -> """{"link_id":"1.$min","caller_name":"$name","caller_number":"$number","called_number":"$number","started_at":"${ago(min)}","duration_s":$len,"agents":[$agents],"steps":[$steps]}""".also { check(dir.isNotEmpty()) } }
        val answered = """{"kind":"entry","data":{"to":"ring","label":"Empfang"}},{"kind":"talk_end","data":{"seconds":90}}"""
        val calls = """{"items":[${listOf(
            call("in", "Elektro Müller", "05519876543", 4, 154, answered, ""), call("in", "", "01701234567", 38, 12, """{"kind":"entry","data":{"to":"ring","label":"Empfang"}}""", ""),
            call("out", "", "05511234567", 90, 61, """{"kind":"out","data":{}},{"kind":"out_end","data":{"status":"ANSWER"}}""", ""), call("in", "Frau Lehmann", "05514443322", 200, 210, """{"kind":"entry","data":{"to":"agent"}}""", "\"Dora\""),
            call("int", "Berta Klein", "22", 1500, 45, """{"kind":"entry","data":{"dir":"internal","label":"Anna"}},{"kind":"talk_end","data":{}}""", ""),
        ).joinToString(",")}]}"""
        val follow = """{"items":[{"id":7,"kind":"callback","source":"agent","urgent":true,"caller_name":"Herr Brandt","caller_number":"01715556677","callback_number":null,"callback_source":null,"text":"Heizung ausgefallen, bittet um schnellen Rückruf. Das Haus ist seit heute Morgen kalt.","case_number":"V-2026-0412","created_at":"${ago(25)}","agent_name":"Dora","starts_at":null,"confirmed_at":null,"declined_at":null},
            {"id":8,"kind":"appointment","source":"wish","urgent":false,"caller_name":"Frau Lehmann","caller_number":"05514443322","callback_number":"05514443322","callback_source":"confirmed","text":"Wartung der Therme","case_number":"V-2026-0411","created_at":"${ago(300)}","agent_name":"Dora","starts_at":"${LocalDateTime.now(ZoneOffset.UTC).plusDays(1).withHour(9).withMinute(0).withNano(0)}","confirmed_at":null,"declined_at":null},
            {"id":9,"kind":"callback","source":"menu","caller_name":null,"caller_number":"05519998887","callback_number":"0160123","callback_source":"spoken","text":"Fragt nach der Rechnung vom November.","case_number":"V-2026-0409","created_at":"${ago(1600)}","agent_name":null,"starts_at":null}],"open_callbacks":2}"""
        val mail = """[{"id":3,"mailbox_id":5,"mailbox_name":"Zentrale","caller":"Frau Lehmann","number":"05514443322","received_at":"${ago(50)}","duration":34,"heard":false,"status":"open","transcript":"Guten Tag, hier ist Lehmann. Können Sie mich wegen des Termins morgen bitte noch einmal anrufen?"},{"id":2,"mailbox_id":5,"mailbox_name":"Zentrale","caller":"01701234567","number":"01701234567","received_at":"${ago(1500)}","duration":12,"heard":true,"status":"done","transcript":null}]"""
        return mapOf(
            "/api/app/info" to """{"app":"VoiceDesk","level":2,"phone":"voicedesk tisch","firm":true,"reachable":true,"dial_in":{"number":"055155500099","pin":false},"package":{"name":"VoiceDesk-9.apk","number":9,"mb":23}}""",
            "/api/station/me" to """{"extension":{"id":1,"number":"10","label":"Anna","status":"available","status_reason":"","status_until":null},"mailboxes":[{"id":5,"name":"Zentrale","new":1}],"mailbox_assigned":0,"contacts":true,"areas":null,"dav":true,"photos":true,"directory":[{"id":2,"number":"22","name":"Berta Klein","kind":"phone","kind_label":"Telefon","full":"055155500022"},{"id":3,"number":"30","name":"Werkstatt","kind":"group","kind_label":"Rufgruppe","full":null}]}""",
            "/api/station/calls" to calls, "/api/calls" to calls, "/api/station/followups" to follow, "/api/followups" to follow,
            "/api/station/mailboxes/5/messages" to mail, "/api/station/mailboxes/assigned" to "[]", "/api/mailboxes/recent" to mail,
            "/api/station/contacts" to """{"own":[{"id":1,"name":"Elektro Müller","company":"Elektro Müller GmbH","email":"","numbers":[{"label":"Büro","number":"0551 9876543"},{"label":"Mobil","number":"0171 2223344"}]}],"shared":[{"id":4,"name":"Frau Lehmann","company":"","email":"lehmann@example.org","numbers":[{"label":"","number":"0551 4443322"}]}],"own_groups":[],"firm_groups":[]}""",
            "/api/pbx/presence" to """{"allowed":true,"known":true,"phones":[{"id":1,"name":"Anna","extension":"10","state":"free","status":"available"},{"id":2,"name":"Berta Klein","extension":"22","state":"busy","status":"available"},{"id":3,"name":"Carl","extension":"23","state":"offline","status":"away"}]}""",
            "/api/app/numbers" to """{"edit":true,"numbers":[{"id":1,"number":"0551 555123","label":"","here":true,"elsewhere":false,"else":"same"},{"id":2,"number":"0551 555000","label":"","here":false,"elsewhere":true,"else":"same"}]}""",
            "/api/app/notify" to """{"choices":["urgent","callbacks","appointments","mailbox","fax"],"topics":["urgent","mailbox"],"details":true}""",
            "/api/firm" to """{"name":"Musterbetrieb","note":"Schön, dass Sie da sind.","look":"","version":1,"items":[
                {"id":"a1","kind":"call","label":"Büro","note":"Termine und Rechnungen","icon":"phone","open":true,"internet":true},
                {"id":"a2","kind":"menu","label":"Werkstatt","note":"Reparatur und Ersatzteile","icon":"tools","items":[
                    {"id":"b1","kind":"message","label":"Reparatur melden","note":"gern mit Foto","icon":"message","photos":true,"questions":[
                        {"id":"part","label":"Welches Gerät?","type":"choice","required":true,"options":["Leuchte","Schalter"]},
                        {"id":"power","label":"Leuchtet die Anzeige?","type":"yesno","required":false},
                        {"id":"day","label":"Wunschtermin","type":"date","required":false},
                        {"id":"model","label":"Modell","type":"text","required":false},
                        {"id":"details","label":"Was haben Sie beobachtet?","type":"long","required":false}]}]},
                {"id":"a3","kind":"call","label":"Verkauf","icon":"money","open":false,"internet":true},
                {"id":"a4","kind":"link","label":"Unsere Webseite","icon":"home","url":"https://example.org"}]}""",
            "/api/firm/cases" to """{"push":{"key":"beispiel","on":false},"items":[
                {"case":"V-2027-0003","title":"Reparatur am Gerät","stage":"waiting","state":"Wartet auf Sie","say":"Bitte schicken Sie ein Foto.","fresh":true,"photos":true,"created_at":"${ago(90)}","entries":[
                    {"at":"${ago(90)}","by":"customer","text":"Das Gerät startet nicht."},{"at":"${ago(30)}","by":"firm","text":"Ist die Anzeige beleuchtet?"}]},
                {"case":"V-2027-0002","title":"Termin verschieben","stage":"done","state":"Erledigt","say":"","fresh":false,"photos":false,"created_at":"${ago(3000)}","entries":[]}]}""",
            "/api/firm/cases/V-2027-0003/seen" to "{}",
            "/api/firm/message" to "{}",
            "/api/system/waiting" to """{"callbacks":2,"confirm":1,"past":0,"mailbox":1,"gaps":0,"orders":0,"total":4}""",
        )
    }

    @Before fun start() {
        Phone.off = true
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            val known = answers()
            createContext("/") { x ->
                val path = x.requestURI.path
                val response = when {
                    path.startsWith("/api/firm/cases") -> {
                        val allowed = x.requestHeaders.getFirst("X-Device") == device && x.requestHeaders.getFirst("X-Link-Token") == "x".repeat(24) && x.requestURI.rawQuery == null
                        when {
                            !allowed -> null
                            x.requestMethod == "GET" && path == "/api/firm/cases" -> if (none) """{"push":{"key":"beispiel","on":false},"items":[]}""" else known[path]?.replace("\"fresh\":true", "\"fresh\":${!seen}")
                            x.requestMethod == "POST" && path.endsWith("/seen") && x.requestBody.bufferedReader().readText() == "{}" -> known[path]?.also { seen = true }
                            else -> null
                        }
                    }
                    path == "/api/firm/message" -> {
                        val message = JSONObject(x.requestBody.bufferedReader().readText())
                        val values = message.optJSONObject("answers")
                        known[path]?.takeIf { x.requestMethod == "POST" && message.optString("text").isEmpty() && values != null && values.text("part") == "Leuchte" && values.text("power") == "Nein" }
                    }
                    else -> known[path]
                }
                val body = response?.toByteArray()
                if (body == null) x.sendResponseHeaders(404, -1) else { x.sendResponseHeaders(200, body.size.toLong()); x.responseBody.write(body) }
                x.close()
            }
            executor = java.util.concurrent.Executors.newFixedThreadPool(4)
            start()
        }
    }

    @After fun stop() { server.stop(0); Phone.offline = ""; NetCall.pretend(NetCall.State.IDLE, ""); Phone.pretend(emptyList()) }

    private fun open(): MainActivity {
        val host = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        host.access = Store.Access("http://127.0.0.1:${server.address.port}", "vda_x", "x", "voicedesk tisch", "VoiceDesk", "example.org", 5061, "vd1-ap1", "x")
        return host
    }

    private fun until(text: String) = compose.waitUntil(15_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    private fun tap(text: String) { compose.onAllNodesWithText(text).onFirst().performClick(); compose.waitForIdle() }
    private fun shot(name: String) { compose.waitForIdle(); captureScreenRoboImage("bilder/$name.png") }

    @Test fun pages() {
        open()
        until("Elektro Müller"); until("Anna"); shot("1-telefon")
        tap("Ganze Firma"); until("Wartet auf Sie"); until("Berta Klein 22"); shot("2-firma"); tap("Meine Nebenstelle")
        tap("Rückrufe"); until("Herr Brandt"); shot("3-rueckrufe"); tap("Herr Brandt"); until("Zurückrufen"); shot("4-vorgang")
    }

    @Test fun mail() { open(); until("Anna"); tap("Mailbox"); until("Können Sie mich"); shot("5-mailbox") }

    @Test fun people() { open(); until("Anna"); tap("Kontakte"); until("Werkstatt"); until("Elektro Müller"); shot("6-kontakte") }

    @Test fun more() { open(); until("Anna"); tap("Mehr"); until("Damit es klingelt"); shot("7-mehr"); until("Diese Nummern klingeln zuerst hier"); until("Dringende Rückrufe"); compose.onNodeWithText("Mit Namen des Anrufers").performScrollTo(); shot("17-mehr-unten") }

    @Test fun person() { open(); until("Anna"); tap("Kontakte"); until("Elektro Müller"); tap("Elektro Müller"); until("Bitte nicht stören"); shot("15-kontakt") }

    private fun openFirm(host: MainActivity) {
        device = Firms.device(host)
        host.guest = true; host.firm = Firms.Firm("http://127.0.0.1:${server.address.port}", "x".repeat(24), "", "", 0)
    }

    @Test fun firms() {
        val host = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        until("Willkommen"); shot("18-willkommen")
        openFirm(host)
        until("Werkstatt"); until("1 offen"); until("Neu"); shot("19-firma")
        tap("Meine Anliegen"); until("Termin verschieben"); until("Neuigkeiten und Rückrufe hier bekommen"); shot("25-meine-anliegen")
        tap("Reparatur am Gerät"); until("Ist die Anzeige beleuchtet?"); shot("26-anliegen")
        compose.runOnIdle { host.onBackPressedDispatcher.onBackPressed() }
        until("Termin verschieben"); compose.waitUntil(15_000) { compose.onAllNodesWithText("Neu").fetchSemanticsNodes().isEmpty() }
        tap("‹ Übersicht"); tap("Büro"); until("Übers Internet anrufen"); shot("20-angebot"); tap("‹ Übersicht")
        tap("Werkstatt"); tap("Reparatur melden"); until("Noch etwas?")
        compose.onNodeWithText("Welches Gerät? *").performScrollTo(); shot("21-nachricht")
        compose.onNodeWithText("Ihr Name").performScrollTo().performTextInput("Beispiel")
        compose.onNodeWithText("Absenden").assertIsNotEnabled()
        compose.onNodeWithText("Leuchte").performScrollTo().performClick()
        compose.onNodeWithText("Nein").performScrollTo().performClick()
        compose.onNodeWithText("Absenden").performScrollTo().assertIsEnabled().performClick()
        until("Den Stand sehen Sie")
        host.firm = null; until("Meine Firmen"); shot("22-meine-firmen")
        NetCall.pretend(NetCall.State.LIVE, "Büro", 42); until("Auflegen"); shot("23-internet")
        NetCall.pretend(NetCall.State.IDLE, "")
    }

    /** Vor dem ersten Anliegen: Der Punkt ist schon da und sagt, wozu er gut ist. */
    @Test fun firmWithoutRequests() {
        none = true
        val host = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        openFirm(host)
        until("Noch keine Anliegen"); shot("28-firma-ohne-anliegen")
        tap("Meine Anliegen"); until("Sobald Sie etwas abgeschickt haben"); shot("29-noch-keine-anliegen")
        tap("‹ Übersicht"); until("Werkstatt")
    }

    @Test fun firmRings() {
        val firm = Firms.Firm("https://example.invalid", "x".repeat(24), "Musterbetrieb", "", 0)
        FirmRing.pretend(firm); Robolectric.buildActivity(FirmRingActivity::class.java).setup()
        until("Annehmen"); shot("27-rueckruf"); FirmRing.pretend(null)
    }

    @Test @Config(qualifiers = "en-w264dp-h720dp-xhdpi") fun narrowFirm() {
        openFirm(Robolectric.buildActivity(MainActivity::class.java).setup().get())
        until("Werkstatt"); until("My requests"); tap("My requests"); until("Waiting for you"); tap("Termin verschieben")
        until("Done. If you need anything else"); compose.onNodeWithText("Send").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("‹ My requests").performScrollTo().performClick(); tap("‹ Overview"); tap("Werkstatt"); tap("Reparatur melden")
        compose.onNodeWithText("Choose date", substring = true).performScrollTo().performClick()
        compose.onNodeWithText("Cancel").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("Anything else?").performScrollTo().assertIsDisplayed()
    }

    @Test fun offline() { open(); until("Anna"); Phone.offline = "0551987654"; until("Kein Weg übers Internet"); shot("16-ohne-internet") }

    @Test fun pad() { val host = open(); until("Anna"); host.typed = "0551987"; until("Anrufen"); shot("8-waehlen") }

    @Test fun licenses() { open(); until("Anna"); tap("Mehr"); until("Damit es klingelt"); compose.onNodeWithText("Lizenzen und Quelltext").performScrollTo(); tap("Lizenzen und Quelltext"); until("ohne jede Gewährleistung"); until("Linphone SDK"); shot("24-lizenzen"); tap("Lizenztext der App"); until("GNU AFFERO GENERAL PUBLIC LICENSE") }

    @Test fun connect() { Robolectric.buildActivity(MainActivity::class.java).setup(); until("Willkommen"); shot("9-verbinden") }

    @Test @Config(qualifiers = "de-w400dp-h860dp-night-xhdpi") fun dark() { open(); until("Elektro Müller"); until("Anna"); shot("10-dunkel") }

    @Test @Config(qualifiers = "en-w400dp-h860dp-xhdpi") fun english() { open(); until("My extension"); until("Anna"); shot("11-englisch") }

    @Test fun ringing() { call(Phone.Line(1, "Elektro Müller", "0551 9876543", Phone.State.RINGING, true)); until("Annehmen"); shot("12-klingelt") }

    @Test fun talking() {
        val since = SystemClock.elapsedRealtime() - 83_000
        call(Phone.Line(1, "Frau Lehmann", "0551 4443322", Phone.State.HELD, true, since), Phone.Line(2, "Berta Klein", "22", Phone.State.ACTIVE, false, since)); until("Verbinden"); shot("13-gespraech")
        tap("Tasten"); shot("14-tasten")
    }

    private fun call(vararg lines: Phone.Line) { Phone.pretend(lines.toList()); Robolectric.buildActivity(CallActivity::class.java).setup() }
}
