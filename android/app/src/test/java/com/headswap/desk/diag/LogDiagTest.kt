package com.headswap.desk.diag

import com.headswap.desk.BuildConfig
import com.headswap.desk.aa.AaCreds
import com.headswap.desk.aa.AapSession
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Diagnosis of the sample logs in tools/logdiag_cases (cases.json holds the expected answers). */
class LogDiagTest {
    private val toolsDir: File = run {
        var d: File? = File(System.getProperty("user.dir")!!).absoluteFile
        while (d != null && !File(d, "tools/logdiag_cases/cases.json").isFile) d = d.parentFile
        File(requireNotNull(d) { "tools/logdiag_cases not found from ${System.getProperty("user.dir")}" }, "tools")
    }
    private val casesDir = File(toolsDir, "logdiag_cases")
    private val rules = LogDiag.parseRules(File(toolsDir, "logdiag_rules.json").readText(Charsets.UTF_8))

    private fun runCase(log: String, version: String): LogDiag.Result {
        val text = File(casesDir, log).readText(Charsets.UTF_8)
        return LogDiag.run(
            listOf("headswap-20261012-090000.log" to text),
            LogDiag.Env(version, "Google Pixel 8", "16", 36),
            rules,
        )
    }

    private fun strs(a: JSONArray?): List<String> = a?.let { (0 until it.length()).map { i -> it.getString(i) } } ?: emptyList()

