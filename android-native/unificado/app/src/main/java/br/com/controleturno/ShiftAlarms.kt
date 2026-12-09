package br.com.controleturno

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.Executors
import java.util.TreeMap

internal const val ALARMS = "alarms"
internal const val SCHOOL = "schoolHolidays"
internal fun JSONObject.rows(key: String): List<JSONObject> {
    val rows = optJSONArray(key) ?: return emptyList()
    return (0 until rows.length()).map { rows.getJSONObject(it) }
}

internal fun validateAlarmSettings(data: JSONObject) {
    for (row in data.rows("groups")) {
        require(!row.has("syncAlarms") || row.get("syncAlarms") is Boolean) { "Opção de grupo dos alarmes inválida." }
    }
    for (period in data.rows("periods")) {
        val deadline = period.optString("deadline")
        if (deadline.isNotEmpty()) LocalDate.parse(deadline)
        require(!period.optBoolean("reminder") || deadline.isNotEmpty()) { "Informe o prazo do lembrete de férias." }
    }
    listOf(ALARMS, SCHOOL).forEach { key ->
        require(!data.has(key) || data.optJSONArray(key) != null) { "Configuração de alarmes inválida." }
        val ids = data.rows(key).map { it.getString("id") }
        require(ids.all { it.isNotBlank() } && ids.distinct().size == ids.size) { "Identificador de alarme ou período duplicado." }
    }
    for (school in data.rows(SCHOOL)) {
        require(LocalDate.parse(school.getString("end")) >= LocalDate.parse(school.getString("start"))) {
            "O término das férias escolares deve ser igual ou posterior ao início."
        }
    }
    for (alarm in data.rows(ALARMS)) {
        require(alarm.getString("label").isNotBlank()) { "Informe um nome para o alarme." }
        require(alarm.getString("scope") in listOf("default", "weekend", "school", "date", "weekdayRegular", "weekendRegular", "weekdaySchool", "weekendSchool")) { "Condição do alarme inválida." }
        if (alarm.getString("scope") == "date") LocalDate.parse(alarm.getString("date"))
        require(alarm.getInt("shift") in listOf(7, 19)) { "Selecione o turno." }
        require(alarm.getString("anchor") in listOf("start", "end")) { "Selecione entrada ou saída." }
        require(alarm.getInt("offset") in -1440..1440) { "Use um deslocamento de até 1.440 minutos." }
    }
}

object ShiftAlarms {
    private const val FIRE = "br.com.controleturno.FIRE"
    private const val REFRESH = "br.com.controleturno.REFRESH"
    private const val CHANNEL = "lembretes_de_turno"
    private const val WHEN = "scheduled"
    private const val LABELS = "labels"
    private const val NEXT = "proximo_alarme"
    private const val QUEUE = "agendados"
    private const val EXACT = "exatos"
    private const val MAX_PENDING = 128
    private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    private val lock = Any()
    private val receiverWorker = Executors.newSingleThreadExecutor()

    fun canScheduleExact(context: Context): Boolean = Build.VERSION.SDK_INT < 31 ||
        requireNotNull(context.getSystemService(AlarmManager::class.java)).canScheduleExactAlarms()

    fun next(context: Context): Pair<LocalDateTime, String>? {
        val prefs = context.getSharedPreferences(NEXT, Context.MODE_PRIVATE)
        val trigger = Instant.ofEpochMilli(prefs.getLong(WHEN, 0))
        if (!trigger.isAfter(Instant.now())) return null
        return LocalDateTime.ofInstant(trigger, ZoneId.systemDefault()) to prefs.getString(LABELS, "").orEmpty()
    }

