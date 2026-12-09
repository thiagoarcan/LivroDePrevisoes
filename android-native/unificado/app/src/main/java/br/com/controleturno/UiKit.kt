package br.com.controleturno

import androidx.compose.ui.graphics.luminance

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONArray
import org.json.JSONObject
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val pt = Locale.forLanguageTag("pt-BR")
internal val dateFmt = DateTimeFormatter.ofPattern("dd/MM/yyyy", pt)
internal val shortFmt = DateTimeFormatter.ofPattern("HH:mm", pt)
internal val LocalSectionTheme = androidx.compose.runtime.compositionLocalOf { true }
internal val blueAccent: Color @Composable get() = if (MaterialTheme.colorScheme.surface.luminance()<0.5f) Color(0xFF9BCDFC) else Color(0xFF215E95)
internal val violetAccent: Color @Composable get() = if (MaterialTheme.colorScheme.surface.luminance()<0.5f) Color(0xFFDCB7FF) else Color(0xFF704699)
internal val navy = Color(0xFF103A41)
internal val green: Color @Composable get() = MaterialTheme.colorScheme.primary
internal val mint = Color(0xFFC8F4D7)
internal val sand: Color @Composable get() = MaterialTheme.colorScheme.background
internal val ink: Color @Composable get() = MaterialTheme.colorScheme.onSurface
internal val muted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
internal fun Modifier.accessible(description: String) = semantics { contentDescription = description }
internal fun cap(s: String) = s.replaceFirstChar { it.titlecase(pt) }
internal fun monthName(month: YearMonth) = cap(month.format(DateTimeFormatter.ofPattern("MMMM yyyy", pt)))
internal fun hours(n: Int): String {
    val a = kotlin.math.abs(n.toLong())
    return (if (n < 0) "−" else "") + "%02d:%02d".format(pt, a / 60, a % 60)
}
internal fun JSONObject.arr(key: String): JSONArray = optJSONArray(key) ?: JSONArray().also { put(key,it) }
internal fun JSONObject.obj(key: String): JSONObject = optJSONObject(key) ?: JSONObject().also { put(key,it) }
internal fun JSONArray.rows() = (0 until length()).mapNotNull { optJSONObject(it) }
internal fun json(vararg fields: Pair<String,Any?>): JSONObject = JSONObject().also { obj ->
    fields.forEach { (k,v) -> if (v != null) obj.put(k,v) }
}
internal fun String.dateOrNull() = runCatching { LocalDate.parse(this) }.getOrNull()
internal fun String.stampOrNull() = runCatching { LocalDateTime.parse(this) }.getOrNull()
internal fun displayDate(value: String) = value.dateOrNull()?.format(dateFmt) ?: value

private val calendarKeys=listOf("day","night","rest","vacation")
private val calendarDefaults=listOf("#FFE16A","#172F59","#BDE2FC","#BDEBBB")
private val colorPattern=Regex("#?[0-9A-Fa-f]{6}")
private fun colorFromHex(value: String): Color? = if(colorPattern.matches(value))
    Color(android.graphics.Color.parseColor("#"+value.removePrefix("#"))) else null
internal fun calendarColor(data: JSONObject,i: Int): Color =
    colorFromHex(data.optJSONObject("calendarColors")?.optString(calendarKeys[i]).orEmpty()) ?: colorFromHex(calendarDefaults[i])!!

@Composable
internal fun CalendarColorsForm(data: JSONObject,save: Save,close: ()->Unit) {
    var colors by rememberSaveable { mutableStateOf(ArrayList(calendarKeys.mapIndexed {i,key->
        data.optJSONObject("calendarColors")?.optString(key,calendarDefaults[i]) ?: calendarDefaults[i]})) }
    var error by rememberSaveable {mutableStateOf<String?>(null)}
    fun set(i: Int,value: String) {colors=ArrayList(colors).apply {this[i]=value}}
    val labels=listOf("Dia","Noite","Folga e saída para folga","Férias")
    val presets=calendarDefaults+listOf("#FFCBA4","#D6C7FA","#B0DECE","#F3C6DA","#637383")
    FormDialog("Cores da escala",close,{
        error=if(colors.any {colorFromHex(it)==null}) "Informe cada cor com seis dígitos hexadecimais."
        else save("Cores da escala") {root->root.put("calendarColors",JSONObject().apply{
            calendarKeys.forEachIndexed {i,k->put(k,"#"+colors[i].removePrefix("#").uppercase(Locale.ROOT))}})}
        if(error==null) close()
    },errorMessage=error) {
        labels.forEachIndexed {i,label->
            Field(label,colors[i],{set(i,it)})
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                presets.forEach {hex->
                    Box(Modifier.weight(1f).height(42.dp).clickable {set(i,hex)}
                        .accessible("$label, cor $hex"),contentAlignment=Alignment.Center) {
                        Spacer(Modifier.size(23.dp).background(colorFromHex(hex)!!,CircleShape))
                    }
                }
            }
        }
        TextButton(onClick={colors=ArrayList(calendarDefaults)}) {Text("Restaurar cores padrão")}
    }
}

