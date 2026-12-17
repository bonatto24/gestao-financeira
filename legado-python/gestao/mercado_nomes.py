"""Reconhece que nomes escritos de formas diferentes são o mesmo produto.

Adaptado do projeto controle-mercado (bonatto24/controle-mercado), que é do mesmo autor.
"""
import difflib
import re
import unicodedata

# Erros de digitação, abreviações e nomes regionais (aplicados depois de tirar acentos).
# Para ensinar uma nova regra, acrescente uma linha aqui.
SINONIMOS = [
    (r"\bC/\s*", "COM "),
    (r"\bS/\s*", "SEM "),
    (r"\bSEM ACUCAR\b", "ZERO"),
    (r"\b(PAO )?CACETINHOS?\b", "PAO FRANCES"),
    (r"\bPAOZINHOS?\b", "PAO"),
    (r"\bMUMU\b", "DOCE DE LEITE"),
    (r"\b(FILE (DE )?)?PEITO (DE )?FRANGO\b", "FILE FRANGO"),
    (r"\bFILE (DE )?PEITO\b(?! (DE )?PERU)", "FILE FRANGO"),
    (r"\bCENORA\b", "CENOURA"),
    (r"\bPARMESS?AO\b", "PARMESAO"),
    (r"\bCONDESADO\b", "CONDENSADO"),
    (r"\bCHESSE\b", "CHEESE"),
    (r"\bNOSCADA\b", "MOSCADA"),
    (r"\bBORRUSIA\b", "BORUSSIA"),
    (r"\bSALCHI?CH?AO\b", "SALSICHAO"),
    (r"\bPRADA\b", "PRATA"),
    (r"\bCATURA\b", "CATURRA"),
    (r"\bRI[SZ]+OL[EI]S?\b", "RISOLE"),
    (r"\b(MUCARELA|MUSARELA|MOZARELA|MOZZARELLA)\b", "MUSSARELA"),
    (r"\bCRYSTAL\b", "CRISTAL"),
    (r"\bREFRI\b", "REFRIGERANTE"),
]
IGNORAR = {"DE", "DO", "DA", "DOS", "DAS", "E", "EM", "PARA"}
# Palavras que mudam o produto: se só um dos nomes as tem, não são o mesmo.
DIFERENCIAM = {
    "COM", "SEM", "ZERO", "INTEGRAL", "DESNATADO", "SEMIDESNATADO", "PRETO", "BRANCO",
    "CARRO", "RALADO", "TRITURADO", "CRISTAL", "REFINADO", "MACA", "ALCOOL", "PRATA",
    "CATURRA", "ITALIANO", "PAULISTA", "LONGA", "CONDENSADO", "FRANGO", "PERU", "BOVINA",
    "PO", "PAPEL", "TOMATE", "LEITE", "MORANGO",
}

PRECO_NO_NOME = re.compile(
    r"\(\s*\d+(?:[.,]\d+)?\s*(?:CADA|O\s*KG)\s*\)|\(\s*\d{2,3}[.,]\d{2}\s*(?:KG)?\s*\)", re.I)
TAMANHO = re.compile(r"(?<![\w.,])(\d+(?:[.,]\d+)?)\s*(KG|G|ML|L)\b", re.I)


def sem_acento(texto):
    return "".join(c for c in unicodedata.normalize("NFKD", texto) if not unicodedata.combining(c))


def bruto(nome):
    """Chave fiel ao que foi digitado (só ignora acento, caixa e espaços extras)."""
    return " ".join(sem_acento(nome).upper().split())


def extrair_tamanho(nome):
    """Separa do nome o preço anotado e o tamanho da embalagem: ('Nata (200g)') -> ('Nata', '200 g')."""
    limpo = PRECO_NO_NOME.sub(" ", nome)
    achado = TAMANHO.search(limpo)
    tamanho = ""
    if achado:
        unidade = {"kg": "kg", "g": "g", "ml": "ml", "l": "L"}[achado.group(2).lower()]
        tamanho = f"{achado.group(1).replace('.', ',')} {unidade}"
        limpo = limpo[:achado.start()] + " " + limpo[achado.end():]
    limpo = re.sub(r"\(\s*\)", " ", limpo)
    return " ".join(limpo.split()), tamanho


