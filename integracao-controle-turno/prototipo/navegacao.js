(() => {
  const catalog = {
    Escala: ['Escala', 'Grupos de turno'],
    Livro: ['Livro', 'Painel operacional', 'Nova previsão', 'Registrar previsão', 'Previsão detalhada', 'Pendentes', 'Concluídas', 'Resumo do turno', 'Compartilhar livro', 'Grimório'],
    Jornada: ['Jornada', 'Frequência', 'Ausências', 'Permutas', 'Banco de horas', 'Férias e períodos', 'Resumo mensal', 'Histórico de jornada', 'Local de trabalho', 'Alarmes de jornada', 'Regramento', 'Configurações de jornada'],
    Configurações: ['Configurações', 'Cadastros', 'Alertas', 'Cores e temas', 'Diagnóstico', 'Backup e migração']
  };
  const shapes = {
    enter:'M14 3h6v18h-6M2 12h13m-5-5 5 5-5 5', exit:'M10 3H4v18h6m-1-9h13m-5-5 5 5-5 5', table:'M3 4h18v16H3zM3 9h18M9 9v11m6-11v11', sun:'M12 16a4 4 0 1 0 0-8 4 4 0 0 0 0 8m0-15v3m0 16v3M1 12h3m16 0h3', moon:'M19 16A9 9 0 0 1 8 4a9 9 0 1 0 11 12',
    menu:'M3 5h18M3 12h18M3 19h18', info:'M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18m0-10v6m0-10v1',
    book:'M3 4q5-1 9 2 4-3 9-2v15q-5-1-9 2-4-3-9-2zM12 6v15',
    calendar:'M3 6h18v15H3zM7 3v5m10-5v5M3 11h18', clock:'M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18m0-15v7l4 2',
    sliders:'M3 6h6m4 0h8M3 12h12m4 0h2M3 18h2m4 0h12M9 3v6m6 0v6M5 15v6',
    add:'M12 4v16M4 12h16', check:'m4 12 5 5L20 6', remove:'M4 6h16M9 6V3h6v3m3 0-1 15H7L6 6m4 4v7m4-7v7',
    edit:'m4 16 12-12 4 4L8 20l-5 1zM14 6l4 4', left:'m15 4-8 8 8 8', right:'m9 4 8 8-8 8',
    close:'m5 5 14 14M19 5 5 19', note:'M3 4h18v13H9l-6 4zM7 9h10m-10 4h6',
    share:'M12 15V3m-5 5 5-5 5 5M4 13v8h16v-8', down:'M12 3v12m-5-5 5 5 5-5M4 17v4h16v-4',
    bell:'M4 17h16l-2-4V9a6 6 0 0 0-12 0v4zM10 20q2 3 4 0',
    users:'M10 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8m-7 9v-2a7 7 0 0 1 14 0v2m0-16a4 4 0 0 1 0 7m2 3q3 1 3 5',
    swap:'M3 7h16l-4-4m6 14H5l4 4', report:'M4 3v18h17M8 17v-4m5 4V8m5 9V5',
    pin:'M12 21s7-7 7-12a7 7 0 0 0-14 0c0 5 7 12 7 12zm0-9a3 3 0 1 0 0-6 3 3 0 0 0 0 6',
    copy:'M8 8h13v13H8zM4 16H3V3h13v1', search:'M10 17a7 7 0 1 0 0-14 7 7 0 0 0 0 14m5-2 6 6',
    color:'M12 3s7 8 7 12a7 7 0 0 1-14 0c0-4 7-12 7-12z'
  };
  const rules = [
    [/registrar entrada/i,'enter'],[/registrar saída/i,'exit'],[/em tabela/i,'table'],[/formulário completo/i,'edit'],[/^07:00/,'sun'],[/^19:00/,'moon'],[/guardar|marcar resolvido/i,'check'],[/apagar/i,'remove'],[/menu lateral/i,'menu'],[/legenda|diagnóstico|regramento/i,'info'],[/anterior|voltar|desfazer/i,'left'],
    [/fechar|cancelar/i,'close'],[/remover|excluir|limpar/i,'remove'],[/salvar|confirmar|conclu|sincronizar|aplicar|reconhecer/i,'check'],
    [/editar|corrigir|ajustar/i,'edit'],[/duplicar|copiar/i,'copy'],[/nova|novo|adicionar|cadastrar|registrar/i,'add'],
    [/exportar|baixar|backup/i,'down'],[/compartilhar|enviar|importar/i,'share'],[/alarme|alerta/i,'bell'],
    [/coment|revisão|notas/i,'note'],[/configura|cadastro|perfil|filtrar/i,'sliders'],[/cores|tema/i,'color'],
    [/grupo|equipe/i,'users'],[/permuta|trocar/i,'swap'],[/local de trabalho/i,'pin'],[/painel|resumo|saldo|banco|histórico/i,'report'],
    [/escala|férias|ausência|período/i,'calendar'],[/jornada|pendente|frequência|turno atual|adiar/i,'clock'],
    [/livro|grimório|previsão/i,'book'],[/buscar|consultar/i,'search']
  ];
  const icon = name => rules.find(([match])=>match.test(name))?.[1] || 'right';
  const masks = Object.fromEntries(Object.entries(shapes).map(([key,path])=>[key,'url("data:image/svg+xml,'+encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><path d="'+path+'" fill="none" stroke="black" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/></svg>')+'")']));
  function decorate(button) {
    if(button.closest('dialog') || button.matches('[data-shift],.ledger-row,[data-j-act="groupDate"]') || /^\s*\d/.test(button.textContent)) return;
    const title=(button.getAttribute('aria-label') || button.textContent).trim();
    if(!title) return;
    button.title=title;
    button.classList.add('glyph');
    button.style.setProperty('--glyph',masks[icon(title)]);
  }
  const dialog=document.createElement('dialog');
  dialog.id='catalog';
  dialog.setAttribute('aria-labelledby','catalogTitle');
  dialog.innerHTML='<div class="drawer-head"><h2 id="catalogTitle"></h2><button type="button" aria-label="Fechar painel">×</button></div><input type="search" aria-label="Buscar função" placeholder="Buscar função"><div class="drawer-list"></div>';
  document.body.append(dialog);
  const search=dialog.querySelector('input'), list=dialog.querySelector('.drawer-list');
  const normalize=s=>s.normalize('NFD').replace(/[\u0300-\u036f]/g,'').toLowerCase();
  function row(title, glyph, handler, current) {
    const link=document.createElement('a');
    link.href='#screen';link.textContent=title;
    link.style.setProperty('--glyph',masks[glyph]);
    if(current) link.setAttribute('aria-current','page');
    link.onclick=e=>{e.preventDefault();dialog.close();handler()};
    list.append(link);
  }
  const aliases = {
    'Resumo mensal':'C04 Excel exportar competência horas extras',
    'Resumo do turno':'relatório previsões',
    'Local de trabalho':'GPS localização raio ponto automático',
    'Alarmes de jornada':'despertador Android escola',
    'Configurações de jornada':'perfil matrícula tolerância ajuste escala',
    'Jornada':'registrar entrada saída hoje marcar ponto',
    'Férias e períodos':'aquisitivo parcelas abono',
    'Backup e migração':'restaurar recuperar importar exportar',
    'Grimório':'anotações comentários revisão',
    'Previsão detalhada':'atividade prioridade alarme desenho'
  };
  function navigate(name){
    if(name==='Previsão detalhada') L.edit(-1,false);
    else if(name==='Registrar previsão') L.startTable();
    else go(name);
  }
  function showRoutes(){
    list.replaceChildren();
    for(const [section,routes] of Object.entries(catalog)){
      const matches=routes.filter(name=>normalize(name+' '+(aliases[name]||'')).includes(normalize(search.value.trim())));
      if(!matches.length)continue;
      const heading=document.createElement('h3');heading.textContent=section;list.append(heading);
      matches.forEach(name=>row(name,icon(name),()=>{navigate(name);const h=$('screen').querySelector('h2');if(h){h.tabIndex=-1;h.focus()}},page===name));
    }
    if(!list.children.length)list.textContent='Nenhuma função encontrada.';
  }
  $('openCatalog').onclick=()=>{search.hidden=false;search.value='';$('catalogTitle').textContent='Funções';showRoutes();dialog.showModal();search.focus()};
  search.oninput=showRoutes;
  $('openKey').onclick=()=>{
    search.hidden=true;$('catalogTitle').textContent='Comandos desta tela';list.replaceChildren();
    const listed=new Set();
    document.querySelectorAll('main button.glyph').forEach(b=>{
      if(b=== $('openKey') || !b.getClientRects().length || b.disabled)return;
      listed.add(b.title);
      row(b.title,icon(b.title),()=>{b.focus();b.scrollIntoView({block:'center'})},false);
    });
    dialog.showModal();
  };
  dialog.querySelector('button').onclick=()=>dialog.close();
  dialog.onclick=e=>{if(e.target===dialog && e.clientX>dialog.getBoundingClientRect().right)dialog.close()};
  const observer=new MutationObserver(records=>{
    for(const r of records){
      if(r.target.parentElement?.closest('button'))decorate(r.target.parentElement.closest('button'));
      if(r.target.matches?.('button'))decorate(r.target);
      for(const n of r.addedNodes){
        if(n.nodeType!==1)continue;
        if(n.matches('button'))decorate(n);
        n.querySelectorAll('button').forEach(decorate);
      }
    }
  });
  observer.observe(document.querySelector('main'),{subtree:true,childList:true,characterData:true});
  document.querySelectorAll('main button').forEach(decorate);
})();