    fun scheduled(context: Context): Map<LocalDateTime, List<String>> {
        val prefs = context.getSharedPreferences(NEXT, Context.MODE_PRIVATE)
        val queue = JSONObject(prefs.getString(QUEUE, "{}") ?: "{}")
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val result = TreeMap<LocalDateTime, List<String>>()
        for (key in queue.keys()) {
            val millis = key.toLong()
            if (millis <= now) continue
            val lines = queue.getJSONArray(key)
            result[LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), zone)] = (0 until lines.length()).map { lines.getString(it) }
        }
        return result
    }

    fun group(data: JSONObject, date: LocalDate): Int =
        data.rows("groups").filter { it.getString("date") <= date.toString() && it.optBoolean("syncAlarms", true) }
            .maxByOrNull { it.getString("date") }?.getInt("group") ?: data.optJSONObject("profile")?.optInt("group", 1) ?: 1

    fun refreshSafely(context: Context, data: JSONObject, force: Boolean = true) {
        runCatching { refresh(context, data, force) }.onFailure { Log.e("ControleTurno", "Falha ao atualizar alarmes.", it) }
    }

    private fun fireIntent(context: Context, millis: Long): PendingIntent {
        val fire = Intent(context, AlarmReceiver::class.java).setAction(FIRE)
            .setData(Uri.parse("controleturno://alarme/" + millis)).putExtra(WHEN, millis)
        return PendingIntent.getBroadcast(context, 1, fire, FLAGS)
    }

    private fun refresh(context: Context, data: JSONObject, force: Boolean) = synchronized(lock) {
        val alarmManager = requireNotNull(context.getSystemService(AlarmManager::class.java))
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val settings = data.rows(ALARMS)
        val engine = Engine(context)
        val events = window(engine, data, now, zone)
        val prefs = context.getSharedPreferences(NEXT, Context.MODE_PRIVATE)
        val old = JSONObject(prefs.getString(QUEUE, "{}") ?: "{}")
        val exact = canScheduleExact(context)
        val full = force || !prefs.contains(QUEUE) || prefs.getBoolean(EXACT, false) != exact
        val next = JSONObject()
        val show = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            PendingIntent.getActivity(context, 3, it, FLAGS)
        }
        for ((instant, lines) in events) {
            val time = instant.toEpochMilli()
            val k = time.toString()
            next.put(k, JSONArray().apply { lines.forEach { put(it) } })
            // Labels live in the registry; changing just a label does not require a new OS alarm.
            if (!full && old.has(k)) continue
            val pending = fireIntent(context, time)
            if (exact) {
                try {
                    alarmManager.setAlarmClock(AlarmManager.AlarmClockInfo(time, show), pending)
                } catch (permissionChanged: SecurityException) {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pending)
                }
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pending)
            }
        }
        // Drop the single broadcast used by previous versions, which had no data URI.
        if (!prefs.contains(QUEUE)) {
            val legacy = PendingIntent.getBroadcast(context, 1, Intent(context, AlarmReceiver::class.java).setAction(FIRE),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
            if (legacy != null) { alarmManager.cancel(legacy); legacy.cancel() }
        }
        for (k in old.keys()) if (!next.has(k)) {
            val obsolete = fireIntent(context, k.toLong())
            alarmManager.cancel(obsolete)
            obsolete.cancel()
        }
        val first = events.entries.firstOrNull()
        prefs.edit().putString(QUEUE, next.toString()).putBoolean(EXACT, exact)
            .putLong(WHEN, first?.key?.toEpochMilli() ?: 0L).putString(LABELS, first?.value?.joinToString(" / ").orEmpty()).apply()
        val refresh = PendingIntent.getBroadcast(context, 2, Intent(context, AlarmReceiver::class.java).setAction(REFRESH), FLAGS)
        if (settings.isEmpty()) alarmManager.cancel(refresh)
        else {
            val tomorrow = today.plusDays(1).atTime(LocalTime.of(0, 15)).atZone(zone).toInstant()
            alarmManager.set(AlarmManager.RTC_WAKEUP, tomorrow.toEpochMilli(), refresh)
        }
    }

    internal fun upcoming(engine: Engine, data: JSONObject, now: Instant, zone: ZoneId): Pair<Instant?, List<String>> {
        val first = collect(engine, data, now, zone, null).entries.firstOrNull()
        return first?.key to first?.value.orEmpty()
    }

    internal fun window(engine: Engine, data: JSONObject, now: Instant, zone: ZoneId): Map<Instant, List<String>> {
        val cutoff = now.atZone(zone).plusDays(35).toInstant()
        val events = collect(engine, data, now, zone, cutoff)
        if (events.isNotEmpty()) return events.entries.take(MAX_PENDING).associate { it.key to it.value }
        // Long vacations and exceptions can place the next event beyond an entire cycle.
        val (time, labels) = upcoming(engine, data, now, zone)
        return if (time == null) emptyMap() else mapOf(time to labels)
    }

    private fun collect(engine: Engine, data: JSONObject, now: Instant, zone: ZoneId, cutoff: Instant?): Map<Instant, List<String>> {
        val today = LocalDateTime.ofInstant(now, zone).toLocalDate()
        val settings = data.rows(ALARMS)
        val schools = data.rows(SCHOOL)
        val events = sortedMapOf<Instant, MutableList<String>>()
        fun consider(time: Instant, label: String) {
            if (time <= now || cutoff != null && time > cutoff) return
            val lines = events.getOrPut(time) { mutableListOf() }
            if (label !in lines) lines += label
        }
        if (settings.isNotEmpty()) {
            val adjusted = if (data.rows("groups").all { it.optBoolean("syncAlarms", true) }) data else JSONObject().apply {
                for (key in data.keys()) if (key != "groups") put(key, data.get(key))
                put("groups", JSONArray().apply { data.rows("groups").filter { it.optBoolean("syncAlarms", true) }.forEach { put(it) } })
            }
            // Between dated changes, both the 35-day cycle and the weekday pattern repeat.
            val boundaries = sortedSetOf(today)
            fun boundary(value: String) {
                if (value.isBlank()) return
                val date = LocalDate.parse(value)
                if (date >= today && cutoff == null) boundaries += date
            }
            for ((key, fields) in mapOf(SCHOOL to listOf("start","end"), "vacations" to listOf("start","end"),
                    "swaps" to listOf("worked","ceded"), "groups" to listOf("date"))) {
                data.rows(key).forEach { row -> fields.forEach { boundary(row.optString(it)) } }
            }
            for (key in listOf("records", "overrides")) data.optJSONObject(key)?.keys()?.forEach(::boundary)
            settings.filter { it.optString("scope") == "date" }.forEach { boundary(it.getString("date")) }
            var examined: LocalDate? = null
            outer@ for (boundary in boundaries) for (delta in -2L..37L) {
                val date = boundary.plusDays(delta)
                if (examined != null && date <= examined) continue
                examined = date
                // An alarm may precede its shift by at most one day.
                val last = cutoff ?: events.keys.firstOrNull()
                if (last != null && date.minusDays(1).atStartOfDay(zone).toInstant() > last) break@outer
                val day = engine.day(adjusted, date)
                if (day.shift != 7 && day.shift != 19) continue
                val start = day.start ?: continue
                val end = day.end ?: continue
                val weekend = date.dayOfWeek in setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
                val school = schools.any { date.toString() >= it.getString("start") && date.toString() <= it.getString("end") }
                val matching = settings.filter { entry ->
                    entry.getInt("shift") == start.hour && when (entry.getString("scope")) {
                        "date" -> entry.optString("date") == date.toString()
                        "weekdayRegular" -> !weekend && !school
                        "weekendRegular" -> weekend && !school
                        "weekdaySchool" -> !weekend && school
                        "weekendSchool" -> weekend && school
                        "school" -> school
                        "weekend" -> weekend
                        else -> true
                    }
                }
                val highest = matching.maxOfOrNull { rank(it.getString("scope")) } ?: continue
                for (entry in matching.filter { rank(it.getString("scope")) == highest && it.optBoolean("enabled", true) }) {
                    val anchor = if (entry.getString("anchor") == "end") end else start
                    val instant = anchor.plusMinutes(entry.getLong("offset")).atZone(zone).toInstant()
                    consider(instant, entry.getString("label") + " · " + date)
                }
            }
        }
        for (period in data.rows("periods")) {
            if (!period.optBoolean("reminder") || period.optString("deadline").isBlank()) continue
            val due = LocalDate.parse(period.getString("deadline")).atTime(9, 0).atZone(zone).toInstant()
            consider(due, "Prazo de utilização das férias · " + period.optString("start"))
        }
        return events
    }

    private fun rank(scope: String): Int = when (scope) {
        "date" -> 4
        "weekdayRegular", "weekendRegular", "weekdaySchool", "weekendSchool" -> 3
        "school" -> 2
        "weekend" -> 1
        else -> 0
    }

    internal fun handle(context: Context, intent: Intent) {
        synchronized(lock) {
            val data = Store(context).data
            val prefs = context.getSharedPreferences(NEXT, Context.MODE_PRIVATE)
            val queue = JSONObject(prefs.getString(QUEUE, "{}") ?: "{}")
            val normal = intent.action == FIRE || intent.action == REFRESH
            if (intent.action == FIRE && !queue.has(intent.getLongExtra(WHEN, 0L).toString())) return
            val now = System.currentTimeMillis()
            val due = if (normal) queue.keys().asSequence().map { it.toLong() }.filter { it <= now }.sorted().toList() else emptyList()
            val allowed = Build.VERSION.SDK_INT < 33 ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (due.isNotEmpty() && allowed) {
                val lines = due.flatMap { time ->
                    val entries = queue.getJSONArray(time.toString())
                    (0 until entries.length()).map { entries.getString(it) }
                }.distinct()
                if (lines.isNotEmpty()) runCatching { notify(context, lines, due.first()) }
                    .onFailure { Log.w("ControleTurno", "Notificação indisponível.", it) }
            }
            refreshSafely(context, data, force = !normal)
        }
    }

    internal fun receive(receiver: BroadcastReceiver, context: Context, intent: Intent) {
        val result = receiver.goAsync()
        receiverWorker.execute {
            try {
                handle(context.applicationContext, intent)
            } catch (e: Exception) {
                Log.e("ControleTurno", "Falha ao processar o lembrete do Android.", e)
            } finally { result.finish() }
        }
    }

    private fun notify(context: Context, lines: List<String>, time: Long) {
        val manager = requireNotNull(context.getSystemService(NotificationManager::class.java))
        val channel = NotificationChannel(CHANNEL, "Alarmes e lembretes", NotificationManager.IMPORTANCE_HIGH)
        val audio = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        channel.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), audio)
        channel.enableVibration(true)
        manager.createNotificationChannel(channel)
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle("Controle de Turno")
            .setContentText(lines.first()).setWhen(time).setShowWhen(true)
            .setStyle(Notification.BigTextStyle().bigText(lines.joinToString("\n")))
            .setCategory(Notification.CATEGORY_ALARM).setAutoCancel(true)
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            notification.setContentIntent(PendingIntent.getActivity(context, 3, it, FLAGS))
        }
        manager.notify("jornada", (time / 60_000L).toInt(), notification.build())
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ShiftAlarms.receive(this, context, intent)
    }
}

class AlarmRescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ShiftAlarms.receive(this, context, intent)
    }
}