@Composable
internal fun Glyph(kind: String, color: Color = LocalContentColor.current, size: Int = 22) {
    Canvas(Modifier.size(size.dp)) {
        val k = this.size.minDimension / 24f
        fun pt(x: Int, y: Int) = Offset(x*k,y*k)
        fun line(x: Int,y: Int,a: Int,b: Int) = drawLine(color,pt(x,y),pt(a,b),1.7f*k,StrokeCap.Round)
        val stroke = Stroke(1.7f*k)
        when (kind) {
            "Hoje" -> { drawCircle(color,8.5f*k,pt(12,12),style=stroke); line(12,7,12,12); line(12,12,16,14) }
            "Grupos" -> { drawCircle(color,3*k,pt(8,8),style=stroke); drawCircle(color,3*k,pt(17,9),style=stroke); line(3,18,5,14); line(5,14,11,14); line(11,14,13,18); line(15,15,19,15); line(19,15,21,18) }
            "Escala" -> {
                drawRect(color,pt(3,5), Size(18*k,16*k),style=stroke); line(3,10,21,10)
                line(8,3,8,7); line(16,3,16,7); line(7,14,9,14); line(13,14,15,14)
            }
            "Registros" -> {
                drawRect(color,pt(5,3),Size(14*k,18*k),style=stroke)
                line(8,8,16,8); line(8,12,16,12); line(8,16,13,16)
            }
            "Resumo" -> { line(3,20,21,20); line(6,16,6,12); line(12,16,12,5); line(18,16,18,9) }
            "left" -> { line(14,6,8,12); line(8,12,14,18) }
            "right" -> { line(9,6,15,12); line(15,12,9,18) }
            "plus" -> { line(5,12,19,12); line(12,5,12,19) }
            "settings" -> {
                line(3,7,9,7); line(13,7,21,7); drawCircle(color,2*k,pt(11,7),style=stroke)
                line(3,16,13,16); line(17,16,21,16); drawCircle(color,2*k,pt(15,16),style=stroke)
            }
            else -> { line(4,12,19,12); line(14,7,19,12); line(14,17,19,12) }
        }
    }
}

@Composable
internal fun SectionTitle(title: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment=Alignment.CenterVertically) {
        Text(title,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
        if (action != null) TextButton(onClick=onAction) { Text(action) }
    }
}

@Composable
internal fun Panel(accent: Color = green, content: @Composable ColumnScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val background = if (LocalSectionTheme.current) androidx.compose.ui.graphics.lerp(scheme.surface, accent, 0.10f) else scheme.surface
    MaterialTheme(colorScheme = scheme.copy(primary = accent)) {
    Surface(Modifier.fillMaxWidth(), shape=RoundedCornerShape(18.dp), color=background, contentColor=scheme.onSurface) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp),content=content)
    }
    }
}

@Composable
internal fun ItemLine(title: String, detail: String, onClick: (() -> Unit)? = null) {
    val modifier = if (onClick == null) Modifier else Modifier.clickable(onClick=onClick)
    Row(modifier.fillMaxWidth().heightIn(min=48.dp).padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            Text(title,style=MaterialTheme.typography.bodyLarge,fontWeight=FontWeight.Medium)
            if (detail.isNotBlank()) Text(detail,color=muted,style=MaterialTheme.typography.bodySmall)
        }
        if (onClick != null) Glyph("right",muted,18)
    }
}

@Composable
internal fun Hint(value: String) { Text(value,color=muted,style=MaterialTheme.typography.bodySmall) }

@Composable
internal fun MonthBar(month: YearMonth, select: (YearMonth) -> Unit) {
    val ctx = LocalContext.current
    Surface(color=MaterialTheme.colorScheme.surface,shape=RoundedCornerShape(14.dp),modifier=Modifier.fillMaxWidth()) {
        Row(horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick={select(month.minusMonths(1))}) { NavArrow(false) }
            TextButton(onClick={ calendar(ctx,month.atDay(1)) { select(YearMonth.from(it)) } }) {
                Text(monthName(month),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
            }
            IconButton(onClick={select(month.plusMonths(1))}) { NavArrow(true) }
        }
    }
}

