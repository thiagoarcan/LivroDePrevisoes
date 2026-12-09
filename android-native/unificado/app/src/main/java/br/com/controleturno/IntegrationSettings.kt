package br.com.controleturno

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

private val alarmScopes = listOf("weekdayRegular" to "Dias de semana", "weekendRegular" to "Finais de semana",
    "weekdaySchool" to "Dias de semana nas férias escolares", "weekendSchool" to "Finais de semana nas férias escolares",
    "default" to "Padrão do turno", "weekend" to "Fim de semana",
    "school" to "Férias escolares", "date" to "Jornada específica")

@Composable
fun IntegrationSettings(store: Store, @Suppress("UNUSED_PARAMETER") engine: Engine, onChanged: () -> Unit) {
    var edition by remember { mutableIntStateOf(0) }
    var dialog by rememberSaveable { mutableStateOf("") }
    var editId by rememberSaveable { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    val school = remember(edition, dialog) { store.data.rows(SCHOOL) }
    val alarms = remember(edition, dialog) { store.data.rows(ALARMS) }
    val changed = { edition++; onChanged() }
    fun edit(type: String, id: String = "") { editId = id; dialog = type }
    fun commit(key: String, value: JSONObject?): String? {
        return try {
            val values = JSONArray()
            store.data.rows(key).filter { it.optString("id") != editId }.forEach { values.put(it) }
            if (value != null) values.put(value)
            store.data.put(key, values)
            store.save(if (key == SCHOOL) "Férias escolares" else "Configuração de alarme")
            dialog = ""
            changed()
            null
        } catch (e: Exception) { e.localizedMessage ?: "Não foi possível salvar." }
    }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Panel {
            SectionTitle("Alarmes", "Adicionar") { edit("alarm") }
            val context = LocalContext.current
            Hint("Toque em um horário para configurar o alarme daquele turno.")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Dia", Modifier.weight(1.2f))
                Text("Normal", Modifier.weight(2f), textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                Text("Férias escolares", Modifier.weight(2f), textAlign=androidx.compose.ui.text.style.TextAlign.Center)
            }
            Row {
                Text("", Modifier.weight(1.2f))
                listOf("07h","19h","07h","19h").forEach { Text(it, Modifier.weight(1f), textAlign=androidx.compose.ui.text.style.TextAlign.Center) }
            }
            listOf("Dia de semana","Final de semana").forEachIndexed { row, label ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1.2f), style = MaterialTheme.typography.bodySmall)
                    listOf("weekdayRegular","weekdaySchool").map { if (row == 0) it else it.replace("weekday","weekend") }.forEach { scope ->
                        listOf(7,19).forEach { shift ->
                            val id = "grade-$scope-$shift"
                            val saved = alarms.firstOrNull { it.optString("id") == id } ?: alarms.firstOrNull {
                                it.optString("scope") == scope && it.optInt("shift") == shift && it.optString("anchor") == "start" && it.optInt("offset") + shift*60 in 0..1439
                            }
                            val value = Math.floorMod(shift*60 + (saved?.optInt("offset") ?: -60),1440)
                            Text(if (saved == null) "–" else "%02d:%02d".format(value/60,value%60),
                                Modifier.weight(1f).heightIn(min=48.dp).clickable {
                                    android.app.TimePickerDialog(context, { _, h, m ->
                                        editId = saved?.getString("id") ?: id
                                        val alarm = JSONObject().put("id",editId).put("scope",scope).put("shift",shift)
                                            .put("label",saved?.optString("label") ?: "Alarme das ${shift}h").put("anchor","start")
                                            .put("offset",h*60+m-shift*60).put("enabled",true)
                                        message = commit(ALARMS,alarm).orEmpty()
                                    },value/60,value%60,true).apply { setCanceledOnTouchOutside(false) }.show()
                                }, textAlign=androidx.compose.ui.text.style.TextAlign.Center, style=MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            for (rule in alarms) {
                val scope = alarmScopes.first { it.first == rule.optString("scope") }.second
                val detail = listOf(scope, if (rule.optInt("shift") == 7) "Diurno" else "Noturno",
                    describeOffset(rule), if (rule.optString("scope") == "date") displayDate(rule.optString("date")) else "",
                    if (rule.optBoolean("enabled", true)) "" else "Desativado").filter { it.isNotBlank() }
                ItemLine(rule.optString("label"), detail.joinToString(" · ")) { edit("alarm", rule.getString("id")) }
            }
            if (alarms.isEmpty()) Hint("Adicione alarmes para acordar ou lembrar de registrar a entrada e a saída.")
            ItemLine("Consultar alarmes programados", "O Android recebe os horários dos próximos 35 dias. A programação é renovada automaticamente.") { edit("schedule") }
            OutlinedButton(onClick = {
                val zone = java.time.ZoneId.systemDefault()
                val now = java.time.ZonedDateTime.now(zone)
                val schedule = JSONObject().apply {
                    store.data.keys().forEach { key -> if (key != "periods") put(key, store.data.get(key)) }
                }
                val next = ShiftAlarms.upcoming(engine, schedule, now.toInstant(), zone)
                val target = next.first?.atZone(zone)
                if (target == null) {
                    message = "Configure um horário para a próxima jornada."
                } else {
                    val time = target.toLocalTime().withSecond(0).withNano(0)
                    val today = now.toLocalDate().atTime(time).atZone(zone)
                    val occurrence = if (today.isAfter(now)) today else today.plusDays(1)
                    if (occurrence.toInstant() != target.toInstant()) {
                        message = "O próximo alarme é em " + target.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM HH:mm")) +
                            ". Abra esta opção quando essa for a próxima ocorrência desse horário."
                    } else {
                        val intent = Intent(android.provider.AlarmClock.ACTION_SET_ALARM)
                            .putExtra(android.provider.AlarmClock.EXTRA_HOUR, time.hour)
                            .putExtra(android.provider.AlarmClock.EXTRA_MINUTES, time.minute)
                            .putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, next.second.joinToString(" / "))
                            .putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, false)
                        try {
                            context.startActivity(intent)
                            message = "Confira o despertador no Relógio. Alterações na escala exigem ajuste nele."
                        } catch (e: android.content.ActivityNotFoundException) {
                            message = "Nenhum app Relógio disponível para criar o despertador."
                        } catch (e: SecurityException) {
                            message = "O aparelho bloqueou a abertura do Relógio."
                        }
                    }
                }
            }) { Text("Criar próximo despertador no Relógio") }
            Hint("O Relógio permite copiar a próxima ocorrência de um horário. Os alarmes de toda a escala são administrados pelo Controle de Turno. Se copiar um despertador, ajuste essa cópia no Relógio quando a escala mudar.")
            if (message.isNotBlank()) Text(message)
            AlarmPermissions(store) { message = it }
        }
        Panel {
            SectionTitle("Férias escolares", "Adicionar") { edit("school") }
            if (school.isEmpty()) Hint("Cadastre os períodos que usam a configuração de férias escolares.")
            for (row in school.sortedBy { it.optString("start") }) {
                ItemLine(displayDate(row.getString("start")) + " a " + displayDate(row.getString("end")), "") {
                    edit("school", row.getString("id"))
                }
            }
        }
        BackupPanel(store, changed)
        if (message.isNotBlank()) Text(message)
    }
    when (dialog) {
        "schedule" -> {
            val context = LocalContext.current
            val events = ShiftAlarms.scheduled(context)
            FormDialog("Alarmes programados", { dialog = "" }) {
                Hint("Grupo de alarmes em vigor: G" + ShiftAlarms.group(store.data, LocalDate.now()))
                if (events.isEmpty()) Text("Nenhum horário programado.") else events.forEach { (time, lines) ->
                    ItemLine(time.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy · HH:mm")), lines.joinToString("\n"))
                }
            }
        }
        "alarm" -> AlarmForm(alarms.firstOrNull { it.optString("id") == editId }, { dialog = "" }) { commit(ALARMS, it) }
        "school" -> SchoolForm(school.firstOrNull { it.optString("id") == editId }, { dialog = "" }) { commit(SCHOOL, it) }
    }
}

private fun describeOffset(rule: JSONObject): String {
    val minutes = rule.getInt("offset")
    val anchor = if (rule.getString("anchor") == "end") "saída" else "entrada"
    return when {
        minutes < 0 -> "${-minutes} min antes da $anchor"
        minutes > 0 -> "$minutes min após a $anchor"
        else -> "Na $anchor"
    }
}

@Composable
private fun AlarmPermissions(store: Store, report: (String) -> Unit) {
    val context = LocalContext.current
    val notifications = requireNotNull(context.getSystemService(NotificationManager::class.java))
    var exact by remember { mutableStateOf(ShiftAlarms.canScheduleExact(context)) }
    var allowed by remember { mutableStateOf(notifications.areNotificationsEnabled()) }
    val systemSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        exact = ShiftAlarms.canScheduleExact(context)
        allowed = notifications.areNotificationsEnabled()
        ShiftAlarms.refreshSafely(context, store.data)
    }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = notifications.areNotificationsEnabled()
        if (!allowed) report("As notificações estão desativadas nas configurações do Android.")
    }
    if (!exact && Build.VERSION.SDK_INT >= 31) {
        Hint("O Android poderá atrasar os avisos enquanto a permissão de alarmes exatos estiver desativada.")
        OutlinedButton(onClick = {
            runCatching { systemSettings.launch(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                Uri.parse("package:" + context.packageName))) }.onFailure { report("Abra Alarmes e lembretes nas configurações do Android.") }
        }) { Text("Permitir alarmes exatos") }
    }
    if (!allowed) {
        OutlinedButton(onClick = {
            if (Build.VERSION.SDK_INT >= 33) askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else systemSettings.launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }) { Text("Permitir notificações") }
    }
    TextButton(onClick = {
        systemSettings.launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    }) { Text("Som e notificações no Android") }
}

