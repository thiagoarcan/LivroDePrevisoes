/* Sincronização consentida entre dois navegadores na mesma rede local. */
const equipe = (() => {
  const storage = 'turno-equipe-v1';
  const state = JSON.parse(localStorage.getItem(storage) || 'null') ||
    { device: crypto.randomUUID(), seen: {}, conflicts: [], last: '' };
  let connection, channel, chunks, remoteReady = false, transmitting = false;
  let signal = '', status = 'Desconectado';
  const save = () => localStorage.setItem(storage, JSON.stringify(state));
  const teamRows = () => rows.filter(r => r[0] === 'Equipe');
  const note = message => {
    status = message;
    if ($('peerStatus')) $('peerStatus').textContent = status;
  };
  function fingerprint(row) {
    const data = {...row[6]};
    delete data._peerClock;
    return JSON.stringify([...row.slice(0,6),data]);
  }
  function observe() {
    let changed = false;
    for (const row of teamRows()) {
      const data = row[6] ||= {};
      const id = data._peerId ||= crypto.randomUUID();
      const signature = fingerprint(row);
      if (state.seen[id] === signature) continue;
      const clock = data._peerClock ||= {};
      clock[state.device] = (clock[state.device] || 0) + 1;
      state.seen[id] = signature;
      changed = true;
    }
    if (changed) save();
  }
  function dominates(a,b) {
    return Object.keys(b).every(key => (a[key] || 0) >= b[key]);
  }
  function validRow(r) {
    if (!Array.isArray(r) || r.length!==7 || r[0]!=='Equipe' || typeof r[2]!=='boolean') return false;
    if (!/^\d{4}-\d\d-\d\d$/.test(r[1]) || typeof r[5]!=='string') return false;
    const incomplete=r[6]?.partial===true;
    if (!(incomplete && !r[3]) && !/^\d{4}-\d\d-\d\d$/.test(r[3])) return false;
    if (!(incomplete && !r[4]) && !/^\d\d:\d\d$/.test(r[4])) return false;
    const d=r[6];
    return d && /^[a-zA-Z0-9-]{1,80}$/.test(d._peerId) && !Object.hasOwn(Object.prototype,d._peerId) &&
      d._peerClock && Object.keys(d._peerClock).length>0 && Object.entries(d._peerClock).every(([k,v])=>
        /^[a-f0-9-]{36}$/i.test(k) && Number.isSafeInteger(v) && v>0);
  }
  function merge(incoming) {
    if (!Array.isArray(incoming) || !incoming.every(validRow)) throw Error('Dados de equipe inválidos.');
    observe();
    const byId = new Map(teamRows().map(r => [r[6]._peerId,r]));
    for (const other of incoming) {
      const { _peerId:id, _peerClock:remote } = other[6];
      const local = byId.get(id);
      if (local && dominates(local[6]._peerClock, remote)) continue;
      if (local && !dominates(remote,local[6]._peerClock)) {
        if (!state.conflicts.some(c=>c[6]._peerId===id && fingerprint(c)===fingerprint(other)))
          state.conflicts.push(other);
        continue;
      }
      if (local) rows[rows.indexOf(local)] = other; else rows.push(other);
      byId.set(id,other);
      state.conflicts=state.conflicts.filter(c=>c[6]._peerId!==id || !dominates(remote,c[6]._peerClock));
      state.seen[id] = fingerprint(other);
    }
    state.last = new Date().toISOString();
    save(); draw();
  }
  function resolve(index, useOther) {
    const other=state.conflicts[index], i=rows.findIndex(r=>r[6]?._peerId===other[6]._peerId);
    if(i<0)return;
    const local=rows[i], version={...local[6]._peerClock};
    for(const [key,v] of Object.entries(other[6]._peerClock)) version[key]=Math.max(version[key]||0,v);
    version[state.device]=(version[state.device]||0)+1;
    rows[i]=useOther?other:local;
    rows[i][6]._peerClock=version;
    state.seen[other[6]._peerId]=fingerprint(rows[i]);
    state.conflicts.splice(index,1);
    save();draw();
  }
  function disconnect() {
    if (channel) { channel.onclose=null;channel.close(); }
    if (connection) connection.close();
    channel=connection=null; chunks=null; remoteReady=false; signal=''; transmitting=false;
    note('Desconectado');
  }
  async function sendRows(reply=false) {
    if(channel?.readyState!=='open'||transmitting) return;
    const current=channel;transmitting=true;
    try {
      observe();
      const message=JSON.stringify(teamRows());
      current.send(JSON.stringify({type:'begin',reply}));
      for(let i=0;i<message.length;i+=2048){
        while(current.bufferedAmount>131072){
          if(current.readyState!=='open')throw Error('Conexão interrompida.');
          await new Promise(r=>setTimeout(r,20));
        }
        current.send(JSON.stringify({type:'part',text:message.slice(i,i+2048)}));
      }
      current.send('{"type":"end"}');
      note(reply?'Registros de equipe enviados.':'Registros enviados. Aguardando resposta.');
    }catch(e){note(e.message)}finally{transmitting=false}
  }
  function bind(c) {
    channel=c;
    c.onopen=()=>{note('Aparelhos conectados.');if(page==='Compartilhar livro')draw()};
    c.onclose=()=>{chunks=null;note('Conexão encerrada. Os registros continuam no aparelho.')};
    c.onmessage=async e=>{
      try{
        const m=JSON.parse(e.data);
        if(m.type==='begin'){chunks={parts:[],size:0,reply:m.reply===true};return}
        if(m.type==='part'&&chunks&&typeof m.text==='string'){
          chunks.size+=m.text.length;if(chunks.size>32000000)throw Error('Transferência muito grande.');
          chunks.parts.push(m.text);return;
        }
        if(m.type==='end'&&chunks){
          const packet=chunks;chunks=null;
          merge(JSON.parse(packet.parts.join('')));
          if(!packet.reply)await sendRows(true);
          note(state.conflicts.length?'Transferência concluída. Revise as alterações simultâneas.':'Sincronização concluída.');
        }
      }catch(error){chunks=null;note(error.message)}
    };
  }
  async function prepare(mode) {
    try {
      if(typeof RTCPeerConnection==='undefined')throw Error('Este navegador não oferece conexão direta WebRTC.');
      const input=$('peerInput').value.trim();
      if(mode==='finish'){
        if(!connection||!remoteReady)throw Error('Crie um convite neste aparelho primeiro.');
        const answer=JSON.parse(input);if(answer.type!=='answer')throw Error('Cole a resposta do outro aparelho.');
        await connection.setRemoteDescription(answer);remoteReady=false;note('Conectando…');return;
      }
      let offer;
      if(mode==='answer'){offer=JSON.parse(input);if(offer.type!=='offer')throw Error('Cole o convite recebido.')}
      disconnect();
      const pc=connection=new RTCPeerConnection({iceServers:[]});
      pc.ondatachannel=e=>bind(e.channel);
      pc.onconnectionstatechange=()=>{if(pc.connectionState==='failed')note('Conexão falhou. Confira a rede local e gere outro convite.')};
      if(offer){await pc.setRemoteDescription(offer);await pc.setLocalDescription(await pc.createAnswer())}
      else{bind(pc.createDataChannel('livro-equipe'));await pc.setLocalDescription(await pc.createOffer())}
      if(pc.iceGatheringState!=='complete') await new Promise(resolve=>{
        const timer=setTimeout(resolve,5000);
        pc.onicegatheringstatechange=()=>{if(pc.iceGatheringState==='complete'){clearTimeout(timer);resolve()}};
      });
      if(pc!==connection)return;
      signal=JSON.stringify(pc.localDescription);remoteReady=!offer;
      note(offer?'Entregue a resposta ao aparelho que criou o convite.':'Envie o convite ao segundo aparelho.');
      draw();
    } catch(e){note(e instanceof SyntaxError?'O código recebido está incompleto.':e.message)}
  }
  async function shareFile(){
    observe();
    const packet={formato:'livro-equipe',versao:1,registros:teamRows()};
    const file=new File([JSON.stringify(packet)],'previsoes-equipe.json',{type:'application/json'});
    try{
      if(navigator.canShare?.({files:[file]})){
        await navigator.share({files:[file],title:'Livro de equipe'});
        note('Arquivo entregue ao compartilhamento do aparelho.');
      }else{
        const url=URL.createObjectURL(file),link=document.createElement('a');
        link.href=url;link.download=file.name;link.click();setTimeout(()=>URL.revokeObjectURL(url),1000);
        note('Arquivo gerado. Envie-o ao outro aparelho.');
      }
    }catch(e){if(e.name!=='AbortError')note(e.message)}
  }
  async function receiveFile(input){
    const file=input.files?.[0];if(!file)return;
    try{
      if(file.size>32000000)throw Error('Arquivo acima de 32 MB.');
      const p=JSON.parse(await file.text());
      if(p?.formato!=='livro-equipe'||p.versao!==1||!Array.isArray(p.registros)||!p.registros.every(validRow))
        throw Error('Selecione um arquivo do livro de equipe.');
      if(!confirm('Receber '+p.registros.length+' versões de previsões neste livro de equipe?'))return;
      merge(p.registros);
      note('Registros recebidos. Envie uma cópia atualizada para sincronizar o outro aparelho.');
    }catch(e){note(e.message)}finally{input.value=''}
  }
  function view(){
    const action=(label,code)=>btn(label,'equipe.'+code);
    const conflicts=state.conflicts.map((r,i)=>{
      const local=teamRows().find(x=>x[6]._peerId===r[6]._peerId);
      return '<article class="record"><h3>Alterações simultâneas</h3><p>Neste aparelho · '+esc(local?.[5]||'')+' · '+esc(local?.[4]||'')+'</p><p>Recebida · '+esc(r[5])+' · '+esc(r[4])+'</p><details><summary>Comparar todos os campos</summary><pre>'+esc(JSON.stringify([local,r],null,2))+'</pre></details>'+action('Manter deste aparelho','resolve('+i+',false)')+action('Usar recebida','resolve('+i+',true)')+'</article>';
    }).join('');
    return '<p data-k="Livro compartilhado">O livro de equipe inclui as previsões dos consoles. Jornada e livro local ficam neste aparelho.</p><p role="status" id="peerStatus">'+esc(status)+'</p>'+
      (state.last?'<p>Última troca · '+esc(new Date(state.last).toLocaleString('pt-BR'))+'</p>':'')+
      (channel?.readyState==='open'?action('Sincronizar previsões','sendRows()')+action('Desconectar','close()'):
      '<p>Conecte os aparelhos à mesma rede Wi-Fi. No primeiro, crie o convite. No segundo, cole o convite e gere a resposta. Cole a resposta no primeiro para conectar.</p>'+
      action('Criar convite',"prepare('offer')")+
      '<label data-k="Código recebido">Código recebido<textarea id="peerInput" spellcheck="false"></textarea></label>'+
      action('Gerar resposta',"prepare('answer')")+action('Conectar com resposta',"prepare('finish')")+
      (signal?'<label data-k="Código para enviar">Código para enviar<textarea readonly id="peerOutput">'+esc(signal)+'</textarea></label>'+action('Selecionar código','selectCode()'):''))+
      '<details class="card"><summary>Enviar pelo compartilhamento do aparelho</summary><p>Envie o arquivo por Bluetooth ou pelo serviço de proximidade disponível no aparelho. Quem recebe importa o arquivo e devolve sua cópia atualizada.</p>'+
      action('Enviar registros da equipe','shareFile()')+'<label data-k="Receber registros">Receber registros da equipe<input type="file" accept=".json,application/json" onchange="equipe.receiveFile(this)"></label></details>'+conflicts;
  }
  return {observe,view,prepare,sendRows,resolve,shareFile,receiveFile,selectCode:()=>$('peerOutput').select(),close:()=>{disconnect();draw()}};
})();
