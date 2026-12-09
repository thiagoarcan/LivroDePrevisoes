package br.com.controleturno

import android.content.Context
import org.json.JSONObject
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

data class Day(
    val date: LocalDate, val group: Int, val shift: Int, val label: String,
    val start: LocalDateTime?, val end: LocalDateTime?, val entry: LocalDateTime?, val exit: LocalDateTime?,
    val status: String, val forecast: Boolean, val worked: Int, val missing: Int,
    val extra: Int, val bank: Int, val code: String,
    val assumedEntry: Boolean, val assumedExit: Boolean, val planned: Int, val reason: String
)

internal fun JSONObject.listObjects(key: String): List<JSONObject> {
    val array = optJSONArray(key) ?: return emptyList()
    return (0 until array.length()).map { array.getJSONObject(it) }
}

internal data class SwapMovement(val group: Int, val start: LocalDateTime, val end: LocalDateTime, val days: Int, val date: LocalDate)

internal fun workGroup(data: JSONObject, date: LocalDate): Int =
    data.listObjects("groups").filter { it.getString("date") <= date.toString() }
        .maxByOrNull { it.getString("date") }?.getInt("group") ?: data.optJSONObject("profile")?.optInt("group",1) ?: 1

class Engine(private val cycle: JSONObject) {
    constructor(context: Context) : this(JSONObject(context.assets.open("cycle.json").bufferedReader().use { it.readText() }))

    private fun effective(data: JSONObject, key: String, date: LocalDate): JSONObject? =
        data.listObjects(key).filter { it.getString("date") <= date.toString() }.maxByOrNull { it.getString("date") }

    internal fun groupPosition(date: LocalDate, group: Int): String {
        val index = (Math.floorMod(date.toEpochDay() + 25569L, 35L) + 1).toString()
        return cycle.getJSONArray(index).getString(group - 1)
    }

    fun day(data: JSONObject, date: LocalDate, now: LocalDateTime = LocalDateTime.now()): Day {
        val key = date.toString()
        val group = workGroup(data,date)
        val position = groupPosition(date,group)
        val planned = data.optJSONObject("overrides")?.optInt(key, position.toIntOrNull() ?: 0) ?: (position.toIntOrNull() ?: 0)
        val swaps = data.listObjects("swaps")
        val received = swaps.firstOrNull { it.optString("worked") == key }
        val ceded = swaps.any { it.optString("ceded") == key }
        val vacation = data.listObjects("vacations").any { key >= it.getString("start") && key <= it.getString("end") }
        val record = data.optJSONObject("records")?.optJSONObject(key) ?: JSONObject()
        val absent = record.optBoolean("absent")
        val normal = received?.optInt("shift") ?: planned
        val visits = record.visits()
        val auto = visits.isNotEmpty() && listOf("entry","exit").all { field ->
            record.optString(field+"Source")=="gps" || (!record.has(field+"Source") && record.optString(field).isBlank())
        }
        val hasPunch = auto || record.optString("entry").isNotBlank() || record.optString("exit").isNotBlank()
        val shift = if (ceded || vacation || absent) 0 else if (normal > 0) normal else if (hasPunch) record.optInt("shift") else 0
        val actualIn = if(auto) visits.first().start else record.optString("entry").takeIf { it.isNotBlank() }?.let(LocalDateTime::parse)
        val actualOut = if(auto) visits.last().end else record.optString("exit").takeIf { it.isNotBlank() }?.let(LocalDateTime::parse)
        val start = when (shift) { 7,19 -> date.atTime(shift,0); 8 -> actualIn; else -> null }
        val end = if (shift == 8) actualOut else start?.plusHours(12)
        val future = date > now.toLocalDate()
        val completed = (!auto || actualOut!=null) && !future && end != null && (now >= end || actualIn != null && actualOut != null && actualOut <= now)
        val entry = if (start == null) null else actualIn ?: start.takeIf { completed }
        val exit = if (end == null) null else actualOut ?: end.takeIf { completed }
        val parts = auto && data.optJSONObject("workplace")?.optString("mode")=="periods"
        val closed = visits.filter { it.end!=null && it.end<=now }
        val hours = if(parts && shift>0) closed.sumOf {Duration.between(it.start,it.end).toMinutes().toInt()} else if (completed && entry != null && exit != null) Duration.between(entry, exit).toMinutes().toInt().coerceAtLeast(0) else 0
        val tolerance = effective(data,"tolerances",date)?.getInt("minutes") ?: 0
        fun delta(first: LocalDateTime?, last: LocalDateTime?): Int {
            if (!completed || first == null || last == null) return 0
            return Duration.between(first,last).toMinutes().toInt().takeIf { kotlin.math.abs(it) > tolerance } ?: 0
        }
        val early = delta(entry,start)
        val late = delta(end,exit)
        val offDutyWork = normal == 0 && shift > 0
        val insideShift = if(parts && start!=null && end!=null) closed.sumOf {
            Duration.between(maxOf(it.start,start),minOf(it.end!!,end)).toMinutes().toInt().coerceAtLeast(0)
        } else 0
        val gross = if(parts && !offDutyWork && completed) (hours-insideShift).takeIf {it>tolerance} ?: 0 else if (offDutyWork) hours else maxOf(early,0) + maxOf(late,0)
        val missing = if(parts && normal>0 && completed) (720-insideShift).takeIf {it>tolerance} ?: 0 else if (absent && !vacation && !ceded && normal > 0 && date.atTime(normal,0).plusHours(12) <= now) 720 else if (offDutyWork) 0 else maxOf(-early,0) + maxOf(-late,0)
        val occurrence = record.optString("code")
        val bank = when (occurrence) {
            "HC" -> gross
            "CP" -> -(if(offDutyWork) hours else missing)
            else -> record.optInt("bank").coerceIn(0,gross)
        }
        val extra = if (occurrence=="HC" || occurrence=="CP" && offDutyWork) 0 else gross-bank.coerceAtLeast(0)
        val label = when {
            vacation -> "Férias"
            absent -> "Ausência"
            ceded -> "Permuta cedida"
            shift == 8 -> "Administrativo"
            shift == 7 -> "Diurno"
            shift == 19 -> "Noturno"
            position == "null" -> "Saída de turno"
            else -> "Folga"
        }
        val status = when {
            future -> "Previsão"
            start == null -> label
            completed && actualIn == null && actualOut == null -> "Jornada presumida"
            completed && (actualIn == null || actualOut == null) -> "Marcação incompleta"
            completed -> "Registrado"
            start > now && actualIn == null -> "Previsto"
            else -> "Em andamento"
        }
        val code = when {
            vacation -> "FE"
            received != null || ceded -> "PT"
            record.optString("code").isNotBlank() -> record.optString("code")
            gross > 0 -> "HE"
            else -> ""
        }
        return Day(date,group,shift,label,start,end,entry,exit,status,future,hours,missing,extra,bank,
            code,completed && actualIn == null,completed && actualOut == null,
            if (!ceded && !vacation && normal > 0) 720 else 0, if (vacation) "FÉRIAS" else record.optString("reason"))
    }

