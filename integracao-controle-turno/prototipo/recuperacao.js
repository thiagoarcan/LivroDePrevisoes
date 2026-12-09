/* Mantém a versão original disponível quando uma base local não pode ser lida. */
window.inicioSaudavel = (() => {
  const tipos = {
    'preview-ledger-v1':'lista', 'preview-absence-v1':'lista', 'turno-review-v1':'lista',
    'livro-rules':'lista', 'livro-widths':'objeto', 'livro-admin-v1':'objeto',
    'turno-jornada-pessoal-v2':'objeto', 'preview-context-v1':'objeto', 'turno-equipe-v1':'objeto'
  };
  const ilegíveis = new Map();
  try {
    for (const [nome,tipo] of Object.entries(tipos)) {
      const original=localStorage.getItem(nome);
      if(original===null)continue;
      try {
        const valor=JSON.parse(original);
        if(!valor || typeof valor!=='object' || Array.isArray(valor)!==(tipo==='lista'))throw Error();
      } catch { ilegíveis.set(nome,original); }
    }
  } catch {
    document.body.textContent='O navegador não liberou o armazenamento local. Abra este HTML diretamente no navegador para registrar dados neste aparelho.';
    return false;
  }
  if(!ilegíveis.size)return true;
  const main=document.createElement('main'), section=document.createElement('section');
  main.append(section);document.body.replaceChildren(main);
  section.innerHTML='<h1>Recuperar dados locais</h1><p>Uma parte da base não pôde ser lida. Baixe a cópia original antes de reiniciar essa parte. Os outros registros serão preservados.</p><ul></ul><button>Baixar cópia original</button> <button disabled>Reiniciar os itens listados</button>';
  for(const chave of ilegíveis.keys()){
    const li=document.createElement('li');li.textContent=chave;section.querySelector('ul').append(li);
  }
  const [baixar,reiniciar]=section.querySelectorAll('button');
  baixar.onclick=()=>{
    const arquivo=new Blob([JSON.stringify(Object.fromEntries(ilegíveis),null,2)],{type:'application/json'});
    const a=document.createElement('a');a.href=URL.createObjectURL(arquivo);a.download='turno-recuperacao-original.json';
    a.click();setTimeout(()=>URL.revokeObjectURL(a.href),1000);reiniciar.disabled=false;
  };
  reiniciar.onclick=()=>{
    if(!confirm('Você guardou a cópia original? Reiniciar somente os itens listados?'))return;
    for(const chave of ilegíveis.keys())localStorage.removeItem(chave);
    location.reload();
  };
  return false;
})();
