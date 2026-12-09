package br.com.controleturno

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.time.*
import java.time.temporal.ChronoUnit
import java.util.UUID

private fun periodTitle(p: JSONObject) = "${displayDate(p.optString("start"))} – ${displayDate(p.optString("end"))}"
private fun overrideKeys(data: JSONObject) = data.obj("overrides").keys().asSequence().sortedDescending().toList()

@Composable
internal fun Records(data: JSONObject,engine: Engine,month: YearMonth,open: (String,Int)->Unit,
    edit: (LocalDate)->Unit,now: LocalDateTime) {
    var section by rememberSaveable {mutableStateOf("Frequência")}
    val newDate=if(YearMonth.from(now)==month) now.toLocalDate() else month.atDay(1)
    Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            listOf("Frequência","Permutas","Férias","Banco").forEach {
                FilterChip(selected=section==it,onClick={section=it},label={Text(it)})
            }
        }
        when(section) {
            "Frequência" -> {
                Panel {
                    SectionTitle("Frequência do mês","Lançar") {edit(newDate)}
                    val list=data.obj("records").keys().asSequence().filter {it.startsWith(month.toString())}.sortedDescending().toList()
                    if(list.isEmpty()) Hint("Sem lançamentos manuais neste mês. Consulte as jornadas presumidas na escala.")
                    list.forEach {s->
                        val day=engine.day(data,LocalDate.parse(s),now)
                        val record=data.obj("records").getJSONObject(s)
                        ItemLine("${displayDate(s)} · ${day.label}",
                            listOf(day.status,day.code,record.optString("absenceType"),day.reason).filter {it.isNotBlank()}.joinToString(" · ")) {edit(day.date)}
                    }
                }
                Panel { ItemLine("Histórico de correções","Consultar valores anteriores e alterações.") {open("history",-1)} }
            }
            "Permutas" -> Panel {
                SectionTitle("Permutas","Adicionar") {edit(newDate)}
                val swaps=data.arr("swaps").rows()
                if(swaps.isEmpty()) Hint("Registre quando você cobriu um colega (+1) ou quando ele cobriu você (−1). O saldo passa para o mês seguinte.")
                swaps.withIndex().sortedByDescending {it.value.optString("worked")}.forEach { (i,s)->
                    val ceded=s.optString("ceded")
                    ItemLine(if(s.optString("worked").isBlank()) "O colega cobriu meu plantão" else "Trabalhei pelo colega em ${displayDate(s.optString("worked"))}",
                        (if(ceded.isBlank()) "O colega ainda não cobriu meu plantão" else "O colega trabalhou por mim em ${displayDate(ceded)}") +
                            s.optString("colleague").takeIf {it.isNotBlank()}?.let {" · $it"}.orEmpty()) {edit(LocalDate.parse(s.optString("worked").ifBlank {ceded}))}
                }
            }
            "Férias" -> {
                val vacations=data.arr("vacations").rows()
                val periods=data.arr("periods").rows()
                val today=now.toLocalDate()
                Panel {
                    SectionTitle("Períodos aquisitivos")
                    if(periods.isEmpty()) Hint("Informe as datas e os dias de direito do período aquisitivo.")
                    periods.withIndex().sortedByDescending {it.value.optString("start")}.forEach { (i,p) ->
                        val parts=vacations.filter {it.optString("period")==p.optString("id")}
                        var used=0L;var scheduled=0L
                        parts.forEach {v->
                            val first=LocalDate.parse(v.getString("start"));val last=LocalDate.parse(v.getString("end"))
                            val total=ChronoUnit.DAYS.between(first,last)+1
                            val elapsed=(ChronoUnit.DAYS.between(first,today)+1).coerceIn(0,total)
                            used+=elapsed;scheduled+=total-elapsed
                        }
                        val sold=p.optInt("sold")
                        ItemLine(periodTitle(p),
                            "${p.optInt("days")} de direito · ${p.optInt("days")-sold-used-scheduled} disponíveis\n"+
                                "$used usufruídos · $scheduled programados · $sold vendidos") {open("period",i)}
                    }
                }
                Panel {
                    SectionTitle("Parcelas de férias",if(periods.isEmpty()) null else "Programar") {open("vacation",-1)}
                    if(vacations.isEmpty()) Hint("Nenhuma parcela cadastrada.")
                    vacations.withIndex().sortedByDescending {it.value.optString("start")}.forEach { (i,v)->
                        val clashes=workConflicts(data,v.getString("start"),v.getString("end"))
                        val phase=when {v.getString("start")>today.toString()->"Programada";v.getString("end")<today.toString()->"Usufruída";else->"Em andamento"}
                        ItemLine(periodTitle(v),if(clashes>0) "$phase · $clashes registros de trabalho para revisar" else phase) {open("vacation",i)}
                    }
                }
            }
            "Banco" -> Panel {
                SectionTitle("Movimentações")
                val credits=data.obj("records").keys().asSequence().filter {it.startsWith(month.toString())}.sorted().map { date ->
                    date to engine.day(data,LocalDate.parse(date),now).bank
                }.filter {it.second!=0}.toList()
                credits.forEach {(d,m)->ItemLine("${if(m>0) "Crédito" else "Consumo"} · ${hours(m)}",displayDate(d)) {edit(LocalDate.parse(d))}}
                val uses=data.arr("uses").rows().withIndex().filter {it.value.optString("date").startsWith(month.toString())}
                uses.forEach {(i,u)->ItemLine("Utilização · ${hours(u.optInt("minutes"))}","${displayDate(u.optString("date"))} · ${u.optString("note")}")}
                if(credits.isEmpty() && uses.isEmpty()) Hint("Sem movimentações neste mês.")
            }
            "Ajustes" -> Panel {
                SectionTitle("Ajustes de escala","Adicionar") {open("exception",-1)}
                val keys=overrideKeys(data)
                if(keys.isEmpty()) Hint("Altere o turno de uma data específica.")
                keys.forEachIndexed {index,date -> ItemLine(displayDate(date),when(data.obj("overrides").optInt(date)){
                    7->"Diurno";19->"Noturno";else->"Folga"}) {open("exception",index)}}
            }
        }
    }
}

