/* Administração e preferências da prévia integrada. */
(() => {
'use strict';
const key = 'livro-admin-v1';
const names = {consoles:'Consoles',pipelines:'Dutos',operationalUnits:'Unidades operacionais',pipelineOperationalUnits:'Relações duto / UO',equipmentTypes:'Tipos de equipamento',equipmentTags:'TAGs'};
const pages = ['Cadastros','Alertas','Cores e temas','Backup e migração','Diagnóstico'];
const clone = value => JSON.parse(JSON.stringify(value));
const uid = () => crypto.randomUUID?.() || 'id-'+Date.now().toString(36)+'-'+Math.random().toString(36).slice(2);
const h = value => String(value ?? '').replace(/[<>&"']/g,c=>({'<':'&lt;','>':'&gt;','&':'&amp;','"':'&quot;',"'":'&#39;'}[c]));
const normalize = text => text.trim().normalize('NFC').toLocaleLowerCase('pt-BR');
const el = id => document.getElementById(id);
const label = (title,control) => '<label data-k="'+h(title)+'">'+h(title)+control+'</label>';
const opt = (v,title,selected) => '<option value="'+h(v)+'" '+(v===selected?'selected':'')+'>'+h(title)+'</option>';
const choose = (id,title,items,current) => label(title,'<select id="'+id+'">'+items.map(([v,t])=>opt(v,t,current)).join('')+'</select>');
const input = (id,title,value,type='text',attrs='required') => label(title,'<input id="'+id+'" type="'+type+'" value="'+h(value)+'" '+attrs+'>');
const checkbox = (id,title,value) => '<label data-k="'+h(title)+'"><input id="'+id+'" type="checkbox" '+(value?'checked':'')+'> '+h(title)+'</label>';
const action = (title,cmd,value='',primary=false) => '<button type="button" '+(primary?'class="primary" ':'')+'data-k="'+h(title)+'" data-adm="'+cmd+'" data-value="'+h(value)+'">'+h(title)+'</button>';
const card = (title,body) => '<section class="card"><h3>'+h(title)+'</h3>'+body+'</section>';
const saveButton = title => '<button type="submit" class="primary" data-k="'+h(title)+'">'+h(title)+'</button>';
function seed(){
 const item=(id,name,extra={})=>({id,name,active:true,...extra});
 const units=['REFAP','TEDEP','REPLAN','TEBAR'];
 const pipelines=[item('osvat','OSVAT',{consoleId:'1',uoIds:['REPLAN','TEBAR']}),item('oscan','OSCAN',{consoleId:'4',uoIds:['REFAP','TEDEP']}),item('osbra','OSBRA',{consoleId:'8',uoIds:['REPLAN','TEBAR']}),item('dtcs','DTCS',{consoleId:'10',uoIds:['REPLAN','TEDEP']})];
 pipelines.unshift(item('r1','R1',{consoleId:'1',uoIds:['REPLAN','TEBAR']}),item('oscan16','OSCAN 16 II',{consoleId:'4',uoIds:['REFAP','TEDEP']}));
 const specs=[['Tanque','REFAP','TQ-804'],['Bomba','REFAP','BB-101A'],['Esfera','REPLAN','ES-201'],['Válvula de controle','TEDEP','PCV-301'],['Tanque','REPLAN','TQ-805']];
 return {catalog:{consoles:Array.from({length:16},(_,i)=>item(String(i+1),'C'+(i+1))),pipelines,operationalUnits:units.map(x=>item(x,x)),equipmentTypes:specs.map(([name,uoId],i)=>item('eq'+i,name,{uoId})),equipmentTags:[...specs.map(([,uoId,tag],i)=>({id:'tag'+i,tag,active:true,uoId,equipmentTypeId:'eq'+i})),{id:'tq_demo_101',tag:'TQ-DEMO-101',active:true,uoId:'REFAP',equipmentTypeId:'eq0'},{id:'tq_demo_201',tag:'TQ-DEMO-201',active:true,uoId:'REPLAN',equipmentTypeId:'eq4'}]},settings:{actor:'Usuário local',audio:true,visual:true,notification:false,signal:'chime',volume:80,lead:15,repeat:true,interval:2,max:5,theme:'light',backupDays:7,lastBackup:null},ranges:[{name:'Urgente',min:0,max:15,color:'#b42318',priority:1},{name:'Atenção',min:15,max:60,color:'#a15c00',priority:2},{name:'Programada',min:60,max:5256000,color:'#178062',priority:3}]};
}
let state=seed(), initialError='';
try { const saved=localStorage.getItem(key); if(saved){const parsed=JSON.parse(saved); validateState(parsed);state=parsed;} } catch {initialError='Não foi possível ler as configurações armazenadas.';}
let category='consoles', editing=null, batchMode=false, message=initialError, draftRanges=null, priorPage='', timer=null;
function commit(value){validateState(value);localStorage.setItem(key,JSON.stringify(value));state=value;}
function lookup(cat,id,db=state){return db.catalog[cat]?.find(x=>x.id===id);}
function titleOf(cat,id){const o=lookup(cat,id);return o?.name || o?.tag || id;}
function check(ok,msg){if(!ok)throw Error(msg);}
function validRanges(ranges){
 check(Array.isArray(ranges)&&ranges.length,'Informe pelo menos uma faixa.');
 let end=0;
 for(const r of [...ranges].sort((a,b)=>a.min-b.min)){
  check(r.name?.trim() && /^#[a-f0-9]{6}$/i.test(r.color),'Informe nome e cor hexadecimal para cada faixa.');
  check(Number.isSafeInteger(r.min)&&Number.isSafeInteger(r.max)&&r.min===end&&r.max>r.min,'As faixas devem iniciar em zero, ser contínuas e ter fim maior que o início.');
  check(Number.isSafeInteger(r.priority)&&r.priority>=1,'Informe uma prioridade positiva.');end=r.max;
 }
}
function validateState(db){
 check(db?.catalog && db.settings,'Configurações inválidas.');
 for(const cat of Object.keys(names).filter(k=>k!=='pipelineOperationalUnits')){
 const items=db.catalog[cat]; check(Array.isArray(items),'Categoria ausente: '+names[cat]);const ids=new Set(),keys=new Set();
 for(const x of items){
  check(x && typeof x.id==='string' && /^[A-Za-z0-9_-]{1,128}$/.test(x.id) && !ids.has(x.id),'ID inválido ou repetido em '+names[cat]);ids.add(x.id);
  const text=cat==='equipmentTags'?x.tag:x.name;check(typeof text==='string'&&text.trim()&&typeof x.active==='boolean','Cadastro incompleto em '+names[cat]);
  const scoped=normalize(text)+'/'+(x.uoId||'')+'/'+(x.equipmentTypeId||'');check(!keys.has(scoped),'Já existe um cadastro com este nome e vínculo.');keys.add(scoped);
  const link=(c,id)=>{const ref=lookup(c,id,db);check(ref&&(!x.active||ref.active),'Vínculo ausente ou inativo em '+names[cat]);};
  if(cat==='pipelines'){link('consoles',x.consoleId);check(Array.isArray(x.uoIds)&&new Set(x.uoIds).size===x.uoIds.length&&x.uoIds.length>=2,'Selecione pelo menos duas UOs distintas.');x.uoIds.forEach(id=>link('operationalUnits',id));}
  if(cat==='equipmentTypes'||cat==='equipmentTags')link('operationalUnits',x.uoId);
  if(cat==='equipmentTags'){link('equipmentTypes',x.equipmentTypeId);check(lookup('equipmentTypes',x.equipmentTypeId,db).uoId===x.uoId,'Tipo de equipamento pertence a outra UO.');}
 }}
 validRanges(db.ranges);
 const s=db.settings;
 check(typeof s.actor==='string'&&s.actor.trim()&&['chime','blip','siren','beep'].includes(s.signal)&&['dark','light','industrial'].includes(s.theme),'Preferências inválidas.');
 for(const k of ['audio','visual','notification','repeat'])check(typeof s[k]==='boolean','Preferência inválida.');
 for(const [k,min,max] of [['lead',0,525600],['interval',1,1440],['max',0,100],['volume',0,100],['backupDays',1,3650]])check(Number.isInteger(s[k])&&s[k]>=min&&s[k]<=max,'Valor inválido em '+k+'.');
}
function activeCatalog(){
 const result={};for(const [k,v] of Object.entries(state.catalog))result[k]=v.filter(x=>x.active).map(clone);
 result.pipelineOperationalUnits=result.pipelines.flatMap(p=>p.uoIds.map(uoId=>({pipelineId:p.id,uoId})));return result;
}
function optionsFor(cat,current,filter=()=>true){return [['','Selecione'],...state.catalog[cat].filter(x=>(x.active||x.id===current)&&filter(x)).map(x=>[x.id,x.name||x.tag])];}
function registry(){
 const selector=choose('adm-category','Categoria',Object.entries(names),category);
 if(batchMode)return selector+'<form id="adm-batch">'+card('Cadastro em lote de UOs',label('Uma UO por linha','<textarea id="adm-lines" required></textarea>')+saveButton('Cadastrar UOs')+action('Cancelar','cancel'))+'</form>';
 if(editing!==null){
 const cat=category==='pipelineOperationalUnits'?'pipelines':category, o=lookup(cat,editing)||{};
 let form=input('adm-name',cat==='equipmentTags'?'Código da TAG':'Nome',o.name||o.tag||'');
 if(cat==='pipelines'){
 form+=choose('adm-console','Console responsável',optionsFor('consoles',o.consoleId),o.consoleId)+'<fieldset><legend>UOs vinculadas · selecione pelo menos duas</legend>'+state.catalog.operationalUnits.filter(u=>u.active||o.uoIds?.includes(u.id)).map(u=>'<label><input type="checkbox" name="adm-uo" value="'+h(u.id)+'" '+(o.uoIds?.includes(u.id)?'checked':'')+'> '+h(u.name)+'</label>').join('')+'</fieldset>';
 }
 if(['equipmentTypes','equipmentTags'].includes(cat))form+=choose('adm-unit','Unidade operacional',optionsFor('operationalUnits',o.uoId),o.uoId);
 if(cat==='equipmentTags')form+=choose('adm-type','Tipo de equipamento',optionsFor('equipmentTypes',o.equipmentTypeId,x=>x.uoId===o.uoId),o.equipmentTypeId);
 return selector+'<form id="adm-record">'+card(editing?'Editar cadastro':'Novo cadastro',form+saveButton('Salvar cadastro')+action('Cancelar','cancel'))+'</form>';
 }
 const links=category==='pipelineOperationalUnits',cat=links?'pipelines':category;
 const records=[...state.catalog[cat]].sort((a,b)=>(a.name||a.tag).localeCompare(b.name||b.tag,'pt-BR'));
 let body=links?'<p>Edite as unidades vinculadas a cada duto.</p>':action('Adicionar cadastro','edit','',true);
 if(cat==='operationalUnits')body+=action('Cadastrar várias UOs','batch');
 body+='<p>'+records.length+' registros</p>';
 for(const o of records){
 const info=cat==='pipelines'?[titleOf('consoles',o.consoleId),...o.uoIds.map(id=>titleOf('operationalUnits',id))]:[o.uoId&&titleOf('operationalUnits',o.uoId),o.equipmentTypeId&&titleOf('equipmentTypes',o.equipmentTypeId)].filter(Boolean);
 body+=card(o.name||o.tag,'<p>'+[o.active?'Ativo':'Inativo',...info].map(h).join(' · ')+'</p>'+action(links?'Editar vínculos':'Editar','edit',o.id)+(links?'':action(o.active?'Inativar':'Reativar','toggle',o.id)+action('Excluir cadastro','remove',o.id)));
 }
 return selector+body;
}
function alerts(){
 const s=state.settings;
 return '<p>Os alarmes desta prévia são verificados enquanto a página está aberta e visível.</p><form id="adm-alerts">'+card('Identificação do operador',input('adm-actor','Nome no histórico',s.actor))+card('Som e apresentação',checkbox('adm-audio','Habilitar som',s.audio)+choose('adm-signal','Sinal sonoro',[['chime','Campainha'],['beep','Bipe'],['siren','Sirene'],['blip','Pulso']],s.signal)+input('adm-volume','Volume (0 a 100)',s.volume,'number','required min="0" max="100"')+checkbox('adm-visual','Mostrar diálogo de alarme',s.visual)+checkbox('adm-notification','Exibir notificação do navegador',s.notification))+card('Tempos padrão',input('adm-lead','Antecedência (minutos)',s.lead,'number','required min="0" max="525600"')+checkbox('adm-repeat','Repetir até reconhecer',s.repeat)+input('adm-interval','Intervalo (minutos)',s.interval,'number','required min="1" max="1440"')+input('adm-max','Máximo de repetições adicionais',s.max,'number','required min="0" max="100"'))+saveButton('Salvar configurações')+'</form>'+card('Testes',action('Testar alerta visual','visual')+action('Testar som salvo','audio')+action('Permitir notificações','permission')+action('Testar notificação salva','notify'));
}
function colorPage(){
 const values=draftRanges||state.ranges;
 return card('Tema da interface',choose('adm-theme','Tema',[['light','Claro'],['dark','Grafite e verde'],['industrial','Industrial · alto contraste']],state.settings.theme)+action('Aplicar tema','theme'))+'<form id="adm-ranges"><h3>Faixas de prazo</h3><p>Minutos restantes até a previsão. O início é inclusivo e o fim é exclusivo.</p>'+values.map((r,i)=>card('Faixa '+(i+1),'<div class="grid">'+input('ar-name-'+i,'Nome',r.name)+input('ar-color-'+i,'Cor',r.color,'color')+input('ar-min-'+i,'Início (minutos)',r.min,'number','required min="0"')+input('ar-max-'+i,'Fim (minutos)',r.max,'number','required min="1"')+input('ar-priority-'+i,'Prioridade da faixa',r.priority,'number','required min="1"')+'</div>'+checkbox('ar-blink-'+i,'Marcação de destaque',r.blink)+checkbox('ar-sound-'+i,'Sinal sonoro da faixa',r.sound)+action('Remover esta faixa','remove-range',i))).join('')+action('Adicionar faixa','add-range')+saveButton('Salvar todas as faixas')+'</form>';
}
function readRanges(){return (draftRanges||state.ranges).map((_,i)=>Object.fromEntries(['name','color','min','max','priority','blink','sound'].map(k=>{const field=el('ar-'+k+'-'+i);return [k,field.type==='checkbox'?field.checked:field.type==='number'?field.valueAsNumber:field.value];})));}
function deadline(row){
 if(row[6]?.done)return {name:'Concluída',color:'#337469'};
 const delta=Math.floor((new Date(row[3]+'T'+row[4])-Date.now())/60000);
 if(delta<0)return {name:'Atrasada',color:'#b42318'};
 return state.ranges.find(r=>delta>=r.min&&delta<r.max)||{name:'Programada',color:'#447182'};
}
function matchesAppKey(k){
 return [key,'livro-rules','livro-widths','turno-jornada-pessoal-v2','turno-review-v1','profile-groupId','profile-consoleId','preview-context-v1','preview-absence-v1','preview-ledger-v1'].includes(k) || /^jornada-demo-[1-5]-[A-Za-z0-9_-]+-\d{4}-\d{2}-\d{2}-(true|false)$/.test(k);
}
function snapshot(){
 const data=Object.create(null);
 for(const k of Object.keys(localStorage).filter(matchesAppKey))data[k]=localStorage.getItem(k);
 data[key]=JSON.stringify(state);data['preview-ledger-v1']=JSON.stringify(rows);
 return {format:'livro-turno-integrado',version:1,exportedAt:new Date().toISOString(),data};
}
function validateBackup(obj){
 check(obj?.format==='livro-turno-integrado'&&obj.version===1&&obj.data&&typeof obj.data==='object'&&!Array.isArray(obj.data),'Selecione um backup JSON da prévia integrada.');
 for(const [k,v] of Object.entries(obj.data))check(matchesAppKey(k)&&typeof v==='string','Chave ou conteúdo inválido no backup.');
 validateState(JSON.parse(obj.data[key]));
 const list=JSON.parse(obj.data['preview-ledger-v1']);
 check(Array.isArray(list),'Coleção de previsões inválida.');
 const date=/^\d{4}-\d{2}-\d{2}$/,time=/^(?:[01]\d|2[0-3]):[0-5]\d$/;
 for(const r of list)check(Array.isArray(r)&&['Local','Equipe'].includes(r[0])&&date.test(r[1])&&typeof r[2]==='boolean'&&date.test(r[3])&&(time.test(r[4])||r[6]?.partial&&r[4]==='')&&typeof r[5]==='string'&&(!r[6]||typeof r[6]==='object'&&!Array.isArray(r[6])),'Registro de previsão inválido.');
 for(const [k,type] of [['turno-review-v1','array'],['preview-absence-v1','array'],['preview-context-v1','object']]){
  if(k in obj.data){const value=JSON.parse(obj.data[k]);check(type==='array'?Array.isArray(value):value&&date.test(value.day)&&typeof value.night==='boolean'&&['Local','Equipe'].includes(value.book),'Conteúdo inválido em '+k);}
 }
 if('turno-jornada-pessoal-v2' in obj.data)window.jornadaValidateSnapshot?.(obj.data['turno-jornada-pessoal-v2'],obj.data['profile-groupId']);
 for(const [k,v] of Object.entries(obj.data)){if(k.startsWith('profile-'))continue;const value=JSON.parse(v);if(k==='livro-widths')check(value&&typeof value==='object'&&Object.entries(value).every(([col,w])=>/^[0-6]$/.test(col)&&Number.isFinite(w)&&w>0),'Larguras de tabela inválidas.');if(k==='livro-rules')check(Array.isArray(value)&&value.every(r=>r&&typeof r.id==='string'&&typeof r.name==='string'&&typeof r.endings==='string'&&['Nenhum','TQ','Produto','CBI','Texto'].includes(r.obj)&&['Nenhum','Outro TQ','Produto','Texto'].includes(r.next)),'Regramento inválido.');}
 return list;
}
function download(filename,mime,data){
 const url=URL.createObjectURL(new Blob([data],{type:mime})),a=document.createElement('a');
 a.href=url;a.download=filename;document.body.append(a);a.click();a.remove();setTimeout(()=>URL.revokeObjectURL(url),1000);
}
const filenameDate=()=>new Date().toISOString().slice(0,10);
function makeCsv(kind){
 const cell=v=>{let s=String(v??'');if(/^[=+\-@\t\r]/.test(s))s="'"+s;return '"'+s.replace(/"/g,'""')+'"';};
 let data;
 if(kind==='catalog'){
 data=[['Categoria','Nome','Situação','Vínculos']];
 for(const [cat,list] of Object.entries(state.catalog))for(const x of list)data.push([names[cat],x.name||x.tag,x.active?'Ativo':'Inativo',[x.consoleId&&titleOf('consoles',x.consoleId),...(x.uoIds||[]).map(id=>titleOf('operationalUnits',id)),x.uoId&&titleOf('operationalUnits',x.uoId),x.equipmentTypeId&&titleOf('equipmentTypes',x.equipmentTypeId)].filter(Boolean).join(' / ')]);
 }else{
 data=[['Livro','Dia do turno','Turno','Data','Hora','Descrição','Console','Duto','UO','Prioridade','Situação']];
 for(const r of rows){const m=r[6]||{};if(m.deleted||kind==='pending'&&(m.done||m.partial)||kind==='completed'&&!m.done)continue;
 data.push([...r.slice(0,2),r[2]?'Noite':'Dia',...r.slice(3,6),titleOf('consoles',m.consoleId||'1'),m.pipeline,m.unit,m.priority,m.partial?'Parcial':m.done?'Concluída':'Pendente']);}
 }
 return '\uFEFF'+data.map(line=>line.map(cell).join(';')).join('\r\n');
}
function backupPage(){
 const s=state.settings,last=s.lastBackup&&new Date(s.lastBackup);
 return card('Proteção do arquivo',input('adm-password','Senha para exportação ou importação','','password','autocomplete="off"')+'<p>Preencha para proteger o JSON ou abrir um arquivo protegido. Em branco, a exportação é feita sem senha.</p>')+card('Exportar','<p>O JSON reúne as previsões, os cadastros, a jornada, as preferências e os comentários deste navegador.</p><p>Última exportação: '+(last?h(last.toLocaleString('pt-BR')):'ainda não registrada')+'</p>'+(!last||Date.now()-last.getTime()>s.backupDays*86400000?'<p>Lembrete de backup pendente.</p>':'')+'<form id="adm-reminder">'+input('adm-days','Frequência do lembrete (dias)',s.backupDays,'number','required min="1" max="3650"')+saveButton('Salvar frequência')+'</form>'+action('Exportar backup JSON','export-json','',true)+choose('adm-csv-kind','Conteúdo do CSV',[['pending','Previsões pendentes'],['completed','Previsões concluídas'],['all','Todas as previsões'],['catalog','Cadastros']],'all')+action('Exportar CSV','export-csv'))+card('Restaurar backup da prévia ou migrar do APK',input('adm-file','Arquivo JSON','','file','accept=".json,application/json"')+action('Importar e mesclar','merge')+action('Substituir pelo backup','replace')+'<p>A substituição guarda uma cópia preventiva neste navegador. Na mesclagem, conflitos entre versões interrompem a importação.</p>')+card('Ambiente local',action('Carregar demonstração do livro','demo')+action('Limpar previsões e cadastros','clear')+(localStorage.getItem('livro-admin-recovery-v1')?action('Baixar cópia preventiva','recovery'):''));
}
function mergeSet(left,right,id,kind){
 const output=clone(left), map=new Map(output.map((x,i)=>[id(x),i]));
 for(const x of right){const k=id(x);if(!map.has(k)){map.set(k,output.length);output.push(x);continue;}
 const i=map.get(k),old=output[i];if(JSON.stringify(x)===JSON.stringify(old))continue;
 const oldVersion=Number(old?.version??old?.[6]?.version??0),newVersion=Number(x?.version??x?.[6]?.version??0);
 check(oldVersion!==newVersion,'Conflito em '+kind+' ('+k+'). A importação foi cancelada.');if(newVersion>oldVersion)output[i]=x;
 }return output;
}
function mergePersonal(a,b,path){
 if(a===undefined || JSON.stringify(a)===JSON.stringify(b))return b;
 if(Array.isArray(a)&&Array.isArray(b))return mergeSet(a,b,x=>x.id||JSON.stringify(x),path);
 if(a&&b&&typeof a==='object'&&typeof b==='object'&&!Array.isArray(a)&&!Array.isArray(b)){
 const result=Object.assign(Object.create(null),a);
 for(const [k,v] of Object.entries(b))result[k]=mergePersonal(result[k],v,path+'/'+k);
 return result;
 }
 throw Error('Conflito em '+path+'. A importação foi cancelada.');
}
function mergeBackup(incoming){
 const out=snapshot();const incomingState=JSON.parse(incoming.data[key]),combined=clone(state);
 for(const cat of Object.keys(combined.catalog))combined.catalog[cat]=mergeSet(combined.catalog[cat],incomingState.catalog[cat],x=>x.id,names[cat]);
 out.data[key]=JSON.stringify(combined);
 const rowKey=r=>r[0]+'|'+(r[6]?.forecastId||JSON.stringify(r.slice(1,6))+'|'+(r[6]?.consoleId||'1'));
 out.data['preview-ledger-v1']=JSON.stringify(mergeSet(rows,JSON.parse(incoming.data['preview-ledger-v1']),rowKey,'previsões'));
 for(const [k,v] of Object.entries(incoming.data)){
 if([key,'preview-ledger-v1'].includes(k)||v===out.data[k])continue;
 if(!(k in out.data)){out.data[k]=v;continue;}
 if(k.startsWith('profile-')||k==='preview-context-v1')continue;
 let a,b;try{a=JSON.parse(out.data[k]);b=JSON.parse(v);}catch{}
 if(k==='turno-jornada-pessoal-v2'){out.data[k]=JSON.stringify(mergePersonal(a,b,'Jornada'));continue;}
 if(Array.isArray(a)&&Array.isArray(b)){out.data[k]=JSON.stringify(mergeSet(a,b,x=>x.id||JSON.stringify(x),k));continue;}
 throw Error('Conflito no registro '+k+'. A importação foi cancelada.');
 }
 return out;
}
function applySnapshot(data){
 const before=snapshot().data;
 try{
 for(const k of Object.keys(localStorage).filter(matchesAppKey))if(!(k in data))localStorage.removeItem(k);
 for(const [k,v] of Object.entries(data))localStorage.setItem(k,v);
 }catch(err){for(const k of Object.keys(localStorage).filter(matchesAppKey))if(!(k in before))localStorage.removeItem(k);for(const [k,v] of Object.entries(before))localStorage.setItem(k,v);throw err;}
 location.reload();
}
const iterations=310000;
function b64(bytes){let str='';for(let i=0;i<bytes.length;i+=8192)str+=String.fromCharCode(...bytes.subarray(i,i+8192));return btoa(str);}
function un64(text){return Uint8Array.from(atob(text),c=>c.charCodeAt(0));}
async function secret(password,salt){
 check(window.crypto?.subtle,'Abra a prévia em HTTPS ou localhost para usar backups protegidos.');
 check(password,'Informe a senha do backup.');
 const material=await crypto.subtle.importKey('raw',new TextEncoder().encode(password),'PBKDF2',false,['deriveKey']);
 return crypto.subtle.deriveKey({name:'PBKDF2',hash:'SHA-256',iterations,salt},material,{name:'AES-GCM',length:256},false,['encrypt','decrypt']);
}
async function encryptBackup(obj,password){
 const salt=crypto.getRandomValues(new Uint8Array(16)),iv=crypto.getRandomValues(new Uint8Array(12)),key=await secret(password,salt);
 const ciphertext=await crypto.subtle.encrypt({name:'AES-GCM',iv},key,new TextEncoder().encode(JSON.stringify(obj)));
 return {format:'livro-turno-criptografado',version:1,kdf:'PBKDF2-SHA256',iterations,cipher:'AES-256-GCM',salt:b64(salt),iv:b64(iv),ciphertext:b64(new Uint8Array(ciphertext))};
}
async function decryptBackup(obj,password){
 check(obj.version===1&&obj.iterations===iterations&&obj.cipher==='AES-256-GCM'&&obj.kdf==='PBKDF2-SHA256','Formato de criptografia incompatível.');
 const iv=un64(obj.iv),salt=un64(obj.salt);check(iv.length===12&&salt.length===16,'Cabeçalho criptográfico inválido.');
 const key=await secret(password,salt);
 try{return JSON.parse(new TextDecoder().decode(await crypto.subtle.decrypt({name:'AES-GCM',iv},key,un64(obj.ciphertext))));}
 catch{throw Error('Senha incorreta ou arquivo protegido danificado.');}
}
async function convertNative(obj,password){
 if(Number(obj?.schemaVersion)!==1||!obj.data?.events){
 const personal=await window.jornadaImportNative?.(obj,password);
 check(personal,'Arquivo incompatível. Selecione um backup da prévia, do Livro de Previsões ou do Controle de Turno.');
 const unified=snapshot();unified.data['turno-jornada-pessoal-v2']=personal;const profile=JSON.parse(personal).profile||{};if(profile.group)unified.data['profile-groupId']=String(profile.group);if(profile.console)unified.data['profile-consoleId']=String(profile.console).replace(/^C0*/i,'');return unified;
 }
 const data=obj.data,db=seed(),unified=snapshot(),consoleMap=new Map();
 for(const cat of [...Object.keys(names),'events','eventHistory','colorRanges','settings']){
 check(Array.isArray(data[cat]),'Coleção ausente no backup Android: '+cat);
 if(cat!=='settings'){const ids=new Set();for(const row of data[cat]){check(row&&typeof row.id==='string'&&!ids.has(row.id),'ID inválido ou repetido em '+cat);ids.add(row.id);}}
 }
 for(const c of data.consoles){const number=/^C0*(\d+)$/i.exec(c.name);consoleMap.set(c.id,number?String(Number(number[1])):c.id);}
 for(const cat of Object.keys(db.catalog))db.catalog[cat]=clone(data[cat]);
 db.catalog.consoles.forEach(x=>{x.id=consoleMap.get(x.id);});
 for(const l of data.pipelineOperationalUnits)check(data.pipelines.some(p=>p.id===l.pipelineId)&&data.operationalUnits.some(u=>u.id===l.uoId),'Vínculo de duto inválido.');
 for(const p of db.catalog.pipelines){p.consoleId=consoleMap.get(p.consoleId);p.uoIds=data.pipelineOperationalUnits.filter(l=>l.pipelineId===p.id).map(l=>l.uoId);}
 const settings=data.settings.find(x=>x.key==='app_settings')?.value;check(settings,'Preferências do APK ausentes.');
 const aliases={actor:'localUserName',audio:'soundEnabled',signal:'soundType',volume:'soundVolume',visual:'visualAlertEnabled',notification:'notificationEnabled',lead:'defaultLeadTimeMinutes',repeat:'repeatAlarm',interval:'repeatIntervalMinutes',max:'maxRepeats',theme:'theme',backupDays:'backupReminderDays',lastBackup:'lastBackupAt'};
 for(const [k,native] of Object.entries(aliases))if(native in settings)db.settings[k]=settings[native];
 db.ranges=data.colorRanges.filter(x=>x.active).map(x=>({...x,min:x.minMinutes,max:x.maxMinutes})).sort((a,b)=>a.min-b.min);
 validateState(db);
 const field=(cat,id,name='name')=>lookup(cat,id,db)?.[name]||'';
 const eventIds=new Set(data.events.map(e=>e.id));
 for(const entry of data.eventHistory)check(eventIds.has(entry.eventId)&&typeof entry.action==='string'&&Number.isFinite(Date.parse(entry.timestamp)),'Histórico de previsão inválido.');
 const existingTeam=rows.filter(r=>r[0]==='Equipe');
 const records=data.events.map(e=>{
 const time=e.scheduledTime, date=e.scheduledDate;check(typeof time==='string'&&/^([01]\d|2[0-3]):[0-5]\d$/.test(time)&&/^\d{4}-\d\d-\d\d$/.test(date)&&typeof e.description==='string','Horário, data ou descrição inválidos no backup.');
 const c=consoleMap.get(e.consoleId),pipeline=lookup('pipelines',e.pipelineId,db);
 check(c&&pipeline?.consoleId===c&&pipeline.uoIds.includes(e.uoId),'Contexto operacional inválido na previsão '+e.id);
 if(e.equipmentTypeId)check(lookup('equipmentTypes',e.equipmentTypeId,db)?.uoId===e.uoId,'Tipo de equipamento inválido na previsão.');
 if(e.tagId)check(lookup('equipmentTags',e.tagId,db)?.equipmentTypeId===e.equipmentTypeId,'TAG inválida na previsão.');
 check(['pendente','concluido'].includes(e.status)&&typeof e.active==='boolean','Situação de previsão inválida.');
 const ref=new Date(date+'T12:00:00Z');check(Number.isFinite(+ref)&&ref.toISOString().slice(0,10)===date,'Data de previsão inválida.');if(time<'07:00')ref.setUTCDate(ref.getUTCDate()-1);
 const history=data.eventHistory.filter(x=>x.eventId===e.id).map(x=>({...x,at:x.timestamp,details:x.description,actor:x.localUser}));
 return ['Local',ref.toISOString().slice(0,10),time<'07:00'||time>='19:00',date,time,e.description,{...e,consoleId:c,forecastId:e.id,pipeline:field('pipelines',e.pipelineId),unit:field('operationalUnits',e.uoId),equipment:field('equipmentTypes',e.equipmentTypeId),tag:field('equipmentTags',e.tagId,'tag'),done:e.status==='concluido',deleted:!e.active,alarm:e.hasAlarm,defaultAlarm:e.useDefaultAlarmSettings,lead:e.alarmMinutesBefore,interval:e.alarmRepeatInterval,max:e.alarmMaxRepeats,audio:e.alarmAudio,visual:e.alarmVisual,notification:e.alarmNotification,repeat:e.alarmRepeat,snoozedUntil:Date.parse(e.alarmSnoozedUntil)||null,lastAlarmAt:Date.parse(e.lastAlarmTriggeredAt)||null,drawing:e.stylusDrawing||'',history}];
 });
 if(settings.forecastRules!==undefined){
 check(Array.isArray(settings.forecastRules)&&settings.forecastRules.every(r=>r&&typeof r.id==='string'&&typeof r.name==='string'&&typeof r.endings==='string'&&['Nenhum','Produto','TQ','CBI','Texto'].includes(r.obj)&&['Nenhum','Produto','Outro TQ','Texto'].includes(r.next)),'Regramento da tabela inválido.');
 unified.data['livro-rules']=JSON.stringify(settings.forecastRules);
 }
 const forecastRows=settings.forecastRows||{};
 check(forecastRows&&typeof forecastRows==='object'&&!Array.isArray(forecastRows),'Tabela de previsões inválida.');
 for(const [id,draft] of Object.entries(forecastRows)){
 check(draft&&draft.id===id&&consoleMap.has(draft.consoleId),'Previsão de tabela inválida.');
 const existing=records.find(r=>r[6].id===draft.eventId);
 check(!draft.complete||existing,'Previsão confirmada sem registro correspondente.');
 const date=draft.date?.slice(0,10)||existing?.[3]||day,time=draft.date?.slice(11,16)||existing?.[4]||'';
 const reference=new Date(date+'T12:00:00Z');check(Number.isFinite(+reference),'Data da tabela inválida.');
 const nightShift=time?time<'07:00'||time>='19:00':night;
 if(time&&time<'07:00')reference.setUTCDate(reference.getUTCDate()-1);
 const rule={id:draft.event||'',name:draft.eventName||'',obj:draft.objMode||'Nenhum',next:draft.nextMode||'Nenhum',requireObj:!!draft.needObj,requireNext:!!draft.needNext,autoProduct:!!draft.autoProduct,endings:draft.endings||''};
 const row=existing||['Local',reference.toISOString().slice(0,10),nightShift,date,time,[draft.eventName,draft.object,draft.next].filter(Boolean).join(' · '),{}];
 Object.assign(row[6],{forecastId:id,table:true,consoleId:consoleMap.get(draft.consoleId),parentId:draft.parent||'',partial:!draft.complete,date,time,pipelineId:draft.pipeline||'',pipeline:field('pipelines',draft.pipeline),uoId:draft.unit||'',unit:field('operationalUnits',draft.unit),kind:draft.eventName||'',ruleId:draft.event||'',rule,tagId:draft.tagId||'',object:draft.object||'',nextObject:draft.next||'',nextId:draft.nextId||'',priority:draft.priority||'Normal'});
 if(!existing)records.push(row);
 }
 unified.data[key]=JSON.stringify(db);unified.data['preview-ledger-v1']=JSON.stringify([...existingTeam,...records]);
 const profile=consoleMap.get(settings.activeConsoleId)||db.catalog.consoles.find(x=>x.active)?.id;
 if(profile)unified.data['profile-consoleId']=profile;
 return unified;
}
async function restore(mode){
 const f=el('adm-file').files[0];check(f,'Escolha o arquivo de backup.');check(f.size<=32*1024*1024,'O arquivo excede 32 MB.');
 let imported=JSON.parse(await f.text());const password=el('adm-password').value;if(imported.format==='livro-turno-criptografado')imported=await decryptBackup(imported,password);if(imported.format!=='livro-turno-integrado')imported=await convertNative(imported,password);const incomingRows=validateBackup(imported);
 const result=mode==='merge'?mergeBackup(imported):imported;validateBackup(result);
 if(!confirm((mode==='merge'?'Mesclar':'Substituir os dados pelo')+' backup com '+incomingRows.length+' previsões?'))return;
 localStorage.setItem('livro-admin-recovery-v1',JSON.stringify(snapshot()));applySnapshot(result.data);
}
const logKey='livro-diagnostico-local-v1';
function errors(){try{return JSON.parse(localStorage.getItem(logKey)||'[]');}catch{return [];}}
function logError(kind){try{localStorage.setItem(logKey,JSON.stringify([...errors(),{kind,at:new Date().toISOString()}].slice(-20)));}catch{}}
window.addEventListener('error',()=>logError('Falha de execução'));
window.addEventListener('unhandledrejection',()=>logError('Operação assíncrona interrompida'));
function diagnostics(){
 const n=(fn)=>rows.filter(fn).length;
 return ['Livro de turno · Diagnóstico local','Formato do backup integrado: versão 1','Gerado em '+new Date().toLocaleString('pt-BR'),'Fuso horário: '+Intl.DateTimeFormat().resolvedOptions().timeZone,'Armazenamento: localStorage','Alarmes: página visível','Notificações: '+('Notification' in window?Notification.permission:'indisponíveis'),...Object.keys(state.catalog).map(k=>names[k]+': '+state.catalog[k].length),'Vínculos duto / UO: '+state.catalog.pipelines.reduce((n,p)=>n+p.uoIds.length,0),'Previsões pendentes: '+n(r=>!r[6]?.done&&!r[6]?.deleted&&!r[6]?.partial),'Concluídas: '+n(r=>r[6]?.done&&!r[6]?.deleted),'Parciais: '+n(r=>r[6]?.partial&&!r[6]?.deleted),'Faixas de prazo: '+state.ranges.length,'Falhas técnicas recentes: '+errors().length,...errors().map(e=>e.at+' · '+e.kind),'Chaves de armazenamento da prévia: '+Object.keys(localStorage).filter(matchesAppKey).length].join('\n');
}
function ui(p){
 if(!pages.includes(p)){priorPage=p;return p==='Configurações'?card('Administração do livro',pages.map(n=>action(n,'navigate',n)).join('')):null;}
 if(p!==priorPage){editing=null;batchMode=false;draftRanges=null;message=initialError;priorPage=p;}
 const body=({'Cadastros':registry,'Alertas':alerts,'Cores e temas':colorPage,'Backup e migração':backupPage,'Diagnóstico':()=>card('Relatório local','<pre id="adm-report">'+h(diagnostics())+'</pre>'+action('Copiar relatório','copy')+action('Atualizar diagnóstico','refresh')+(errors().length?action('Limpar logs técnicos','clear-log'):''))})[p]();
 return '<div class="adm-panel"><p id="adm-message" role="status">'+h(message)+'</p>'+body+'</div>';
}
function rowUses(o,cat){
 return rows.some(r=>{const d=r[6]||{};switch(cat){
 case 'consoles':return String(d.consoleId||'1')===o.id;
 case 'pipelines':return d.pipelineId===o.id||d.pipeline===o.name;
 case 'operationalUnits':return d.uoId===o.id||d.unit===o.name;
 case 'equipmentTypes':return d.equipmentTypeId===o.id||(d.equipment===o.name&&d.unit===titleOf('operationalUnits',o.uoId));
 case 'equipmentTags':return d.tagId===o.id||d.tag===o.tag;
 }});
}
function show(msg){message=msg;if(el('adm-message'))el('adm-message').textContent=msg;}
function repaint(msg=''){message=msg;draw();}
function saveState(updater,msg){const db=clone(state);updater(db);commit(db);repaint(msg);}
function saveForm(form){
 if(form.id==='adm-record'){
 const cat=category==='pipelineOperationalUnits'?'pipelines':category;
 const db=clone(state),list=db.catalog[cat],item=list.find(x=>x.id===editing)||{id:uid(),active:true};
 const previous=lookup(cat,editing);
 item[cat==='equipmentTags'?'tag':'name']=el('adm-name').value.trim();
 if(cat==='pipelines'){item.consoleId=el('adm-console').value;item.uoIds=[...form.querySelectorAll('[name="adm-uo"]:checked')].map(x=>x.value);}
 if(['equipmentTypes','equipmentTags'].includes(cat))item.uoId=el('adm-unit').value;
 if(cat==='equipmentTags')item.equipmentTypeId=el('adm-type').value;
 item.version=(item.version||1)+1;if(!previous)list.push(item);commit(db);editing=null;repaint('Cadastro salvo.');return;
 }
 if(form.id==='adm-batch'){
 const db=clone(state),lines=el('adm-lines').value.split(/\r?\n/).map(x=>x.trim()).filter(Boolean);check(lines.length,'Informe pelo menos uma UO.');
 for(const name of lines)db.catalog.operationalUnits.push({id:uid(),active:true,name});commit(db);batchMode=false;repaint('UOs cadastradas.');return;
 }
 if(form.id==='adm-alerts')return saveState(db=>{for(const k of ['actor','signal','audio','visual','notification','repeat','volume','lead','max','interval']){const f=el('adm-'+k);db.settings[k]=f.type==='checkbox'?f.checked:f.type==='number'?f.valueAsNumber:f.value.trim();}},'Configurações salvas.');
 if(form.id==='adm-reminder')return saveState(db=>{db.settings.backupDays=el('adm-days').valueAsNumber;},'Lembrete configurado.');
 if(form.id==='adm-ranges'){const db=clone(state);db.ranges=readRanges().sort((a,b)=>a.min-b.min);commit(db);draftRanges=null;repaint('Faixas salvas.');}
}
let audioContext;
async function playSound(enabled=state.settings.audio){
 if(!enabled)throw Error('O som está desabilitado nas configurações.');
 const Audio=window.AudioContext||window.webkitAudioContext;check(Audio,'Áudio indisponível neste navegador.');
 audioContext||=new Audio();await audioContext.resume();const {signal,volume}=state.settings;
 const seq={chime:[660,880],beep:[850],siren:[520,840,520],blip:[1100]}[signal];
 seq.forEach((frequency,i)=>{const t=audioContext.currentTime+i*.22,osc=audioContext.createOscillator(),gain=audioContext.createGain();osc.frequency.value=frequency;osc.type=signal==='siren'?'triangle':'sine';gain.gain.setValueAtTime(0,t);gain.gain.linearRampToValueAtTime(volume/100*.22,t+.012);gain.gain.exponentialRampToValueAtTime(.0001,t+.2);osc.connect(gain);gain.connect(audioContext.destination);osc.start(t);osc.stop(t+.22);});
}
function notification(text){check(state.settings.notification,'Ative as notificações e salve as configurações.');check('Notification' in window&&Notification.permission==='granted','Conceda permissão para notificações neste navegador.');new Notification('Livro de turno',{body:text});}
function alarmsMarkup(index){
 const m=rows[index]?.[6];if(!m?.alarm||m.partial||m.deleted||m.done)return '';
 const states={triggered:'Disparado',acknowledged:'Reconhecido',snoozed:'Adiado',idle:'Aguardando'};
 return '<p>Alarme: '+h(states[m.alarmState]||'Aguardando')+'</p>'+(m.alarmState==='acknowledged'?'':action('Reconhecer alarme','ack',index)+action('Adiar alarme','snooze',index));
}
function alarmWindow(text,index){
 let dialog=el('adm-alarm-dialog');if(!dialog){dialog=document.createElement('dialog');dialog.id='adm-alarm-dialog';document.body.append(dialog);}
 const isTest=index===undefined;
 if(!isTest&&dialog.open)return false;
 dialog.innerHTML='<h2>'+ (isTest?'Teste de alerta visual':'Alarme de previsão')+'</h2><p>'+h(text)+'</p>'+(isTest?'':action('Reconhecer alarme','ack',index)+action('Adiar alarme','snooze',index))+action('Fechar','dismiss');
 if(!dialog.open)dialog.showModal();return true;
}
function poll(){
 if(document.visibilityState!=='visible'||typeof rows==='undefined'||el('adm-alarm-dialog')?.open)return;
 const now=Date.now();
 for(const [i,r] of rows.entries()){
 const d=r[6];if(!d?.alarm||d.partial||d.deleted||d.done||d.alarmState==='acknowledged')continue;
 const pref=d.defaultAlarm===false?{...state.settings,...d}:state.settings;
 const scheduled=new Date(r[3]+'T'+r[4]).getTime();const first=scheduled-Number(pref.lead)*60000;
 if(!Number.isFinite(first)||now<first)continue;
 if(d.alarmState==='snoozed'){if(now<Number(d.snoozedUntil))continue;}
 else if(d.alarmTriggerCount&&(!pref.repeat||d.alarmTriggerCount>=Number(pref.max)+1||now<Number(d.lastAlarmAt)+Number(pref.interval)*60000))continue;
 if(pref.visual)alarmWindow(r[4]+' · '+r[5],i);
 if(pref.audio&&state.settings.volume>0)void playSound(true).catch(()=>{});
 if(pref.notification&&'Notification' in window&&Notification.permission==='granted'){try{new Notification('Livro de turno',{body:r[5]});}catch{}}
 d.history=[...(d.history||[]),{at:new Date(now).toISOString(),actor:'Sistema',action:'Disparo de alarme',details:''}];d.alarmState='triggered';d.lastAlarmAt=now;d.alarmTriggerCount=(Number(d.alarmTriggerCount)||0)+1;localStorage.setItem('preview-ledger-v1',JSON.stringify(rows));break;
 }
}
async function handle(cmd,value){
 switch(cmd){
 case 'navigate':go(value);return;
 case 'edit':editing=value;batchMode=false;repaint();return;
 case 'cancel':editing=null;batchMode=false;repaint();return;
 case 'batch':batchMode=true;editing=null;repaint();return;
 case 'remove':case 'toggle':{
 const db=clone(state),list=db.catalog[category],item=list.find(x=>x.id===value);check(item,'Cadastro inexistente.');
 if(cmd==='remove')check(!rowUses(item,category),'Este cadastro é referenciado por uma previsão.');
 if(category==='consoles'&&(cmd==='remove'||item.active))check(item.id!==el('consoleId').value,'Selecione outro console no perfil antes de alterar este cadastro.');
 if(!confirm((cmd==='remove'?'Excluir':item.active?'Inativar':'Reativar')+' '+(item.name||item.tag)+'?'))return;
 if(cmd==='remove')list.splice(list.indexOf(item),1);else {item.active=!item.active;item.version=(item.version||1)+1;}
 commit(db);repaint('Cadastro atualizado.');return;
 }
 case 'theme':saveState(db=>{db.settings.theme=el('adm-theme').value;},'Tema aplicado.');return;
 case 'add-range':case 'remove-range':{
 const ranges=readRanges();if(cmd==='remove-range')ranges.splice(Number(value),1);else{const min=ranges.at(-1)?.max||0;ranges.push({name:'Nova faixa',color:'#178062',min,max:min+60,priority:ranges.length+1});}draftRanges=ranges;repaint();return;
 }
 case 'visual':alarmWindow('Este é um teste do alerta visual.');return;
 case 'audio':await playSound();show('Teste de som iniciado.');return;
 case 'permission':check('Notification' in window,'Notificações indisponíveis neste navegador.');show((await Notification.requestPermission())==='granted'?'Permissão concedida.':'Permissão não concedida.');return;
 case 'notify':notification('Teste da notificação salva.');show('Notificação enviada.');return;
 case 'dismiss':el('adm-alarm-dialog')?.close();return;
 case 'ack':case 'snooze':{
 const m=rows[Number(value)]?.[6];check(m,'Previsão indisponível.');let minutes=0;if(cmd==='snooze'){const value=prompt('Adiar por quantos minutos?', '5');if(value===null)return;minutes=Number(value);if(!Number.isInteger(minutes)||minutes<1||minutes>1440){alert('Informe entre 1 e 1440 minutos.');return;}}m.alarmState=cmd==='ack'?'acknowledged':'snoozed';m.snoozedUntil=cmd==='snooze'?Date.now()+minutes*60000:null;m.history=[...(m.history||[]),{at:new Date().toISOString(),actor:state.settings.actor,action:cmd==='ack'?'Alarme reconhecido':'Alarme adiado',details:minutes?minutes+' min':''}];
 el('adm-alarm-dialog')?.close();repaint();return;
 }
 case 'export-json':{const exportData=snapshot(), pass=el('adm-password').value;const output=pass?await encryptBackup(exportData,pass):exportData;download('livro-turno-'+filenameDate()+'.json','application/json',JSON.stringify(output,null,2));saveState(db=>{db.settings.lastBackup=exportData.exportedAt;},'Download do backup iniciado.');return;}
 case 'export-csv':download('livro-'+el('adm-csv-kind').value+'-'+filenameDate()+'.csv','text/csv;charset=utf-8',makeCsv(el('adm-csv-kind').value));show('Download do CSV iniciado.');return;
 case 'merge':case 'replace':await restore(cmd);return;
 case 'recovery':download('livro-preventivo-'+filenameDate()+'.json','application/json',localStorage.getItem('livro-admin-recovery-v1'));return;
 case 'demo':case 'clear':{
 if(!confirm(cmd==='clear'?'Limpar as previsões e os cadastros dos livros neste navegador e conservar o console do perfil?':'Substituir as previsões e os cadastros dos livros por exemplos?'))return;
 const current=snapshot(),replacement=clone(current);localStorage.setItem('livro-admin-recovery-v1',JSON.stringify(current));
 const db=clone(state);db.catalog=seed().catalog;
 let sample=[];
 if(cmd==='clear'){for(const cat of Object.keys(db.catalog))db.catalog[cat]=[];db.catalog.consoles=[{id:el('consoleId').value,name:el('consoleId').selectedOptions[0]?.textContent||'Console',active:true}];}
 else{
 const u=db.catalog.pipelines.find(x=>x.consoleId===el('consoleId').value)||db.catalog.pipelines[0];
 for(const [hour,description] of [[night?'21:00':'09:00','Conferir programação de recebimento'],[night?'23:00':'11:00','Revisar alinhamento do duto']])sample.push([book,day,night,day,hour,description,{forecastId:uid(),consoleId:u.consoleId,pipelineId:u.id,pipeline:u.name,uoId:u.uoIds[0],unit:u.uoIds[0],priority:'Normal',alarm:false}]);
 }
 replacement.data[key]=JSON.stringify(db);replacement.data['preview-ledger-v1']=JSON.stringify(sample);validateBackup(replacement);applySnapshot(replacement.data);return;
 }
 case 'copy':{
 const content=el('adm-report').textContent;
 try{await navigator.clipboard.writeText(content);}catch{const range=document.createRange();range.selectNodeContents(el('adm-report'));getSelection().removeAllRanges();getSelection().addRange(range);check(document.execCommand('copy'),'Selecione e copie o relatório exibido.');}
 show('Relatório copiado.');return;
 }
 case 'clear-log':if(confirm('Limpar o histórico de falhas técnicas?')){localStorage.removeItem(logKey);repaint('Logs técnicos limpos.');}return;
 case 'refresh':repaint('Diagnóstico atualizado.');return;
 }
}
document.addEventListener('click',event=>{const b=event.target.closest?.('[data-adm]');if(b)void handle(b.dataset.adm,b.dataset.value).catch(e=>show(e.message));});
document.addEventListener('submit',event=>{if(event.target.id.startsWith('adm-')){event.preventDefault();try{saveForm(event.target);}catch(e){show(e.message);}}});
document.addEventListener('change',event=>{if(event.target.id==='adm-category'){category=event.target.value;editing=null;batchMode=false;repaint();}
 if(event.target.id==='adm-unit'&&el('adm-type'))el('adm-type').innerHTML=optionsFor('equipmentTypes','',x=>x.uoId===event.target.value).map(([id,t])=>opt(id,t,'')).join('');
});
function mount(){
 document.body.dataset.livroTheme=state.settings.theme;
 const picker=el('consoleId');if(picker){
 const active=state.catalog.consoles.filter(x=>x.active);
 const desired=picker.value||localStorage.getItem('profile-consoleId');
 if([...picker.options].some((o,i)=>o.value!==active[i]?.id||o.textContent!==active[i]?.name)||picker.options.length!==active.length){
 picker.replaceChildren(...active.map(c=>new Option(c.name,c.id)));picker.value=active.some(x=>x.id===desired)?desired:active[0]?.id||'';localStorage.setItem('profile-consoleId',picker.value);
 }
 }
 if(!timer){timer=setInterval(poll,8000);document.addEventListener('visibilitychange',poll);}
}
Object.assign(window,{adminCatalog:activeCatalog,adminUI:ui,adminMount:mount,adminSettings:()=>({...state.settings}),adminDeadline:deadline,adminAlarmActions:alarmsMarkup});
})();