    @Test
    fun cases() {
        val cases = JSONArray(File(casesDir, "cases.json").readText(Charsets.UTF_8))
        assertTrue(cases.length() > 0)
        val failures = ArrayList<String>()
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val name = "${case.getString("log")} @ ${case.getString("version")}"
            try {
                check(case)
            } catch (e: AssertionError) {
                failures.add("$name: ${e.message}")
            }
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    private fun check(case: JSONObject) {
        val r = runCase(case.getString("log"), case.getString("version"))
        val causes = r.causes.filter { !it.isNote && it.score >= LogDiag.MIN_SCORE }.map { it.id }
        val notes = r.causes.filter { it.isNote }.map { it.id }
        if (case.has("top")) {
            val top = if (case.isNull("top")) null else case.getString("top")
            assertEquals(causes.toString(), top, causes.firstOrNull())
        }
        for (id in strs(case.optJSONArray("has"))) assertTrue("no $id in $causes", id in causes)
        for (id in strs(case.optJSONArray("not"))) assertFalse("extra $id in $causes", id in causes)
        for (id in strs(case.optJSONArray("notes"))) assertTrue("no note $id in $notes", id in notes)
        val facts = case.optJSONObject("facts")
        if (facts != null) {
            for (k in facts.keys()) {
                val want = facts.get(k).takeIf { it != JSONObject.NULL }
                val got = r.facts[k]
                if (want is Number && got is Number) {
                    assertEquals("fact $k", want.toDouble(), got.toDouble(), 0.0)
                } else {
                    assertEquals("fact $k", want, got)
                }
            }
        }
    }

    @Test
    fun rulesHaveText() {
        assertTrue(rules.rules.isNotEmpty())
        for (r in rules.rules) {
            assertTrue("${r.id}: no title", r.title.isNotEmpty())
            assertTrue("${r.id}: no advice", r.advice.isNotEmpty())
        }
    }

    /** The rules came from an app with its own version numbers: a NewEra user must never be sent to a missing one. */
    @Test
    fun ruleVersionsAreNewEraVersions() {
        val latest = LogDiag.vtuple(rules.latest)!!
        val app = LogDiag.vtuple(BuildConfig.VERSION_NAME)!!
        fun notAfter(a: List<Int>, b: List<Int>) = compareValuesBy(a, b, { it[0] }, { it[1] }, { it[2] }) <= 0
        assertTrue("latest ${rules.latest} is newer than this build", notAfter(latest, app))
        for (r in rules.rules) {
            r.fixedIn?.let { assertTrue("${r.id}: fixed_in $it", notAfter(LogDiag.vtuple(it)!!, latest)) }
            for (c in r.all + r.any + r.none) if (c.op == "<v" || c.op == ">=v") {
                assertTrue("${r.id}: version ${c.value}", notAfter(LogDiag.vtuple(c.value as String)!!, latest))
            }
        }
    }

    /**
     * Every marker finds the line the app really writes. The samples are the log messages of the app; the quoted part
     * must also be present in the sources, so a reworded message cannot silently switch a rule off.
     */
    @Test
    fun markersMatchTheAppsOwnMessages() {
        val samples = mapOf(
            "attached" to ("== USB_ACCESSORY_ATTACHED, in the intent: no accessory" to "== USB_ACCESSORY_ATTACHED, in the intent: "),
            "acc_no_perm" to ("USB state=FAILED (USB permission denied): USB access was not granted. Tap “Connect” to try again" to
                "USB access was not granted. Tap “Connect” to try again"),
            "acc_not_carlife" to ("USB state=WAITING_FOR_ACCESSORY (attached): The head unit is in Android Auto. Open CarLife or CarLink on it instead." to
                "The head unit is in Android Auto. Open CarLife or CarLink on it instead."),
            "carlink" to ("CARLINK session start transport=carlink-usb (CarLink over USB)" to "CARLINK session start transport="),
            "carlink_version" to ("USB state=WAITING_FOR_ACCESSORY (attached): This head unit uses a CarLink version that NewEra doesn't support yet." to
                "This head unit uses a CarLink version that NewEra doesn't support yet."),
            "open_acc_fail" to ("service: openAccessory returned null" to "service: openAccessory returned null"),
            "hu_proto" to ("== HU PROTOCOL VERSION: major=3 minor=0" to "== HU PROTOCOL VERSION: major="),
            "hu_silent" to ("the HU has not sent a single byte in 10 s (waiting for HU_PROTOCOL_VERSION)" to "the HU has not sent a single byte in "),
            "auth_v2" to ("== HU SENDS HU_AUTHEN_REQUEST randomValue=2.0;20261012" to "== HU SENDS HU_AUTHEN_REQUEST randomValue="),
            "auth_result" to ("  HU_AUTHEN_RESULT: not received" to "  HU_AUTHEN_RESULT: "),
            "aa_refused" to ("AA server 127.0.0.1:5277 unavailable: ConnectException: refused" to "} unavailable: "),
            "aa_tcp" to ("AA TCP connected 127.0.0.1:5277" to "AA TCP connected "),
            "aa_no_version" to ("AA ${AapSession.NO_VERSION_RESPONSE_REASON}. If the connection is open" to "NO_VERSION_RESPONSE_REASON. If the connection is open"),
            "aa_established" to ("AA session established (TLSv1.3), waiting for the phone" to "AA session established ("),
            "aa_phone_eof" to ("AA the phone closed the connection after ByeBye" to "AA the phone closed the connection after ByeBye"),
            "certs_missing" to ("AA !!!!!! ${AaCreds.MISSING_TEXT}" to "No head unit certificate: "),
            "wifi_wait" to ("service: wifi-b, listening on 6 ports at 0.0.0.0, waiting for the HU for 600 s" to ", listening on 6 ports at "),
            "p2p_no_perm" to ("Wi-Fi Direct: no “Nearby devices” permission" to "no “Nearby devices” permission"),
            "p2p_busy" to ("Wi-Fi Direct is busy (BUSY): the hotspot is on on the phone" to "Wi-Fi Direct is busy (BUSY): "),
            "p2p_wifi_off" to ("Wi-Fi Direct: Wi-Fi is off on the phone, waiting for it" to "Wi-Fi Direct: Wi-Fi is off on the phone, waiting for it"),
            "p2p_join_timeout" to ("Wi-Fi Direct: did not join the HU group within 60 s" to "Wi-Fi Direct: did not join the HU group within "),
            "p2p_group_lost" to ("Wi-Fi Direct: the HU group broke up, waiting for a new TARGET_INFO from the HU" to
                "Wi-Fi Direct: the HU group broke up, waiting for a new TARGET_INFO"),
            "low_memory" to ("EXIT past exit 2026-10-29 10:47:00.295: LOW_MEMORY status=0" to "EXIT past exit "),
            "codec_fail" to ("transcoder: configure of level 0 failed: IllegalStateException: x" to "transcoder: configure of level "),
            "hu_closed_sock" to ("tcp6 VIDEO(8240): EOF (the HU closed the socket)" to "EOF (the HU closed the socket)"),
            "stream_desync" to ("STREAM OUT OF SYNC: looking for the next frame" to "STREAM OUT OF SYNC: "),
        )
        val sources = File(toolsDir.parentFile, "android/app/src/main/java").walk()
            .filter { it.extension == "kt" && it.name != "LogDiag.kt" }.joinToString("\n") { it.readText(Charsets.UTF_8) }
        for ((marker, sample) in samples) {
            val (line, literal) = sample
            assertTrue("$marker does not match: $line", rules.markers.getValue(marker).containsMatchIn(line))
            assertTrue("$marker: the app no longer logs \"$literal\"", literal in sources)
        }
        // the rest match text of Android itself, protocol names or the structured WL lines
        val fixed = setOf("tcp_timeout0", "p2p_busy_reason", "hotspot_iface", "abort", "no_route", "iface_down", "pause", "eio")
        assertEquals(rules.markers.keys, samples.keys + fixed)
    }

    @Test
    fun fixedInStartsWithUpdateStep() {
        val r = runCase("vw_pause.log", "0.0.0")
        val c = LogDiag.top(r.causes).first { it.id == "vw_pause_eio" }
        assertEquals("update", c.steps.first().action)
        assertTrue(c.steps.first().text.startsWith("Update NewEra to 0.0.1"))
        assertTrue("the advice must stay after update", c.steps.size >= 2)
    }

    @Test
    fun titleComesFromTheRule() {
        val top = LogDiag.top(runCase("aa_server_off.log", "0.0.45").causes).firstOrNull()
        assertNotNull(top)
        assertEquals("aa_server_off", top!!.id)
        assertEquals(rules.rules.first { it.id == "aa_server_off" }.title, top.title)
    }
}