@Composable
private fun AlarmForm(rule: JSONObject?, close: () -> Unit, save: (JSONObject?) -> String?) {
    val id = remember { rule?.getString("id") ?: UUID.randomUUID().toString() }
    var label by remember { mutableStateOf(rule?.optString("label") ?: "") }
    var scope by remember { mutableStateOf(rule?.optString("scope") ?: "weekdayRegular") }
    var date by remember { mutableStateOf(rule?.optString("date")?.ifBlank { null } ?: LocalDate.now().toString()) }
    var shift by remember { mutableStateOf(rule?.optString("shift") ?: "7") }
    var anchor by remember { mutableStateOf(rule?.optString("anchor") ?: "start") }
    val offset = rule?.getInt("offset") ?: -60
    var direction by remember { mutableStateOf(if (offset < 0) "before" else "after") }
    var minutes by remember { mutableStateOf(kotlin.math.abs(offset).toString()) }
    var enabled by remember { mutableStateOf(rule?.optBoolean("enabled", true) ?: true) }
    var error by remember { mutableStateOf("") }
    FormDialog(if (rule == null) "Adicionar alarme" else "Editar alarme", close, {
        val n = minutes.toIntOrNull()
        if (n == null || n !in 0..1440) error = "Informe um valor entre 0 e 1.440 minutos."
        else error = save(json("id" to id, "label" to label.trim(), "scope" to scope, "date" to date,
            "shift" to shift.toInt(), "anchor" to anchor, "enabled" to enabled,
            "offset" to n * if (direction == "before") -1 else 1)).orEmpty()
    }) {
        Field("Nome do alarme", label, { label = it })
        Choice("Aplicar em", scope, alarmScopes) { scope = it }
        if (scope == "date") DateField("Data de início da jornada", date, { date = it })
        Choice("Turno", shift, listOf("7" to "Diurno · 07h", "19" to "Noturno · 19h")) { shift = it }
        Choice("Horário de referência", anchor, listOf("start" to "Entrada", "end" to "Saída")) { anchor = it }
        Choice("Momento", direction, listOf("before" to "Antes do horário", "after" to "Após o horário")) { direction = it }
        Field("Minutos (0 para tocar no horário)", minutes, { minutes = it }, numeric = true)
        Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(enabled, { enabled = it }); Text("Ativado") }
        if (rule != null) TextButton(onClick = { error = save(null).orEmpty() }) { Text("Excluir alarme") }
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun SchoolForm(row: JSONObject?, close: () -> Unit, save: (JSONObject?) -> String?) {
    var start by remember { mutableStateOf(row?.optString("start") ?: LocalDate.now().toString()) }
    var end by remember { mutableStateOf(row?.optString("end") ?: start) }
    var error by remember { mutableStateOf("") }
    FormDialog("Período de férias escolares", close, {
        error = save(json("id" to (row?.getString("id") ?: UUID.randomUUID().toString()), "start" to start, "end" to end)).orEmpty()
    }) {
        DateField("Início", start, { start = it })
        DateField("Término", end, { end = it })
        if (row != null) TextButton(onClick = { error = save(null).orEmpty() }) { Text("Excluir período") }
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun BackupPanel(store: Store, changed: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var exportWithPassword by rememberSaveable { mutableStateOf(false) }
    var candidate by remember { mutableStateOf<JSONObject?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null && exportWithPassword && password.isEmpty()) {
            message = "O Android reiniciou a tela. Informe a senha novamente e selecione o destino para concluir a exportação."
        } else if (uri != null) {
            val snapshot = store.data.toString()
            val pass = password.toCharArray()
            password = ""
            busy = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { BackupFiles.write(context, uri, snapshot, pass) }
                    message = "Backup exportado."
                } catch (e: Exception) { message = e.localizedMessage ?: "Falha ao exportar o backup." }
                finally { busy = false }
            }
        }
    }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val pass = password.toCharArray()
            password = ""
            busy = true
            scope.launch {
                try {
                    candidate = withContext(Dispatchers.IO) { BackupFiles.read(context, uri, pass).also(store::checkIncoming) }
                    message = ""
                } catch (e: Exception) { message = e.localizedMessage ?: "Falha ao abrir o backup." }
                finally { busy = false }
            }
        }
    }
    Panel {
        SectionTitle("Backup e recuperação")
        Hint("Guarde uma cópia fora deste aparelho para recuperar os dados em caso de perda.")
        OutlinedTextField(password, { password = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Senha do arquivo (opcional)") }, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        Hint("Para abrir uma cópia protegida, informe a senha usada na exportação.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy, onClick = {
                exportWithPassword = password.isNotEmpty()
                export.launch("Controle-de-Turno-${LocalDate.now()}.json")
            }) { Text("Exportar") }
            OutlinedButton(enabled = !busy, onClick = { openBackup.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }) { Text("Abrir cópia") }
        }
        fun recover(previousRestore: Boolean) {
            val local = store.localRecovery(previousRestore)
            if (local == null) message = "Nenhuma cópia local disponível para esta opção."
            else candidate = local
        }
        ItemLine("Recuperar a versão anterior", "Cópia automática anterior à última alteração.") { recover(false) }
        ItemLine("Recuperar a base pré-restauro", "Cópia local guardada antes da última restauração.") { recover(true) }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (message.isNotBlank()) Text(message)
    }
    candidate?.let { incoming ->
        FormDialog("Restaurar esta cópia?", { candidate = null }, {
            try {
                store.replaceFromBackup(incoming)
                changed()
                message = "Dados restaurados. A versão anterior está disponível em recuperação."
            } catch (e: Exception) { message = e.localizedMessage ?: "Falha ao restaurar a cópia." }
            candidate = null
        }, "Restaurar") {
            Text(BackupFiles.summary(incoming))
            Text("A restauração substitui os dados atuais e guarda uma cópia local da base anterior.")
        }
    }
}