private fun workConflicts(data: JSONObject,start: String,end: String): Int {
    val records=data.optJSONObject("records") ?: return 0
    return records.keys().asSequence().count {d -> d in start..end && records.getJSONObject(d).let {it.optString("entry").isNotBlank() || it.optString("exit").isNotBlank()} }
}

@Composable
internal fun DateActions(date: LocalDate,data: JSONObject,open: (String,Int)->Unit,close: ()->Unit) {
    val iso=date.toString()
    val periods=data.arr("periods").rows()
    FormDialog("Jornada de ${date.format(dateFmt)}",close) {
        ItemLine("Frequência e horas extras","Editar marcações, ocorrência e crédito no banco.") {open("record",-1)}
        ItemLine("Ausência por período","Registrar a partir desta data.") {open("absence",-1)}
        ItemLine("Alterar grupo a partir desta data","Grupo vigente: G${workGroup(data,date)}") {
            open("datedGroup",data.arr("groups").rows().indexOfFirst {it.optString("date")==iso})
        }
        val swaps=data.arr("swaps").rows()
        val swap=swaps.indexOfFirst {it.optString("worked")==iso || it.optString("ceded")==iso}
        ItemLine(if(swap<0) "Adicionar permuta" else "Editar permuta","Registre quem cobriu o plantão e em qual data.") {open("swap",swap)}
        val vacation=data.arr("vacations").rows().indexOfFirst {iso in it.optString("start")..it.optString("end")}
        if(periods.isNotEmpty()) ItemLine(if(vacation<0) "Programar férias" else "Editar férias","Parcela de férias.") {open("vacation",vacation)}
        ItemLine("Adicionar período aquisitivo","Cadastrar direito a férias.") {open("period",-1)}
        val periodId=if(vacation>=0) data.arr("vacations").getJSONObject(vacation).optString("period") else ""
        periods.forEachIndexed {i,p->if(iso in p.optString("start")..p.optString("end") || p.optString("id")==periodId)
            ItemLine("Editar período aquisitivo",periodTitle(p)) {open("period",i)}}
        ItemLine("Utilizar banco de horas","Lançar utilização nesta data.") {open("use",-1)}
        data.arr("uses").rows().forEachIndexed {i,u->if(u.optString("date")==iso)
            ItemLine("Editar utilização · ${hours(u.optInt("minutes"))}",u.optString("note"))}
        val override=overrideKeys(data).indexOf(iso)
        ItemLine(if(override<0) "Ajustar escala" else "Editar ajuste da escala","Alterar o turno previsto.") {open("exception",override)}
        ItemLine("Histórico de alterações","Consultar valores e observações.") {open("history",-1)}
    }
}

