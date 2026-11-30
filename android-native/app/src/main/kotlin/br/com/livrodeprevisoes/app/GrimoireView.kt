package br.com.livrodeprevisoes.app

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import kotlin.math.*

/** A bound volume viewed from above. Each strip has a different surface normal as the sheet curls. */
class GrimoireView(context: Context) : View(context) {
    companion object { private var parchment: Bitmap? = null }
    private val page = parchment ?: BitmapFactory.decodeResource(resources,
        resources.getIdentifier("grimoire_page","drawable",context.packageName)).also { parchment=it }
    private val brush=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val strips=24
    private val verts=FloatArray((strips+1)*4)
    private val colors=IntArray((strips+1)*2)
    private val path=Path()
    private val epoch=SystemClock.uptimeMillis()
    init { importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO }
    private fun volume(c:Canvas,side:Int,offset:Float,color:Int){
        path.reset();path.moveTo(50f,23f+offset)
        path.quadTo(50f+side*18,16f+offset,50f+side*41,20f+offset)
        path.lineTo(50f+side*46,72f+offset)
        path.quadTo(50f+side*19,68f+offset,50f,77f+offset);path.close()
        brush.color=color;c.drawPath(path,brush)
    }
    private fun sheet(c:Canvas,progress:Float,reverse:Boolean=false) {
        val phase=PI*progress
        for(j in 0..1) for(i in 0..strips){
            val u=i.toDouble()/strips
            val angle=phase + .52*sin(phase)*u
            val lift=sin(angle)*u
            val k=j*(strips+1)+(if(reverse) strips-i else i)
            verts[2*k]=(50+u*cos(angle)*(41+5*j)+lift*2).toFloat()
            verts[2*k+1]=(23+54*j - 4*u-2.8*sin(PI*u)-lift*(21+5*j)).toFloat()
            val light=(.83+.17*sin(u*PI/2)-.16*sin(angle)*cos(u*PI)).coerceIn(.55,1.0)
            val g=(255*light).toInt()
            colors[k]=Color.rgb(g,g,g)
        }
        brush.color=Color.WHITE
        c.drawBitmapMesh(page,strips,1,verts,0,colors,0,brush)
    }
    override fun onDraw(c: Canvas){
        val scale=min(width,height)/100f
        c.save();c.translate((width-scale*100)/2,(height-scale*100)/2);c.scale(scale,scale)
        for(side in listOf(-1,1)){
            volume(c,side,6f,0xff45251f.toInt())
            volume(c,side,4.6f,0xff986e3b.toInt())
            volume(c,side,3.4f,0xffdbc092.toInt())
            volume(c,side,2.4f,0xffa78753.toInt())
            volume(c,side,1.5f,0xffead0a2.toInt())
        }
        sheet(c,1f,true);sheet(c,0f)
        val t=((SystemClock.uptimeMillis()-epoch)%2600L)/2600f
        val p=((t-.12f)/.76f).coerceIn(0f,1f)
        val eased=p*p*(3-2*p)
        if(p>0f && p<1f){
            val shade=sin(PI*p).toFloat()
            brush.color=Color.argb((55*shade).toInt(),55,32,13)
            c.drawOval(37f-15*p,26f,57f+16*(1-p),74f,brush)
            sheet(c,eased,eased>.5f)
        }
        c.restore()
        if(isShown && hasWindowFocus())postInvalidateDelayed(33L)
    }
    override fun onWindowFocusChanged(hasWindowFocus:Boolean){super.onWindowFocusChanged(hasWindowFocus);if(hasWindowFocus)invalidate()}
    override fun onVisibilityChanged(changedView:View,visibility:Int){super.onVisibilityChanged(changedView,visibility);if(visibility==VISIBLE)invalidate()}
}