@Composable
internal fun NavArrow(next: Boolean) {
    androidx.compose.foundation.layout.Box(Modifier.accessible(if(next) "Próximo mês" else "Mês anterior")) {
        Glyph(if(next) "right" else "left",green)
    }
}

private fun calendar(ctx: android.content.Context,d: LocalDate, apply: (LocalDate) -> Unit) {
    DatePickerDialog(ctx,{ _,y,m,day -> apply(LocalDate.of(y,m+1,day)) },d.year,d.monthValue-1,d.dayOfMonth)
        .apply { setCanceledOnTouchOutside(false) }.show()
}

@Composable
internal fun DateField(label: String, value: String, change: (String) -> Unit, optional: Boolean=false) {
    val ctx = LocalContext.current
    Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.fillMaxWidth()) {
        OutlinedButton(onClick={ calendar(ctx,value.dateOrNull() ?: LocalDate.now()) { change(it.toString()) } },
            modifier=Modifier.weight(1f),shape=RoundedCornerShape(12.dp)) {
            Column(Modifier.fillMaxWidth().padding(vertical=2.dp)) {
                Text(label,style=MaterialTheme.typography.labelSmall,color=muted)
                Text(if(value.isBlank()) "Selecionar data" else displayDate(value))
            }
        }
        if(optional && value.isNotBlank()) TextButton(onClick={change("")}) { Text("Limpar") }
    }
}

@Composable
internal fun StampField(label: String, value: String, default: LocalDateTime, customDate: Boolean, enabled:Boolean=true,
    change: (String) -> Unit) {
    val ctx = LocalContext.current
    val d = value.stampOrNull() ?: default
    Text(label,fontWeight=FontWeight.Medium)
    Column(verticalArrangement=Arrangement.spacedBy(2.dp)) {
        if(customDate) OutlinedButton(enabled=enabled,onClick={calendar(ctx,d.toLocalDate()) { change(LocalDateTime.of(it,d.toLocalTime()).toString()) }}) {
            Text(d.format(dateFmt))
        }
        OutlinedButton(enabled=enabled,onClick={ TimePickerDialog(ctx,{ _,h,m ->
                change(d.toLocalDate().atTime(h,m).toString()) },d.hour,d.minute,true).apply {setCanceledOnTouchOutside(false)}.show() }) {
            Text(if (value.isBlank()) "Horário" else d.format(shortFmt))
        }
        if(value.isNotEmpty()) TextButton(enabled=enabled,onClick={change("")}) { Text("Limpar") }
    }
}

@Composable
internal fun Field(label: String, value: String, change: (String) -> Unit, numeric: Boolean=false) {
    OutlinedTextField(value,change,Modifier.fillMaxWidth(),label={Text(label)},singleLine=true,
        keyboardOptions=KeyboardOptions(keyboardType=if(numeric) KeyboardType.Number else KeyboardType.Text),
        shape=RoundedCornerShape(12.dp))
}

@Composable
internal fun Choice(label: String, value: String, options: List<Pair<String,String>>, change: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick={open=true},modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(12.dp)) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(1.dp)) {
                Text(label,color=muted,style=MaterialTheme.typography.labelSmall)
                Text(options.firstOrNull { it.first == value }?.second ?: value.ifBlank { "Selecionar" })
            }
            Text("▾",fontSize=16.sp)
        }
        DropdownMenu(expanded=open,onDismissRequest={open=false},modifier=Modifier.heightIn(max=350.dp)) {
            options.forEach { (id,title) ->
                DropdownMenuItem(text={Text(title)},onClick={change(id);open=false})
            }
        }
    }
}

@Composable
internal fun FormDialog(title: String, close: () -> Unit, submit: (() -> Unit)? = null,
    submitLabel: String="Salvar", errorMessage: String?=null, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest=close,properties=DialogProperties(dismissOnClickOutside=false)) {
        Surface(shape=RoundedCornerShape(22.dp),color=sand,modifier=Modifier.fillMaxWidth().imePadding()) {
            Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Text(title,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()),
                    verticalArrangement=Arrangement.spacedBy(10.dp),content=content)
                FormError(errorMessage)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End,verticalAlignment=Alignment.CenterVertically) {
                    TextButton(onClick=close) {Text(if(submit == null) "Fechar" else "Cancelar")}
                    if(submit!=null) Button(onClick=submit) {Text(submitLabel)}
                }
            }
        }
    }
}