def chave(nome):
    """Forma canônica usada para comparar nomes."""
    limpo, _ = extrair_tamanho(nome)
    t = sem_acento(re.sub(r"\([^)]*\)", " ", limpo)).upper()
    for padrao, troca in SINONIMOS:
        t = re.sub(padrao, troca, t)
    palavras = []
    for p in re.findall(r"[A-Z0-9]+", t):
        if p in IGNORAR:
            continue
        if len(p) > 3 and p.endswith("S"):  # plural simples
            p = p[:-1]
        palavras.append(p)
    return " ".join(palavras)


def semelhanca(a, b):
    """0 a 1 entre duas chaves canônicas."""
    if a == b:
        return 1.0
    ta, tb = set(a.split()), set(b.split())
    if not ta or not tb:
        return 0.0
    # palavras com pequeno erro de digitação contam como iguais
    for p in list(tb - ta):
        perto = difflib.get_close_matches(p, list(ta - tb), n=1, cutoff=0.84)
        if perto and len(p) >= 4:
            tb.discard(p)
            tb.add(perto[0])
    comuns = ta & tb
    letras = difflib.SequenceMatcher(None, " ".join(sorted(ta)), " ".join(sorted(tb))).ratio()
    palavras = (len(comuns) / len(ta | tb) + len(comuns) / min(len(ta), len(tb))) / 2
    nota = max(letras, palavras)
    if (ta ^ tb) & DIFERENCIAM:
        nota *= 0.75
    # a primeira palavra costuma dizer o que é o produto ("chocolate branco" não é "ovos brancos")
    if not ({a.split()[0]} & tb or {b.split()[0]} & ta):
        nota *= 0.7
    return nota


def identificar(nome, produtos, apelidos):
    """
    produtos: [{id, nome}]   apelidos: [{nome, produto_id, marca, tamanho}]
    Só devolve 'produto_id' quando há certeza; caso contrário, devolve sugestões.
    """
    limpo, tamanho = extrair_tamanho(nome)
    resposta = {"produto_id": None, "marca": "", "tamanho": tamanho, "sugestoes": []}
    k = chave(nome)
    if not k:
        return resposta

    por_bruto = {bruto(a["nome"]): a for a in apelidos}
    por_chave_produto = {chave(p["nome"]): p["id"] for p in produtos}
    por_chave_apelido = {}
    for a in apelidos:
        por_chave_apelido.setdefault(chave(a["nome"]), []).append(a)

    def exato(k2):
        if k2 in por_chave_produto:
            return por_chave_produto[k2], None
        lista = por_chave_apelido.get(k2, [])
        if len({a["produto_id"] for a in lista}) == 1:
            return lista[0]["produto_id"], lista[0]
        return None, None

    def achou(pid, apelido, marca=""):
        resposta["produto_id"] = pid
        resposta["marca"] = marca or (apelido or {}).get("marca", "")
        resposta["tamanho"] = tamanho or (apelido or {}).get("tamanho", "")
        return resposta

    direto = por_bruto.get(bruto(nome))
    if direto:
        return achou(direto["produto_id"], direto)
    pid, apelido = exato(k)
    if pid:
        return achou(pid, apelido)

    # Produto conhecido + marca conhecida ("leite condensado tirol")
    variacoes = {"PEITO", "PEDACO", "CAIXA", "GRANDE", "MINI", "PAPEL", "BRANCO", "MORANGO",
                 "RALADO", "MARACUJA", "LATA", "LONGA VIDA", "MUSSARELA", "FATIADO", "SALADETE"}
    marcas = {a["marca"] for a in apelidos if a.get("marca")}
    for marca in sorted(marcas, key=len, reverse=True):
        km = chave(marca)
        if not km or km in {chave(v) for v in variacoes}:
            continue
        sem = re.sub(rf"(?<!\S){re.escape(km)}(?!\S)", " ", k)
        sem = " ".join(sem.split())
        if sem != k and sem:
            pid, _ = exato(sem)
            if pid:
                return achou(pid, None, marca)

    notas = {}
    for p in produtos:
        notas[p["id"]] = semelhanca(k, chave(p["nome"]))
    for a in apelidos:
        pid = a["produto_id"]
        notas[pid] = max(notas.get(pid, 0), semelhanca(k, chave(a["nome"])))
    melhores = sorted((i for i in notas if notas[i] >= 0.55), key=lambda i: -notas[i])[:4]
    resposta["sugestoes"] = [{"produto_id": i, "nota": round(notas[i], 2)} for i in melhores]
    return resposta
