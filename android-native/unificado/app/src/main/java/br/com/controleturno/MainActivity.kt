package br.com.controleturno

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.*
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = AppStore.get(this)
        val engine = Engine(this)
        ShiftAlarms.refreshSafely(this,store.data)
        enableEdgeToEdge()
        setContent {
            val prefs = remember { getSharedPreferences("appearance",0) }
            var theme by remember { mutableStateOf(prefs.getString("theme",null) ?: if(prefs.getBoolean("sectionColors",true)) "sections" else "details") }
            val scheme = if(theme=="dark" || isSystemInDarkTheme()) darkColorScheme(
                primary=Color(0xFF8CD9C0),onPrimary=Color(0xFF073B31),
                primaryContainer=Color(0xFF20564D),onPrimaryContainer=mint,
                background=Color(0xFF10201E),onBackground=Color(0xFFDFEAE4),
                surface=Color(0xFF1C2D29),onSurface=Color(0xFFDFEAE4),
                surfaceVariant=Color(0xFF32443E),onSurfaceVariant=Color(0xFFBBCCC4)
            ) else lightColorScheme(primary=Color(0xFF096A60),onPrimary=Color.White,
                primaryContainer=mint,onPrimaryContainer=navy,background=Color(0xFFF6F7F3),onBackground=Color(0xFF1D302E),
                surface=Color.White,onSurface=Color(0xFF1D302E),surfaceVariant=Color(0xFFE8EEEA),onSurfaceVariant=Color(0xFF536865))
            MaterialTheme(colorScheme=scheme) {
                TurnoApp(store,engine,theme,intent.getStringExtra("pagina")) { value -> theme=value; prefs.edit().putString("theme",value).apply() }
            }
        }
    }
}

internal typealias Save = (String, (JSONObject) -> Unit) -> String?
private const val homePage = "Resumo"
private val tabs = listOf("Hoje","Escala","Grupos","Registros","Resumo")

