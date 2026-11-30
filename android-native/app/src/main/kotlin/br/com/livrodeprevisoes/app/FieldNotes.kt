package br.com.livrodeprevisoes.app

import android.app.AlertDialog
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.widget.*
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import java.util.WeakHashMap

internal data class FieldDestination(val key: String, val name: String)

internal class FieldNotes(private val activity: MainActivity) {
    private val records = activity.getSharedPreferences("field_comment_records", 0)
    private val legacy = activity.getSharedPreferences("local_field_comments", 0)
    private val wired = WeakHashMap<View, Boolean>()
    private var enabled = false
    private var editor: AlertDialog? = null
    private fun read(key: String) = records.getString(key, null)?.let { JSONObject(it) }
    private fun time(ms: Long) = DateFormat.getDateTimeInstance().format(Date(ms))
    private fun title(screen: String) = MainActivity.destinations.firstOrNull { it.first == screen }?.second ?: screen

    fun toggle() {
        val actions = arrayOf(if (enabled) "Desativar comentários nos campos" else "Comentar um campo", "Consultar meus comentários", "Registrar revisão no aparelho")
        editor = AlertDialog.Builder(activity).setTitle("Comentários locais").setItems(actions) { _, index ->
            when (index) {
                0 -> {
                    enabled = !enabled
                    if (enabled) activity.notice("Mantenha pressionado o campo que deseja comentar.") else activity.recreate()
                }
                1 -> inbox(false)
                2 -> inbox(true)
            }
        }.show()
    }

    private fun inbox(review: Boolean) {
        val keys = records.all.keys.sortedByDescending { read(it)?.optLong("updated") }
        val old = legacy.all.keys.sorted()
        val labels = keys.map { key -> read(key)!!.let { "${it.getString("state")} · ${it.getString("destination")}" } } +
            old.map { "Anterior · destino a confirmar · " + title(it.substringBefore('|')) }
        val dialog = AlertDialog.Builder(activity).setTitle(if (review) "Revisar comentários" else "Meus comentários")
        if (labels.isEmpty()) dialog.setMessage("Nenhum comentário neste aparelho.")
        else dialog.setItems(labels.toTypedArray()) { _, i ->
            if (i < keys.size) details(keys[i], review)
            else {
                val key = old[i - keys.size]
                val field = EditText(activity).apply { setText(legacy.getString(key, "")) }
                editor = AlertDialog.Builder(activity).setTitle("Comentário anterior").setMessage("Referência original: $key").setView(field)
                    .setPositiveButton("Salvar edição") { _, _ -> legacy.edit().putString(key, field.text.toString()).apply() }
                    .setNegativeButton("Voltar") { _, _ -> inbox(review) }.show()
            }
        }
        editor = dialog.setNegativeButton("Fechar", null).show()
    }

    private fun details(key: String, review: Boolean) {
        val r = read(key) ?: return
        val message = buildString {
            append(r.getString("body")).append("\n\nEstado: ").append(r.getString("state"))
            append("\nAtualizado em ").append(time(r.getLong("updated")))
            if (r.has("readAt")) append("\nLeitura registrada em ").append(time(r.getLong("readAt")))
            if (r.has("doneAt")) append("\nExecução registrada em ").append(time(r.getLong("doneAt")))
            if (r.optString("result").isNotBlank()) append("\nResultado: ").append(r.getString("result"))
        }
        val dialog = AlertDialog.Builder(activity).setTitle(r.getString("destination")).setMessage(message)
            .setNegativeButton("Voltar") { _, _ -> inbox(review) }
            .setNeutralButton("Editar") { _, _ -> edit(FieldDestination(key,r.getString("destination"))) }
        if (review && r.getString("state") == "Aguardando leitura") dialog.setPositiveButton("Marcar como lido") { _, _ ->
            r.put("state","Lido").put("readAt",System.currentTimeMillis()); records.edit().putString(key,r.toString()).apply(); details(key,true)
        } else if (review && r.getString("state") == "Lido") dialog.setPositiveButton("Registrar execução") { _, _ ->
            val input = EditText(activity).apply { hint = "Descreva a alteração realizada" }
            val finish = AlertDialog.Builder(activity).setTitle("Registrar execução").setView(input)
                .setPositiveButton("Confirmar",null).setNegativeButton("Cancelar",null).create()
            editor = finish; finish.show()
            finish.getButton(-1).setOnClickListener {
                val result = input.text.toString().trim()
                if (result.isBlank()) input.error = "Informe o resultado."
                else { r.put("state","Executado").put("doneAt",System.currentTimeMillis()).put("result",result)
                    records.edit().putString(key,r.toString()).apply(); finish.dismiss(); details(key,true) }
            }
        }
        editor = dialog.show()
    }

