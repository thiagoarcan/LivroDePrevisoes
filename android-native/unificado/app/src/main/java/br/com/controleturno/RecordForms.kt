package br.com.controleturno

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

internal val shifts = listOf("7" to "Diurno · 07h às 19h","19" to "Noturno · 19h às 07h")
private val groupChoices = (1..5).map {it.toString() to "G$it"}
private val codeChoices get() = listOf("" to "Sem código manual") + C04.codes.map {it.key to "${it.key} · ${it.value}"}

@Composable
internal fun FormError(s: String?) {
    if(!s.isNullOrBlank()) Text(s,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun CheckLine(label: String,selected: Boolean,change: (Boolean)->Unit) {
    Row(verticalAlignment=Alignment.CenterVertically) { Checkbox(selected,change);Text(label) }
}

@Composable
internal fun ProfileSettings(data: JSONObject,open: (String,Int)->Unit) {
    val profile = data.obj("profile")
    Column(verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Panel {
            SectionTitle("Perfil e identificação")
            ItemLine(profile.optString("name").ifBlank {if(profile.has("group")) "Meu perfil" else "Cadastrar perfil"},
                listOf(profile.optString("key"),profile.optString("registration"),profile.optString("console")).filter {it.isNotBlank()}.joinToString(" · ")) { open("profile",-1) }
        }
        Panel {
            SectionTitle("Mudanças de grupo","Adicionar") { open("group",-1) }
            if(profile.has("group")) Hint("Grupo vigente hoje: G${workGroup(data,LocalDate.now())}")
            if(profile.has("group")) Hint("Grupo dos alarmes hoje: G${ShiftAlarms.group(data,LocalDate.now())}")
            data.arr("groups").rows().withIndex().sortedByDescending {it.value.optString("date")}.forEach { (i,g) ->
                ItemLine("G${g.optInt("group")}","A partir de ${displayDate(g.optString("date"))}") { open("group",i) }
            }
        }
        Panel {
            ItemLine("Profissionais por grupo","Associar um profissional a cada grupo de turno.") {open("professionals",-1)}
            ItemLine("Ajustar escala","Alterar o turno de uma data.") {open("exception",-1)}
            data.obj("overrides").keys().asSequence().sortedDescending().forEachIndexed {i,k ->
                ItemLine("Alterar ajuste de ${displayDate(k)}","") {open("exception",i)}
            }
            ItemLine("Adicionar período aquisitivo","Cadastrar direito a férias.") {open("period",-1)}
        }
        Panel { ItemLine("Cores da escala","Personalizar dia, noite, folga e férias.") {open("colors",-1)} }
        Panel {
            SectionTitle("Tolerância por marcação","Adicionar") { open("tolerance",-1) }
            Hint("O valor inicial é zero. Ao ultrapassar a tolerância, considera-se a diferença integral.")
            data.arr("tolerances").rows().withIndex().sortedByDescending {it.value.optString("date")}.forEach { (i,t) ->
                ItemLine("${t.optInt("minutes")} minutos","A partir de ${displayDate(t.optString("date"))}") { open("tolerance",i) }
            }
        }
        Panel { ItemLine("Histórico de alterações","Consultar data, valores e observações.") {open("history",-1)} }
    }
}

@Composable
internal fun SettingsForm(kind: String,index: Int,data: JSONObject,save: Save,close: ()->Unit,initial: LocalDate=LocalDate.now()) {
    val p=data.obj("profile")
    val key=if(kind=="group") "groups" else "tolerances"
    val old=data.optJSONArray(key)?.optJSONObject(index)
    var name by rememberSaveable {mutableStateOf(p.optString("name"))}
    var userKey by rememberSaveable {mutableStateOf(p.optString("key"))}
    var registration by rememberSaveable {mutableStateOf(p.optString("registration"))}
    var console by rememberSaveable {mutableStateOf(p.optString("console"))}
    var reviewer by rememberSaveable {mutableStateOf(p.optString("reviewer"))}
    var group by rememberSaveable {mutableStateOf(old?.optString("group") ?: if(kind=="group") workGroup(data,initial).toString() else p.optString("group"))}
    var date by rememberSaveable {mutableStateOf(old?.optString("date") ?: initial.toString())}
    var tolerance by rememberSaveable {mutableStateOf((old?.optInt("minutes") ?: 0).toString())}
    var recalc by rememberSaveable {mutableStateOf(false)}
    var alarmChoice by rememberSaveable {mutableStateOf(old?.optBoolean("syncAlarms",true)?.toString().orEmpty())}
    var error by rememberSaveable {mutableStateOf<String?>(null)}
    val retro = date<LocalDate.now().toString() || old?.optString("date")?.let {it<LocalDate.now().toString()}==true
    FormDialog(when(kind) {"profile"->"Meu perfil";"group"->"Mudança de grupo";else->"Tolerância"},close,{
        error=runCatching {
            if(kind=="profile" || kind=="group") require(group.toIntOrNull()?.let {it in 1..5}==true) {"Selecione o grupo."}
            if(kind=="group") require(alarmChoice.isNotEmpty()) {"Escolha se os alarmes devem acompanhar a mudança de grupo."}
            if(kind=="tolerance") {
                require(tolerance.toIntOrNull()?.let { it>=0 }==true) {"Informe a tolerância em minutos."}
                require(!retro || recalc) {"Confirme o recálculo a partir da vigência."}
            }
            if(kind!="profile") require(data.arr(key).rows().withIndex().none {it.index!=index && it.value.optString("date")==date}) {"Já existe uma alteração nessa data."}
            save(when(kind) {"profile"->"Cadastro do operador";"group"->"Mudança de grupo";else->"Alteração da tolerância"}) { root ->
                if(kind=="profile") {
                    root.obj("profile").apply { put("name",name.trim());put("key",userKey.trim());put("registration",registration.trim())
                        put("console",console.trim());put("reviewer",reviewer.trim());put("group",group.toInt()) }
                } else {
                    val row=if(kind=="group") json("date" to date,"group" to group.toInt(),"syncAlarms" to (alarmChoice=="true")) else json("date" to date,"minutes" to tolerance.toInt())
                    root.arr(key).apply {if(index>=0) put(index,row) else put(row)}
                }
            }
        }.fold({it},{it.localizedMessage})
        if(error==null) close()
    },errorMessage=error) {
        if(kind=="profile") {
            if(!p.has("group")) Choice("Grupo inicial",group,groupChoices){group=it}
            else Hint("Grupo inicial G$group. Cadastre mudanças de grupo com data de vigência.")
            Field("Nome do operador",name,{name=it});Field("Chave",userKey,{userKey=it})
            Field("Matrícula",registration,{registration=it});Choice("Console",console,(1..16).map {"C$it" to "C$it"}) {console=it}

        } else {
            DateField("Vigência",date,{date=it})
            if(kind=="group") {
                Choice("Novo grupo",group,groupChoices) {group=it}
                Choice("Aplicar a mudança aos alarmes?",alarmChoice,listOf("true" to "Atualizar para o novo grupo","false" to "Manter o grupo anterior dos alarmes")) {alarmChoice=it}
            }
            else {
                Field("Tolerância em minutos",tolerance,{tolerance=it},true)
                if(retro) CheckLine("Recalcular as jornadas afetadas pela vigência",recalc) {recalc=it}
            }
        }
    }
}

@Composable
internal fun ProfessionalsForm(data: JSONObject,save: Save,close: ()->Unit) {
    val names=remember { (1..5).map { data.obj("professionals").optString(it.toString()) }.toMutableStateList() }
    var error by remember { mutableStateOf<String?>(null) }
    FormDialog("Profissionais por grupo",close,{
        error=save("Profissionais por grupo") { root -> names.forEachIndexed {i,name->root.obj("professionals").put((i+1).toString(),name.trim())} }
        if(error==null) close()
    },errorMessage=error) { names.forEachIndexed { i,name -> Field("Profissional do G${i+1}",name,{names[i]=it}) } }
}

private fun removeSwapDate(root:JSONObject,date:String,engine:Engine) {
    val swaps=root.arr("swaps")
    for(i in swaps.length()-1 downTo 0) {
        val row=swaps.getJSONObject(i)
        if(row.optString("worked")!=date && row.optString("ceded")!=date) continue
        val partner=engine.partner(row)
        for(field in listOf("worked","ceded")) if(row.optString(field)==date) row.remove(field)
        if(row.optString("worked").isBlank() && row.optString("ceded").isBlank()) swaps.remove(i)
        else if(partner>0) row.put("partnerGroup",partner)
    }
}

@Composable
internal fun RecordForm(kind: String,initial: LocalDate,data: JSONObject,engine: Engine,clock: LocalDateTime,save: Save,close: ()->Unit) {
    val now = remember {clock.withSecond(0).withNano(0)}
    var date by rememberSaveable {mutableStateOf(initial.toString())}
    val d=engine.day(data,LocalDate.parse(date),now)
    val record=data.obj("records").optJSONObject(date) ?: JSONObject()
    val quick=kind!="record"
    val needsShift=d.shift==0 || record.has("shift")
    key(date) {
        val swap=data.listObjects("swaps").firstOrNull {it.optString("worked")==date || it.optString("ceded")==date}
        val defaults= !quick && d.planned>0 && !record.has("visits") && !record.has("entry") && !record.has("exit")
        var entry by rememberSaveable {mutableStateOf(if(kind=="entry") now.toString() else record.optString("entry",if(defaults) d.start?.toString().orEmpty() else ""))}
        var exit by rememberSaveable {mutableStateOf(if(kind=="exit") now.toString() else record.optString("exit",if(defaults) d.end?.toString().orEmpty() else ""))}
        var side by rememberSaveable {mutableStateOf(when {swap==null->"";swap.optString("worked")==date->"+";else->"-"})}
        var person by rememberSaveable {mutableStateOf(swap?.let(engine::partner)?.toString().orEmpty())}
        var swapShift by rememberSaveable {mutableStateOf(swap?.optString("shift") ?: record.optString("shift","7"))}
        var until by rememberSaveable {mutableStateOf(date)}
        var shift by rememberSaveable {mutableStateOf(record.optString("shift"))}
        var code by rememberSaveable {mutableStateOf(if(swap!=null) "PT" else record.optString("code"))}
        val ref=if(code=="PT" && side=="+") swapShift.toInt() else shift.toIntOrNull() ?: d.shift.takeIf {it in listOf(7,8,19)} ?: 7
        val start=LocalDate.parse(date).atTime(ref,0)
        val exitDefault=if(ref==8) start else start.plusHours(12)
        var customDates by rememberSaveable {mutableStateOf(false)}
        var reason by rememberSaveable {mutableStateOf(record.optString("reason"))}
        var note by rememberSaveable {mutableStateOf(record.optString("note"))}
        var absent by rememberSaveable {mutableStateOf(record.optBoolean("absent"))}
        var correction by rememberSaveable {mutableStateOf("")}
        var confirmRemoval by rememberSaveable {mutableStateOf(false)}
        var error by rememberSaveable {mutableStateOf<String?>(null)}
        FormDialog(when(kind) {"entry"->"Registrar entrada";"exit"->"Registrar saída";else->"Editar Ponto"},close,{
            error=runCatching {
                require(!absent || until>=date) {"Revise a data final da ausência."}
                require(!absent || code!="PT") {"Selecione ausência ou permuta."}
                val pt=code=="PT"
                val ceded=pt && side=="-"
                require(!pt || side in listOf("+","-")) {"Escolha quem trabalhou."}
                val partner=if(side=="+") engine.partner(json("worked" to date,"shift" to swapShift)) else person.toIntOrNull() ?: 0
                require(!pt || partner in 1..5) {"Selecione quem trabalhou por você nas opções de profissionais."}
                require(absent || pt || d.code=="FE" || !needsShift || shift.isNotBlank() || entry.isBlank() && exit.isBlank()) {"Selecione o turno do trabalho na folga."}
                require(absent || ceded || entry.isBlank() || exit.isBlank() || entry.stampOrNull()!! < exit.stampOrNull()!!) {"A saída deve ocorrer depois da entrada."}
                save(correction.ifBlank {"Edição do ponto"}) {root->
                    if(!quick) removeSwapDate(root,date,engine)
                    if(pt && !quick) root.arr("swaps").put(json("worked" to (if(ceded) "" else date),"ceded" to (if(ceded) date else ""),
                        "shift" to (if(ceded) d.shift.takeIf {it==7 || it==19} ?: swapShift.toInt() else swapShift.toInt()),
                        "partnerGroup" to partner,"colleague" to data.obj("professionals").optString(partner.toString(),swap?.optString("colleague").orEmpty())))
                    var current=LocalDate.parse(date)
                    val last=if(absent) LocalDate.parse(until) else current
                    while(current<=last) {
                        val row=root.obj("records").obj(current.toString())
                        row.syncGpsPunches()
                        row.put("absent",absent)
                        if(!absent && !ceded) {
                            for((k,v) in listOf("entry" to entry,"exit" to exit,"shift" to shift)) {
                                if(k=="shift") {
                                    if(v.isBlank()) row.remove(k) else row.put(k,v)
                                } else if(v != record.optString(k)) row.manualPunch(k,v)
                            }
                        }
                        if(!quick) {
                            if(current!=LocalDate.parse(date) || code!=record.optString("code") || code in listOf("HC","CP","PT")) row.remove("bank")
                            row.put("code",code).put("reason",reason).put("note",note)
                        }
                        current=current.plusDays(1)
                    }
                }
            }.fold({it},{it.localizedMessage})
            if(error==null) close()
        },errorMessage=error) {
            if(!quick) CheckLine("Ausência por período",absent) {absent=it}
            DateField("Data",date,{date=it})
            if(absent) DateField("Data final",until,{until=it})
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                if(kind!="exit" || ref==8) Column(Modifier.weight(1f)) {
                    if(record.optString("entrySource")=="gps" && entry.isNotBlank() && entry==record.optString("entry")) Text("Entrada GPS",color=blueAccent)
                    StampField("Entrada",entry,start,customDates,!absent && !(code=="PT" && side=="-")){entry=it}}
                if(kind!="entry" || ref==8) Column(Modifier.weight(1f)) {
                    if(record.optString("exitSource")=="gps" && exit.isNotBlank() && exit==record.optString("exit")) Text("Saída GPS",color=violetAccent)
                    StampField("Saída",exit,exitDefault,customDates,!absent && !(code=="PT" && side=="-")){exit=it}}
            }

            Hint("G${d.group} · ${d.label} · ${d.status}")
            if(!absent && ref==19) Hint("Saída prevista em ${exitDefault.toLocalDate().format(dateFmt)}.")
            if(record.has("visits")) Hint("GPS: ${visitText(record)}. Marcações manuais têm prioridade.")
            if(needsShift && code!="PT" && !absent && d.code!="FE") Choice("Turno do trabalho na folga",shift,shifts+("8" to "Administrativo")){next ->
                if(!customDates && exit.isNotBlank() && next!=shift) {
                    val targetDate=LocalDate.parse(date).plusDays(if(next=="19") 1 else 0)
                    exit=targetDate.atTime(exit.stampOrNull()!!.toLocalTime()).toString()
                }
                shift=next
            }
            if(!absent && !(code=="PT" && side=="-")) TextButton(onClick={customDates=!customDates}) {Text(if(customDates) "Ocultar datas das marcações" else "Ajustar datas das marcações")}
            if(quick && record.optString(kind).isNotBlank()) Hint("Marcação anterior: ${record.optString(kind).stampOrNull()?.format(DateTimeFormatter.ofPattern("dd/MM HH:mm"))}")
            if(!quick) {
                Choice("Ocorrência C04",code,codeChoices){code=it}
                if(code=="PT") {
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected=side=="+",onClick={side="+"},label={Text("+ Trabalhei")})
                        FilterChip(selected=side=="-",onClick={side="-"},label={Text("− Me cobriram")})
                    }
                    if(side=="+") {
                        Choice("Turno que trabalhei",swapShift,shifts){swapShift=it}
                        val g=engine.partner(json("worked" to date,"shift" to swapShift))
                        Hint("Plantão do G$g · ${data.obj("professionals").optString(g.toString())}")
                    }
                    if(side=="-") {
                        val people=(1..5).mapNotNull {g->
                            val name=data.obj("professionals").optString(g.toString())
                            if(name.isBlank()) null else g.toString() to "$name (G$g)"
                        }
                        Choice("Quem trabalhou por mim",person,people){person=it}
                        if(people.isEmpty()) Hint("Cadastre os profissionais por grupo em Configurações.")
                    }
                }
                if(entry.isBlank() xor exit.isBlank()) Hint("Em caso de marcação ausente, selecione EM ou FM conforme a causa.")
                Field("Motivo",reason,{reason=it});Field("Observação do relatório",note,{note=it})
                if(record.length()>0) TextButton(onClick={confirmRemoval=true}) {Text("Remover lançamento")}
            }
            if(record.length()>0) Field("Observação para o histórico",correction,{correction=it})
        }
        if(confirmRemoval) AlertDialog(onDismissRequest={confirmRemoval=false},properties=androidx.compose.ui.window.DialogProperties(dismissOnClickOutside=false),title={Text("Remover lançamento?")},
            text={Text("A jornada de ${displayDate(date)} voltará a seguir a programação. A alteração ficará no histórico.")},
            confirmButton={TextButton(onClick={error=save(correction.ifBlank{"Remoção de lançamento"}) {it.obj("records").remove(date);removeSwapDate(it,date,engine)}
                confirmRemoval=false;if(error==null) close()}) {Text("Remover")}},dismissButton={TextButton(onClick={confirmRemoval=false}) {Text("Cancelar")}})
    }
}