    internal fun partner(swap: JSONObject): Int {
        if (swap.has("partnerGroup")) return swap.getInt("partnerGroup")
        val date = swap.optString("worked").takeIf { it.isNotBlank() }?.let(LocalDate::parse) ?: return 0
        val row = cycle.getJSONArray((Math.floorMod(date.toEpochDay()+25569L,35L)+1).toString())
        return (1..5).singleOrNull { row.optString(it-1) == swap.optString("shift") } ?: 0
    }

    internal fun swapMovements(data: JSONObject, now: LocalDateTime): List<SwapMovement> {
        val original = JSONObject().apply {
            for (field in listOf("profile","groups","overrides")) if (data.has(field)) put(field,data.get(field))
        }
        return buildList {
            for (swap in data.listObjects("swaps")) {
                val group = partner(swap)
                for (field in listOf("worked","ceded")) {
                    val date = swap.optString(field).takeIf { it.isNotBlank() }?.let(LocalDate::parse) ?: continue
                    val worked = field == "worked"
                    val shift = if (worked) swap.getInt("shift") else day(original,date,now).shift
                    val scheduled = date.atTime(shift,0)
                    val record = if (worked) data.optJSONObject("records")?.optJSONObject(date.toString()) else null
                    if (record?.optBoolean("absent")==true) continue
                    val start = record?.optString("entry")?.takeIf { it.isNotBlank() }?.let(LocalDateTime::parse) ?: scheduled
                    val end = record?.optString("exit")?.takeIf { it.isNotBlank() }?.let(LocalDateTime::parse) ?: scheduled.plusHours(12)
                    if (end <= now) add(SwapMovement(group,start,end,if (worked) 1 else -1, date))
                }
            }
        }.sortedByDescending { it.start }
    }

    fun balance(data: JSONObject, through: LocalDate): Int {
        val records = data.optJSONObject("records")
        val credits = records?.keys()?.asSequence()?.filter { it <= through.toString() }
            ?.sumOf { day(data,LocalDate.parse(it)).bank } ?: 0
        return credits - data.listObjects("uses").filter { it.getString("date") <= through.toString() }.sumOf { it.getInt("minutes") }
    }

