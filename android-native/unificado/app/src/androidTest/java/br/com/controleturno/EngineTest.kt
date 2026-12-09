package br.com.controleturno

import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EngineTest {
    private val cycle = JSONObject(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.assets.open("cycle.json").bufferedReader().use { it.readText() })
    private val engine = Engine(cycle)
    private val date = LocalDate.parse("2026-11-30")
    private val key = date.toString()
    private val cutoff = date.plusDays(2).atStartOfDay()
    private fun data(shift: Int): JSONObject = JSONObject().put("profile",JSONObject().put("group",1))
        .put("overrides",JSONObject().put(key,shift))
    private fun record(data: JSONObject, vararg pairs: Pair<String,Any>) {
        val row = JSONObject()
        for ((name,value) in pairs) row.put(name,value)
        data.put("records",JSONObject().put(key,row))
    }
    @Test fun overtimeDefaultsToExtraAndOccurrenceDeterminesBank() {
        val base=data(7)
        record(base,"entry" to key+"T07:00","exit" to key+"T21:00")
        val row=base.getJSONObject("records").getJSONObject(key)
        assertEquals(120,engine.day(base,date,cutoff).extra)
        row.put("code","HC")
        assertEquals(120,engine.day(base,date,cutoff).bank)
        assertEquals(0,engine.day(base,date,cutoff).extra)
        row.put("code","CP").put("entry",key+"T09:00").put("exit",key+"T19:00")
        assertEquals(-120,engine.day(base,date,cutoff).bank)
        base.getJSONObject("overrides").put(key,0)
        row.put("shift",8).put("entry",key+"T08:00").put("exit",key+"T12:00").put("code","HC")
        assertEquals(240,engine.day(base,date,cutoff).bank)
    }
    @Test fun datedGroupAndSwapLedgerUseStartOfJourney() {
        val base=data(19).put("groups",JSONArray().put(JSONObject().put("date","2026-12-01").put("group",4).put("syncAlarms",false)))
        assertEquals(1,engine.day(base,date,cutoff).group)
        assertEquals(4,engine.day(base,date.plusDays(1),cutoff).group)
        assertEquals(1,ShiftAlarms.group(base,date.plusDays(1)))
        base.getJSONObject("overrides").put(key,0).put("2026-12-01",19)
        base.put("swaps",JSONArray()
            .put(JSONObject().put("worked",key).put("shift",19).put("partnerGroup",2))
            .put(JSONObject().put("ceded","2026-12-01").put("shift",7).put("partnerGroup",4)))
        engine.validate(base)
        val rows=engine.swapMovements(base,LocalDateTime.parse("2026-12-02T07:00"))
        assertEquals(listOf(4,2),rows.map {it.group})
        assertEquals(listOf(-1,1),rows.map {it.days})
        assertEquals(date,rows.last().date)
        assertEquals(date.plusDays(1).atTime(7,0),rows.last().end)
        assertEquals(1,engine.swapMovements(base,cutoff).size)
    }
    @Test fun completeCycleMatchesExcelIdsAndHasOneGroupPerTurn() {
        for (offset in 0L..34L) {
            val d = date.plusDays(offset)
            val id = Math.floorMod(d.toEpochDay()+25569L,35L)+1
            val expected = cycle.getJSONArray(id.toString())
            val shifts = (1..5).map { g ->
                val day = engine.day(JSONObject().put("profile",JSONObject().put("group",g)),d,cutoff)
                assertEquals(expected.getString(g-1).toIntOrNull() ?: 0,day.shift)
                day.shift
            }
            assertEquals(1,shifts.count { it==7 })
            assertEquals(1,shifts.count { it==19 })
        }
    }
    @Test fun overnightIsPresumedOnlyOnceTheShiftEnds() {
        val base=data(19)
        val live=engine.day(base,date,LocalDateTime.parse("2026-12-01T06:59:59"))
        assertEquals("Em andamento",live.status)
        assertEquals(0,live.worked)
        val closed=engine.day(base,date,date.plusDays(1).atTime(7,0))
        assertEquals(720,closed.worked)
        assertEquals(date.plusDays(1).atTime(7,0),closed.exit)
        assertTrue(closed.assumedEntry && closed.assumedExit)
        assertTrue(engine.day(base,date,date.minusDays(1).atTime(20,0)).forecast)
    }
    @Test fun correctionReplacesPresumedEndpoint() {
        val base=data(7)
        record(base,"entry" to key+"T07:06","code" to "EM")
        assertEquals(714,engine.day(base,date,cutoff).worked)
        base.getJSONObject("records").getJSONObject(key).put("exit",key+"T19:07")
        base.put("tolerances",JSONArray().put(JSONObject().put("date",key).put("minutes",5)))
        val corrected=engine.day(base,date,cutoff)
        assertEquals(6,corrected.missing)
        assertEquals(7,corrected.extra)
        assertFalse(corrected.assumedExit)
        base.getJSONObject("records").getJSONObject(key).put("exit",key+"T19:05")
        assertEquals(0,engine.day(base,date,cutoff).extra)
    }
    @Test fun wholeSwapMovesAcrossMonthsWithoutDuplicateExtra() {
        val base=data(0)
        val dec=date.plusDays(2)
        base.getJSONObject("overrides").put(dec.toString(),7)
        record(base,"shift" to 7,"entry" to key+"T07:00","exit" to key+"T19:00")
        assertEquals(720,engine.day(base,date,cutoff).extra)
        base.put("swaps",JSONArray().put(JSONObject().put("worked",key).put("ceded",dec.toString()).put("shift",7)))
        assertEquals(0,engine.day(base,date,cutoff).extra)
        assertEquals("PT",engine.day(base,date,cutoff).code)
        assertEquals(0,engine.day(base,dec,cutoff).planned)
    }
    @Test fun bankCreditRemainsInFollowingMonth() {
        val historical = LocalDate.parse("2020-01-31")
        val base=JSONObject().put("overrides",JSONObject().put(historical.toString(),7))
        val r=JSONObject().put("entry","2020-01-31T07:00").put("exit","2020-01-31T20:00").put("bank",35)
        base.put("records",JSONObject().put(historical.toString(),r))
        assertEquals(25,engine.day(base,historical).extra)
        assertEquals(35,engine.balance(base,historical.plusMonths(1)))
        base.put("uses",JSONArray().put(JSONObject().put("date","2020-02-10").put("minutes",20)))
        engine.validate(base)
        assertEquals(15,engine.balance(base,historical.plusMonths(1)))
    }
    @Test fun administrativeWorkOnRestDayUsesActualDuration() {
        val base=data(0)
        record(base,"shift" to 8,"entry" to key+"T09:15","exit" to key+"T15:45")
        val result=engine.day(base,date,cutoff)
        assertEquals("Administrativo",result.label)
        assertEquals(390,result.extra)
        assertEquals(0,result.planned)
        base.getJSONObject("records").getJSONObject(key).remove("exit")
        assertThrows(IllegalArgumentException::class.java) { engine.validate(base) }
    }
    @Test fun vacationOverridesPresumptionAndChecksEntitlement() {
        val base=data(7)
        base.put("periods",JSONArray().put(JSONObject().put("id","a").put("start","2024-01-01").put("end","2024-12-31").put("sold",1).put("days",2)))
        base.put("vacations",JSONArray().put(JSONObject().put("period","a").put("start",key).put("end",key)))
        engine.validate(base)
        assertEquals("FE",engine.day(base,date,cutoff).code)
        assertEquals(0,engine.day(base,date,cutoff).worked)
        base.getJSONArray("vacations").getJSONObject(0).put("end",date.plusDays(1).toString())
        assertThrows(IllegalArgumentException::class.java) { engine.validate(base) }
    }
}
