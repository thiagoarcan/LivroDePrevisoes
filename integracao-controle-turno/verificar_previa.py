"""Testes de integração da prévia portátil em perfis descartáveis do navegador."""
import argparse
from pathlib import Path
from tempfile import TemporaryDirectory
import json
from playwright.sync_api import expect, sync_playwright
from gerar_previa import empacotar


def verificar_escala(tela):
    tela.locator("#grid button").nth(7).click()
    expect(tela.locator("#screen")).to_contain_text("05:00")
    tela.get_by_role("button", name="Escala", exact=True).click()
    tela.get_by_label("Próximo mês").click()
    expect(tela.locator('[data-k="Mês"]')).to_have_text("janeiro")
    assert tela.evaluate("day") == "2026-12-08", "Consultar outro mês mudou o turno aberto"
    tela.get_by_label("Mês anterior").click()
    tela.locator("#mode").click()
    tela.get_by_label("Escolher contêiner para comentar").select_option(label="Calendário")
    tela.locator("#msg").fill("Comentário de verificação")
    tela.locator("#ok").click()
    tela.locator("#exitPanel").click()
    tela.locator("#grid button").nth(7).click()
    expect(tela.locator("#screen")).to_contain_text("05:00")
    tela.reload()
    expect(tela.locator("#notes")).to_have_text("Revisão (1)")


def verificar_formatos(tela, rotas):
    for largura, altura in [(320, 568), (390, 844), (412, 915), (800, 1280),
                            (960, 1480), (1440, 2560), (1440, 3440)]:
        for w, h in [(largura, altura), (altura, largura)]:
            tela.set_viewport_size({"width": w, "height": h})
            for rota in rotas:
                tela.evaluate("r => go(r)", rota)
                assert tela.evaluate("document.documentElement.scrollWidth <= innerWidth+1"), (rota,w,h)
                assert tela.locator("#screen").inner_text().strip() != rota, (rota, "sem conteúdo")
                assert tela.locator("iframe").count() == 0


def verificar_limites_do_turno(browser,url):
    perfil=browser.new_context(timezone_id="America/Sao_Paulo")
    t=perfil.new_page()
    t.clock.install(time="2026-12-31T18:59:00-03:00")
    t.goto(url)
    for hora,data,noite in [
        ("2026-12-31T18:59:00-03:00","2026-12-31",False),
        ("2026-12-31T19:00:00-03:00","2026-12-31",True),
        ("2027-01-01T05:00:00-03:00","2026-12-31",True),
        ("2027-01-01T07:00:00-03:00","2027-01-01",False),
    ]:
        t.clock.set_fixed_time(hora)
        t.evaluate("activeShift()")
        assert t.evaluate("[day,night]")==[data,noite]
        t.get_by_role("button",name="Nova previsão",exact=True).click()
        t.get_by_role("button",name="Abrir formulário completo",exact=True).click()
        if noite:
            assert t.locator("#date option").evaluate_all("(ops)=>ops.map(o=>o.value)")==["2026-12-31","2027-01-01"]
        else:
            assert t.locator("#date").evaluate("(el)=>el.readOnly||el.type==='hidden'")
    perfil.close()


