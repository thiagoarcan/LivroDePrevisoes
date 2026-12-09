/* Jornada pessoal integrada ao calendário e ao perfil do Livro. */
(() => {
  'use strict';
  const storeKey = 'turno-jornada-pessoal-v2';
  const x = value => String(value ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
  const today = () => stamp(new Date());
  const moment = (d, h) => new Date(d+'T'+String(h).padStart(2,'0')+':00');
  const local = date => stamp(date)+'T'+date.toTimeString().slice(0,5);
  const minutes = (a,b) => Math.round((b-a)/60000);
  const duration = n => (n<0?'−':'')+Math.floor(Math.abs(n)/60)+'h'+String(Math.abs(n)%60).padStart(2,'0');
  const between = (d,r) => r.start<=d && d<=r.end;
  const countDays = (a,b) => (Date.parse(b)-Date.parse(a))/86400000+1;
  const groupIds = [1,2,3,4,5];
  const shifts = {'7':'Diurno · 07h às 19h','19':'Noturno · 19h às 07h'};
  const codes = {'':'Sem código manual',FPA:'Falta previamente avisada',FNA:'Falta não avisada',APA:'Atraso previamente avisado',ANA:'Atraso não avisado',SCPA:'Saída cedo previamente avisada',SCNA:'Saída cedo não avisada',L:'Ausência prevista em lei',S:'Serviço externo',PT:'Permuta',HE:'Hora extra',HC:'Horas a compensar',CP:'Compensação',EM:'Esquecimento de marcação',EP:'Exames periódicos',AC:'Atraso de condução da empresa',FM:'Falha na marcação',LM:'Licença médica',CF:'Cobre férias',JUS:'Justiça',FE:'Férias'};
  const scopes = {default:'Todas as jornadas',weekend:'Finais de semana',school:'Férias escolares',weekdayRegular:'Dias úteis fora de férias escolares',weekendRegular:'Fins de semana fora de férias escolares',weekdaySchool:'Dias úteis em férias escolares',weekendSchool:'Fins de semana em férias escolares',date:'Data específica'};
  const empty = () => ({profile:{},professionals:{},records:{},hiddenLegacy:{},workplace:{},colors:{},groups:[],tolerances:[],overrides:[],periods:[],vacations:[],swaps:[],uses:[],alarms:[],school:[],history:[]});
  let data = Object.assign(empty(),JSON.parse(localStorage.getItem(storeKey)||'{}'));
  let editor = null, feedback = '', timer, geoWatch, lastInside, lastLocationKey;
  const config = 'Configurações de jornada', main='Jornada';
  const routes = {record:'Frequência',absence:'Ausências',swap:'Permutas',use:'Banco de horas',period:'Férias e períodos',vacation:'Férias e períodos',profile:config,group:config,tolerance:config,override:config,professionals:'Grupos de turno',colors:config,workplace:'Local de trabalho',alarm:'Alarmes de jornada',school:'Alarmes de jornada'};
  const collections = {group:'groups',tolerance:'tolerances',override:'overrides',period:'periods',vacation:'vacations',swap:'swaps',use:'uses',alarm:'alarms',school:'school'};
  const names = {record:'Editar ponto',absence:'Registrar ausência',swap:'Permuta',use:'Utilização do banco',period:'Período aquisitivo',vacation:'Parcela de férias',profile:'Perfil do operador',group:'Mudança de grupo',tolerance:'Tolerância por marcação',override:'Ajuste da escala',professionals:'Profissionais por grupo',colors:'Cores da escala',workplace:'Local de trabalho',alarm:'Alarme de jornada',school:'Férias escolares'};
  const latest = (rows,date) => rows.filter(r=>r.date<=date).sort((a,b)=>b.date.localeCompare(a.date))[0];
  let importGroup;
  function group(date, alarms=false) {
    return Number(latest(data.groups.filter(r=>!alarms||r.sync==='yes'),date)?.group||importGroup||$('groupId').value);
  }
  function position(date,g) {
    const epoch=Date.parse(date+'T00:00Z')/86400000+25569;
    return cycle[((epoch%35+35)%35)+1][g-1];
  }
  function planned(date,g=group(date)) {
    return data.overrides.find(r=>r.date===date)?.shift || position(date,g);
  }
  function legacy(date) {
    return typeof personalPeriod==='function' ? personalPeriod(date)?.kind : '';
  }
  function priorRecord(date){
    const prefix='jornada-demo-'+$('groupId').value+'-'+$('consoleId').value+'-'+date+'-';
    for(const n of (date===day?[night,!night]:planned(date)==='19'?[true,false]:[false,true])){
      if(data.hiddenLegacy[prefix+n])continue;
      const saved=localStorage.getItem(prefix+n);if(!saved)continue;
      let r;try{r=JSON.parse(saved)}catch{continue}
      if(!r||!r.entry&&!r.exit&&!r.note)continue;
      const asTime=t=>/^\d{2}:\d{2}$/.test(t||'');
      return {entry:asTime(r.entry)?date+'T'+r.entry:'',exit:asTime(r.exit)?(n&&r.exit<'19:00'?next(date):date)+'T'+r.exit:'',shift:n?'19':'7',note:r.note||'',source:'manual',legacyKey:prefix+n};
    }
  }
  const recordFor=date=>data.records[date]||priorRecord(date)||{};
  function codeFor(date,baseCode,alarm=false) {
    const record=recordFor(date), received=data.swaps.find(r=>r.worked===date);
    if(data.vacations.some(r=>between(date,r))||legacy(date)==='Férias') return 'Férias';
    if(record.absent||legacy(date)==='Ausência') return 'Ausência';
    if(data.swaps.some(r=>r.ceded===date)) return 'Permuta cedida';
    const original=planned(date,group(date,alarm));
    const code=received?.shift || (data.groups.length||data.overrides.some(r=>r.date===date)||alarm ? original : baseCode??original);
    if(['7','19'].includes(code)) return code;
    if((record.entry||record.exit) && record.shift) return record.shift==='8'?'Administrativo':record.shift;
    return code==='0'?'F':code;
  }
  function calculate(date,now=new Date()) {
    const r=recordFor(date), code=codeFor(date), original=planned(date), received=data.swaps.find(s=>s.worked===date);
    const normal=Number(received?.shift||original)||0;
    const h=code==='Administrativo'?8:Number(code)||0;
    const entry=r.entry?new Date(r.entry):null, exit=r.exit?new Date(r.exit):null;
    const start=h===8?entry:h?moment(date,h):null;
    const end=h===8?exit:start?new Date(start.valueOf()+12*3600000):null;
    const future=date>stamp(now), finished=!future&&end&&!(r.source==='gps'&&r.visits?.length&&!exit)&&(now>=end||entry&&exit&&exit<=now);
    const a=h?(entry||(finished?start:null)):null, b=h?(exit||(finished?end:null)):null;
    const tolerance=Number(latest(data.tolerances,date)?.minutes||0);
    const diff=(a,b)=>{const n=finished&&a&&b?minutes(a,b):0;return Math.abs(n)>tolerance?n:0};
    const early=diff(a,start),late=diff(end,b),off=!normal&&h>0;
    let worked=finished&&a&&b?Math.max(0,minutes(a,b)):0;
    let gross=off?worked:Math.max(0,early)+Math.max(0,late);
    let missing=code==='Ausência'&&normal&&new Date(moment(date,normal).getTime()+43200000)<=now?720:off?0:Math.max(0,-early)+Math.max(0,-late);
    if(h && r.visits?.length && r.source==='gps' && data.workplace.mode==='periods') {
      const closed=r.visits.filter(v=>v.end&&new Date(v.end)<=now);
      worked=closed.reduce((n,v)=>n+minutes(new Date(v.start),new Date(v.end)),0);
      const inside=closed.reduce((n,v)=>n+Math.max(0,minutes(Math.max(start,new Date(v.start)),Math.min(end,new Date(v.end)))),0);
      gross=off?worked:finished&&worked-inside>tolerance?worked-inside:0;
      missing=!off&&finished&&720-inside>tolerance?720-inside:0;
    }
    const bank=r.code==='HC'?gross:r.code==='CP'?-(off?worked:missing):Math.max(0,Math.min(Number(r.bank)||0,gross));
    const extra=r.code==='HC'||r.code==='CP'&&off?0:gross-Math.max(0,bank);
    const label=({'7':'Diurno','19':'Noturno',F:'Folga',null:'Saída de turno'})[code]||code;
    const status=future?'Previsão':!start?label:finished?!entry&&!exit?'Jornada presumida':!entry||!exit?'Marcação incompleta':'Registrado':start>now&&!entry?'Previsto':'Em andamento';
    const occurrence=code==='Férias'?'FE':received||code==='Permuta cedida'?'PT':r.code||(gross?'HE':'');
    return {date,group:group(date),h,start,end,a,b,worked,missing,extra,bank,gross,label,status,future,code:occurrence,planned:normal&&code!=='Permuta cedida'&&code!=='Férias'?720:0,record:r};
  }
  function balance(end) {
    return Object.keys(data.records).filter(d=>d<=end).reduce((n,d)=>n+calculate(d).bank,0)-data.uses.filter(r=>r.date<=end).reduce((n,r)=>n+Number(r.minutes),0);
  }
  const monthDates=()=>Array.from({length:new Date(Number(day.slice(0,4)),Number(day.slice(5,7)),0).getDate()},(_,i)=>day.slice(0,8)+String(i+1).padStart(2,'0'));
  function commit(label,change) {
    const previous=data;
    data=structuredClone(data);
    try {
      change();
      validate();
      const diff=[];
      for(const k of Object.keys(data).filter(k=>k!=='history')){
        const indexed=v=>Array.isArray(v)?Object.fromEntries(v.map(r=>[r.id,r])):v;
        const a=indexed(previous[k]),b=indexed(data[k]);
        for(const key of new Set([...Object.keys(a),...Object.keys(b)])){
          if(JSON.stringify(a[key])!==JSON.stringify(b[key]))diff.push({field:k+' / '+key,before:a[key]??null,after:b[key]??null});
        }
      }
      if(diff.length) data.history.push({at:new Date().toISOString(),label,diff});
      localStorage.setItem(storeKey,JSON.stringify(data));
    } catch(e) {data=previous;throw e}
  }
  function requireValue(test,message){if(!test)throw Error(message)}
  function validate(){
    const check=requireValue;
    for(const list of [data.tolerances,data.groups,data.overrides])check(new Set(list.map(r=>r.date)).size===list.length,'Já existe uma definição nessa data.');
    for(const [i,r] of data.vacations.entries()){
      check(r.start<=r.end && data.periods.some(p=>p.id===r.period),'Revise o período aquisitivo e as datas da parcela.');
      check(!data.vacations.slice(i+1).some(p=>p.start<=r.end&&r.start<=p.end),'As parcelas de férias se sobrepõem.');
    }
    for(const p of data.periods){
      const used=data.vacations.filter(v=>v.period===p.id).reduce((n,v)=>n+countDays(v.start,v.end),0);
      check(p.start<=p.end && Number(p.sold)+used<=Number(p.days),'Revise as datas e o saldo de dias do período.');
      check(!p.reminder||p.deadline,'Informe o prazo do lembrete.');
    }
    const dates=new Set();
    for(const r of data.swaps){
      check(r.worked||r.ceded,'Informe pelo menos uma data da permuta.');
      for(const [key,d] of [['worked',r.worked],['ceded',r.ceded]])if(d){
        check(!dates.has(d),'Esta jornada já participa de uma permuta.');dates.add(d);
        check(!data.vacations.some(p=>between(d,p))&&legacy(d)!=='Férias','A permuta coincide com férias.');
        check(['7','19'].includes(planned(d))===(key==='ceded'),'A jornada cedida deve ser um plantão e a trabalhada deve ser uma folga.');
      }
    }
    for(const u of data.uses)check(u.date<=today()&&Number(u.minutes)>0,'Informe uma utilização positiva até hoje.');
    for(const r of data.school)check(r.start<=r.end,'Revise as datas das férias escolares.');
    for(const r of data.alarms)check(r.scope!=='date'||r.date,'Informe a data específica.');
    for(const [d,r] of Object.entries(data.records)){
      const c=calculate(d);
      if(['Férias','Ausência','Permuta cedida'].includes(c.label))continue;
      check(!(r.entry||r.exit)||c.h,'Selecione o turno de referência.');
      check(r.shift!=='8'||r.entry&&r.exit,'Informe entrada e saída do administrativo.');
      const a=r.entry?new Date(r.entry):c.start,b=r.exit?new Date(r.exit):c.end;
      check(!a||!b||a<b,'A saída deve ocorrer depois da entrada.');
      check(!Number(r.bank)||Number(r.bank)<=c.gross,'O crédito excede as horas extras apuradas.');
    }
  }
  const button=(label,action,value='')=>'<button type="button" data-k="'+x(label)+'" data-j-act="'+action+'" data-j-val="'+x(value)+'">'+x(label)+'</button>';
  const nav=name=>button(name,'go',name);
  const open=(kind,id='')=>button(id?'Editar':names[kind],'open',kind+'|'+id);
  const card=(title,body)=>'<section class="card" data-container="'+x(title)+'"><h3>'+x(title)+'</h3>'+body+'</section>';
  const actions=items=>'<div class="actions">'+items.join('')+'</div>';
  const row=(title,body,buttons='')=>'<div class="choice"><strong>'+x(title)+'</strong><p>'+x(body)+'</p>'+buttons+'</div>';
  const range=r=>br(r.start)+' a '+br(r.end);
  const groupLabel=g=>'G'+g+(data.professionals[g]?' · '+data.professionals[g]:'');
  const listing=(kind,describe)=>data[collections[kind]].map(r=>row(...describe(r),open(kind,r.id))).join('');
  const monthControl=()=>'<label>Mês de referência<input type="month" data-j-month value="'+day.slice(0,7)+'" required></label>';
  let selectedGroupDate;
  const shiftDate=(date,delta)=>{const result=new Date(date+'T12:00');result.setDate(result.getDate()+delta);return stamp(result)};
  function changeGroupMonth(date,delta){
    const result=new Date(date+'T12:00'),dom=result.getDate();
    result.setDate(1);result.setMonth(result.getMonth()+delta);
    const length=new Date(result.getFullYear(),result.getMonth()+1,0).getDate();
    result.setDate(Math.min(dom,length));return stamp(result);
  }
  const groupStyle=`
    .j-group-calendar{display:grid;grid-template-columns:repeat(7,minmax(0,1fr));gap:3px;text-align:center;margin-block:12px}
    .j-group-calendar b{font-size:.82rem}
    .j-group-calendar button{min-width:0;min-height:40px;padding:2px;margin:0}
    .j-group-calendar [data-in-week=true]{box-shadow:inset 0 -4px 0 var(--teal)}
    .j-group-calendar [aria-pressed=true],.j-group-week tr[data-selected=true]{outline:2px solid var(--teal);outline-offset:-2px}
    .j-group-calendar [aria-current=date],.j-group-week tr[aria-current=date]{border:1px solid var(--teal)}
    .j-group-controls{display:flex;gap:5px;align-items:center;justify-content:space-between;flex-wrap:wrap}
    .j-group-week{border-collapse:collapse;width:100%;font-size:clamp(.75rem,2.8vw,.96rem);table-layout:fixed}
    .j-group-week :is(th,td){padding:5px 2px;overflow-wrap:anywhere;text-align:center}
    .j-group-week tr{height:46px;border-bottom:1px solid var(--line)}
    .j-group-week tbody tr{cursor:pointer}
    .j-group-week th button{min-width:0;font:inherit;padding:2px;margin:0}
    .j-group-week small{display:block;font-weight:400}
    .j-group-week [data-g]{color:var(--group-light);font-weight:600}
    body:is([data-livro-theme=dark],[data-livro-theme=industrial]) .j-group-week [data-g]{color:var(--group-dark)}
  `;
  function groupSchedule(){
    const selected=selectedGroupDate||today(),first=selected.slice(0,8)+'01';
    const d=new Date(selected+'T12:00'),leading=new Date(first+'T12:00').getDay(),length=new Date(d.getFullYear(),d.getMonth()+1,0).getDate();
    const start=shiftDate(selected,-d.getDay()),end=shiftDate(start,6),current=today();
    const show=localStorage.getItem('turno-mostrar-profissionais')==='true';
    const weekdays=['Dom','Seg','Ter','Qua','Qui','Sex','Sáb'];
    const shades=[['#126653','#93dbc4'],['#215e95','#9acfff'],['#704699','#e0b7ff'],['#854811','#ffc48d'],['#93365f','#f5acc8']];
    const col=g=>'data-g="'+g+'" style="--group-light:'+shades[g-1][0]+';--group-dark:'+shades[g-1][1]+'"';
    const pickButton=(date,label)=>'<button type="button" data-k="'+br(date)+'" aria-label="'+br(date)+'" aria-pressed="'+(date===selected)+'" '+(date===current?'aria-current="date"':'')+' data-in-week="'+(start<=date&&date<=end)+'" data-j-act="groupDate" data-j-val="'+date+'">'+label+'</button>';
    const days=Array.from({length},(_,i)=>{const date=first.slice(0,8)+String(i+1).padStart(2,'0');return pickButton(date,i+1)});
    const header='<div class="j-group-controls">'+button('Mês anterior','groupDate',changeGroupMonth(selected,-1))+'<strong>'+x(d.toLocaleDateString('pt-BR',{month:'long',year:'numeric'}))+'</strong>'+button('Próximo mês','groupDate',changeGroupMonth(selected,1))+'</div>';
    const calendar='<div class="j-group-calendar" data-container="Calendário de grupos">'+weekdays.map(v=>'<b>'+v+'</b>').join('')+'<span></span>'.repeat(leading)+days.join('')+'</div>';
    const controls='<div class="j-group-controls">'+button('Semana anterior','groupDate',shiftDate(selected,-7))+'<label>'+br(start).slice(0,5)+' – '+br(end)+'<input type="date" aria-label="Selecionar data da semana" data-j-group-date value="'+selected+'"></label>'+button('Próxima semana','groupDate',shiftDate(selected,7))+'</div>';
    const rows=weekdays.map((weekday,i)=>{const date=shiftDate(start,i);return '<tr data-j-act="groupDate" data-j-val="'+date+'" data-selected="'+(selected===date)+'" '+(current===date?'aria-current="date"':'')+'><th scope="row">'+pickButton(date,br(date).slice(0,5)+'<small>'+weekday+'</small>')+'</th>'+groupIds.map(g=>'<td '+col(g)+'>'+({'7':'Dia','19':'Noite',F:'Folga',null:'Saída'})[position(date,g)]+'</td>').join('')+'</tr>'});
    const table='<table class="j-group-week"><thead><tr><th scope="col">Data</th>'+groupIds.map(g=>'<th scope="col" '+col(g)+'>G'+g+(show&&data.professionals[g]?'<small>'+x(data.professionals[g])+'</small>':'')+'</th>').join('')+'</tr></thead><tbody>'+rows.join('')+'</tbody></table>';
    return card('Calendário de turnos',actions([button('Hoje','groupDate',current),open('professionals')])+header+calendar+controls+table+'<p>Dia · 07h–19h. Noite · 19h–07h. Saída · término do turno noturno.</p><label><input type="checkbox" data-j-group-names '+(show?'checked':'')+'> Mostrar profissionais cadastrados</label>');
  }
  function dayCard(){
    const c=calculate(day);
    return card(br(day)+' · '+c.label,'<p>'+x([groupLabel(c.group),c.status,c.code].filter(Boolean).join(' · '))+'</p><dl><dt>Entrada</dt><dd>'+x(c.a?local(c.a).replace('T',' · '):'—')+'</dd><dt>Saída</dt><dd>'+x(c.b?local(c.b).replace('T',' · '):'—')+'</dd><dt>Horas trabalhadas</dt><dd>'+duration(c.worked)+'</dd></dl>'+actions([open('record',day),button('Registrar entrada','punch','entry'),button('Registrar saída','punch','exit'),button('Jornada de hoje','today'),button('Abrir livro desta jornada','book')]));
  }
  function punchDate(field,now=new Date()){
    const current=stamp(now),prev=new Date(now);prev.setDate(prev.getDate()-1);
    const previous=stamp(prev),r=recordFor(previous),c=calculate(current,now);
    if(codeFor(previous)==='19'&&(now.getHours()<7||field==='exit'&&now.getHours()<19&&(r.entry&&!r.exit||now.getHours()<12&&(!c.start||c.start>now))))return previous;
    return current;
  }
  function journeyOverview(){
    const now=new Date(),date=stamp(now);
    let upcoming=null;
    for(let d=date,n=0;n<75;n++,d=next(d)){
      const candidate=calculate(d,now);
      if(candidate.start>now){upcoming=candidate;break}
      const vacation=data.vacations.find(v=>between(d,v));
      if(vacation)d=vacation.end;
    }
    const alarm=upcomingAlarms(now)[0],pending=Object.keys(data.records).filter(k=>k<=date&&calculate(k).status==='Marcação incompleta'&&!['EM','FM'].includes(data.records[k].code)).sort().reverse();
    return dayCard()+card('Próxima jornada',upcoming?row(br(upcoming.date)+' · '+upcoming.label,local(upcoming.start).slice(11)+' – '+local(upcoming.end).slice(11),nav('Escala')):'<p>Sem jornada prevista nos próximos períodos consultados.</p>')+card('Próximo alarme',alarm?row(alarm.label,alarm.time.toLocaleString('pt-BR'),nav('Alarmes de jornada')):nav('Alarmes de jornada'))+(pending.length?card('Marcações para revisar',pending.slice(0,3).map(d=>row(br(d),'Marcação incompleta',open('record',d))).join('')):'');
  }
  function movements(end){
    const result=[];
    for(const r of data.swaps)for(const key of ['worked','ceded']){
      const d=r[key]; if(!d||d>end||key==='worked'&&data.records[d]?.absent)continue;
      const h=key==='worked'?Number(r.shift):Number(planned(d));
      const finish=key==='worked'&&data.records[d]?.exit?new Date(data.records[d].exit):new Date(moment(d,h).valueOf()+43200000);
      if(finish<=new Date())result.push({group:r.group,date:d,delta:key==='worked'?1:-1});
    }
    return result.sort((a,b)=>b.date.localeCompare(a.date));
  }
  function summary(){
    const dates=monthDates(), days=dates.map(d=>calculate(d)),end=dates.at(-1)<today()?dates.at(-1):today(),before=dates[0]+'';
    const prev=new Date(before+'T12:00');prev.setDate(prev.getDate()-1);
    const previous=balance(stamp(prev)<today()?stamp(prev):today()),final=balance(end);
    const totals=days.reduce((sum,d)=>{for(const k of Object.keys(sum))sum[k]+=d[k];return sum},{planned:0,worked:0,missing:0,extra:0});
    const moves=movements(end);
    return monthControl()+card('Apuração mensal',metrics([['Horas previstas',totals.planned],['Horas trabalhadas',totals.worked],['Faltas',totals.missing],['Horas extras',totals.extra]]))+card('Banco de horas',metrics([['Saldo anterior',previous],['Horas do mês',final-previous],['Saldo final',final]]))+card('Permutas por grupo',groupIds.map(g=>{
      const list=moves.filter(m=>m.group==g),prior=list.filter(m=>m.date<before).reduce((n,m)=>n+m.delta,0),all=list.reduce((n,m)=>n+m.delta,0);
      return '<details><summary>'+x(groupLabel(g))+' · saldo '+all+' dia(s)</summary><p>Anterior '+prior+' · No mês '+(all-prior)+'</p>'+list.map(m=>'<p>'+br(m.date)+' · '+(m.delta>0?'+1 trabalhei':'−1 me cobriram')+'</p>').join('')+'</details>';
    }).join(''))+button('Exportar C04 em Excel','export');
  }
  function metrics(items){return '<dl>'+items.map(([label,n])=>'<dt>'+x(label)+'</dt><dd>'+duration(n)+'</dd>').join('')+'</dl>'}
  const supported=[main,config,'Frequência','Ausências','Permutas','Banco de horas','Férias e períodos','Grupos de turno','Resumo mensal','Local de trabalho','Alarmes de jornada','Histórico de jornada'];
  function content(p){
    if(p===main)return journeyOverview()+actions(['Frequência','Ausências','Permutas','Férias e períodos','Banco de horas','Resumo mensal','Grupos de turno',config].map(nav));
    if(p==='Frequência')return monthControl()+monthDates().map(d=>{const c=calculate(d);return row(br(d)+' · '+c.label,[c.status,duration(c.worked),c.code,c.record.reason].filter(Boolean).join(' · '),open('record',d))}).join('');
    if(p==='Ausências')return open('absence')+Object.keys(data.records).filter(d=>data.records[d].absent).sort().reverse().map(d=>row(br(d),[data.records[d].absenceType,data.records[d].code,data.records[d].reason].join(' · '),open('record',d))).join('');
    if(p==='Permutas')return open('swap')+listing('swap',r=>[groupLabel(r.group),[r.worked?'Trabalhei em '+br(r.worked):'',r.ceded?'Me cobriram em '+br(r.ceded):'',r.colleague].filter(Boolean).join(' · ')])+nav('Resumo mensal');
    if(p==='Banco de horas'){
      const credits=Object.keys(data.records).sort().reverse().map(d=>({d,c:calculate(d)})).filter(({c})=>c.bank);
      return card('Saldo em '+br(day),'<strong>'+duration(balance(day))+'</strong>')+actions([open('use'),nav('Frequência')])+card('Créditos e compensações',credits.map(({d,c})=>row(br(d),duration(c.bank),open('record',d))).join('')||'<p>Sem créditos ou compensações.</p>')+card('Utilizações',listing('use',r=>[br(r.date)+' · '+duration(Number(r.minutes)),r.note])||'<p>Sem utilizações.</p>');
    }
    if(p==='Férias e períodos')return card('Períodos aquisitivos',open('period')+listing('period',r=>{
      const used=data.vacations.filter(v=>v.period===r.id).reduce((n,v)=>n+countDays(v.start,v.end),0);
      return [range(r),r.days+' dias de direito · '+r.sold+' vendidos · '+used+' utilizados · saldo '+(r.days-r.sold-used)+(r.deadline?' · prazo '+br(r.deadline):'')];
    }))+card('Parcelas de férias',(data.periods.length?open('vacation'):'<p>Cadastre o período aquisitivo para lançar uma parcela.</p>')+listing('vacation',r=>[range(r),countDays(r.start,r.end)+' dias corridos']));
    if(p==='Grupos de turno')return groupSchedule();
    if(p==='Resumo mensal')return summary();
    if(p===config)return card('Perfil e identificação',row(data.profile.name||'Meu perfil',['Grupo inicial G'+$('groupId').value,'Console C'+$('consoleId').value,data.profile.key,data.profile.registration].filter(Boolean).join(' · '),open('profile')))+card('Mudanças de grupo','<p>Grupo vigente em '+br(day)+': G'+group(day)+' · Alarmes G'+group(day,true)+'</p>'+open('group')+listing('group',r=>[groupLabel(r.group),'Vigência '+br(r.date)]))+card('Tolerância por marcação',open('tolerance')+listing('tolerance',r=>[r.minutes+' minutos','Vigência '+br(r.date)]))+card('Ajustes da escala',open('override')+listing('override',r=>[br(r.date),shifts[r.shift]||'Folga']))+actions([open('colors'),nav('Grupos de turno'),nav('Férias e períodos'),nav('Alarmes de jornada'),nav('Local de trabalho'),nav('Histórico de jornada')]);
    if(p==='Histórico de jornada')return data.history.length?data.history.slice().reverse().map(r=>'<details><summary>'+x(r.label)+' · '+x(new Date(r.at).toLocaleString('pt-BR'))+'</summary>'+r.diff.map(c=>'<p>'+x(c.field)+'</p><p>Anterior · '+x(JSON.stringify(c.before))+'</p><p>Novo · '+x(JSON.stringify(c.after))+'</p>').join('')+'</details>').join(''):'<p>As alterações de jornada aparecerão aqui.</p>';
    if(p==='Local de trabalho')return card('Registro por localização','<p>A localização é verificada enquanto esta página está aberta e o navegador permite o acesso. O monitoramento em segundo plano depende do aplicativo Android.</p>'+open('workplace')+(data.workplace.lat!==undefined?'<p>'+x(data.workplace.lat)+', '+x(data.workplace.lon)+' · '+x(data.workplace.radius)+' m</p>'+(data.workplace.open?'<p>Jornada aberta em '+br(data.workplace.open)+'</p>':'')+button(geoWatch!=null?(data.workplace.open?'Registrar saída agora e pausar':'Parar monitoramento'):data.workplace.open?'Retomar monitoramento':'Iniciar monitoramento','monitor'):'')+'<p id="j-location-status" role="status"></p>');
    if(p==='Alarmes de jornada'){
      const upcoming=upcomingAlarms();
      return card('Alarmes da escala','<p>O aviso aparece com o protótipo aberto. O alarme exato com a tela desligada depende do Android.</p>'+open('alarm')+listing('alarm',r=>[r.label,(r.enabled?'Ativo':'Desativado')+' · '+scopes[r.scope]+' · '+shifts[r.shift]+' · '+r.offset+' min em relação à '+(r.anchor==='start'?'entrada':'saída')]))+card('Férias escolares',open('school')+listing('school',r=>[range(r),r.note||'Férias escolares']))+card('Próximos avisos',upcoming.slice(0,10).map(a=>row(a.label,a.time.toLocaleString('pt-BR'))).join('')||'<p>Nenhum aviso nos próximos 45 dias.</p>');
    }
  }
  const inputs=(label,name,type,value='',attr='')=>'<label data-k="'+x(label)+'">'+x(label)+'<input name="'+name+'" type="'+type+'" value="'+x(value)+'" '+attr+'></label>';
  const opts=(label,name,options,value='',required=true)=>'<label data-k="'+x(label)+'">'+x(label)+'<select name="'+name+'" '+(required?'required':'')+'>'+Object.entries(options).map(([key,title])=>'<option value="'+x(key)+'" '+(String(key)===String(value)?'selected':'')+'>'+x(title)+'</option>').join('')+'</select></label>';
  const checkbox=(title,name,on)=>'<label data-k="'+x(title)+'"><input type="checkbox" name="'+name+'" '+(on?'checked':'')+'> '+x(title)+'</label>';
  const groupChoices=()=>Object.fromEntries(groupIds.map(g=>[g,groupLabel(g)]));
  function form(){
    const {kind,id}=editor;
    const obj=kind==='record'?data.records[id]||priorRecord(id):collections[kind]?data[collections[kind]].find(r=>r.id===id):data[kind];
    const r=obj||{},d=kind==='record'?id:day;
    const input=(title,key,type='text',fallback='',attr='')=>inputs(title,key,type,r[key]??fallback,attr);
    const date=(title,key,defaultDate=d,attr='required')=>input(title,key,'date',defaultDate,attr);
    const number=(title,key,initial,min=0,max='')=>input(title,key,'number',initial,'required step="1" min="'+min+'" '+(max!==''?'max="'+max+'"':''));
    const startEnd=()=>date('Início','start')+date('Término inclusivo','end');
    const options=(title,key,items,defaultValue)=>opts(title,key,items,r[key]??defaultValue);
    const codeChoices=Object.fromEntries(Object.entries(codes).map(([k,v])=>[k,k?k+' · '+v:v]));
    let fields='';
    if(kind==='record'){
      const c=calculate(d);
      fields='<p>'+br(d)+' · '+x(c.label)+' · '+x(c.status)+'</p>'+opts('Turno de referência','shift',{'':'Seguir a escala',...shifts,'8':'Administrativo'},r.shift||'',false)+input('Entrada','entry','datetime-local',c.start&&!r.exit&&!r.entry?local(c.start):'')+input('Saída','exit','datetime-local',c.end&&!r.exit&&!r.entry?local(c.end):'')+opts('Ocorrência C04','code',Object.fromEntries(Object.entries(codeChoices).filter(([k])=>!['PT','FE'].includes(k))),r.code,false)+input('Motivo','reason')+input('Observação do relatório','note')+input('Responsável pela revisão','reviewer')+number('Destinar extras ao banco (minutos)','bank',0)+checkbox('Ausência nesta data','absent',r.absent)+inputs('Observação para o histórico','correction','text');
      if(r.visits?.length)fields+='<p>Visitas GPS · '+x(r.visits.map(v=>v.start+' → '+(v.end||'em andamento')).join(' / '))+'</p>';
    }
    if(kind==='absence')fields=startEnd()+input('Tipo de ausência','absenceType','text','','required')+options('Código C04','code',Object.fromEntries(Object.entries(codeChoices).filter(([k])=>k&&!['FE','PT'].includes(k))),'FPA')+input('Motivo','reason','text','','required')+checkbox('Manter as marcações existentes no intervalo','reviewConflicts',false);
    if(kind==='swap')fields=date('Trabalhei pelo colega (+1)','worked',!['7','19'].includes(planned(d))?d:'','')+date('O colega trabalhou por mim (−1)','ceded',['7','19'].includes(planned(d))?d:'','')+options('Grupo do colega','group',groupChoices(),1)+options('Turno que trabalhei','shift',shifts,'7')+input('Colega','colleague');
    if(kind==='use')fields=date('Data da utilização','date')+number('Duração em minutos','minutes',60,1)+input('Motivo da utilização','note');
    if(kind==='period')fields=startEnd()+number('Dias de direito','days',30,1)+number('Dias vendidos','sold',0)+date('Prazo de utilização','deadline','','')+checkbox('Lembrar no prazo de utilização','reminder',r.reminder);
    if(kind==='vacation')fields=options('Período aquisitivo','period',Object.fromEntries(data.periods.map(p=>[p.id,range(p)])),data.periods[0]?.id)+startEnd()+checkbox('Manter marcações existentes para revisão','reviewConflicts',false);
    if(kind==='group')fields=date('Vigência','date')+options('Novo grupo','group',groupChoices(),group(d))+options('Alarmes','sync',{yes:'Atualizar para o novo grupo',no:'Manter grupo anterior'},'yes');
    if(kind==='tolerance')fields=date('Vigência','date')+number('Tolerância em minutos','minutes',0)+checkbox('Recalcular jornadas com vigência anterior a hoje','recalc',false);
    if(kind==='override')fields=date('Data da escala','date')+options('Programação ajustada','shift',{'0':'Folga',...shifts},'7');
    if(kind==='profile')fields=input('Nome do operador','name')+input('Chave','key')+input('Matrícula','registration')+input('Responsável pela revisão','reviewer')+opts('Grupo inicial','group',groupChoices(),$('groupId').value)+opts('Console','console',Object.fromEntries(Array.from({length:16},(_,i)=>[i+1,'C'+(i+1)])),$('consoleId').value);
    if(kind==='professionals')fields=groupIds.map(g=>input('Profissional do G'+g,g)).join('');
    if(kind==='colors')fields=Object.entries({'7':['Diurno','#b6e3ce'],'19':['Noturno','#cddcf0'],F:['Folga e saída','#e8ece9'],'Férias':['Férias','#f6db96']}).map(([k,[label,color]])=>input(label,k,'color',color)).join('');
    if(kind==='workplace')fields=input('Latitude','lat','number','','required step="any" min="-90" max="90"')+input('Longitude','lon','number','','required step="any" min="-180" max="180"')+button('Usar localização atual','locate')+number('Raio da área (metros)','radius',150,1)+options('Apuração de visitas','mode',{firstLast:'Primeira entrada e última saída',periods:'Somar períodos dentro da área'},'firstLast');
    if(kind==='alarm')fields=input('Nome do alarme','label','text','','required')+options('Aplicar em','scope',scopes,'default')+date('Data (para regra específica)','date',d,'')+options('Turno','shift',shifts,'7')+options('Referência','anchor',{start:'Entrada',end:'Saída'},'start')+number('Antecedência (valor negativo) ou atraso em minutos','offset',0,-1440,1440)+checkbox('Alarme ativo','enabled',r.enabled!==false);
    if(kind==='school')fields=startEnd()+input('Descrição','note');
    const remove=collections[kind]&&id||kind==='record'&&obj;
    return '<form class="card" id="j-editor" data-container="'+x(names[kind])+'"><h3>'+x(names[kind])+'</h3>'+fields+'<p data-j-error role="alert"></p><div class="actions"><button type="submit" data-k="Salvar">Salvar</button>'+button('Cancelar','cancel')+(remove?button('Remover','remove'):'')+'</div></form>';
  }
  function render(p){
    if(!supported.includes(p)){editor=null;feedback='';return null}
    if(editor?.page!==p)editor=null;
    const body=editor?form():content(p);
    return '<div id="jornada-pane">'+(p!==main&&!editor?button('Voltar à jornada','go',main):'')+'<p role="status" data-j-feedback>'+x(feedback)+'</p>'+body+'</div>';
  }
  function saveForm(form){
    const {kind,id}=editor,values=Object.fromEntries(new FormData(form));
    for(const el of form.querySelectorAll('[type=checkbox]'))values[el.name]=el.checked;
    const r={...values}; delete r.recalc;delete r.reviewConflicts;delete r.correction;
    commit(values.correction||names[kind],()=>{
      if(kind==='record'){
        const before=recordFor(id);
        data.records[id]={...before,...r,source:r.entry===before.entry&&r.exit===before.exit?before.source:'manual'};
      }else if(kind==='absence'){
        requireValue(r.start<=r.end,'A data final antecede o início.');
        requireValue(values.reviewConflicts||!Object.keys(data.records).some(d=>between(d,r)),'Confirme a manutenção das marcações existentes.');
        for(let d=r.start;d<=r.end;d=next(d))data.records[d]={...data.records[d],absent:true,absenceType:r.absenceType,reason:r.reason,code:r.code};
      }else if(collections[kind]){
        if(kind==='tolerance')requireValue(values.recalc||r.date>=today()&&(!id||data.tolerances.find(t=>t.id===id)?.date>=today()),'Confirme o recálculo das jornadas anteriores.');
        if(kind==='vacation')requireValue(values.reviewConflicts||!Object.keys(data.records).some(d=>between(d,r)&&!data.records[d].absent),'Confirme a manutenção das marcações existentes.');
        const list=data[collections[kind]],i=list.findIndex(el=>el.id===id);r.id=id||crypto.randomUUID();
        if(i<0)list.push(r);else list[i]=r;
        if(kind==='swap'&&data.records[r.worked])data.records[r.worked].bank=0;
      }else data[kind]=r;
    });
    if(kind==='profile'){
      $('groupId').value=r.group;$('consoleId').value=r.console;
      for(const key of ['groupId','consoleId'])$(key).dispatchEvent(new Event('change'));
    }
    editor=null;feedback='Alteração salva.';draw();
  }
  const base64=s=>Uint8Array.from(atob(s),c=>c.charCodeAt(0));
  const encoder=new TextEncoder();
  function zipStore(parts){
    // Standard ZIP local headers, central directory and end record. XLSX supports stored entries.
    const crcTable=Uint32Array.from({length:256},(_,i)=>{let c=i;for(let n=0;n<8;n++)c=(c&1)?0xedb88320^(c>>>1):c>>>1;return c>>>0});
    const localParts=[],directory=[];let offset=0,size=0;
    for(const [path,bytes] of Object.entries(parts)){
      const name=encoder.encode(path),l=new Uint8Array(30+name.length),c=new Uint8Array(46+name.length);
      const a=new DataView(l.buffer),b=new DataView(c.buffer);
      let crc=0xffffffff;for(const v of bytes)crc=crcTable[(crc^v)&255]^(crc>>>8);crc=(crc^0xffffffff)>>>0;
      a.setUint32(0,0x04034b50,true);a.setUint16(4,20,true);a.setUint32(14,crc,true);
      a.setUint32(18,bytes.length,true);a.setUint32(22,bytes.length,true);a.setUint16(26,name.length,true);l.set(name,30);
      b.setUint32(0,0x02014b50,true);b.setUint16(4,20,true);b.setUint16(6,20,true);b.setUint32(16,crc,true);
      b.setUint32(20,bytes.length,true);b.setUint32(24,bytes.length,true);b.setUint16(28,name.length,true);
      b.setUint32(42,offset,true);c.set(name,46);localParts.push(l,bytes);directory.push(c);offset+=l.length+bytes.length;size+=c.length;
    }
    const end=new Uint8Array(22),v=new DataView(end.buffer);
    v.setUint32(0,0x06054b50,true);v.setUint16(8,directory.length,true);v.setUint16(10,directory.length,true);v.setUint32(12,size,true);v.setUint32(16,offset,true);
    return new Blob([...localParts,...directory,end],{type:'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'});
  }
  async function exportC04(){
    if(!window.modeloC04)await new Promise((resolve,reject)=>{const script=document.createElement('script');script.src='c04/modelo.js';script.onload=resolve;script.onerror=()=>reject(Error('Modelo C04 indisponível.'));document.head.append(script)});
    const stream=new Blob([base64(window.modeloC04)]).stream().pipeThrough(new DecompressionStream('gzip'));
    const bundle=await new Response(stream).json(),parts=Object.fromEntries(Object.entries(bundle).map(([k,v])=>[k,base64(v)]));
    const values=new Map(),number=(ref,n)=>values.set(ref,'><v>'+n+'</v></c>');
    const xmlText=v=>x(String(v).replace(/_x[0-9a-f]{4}_/gi,s=>'_x005F_'+s.slice(1)).replace(/[\u0000-\u0008\u000b\u000c\u000e-\u001f\ufffe\uffff]/g,c=>'_x'+c.charCodeAt(0).toString(16).padStart(4,'0')+'_'));
    const text=(ref,s)=>{if(s)values.set(ref,' t="inlineStr"><is><t xml:space="preserve">'+xmlText(s)+'</t></is></c>')};
    const month=new Date(day+'T12:00').toLocaleDateString('pt-BR',{month:'long'}).toUpperCase();
    const prof=data.profile,days=monthDates().map(d=>calculate(d));
    number('E5',Number(day.slice(0,4)));text('J5',month);text('Q5',prof.key);text('W5',prof.name);text('AE5',prof.registration);
    for(const [i,d] of days.entries()){
      const idx=11+3*i,r=d.record;
      number('B'+idx,i+1);number('K'+idx,d.group);text('N'+idx,({'7':'07 x 19','19':'19 x 07','8':'Administrativo'})[d.h]||'FOLGA');
      if(d.a)number('E'+idx,(d.a.getHours()*60+d.a.getMinutes())/1440);
      if(d.b)number('H'+idx,(d.b.getHours()*60+d.b.getMinutes())/1440);
      text('Q'+idx,r.console||(d.h?'C'+$('consoleId').value:''));text('T'+idx,d.code);text('W'+idx,d.label==='Férias'?'FÉRIAS':r.reason||codes[d.code]&&d.code&&codes[d.code]);
      text('AO'+idx,r.reviewer||prof.reviewer);if(!d.future)number('Z'+idx,d.worked/1440);
      text('AC'+idx,[d.status,d.future&&!d.h?d.label:'',d.a?'E '+(r.entry?'inf.':'pres.'):'',d.b?'S '+(r.exit?'inf.':'pres.'):'',d.missing?'Falta '+duration(d.missing):'',d.extra?'Extra '+duration(d.extra):'',d.bank?'Banco '+duration(d.bank):'',r.visits?.length?'GPS '+r.visits.map(v=>v.start+' / '+(v.end||'em andamento')).join(', '):'',r.note].filter(Boolean).join(' · '));
    }
    const sum=(key,pred=()=>true)=>days.filter(pred).reduce((n,d)=>n+d[key],0);
    values.set('Z106','><f>SUM(Z11:Z101)</f><v>'+sum('worked')/1440+'</v></c>');
    text('E109','Horas trabalhadas apuradas. E = entrada, S = saída, inf. = informada, pres. = presumida.\nFaltantes '+duration(sum('missing'))+' | Extras '+duration(sum('extra'))+' | Créditos '+duration(sum('bank',d=>d.bank>0))+' | Consumos '+duration(-sum('bank',d=>d.bank<0))+'\nPrevistas na escala '+duration(sum('planned'))+' | Jornadas em previsão '+duration(sum('planned',d=>d.future||d.status==='Previsto')));
    const path='xl/worksheets/sheet1.xml',sheet=new TextDecoder().decode(parts[path]);
    const updated=sheet.replace(/<c r="([A-Z]+[0-9]+)"( s="[0-9]+")?(?: [^>]*?)?(?:\/>|>[\s\S]*?<\/c>)/g,(match,ref,style='')=>{
      if(!values.has(ref))return match;const output='<c r="'+ref+'"'+style+values.get(ref);values.delete(ref);return output;
    });
    requireValue(!values.size,'O modelo C04 não contém todos os campos da apuração.');
    parts[path]=encoder.encode(updated);
    const url=URL.createObjectURL(zipStore(parts)),a=document.createElement('a');a.href=url;
    const clean=v=>String(v||'').toUpperCase().replace(/[<>:"/\\|?*\u0000-\u001f]/g,' ').trim();
    a.download='C'+$('consoleId').value.padStart(2,'0')+' - CNCL_OCORRENCIA_DE_PONTO_'+month+'_'+day.slice(0,4)+(prof.key?'_'+clean(prof.key):'')+(prof.name?' - '+clean(prof.name):'')+'.xlsx';
    a.click();setTimeout(()=>URL.revokeObjectURL(url),30000);
  }
  function upcomingAlarms(now=new Date(),horizon=45){
    if(!data.alarms.length&&!data.periods.some(p=>p.reminder))return [];
    const result=[],todayDate=stamp(now),limit=new Date(now);limit.setDate(limit.getDate()+horizon);
    const from=new Date(now);from.setDate(from.getDate()-1);
    for(let date=stamp(from);date<=stamp(limit);date=next(date)){
      const shift=codeFor(date,undefined,true);if(!['7','19'].includes(shift))continue;
      const weekday=new Date(date+'T12:00').getDay(),weekend=weekday===0||weekday===6,school=data.school.some(r=>between(date,r));
      const detailed=(weekend?'weekend':'weekday')+(school?'School':'Regular');
      const rank=r=>r.scope==='date'&&r.date===date?4:r.scope===detailed?3:r.scope==='school'&&school?2:r.scope==='weekend'&&weekend?1:r.scope==='default'?0:-1;
      const applicable=data.alarms.filter(r=>r.shift===shift&&rank(r)>=0);
      const best=Math.max(-1,...applicable.map(rank));
      for(const r of applicable.filter(r=>r.enabled&&rank(r)===best)){
        const time=new Date(moment(date,shift).valueOf()+((r.anchor==='end'?720:0)+Number(r.offset))*60000);
        if(time>=now&&time<=limit)result.push({label:r.label,time,id:r.id+date});
      }
    }
    for(const p of data.periods.filter(p=>p.reminder&&p.deadline>=todayDate)){
      const time=moment(p.deadline,9);if(time>=now&&time<=limit)result.push({label:'Prazo de utilização das férias',time,id:p.id+p.deadline});
    }
    return result.sort((a,b)=>a.time-b.time);
  }
  function arm(){
    clearTimeout(timer);
    const upcoming=upcomingAlarms(),first=upcoming[0];
    if(!first){if(data.alarms.length||data.periods.some(p=>p.reminder))timer=setTimeout(arm,86400000);return}
    const delay=first.time-Date.now();
    timer=setTimeout(()=>{
      if(Date.now()>=first.time.getTime()){
        const title=upcoming.filter(a=>a.time.getTime()===first.time.getTime()).map(a=>a.label).join(' · ');
        const alert=document.createElement('dialog');alert.setAttribute('aria-label','Alarme de jornada');alert.innerHTML='<h3>Alarme de jornada</h3><p>'+x(title)+'</p><button>Reconhecer</button>';
        document.body.append(alert);alert.querySelector('button').onclick=()=>alert.close();alert.onclose=()=>alert.remove();alert.showModal();
      }
      arm();
    },Math.max(5,Math.min(delay+5,86400000)));
  }
  function geostatus(text){const el=document.getElementById('j-location-status');if(el)el.textContent=text}
  function sample(pos){
    const w=data.workplace,rad=n=>n*Math.PI/180,latitude=pos.coords.latitude,longitude=pos.coords.longitude;
    const hav=Math.sin(rad(latitude-Number(w.lat))/2)**2+Math.cos(rad(latitude))*Math.cos(rad(Number(w.lat)))*Math.sin(rad(longitude-Number(w.lon))/2)**2;
    const distance=12742000*Math.asin(Math.min(1,Math.sqrt(hav))),radius=Number(w.radius),accuracy=pos.coords.accuracy;
    if(!Number.isFinite(accuracy)||accuracy>radius/2||Math.abs(distance-radius)<accuracy){geostatus('Aguardando uma posição com precisão suficiente para confirmar a passagem.');return}
    const inside=distance<=radius;
    geostatus((inside?'Dentro':'Fora')+' da área · '+Math.round(distance)+' m do centro · precisão '+Math.round(pos.coords.accuracy)+' m');
    if(inside===lastInside)return;
    if(lastInside===undefined&&!inside&&!w.open){lastInside=false;return}
    const now=new Date(pos.timestamp),ts=local(now),yesterday=new Date(now);yesterday.setDate(yesterday.getDate()-1);
    let d=lastLocationKey||w.open;
    if(inside||!d){
      const candidates=[stamp(yesterday),stamp(now),next(stamp(now))].map(date=>calculate(date,now)).filter(c=>c.start&&now>=new Date(c.start-2*3600000)&&now<c.end).sort((a,b)=>Math.abs(a.start-now)-Math.abs(b.start-now));
      d=candidates[0]?.date||stamp(now);
    }
    try{
      commit('Registro de localização',()=>{
        const r=data.records[d]||{},visits=(r.visits||[]).map(v=>({...v})),last=visits.at(-1);
        if(inside){if(!last||last.end)visits.push({start:ts,end:''})}else if(last&&!last.end&&ts>=last.start)last.end=ts;else return;
        const auto=r.source==='gps'||!r.entry&&!r.exit;
        data.records[d]={...r,visits,...(auto?{source:'gps',entry:visits[0].start,exit:visits.at(-1).end,shift:r.shift||(['7','19'].includes(planned(d))?planned(d):now.getHours()>=6&&now.getHours()<18?'7':'19')}:{})};
        data.workplace.open=inside?d:'';
      });lastInside=inside;lastLocationKey=inside?d:null;
    }catch(e){geostatus(e.message)}
  }
  function mount(p){
    const colors=data.colors;
    let css=document.getElementById('j-colors');
    if(!css){css=document.createElement('style');css.id='j-colors';document.head.append(css)}
    css.textContent=groupStyle+Object.entries(colors).filter(([,v])=>/^#[\da-f]{6}$/i.test(v)).map(([k,v])=>['F','7','19','Férias'].includes(k)?'#grid button[data-shift="'+k+'"]'+(k==='F'?',#grid button[data-shift="null"]':'')+'{background:'+v+';color:#152329}':'').join('');
    arm();
    const pane=document.getElementById('jornada-pane');if(!pane)return;
    const showError=e=>{const node=pane.querySelector('[data-j-error]')||pane.querySelector('[data-j-feedback]');if(node)node.textContent=e.message||String(e)};
    const f=pane.querySelector('form');if(f)f.onsubmit=e=>{e.preventDefault();try{saveForm(f)}catch(err){showError(err)}};
    const m=pane.querySelector('[data-j-month]');if(m)m.onchange=()=>{if(m.value){day=m.value+'-01';calendarMonth=m.value;const h=codeFor(day);if(h==='7'||h==='19')night=h==='19';draw()}};
    const picker=pane.querySelector('[data-j-group-date]');if(picker)picker.onchange=()=>{if(picker.value&&picker.validity.valid){selectedGroupDate=picker.value;draw()}};
    const toggle=pane.querySelector('[data-j-group-names]');if(toggle)toggle.onchange=()=>{localStorage.setItem('turno-mostrar-profissionais',String(toggle.checked));draw()};
    pane.onclick=async e=>{
      const target=e.target.closest('[data-j-act]');if(!target)return;
      const action=target.dataset.jAct,val=target.dataset.jVal;
      try{
        if(action==='groupDate'){selectedGroupDate=val;draw()}
        if(action==='go'){editor=null;feedback='';go(val)}
        if(action==='open'){const [kind,id]=val.split('|');if(kind==='workplace')requireValue(geoWatch==null,'Pause o monitoramento para alterar a área da empresa.');editor={kind,id,page:p};feedback='';draw()}
        if(action==='cancel'){editor=null;feedback='';draw()}
        if(action==='remove'&&confirm('Remover este lançamento?')){
          const {kind,id}=editor;
          commit('Remoção · '+names[kind],()=>{if(kind==='record'){const legacy=priorRecord(id);if(legacy)data.hiddenLegacy[legacy.legacyKey]=true;delete data.records[id]}else data[collections[kind]]=data[collections[kind]].filter(r=>r.id!==id)});
          editor=null;feedback='Lançamento removido.';draw();
        }
        if(action==='today'){day=punchDate('entry');calendarMonth=day.slice(0,7);night=codeFor(day)==='19';draw()}
        if(action==='book'){const code=codeFor(day);calendarMonth=day.slice(0,7);if(code==='7'||code==='19'){night=code==='19';go('Livro')}else go('Escolher turno')}
        if(action==='punch'){const d=day===today()?punchDate(val):day;editor={kind:'record',id:d,page:p};feedback='Confira o horário e salve a marcação.';draw();const form=document.getElementById('j-editor'),r=recordFor(d);form.elements.entry.value=r.entry||'';form.elements.exit.value=r.exit||'';form.elements[val].value=local(new Date());form.elements[val].focus()}
        if(action==='export'){await exportC04();pane.querySelector('[data-j-feedback]').textContent='Relatório Excel gerado.'}
        if(action==='locate'){
          requireValue(navigator.geolocation,'O navegador não disponibiliza localização.');
          navigator.geolocation.getCurrentPosition(pos=>{if(f?.isConnected){if(pos.coords.accuracy>40){showError(Error('Precisão acima de 40 m. Tente novamente próximo à entrada da empresa.'));return}f.elements.lat.value=pos.coords.latitude;f.elements.lon.value=pos.coords.longitude}},err=>showError(Error('Localização indisponível · '+err.message)),{enableHighAccuracy:true,timeout:20000});
        }
        if(action==='monitor'){
          requireValue(navigator.geolocation,'O navegador não disponibiliza localização.');
          if(geoWatch!=null){
            if(data.workplace.open)commit('Saída ao pausar a marcação',()=>{
              const record=data.records[data.workplace.open],visit=record?.visits?.at(-1),now=local(new Date());
              if(visit&&!visit.end){requireValue(now>=visit.start,'O horário de saída antecede a entrada.');visit.end=now;if(record.source==='gps')record.exit=now}
              data.workplace.open='';
            });
            navigator.geolocation.clearWatch(geoWatch);geoWatch=null;lastInside=undefined;lastLocationKey=null;draw();geostatus('Monitoramento encerrado.')
          }
          else {geoWatch=navigator.geolocation.watchPosition(sample,err=>geostatus('Localização indisponível · '+err.message),{enableHighAccuracy:true,timeout:30000});draw();geostatus('Aguardando localização.')}
        }
      }catch(err){showError(err)}
    };
  }
  window.jornadaUI=render;window.jornadaMount=mount;window.jornadaShift=codeFor;window.jornadaGroup=group;
  window.jornadaReload=()=>{data=Object.assign(empty(),JSON.parse(localStorage.getItem(storeKey)||'{}'));editor=null;draw()};
  window.jornadaValidateSnapshot=function(serialized,groupId){
    const root=typeof serialized==='string'?JSON.parse(serialized):serialized,shape=empty();
    requireValue(root&&typeof root==='object'&&!Array.isArray(root),'Dados da jornada inválidos.');
    for(const [k,initial] of Object.entries(shape)){
      if(root[k]===undefined&&k==='hiddenLegacy')continue;
      requireValue(root[k]&&typeof root[k]==='object'&&Array.isArray(root[k])===Array.isArray(initial),'Estrutura de jornada inválida · '+k);
      if(Array.isArray(initial))requireValue(root[k].every(r=>r&&typeof r==='object'&&!Array.isArray(r)),'Entrada inválida · '+k);
    }
    const isDate=d=>typeof d==='string'&&/^\d{4}-\d\d-\d\d$/.test(d)&&Number.isFinite(Date.parse(d))&&new Date(d).toISOString().slice(0,10)===d;
    const validGroup=g=>groupIds.includes(Number(g));
    if(root.profile.group)requireValue(validGroup(root.profile.group),'Grupo inicial inválido.');
    const rowsWithDates={groups:['date'],tolerances:['date'],overrides:['date'],uses:['date'],periods:['start','end'],vacations:['start','end'],school:['start','end']};
    for(const [k,fields] of Object.entries(rowsWithDates))for(const row of root[k])requireValue(fields.every(f=>isDate(row[f])),'Data inválida · '+k);
    for(const [d,r] of Object.entries(root.records)){
      requireValue(isDate(d)&&r&&typeof r==='object'&&!Array.isArray(r),'Registro de frequência inválido.');
      for(const key of ['entry','exit'])requireValue(!r[key]||Number.isFinite(new Date(r[key]).getTime()),'Marcação inválida.');
    }
    for(const r of root.alarms)requireValue(typeof r.label==='string'&&r.label.trim()&&Object.hasOwn(scopes,r.scope)&&Object.hasOwn(shifts,r.shift)&&['start','end'].includes(r.anchor)&&Math.abs(Number(r.offset))<=1440&&(r.scope!=='date'||isDate(r.date)),'Alarme de jornada inválido.');
    for(const r of root.groups)requireValue(validGroup(r.group),'Mudança de grupo inválida.');
    for(const r of root.overrides)requireValue(['0','7','19'].includes(String(r.shift)),'Ajuste de escala inválido.');
    for(const r of root.swaps)requireValue(validGroup(r.group)&&Object.hasOwn(shifts,r.shift)&&(!r.worked||isDate(r.worked))&&(!r.ceded||isDate(r.ceded)),'Permuta inválida.');
    for(const r of root.history)requireValue(Array.isArray(r.diff),'Histórico de jornada inválido.');
    const previous=data;
    try{data=Object.assign(shape,root);importGroup=groupId||root.profile.group;validate()}finally{data=previous;importGroup=undefined}
    return true;
  };
  window.jornadaImportNative=async function(envelope,password=''){
    const format='br.com.controleturno.backup';
    if(envelope?.format!==format)return null;
    requireValue(envelope.version===1,'Versão da cópia de jornada incompatível.');
    requireValue(window.crypto?.subtle,'A restauração requer um navegador com criptografia disponível.');
    const stored=base64(envelope.payload);
    requireValue(stored.length<=64*1024*1024,'O arquivo excede 64 MiB.');
    let clear=stored;
    if(envelope.protection==='none'){
      const hash=new Uint8Array(await crypto.subtle.digest('SHA-256',stored)),expected=base64(envelope.sha256);
      requireValue(expected.length===hash.length&&hash.every((v,i)=>v===expected[i]),'Arquivo de backup corrompido.');
    }else if(envelope.protection==='aes256-gcm'){
      requireValue(password,'Informe a senha usada ao exportar a cópia.');
      const iv=base64(envelope.iv),salt=base64(envelope.salt);
      requireValue(iv.length===12&&salt.length===16,'Cabeçalho da cópia inválido.');
      const material=await crypto.subtle.importKey('raw',encoder.encode(password),'PBKDF2',false,['deriveKey']);
      const key=await crypto.subtle.deriveKey({name:'PBKDF2',salt,iterations:210000,hash:'SHA-256'},material,{name:'AES-GCM',length:256},false,['decrypt']);
      try{clear=await crypto.subtle.decrypt({name:'AES-GCM',iv,additionalData:encoder.encode(format+'/1')},key,stored)}catch{throw Error('Senha incorreta ou cópia danificada.')}
    }else throw Error('Proteção de backup desconhecida.');
    const payload=JSON.parse(new TextDecoder().decode(clear));
    requireValue(payload.cycleVersion===1&&payload.c04Version===1,'Versão da escala ou do modelo C04 incompatível.');
    const native=payload.data,result=empty();
    requireValue(native&&typeof native==='object'&&!Array.isArray(native),'Conteúdo de jornada inválido.');
    const arr=key=>{const list=native[key]??[];requireValue(Array.isArray(list),'Coleção inválida · '+key);return list};
    const obj=key=>{const value=native[key]??{};requireValue(value&&typeof value==='object'&&!Array.isArray(value),'Cadastro inválido · '+key);return value};
    const rows=(key,convert=r=>r)=>arr(key).map((r,i)=>({...r,id:r.id||key+'-'+i,...convert(r)}));
    result.profile=obj('profile');result.professionals=obj('professionals');result.workplace=obj('workplace');
    result.records=Object.fromEntries(Object.entries(obj('records')).map(([d,r])=>[d,{...r,shift:String(r.shift||''),visits:(r.visits||[]).map(v=>({start:v.in,end:v.out||''})),source:(r.visits?.length&&r.entrySource!=='manual'&&r.exitSource!=='manual')?'gps':'manual'}]));
    result.groups=rows('groups',r=>({sync:r.syncAlarms===false?'no':'yes'}));result.tolerances=rows('tolerances');
    result.overrides=Object.entries(obj('overrides')).map(([date,shift])=>({id:'override-'+date,date,shift:String(shift)}));
    result.periods=rows('periods');result.vacations=rows('vacations');result.uses=rows('uses');
    result.swaps=rows('swaps',r=>({group:r.partnerGroup||(r.worked&&groupIds.find(g=>position(r.worked,g)===String(r.shift)))||1,shift:String(r.shift)}));
    result.alarms=rows('alarms',r=>({shift:String(r.shift),enabled:r.enabled!==false}));result.school=rows('schoolHolidays');
    result.colors=Object.fromEntries(Object.entries(obj('calendarColors')).map(([k,v])=>[({day:'7',night:'19',rest:'F',vacation:'Férias'})[k]||k,String(v).startsWith('#')?v:'#'+v]));
    result.history=arr('history').map(r=>({at:r.timestamp,label:r.note||'Alteração',diff:[{field:r.path,before:r.before,after:r.after}]}));
    const serialized=JSON.stringify(result);window.jornadaValidateSnapshot(serialized,result.profile.group);return serialized;
  };
})();
