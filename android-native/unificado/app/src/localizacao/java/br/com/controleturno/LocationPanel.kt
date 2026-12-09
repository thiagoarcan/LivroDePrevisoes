package br.com.controleturno

import android.Manifest
import android.content.Intent
import android.location.*
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.material3.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay

@Composable internal fun LocationPanel(store:Store) {
    val ctx=LocalContext.current
    val config=remember(store.locationRevision) {store.data.obj("workplace")}
    var capturing by remember {mutableStateOf(false)}
    var message by remember {mutableStateOf("")}
    fun save(change:()->Unit):Boolean = runCatching {
        change();store.save("Configuração da localização");store.locationChanged()
    }.onFailure {message=it.localizedMessage ?: "Falha ao salvar."}.isSuccess
    fun start() {
        runCatching {ctx.startForegroundService(Intent(ctx,WorkplaceService::class.java))}
            .onFailure {message="Não foi possível iniciar a marcação. Verifique as permissões."}
    }
    var request by remember {mutableStateOf("")}
    fun proceed(){
        if(request=="capture") capturing=true
        else if(save {config.put("enabled",true)}) start()
    }
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if(ctx.precise()) proceed() else message="Permita localização precisa durante o uso para registrar o ponto."
    }
    fun authorize(action:String) {
        request=action
        if(ctx.precise()) proceed() else launcher.launch(buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION);add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if(Build.VERSION.SDK_INT>=33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray())
    }
    DisposableEffect(capturing) {
        val manager=ctx.getSystemService(LocationManager::class.java)
        val listener=object:FixListener {
            override fun onLocationChanged(location:Location) {
                if(capturing && location.usable(40.0)) {
                    capturing=false
                    if(save {config.put("lat",location.latitude).put("lon",location.longitude)})
                        message="Referência salva com precisão de ${location.accuracy.toInt()} m."
                }
            }
        }
        if(capturing) runCatching {
            check(manager.getProviders(true).any {it=="gps" || it=="network"}) {"Ative a localização do aparelho."}
            manager.listen(listener)
        }.onFailure {capturing=false;message=it.localizedMessage ?: "Localização indisponível."}
        onDispose {manager.removeUpdates(listener)}
    }
    LaunchedEffect(capturing) {if(capturing){delay(60_000);capturing=false;message="Sem posição precisa. Tente próximo à entrada da empresa."}}
    Panel {
        SectionTitle("Ponto por localização")
        Hint("Na empresa, marque o local de referência. A marcação usa a localização enquanto o monitor está ativo, inclusive com a tela apagada.")
        val enabled=config.optBoolean("enabled")
        val open=config.optString("open")
        if(config.has("lat")) Hint("Referência cadastrada · %.5f, %.5f".format(config.optDouble("lat"),config.optDouble("lon")))
        Button(enabled=!enabled && !capturing,onClick={authorize("capture")}) {Text(if(capturing) "Obtendo localização…" else "Marcar localização da empresa")}
        Choice("Raio da empresa",config.optInt("radius",150).toString(),listOf(75,150,250,500).map {it.toString() to "$it m"}) {r->
            if(!enabled) save {config.put("radius",r.toInt())} else message="Pause a marcação para alterar o raio."
        }
        Choice("Apuração das jornadas automáticas",config.optString("mode","span"),
            listOf("span" to "Primeira entrada e última saída","periods" to "Somar períodos dentro da empresa")) { save {config.put("mode",it)} }
        Hint("A regra selecionada recalcula o histórico GPS. Entrada ou saída corrigida manualmente tem prioridade.")
        if(open.isNotBlank()) Hint("Jornada aberta desde $open")
        if(enabled) {
            TextButton(onClick={authorize("start")}) {Text("Retomar monitor após reinício")}
            OutlinedButton(onClick={
                if(save {
                    if(open.isNotBlank()) recordBoundary(store.data,Engine(ctx),false,java.time.LocalDateTime.now().withNano(0))
                    config.put("enabled",false)
                }) ctx.stopService(Intent(ctx,WorkplaceService::class.java))
            }) {Text(if(open.isBlank()) "Pausar marcação" else "Registrar saída agora e pausar")}
        } else Button(enabled=config.has("lat") && store.data.optJSONObject("profile")?.has("group")==true,onClick={authorize("start")}) {Text("Ativar marcação automática")}
        if(message.isNotBlank()) Hint(message)
    }
}
