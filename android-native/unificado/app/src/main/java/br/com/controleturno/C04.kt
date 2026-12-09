package br.com.controleturno

import android.content.Context
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object C04 {
    private val portuguese = Locale.forLanguageTag("pt-BR")

    private fun monthName(month: YearMonth) =
        month.month.getDisplayName(TextStyle.FULL, portuguese).uppercase(portuguese)

    fun consoleId(data: JSONObject): String {
        val raw = data.optJSONObject("profile")?.optString("console").orEmpty().trim()
        val number = raw.uppercase(Locale.ROOT).removePrefix("C").toIntOrNull()
        return if (number != null && number in 1..16) "C%02d".format(Locale.ROOT, number) else "C04"
    }

    fun fileName(data: JSONObject, month: YearMonth): String {
        val profile = data.optJSONObject("profile")
        fun field(key: String): String = profile?.optString(key).orEmpty()
            .replace(Regex("""[\p{Cntrl}<>:"/\\|?*]+"""), " ")
            .replace(Regex("""\s+"""), " ").trim(' ', '.').uppercase(portuguese)
        val key = field("key")
        val name = field("name")
        val stem = buildString {
            append("${consoleId(data)} - CNCL_OCORRENCIA_DE_PONTO_${monthName(month)}_${month.year}")
            if (key.isNotEmpty()) append("_$key")
            if (name.isNotEmpty()) append(" - $name")
        }
        // Keep the full extension on providers that limit a UTF-8 filename to 255 bytes.
        val bytes = stem.toByteArray(Charsets.UTF_8)
        var length = minOf(bytes.size, 250)
        while (length < bytes.size && (bytes[length].toInt() and 0xC0) == 0x80) length--
        return String(bytes, 0, length, Charsets.UTF_8).trimEnd(' ', '.') + ".xlsx"
    }

    val codes = linkedMapOf(
        "FPA" to "Falta previamente avisada", "FNA" to "Falta não avisada",
        "APA" to "Atraso previamente avisado", "ANA" to "Atraso não avisado",
        "SCPA" to "Saída cedo previamente avisada", "SCNA" to "Saída cedo não avisada",
        "L" to "Ausência prevista em lei", "S" to "Serviço externo",
        "PT" to "Permuta", "HE" to "Hora extra", "HC" to "Horas a compensar",
        "CP" to "Compensação", "EM" to "Esquecimento de marcação",
        "EP" to "Exames periódicos", "AC" to "Atraso de condução da empresa",
        "FM" to "Falha na marcação", "LM" to "Licença médica", "CF" to "Cobre férias",
        "JUS" to "Justiça", "FE" to "Férias"
    )

    fun export(context: Context, data: JSONObject, month: YearMonth, output: OutputStream) {
        val engine = Engine(context)
        val now = LocalDateTime.now()
        val days = (1..month.lengthOfMonth()).map { engine.day(data, month.atDay(it), now) }
        context.assets.open("c04.xlsx").use { write(it, data, month, days, output) }
    }

    internal fun write(template: InputStream, data: JSONObject, month: YearMonth, days: List<Day>, output: OutputStream) {
        val profile = data.optJSONObject("profile") ?: JSONObject()
        val records = data.optJSONObject("records")
        val values = SheetValues()
        values.number("E5", month.year)
        values.text("J5", monthName(month))
        values.text("Q5", profile.optString("key"))
        values.text("W5", profile.optString("name"))
        values.text("AE5", profile.optString("registration"))

        for (day in days) {
            val row = 8 + 3 * day.date.dayOfMonth
            val record = records?.optJSONObject(day.date.toString()) ?: JSONObject()
            values.number("B$row", day.date.dayOfMonth)
            values.number("K$row", day.group)
            values.text("N$row", when (day.shift) {
                7 -> "07 x 19"
                19 -> "19 x 07"
                8 -> "Administrativo"
                else -> "FOLGA"
            })
            values.clock("E$row", day.entry)
            values.clock("H$row", day.exit)
            val console = record.optString("console").ifBlank {
                if (day.shift != 0) profile.optString("console") else ""
            }
            values.text("Q$row", console)
            values.text("T$row", day.code)
            values.text("W$row", day.reason.ifBlank { codes[day.code].orEmpty() })
            values.text("AO$row", record.optString("reviewer").ifBlank { profile.optString("reviewer") })
            if (!day.forecast) values.minutes("Z$row", day.worked)
            values.text("AC$row", buildList {
                add(day.status)
                if(record.has("visits")) add("GPS: " + visitText(record))
                if (day.forecast && day.shift == 0) add(day.label)
                if (day.entry != null) add("E " + if (day.assumedEntry) "pres." else "inf.")
                if (day.exit != null) add("S " + if (day.assumedExit) "pres." else "inf.")
                if (day.missing > 0) add("Falta ${duration(day.missing)}")
                if (day.extra > 0) add("Extra ${duration(day.extra)}")
                if (day.bank > 0) add("Crédito no banco ${duration(day.bank)}")
                if (day.bank < 0) add("Consumo do banco ${duration(-day.bank)}")
                if (record.optString("note").isNotBlank()) add(record.optString("note"))
            }.joinToString(" · "))
        }
        val counted = days.filterNot { it.forecast }
        values.total("Z", counted.sumOf { it.worked })
        values.text("E109", listOf(
            "HORAS = duração trabalhada apurada. E = entrada, S = saída, inf. = informada, pres. = presumida.",
            "Faltantes ${duration(counted.sumOf { it.missing })}   |   Extras ${duration(counted.sumOf { it.extra })}   |   Créditos ${duration(counted.sumOf { it.bank.coerceAtLeast(0) })}   |   Consumos ${duration(counted.sumOf { (-it.bank).coerceAtLeast(0) })}.",
            "Previstas na escala ${duration(days.sumOf { it.planned })}   |   Jornadas em previsão ${duration(days.filter { it.forecast || it.status == "Previsto" }.sumOf { it.planned })}."
        ).joinToString("\n"))
        ZipInputStream(template).use { input ->
            ZipOutputStream(output).use { zip ->
                while (true) {
                    val part = input.nextEntry ?: break
                    zip.putNextEntry(ZipEntry(part.name))
                    if (part.name == "xl/worksheets/sheet1.xml") {
                        val sheet = input.readBytes().toString(Charsets.UTF_8)
                        zip.write(values.applyTo(sheet).toByteArray(Charsets.UTF_8))
                    } else input.copyTo(zip)
                    zip.closeEntry()
                }
            }
        }
    }

    private fun duration(minutes: Int) = "%d:%02d".format(Locale.ROOT, minutes / 60, minutes % 60)

    // Only the bundled, sanitized worksheet is matched here. All other parts (including styles,
    // page settings and the code sheet) are copied verbatim. No input string becomes a formula.
    private class SheetValues {
        private val replacements = mutableMapOf<String, String>()

        fun number(ref: String, value: Number) { replacements[ref] = "><v>$value</v></c>" }
        fun minutes(ref: String, value: Int) = number(ref, value / 1440.0)
        fun clock(ref: String, value: LocalDateTime?) {
            if (value != null) number(ref, value.toLocalTime().toSecondOfDay() / 86400.0)
        }
        fun total(col: String, minutes: Int) {
            replacements[col + "106"] = "><f>SUM(${col}11:${col}101)</f><v>${minutes / 1440.0}</v></c>"
        }
        fun text(ref: String, value: String) {
            if (value.isEmpty()) return
            require(value.length <= 32767) { "Texto em $ref excede o limite de uma célula do Excel." }
            val escaped = literalEscape.replace(value) { "_x005F_" + it.value.drop(1) }
                .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            val clean = control.replace(escaped) { "_x%04X_".format(Locale.ROOT, it.value[0].code) }
            replacements[ref] = " t=\"inlineStr\"><is><t xml:space=\"preserve\">$clean</t></is></c>"
        }
        fun applyTo(xml: String): String {
            val result = cell.replace(xml) { match ->
                val ref = match.groupValues[1]
                val content = replacements.remove(ref)
                if (content == null) match.value else "<c r=\"$ref\"${match.groupValues[2]}$content"
            }
            check(replacements.isEmpty()) { "Campos ausentes no modelo C04: ${replacements.keys}." }
            return result
        }
        companion object {
            private val cell = Regex("""<c r="([A-Z]+[0-9]+)"( s="[0-9]+")?(?: [^>]*?)?(?:/>|>[\s\S]*?</c>)""")
            private val literalEscape = Regex("_x[0-9A-Fa-f]{4}_", RegexOption.IGNORE_CASE)
            private val control = Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\uFFFE\\uFFFF]")
        }
    }
}
