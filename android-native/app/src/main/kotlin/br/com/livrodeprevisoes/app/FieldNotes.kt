package br.com.livrodeprevisoes.app

import android.app.AlertDialog
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.widget.*
import java.util.WeakHashMap

/** Developer annotations are local and never enter a prediction or an alarm. */
internal class FieldNotes(private val activity: MainActivity) {
    private var enabled=false
    private val wired=WeakHashMap<View,Boolean>()
    private var editor:AlertDialog?=null
    fun toggle(){
        enabled=!enabled
        if(!enabled){activity.recreate();return}
        activity.notice("Comentários locais ativos. Mantenha um campo pressionado.")
        scan()
    }
    fun scan(){
        if(!enabled || editor?.isShowing==true)return
        val roots=if(Build.VERSION.SDK_INT>=29)android.view.inspector.WindowInspector.getGlobalWindowViews() else listOf(activity.window.decorView)
        roots.forEach{visit(it,it,"")}
    }
    private fun visit(view:View,root:View,path:String){
        if(view is AbsListView)return // Dropdown choices delegate taps to the list; annotate their field instead.
        if(view is ViewGroup && view !is Spinner){
            for(i in 0 until view.childCount)visit(view.getChildAt(i),root,"$path/$i")
        }
        if(view !is TextView && view !is Spinner && view !is SeekBar && !view.isClickable)return
        if(view.tag=="developer-entry" || wired.containsKey(view))return
        wired[view]=true
        view.setOnLongClickListener{
            val caption=(view.parent as? ViewGroup)?.let{parent->
                (0 until parent.childCount).map{parent.getChildAt(it)}.filterIsInstance<TextView>()
                    .firstOrNull{view.id!=View.NO_ID && it.labelFor==view.id}?.text?.toString()
            }
            val name=caption?:view.contentDescription?.toString()?:((view as? TextView)?.takeUnless{it is EditText}?.text?.toString())?:view.javaClass.simpleName
            val key=activity.screen+"|"+(root!==activity.window.decorView)+"|"+path+"|"+(caption?:view.javaClass.simpleName)
            val prefs=activity.getSharedPreferences("local_field_comments",0)
            val input=EditText(activity).apply{setText(prefs.getString(key,""));hint="Comentário para o desenvolvedor"}
            editor=AlertDialog.Builder(activity).setTitle(name).setView(input).setNegativeButton("Cancelar",null)
                .setPositiveButton("Salvar"){_,_->prefs.edit().putString(key,input.text.toString()).apply()}
                .setNeutralButton("Apagar"){_,_->prefs.edit().remove(key).apply()}.show()
            true
        }
    }
}
