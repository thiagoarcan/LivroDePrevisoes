"""Executa a prévia em um tablet Android autorizado por USB e recolhe só o resultado do teste."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from threading import Event, Thread
import json
import secrets
import subprocess
from gerar_previa import empacotar

probe = """
<script>
(async()=>{
 const results={};
 try {
  results.viewport=[innerWidth,innerHeight,devicePixelRatio,navigator.maxTouchPoints];
  document.querySelectorAll('#grid button')[7].click();
  results.noite=document.querySelector('#screen').innerText.includes('05:00');
  for(const route of ['Registrar previsão','Jornada','Frequência','Grupos de turno','Resumo mensal','Backup e migração','Configurações','Previsão detalhada']){
   go(route);
   results[route]=document.querySelector('#screen').innerText.length>route.length+15 && document.documentElement.scrollWidth<=innerWidth+1;
  }
  for(const chave of ['pipeline','unit']){
   const select=document.getElementById(chave);select.selectedIndex=1;
   select.dispatchEvent(new Event('change',{bubbles:true}));
  }
  document.getElementById('date').selectedIndex=1;
  document.getElementById('time').value='05:10';
  document.getElementById('description').value='Verificação da madrugada no tablet';
  document.getElementById('lvDetail').requestSubmit();
  results.registro=rows.some(r=>r[1]==='2026-12-08'&&r[2]&&r[3]==='2026-12-09'&&r[4]==='05:10'&&r[5]==='Verificação da madrugada no tablet');
  go('Escala');document.getElementById('mode').click();
  document.querySelectorAll('#grid button')[7].click();document.getElementById('msg').value='Verificação no tablet';
  document.getElementById('ok').click();document.getElementById('exitPanel').click();
  results.navegacao=!review&&comments.length===1;
  document.querySelectorAll('#grid button')[7].click();
  results.retorno=page==='Livro';
 }catch(e){results.erro=String(e)}
 await fetch(location.pathname,{method:'POST',body:JSON.stringify(results)});
})();
</script>
"""


def executar():
    path = "/" + secrets.token_hex(10)
    ready, result = Event(), {}
    content=(empacotar(Path(__file__).parent/"prototipo")+probe).encode()
    class Handler(BaseHTTPRequestHandler):
        def log_message(self,*args): pass
        def do_GET(self):
            if self.path!=path:
                self.send_error(404)
                return
            self.send_response(200)
            self.send_header("Content-Type","text/html; charset=utf-8")
            self.send_header("Cache-Control","no-store")
            self.end_headers()
            self.wfile.write(content)
        def do_POST(self):
            if self.path!=path:
                self.send_error(404)
                return
            result.update(json.loads(self.rfile.read(int(self.headers["Content-Length"]))))
            self.send_response(204)
            self.end_headers()
            ready.set()
    with ThreadingHTTPServer(("127.0.0.1",0),Handler) as server:
        port=server.server_port
        addr=f"tcp:{port}"
        Thread(target=server.serve_forever,daemon=True).start()
        subprocess.run(["adb","reverse",addr,addr],check=True,capture_output=True)
        try:
            subprocess.run(["adb","shell","am","start","-a","android.intent.action.VIEW",
                "-d",f"http://127.0.0.1:{port}{path}","com.android.chrome"],check=True,capture_output=True)
            if not ready.wait(40): raise RuntimeError("Sem resposta do navegador no tablet")
            print(json.dumps(result,ensure_ascii=False))
            assert not result.get("erro") and all(result.values()),result
        finally:
            subprocess.run(["adb","reverse","--remove",addr],capture_output=True)
            server.shutdown()


if __name__=="__main__":
    executar()
