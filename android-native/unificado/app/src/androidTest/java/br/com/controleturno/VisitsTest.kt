package br.com.controleturno

import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class VisitsTest {
    private val engine=Engine(JSONObject(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.assets.open("cycle.json").bufferedReader().use { it.readText() }))
    private val date=LocalDate.parse("2026-06-12")
    private fun data(shift:Int)=JSONObject().put("overrides",JSONObject().put(date.toString(),shift))
    @Test fun sameEventsSupportBothRulesAndCorrection() {
        val data=data(7)
        for((inside,hour) in listOf(true to 7,false to 12,true to 13,false to 19)) {
            assertTrue(recordBoundary(data,engine,inside,date.atTime(hour,0)))
            assertFalse(recordBoundary(data,engine,inside,date.atTime(hour,0)))
        }
        val now=date.plusDays(1).atStartOfDay()
        assertEquals(720,engine.day(data,date,now).worked)
        data.obj("workplace").put("mode","periods")
        assertEquals(660,engine.day(data,date,now).worked)
        assertEquals(60,engine.day(data,date,now).missing)
        val row=data.obj("records").obj(date.toString())
        assertEquals(date.atTime(7,0).toString(),row.getString("entry"))
        assertEquals(date.atTime(19,0).toString(),row.getString("exit"))
        assertEquals("gps",row.getString("exitSource"))
        row.manualPunch("entry",date.atTime(7,0).toString())
        row.syncGpsPunches()
        assertEquals("manual",row.getString("entrySource"))
        assertEquals(720,engine.day(data,date,now).worked)
        assertEquals(2,row.visits().size)
    }
    @Test fun repeatedBoundaryAtExitDoesNotReopenVisit() {
        val root=data(7)
        assertTrue(recordBoundary(root,engine,true,date.atTime(7,0)))
        assertTrue(recordBoundary(root,engine,false,date.atTime(12,0)))
        assertFalse(recordBoundary(root,engine,true,date.atTime(12,0)))
        assertTrue(recordBoundary(root,engine,true,date.atTime(13,0)))
    }
    @Test fun historyPreservesChangesAndSeparateEvents() {
        fun item(t:String,n:String)=JSONObject().put("timestamp",t).put("note",n)
        val gps="Entrada por localização"
        val rows=listOf(item("a",gps),item("a",gps),item("b",gps),item("b","manual"))
        val events=historyEvents(rows)
        assertEquals(listOf(2,1,1),events.map {it.size})
        assertEquals(rows,events.flatten())
    }
    @Test fun overnightReentryAndExitStayOnStartingDate() {
        val data=data(19)
        for((inside,stamp) in listOf(true to date.atTime(19,0),false to date.plusDays(1).atTime(1,0),
                true to date.plusDays(1).atTime(2,0),false to date.plusDays(1).atTime(7,0)))
            assertTrue(recordBoundary(data,engine,inside,stamp))
        assertEquals(1,data.obj("records").length())
        assertEquals(2,data.obj("records").obj(date.toString()).visits().size)
        data.obj("workplace").put("mode","periods")
        assertEquals(660,engine.day(data,date,date.plusDays(2).atStartOfDay()).worked)
    }
}