    private fun edit(dest: FieldDestination, previousKey: String? = null) {
        val existing = read(dest.key)
        val old = previousKey?.let { legacy.getString(it,null) }
        val input = EditText(activity).apply { setText(existing?.optString("body") ?: old.orEmpty()); hint = "Seu comentário" }
        val dialog = AlertDialog.Builder(activity).setTitle(dest.name)
            .setMessage(if(old!=null && existing==null) "Confira o destino acima antes de associar o comentário anterior." else "Destino do comentário")
            .setView(input).setNegativeButton("Cancelar",null).setPositiveButton("Salvar",null)
        if(existing!=null) dialog.setNeutralButton("Apagar") { _,_ ->
            editor=AlertDialog.Builder(activity).setTitle("Apagar comentário?").setMessage(dest.name).setPositiveButton("Apagar"){_,_->records.edit().remove(dest.key).apply()}.setNegativeButton("Cancelar",null).show()
        }
        val form = dialog.create(); editor=form; form.show()
        form.getButton(-1).setOnClickListener {
            val text = input.text.toString().trim()
            if(text.isBlank()){input.error="Escreva um comentário.";return@setOnClickListener}
            if(existing?.optString("body")!=text) {
                val record=JSONObject().put("destination",dest.name).put("body",text).put("updated",System.currentTimeMillis()).put("state","Aguardando leitura")
                records.edit().putString(dest.key,record.toString()).apply()
                if(existing==null && old!=null) legacy.edit().remove(previousKey).apply()
            }
            form.dismiss();details(dest.key,false)
        }
    }

    fun scan() {
        if (!enabled || editor?.isShowing==true) return
        val roots=if(Build.VERSION.SDK_INT>=29) android.view.inspector.WindowInspector.getGlobalWindowViews() else listOf(activity.window.decorView)
        roots.forEach { visit(it,it,"") }
    }
    private fun visit(view:View,root:View,path:String) {
        if(view is AbsListView)return
        if(view is ViewGroup && view !is Spinner) for(i in 0 until view.childCount) visit(view.getChildAt(i),root,"$path/$i")
        if(view !is TextView && view !is Spinner && view !is SeekBar && !view.isClickable)return
        if(view.tag=="developer-entry" || wired.containsKey(view))return
        wired[view]=true
        view.setOnLongClickListener {
            val caption=(view.parent as? ViewGroup)?.let { parent ->
                (0 until parent.childCount).map{parent.getChildAt(it)}.filterIsInstance<TextView>().firstOrNull{view.id!=View.NO_ID && it.labelFor==view.id}?.text?.toString()
            }
            val name=caption ?: view.contentDescription?.toString() ?: (view as? TextView)?.takeUnless{it is EditText}?.text?.toString() ?: view.javaClass.simpleName
            val oldKey=activity.screen+"|"+(root!==activity.window.decorView)+"|"+path+"|"+(caption?:view.javaClass.simpleName)
            val dest=view.tag as? FieldDestination ?: FieldDestination("$oldKey|$name",title(activity.screen)+" › "+name)
            if(read(dest.key)!=null) details(dest.key,false) else edit(dest,oldKey)
            true
        }
    }
}