@Composable
private fun TurnoApp(store: Store,engine: Engine,theme:String,initialPage:String?,setTheme:(String)->Unit) {
    var revision by remember { mutableIntStateOf(0) }
    val data = remember(revision,store.locationRevision) { JSONObject(store.data.toString()).also { snapshot ->
        snapshot.optJSONObject("records")?.let { rows -> rows.keys().forEach { rows.optJSONObject(it)?.syncGpsPunches() } }
    } }
    val profile = data.optJSONObject("profile") ?: JSONObject()
    var page by rememberSaveable { mutableStateOf(initialPage?.takeIf { it in tabs } ?: homePage) }
    var settings by rememberSaveable { mutableStateOf(initialPage=="settings") }
    var form by rememberSaveable { mutableStateOf(initialPage?.takeIf { it in listOf("absence","swap","use","period","vacation","history") } ?: "") }
    var itemIndex by rememberSaveable { mutableIntStateOf(-1) }
    var editDate by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var chosen by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var monthIso by rememberSaveable { mutableStateOf(YearMonth.now().toString()) }
    val month = YearMonth.parse(monthIso)
    val date = LocalDate.parse(chosen)
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while(true) { now=LocalDateTime.now();delay(30_000) }
    }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    var exportMonth by rememberSaveable { mutableStateOf(monthIso) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")) { uri ->
        if(uri!=null) scope.launch {
            val copy=JSONObject(store.data.toString())
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    requireNotNull(context.contentResolver.openOutputStream(uri)) { "Não foi possível abrir o arquivo." }.use {
                        C04.export(context,copy,YearMonth.parse(exportMonth),it)
                    }
                }
            }
            snackbar.showSnackbar(result.exceptionOrNull()?.localizedMessage ?: "C04 exportado.")
        }
    }
    val save: Save = { note,change ->
        try {
            change(store.data)
            store.save(note)
            revision++
            null
        } catch(e: Exception) { e.localizedMessage ?: "Falha ao salvar." }
    }
    val open: (String,Int) -> Unit = { kind,index -> itemIndex=index;form=kind }
    val edit: (LocalDate) -> Unit = { d -> editDate=d.toString();open("record",-1) }
    val setMonth: (YearMonth) -> Unit = { m ->
        monthIso=m.toString();chosen=m.atDay(date.dayOfMonth.coerceAtMost(m.lengthOfMonth())).toString()
    }
    BackHandler(enabled=settings || page!=homePage) {
        if(settings) settings=false else page=homePage
    }
    val prefs = remember(context) { context.getSharedPreferences("appearance", 0) }
    var showNames by remember { mutableStateOf(prefs.getBoolean("groupNames",false)) }
    val accent = when {
        settings -> violetAccent
        page == "Escala" -> blueAccent
        else -> green
    }
    CompositionLocalProvider(LocalSectionTheme provides (theme!="details")) {
    MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(primary = accent)) {
    Scaffold(containerColor=sand,snackbarHost={SnackbarHost(snackbar)},bottomBar={
        if(!settings) NavigationBar(containerColor=MaterialTheme.colorScheme.surface,tonalElevation=0.dp) {
            tabs.forEach { tab ->
                NavigationBarItem(selected=tab==page,onClick={page=tab},icon={Glyph(tab)},
                    label=null, modifier=Modifier.accessible(tab),colors=NavigationBarItemDefaults.colors(indicatorColor=mint,
                        selectedIconColor=navy,selectedTextColor=ink,unselectedIconColor=muted))
            }
        }
    }) { inset ->
        key(if(settings) "settings" else page) {
            LazyColumn(Modifier.fillMaxSize().padding(inset),contentPadding=PaddingValues(18.dp),
                verticalArrangement=Arrangement.spacedBy(14.dp)) {
                item {
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        IconButton(onClick={ (context as? android.app.Activity)?.finish() },modifier=Modifier.accessible("Voltar ao livro")) { Glyph("left", green) }
                        Column(Modifier.weight(1f)) {
                            Text("LIVRO DE TURNO",color=green,style=MaterialTheme.typography.labelMedium,
                                letterSpacing=1.4.sp,fontWeight=FontWeight.Bold)
                            Text(if(settings) "Configurações" else page,style=MaterialTheme.typography.headlineLarge,
                                color=ink,fontWeight=FontWeight.Bold)
                        }
                        IconButton(onClick={settings=!settings},modifier=Modifier.background(MaterialTheme.colorScheme.surface,CircleShape)
                            .accessible(if(settings) "Voltar" else "Abrir configurações")) {
                            Glyph(if(settings) "left" else "settings",green)
                        }
                    }
                }
                if(settings) {
                    item { Panel {
                        SectionTitle("Tema do aplicativo")
                        Choice("Cores",theme,listOf("sections" to "Cor por seção","details" to "Cor nos destaques","dark" to "Escuro colorido"),setTheme)
                    } }
                    item { ProfileSettings(data,open) }
                    item { LocationPanel(store) }
                    item { IntegrationSettings(store,engine) {revision++} }
                } else if(page=="Grupos") {
                    item { GroupSchedule(engine,now.toLocalDate(),data.optJSONObject("professionals"),showNames) {
                        showNames=it; prefs.edit().putBoolean("groupNames",it).apply()
                    } }
                } else if(!profile.has("group")) {
                    item { Panel {
                        SectionTitle("Qual é o seu grupo?")
                        Text("Cadastre o perfil para consultar sua escala e registrar o ponto.")
                        Button(onClick={open("profile",-1)}) {Text("Configurar meu perfil")}
                    } }
                } else when(page) {
                    "Hoje" -> item {
                        Today(data,engine,now,edit,{kind,d ->
                            val stamp=LocalDateTime.now().withSecond(0).withNano(0)
                            val day=engine.day(store.data,d,stamp)
                            val old=store.data.optJSONObject("records")?.optJSONObject(d.toString())
                            if(day.shift==0) {editDate=d.toString();open(kind,-1)}
                            else if(!old?.optString(kind).isNullOrBlank()) {
                                scope.launch { snackbar.showSnackbar("Marcação já registrada. Consulte a jornada para corrigir.") }
                            } else {
                                val error=save("Marcação de ponto") {it.obj("records").obj(d.toString()).manualPunch(kind,stamp.toString())}
                                scope.launch {
                                    val label=if(kind=="entry") "Entrada" else "Saída"
                                    val shiftDate=if(d!=stamp.toLocalDate()) " · jornada de ${d.format(dateFmt)}" else ""
                                    val action=snackbar.showSnackbar(error ?: "$label registrada às ${stamp.format(shortFmt)}$shiftDate.",
                                        actionLabel=if(error==null) "Corrigir" else null,duration=SnackbarDuration.Short)
                                    if(action==SnackbarResult.ActionPerformed) edit(d)
                                }
                            }
                        },{settings=true},{page="Escala";chosen=now.toLocalDate().toString();monthIso=YearMonth.from(now).toString()})
                    }
                    "Escala" -> {
                        item { MonthBar(month,setMonth) }
                        item { Schedule(data,engine,month,date,now,{picked->
                            chosen=picked.toString();editDate=chosen;open("record",-1)
                        }) }
                    }
                    "Registros" -> {
                        item { MonthBar(month,setMonth) }
                        item { Records(data,engine,month,{kind,index->
                            editDate=if(month==YearMonth.from(now)) now.toLocalDate().toString() else month.atDay(1).toString()
                            open(kind,index)
                        },edit,now) }
                    }
                    "Resumo" -> {
                        item { MonthBar(month,setMonth) }
                        item { Summary(data,engine,month,now,{exportMonth=monthIso;export.launch(C04.fileName(data,month))}) }
                    }
                }
            }
        }
    }
    }
    }
    if(form!="") key(form,itemIndex,editDate) {
        val close = {form=""}
        when(form) {
            "datedGroup" -> SettingsForm("group",itemIndex,data,save,close,LocalDate.parse(editDate))
            "profile","group","tolerance" -> SettingsForm(form,itemIndex,data,save,close)
            "professionals" -> ProfessionalsForm(data,save,close)
            "colors" -> CalendarColorsForm(data,save,close)
            "day" -> DateActions(LocalDate.parse(editDate),data,open,close)
            "record","entry","exit" -> RecordForm(form,LocalDate.parse(editDate),data,engine,now,save,close)
            "absence" -> AbsenceForm(LocalDate.parse(editDate),data,save,close)
            "period","vacation","swap","use","exception" -> PlanningForm(form,itemIndex,LocalDate.parse(editDate),data,engine,save,close)
            "history" -> History(data,close)
        }
    }
}

