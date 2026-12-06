$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$outputDir = Join-Path $root 'output/interface-app'
New-Item -ItemType Directory -Path $outputDir -Force | Out-Null
$pages = Invoke-RestMethod 'http://localhost:9223/json/list'
$target = @($pages | Where-Object { $_.type -eq 'page' -and ($_.url -eq 'about:blank' -or $_.url -like '*interface-app.html') })[0]
if (-not $target) { throw 'Abra uma aba about:blank no navegador de teste na porta 9223.' }
$socket = New-Object System.Net.WebSockets.ClientWebSocket
$socket.ConnectAsync([uri]$target.webSocketDebuggerUrl, [Threading.CancellationToken]::None).GetAwaiter().GetResult() | Out-Null
$script:seq = 0
function Cdp($method, $params = @{}) {
    $script:seq++
    $requestId = $script:seq
    $json = @{ id = $requestId; method = $method; params = $params } | ConvertTo-Json -Depth 30 -Compress
    $bytes = [Text.Encoding]::UTF8.GetBytes($json)
    $socket.SendAsync([ArraySegment[byte]]::new($bytes), [Net.WebSockets.WebSocketMessageType]::Text, $true, [Threading.CancellationToken]::None).GetAwaiter().GetResult()
    while ($true) {
        $stream = New-Object IO.MemoryStream
        $buffer = New-Object byte[] 65536
        do {
            $cts = New-Object Threading.CancellationTokenSource 20000
            $part = $socket.ReceiveAsync([ArraySegment[byte]]::new($buffer), $cts.Token).GetAwaiter().GetResult()
            $cts.Dispose()
            $stream.Write($buffer, 0, $part.Count)
        } while (-not $part.EndOfMessage)
        $response = [Text.Encoding]::UTF8.GetString($stream.ToArray()) | ConvertFrom-Json
        $stream.Dispose()
        if ($response.id -eq $requestId) {
            if ($response.error) { throw ($response.error | ConvertTo-Json -Compress) }
            return $response.result
        }
    }
}
function Js($expression) {
    $result = Cdp 'Runtime.evaluate' @{ expression = $expression; returnByValue = $true; awaitPromise = $true }
    if ($result.exceptionDetails) { throw ($result.exceptionDetails | ConvertTo-Json -Depth 10 -Compress) }
    return $result.result.value
}
try {
    Cdp 'Page.enable' | Out-Null
    Cdp 'Emulation.setTimezoneOverride' @{ timezoneId = 'America/Sao_Paulo' } | Out-Null
    Cdp 'Emulation.setDeviceMetricsOverride' @{ width = 1440; height = 1000; deviceScaleFactor = 1; mobile = $false } | Out-Null
    $pageUri = ([uri](Join-Path $root 'interface-app.html')).AbsoluteUri
    Cdp 'Page.navigate' @{ url = $pageUri } | Out-Null
    $ready = Js 'new Promise((resolve,reject)=>{let n=0;const t=setInterval(()=>{if(document.querySelector("h1")){clearInterval(t);resolve(document.querySelector("h1").textContent)}else if(++n>100){clearInterval(t);reject(Error("A interface não iniciou"))}},50)})'
    Write-Output "Tela inicial: $ready"
    # The dedicated browser profile isolates these checks from the user's data.
    $checks = Js @'
(()=>{
const passed=[];const assert=(v,m)=>{if(!v)throw Error(m);passed.push(m)};
commit(defaults());screen='dashboard';detailId=null;render();
window.testErrors=[];window.addEventListener('error',e=>testErrors.push(e.message));
const click=a=>{const b=document.querySelector('[data-action="'+a+'"]');if(!b)throw Error('Botão ausente: '+a);b.click()};
const fill=(n,v,root=document)=>{const e=root.querySelector('[name="'+n+'"]');if(!e)throw Error('Campo ausente: '+n);e.value=v;e.dispatchEvent(new Event('change',{bubbles:true}))};
const submit=id=>document.querySelector(id).requestSubmit();
assert(document.querySelector('h1').textContent==='Painel operacional','Painel inicial sem erros');
assert(db.events.length===0,'Nenhuma previsão demonstrativa carregada automaticamente');
demo();assert(db.events.length===5,'Demonstração com cinco previsões');
for(const [id]of destinations){nav(id);assert(!!document.querySelector('h1'),'Área abre: '+id)}
nav('new');fill('consoleId',db.consoles[0].id);fill('pipelineId',db.pipelines[0].id);fill('uoId',db.operationalUnits[0].id);fill('typeId',db.equipmentTypes[0].id);fill('tagId',db.equipmentTags[0].id);
document.querySelector('[name=description]').value='Verificação interativa <script> de segurança';
document.querySelector('[name=notes]').value='Nota de teste';
submit('#event-form');const e=db.events.find(e=>e.description.startsWith('Verificação interativa'));
assert(!!e&&screen==='pending','Criar previsão com hierarquia operacional');
click('detail:'+e.id);assert(!document.querySelector('main script'),'Descrição exibida como texto seguro');
click('edit:'+e.id);document.querySelector('[name=notes]').value='Nota editada';submit('#event-form');
assert(db.events.find(x=>x.id===e.id).notes==='Nota editada','Editar previsão');
click('detail:'+e.id);click('complete:'+e.id);fill('note','Concluída durante verificação',document.querySelector('#modal'));submit('#dialog-form');
assert(db.events.find(x=>x.id===e.id).status==='completed','Concluir atividade');
click('detail:'+e.id);click('reopen:'+e.id);submit('#dialog-form');assert(db.events.find(x=>x.id===e.id).status==='pending','Reabrir com novo horário');
click('ack:'+e.id);submit('#dialog-form');assert(db.events.find(x=>x.id===e.id).alarmState==='acknowledged','Reconhecer alarme mantém previsão pendente');
click('snooze:'+e.id);fill('minutes','12',document.querySelector('#modal'));submit('#dialog-form');assert(db.events.find(x=>x.id===e.id).alarmState==='snoozed','Adiar alarme');
click('duplicate:'+e.id);document.querySelector('[name=description]').value='Previsão duplicada';submit('#event-form');assert(db.events.some(x=>x.description==='Previsão duplicada'),'Duplicar previsão');
nav('pending');document.querySelector('[name=search]').value='duplicada';document.querySelector('[name=search]').dispatchEvent(new Event('input',{bubbles:true}));assert(document.querySelectorAll('#results article').length===1,'Busca filtra resultados');
click('clearFilters');click('filters');fill('from','2099-01-01');fill('to','2099-01-02');submit('#filters');assert(document.querySelectorAll('#results article').length===0,'Filtro por data');click('clearFilters');
nav('registry');category='operationalUnits';render();click('record:new');fill('name','UO TESTE',document.querySelector('#modal'));submit('#dialog-form');assert(db.operationalUnits.some(x=>x.name==='UO TESTE'),'Adicionar cadastro');
const record=db.operationalUnits.find(x=>x.name==='UO TESTE');click('toggleRecord:'+record.id);submit('#dialog-form');assert(db.operationalUnits.find(x=>x.id===record.id).active===false,'Inativar cadastro');
category='pipelines';render();click('record:new');fill('name','DUTO SEM UOS',document.querySelector('#modal'));fill('consoleId',db.consoles[0].id,document.querySelector('#modal'));submit('#dialog-form');assert(document.querySelector('#dialog-error').textContent.includes('duas UOs'),'Duto exige pelo menos duas UOs');click('close');
nav('alerts');fill('operator','Operador de teste');submit('#settings-form');assert(db.settings.operator==='Operador de teste','Salvar preferências');click('testVisual');assert(document.querySelector('#modal').open,'Teste visual abre diálogo');click('close');
nav('colors');fill('theme','light');submit('#theme-form');assert(document.body.dataset.theme==='light','Aplicar tema claro');fill('theme','industrial');submit('#theme-form');assert(document.body.dataset.theme==='industrial','Aplicar tema industrial');fill('theme','dark');submit('#theme-form');
document.querySelector('[name=rangeMin]').value='5';submit('#ranges-form');assert(document.querySelector('#modal').open,'Rejeitar faixas de prazo inválidas');click('close');
assert(db.colorRanges[0].min===0,'Faixas originais preservadas após erro');
const invalid=JSON.parse(JSON.stringify(db));invalid.events[0].consoleId='inexistente';let rejected=false;try{validate(invalid)}catch{rejected=true}assert(rejected,'Backup com referência inválida é rejeitado');validate(JSON.parse(JSON.stringify(db)));passed.push('Backup da prévia passa na validação');
nav('pending');click('detail:'+e.id);click('delete:'+e.id);submit('#dialog-form');assert(db.events.find(x=>x.id===e.id).deleted,'Excluir preserva registro');assert(db.eventHistory.filter(h=>h.eventId===e.id).length>=6,'Histórico registra movimentações');
assert(JSON.parse(localStorage.getItem(KEY)).events.length===db.events.length,'Persistência no navegador');
query='';priority='';advanced={};screen='dashboard';detailId=null;render();
assert(document.documentElement.scrollWidth<=innerWidth,'Desktop sem rolagem horizontal');assert(testErrors.length===0,'Nenhum erro JavaScript durante os fluxos');
window.savedCount=db.events.length;return passed;
})()
'@
    $checks | ForEach-Object { Write-Output "PASS $_" }
    Js "document.activeElement.blur();document.querySelector('#toast').textContent='';true" | Out-Null
    $shot = Cdp 'Page.captureScreenshot' @{ format = 'png'; captureBeyondViewport = $true }
    [IO.File]::WriteAllBytes((Join-Path $outputDir 'desktop.png'), [Convert]::FromBase64String($shot.data))
    Cdp 'Emulation.setDeviceMetricsOverride' @{ width = 390; height = 844; deviceScaleFactor = 1; mobile = $true } | Out-Null
    $mobile = Js @'
(()=>{const out=[];for(const[id]of destinations){nav(id);if(document.documentElement.scrollWidth>innerWidth)throw Error('Rolagem horizontal: '+id);out.push('Mobile: '+id)}nav('dashboard');if(getComputedStyle(document.querySelector('.bottom')).display==='none')throw Error('Navegação móvel oculta');return out})()
'@
    $mobile | ForEach-Object { Write-Output "PASS $_" }
    Js "document.activeElement.blur();document.querySelector('#toast').textContent='';true" | Out-Null
    $shot = Cdp 'Page.captureScreenshot' @{ format = 'png'; captureBeyondViewport = $true }
    [IO.File]::WriteAllBytes((Join-Path $outputDir 'mobile.png'), [Convert]::FromBase64String($shot.data))
    $count = Js 'db.events.length'
    Cdp 'Page.reload' | Out-Null
    Start-Sleep -Milliseconds 500
    $restored = Js 'new Promise((resolve,reject)=>{let n=0;const t=setInterval(()=>{if(typeof db!=="undefined"&&document.querySelector("h1")){clearInterval(t);resolve(db.events.length)}else if(++n>100){clearInterval(t);reject(Error("Falha ao recarregar"))}},50)})'
    if ($restored -ne $count) { throw 'A recarga não preservou os dados.' }
    Write-Output 'PASS Recarregar preserva os dados'
    @{ desktopChecks = $checks; mobileChecks = $mobile; reload = $true; checkedAt = [DateTimeOffset]::Now.ToString('o') } | ConvertTo-Json -Depth 10 | Set-Content -LiteralPath (Join-Path $outputDir 'checks.json') -Encoding UTF8
} finally {
    $socket.Dispose()
}
