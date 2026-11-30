package br.com.livrodeprevisoes.app

import android.app.AlertDialog
import android.widget.ScrollView
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal val objectModes = listOf("Nenhum", "Produto", "TQ", "CBI", "Texto")
internal val nextModes = listOf("Nenhum", "Produto", "Outro TQ", "Texto")
internal data class ForecastRule(val id:String, val name:String, val obj:String, val next:String,
    val requireObj:Boolean, val requireNext:Boolean, val autoProduct:Boolean, val endings:String) {
    fun json() = JSONObject().put("id",id).put("name",name).put("obj",obj).put("next",next)
        .put("requireObj",requireObj).put("requireNext",requireNext).put("autoProduct",autoProduct).put("endings",endings)
}
internal fun MainActivity.forecastRules():List<ForecastRule> {
    val a=service.settings().optJSONArray("forecastRules")
    if(a==null) return listOf("Interface","Máx","Mín","Fim","Início","Corte Lógico").map {
        val tank=it=="Máx" || it=="Mín"
        ForecastRule(it,it,if(tank) "TQ" else if(it=="Corte Lógico") "CBI" else "Produto",
            if(tank) "Outro TQ" else if(it=="Fim") "Produto" else "Nenhum",true,tank,it=="Início",if(tank) "Fim, Interromper" else "")
    }
    return (0 until a.length()).map { i -> val r=a.getJSONObject(i)
        ForecastRule(r.getString("id"),r.getString("name"),r.getString("obj"),r.getString("next"),r.getBoolean("requireObj"),r.getBoolean("requireNext"),r.getBoolean("autoProduct"),r.optString("endings")) }
}
fun MainActivity.ruleScreen() {
    heading(page,"Regramento")
    val rules=forecastRules().toMutableList()
    fun persist(){ service.saveSettings(service.settings().put("forecastRules",JSONArray().apply {rules.forEach {put(it.json())}}));render() }
    fun edit(old:ForecastRule?) {
        val panel=column(padding=16)
        val title=input(panel,"Evento",old?.name.orEmpty())
        val obj=picker(panel,"Origem de Objeto",objectModes.map{Choice(it,it)},old?.obj?:"Produto")
        val next=picker(panel,"Origem de Próximo",nextModes.map{Choice(it,it)},old?.next?:"Nenhum")
        val needed=toggle(panel,"Exigir Objeto para completar",old?.requireObj?:true)
        val nextNeeded=toggle(panel,"Exigir Próximo para completar",old?.requireNext?:false)
        val automatic=toggle(panel,"Selecionar produto único em Objeto",old?.autoProduct?:false)
        val extras=input(panel,"Opções adicionais de Próximo, separadas por vírgula",old?.endings.orEmpty())
        val dialog=AlertDialog.Builder(this).setTitle(if(old==null)"Nova regra" else "Editar regra").setView(ScrollView(this).apply{addView(panel)}).setPositiveButton("Salvar",null).setNegativeButton("Cancelar",null).create()
        dialog.show()
        dialog.getButton(-1).setOnClickListener {safe {
            val n=title.text.toString().trim()
            require(n.isNotEmpty() && rules.none{it.id!=old?.id && it.name.equals(n,true)}){"Informe um nome de evento único."}
            val r=ForecastRule(old?.id?:UUID.randomUUID().toString(),n,obj.value,next.value,obj.value!="Nenhum"&&needed.isChecked,next.value!="Nenhum"&&nextNeeded.isChecked,automatic.isChecked,extras.text.toString())
            if(old==null) rules.add(r) else rules[rules.indexOf(old)]=r
            persist();dialog.dismiss()
        }}
    }
    button(page,"Criar regra",true){edit(null)}
    rules.forEach { r-> val box=card(page);label(box,r.name,18f,true)
        label(box,"Objeto: ${r.obj} · Próximo: ${r.next}")
        button(box,"Consultar / editar"){edit(r)}
        button(box,"Excluir regra"){confirm("Excluir ${r.name}?","A exclusão vale para os próximos lançamentos.","Excluir"){rules.remove(r);persist()}}
    }
}
