package br.com.controleturno

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import org.json.JSONObject

internal data class Visit(val start: LocalDateTime, val end: LocalDateTime?)
internal fun JSONObject.visits() = listObjects("visits").map {
    Visit(LocalDateTime.parse(it.getString("in")), it.optString("out").takeIf(String::isNotBlank)?.let(LocalDateTime::parse))
}
internal fun visitText(record: JSONObject) = record.visits().joinToString("; ") {
    it.start.toString().replace('T',' ') + " – " + (it.end?.toString()?.replace('T',' ') ?: "em aberto")
}

internal fun JSONObject.syncGpsPunches() {
    val intervals=visits()
    if(intervals.isEmpty()) return
    fun sync(field:String, stamp:LocalDateTime?) {
        val source=optString(field+"Source")
        if(source=="manual" || (source!="gps" && optString(field).isNotBlank())) return
        if(stamp==null) remove(field) else put(field,stamp.toString())
        put(field+"Source","gps")
    }
    sync("entry",intervals.first().start)
    sync("exit",intervals.last().end)
}

internal fun JSONObject.manualPunch(field:String,value:String) {
    put(field+"Source","manual")
    if(value.isBlank()) remove(field) else put(field,value)
}

// The open visit owns the exit, even after midnight.
internal fun recordBoundary(data: JSONObject, engine: Engine, inside: Boolean, stamp: LocalDateTime): Boolean {
    val config=data.obj("workplace")
    val records=data.obj("records")
    val open=config.optString("open")
    if (!inside) {
        if(open.isBlank()) return false
        val list=records.optJSONObject(open)?.optJSONArray("visits")
        val last=list?.optJSONObject(list.length()-1)
        if(last!=null && !last.has("out")) {
            if (stamp <= LocalDateTime.parse(last.getString("in"))) return false
            last.put("out",stamp.toString())
            records.getJSONObject(open).syncGpsPunches()
        }
        config.remove("open")
        return true
    }
    if(open.isNotBlank()) return false
    val today=stamp.toLocalDate()
    val date=listOf(today.minusDays(1),today,today.plusDays(1)).map { engine.day(data,it,stamp) }
        .filter { it.start!=null && stamp >= it.start.minusHours(2) && stamp < it.end }
        .minByOrNull { Duration.between(stamp,it.start).abs() }?.date ?: today
    val row=records.obj(date.toString())
    val last=row.visits().lastOrNull()
    if(last != null && (last.end == null || stamp <= last.end)) return false
    row.arr("visits").put(JSONObject().put("in",stamp.toString()))
    row.syncGpsPunches()
    if(!row.has("shift") && engine.day(data,date,stamp).shift==0)
        row.put("shift",if(stamp.hour in 6..17) 7 else 19)
    config.put("open",date.toString())
    return true
}

internal fun historyEvents(rows: List<JSONObject>): List<List<JSONObject>> {
    val events = mutableListOf<MutableList<JSONObject>>()
    for (row in rows) {
        val note = row.optString("note")
        val stamp = row.optString("timestamp")
        val previous = events.lastOrNull()?.first()
        if (note in setOf("Entrada por localização", "Saída por localização") && stamp.isNotEmpty() &&
            previous != null && previous.optString("timestamp") == stamp && previous.optString("note") == note) {
            events.last().add(row)
        } else events.add(mutableListOf(row))
    }
    return events
}
