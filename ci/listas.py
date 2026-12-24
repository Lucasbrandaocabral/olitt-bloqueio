"""Monta as listas do app (anuncios, bets, adulto) só com fontes que permitem uso comercial.

StevenBlack/hosts junta várias fontes. Ficam de fora MVPS e someonewhocares (proíbem uso comercial),
KADhosts (exige a mesma licença) e yoyo (não declara licença). Veja licencas/LISTAS.md.
"""
import os, re, struct, sys, time, urllib.request
RAW = "https://raw.githubusercontent.com/"
OK = {"StevenBlack", "adaway.org", "add.2o7Net", "add.Risk", "add.Spam", "Badd-Boyz-Hosts", "hostsVN", "minecraft-hosts", "tiuxo", "UncheckyAds"}
# Nunca barrar: sem estes, coisas comuns do celular param.
NEVER = {"localhost", "connectivitycheck.gstatic.com", "clients3.google.com", "play.googleapis.com", "s.youtube.com", "graph.facebook.com", "t.co", "bit.ly"}

# Barrar estes trava compra, login de assinante, notificação, link que abre app ou aviso de cookies.
NEVER_NETS = ("online-metrix.net", "threatmetrix.com", "sift.com", "siftscience.com", "riskified.com", "forter.com", "clearsale.com.br", "konduto.com", "nsureapi.com", "perimeterx.net", "px-cdn.net", "arkoselabs.com", "hcaptcha.com",
              "onesignal.com", "pushwoosh.com", "tinypass.com", "piano.io", "onelink.me", "app.link", "branch.io", "onetrust.com", "tiqcdn.com")
def get(path):
    for i in range(6):
        try: return urllib.request.urlopen(RAW + path, timeout=60).read().decode("utf-8", "replace")
        except OSError as e:
            print("tentando de novo:", path, e)
            if i == 5: raise
            time.sleep(5 * 2 ** i)
def hosts(text, sections=None):
    on, out = sections is None, set()
    for line in text.splitlines():
        if sections is not None:
            m = re.match(r"# (Start|End) (\S+)", line)
            if m and (m[2] in sections or on): on = m[1] == "Start" and m[2] in sections
        m = re.match(r"\s*(?:0\.0\.0\.0|127\.0\.0\.1)\s+([A-Za-z0-9._-]+)", line)
        if on and m and "." in m[1] and not re.fullmatch(r"[\d.]+", m[1]): out.add(m[1].lower().rstrip("."))
    return {d for d in out - NEVER if not ("." + d).endswith(tuple("." + n for n in NEVER_NETS))}
# Lista do anudeepND: nestas empresas ela barra também servidores de que o celular precisa.
# O que é anúncio de fabricante está, escolhido a dedo, em listas/anuncios.txt.
CARE = {"xiaomi.com", "xiaomi.net", "mi.com", "samsung.com", "microsoft.com", "live.com", "live.net", "apple.com", "icloud.com", "whatsapp.net", "googleapis.com", "googleusercontent.com", "akamaihd.net"}
def careful(found):
    parts = lambda d: {".".join(d.split(".")[i:]) for i in range(d.count("."))}
    return {d for d in found if not parts(d) & CARE and (not d.endswith(".google.com") or "ad" in d.split(".")[0])}
def mine(name):
    return {l.strip().lower() for l in open(f"listas/{name}.txt", encoding="utf-8") if l.strip() and l[0] != "#"}
def fnv(s):
    h = 0xCBF29CE484222325
    for b in s.encode(): h = ((h ^ b) * 0x100000001B3) & 0xFFFFFFFFFFFFFFFF
    return h - (1 << 64) if h >> 63 else h
def write(out, name, exact, minimum):
    if len(exact) < minimum: sys.exit(f"lista {name} pequena demais: {len(exact)}")
    e, s = sorted({fnv(d) for d in exact}), sorted({fnv(d) for d in mine(name)})
    open(f"{out}/{name}.bin", "wb").write(b"OLB1" + struct.pack(">ii", len(e), len(s)) + struct.pack(f">{len(e) + len(s)}q", *e, *s))
    print(name, len(exact), "exatos,", len(s), "redes")
out = sys.argv[1]
os.makedirs(out, exist_ok=True)
write(out, "anuncios", hosts(get("StevenBlack/hosts/master/hosts"), OK) | careful(hosts(get("anudeepND/blacklist/master/adservers.txt"))), 40000)
write(out, "bets", hosts(get("Sinfonietta/hostfiles/master/gambling-hosts")) | hosts(get("StevenBlack/hosts/master/alternates/gambling-only/hosts")), 2000)
write(out, "adulto", hosts(get("Sinfonietta/hostfiles/master/pornography-hosts")), 5000)