def verificar_equipe(browser, url):
    a, b = [browser.new_context().new_page() for _ in range(2)]
    for tela, nome in [(a, "Local A"), (b, "Local B")]:
        tela.goto(url)
        tela.evaluate("""nome=>{
          rows.push(['Local',day,night,day,'20:10',nome,{}]);
          rows.push(['Equipe',day,night,day,'20:15','Equipe '+nome,{}]);
          book='Equipe';go('Compartilhar livro');
        }""", nome)
    a.evaluate("equipe.prepare('offer')")
    b.fill("#peerInput", a.input_value("#peerOutput"))
    b.evaluate("equipe.prepare('answer')")
    a.fill("#peerInput", b.input_value("#peerOutput"))
    a.evaluate("equipe.prepare('finish')")
    a.get_by_role("button", name="Sincronizar previsões").wait_for(timeout=15000)
    a.evaluate("equipe.sendRows()")
    for tela, outro in [(a,"Local B"), (b,"Local A")]:
        tela.wait_for_function("rows.filter(r=>r[0]==='Equipe').length===2")
        assert not tela.evaluate("n=>rows.some(r=>r[0]==='Local'&&r[5]===n)", outro)
    for tela, texto in [(a,"Revisão A"), (b,"Revisão B")]:
        tela.evaluate("texto=>{rows.find(r=>r[5]==='Equipe Local A')[5]=texto;draw()}",texto)
    a.evaluate("equipe.sendRows()")
    a.get_by_role("heading",name="Alterações simultâneas",exact=True).wait_for()
    a.evaluate("equipe.resolve(0,true)")
    a.evaluate("equipe.sendRows()")
    b.wait_for_function("!document.body.innerText.includes('Alterações simultâneas')")
    for tela in (a,b):
        assert tela.evaluate("rows.filter(r=>r[0]==='Equipe').length") == 2
        assert tela.evaluate("rows.some(r=>r[5]==='Revisão B')")
    a.evaluate("Object.defineProperty(navigator,'canShare',{configurable:true,value:()=>false})")
    with a.expect_download() as download:
        a.evaluate("equipe.shareFile()")
    caminho=download.value.path()
    pacote=json.loads(caminho.read_text(encoding="utf-8"))
    assert all(r[0]=="Equipe" for r in pacote["registros"])
    b.on("dialog", lambda dialog:dialog.accept())
    b.locator('input[type=file]').set_input_files(
        {"name":"equipe.json","mimeType":"application/json","buffer":caminho.read_bytes()}
    )
    expect(b.locator("#peerStatus")).to_contain_text("Registros recebidos")
    assert b.evaluate("rows.filter(r=>r[0]==='Equipe').length")==2
    for tela in (a,b):tela.context.close()


if __name__ == "__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--canal",default="msedge")
    args=parser.parse_args()
    with TemporaryDirectory() as temp, sync_playwright() as pw:
        pagina=Path(temp)/"livro.html"
        pagina.write_text(empacotar(Path(__file__).parent/"prototipo"),encoding="utf-8")
        browser=pw.chromium.launch(channel=args.canal)
        tela=browser.new_page()
        erros=[]
        tela.on("pageerror",lambda exc:erros.append(str(exc)))
        tela.goto(pagina.as_uri())
        verificar_escala(tela)
        rotas=["Escala","Livro","Painel operacional","Jornada","Configurações","Nova previsão",
               "Registrar previsão","Previsão detalhada","Resumo do turno",
               "Cadastros","Alertas","Cores e temas","Diagnóstico","Backup e migração",
               "Grupos de turno","Frequência","Ausências","Permutas","Banco de horas",
               "Férias e períodos","Resumo mensal","Configurações de jornada","Regramento",
               "Pendentes","Concluídas","Compartilhar livro","Histórico de jornada",
               "Local de trabalho","Alarmes de jornada","Grimório"]
        tela.locator("#openCatalog").click()
        tela.get_by_role("searchbox").fill("painel")
        tela.get_by_role("link",name="Painel operacional").click()
        tela.get_by_role("button",name="Abrir detalhe da previsão").first.click()
        expect(tela.locator("#screen h2").first).to_have_text("Detalhe da previsão")
        tela.locator("#openCatalog").click()
        tela.get_by_role("searchbox").fill("C04")
        tela.get_by_role("link",name="Resumo mensal").click()
        expect(tela.get_by_role("button",name="Exportar C04 em Excel")).to_be_visible()
        verificar_formatos(tela,rotas)
        verificar_limites_do_turno(browser,pagina.as_uri())
        verificar_equipe(browser,pagina.as_uri())
        assert not erros, erros
        print(f"{len(rotas)} telas em 14 dimensões, revisão por contêiner e sincronização bidirecional verificadas.")
        browser.close()