@Composable
internal fun AbsenceForm(initial: LocalDate,data: JSONObject,save: Save,close: ()->Unit) {
    var start by rememberSaveable {mutableStateOf(initial.toString())}
    var end by rememberSaveable {mutableStateOf(start)}
    var code by rememberSaveable {mutableStateOf("")}
    var reason by rememberSaveable {mutableStateOf("")}
    var type by rememberSaveable {mutableStateOf("")}
    var error by rememberSaveable {mutableStateOf<String?>(null)}
    var confirmed by rememberSaveable {mutableStateOf(false)}
    FormDialog("Registrar ausência",close,{
        error=runCatching {
            require(end>=start) {"A data final deve ser igual ou posterior à inicial."}
            require(code.isNotBlank() && type.isNotBlank() && reason.isNotBlank()) {"Informe tipo, código e motivo da ausência."}
            val from=LocalDate.parse(start);val to=LocalDate.parse(end)
            val records=data.obj("records")
            val existing=records.keys().asSequence().any {it in start..end}
            if(existing && !confirmed) {confirmed=true;throw IllegalArgumentException("Há registros neste período. Revise as datas e salve novamente para manter as marcações e registrar a ausência.")}
            save("Ausência de ${displayDate(start)} até ${displayDate(end)}") { root ->
                val target=root.obj("records")
                var d=from
                while(!d.isAfter(to)) {
                    target.obj(d.toString()).apply {put("absent",true);put("absenceType",type);put("code",code);put("reason",reason)}
                    d=d.plusDays(1)
                }
            }
        }.fold({it},{it.localizedMessage});if(error==null) close()
    },errorMessage=error) {
        DateField("Início",start,{start=it;if(end<it) end=it;confirmed=false})
        DateField("Término",end,{end=it;confirmed=false})
        Field("Tipo de ausência",type,{type=it})
        Choice("Código C04",code,codeChoices.filter {it.first.isNotEmpty() && it.first!="FE"}) {code=it}
        Field("Motivo",reason,{reason=it})
    }
}

