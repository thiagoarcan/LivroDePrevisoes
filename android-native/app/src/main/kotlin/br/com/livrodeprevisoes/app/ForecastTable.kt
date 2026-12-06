package br.com.livrodeprevisoes.app

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.widget.ScrollView
import android.widget.LinearLayout
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val productsByPipe = mapOf(
    "OSCAN 16 II" to "NPTQ CDPQ", "ORSUL 14" to "NPTQ CDPQ", "ORSUL 10" to "PRBR",
    "OSCAN 8" to "GLNA GBOO", "OSCAN 16 I" to "S500", "OSCAN 22" to "PET",
    "R1" to "GLNA NFTQ GBOO", "A2" to "GLNA NFTQ GBOO", "R5" to "S500 MGOO",
    "A6" to "S500 MGOO", "R6" to "DS10", "A4" to "DS10", "RC08" to "GLNA",
    "RC16" to "DS10", "OBCL" to "GLNA DS10 S500", "SSPC" to "DS10 GLNA S500", "SSPB" to "DS10 GLNA S500"
)

fun MainActivity.forecastTable(parentForecast: String = "") {
    val root = column().apply { setBackgroundColor(palette.app) }
    val header = column(root, 18).apply { setBackgroundColor(palette.primary) }
    val masthead = row(header)
    masthead.addView(GrimoireView(this),LinearLayout.LayoutParams(dp(54),dp(54)).apply { marginEnd=dp(8) })
    val brand = column().also { masthead.addView(it,LinearLayout.LayoutParams(0,-2,1f)) }
    label(brand, name("consoles", activeConsole), 13f, true).setTextColor(palette.onPrimary)
    val heading = label(brand, "Registrar previsão", 25f, true).apply { setTextColor(palette.onPrimary) }
    val hint = label(header, "Toque no título de uma coluna para ajustar a largura.", 12f).apply { setTextColor(palette.onPrimary) }
    val scroll = ScrollView(this)
    root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
    val body = column(padding = 12)
    scroll.addView(body)
    val horizontal = android.widget.HorizontalScrollView(this).apply { isFillViewport = true }
    body.addView(horizontal)
    val line = LinearLayout(this).apply { isBaselineAligned = false; gravity = android.view.Gravity.TOP; background = shape(palette.surface, 6) }
    val sheet = column()
    horizontal.addView(sheet)
    val savedLines = column(sheet)
    sheet.addView(line)
    val prefs = getSharedPreferences("forecast_column_widths", android.content.Context.MODE_PRIVATE)
    val keys = listOf("pipeline", "date", "unit", "event", "object", "next", "priority")
    val titles = listOf("Duto", "Data e hora", "UO", "Evento", "Objeto", "Próximo", "Prioridade")
    val defaults = listOf(100, 134, 104, 96, 94, 52, 76)
    val minimums = listOf(88, 126, 84, 88, 78, 52, 68)
    fun landscape() = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val maximums = listOf(150, 148, 146, 118, 130, 104, 98)
    val widths = keys.mapIndexed { i, key -> prefs.getInt(key, defaults[i]).coerceIn(48, 360) }.toMutableList()
    val cells = widths.map { width -> column(padding = 2).also {
        line.addView(it, LinearLayout.LayoutParams(dp(width), -2))
    } }
    val dateCell = cells[1]
    fun fitColumns() {
        if (horizontal.width <= 0) return
        val inset = if (landscape()) 0 else dp(12)
        if (body.paddingLeft != inset) body.setPadding(inset, body.paddingTop, inset, body.paddingBottom)
        val density = resources.displayMetrics.density
        val font = resources.configuration.fontScale.coerceAtLeast(1f)
        val auto = keys.indices.filterNot { prefs.contains(keys[it]) }
        val available = horizontal.width / density - keys.indices.filter { prefs.contains(keys[it]) }.sumOf { prefs.getInt(keys[it], defaults[it]) }
        val minTotal = auto.sumOf { minimums[it] } * font
        val extra = auto.sumOf { maximums[it] - minimums[it] } * font
        val fraction = if (extra > 0) ((available-minTotal)/extra).coerceIn(0f,1f) else 0f
        for (i in keys.indices) {
            val width = if (i in auto) ((minimums[i]+fraction*(maximums[i]-minimums[i]))*font).toInt()
                        else prefs.getInt(keys[i], defaults[i]).coerceIn(48,360)
            val weight = if (landscape() && (i in auto || auto.isEmpty())) width.toFloat() else 0f
            if (widths[i] == width && (cells[i].layoutParams as LinearLayout.LayoutParams).weight == weight) continue
            widths[i] = width
            fun adjust(view: android.view.View) { view.layoutParams = (view.layoutParams as LinearLayout.LayoutParams).apply { this.width = dp(width); this.weight = weight } }
            adjust(cells[i])
            for (r in 0 until savedLines.childCount) adjust((savedLines.getChildAt(r) as LinearLayout).getChildAt(i))
        }
    }
    horizontal.addOnLayoutChangeListener { _, l, _, r, _, oldL, _, oldR, _ ->
        if (r-l != oldR-oldL) horizontal.post { fitColumns() }
    }
    root.addOnLayoutChangeListener { _, _, t, _, b, _, oldT, _, oldB ->
        if (b-t != oldB-oldT) {
            val short = b-t < dp(450)
            val pad = dp(if (short) 6 else 14)
            header.setPadding(dp(14),pad,dp(14),pad)
            heading.textSize = if(short) 18f else 23f
            hint.visibility = if(short) android.view.View.GONE else android.view.View.VISIBLE
        }
    }
    fun chooseWidth(index: Int) {
        val panel = column(padding = 16)
        val readout = label(panel, "", 15f)
        val slider = android.widget.SeekBar(this).apply {
            max = 312
            progress = widths[index] - 48
            contentDescription = "Largura da coluna"
        }
        panel.addView(slider, LinearLayout.LayoutParams(-1, dp(48)))
        fun showWidth() { readout.text = "Largura: ${48 + slider.progress} dp" }
        showWidth()
        slider.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: android.widget.SeekBar, progress: Int, fromUser: Boolean) { showWidth() }
            override fun onStartTrackingTouch(bar: android.widget.SeekBar) {}
            override fun onStopTrackingTouch(bar: android.widget.SeekBar) {}
        })
        AlertDialog.Builder(this).setTitle("Largura · " + titles[index]).setView(panel)
            .setPositiveButton("Aplicar") { _, _ -> prefs.edit().putInt(keys[index], 48 + slider.progress).apply(); fitColumns() }
            .setNeutralButton("Padrão") { _, _ -> prefs.edit().remove(keys[index]).apply(); fitColumns() }
            .setNegativeButton("Cancelar", null).show()
    }
    fun compact(cell: LinearLayout) {
        // Shared form helpers add different spacers and button margins. Table cells
        // use one caption band and one value band regardless of control type.
        for (i in cell.childCount - 1 downTo 0) {
            if (cell.getChildAt(i).javaClass == android.view.View::class.java) cell.removeViewAt(i)
        }
        if (cell.childCount == 1) label(cell, "—", 13f)
        val caption = cell.getChildAt(0) as android.widget.TextView
        caption.setTextIsSelectable(false)
        caption.setOnClickListener { chooseWidth(cells.indexOf(cell)) }
        caption.setSingleLine(true)
        caption.textSize = 12f
        caption.gravity = android.view.Gravity.CENTER_VERTICAL
        caption.layoutParams = LinearLayout.LayoutParams(-1, dp(22))
        val value = cell.getChildAt(1)
        value.layoutParams = LinearLayout.LayoutParams(-1, dp(34))
        val col = cells.indexOf(cell)
        val destination = FieldDestination("forecast.column." + keys[col], "Registrar previsão › " + titles[col])
        caption.tag = destination; value.tag = destination
        value.minimumHeight = 0
        value.background = shape(palette.app, 6, true)
        if (value is android.widget.TextView) {
            value.textSize = 13f
            value.setSingleLine(true)
            value.ellipsize = android.text.TextUtils.TruncateAt.END
            value.gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
            value.setPadding(dp(5), 0, dp(5), 0)
        }
    }
    val rules = forecastRules()
    val dialog = AlertDialog.Builder(this).setView(root).create()
    val status = label(column(root, 8), "", 13f, muted = true)
    var draft = JSONObject()
    var selectedParent = parentForecast
    var redraw: () -> Unit = {}
    var listRows: () -> Unit = {}
    fun v(key:String) = draft.optString(key)
    fun unitLinks() = rows("pipelineOperationalUnits").filter{it.optString("pipelineId")==v("pipeline")}.map{it.optString("uoId")}.toSet()
    fun prefix():String {
        val others=unitLinks()-v("unit")
        return rows("operationalUnits").filter{it.optString("id") in others && !it.isNull("cbi")}
            .map{it.optString("cbi")}.filter{it.isNotBlank()}.distinct().singleOrNull()?.plus("//").orEmpty()
    }
    fun persist() {
        val ready = listOf("pipeline","unit","date","event","priority").all{v(it).isNotBlank()} &&
            (!draft.optBoolean("needObj") || v("object").isNotBlank()) && (!draft.optBoolean("needNext") || v("next").isNotBlank())
        val record = if(ready) {
            val date=LocalDateTime.parse(v("date"))
            JSONObject().put("consoleId",activeConsole).put("pipelineId",v("pipeline")).put("uoId",v("unit"))
                .put("scheduledDate",date.toLocalDate().toString()).put("scheduledTime",date.format(DateTimeFormatter.ofPattern("HH:mm")))
                .put("description",listOf(v("eventName"),v("object"),v("next")).filter{it.isNotBlank()}.joinToString(" · "))
                .put("priority",v("priority")).put("hasAlarm",true).put("useDefaultAlarmSettings",true).also { r->
                    rows("equipmentTags").find{it.optString("id")==v("tagId")}?.let{r.put("tagId",v("tagId")).put("equipmentTypeId",it.optString("equipmentTypeId"))}
                }
        } else null
        draft=service.saveForecastRow(draft,record)
        status.text=if(ready)"Previsão salva" else "Linha parcial salva"
    }
    fun fresh(parent: String = "") {
        selectedParent = parent
        draft = JSONObject().put("id", java.util.UUID.randomUUID().toString()).put("consoleId",activeConsole).put("parent",parent)
        heading.text = if(parent.isBlank()) "Registrar previsão" else "Registrar subprevisão"
        if(parent.isNotBlank()) {
            val mother = service.settings().optJSONObject("forecastRows")?.optJSONObject(parent)
            val event = service.rows("events").firstOrNull { it.optString("id") == (mother?.optString("eventId") ?: parent) }
            require(mother != null || event != null) { "Previsão mãe não encontrada." }
            draft.put("pipeline", mother?.optString("pipeline") ?: event!!.optString("pipelineId"))
            draft.put("unit", mother?.optString("unit") ?: event!!.optString("uoId"))
            persist()
        }
        status.text = if(parent.isBlank()) "Nova previsão" else "Nova subprevisão"
    }
    val fmt=DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
    fun optionsFor(mode:String):List<Choice> = when(mode){
        "Produto" -> productsByPipe[name("pipelines",v("pipeline")).trim().uppercase()]?.split(" ").orEmpty().map{Choice(it,it)}
        "TQ","Outro TQ" -> options("equipmentTags"){it.optString("uoId")==v("unit") && it.optString("tag").startsWith("TQ",true) && (mode!="Outro TQ" || it.optString("id")!=v("tagId"))}
        else -> emptyList()
    }
    fun pickerCell(index:Int, choices:List<Choice>, selected:String, action:(Choice)->Unit) {
        val items=listOf(Choice("","—"))+choices
        val c=cells[index]
        val p=picker(c,titles[index],items,selected,compact=true)
        p.onChange { id ->
            if(id!=selected && p.spinner.parent===c && c.indexOfChild(p.spinner)>=0) safe{action(items.first{it.id==id})}
        }
    }
    fun clear(vararg names:String){names.forEach{draft.remove(it)}}
    fun setObject(choice:Choice) {
        draft.put("object",choice.title.takeIf{choice.id.isNotBlank()}.orEmpty())
        draft.put("tagId",if(v("objMode")=="TQ")choice.id else "")
        if(v("nextId")==choice.id && v("nextMode")=="Outro TQ")clear("next","nextId")
    }
    fun automaticObject(){
        if(v("objMode")=="Produto" && draft.optBoolean("autoProduct")) optionsFor("Produto").singleOrNull()?.let(::setObject)
        if(v("objMode")=="CBI" && v("unit").isNotEmpty()) draft.put("object",prefix())
    }
    fun update(change:()->Unit){change();persist();redraw();listRows()}
    fun objectCell(index:Int,mode:String,key:String) {
        val c=cells[index]
        if(mode.isEmpty() || mode=="Nenhum"){label(c,titles[index],12f,true);return}
        if(mode=="Texto" || mode=="CBI"){
            val field=input(c,titles[index],v(key))
            field.addTextChangedListener(object:android.text.TextWatcher{
                override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
                override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){}
                override fun afterTextChanged(s:android.text.Editable?){
                    if(field.parent!==c)return
                    val raw=s.toString()
                    if(raw!=v(key))safe{draft.put(key,raw);persist();listRows()}
                }
            })
        }else{
            val choices=optionsFor(mode)+(if(key=="next")v("endings").split(",").map{it.trim()}.filter{it.isNotEmpty()}.map{Choice(it,it)} else emptyList())
            pickerCell(index,choices,if(key=="next")v("nextId") else if(mode=="TQ")v("tagId") else v(key)){ choice ->
                update{if(key=="object")setObject(choice) else {draft.put("nextId",choice.id);draft.put(key,choice.title.takeIf{choice.id.isNotBlank()}.orEmpty())}}
            }
        }
    }
    redraw={
        cells.forEach{it.removeAllViews()}
        pickerCell(0,options("pipelines"){it.optString("consoleId")==activeConsole},v("pipeline")){update{draft.put("pipeline",it.id);clear("unit","object","next","tagId","nextId");automaticObject()}}
        label(dateCell,titles[1],12f,true)
        val date=v("date").takeIf{it.isNotBlank()}?.let(LocalDateTime::parse)
        button(dateCell,date?.format(fmt)?:"—"){
            val base=date?:LocalDateTime.now()
            DatePickerDialog(this,{_,y,m,d->TimePickerDialog(this,{_,h,min->update{draft.put("date",LocalDateTime.of(y,m+1,d,h,min).toString())}},base.hour,base.minute,true).show()},base.year,base.monthValue-1,base.dayOfMonth).show()
        }
        pickerCell(2,options("operationalUnits"){it.optString("id") in unitLinks()},v("unit")){update{draft.put("unit",it.id);clear("object","tagId","next","nextId");automaticObject()}}
        val kinds=rules.map{Choice(it.id,it.name)}.toMutableList()
        if(v("event").isNotBlank() && kinds.none{it.id==v("event")})kinds.add(Choice(v("event"),v("eventName")))
        pickerCell(3,kinds,v("event")){choice->update{
            val rule=rules.find{it.id==choice.id}
            clear("object","next","tagId","nextId")
            draft.put("event",choice.id).put("eventName",rule?.name.orEmpty()).put("objMode",rule?.obj.orEmpty()).put("nextMode",rule?.next.orEmpty())
                .put("needObj",rule?.requireObj?:false).put("needNext",rule?.requireNext?:false).put("autoProduct",rule?.autoProduct?:false).put("endings",rule?.endings.orEmpty())
            automaticObject()
        }}
        objectCell(4,v("objMode"),"object")
        objectCell(5,v("nextMode"),"next")
        pickerCell(6,listOf("Baixa","Normal","Alta","Crítica","Urgente").map{Choice(it,it)},v("priority")){update{draft.put("priority",it.id)}}
        cells.forEach(::compact)
    }
    fun ledger():List<JSONObject>{
        val all=service.settings().optJSONObject("forecastRows")?:JSONObject()
        return all.keys().asSequence().map{all.getJSONObject(it)}.filter{it.optString("consoleId")==activeConsole}.toList()
    }
    listRows={
        savedLines.removeAllViews()
        val drafts=ledger()
        val linked=drafts.map{it.optString("eventId")}.toSet()
        val pending=service.rows("events").filter{it.optBoolean("active",true)&&it.optString("status")=="pendente"&&it.optString("consoleId")==activeConsole}
        val active=pending.map{it.getString("id")}.toSet()
        val all=drafts.filter{!it.optBoolean("complete") || it.optString("eventId") in active}.toMutableList()
        pending.filter{it.getString("id") !in linked}.forEach{e->
            all.add(JSONObject().put("legacy",true).put("id",e.getString("id")).put("pipeline",e.optString("pipelineId")).put("unit",e.optString("uoId"))
                .put("eventName",e.optString("description")).put("date",e.optString("scheduledDate")+"T"+e.optString("scheduledTime")).put("priority",e.optString("priority")))
        }
        val sorted=all.sortedWith(compareBy<JSONObject>{it.optString("date").ifBlank{"9999"}}.thenBy{it.optString("id")})
        sorted.forEachIndexed{index,r->
            val id=r.getString("id")
            val item=row(savedLines)
            val motherNumber = sorted.indexOfFirst { it.optString("id") == r.optString("parent") } + 1
            val relation = if(r.optString("parent").isBlank()) "" else if(motherNumber>0) "Subprevisão da nº $motherNumber · " else "Subprevisão · "
            val values=listOf("${index+1}. "+relation+name("pipelines",r.optString("pipeline")),r.optString("date").takeIf{it.isNotBlank()}?.let{LocalDateTime.parse(it).format(fmt)}?:"—",name("operationalUnits",r.optString("unit")),r.optString("eventName"),r.optString("object"),r.optString("next"),r.optString("priority"))
            values.zip(widths).forEachIndexed{column,(value,width)->val text=label(item,value.ifBlank{"—"},13f)
                text.setTextIsSelectable(false);text.setPadding(dp(4),dp(6),dp(4),dp(6));text.layoutParams=LinearLayout.LayoutParams(dp(width),-2,(cells[column].layoutParams as LinearLayout.LayoutParams).weight)
                text.setOnClickListener{
                    val parent=r.optString("parent")
                    val parentNumber=sorted.indexOfFirst{it.optString("id")==parent}+1
                    val choices=if(r.optBoolean("legacy"))arrayOf("Criar subprevisão") else arrayOf("Continuar preenchimento","Criar subprevisão")
                    AlertDialog.Builder(this).setTitle("Previsão ${index+1}"+if(parentNumber>0)" · vinculada à nº $parentNumber" else "").setItems(choices){_,which->
                        if(choices[which]=="Criar subprevisão")fresh(id) else {draft=JSONObject(r.toString());heading.text=if(parent.isBlank()) "Editar previsão" else "Editar subprevisão";status.text="Editando previsão ${index+1}"}
                        redraw();listRows()
                    }.show()
                }
            }
        }
    }
    fresh(selectedParent);redraw();listRows()
    button(body,"+ Inserir registro",true){fresh();redraw();listRows()}
    button(root,"Concluir") {
        val partial = ledger().filterNot { it.optBoolean("complete") }
        if (partial.isEmpty()) {
            dialog.dismiss()
        } else {
            val items = partial.map { row ->
                val required = listOf("pipeline" to "Duto", "date" to "Data e hora", "unit" to "UO",
                    "event" to "Evento", "priority" to "Prioridade") +
                    listOf("object" to "Objeto", "next" to "Próximo").filter { (key, _) ->
                        row.optBoolean(if (key == "object") "needObj" else "needNext")
                    }
                val missing = required.filter { row.optString(it.first).isBlank() }.joinToString(", ") { it.second }
                val pipe = name("pipelines", row.optString("pipeline"))
                val time = row.optString("date").substringAfter("T")
                "$pipe $time · Falta preencher: $missing"
            }
            AlertDialog.Builder(this).setTitle("Rascunhos fora do painel e do resumo")
                .setItems(items.toTypedArray()) { _, index ->
                    draft = JSONObject(partial[index].toString())
                    heading.text = if (v("parent").isBlank()) "Editar previsão" else "Editar subprevisão"
                    status.text = items[index]
                    redraw()
                    listRows()
                    scroll.post { scroll.fullScroll(android.view.View.FOCUS_DOWN) }
                }
                .setNegativeButton("Fechar e manter rascunhos") { _, _ -> dialog.dismiss() }
                .show()
        }
    }
    dialog.setOnDismissListener{safe{render()}}
    dialog.show()
    dialog.window?.apply {
        // The editor is added after the dialog opens, when an event is selected.
        clearFlags(android.view.WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
        setBackgroundDrawable(android.graphics.drawable.ColorDrawable(palette.app))
        decorView.setPadding(0,0,0,0)
        setLayout(-1,-1)
    }
}
