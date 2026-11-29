package br.com.livrodeprevisoes.app

import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.text.InputFilter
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

fun MainActivity.forecastTable() {
    val root = column().apply { setBackgroundColor(palette.app) }
    val header = column(root, 18).apply { setBackgroundColor(palette.primary) }
    label(header, name("consoles", activeConsole), 13f, true).setTextColor(palette.onPrimary)
    label(header, "Registrar previsão", 25f, true).setTextColor(palette.onPrimary)
    label(header, "Toque no título de uma coluna para ajustar a largura.", 12f).setTextColor(palette.onPrimary)
    val scroll = ScrollView(this)
    root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
    val body = column(padding = 12)
    scroll.addView(body)
    val horizontal = android.widget.HorizontalScrollView(this)
    body.addView(horizontal)
    val line = LinearLayout(this).apply { isBaselineAligned = false; gravity = android.view.Gravity.TOP; background = shape(palette.surface, 6) }
    val sheet = column()
    horizontal.addView(sheet)
    val savedLines = column(sheet)
    sheet.addView(line)
    var changed: () -> Unit = {}
    val prefs = getSharedPreferences("forecast_column_widths", android.content.Context.MODE_PRIVATE)
    val keys = listOf("pipeline", "date", "unit", "event", "object", "next", "priority")
    val titles = listOf("Duto", "Data e hora", "UO", "Evento", "Objeto", "Próximo", "Prioridade")
    val defaults = listOf(100, 134, 104, 96, 94, 52, 76)
    val widths = keys.mapIndexed { i, key -> prefs.getInt(key, defaults[i]).coerceIn(48, 360) }.toMutableList()
    val cells = widths.map { width -> column(padding = 2).also {
        line.addView(it, LinearLayout.LayoutParams(dp(width), -2))
    } }
    val pipeCell = cells[0]
    val dateCell = cells[1]
    val unitCell = cells[2]
    val eventCell = cells[3]
    val objectCell = cells[4]
    val nextCell = cells[5]
    val priorityCell = cells[6]
    fun resize(index: Int, width: Int) {
        widths[index] = width
        fun resizeView(view: android.view.View) {
            view.layoutParams = view.layoutParams.apply { this.width = dp(width) }
        }
        resizeView(cells[index])
        for (i in 0 until savedLines.childCount) {
            resizeView((savedLines.getChildAt(i) as LinearLayout).getChildAt(index))
        }
        prefs.edit().putInt(keys[index], width).apply()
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
            .setPositiveButton("Aplicar") { _, _ -> resize(index, 48 + slider.progress) }
            .setNeutralButton("Padrão") { _, _ -> resize(index, defaults[index]) }
            .setNegativeButton("Cancelar", null).show()
    }
    label(nextCell, "Próximo", 12f, true)
    label(nextCell, "—", 14f)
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
    val blank = Choice("", "Selecione")
    val pipe = picker(pipeCell, "Duto", listOf(blank) + options("pipelines") { it.optString("consoleId") == activeConsole }, compact = true)
    val levels = listOf("Baixa", "Normal", "Alta", "Crítica", "Urgente")
    val priority = picker(priorityCell, "Prioridade", levels.map { Choice(it, it) }, "Normal", compact = true)
    var whenAt = LocalDateTime.now().plusMinutes(30).withSecond(0).withNano(0)
    val format = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
    label(dateCell, "Data e hora", 14f, true)
    lateinit var dateButton: android.widget.Button
    dateButton = button(dateCell, whenAt.format(format)) {
        DatePickerDialog(this, { _, y, m, d ->
            TimePickerDialog(this, { _, h, min ->
                whenAt = LocalDateTime.of(y, m + 1, d, h, min)
                dateButton.text = whenAt.format(format)
                dateButton.contentDescription = dateButton.text
                changed()
            }, whenAt.hour, whenAt.minute, true).show()
        }, whenAt.year, whenAt.monthValue - 1, whenAt.dayOfMonth).show()
    }
    val kinds = listOf("Interface", "Máx", "Mín", "Fim", "Início", "Corte Lógico")
    val event = picker(eventCell, "Evento", listOf(blank) + kinds.map { Choice(it, it) }, compact = true)
    lateinit var unit: Picker
    var links = emptySet<String>()
    var objectValue: () -> String = { "" }
    var tank: Picker? = null
    fun renderObject() {
        objectCell.removeAllViews()
        tank = null
        objectValue = { "" }
        if (unit.value.isBlank() || event.value.isBlank()) {
            label(objectCell, "Objeto", 14f, true)
            compact(objectCell)
            return
        }
        when (event.value) {
            "Máx", "Mín" -> {
                val tags = options("equipmentTags") { it.optString("uoId") == unit.value && it.optString("tag").startsWith("TQ", true) }
                val selected = picker(objectCell, "Objeto", listOf(blank) + tags, compact = true)
                selected.onChange { changed() }
                tank = selected
                objectValue = { tags.firstOrNull { it.id == selected.value }?.title ?: error("Selecione um TQ da UO.") }
            }
            "Interface" -> {
                val name = pipe.options.first { it.id == pipe.value }.title.trim().uppercase()
                val products = productsByPipe[name]?.split(" ").orEmpty()
                val selected = picker(objectCell, "Objeto", listOf(blank) + products.map { Choice(it, it) }, compact = true)
                selected.onChange { changed() }
                objectValue = { selected.value.ifBlank { error("Selecione um produto do duto.") } }
            }
            "Corte Lógico" -> {
                val cbis = rows("operationalUnits").filter { it.optString("id") in links && it.optString("id") != unit.value && !it.isNull("cbi") }
                    .map { it.optString("cbi").trim() }.filter { it.isNotEmpty() }.distinct()
                val prefix = cbis.singleOrNull()?.plus("//").orEmpty()
                val field = input(objectCell, if (prefix.isEmpty()) "Objeto" else "Objeto · " + prefix)
                if (prefix.isNotEmpty()) field.filters = arrayOf(InputFilter.LengthFilter(4))
                field.addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { changed() }
                    override fun afterTextChanged(s: android.text.Editable?) {}
                })
                objectValue = { (prefix + field.text.toString().trim()).ifBlank { error("Informe o objeto do corte lógico.") } }
            }
            else -> label(objectCell, "Objeto", 14f, true)
        }
        compact(objectCell)
    }
    fun renderUnits() {
        links = rows("pipelineOperationalUnits").filter { it.optString("pipelineId") == pipe.value && it.optBoolean("active", true) }.map { it.optString("uoId") }.toSet()
        unitCell.removeAllViews()
        unit = picker(unitCell, "UO", listOf(blank) + options("operationalUnits") { it.optString("id") in links }, compact = true)
        compact(unitCell)
        unit.onChange { renderObject(); changed() }
        renderObject()
    }
    listOf(pipeCell, dateCell, eventCell, priorityCell, nextCell).forEach(::compact)
    renderUnits()
    pipe.onChange { renderUnits(); changed() }
    event.onChange { renderObject(); changed() }
    priority.onChange { changed() }
    val dialog = AlertDialog.Builder(this).setView(root).create()
    val footer = column(root, 12)
    val status = label(footer, "Linha em preenchimento", 12f, muted = true)
    var currentId = ""
    var lastRecord = ""
    val handler = android.os.Handler(android.os.Looper.getMainLooper())
    fun refreshLines() {
        savedLines.removeAllViews()
        val pending = service.rows("events").filter { it.optBoolean("active", true) && it.optString("status") == "pendente" && it.optString("consoleId") == activeConsole && it.optString("id") != currentId }
        pending.sortedBy { java.time.Instant.parse(it.getString("scheduledAt")) }.forEach { e ->
            val item = row(savedLines)
            val description = e.optString("description").split(" · ", limit = 2)
            val fields = listOf(name("pipelines", e.optString("pipelineId")), LocalDateTime.parse(e.getString("scheduledDate")+"T"+e.getString("scheduledTime")).format(format), name("operationalUnits", e.optString("uoId")), description.first(), description.getOrElse(1) { "—" }, "—", e.optString("priority"))
            fields.zip(widths).forEach { (text, width) ->
                val v = label(item, text, 13f)
                v.setPadding(dp(5), dp(4), dp(3), dp(4))
                v.layoutParams = LinearLayout.LayoutParams(dp(width), -2)
            }
        }
    }
    fun record(): JSONObject {
        require(pipe.value.isNotEmpty() && unit.value.isNotEmpty() && event.value.isNotEmpty()) { "Selecione duto, UO e evento." }
        val obj = objectValue()
        val record = JSONObject().put("consoleId", activeConsole).put("pipelineId", pipe.value).put("uoId", unit.value)
            .put("scheduledDate", whenAt.toLocalDate().toString()).put("scheduledTime", whenAt.format(DateTimeFormatter.ofPattern("HH:mm")))
            .put("description", listOf(event.value, obj).filter { it.isNotBlank() }.joinToString(" · ")).put("priority", priority.value).put("hasAlarm", true).put("useDefaultAlarmSettings", true)
        tank?.let { selected ->
            val tag = rows("equipmentTags").first { it.optString("id") == selected.value }
            record.put("tagId", selected.value).put("equipmentTypeId", tag.getString("equipmentTypeId"))
        }
        return record
    }
    fun save(checked: Boolean): Boolean {
        val row = try { record() } catch (e: IllegalStateException) {
            status.text = e.message; return false
        } catch (e: IllegalArgumentException) {
            status.text = if (checked) e.message else "Linha em preenchimento"; return false
        }
        val signature = row.toString()
        if (signature != lastRecord) {
            if (currentId.isNotBlank()) row.put("id", currentId)
            currentId = service.saveEvent(row).getString("id")
            lastRecord = signature
        }
        status.text = "Linha salva"
        return true
    }
    val autosave = Runnable { safe { save(false) } }
    changed = { handler.removeCallbacks(autosave); handler.postDelayed(autosave, 450) }
    refreshLines()
    button(body, "+ Inserir registro", true) {
        handler.removeCallbacks(autosave)
        if (save(true)) {
            currentId = ""; lastRecord = ""
            event.spinner.setSelection(0)
            renderObject()
            refreshLines()
            status.text = "Nova linha · escolha o evento"
            event.spinner.requestFocus()
        }
    }
    button(footer, "Concluir") {
        handler.removeCallbacks(autosave)
        if (event.value.isBlank() || save(true)) dialog.dismiss()
    }
    dialog.setOnDismissListener {
        handler.removeCallbacks(autosave)
        safe { save(false); render() }
    }
    dialog.show()
    dialog.window?.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
}