@Composable
internal fun History(data: JSONObject,close: ()->Unit) {
    val entries=remember(data) { historyEvents(data.arr("history").rows().asReversed()) }
    val fmt=remember {DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm:ss",pt).withZone(ZoneId.systemDefault())}
    val names=remember {mapOf("records" to "Frequência","entry" to "Entrada","exit" to "Saída","bank" to "Banco",
        "profile" to "Perfil","vacations" to "Férias","periods" to "Períodos aquisitivos","groups" to "Grupos",
        "tolerances" to "Tolerâncias","uses" to "Utilizações","swaps" to "Permutas","overrides" to "Ajustes",
        "note" to "Observação","reason" to "Motivo","code" to "Código","alarms" to "Alarmes","schoolHolidays" to "Férias escolares")}
    var limit by rememberSaveable {mutableIntStateOf(30)}
    FormDialog("Histórico de alterações",close) {
        if(entries.isEmpty()) Hint("As alterações aparecerão aqui.")
        entries.take(limit).forEach { event ->
            val e=event.first()
            Text(e.optString("note").ifBlank {"Alteração"},fontWeight=FontWeight.Bold)
            val stamp=e.optString("timestamp")
            val time=runCatching {fmt.format(Instant.parse(stamp))}.getOrDefault(stamp)
            Hint(time)
            event.forEach { change ->
            val field=change.optString("path").split("/").joinToString(" › ") { names[it] ?: displayDate(it) }
            Hint(field)
            Text("Anterior: ${if(change.isNull("before")) "—" else change.optString("before")}",style=MaterialTheme.typography.bodySmall)
            Text("Novo: ${if(change.isNull("after")) "—" else change.optString("after")}",style=MaterialTheme.typography.bodySmall)
            }
            HorizontalDivider()
        }
        if(entries.size>limit) TextButton(onClick={limit+=30}) {Text("Carregar mais")}
    }
}
