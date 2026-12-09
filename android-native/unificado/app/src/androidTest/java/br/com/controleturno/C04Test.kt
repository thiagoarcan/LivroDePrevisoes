package br.com.controleturno

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File
import java.time.LocalDateTime
import java.time.YearMonth
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

class C04Test {
    @Test fun suggestedNameMatchesOriginalPatternAndKeepsProfileDataInOneFilename() {
        val profile = JSONObject().put("key", "op42").put("name", "João Silva")
        val data = JSONObject().put("profile", profile)
        val month = YearMonth.of(2027, 3)
        assertEquals("C04 - CNCL_OCORRENCIA_DE_PONTO_MARÇO_2027_OP42 - JOÃO SILVA.xlsx", C04.fileName(data, month))
        profile.put("name", "João / Silva : De?Souza")
        assertEquals("C04 - CNCL_OCORRENCIA_DE_PONTO_MARÇO_2027_OP42 - JOÃO SILVA DE SOUZA.xlsx", C04.fileName(data, month))
        for ((value, expected) in listOf("C7" to "C07", "04" to "C04", "C16" to "C16")) {
            profile.put("console", value)
            assertEquals(expected, C04.consoleId(data))
            assertTrue(C04.fileName(data, month).startsWith("$expected - CNCL_"))
        }
        profile.put("name", "Í".repeat(280))
        val longName = C04.fileName(data, month)
        assertTrue(longName.toByteArray(Charsets.UTF_8).size <= 255)
        assertFalse(longName.contains('\uFFFD'))
        assertTrue(longName.endsWith(".xlsx"))
    }

    @Test fun februaryExportPreservesFormAndUsesEngineValues() {
        val ctx = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val assets = File(ctx.cacheDir, "c04-modelo").apply { mkdirs() }
        for (name in listOf("cycle.json","c04.xlsx")) ctx.assets.open(name).use { input ->
            File(assets,name).outputStream().use { output -> input.copyTo(output) }
        }
        val engine = Engine(JSONObject(File(assets, "cycle.json").readText()))
        val data = JSONObject().apply {
            put("profile", JSONObject().put("name", "Teste <A&B>").put("key", "T000")
                .put("registration", "0012").put("console", "04").put("group", 2))
            put("groups", JSONArray().put(JSONObject().put("date", "2028-02-02").put("group", 4)))
            put("overrides", JSONObject().put("2028-02-01", 19).put("2028-02-02", 0).put("2028-02-04", 7).put("2028-02-05", 0))
            put("records", JSONObject().put("2028-02-01", JSONObject()
                .put("entry", "2028-02-01T19:10").put("exit", "2028-02-02T07:30")
                .put("bank", 5).put("hett", 7).put("just", 11).put("console", "CSO").put("note", "=1+1 & <texto>"))
                .put("2028-02-02", JSONObject().put("shift", 8).put("entry", "2028-02-02T09:15").put("exit", "2028-02-02T17:45")))
            put("vacations", JSONArray().put(JSONObject().put("start", "2028-02-03").put("end", "2028-02-03")))
        }
        val month = YearMonth.of(2028, 2)
        val days = (1..month.lengthOfMonth()).map { engine.day(data, month.atDay(it), LocalDateTime.parse("2028-02-05T01:00")) }
        val file = File(ctx.cacheDir, C04.fileName(data, month))
        requireNotNull(file.parentFile).mkdirs()
        val template = File(assets, "c04.xlsx")
        template.inputStream().use { input -> file.outputStream().use { output -> C04.write(input, data, month, days, output) } }
        ZipFile(template).use { original -> ZipFile(file).use { exported ->
            val sheetPath = "xl/worksheets/sheet1.xml"
            for (part in original.entries()) {
                if (part.name != sheetPath) assertArrayEquals(part.name, original.getInputStream(part).readBytes(),
                    exported.getInputStream(exported.getEntry(part.name)).readBytes())
            }
            val sheet = exported.getInputStream(exported.getEntry(sheetPath)).use {
                DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(it)
            }
            val cells = sheet.cells()
            fun number(ref: String) = cells.getValue(ref).getElementsByTagName("v").item(0).textContent.toDouble()
            fun minutes(ref: String) = number(ref) * 1440.0
            assertEquals("FEVEREIRO", cells.getValue("J5").textContent)
            assertEquals("Teste <A&B>", cells.getValue("W5").textContent)
            assertEquals("0012", cells.getValue("AE5").textContent)
            assertEquals(740.0, minutes("Z11"), 1e-7)
            for (column in listOf("AI", "AL", "AR", "AS", "AT", "AU", "AV", "AW")) {
                for (row in 11..101 step 3) assertEquals("", cells.getValue("$column$row").textContent)
            }
            for (ref in listOf("AI106", "AL106")) assertEquals("", cells.getValue(ref).textContent)
            assertEquals("2", cells.getValue("K11").textContent)
            assertEquals("4", cells.getValue("K14").textContent)
            assertEquals("CSO", cells.getValue("Q11").textContent)
            assertEquals("04", cells.getValue("Q14").textContent)
            assertEquals("", cells.getValue("Q23").textContent)
            assertEquals("Administrativo", cells.getValue("N14").textContent)
            assertEquals(555.0, minutes("E14"), 1e-7)
            assertEquals(1065.0, minutes("H14"), 1e-7)
            assertEquals(510.0, minutes("Z14"), 1e-7)
            assertEquals(1150.0, minutes("E11"), 1e-7)
            assertEquals(450.0, minutes("H11"), 1e-7)
            assertTrue(cells.getValue("AC11").textContent.contains("Extra 0:25"))
            assertTrue(cells.getValue("AC11").textContent.contains("Falta 0:10"))
            assertTrue(cells.getValue("AC11").textContent.contains("=1+1 & <texto>"))
            assertTrue(cells.getValue("AC20").textContent.contains("pres."))
            assertEquals("FE", cells.getValue("T17").textContent)
            assertEquals("Previsão", cells.getValue("AC95").textContent.substringBefore(" · "))
            assertEquals("", cells.getValue("B98").textContent)
            assertEquals("", cells.getValue("B101").textContent)
            assertEquals(days.sumOf { it.worked }.toDouble(), minutes("Z106"), 1e-7)
            assertEquals("SUM(Z11:Z101)", cells.getValue("Z106").getElementsByTagName("f").item(0).textContent)
            assertFalse(sheet.documentElement.textContent.contains("#REF!"))
        } }
    }

    private fun Document.cells(): Map<String, Element> {
        val all = getElementsByTagName("c")
        return (0 until all.length).map { all.item(it) as Element }.associateBy { it.getAttribute("r") }
    }
}