    fun validate(data: JSONObject) {
        val profile = data.optJSONObject("profile")
        require(profile == null || profile.optInt("group",1) in 1..5) { "Selecione um grupo de 1 a 5." }
        for (name in listOf("groups","tolerances")) {
            val dates = mutableSetOf<LocalDate>()
            for (row in data.listObjects(name)) {
                require(dates.add(LocalDate.parse(row.getString("date")))) { "Já existe uma configuração nessa data." }
                require(if (name=="groups") row.getInt("group") in 1..5 else row.getInt("minutes") >= 0) { "Configuração inválida." }
            }
        }
        val vacationDates = data.listObjects("vacations").map { v ->
            val start = LocalDate.parse(v.getString("start"))
            val end = LocalDate.parse(v.getString("end"))
            require(start <= end) { "O término das férias antecede o início." }
            Triple(start,end,v.getString("period"))
        }.sortedBy { it.first }
        require(vacationDates.zipWithNext().none { (a,b) -> a.second >= b.first }) { "As parcelas de férias se sobrepõem." }
        val periods = data.listObjects("periods")
        require(periods.map { it.getString("id") }.distinct().size == periods.size) { "Período aquisitivo duplicado." }
        val overrides = data.optJSONObject("overrides") ?: JSONObject()
        for (key in overrides.keys()) {
            LocalDate.parse(key)
            require(overrides.getInt(key) in listOf(0,7,19)) { "Turno inválido." }
        }
        require(vacationDates.all { v -> periods.any { it.getString("id")==v.third } }) { "Selecione o período aquisitivo." }
        for (p in periods) {
            require(LocalDate.parse(p.getString("start")) <= LocalDate.parse(p.getString("end"))) { "Período aquisitivo inválido." }
            val consumed = vacationDates.filter { it.third == p.getString("id") }.sumOf { it.second.toEpochDay()-it.first.toEpochDay()+1 }
            require(p.optInt("sold") >= 0 && consumed+p.optInt("sold") <= p.getInt("days")) { "Dias de férias excedem o saldo disponível." }
        }
        val swapDates = mutableSetOf<String>()
        val original = JSONObject().apply {
            for (field in listOf("profile","groups","overrides","vacations")) {
                if (data.has(field)) put(field,data.get(field))
            }
        }
        for (s in data.listObjects("swaps")) {
            require(s.optString("worked").isNotBlank() || s.optString("ceded").isNotBlank()) { "Informe ao menos uma jornada da permuta." }
            require(!s.has("partnerGroup") || s.getInt("partnerGroup") in 1..5) { "Grupo da permuta inválido." }
            for (field in listOf("worked","ceded")) {
                val key = s.optString(field)
                if (key.isBlank()) continue
                val d = LocalDate.parse(key)
                require(swapDates.add(key)) { "Esta jornada já participa de uma permuta." }
                require(vacationDates.none { d in it.first..it.second }) { "Permuta coincide com férias." }
                require((day(original,d).shift == 0) == (field=="worked")) { "Selecione a folga trabalhada e a jornada cedida na escala." }
            }
            require(s.optInt("shift") in listOf(7,19)) { "Selecione o turno recebido." }
        }
        val records = data.optJSONObject("records") ?: JSONObject()
        for (key in records.keys()) {
            val date = LocalDate.parse(key)
            val r = records.getJSONObject(key)
            val d = day(data,date)
            val entry = r.optString("entry").takeIf { it.isNotBlank() }?.let(LocalDateTime::parse)
            val exit = r.optString("exit").takeIf { it.isNotBlank() }?.let(LocalDateTime::parse)
            if (entry != null || exit != null) {
                val suppressed = d.label in listOf("Ausência","Férias","Permuta cedida")
                require(suppressed || d.start != null) { "Selecione o turno de referência da folga trabalhada." }
                val first = entry ?: d.start
                val last = exit ?: d.end
                require(first == null || last == null || last > first) { "A saída deve ocorrer depois da entrada." }
            }
            val savedBank = r.optInt("bank")
            require(savedBank == 0 || savedBank > 0 && (d.label in listOf("Férias","Ausência") || savedBank <= d.bank+d.extra)) { "O crédito solicitado excede as horas extras disponíveis." }
            if (r.optInt("shift") == 8 && !r.optBoolean("absent")) require(entry != null && exit != null) { "Informe entrada e saída do trabalho administrativo." }
        }
        val uses = data.listObjects("uses")
        for (u in uses) {
            val dt = LocalDate.parse(u.getString("date"))
            require(dt <= LocalDate.now() && u.getInt("minutes") > 0) { "Informe uma utilização positiva até a data de hoje." }
        }
    }
}
