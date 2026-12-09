package br.com.controleturno

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class IntegrationTest {
    private val utc = ZoneId.of("UTC")
    private val engine = Engine(JSONObject().apply {
        for (n in 1..35) put(n.toString(), JSONArray().put("7").put("F").put("F").put("F").put("19"))
    })

    @Test fun backupRoundTripsEncryptedAndPlainDataAndRejectsChanges() {
        val data = JSONObject().put("history", JSONArray().put("férias")).put("records", JSONObject())
        val payload = JSONObject().put("cycleVersion", 1).put("c04Version", 1).put("data", data)
        for (password in listOf("", "senha única")) {
            val envelope = BackupFiles.pack(payload, password.toCharArray())
            assertEquals("férias", BackupFiles.unpack(envelope, password.toCharArray()).getJSONArray("history").getString(0))
            if (password.isNotEmpty()) {
                assertThrows(IllegalArgumentException::class.java) { BackupFiles.unpack(envelope, "outra".toCharArray()) }
                assertNotEquals(envelope.getString("payload"), BackupFiles.pack(payload, password.toCharArray()).getString("payload"))
            }
            val bytes = java.util.Base64.getDecoder().decode(envelope.getString("payload"))
            bytes[0] = (bytes[0].toInt() xor 1).toByte()
            envelope.put("payload", java.util.Base64.getEncoder().encodeToString(bytes))
            assertThrows(IllegalArgumentException::class.java) { BackupFiles.unpack(envelope, password.toCharArray()) }
        }
    }

    private fun rule(scope: String, label: String, date: String = "") = JSONObject()
        .put("id", label).put("label", label).put("scope", scope).put("date", date)
        .put("shift", 7).put("anchor", "start").put("offset", -30)

    @Test fun specificAndSchoolRulesOverrideWeekendAndDefault() {
        val rules = JSONArray().put(rule("default","Geral")).put(rule("weekend","Sábado"))
            .put(rule("school","Escolar")).put(rule("date","Específico","2026-11-21"))
            .put(rule("date","Segundo","2026-11-21"))
        val data = JSONObject().put(ALARMS, rules).put(SCHOOL, JSONArray().put(
            JSONObject().put("id","escola").put("start","2026-11-21").put("end","2026-11-22")))
        val now = Instant.parse("2026-11-21T05:00:00Z")
        val (time, names) = ShiftAlarms.upcoming(engine, data, now, utc)
        assertEquals(Instant.parse("2026-11-21T06:30:00Z"), time)
        assertEquals(listOf("Específico · 2026-11-21", "Segundo · 2026-11-21"), names)
        assertEquals(listOf("Escolar · 2026-11-22"), ShiftAlarms.upcoming(engine, data, time!!, utc).second)
    }

    @Test fun fourCalendarProfilesChooseOnlyTheirOwnDays() {
        val scopes = listOf("weekdayRegular", "weekendRegular", "weekdaySchool", "weekendSchool")
        val dates = listOf("2026-11-20","2026-11-21","2026-11-23","2026-11-22")
        val data = JSONObject().put(ALARMS, JSONArray().apply { scopes.forEach { put(rule(it,it)) } })
            .put(SCHOOL, JSONArray().put(JSONObject().put("start","2026-11-22").put("end","2026-11-23")))
            .put("overrides",JSONObject().apply { dates.forEach { put(it,7) } })
        dates.forEachIndexed { index,date ->
            assertEquals(listOf(scopes[index] + " · " + date),
                ShiftAlarms.upcoming(engine,data,Instant.parse(date+"T05:00:00Z"),utc).second)
        }
    }

    @Test fun findsDistantAlarmAfterLeaveAndSkipsExplicitAbsence() {
        val data = JSONObject().put(ALARMS, JSONArray().put(rule("default","Entrada")))
            .put("vacations", JSONArray().put(JSONObject().put("start","2026-11-01").put("end","2027-02-28")))
            .put("records", JSONObject().put("2027-03-01", JSONObject().put("absent",true)))
        val (time, names) = ShiftAlarms.upcoming(engine, data, Instant.parse("2026-11-18T05:00:00Z"), utc)
        assertEquals(Instant.parse("2027-03-02T06:30:00Z"), time)
        assertEquals(listOf("Entrada · 2027-03-02"), names)
    }

    @Test fun nightExitUsesStartDateAndLocalTimeAcrossMonthBoundary() {
        val date = "2026-11-30"
        val alarm = rule("date", "Saída", date).put("shift", 19).put("anchor","end").put("offset",0)
        val data = JSONObject().put("profile", JSONObject().put("group",5)).put(ALARMS, JSONArray().put(alarm))
        val zone = ZoneId.of("America/Sao_Paulo")
        val (time, names) = ShiftAlarms.upcoming(engine, data, Instant.parse("2026-12-01T09:00:00Z"), zone)
        assertEquals(Instant.parse("2026-12-01T10:00:00Z"), time)
        assertEquals(listOf("Saída · 2026-11-30"), names)
    }

    @Test fun cycleQueuesEveryDatedAlarmGroupsCoincidencesAndRefills() {
        val data = JSONObject().put(ALARMS, JSONArray().put(rule("default","Acordar")).put(rule("default","Lembrete")))
        val now = Instant.parse("2026-11-18T05:00:00Z")
        val events = ShiftAlarms.window(engine, data, now, utc)
        assertEquals(35, events.size)
        assertEquals(listOf("Acordar · 2026-11-18","Lembrete · 2026-11-18"), events.values.first())
        assertEquals(Instant.parse("2026-12-22T06:30:00Z"), events.keys.last())
        val later = ShiftAlarms.window(engine, data, now.plusSeconds(86400), utc)
        assertEquals(34, events.keys.intersect(later.keys).size)
        assertEquals(Instant.parse("2026-12-23T06:30:00Z"), later.keys.last())
        data.put("records", JSONObject().put("2026-11-19", JSONObject().put("absent",true)))
        val updated = ShiftAlarms.window(engine, data, now, utc)
        assertEquals(events.keys - Instant.parse("2026-11-19T06:30:00Z"), updated.keys)
    }

    @Test fun groupOptOutPreservesOldAlarmsUntilEffectiveResyncAndLegacyRowsFollow() {
        val rows = JSONArray()
            .put(JSONObject().put("date","2026-11-19").put("group",5).put("syncAlarms",false))
            .put(JSONObject().put("date","2026-11-22").put("group",5))
        val data = JSONObject().put("groups",rows).put(ALARMS, JSONArray().put(rule("default","Diurno"))
            .put(rule("default","Noturno").put("shift",19)))
        val changed = LocalDate.parse("2026-11-19")
        assertEquals(5, engine.day(data, changed).group)
        assertEquals(1, ShiftAlarms.group(data, changed))
        assertEquals(5, ShiftAlarms.group(data, changed.plusDays(3)))
        val queue = ShiftAlarms.window(engine, data, Instant.parse("2026-11-18T23:00:00Z"), utc)
        assertEquals(listOf("Diurno · 2026-11-19"), queue[Instant.parse("2026-11-19T06:30:00Z")])
        assertEquals(listOf("Noturno · 2026-11-22"), queue[Instant.parse("2026-11-22T18:30:00Z")])
        assertFalse(queue.containsKey(Instant.parse("2026-11-22T06:30:00Z")))
        rows.getJSONObject(0).put("syncAlarms", true)
        val revised = ShiftAlarms.window(engine, data, Instant.parse("2026-11-18T23:00:00Z"), utc)
        assertFalse(revised.containsKey(Instant.parse("2026-11-19T06:30:00Z")))
        assertTrue(revised.containsKey(Instant.parse("2026-11-19T18:30:00Z")))
    }

    @Test fun personalSwapsAndDisabledSpecificRulesStillApplyWhenGroupKept() {
        val rules = JSONArray().put(rule("default","Dia")).put(rule("default","Noite").put("shift",19))
            .put(rule("date","Silenciar","2026-11-21").put("enabled",false))
        val data = JSONObject().put(ALARMS,rules).put("groups",JSONArray().put(
            JSONObject().put("date","2026-11-19").put("group",5).put("syncAlarms",false)))
            .put("overrides",JSONObject().put("2026-11-19",0))
            .put("swaps",JSONArray().put(JSONObject().put("worked","2026-11-19").put("ceded","2026-11-20").put("shift",19)))
        engine.validate(data)
        val queue = ShiftAlarms.window(engine,data,Instant.parse("2026-11-18T23:00:00Z"),utc)
        assertEquals(listOf("Noite · 2026-11-19"), queue[Instant.parse("2026-11-19T18:30:00Z")])
        assertTrue(queue.keys.none { it.toString().startsWith("2026-11-20") || it.toString().startsWith("2026-11-21") })
        assertTrue(queue.containsKey(Instant.parse("2026-11-22T06:30:00Z")))
    }
}