@Composable
internal fun PlanningForm(kind: String,index: Int,initial: LocalDate,data: JSONObject,engine: Engine,save: Save,close: ()->Unit) {
    val key=when(kind) {"period"->"periods";"vacation"->"vacations";"swap"->"swaps";"use"->"uses";else->"overrides"}
    val title=when(kind) {"period"->"Período aquisitivo";"vacation"->"Parcela de férias";"swap"->"Permuta";"use"->"Utilização do banco";else->"Ajuste da escala"}
    val old=data.optJSONArray(key)?.optJSONObject(index)
    val overrideDate=if(kind=="exception") overrideKeys(data).getOrNull(index) else null
    val cededFirst=kind=="swap" && index<0 && engine.day(data,initial).planned>0
    var start by rememberSaveable {mutableStateOf(overrideDate ?: old?.optString(when(kind) {"swap"->"worked";"use"->"date";else->"start"})
        ?: if(cededFirst) "" else initial.toString())}
    var end by rememberSaveable {mutableStateOf(old?.optString(if(kind=="swap") "ceded" else "end")
        ?: if(cededFirst) initial.toString() else if(kind=="swap") "" else start)}
    var shift by rememberSaveable {mutableStateOf(if(overrideDate!=null) data.obj("overrides").getInt(overrideDate).toString() else old?.optString("shift") ?: "7")}
    var partner by rememberSaveable {mutableStateOf(old?.let(engine::partner)?.takeIf {it>0}?.toString().orEmpty())}
    var colleague by rememberSaveable {mutableStateOf(old?.optString("colleague") ?: "")}
    var deadline by rememberSaveable {mutableStateOf(old?.optString("deadline") ?: "")}
    var reminder by rememberSaveable {mutableStateOf(old?.optBoolean("reminder") ?: false)}
    var amount by rememberSaveable {mutableStateOf(old?.optString(if(kind=="use") "minutes" else "days") ?: "")}
    var sold by rememberSaveable {mutableStateOf((old?.optInt("sold") ?: 0).toString())}
    var note by rememberSaveable {mutableStateOf(old?.optString("note") ?: "")}
    val periods=data.arr("periods").rows()
    var period by rememberSaveable {mutableStateOf(old?.optString("period") ?: periods.firstOrNull()?.optString("id").orEmpty())}
    var confirmRemoval by rememberSaveable {mutableStateOf(false)}
    var reviewConflicts by rememberSaveable {mutableStateOf(false)}
    var error by rememberSaveable {mutableStateOf<String?>(null)}
    val conflicts=if(kind=="vacation") workConflicts(data,start,end) else 0
    FormDialog(title,close,{
        error=runCatching {
            if(kind=="exception") {
                require(overrideDate==start || !data.obj("overrides").has(start)) {"Já existe um ajuste para a data."}
                save(title) {root->root.obj("overrides").apply {if(overrideDate!=null) remove(overrideDate);put(start,shift.toInt())}}
            } else {
                val row=when(kind) {
                    "period"-> {
                        val days=amount.toIntOrNull() ?: throw IllegalArgumentException("Informe os dias de direito.")
                        val sell=sold.ifBlank{"0"}.toIntOrNull() ?: throw IllegalArgumentException("Informe os dias vendidos.")
                        require(days>0 && sell in 0..days && start<=end) {"Revise as datas e os dias de direito e vendidos."}
                        require(!reminder || deadline.isNotBlank()) {"Informe o prazo para ativar o lembrete."}
                        json("id" to (old?.optString("id") ?: UUID.randomUUID().toString()),"start" to start,"end" to end,
                            "days" to days,"sold" to sell,"deadline" to deadline,"reminder" to reminder)
                    }
                    "vacation" -> {
                        require(period.isNotBlank() && end>=start) {"Selecione o período e revise as datas."}
                        require(conflicts==0 || reviewConflicts) {"Confirme a revisão dos conflitos de marcação."}
                        json("period" to period,"start" to start,"end" to end)
                    }
                    "swap" -> {
                        require(start.isNotBlank() || end.isNotBlank()) {"Informe pelo menos uma data: quando você cobriu o colega ou quando ele cobriu você."}
                        require(partner.toIntOrNull() in 1..5) {"Selecione o grupo do colega."}
                        require(start!=end) {"Selecione duas jornadas distintas."}
                        json("worked" to start,"ceded" to end,"shift" to shift,"partnerGroup" to partner.toInt(),"colleague" to colleague)
                    }
                    else -> {
                        val mins=amount.toIntOrNull() ?: throw IllegalArgumentException("Informe a utilização em minutos.")
                        require(mins>0) {"Informe uma duração positiva."}
                        json("date" to start,"minutes" to mins,"note" to note)
                    }
                }
                save(title) { root->
                    root.arr(key).apply {if(index>=0) put(index,row) else put(row)}
                    if(kind=="swap") root.obj("records").optJSONObject(start)?.put("bank",0)
                }
            }
        }.fold({it},{it.localizedMessage})
        if(error==null) close()
    },errorMessage=error) {
        if(kind=="vacation") Choice("Período aquisitivo",period,periods.map {it.optString("id") to periodTitle(it)}) {period=it}
        DateField(when(kind) {"swap"->"Data em que trabalhei pelo colega (+1)";"exception","use"->"Data";else->"Início"},start,{
            start=it;if(kind in listOf("vacation","period") && end<it) end=it;reviewConflicts=false
        },optional=kind=="swap")
        if(kind=="period" || kind=="vacation" || kind=="swap")
            DateField(if(kind=="swap") "Data em que o colega trabalhou por mim (−1)" else "Término inclusivo",end,{end=it;reviewConflicts=false},optional=kind=="swap")
        when(kind) {
            "period"->{
                Field("Dias de direito",amount,{amount=it},true);Field("Dias vendidos",sold,{sold=it},true)
                DateField("Prazo de utilização (opcional)",deadline,{deadline=it;if(it.isBlank()) reminder=false},optional=true)
                CheckLine("Lembrete no prazo de utilização",reminder) {reminder=it}
            }
            "vacation"->{
                if(end>=start) Hint("${ChronoUnit.DAYS.between(LocalDate.parse(start),LocalDate.parse(end))+1} dias corridos, incluindo início e término.")
                if(conflicts>0) CheckLine("Manter $conflicts registros de trabalho para revisão",reviewConflicts) {reviewConflicts=it}
            }
            "swap"->{
                Choice("Grupo do colega",partner,(1..5).map {it.toString() to "G$it"}) {partner=it}
                if(start.isNotBlank()) Choice("Turno que trabalhei pelo colega",shift,shifts){shift=it}
                Field("Colega (opcional)",colleague,{colleague=it})
                Hint("Se só um de vocês trabalhou, preencha apenas a data correspondente. Cada plantão conta como um dia no saldo com o grupo escolhido.")
                if(data.obj("records").optJSONObject(start)?.optInt("bank",0)?.let {it>0}==true)
                    Hint("A reclassificação desvincula o crédito desta jornada do banco.")
                if(end.isNotBlank()) Hint("Meu turno coberto pelo colega: ${engine.day(JSONObject(data.toString()).apply{remove("swaps")},LocalDate.parse(end)).label}")
            }
            "use" -> {
                Field("Duração em minutos",amount,{amount=it},true);Field("Motivo da utilização",note,{note=it})
                Hint("Saldo em ${displayDate(start)}: ${hours(engine.balance(data,LocalDate.parse(start)))}")
            }
            "exception" -> Choice("Programação ajustada",shift,shifts+("0" to "Folga")) {shift=it}
        }
        if(index>=0) TextButton(onClick={confirmRemoval=true}) {Text(if(kind=="vacation") "Cancelar parcela" else "Remover")}
    }
    if(confirmRemoval) AlertDialog(onDismissRequest={confirmRemoval=false},properties=androidx.compose.ui.window.DialogProperties(dismissOnClickOutside=false),title={Text("Confirmar remoção?")},
        text={Text("A alteração ficará no histórico.")},confirmButton={TextButton(onClick={
            error=save("Remoção · $title") {root-> if(kind=="exception") root.obj(key).remove(overrideDate!!) else root.arr(key).remove(index)}
            confirmRemoval=false;if(error==null) close()
        }) {Text("Remover")}},dismissButton={TextButton(onClick={confirmRemoval=false}) {Text("Voltar")}})
}