@Composable
private fun Today(data: JSONObject,engine: Engine,now: LocalDateTime,edit: (LocalDate)->Unit,
    punch: (String,LocalDate)->Unit,settings: ()->Unit,calendar: ()->Unit) {
    val context=LocalContext.current
    val today = now.toLocalDate()
    val previous = engine.day(data,today.minusDays(1),now)
    val current = engine.day(data,today,now)
    val d = if(previous.shift==19 && now.hour<7) previous else current
    val next = remember(data,now) {
        val vacations=data.arr("vacations").rows()
        var candidate=today
        var upcoming: Day?=null
        // A vacation can span a complete cycle. Jump to the day after it ends.
        while(upcoming==null) {
            val day=engine.day(data,candidate,now)
            if(day.start?.isAfter(now)==true) upcoming=day else {
                val leave=vacations.firstOrNull {candidate.toString() in it.getString("start")..it.getString("end")}
                candidate=(leave?.optString("end")?.dateOrNull() ?: candidate).plusDays(1)
            }
        }
        upcoming
    }
    Column(verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Text(cap(today.format(DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM",pt))),color=muted)
        Surface(shape=RoundedCornerShape(22.dp),color=navy,modifier=Modifier.fillMaxWidth()) {
            Column(Modifier.padding(22.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("MINHA JORNADA",color=mint,letterSpacing=1.2.sp,style=MaterialTheme.typography.labelMedium,
                        fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
                    Surface(shape=CircleShape,color=mint) {Text("G${d.group}",Modifier.padding(horizontal=10.dp,vertical=4.dp),color=navy,fontWeight=FontWeight.Bold)}
                }
                Text(d.label,style=MaterialTheme.typography.headlineMedium,color=Color.White,fontWeight=FontWeight.Bold)
                val interval = d.start?.let { s -> d.end?.let { e -> "${s.format(shortFmt)} – ${e.format(shortFmt)}" } }
                Text(listOfNotNull(interval,d.status).joinToString("  ·  "),color=Color.White)
                if(d.date!=today) Text("Jornada de ${d.date.format(dateFmt)}",color=mint,style=MaterialTheme.typography.bodySmall)
            }
        }
        Panel {
            SectionTitle("Marcação de ponto")
            val marks=data.obj("records").optJSONObject(d.date.toString())
            val inTime=marks?.optString("entry")?.stampOrNull()?.format(shortFmt)
            val outTime=marks?.optString("exit")?.stampOrNull()?.format(shortFmt)
            if(inTime!=null || outTime!=null) Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                val gpsIn=inTime!=null && marks?.optString("entrySource")=="gps"
                val gpsOut=outTime!=null && marks?.optString("exitSource")=="gps"
                Text("Entrada${if(gpsIn) " GPS" else ""} ${inTime ?: "—"}",color=if(gpsIn) blueAccent else muted,style=MaterialTheme.typography.bodySmall)
                Text("Saída${if(gpsOut) " GPS" else ""} ${outTime ?: "—"}",color=if(gpsOut) violetAccent else muted,style=MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Button(onClick={punch("entry",d.date)},Modifier.weight(1f)) { Text("Entrada") }
                OutlinedButton(onClick={
                    // An exit after 07:00 can be the only mark on the previous night's shift.
                    val prevRecord=data.optJSONObject("records")?.optJSONObject(previous.date.toString())
                    val morning=now.hour<12 && (current.start?.isAfter(now)!=false)
                    val unfinished=prevRecord?.optString("entry")?.isNotBlank()==true && prevRecord.optString("exit").isBlank()
                    val priorNight=previous.shift==19 && now.hour<19 && (morning || unfinished)
                    punch("exit",if(priorNight) previous.date else d.date)
                },Modifier.weight(1f)) { Text("Saída") }
            }
            ItemLine("Consultar ou corrigir a jornada",d.date.format(dateFmt)) {edit(d.date)}
        }
        Panel(blueAccent) {
            SectionTitle("Próxima jornada","Ver escala",calendar)
            ItemLine(cap(next.date.format(DateTimeFormatter.ofPattern("EEEE, dd/MM",pt))),
                "${next.label}  ·  ${next.start?.format(shortFmt)} – ${next.end?.format(shortFmt)}")
        }
        val alarm=ShiftAlarms.next(context)
        Panel(violetAccent) {
            SectionTitle("Próximo alarme","Configurar",settings)
            if(alarm==null) Hint("Nenhum alarme agendado.")
            else ItemLine(alarm.first.format(DateTimeFormatter.ofPattern("dd/MM · HH:mm",pt)),alarm.second)
        }
        val records=data.obj("records")
        val pending=records.keys().asSequence().filter {key ->
            val record=records.getJSONObject(key)
            key<=today.toString() && (record.optString("entry").isBlank() xor record.optString("exit").isBlank()) &&
                record.optString("code") !in listOf("EM","FM")
        }.sortedDescending().map {engine.day(data,LocalDate.parse(it),now)}
            .filter {it.status=="Marcação incompleta"}.take(3).toList()
        if(pending.isNotEmpty()) Panel {
            SectionTitle("Marcações para revisar")
            pending.forEach { item ->
                ItemLine(item.date.format(dateFmt),"Marcação incompleta · informar EM ou FM") {edit(item.date)}
            }
        }
    }
}

@Composable
private fun Schedule(data: JSONObject,engine: Engine,month: YearMonth,date: LocalDate,now: LocalDateTime,
    choose: (LocalDate)->Unit) {
    val ds = (1..month.lengthOfMonth()).map {engine.day(data,month.atDay(it),now)}
    val leading = month.atDay(1).dayOfWeek.value % 7
    Column(verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Panel {
            Row { listOf("D","S","T","Q","Q","S","S").forEach { Box(Modifier.weight(1f),contentAlignment=Alignment.Center){Hint(it)} } }
            repeat((leading+ds.size+6)/7) { week ->
                Row {
                    repeat(7) { weekday ->
                        val day = ds.getOrNull(week*7+weekday-leading)
                        if(day==null) Spacer(Modifier.weight(1f)) else {
                            val selected = day.date==date
                            val kind=when {day.code=="FE"->3;day.shift==19->1;day.shift==7 || day.shift==8->0;else->2}
                            val tone=calendarColor(data,kind)
                            val textColor=if(tone.luminance()>0.179f) Color.Black else Color.White
                            val shape=RoundedCornerShape(8.dp)
                            Box(Modifier.weight(1f).heightIn(min=56.dp).clickable { choose(day.date) }
                                .accessible("${day.date.format(dateFmt)}, ${day.label}").padding(2.dp)
                                .background(tone,shape).then(if(selected) Modifier.border(2.dp,textColor,shape) else Modifier)
                                .padding(vertical=5.dp),
                                contentAlignment=Alignment.Center) {
                                Column(horizontalAlignment=Alignment.CenterHorizontally) {
                                    Text(day.date.dayOfMonth.toString(),color=textColor,style=MaterialTheme.typography.bodyMedium)
                                    val symbol=when {day.code=="FE"->"Férias";day.shift==7->"7 x 19";day.shift==19->"19 x 07"
                                        day.shift==8->"Adm."; day.label=="Saída de turno"->"Saída";day.label=="Ausência"->"Aus.";day.label=="Permuta cedida"->"PT";else->"Folga"}
                                    Text(symbol,color=textColor,fontSize=9.sp,letterSpacing=0.sp,lineHeight=11.sp)
                                }
                            }
                        }
                    }
                }
            }
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                listOf("Dia","Noite","Folga/saída","Férias").forEachIndexed {i,label->
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                        Spacer(Modifier.size(8.dp).background(calendarColor(data,i),CircleShape));Hint(label)
                    }
                }
            }
        }
        DayPanel(ds[date.dayOfMonth-1]) {choose(date)}
    }
}

@Composable
internal fun DayPanel(d: Day,edit: ()->Unit) {
    Panel {
        SectionTitle(d.date.format(dateFmt),"Editar",edit)
        Text("G${d.group}  ·  ${d.label}",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
        Hint(d.status)
        fun time(stamp: LocalDateTime?,assumed: Boolean) = stamp?.let {
            "${it.format(shortFmt)} (${if(assumed) "presumida" else "informada"})"
        } ?: "Sem marcação"
        ItemLine("Entrada e saída","${time(d.entry,d.assumedEntry)}  ·  ${time(d.exit,d.assumedExit)}")
        if(!d.forecast) Hint("Trabalhado ${hours(d.worked)}  ·  Faltantes ${hours(d.missing)}  ·  Extras ${hours(d.extra)}  ·  Banco ${hours(d.bank)}")
        if(d.code.isNotBlank()) Hint("${d.code}  ·  ${C04.codes[d.code].orEmpty()}")
        if(d.reason.isNotBlank()) Hint(d.reason)
    }
}

@Composable
private fun Summary(data: JSONObject,engine: Engine,month: YearMonth,now: LocalDateTime,export: ()->Unit) {
    val days = (1..month.lengthOfMonth()).map {engine.day(data,month.atDay(it),now)}
    val actual = days.filterNot { it.forecast }
    val end = minOf(month.atEndOfMonth(),now.toLocalDate())
    val previous = engine.balance(data,minOf(month.atDay(1).minusDays(1),now.toLocalDate()))
    val finalBank = engine.balance(data,end)
    val movements = engine.swapMovements(data,now).filter { it.date <= end }
    val sections = listOf(
        "Saldo de permutas anteriores" to movements.filter { it.date < month.atDay(1) },
        "Permutas no mês" to movements.filter { YearMonth.from(it.date)==month },
        "Saldo de permutas" to movements
    )
    var detail by rememberSaveable(month.toString()) { mutableIntStateOf(-1) }
    var group by rememberSaveable { mutableIntStateOf(0) }
    Column(verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Panel {
            SectionTitle("Apuração mensal")
            SummaryLine("Horas previstas no mês",days.sumOf {it.planned})
            SummaryLine("Horas trabalhadas no mês",actual.sumOf {it.worked})
            SummaryLine("Faltas",-actual.sumOf {it.missing},true)
            SummaryLine("Horas extras",actual.sumOf {it.extra},true)
        }
        Panel {
            SectionTitle("Banco de horas")
            SummaryLine("Saldo anterior",previous,true)
            SummaryLine("Horas do mês",finalBank-previous,true)
            HorizontalDivider()
            SummaryLine("Saldo final",finalBank,true)
        }
        Panel {
            SectionTitle("Permutas")
            sections.forEachIndexed { index,(title,rows) ->
                Text(title,fontWeight=FontWeight.Bold)
                if(rows.isEmpty()) Hint("0 dias")
                rows.groupBy {it.group}.toSortedMap().forEach { (g,items) ->
                    val count=items.sumOf {it.days}
                    TextButton(onClick={detail=index;group=g}) {
                        Text("${if(count>0) "+" else ""}$count · ${if(g==0) "Grupo não identificado" else "G$g"}",
                            color=balanceColor(count))
                    }
                }
            }
        }
        Button(onClick=export,modifier=Modifier.fillMaxWidth()) {Text("Exportar ${C04.consoleId(data)} em Excel")}
    }
    if(detail in sections.indices) {
        val (title,rows)=sections[detail]
        FormDialog("$title · ${if(group>0) "G$group" else "Grupo não identificado"}",{detail=-1}) {
            rows.filter {it.group==group}.forEach {
                Text(if(it.days>0) "+1 · Jornada trabalhada" else "−1 · Jornada cedida",color=balanceColor(it.days))
                Text("${it.start.format(dateFmt)} ${it.start.format(shortFmt)} até ${it.end.format(dateFmt)} ${it.end.format(shortFmt)}")
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun balanceColor(value: Int): Color = when {
    value>0 -> if(MaterialTheme.colorScheme.surface.luminance()<0.5f) Color(0xFF7CDF9E) else Color(0xFF146C37)
    value<0 -> MaterialTheme.colorScheme.error
    else -> ink
}

@Composable
private fun SummaryLine(label: String,value: Int,signed: Boolean=false) {
    Row(Modifier.fillMaxWidth().padding(vertical=3.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f))
        Text((if(signed && value>0) "+" else "")+hours(value),fontWeight=FontWeight.Bold,
            color=if(signed) balanceColor(value) else ink)
    }
}
@Composable
private fun GroupSchedule(engine:Engine, today:LocalDate, names:JSONObject?, showNames:Boolean, toggle:(Boolean)->Unit) {
    val dark=MaterialTheme.colorScheme.surface.luminance()<0.5f
    val colors=if(dark) listOf(Color(0xFF93DBC4),Color(0xFF9ACFFF),Color(0xFFE0B7FF),Color(0xFFFFC48D),Color(0xFFF5ACC8))
        else listOf(Color(0xFF126653),Color(0xFF215E95),Color(0xFF704699),Color(0xFF854811),Color(0xFF93365F))
    var picked by rememberSaveable(today.toString()) { mutableStateOf(today.toString()) }
    val selected=LocalDate.parse(picked)
    val weekStart=selected.minusDays((selected.dayOfWeek.value % 7).toLong())
    val fmt=DateTimeFormatter.ofPattern("dd/MM",pt)
    val context=LocalContext.current
    Panel {
        SectionTitle("Calendário de turnos","Hoje") { picked=today.toString() }
        val month=YearMonth.from(selected)
        MonthBar(month) { next -> picked=next.atDay(selected.dayOfMonth.coerceAtMost(next.lengthOfMonth())).toString() }
        Row {
            listOf("Dom","Seg","Ter","Qua","Qui","Sex","Sáb").forEach { label ->
                Box(Modifier.weight(1f),contentAlignment=Alignment.Center) { Text(label,style=MaterialTheme.typography.labelSmall) }
            }
        }
        val leading=month.atDay(1).dayOfWeek.value % 7
        repeat((leading+month.lengthOfMonth()+6)/7) { week ->
            Row {
                repeat(7) { weekday ->
                    val day=week*7+weekday-leading+1
                    if(day !in 1..month.lengthOfMonth()) Spacer(Modifier.weight(1f))
                    else {
                        val date=month.atDay(day)
                        val shape=RoundedCornerShape(8.dp)
                        val background=when {
                            date==selected -> MaterialTheme.colorScheme.primaryContainer
                            date>=weekStart && date<=weekStart.plusDays(6) -> MaterialTheme.colorScheme.surfaceVariant
                            else -> Color.Transparent
                        }
                        Box(Modifier.weight(1f).heightIn(min=40.dp).background(background,shape)
                            .then(if(date==today) Modifier.border(1.dp,green,shape) else Modifier)
                            .clickable {picked=date.toString()}.accessible(date.format(dateFmt)),
                            contentAlignment=Alignment.Center) {
                            Text(day.toString(),fontWeight=if(date==selected) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
            }
        }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick={picked=selected.minusWeeks(1).toString()},modifier=Modifier.accessible("Semana anterior")) {NavArrow(false)}
            TextButton(modifier=Modifier.weight(1f),onClick={
                android.app.DatePickerDialog(context,{_,year,month,day->
                    picked=LocalDate.of(year,month+1,day).toString()
                },selected.year,selected.monthValue-1,selected.dayOfMonth).show()
            }) { Text("${weekStart.format(fmt)} – ${weekStart.plusDays(6).format(fmt)} · ${selected.year}") }
            IconButton(onClick={picked=selected.plusWeeks(1).toString()},modifier=Modifier.accessible("Próxima semana")) {NavArrow(true)}
        }
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Data",Modifier.weight(1.2f),style=MaterialTheme.typography.labelMedium)
            for(g in 1..5) Column(Modifier.weight(1f)) {
                Text("G$g",color=colors[g-1],fontWeight=FontWeight.Bold)
                val name=names?.optString(g.toString()).orEmpty()
                if(showNames && name.isNotBlank()) Text(name,color=colors[g-1],style=MaterialTheme.typography.labelSmall)
            }
        }
        for(offset in 0..6) {
            val date=weekStart.plusDays(offset.toLong())
            val shape=RoundedCornerShape(6.dp)
            Row(Modifier.fillMaxWidth().background(if(date==selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,shape)
                .then(if(date==today) Modifier.border(1.dp,green,shape) else Modifier)
                .clickable {picked=date.toString()}.heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1.2f).padding(start=2.dp)) {
                    Text(date.format(fmt),style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.Bold)
                    Text(date.format(DateTimeFormatter.ofPattern("EEE",pt)),style=MaterialTheme.typography.labelSmall)
                }
                for(g in 1..5) {
                    val status=when(engine.groupPosition(date,g)) {
                        "7" -> "Dia"
                        "19" -> "Noite"
                        "null" -> "Saída"
                        else -> "Folga"
                    }
                    Text(status,Modifier.weight(1f),color=colors[g-1],style=MaterialTheme.typography.labelMedium)
                }
            }
            HorizontalDivider()
        }
        Hint("Dia: 07h–19h · Noite: 19h–07h · Saída: término do turno noturno.")
        CheckLine("Mostrar profissionais cadastrados",showNames,toggle)
    }
}