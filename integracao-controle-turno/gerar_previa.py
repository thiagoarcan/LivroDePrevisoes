"""Gera um HTML portátil com os mesmos recursos da prévia modular."""
import argparse
from pathlib import Path
import re


def empacotar(origem: Path) -> str:
    html = (origem / "index.html").read_text(encoding="utf-8")

    def recurso(nome: str) -> str:
        arquivo = (origem / nome).resolve()
        if not arquivo.is_relative_to(origem.resolve()):
            raise ValueError(f"Recurso fora da pasta do protótipo: {nome}")
        return arquivo.read_text(encoding="utf-8")

    def script(match: re.Match) -> str:
        codigo = re.sub(r"</script", lambda _: r"<\/script", recurso(match[1]), flags=re.I)
        return "<script>\n" + codigo + "\n</script>"

    html = re.sub(r'<script src="([^"]+)"></script>', script, html)
    return re.sub(
        r'<link rel="stylesheet" href="([^"]+)"\s*/?>',
        lambda m: "<style>\n" + recurso(m[1]) + "\n</style>",
        html,
    )


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("destino", type=Path)
    args = parser.parse_args()
    conteudo = empacotar(Path(__file__).parent / "prototipo")
    args.destino.parent.mkdir(parents=True, exist_ok=True)
    temporario = args.destino.with_suffix(".tmp")
    temporario.write_text(conteudo, encoding="utf-8")
    temporario.replace(args.destino)
