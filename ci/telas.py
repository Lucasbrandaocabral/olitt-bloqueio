"""Usa o app num emulador de verdade: liga a VPN, confere o que é barrado e salva prints em ./telas."""
import os, re, subprocess, sys, time
import xml.etree.ElementTree as ET
PKG = "com.olitt.bloqueio"
os.makedirs("telas", exist_ok=True)
log = open("telas/log.txt", "w"); fails = []; n = [0]
def say(*a): print(*a, flush=True); print(*a, file=log, flush=True)
def adb(*a, t=180): return subprocess.run(["adb", *a], capture_output=True, timeout=t).stdout
def sh(c, t=180): return adb("shell", c, t=t).decode(errors="replace")
def shot(name):
    n[0] += 1; time.sleep(1.2); open(f"telas/{n[0]:02d}-{name}.png", "wb").write(adb("exec-out", "screencap", "-p"))
def check(name, ok, extra=""):
    say("OK  " if ok else "ERRO", name, extra)
    if not ok: fails.append(name)
def nodes():
    for _ in range(4):
        sh("uiautomator dump /sdcard/ui.xml >/dev/null 2>&1")
        try: return list(ET.fromstring(adb("exec-out", "cat", "/sdcard/ui.xml").decode(errors="replace")).iter("node"))
        except ET.ParseError: time.sleep(1)
    return []
def calm():  # o emulador lento às vezes mostra "não está respondendo" de outros apps
    p = find("Close app", exact=True) or find("Wait", exact=True)
    if p: sh(f"input tap {p[0]} {p[1]}"); time.sleep(2)
    return bool(p)
def texts(): return [v for e in nodes() for v in (e.get("text"), e.get("content-desc")) if v]
def find(text, exact=False, last=False):
    for e in (reversed(nodes()) if last else nodes()):
        for v in (e.get("text", ""), e.get("content-desc", "")):
            if v and (v == text if exact else text.lower() in v.lower()):
                l, t, r, b = map(int, re.findall(r"\d+", e.get("bounds"))); return (l + r) // 2, (t + b) // 2
def end(): 
    c = adb("logcat", "-d", "-b", "crash").decode(errors="replace"); check("sem fechar sozinho", PKG not in c, c[-2500:] if PKG in c else "")
    say("LOG", adb("logcat", "-d", "-s", "OlittBloqueio").decode(errors="replace")[-1500:])
    say("RESULTADO:", "FALHOU " + ", ".join(fails) if fails else "TUDO CERTO"); sys.exit(1 if fails else 0)
def wait(text, secs=25, **k):
    stop = time.time() + secs
    while time.time() < stop:
        p = find(text, **k)
        if p: return p
        if calm() and PKG not in sh("dumpsys activity activities | grep -m1 ResumedActivity"): sh(f"am start -n {PKG}/.MainActivity")
        time.sleep(1)
    shot("erro"); check("achar na tela: " + text, False, str(texts())); end()
def tap(text, **k): x, y = wait(text, **k); sh(f"input tap {x} {y}"); time.sleep(1.2)
def tab(t): tap(t, exact=True, last=True)
def ip(domain):
    m = re.search(r"PING \S+ \(([\d.]+)\)", sh(f"ping -c 1 -W 1 {domain} 2>&1")); return m[1] if m else None
def barred(d): i = ip(d); return i in ("0.0.0.0", "127.0.0.1"), i
SAFE = "216.239.38.120"
def vpn(): return "tun0" in sh("ip -o link") 

adb("logcat", "-G", "8M")
size = re.search(r"(\d+)x(\d+)", sh("wm size")); W, H = int(size[1]), int(size[2])
for _ in range(30):
    if ip("example.com"): break
    time.sleep(2)
say("antes:", {d: ip(d) for d in ("google.com", "googleads.g.doubleclick.net", "bet365.com")})
time.sleep(20); calm(); adb("install", "-r", sys.argv[1]); sh(f"am start -W -n {PKG}/.MainActivity"); time.sleep(3)
wait("Ligar a proteção"); shot("boas-vindas"); tap("Ligar a proteção"); time.sleep(2)
if find("Allow", exact=True): tap("Allow", exact=True); time.sleep(2)
shot("aviso-vpn"); tap("OK", exact=True); time.sleep(4)
check("VPN ligou", vpn()); shot("ligado-zerado")
for d in ("googleads.g.doubleclick.net", "pagead2.googlesyndication.com", "ms.applovin.com", "cdn.taboola.com"): check("barra " + d, *barred(d))
for d in ("google.com", "globo.com", "itau.com.br", "whatsapp.com", "wikipedia.org"): b, i = barred(d); check("passa " + d, i is not None and not b, i)
b, i = barred("bet365.com"); check("bet passa com a opção desligada", not b and i is not None, i)
# muitos pedidos de uma vez
t = time.time(); out = sh("for i in $(seq 1 150); do (ping -c 1 -W 1 x$i.doubleclick.net 2>&1 | head -1) & done; wait"); ok = out.count("(0.0.0.0)") + out.count("(127.0.0.1)")
check("150 pedidos juntos", ok >= 148, f"{ok} em {time.time() - t:.1f}s"); say("diferentes:", [l for l in out.splitlines() if "(127.0.0.1)" not in l and "(0.0.0.0)" not in l][:12])
sh("am start -a android.intent.action.VIEW -d https://www.uol.com.br"); time.sleep(8)
for t in ("Accept & continue", "Use without an account", "No thanks", "Got it", "No, thanks"):
    p = find(t)
    if p: sh(f"input tap {p[0]} {p[1]}"); time.sleep(3)
time.sleep(20); shot("site-no-navegador")
if "sites" in sys.argv:
    for s in ("g1.globo.com", "www.terra.com.br", "www.r7.com", "www.metropoles.com", "www.techtudo.com.br", "www.letras.mus.br", "olhardigital.com.br", "www.tudogostoso.com.br", "www.climatempo.com.br", "www.gazetaesportiva.com"):
        sh(f"am start -a android.intent.action.VIEW -d https://{s}"); time.sleep(9)
        for _ in range(3): sh(f"input swipe {W//2} {int(H*.8)} {W//2} {int(H*.3)} 300"); time.sleep(2)
        if s in ("g1.globo.com", "www.letras.mus.br"): shot("site-" + s)
sh(f"am start -n {PKG}/.MainActivity"); time.sleep(4); shot("inicio-com-numeros"); say("donos/apps:", texts()[:60])
sh(f"input swipe {W//2} {int(H*.8)} {W//2} {int(H*.2)} 400"); shot("inicio-embaixo"); sh(f"input swipe {W//2} {int(H*.3)} {W//2} {int(H*.9)} 200")
tab("Atividade"); time.sleep(2); shot("atividade"); say("linhas:", texts()[:40])
if "sites" in sys.argv:  # o que os sites pediram e passou
    tap("Tudo", exact=True); time.sleep(1); seen, same = {}, 0
    for _ in range(90):
        before = len(seen); t = texts()
        for i, x in enumerate(t):
            if re.fullmatch(r"[a-z0-9_-]+(\.[a-z0-9_-]+)+", x): seen.setdefault(x, t[i - 1] if i else "")
        same = same + 1 if len(seen) == before else 0
        if same == 3: break
        sh(f"input swipe {W//2} {int(H*.78)} {W//2} {int(H*.3)} 500")
    say("PASSOU", " ".join(sorted(d for d, k in seen.items() if k != "Barrado"))); say("BARRADO", " ".join(sorted(d for d, k in seen.items() if k == "Barrado")))
    tap("Barrados", exact=True); tab("Início"); tab("Atividade"); time.sleep(1)
    for _ in range(40):
        if find("doubleclick.net"): break
        sh(f"input swipe {W//2} {int(H*.75)} {W//2} {int(H*.4)} 500")
tap("doubleclick.net"); time.sleep(1); shot("detalhe"); 
name = next((x for x in texts() if x.endswith("doubleclick.net")), "?"); tap("Liberar este endereço"); time.sleep(3)
b, i = barred(name); check("liberar um endereço: " + name, not b, i)
tab("Ajustes"); time.sleep(1); shot("ajustes"); y = wait("Bets e cassinos")[1]; sh(f"input tap {int(W*.86)} {y+20}"); time.sleep(4)
check("busca normal com adulto desligado", ip("www.google.com") != SAFE, ip("www.google.com"))
y = wait("Conteúdo adulto")[1]; sh(f"input tap {int(W*.86)} {y+45}"); time.sleep(4)
check("busca segura do Google", ip("www.google.com") == SAFE, ip("www.google.com")); check("barra site adulto", *barred("www.pornhub.com"))
check("Firefox não fura o filtro", ip("use-application-dns.net") is None)
check("barra bet365 depois de ligar", *barred("bet365.com")); check("barra .bet.br", *barred("www.betano.bet.br")); shot("ajustes-bets")
tap("Apps liberados"); time.sleep(3); shot("apps"); sh("input keyevent 4"); time.sleep(1)
tap("Suas regras"); time.sleep(1); shot("regras"); tap("Tirar"); time.sleep(3); check("barra de novo sem a regra", *barred(name)); sh("input keyevent 4"); time.sleep(1)
sh(f"input swipe {W//2} {int(H*.8)} {W//2} {int(H*.2)} 400"); time.sleep(1); shot("ajustes-embaixo")
tab("Início"); time.sleep(1); tap("Pausar"); shot("menu-pausa"); tap("5 minutos"); time.sleep(2); shot("pausado")
b, i = barred("googleads.g.doubleclick.net"); check("pausa deixa passar", i is not None and not b, i); tap("Voltar agora"); time.sleep(2); check("volta da pausa", *barred("googleads.g.doubleclick.net"))
# ---- Modo casa: este computador faz o papel do PC da casa ----
def run(*c, t=60):
    try: r = subprocess.run(c, capture_output=True, timeout=t); return (r.stdout + r.stderr).decode(errors="replace")
    except subprocess.TimeoutExpired: return "demorou"
def forward(): adb("forward", "tcp:18118", "tcp:8118"); adb("forward", "tcp:15300", "tcp:5300")
def web(url, *a): return run("curl", "-s", "-m", "25", "-x", "http://127.0.0.1:18118", "-o", "/dev/null", "-w", "%{http_code} %{http_connect} %{size_download} %{speed_download}", *a, url)
def digs(d, port, *a): return run("dig", "+short", "+time=5", "+tries=2", *a, "-p", str(port), "@127.0.0.1", d).strip()
def udp53(ip, d, port=53, by=""):  # pergunta de dentro do celular, pela porta 53 do endereço do Wi-Fi
    q = "\\x12\\x34\\x01\\x00\\x00\\x01\\x00\\x00\\x00\\x00\\x00\\x00" + "".join("\\x%02x%s" % (len(x), x) for x in d.split(".")) + "\\x00\\x00\\x01\\x00\\x01"
    return sh(f"(printf '{q}'; sleep 2) | {by}timeout 6 nc -u -w 3 {ip} {port} | xxd -p").replace("\n", "").replace("\r", "").replace(" ", "")
tab("Casa"); time.sleep(1); shot("casa-desligada"); tap("Ligar o modo casa"); time.sleep(5)
if find("Allow", exact=True): tap("Allow", exact=True); time.sleep(3)
shot("casa-ligada"); say("casa:", texts()); forward()
pac = run("curl", "-s", "http://127.0.0.1:18118/proxy.pac"); m = re.search(r"PROXY ([\d.]+):8118", pac); lan = m[1] if m else None; check("mostra o endereço da casa", lan is not None, lan)
b = run("curl", "-s", "http://127.0.0.1:18118/"); check("página de ajuda", "PC com Windows" in b, len(b)); open("telas/ajuda.html", "w").write(b)
b = run("curl", "-s", "http://127.0.0.1:18118/proxy.pac"); check("script do proxy", f"PROXY {lan}:8118; DIRECT" in b, b[-60:])
for u in ("https://www.wikipedia.org", "https://www.uol.com.br", "https://g1.globo.com", "http://example.com"): w = web(u, "-L"); check("casa passa " + u, w.startswith("200"), w)
for u in ("https://googleads.g.doubleclick.net", "http://pagead2.googlesyndication.com/x.js", "https://www.bet365.com"): w = web(u); check("casa barra " + u, "403" in w, w)
w = web("https://127.0.0.1:5300"); check("casa não abre o próprio celular", "403" in w, w)
w = web("https://github.com/Lucasbrandaocabral/olitt-bloqueio/releases/download/teste-5/olitt-bloqueio-teste-5.apk", "-L", "-m", "90"); check("casa baixa arquivo grande", w.startswith("200") and " 21153446 " in w, w)
t = time.time(); ps = [subprocess.Popen(["curl", "-s", "-m", "40", "-x", "http://127.0.0.1:18118", "-o", "/dev/null", "-w", "%{http_code} %{http_connect}", "https://www.gstatic.com/generate_204"], stdout=subprocess.PIPE) for _ in range(80)]
r = [p.communicate()[0].decode() for p in ps]; ok = r.count("204 200"); check("casa com 80 conexões juntas", ok >= 78, f"{ {x: r.count(x) for x in set(r)} } em {time.time() - t:.1f}s")
d = digs("googleads.g.doubleclick.net", 15300, "+tcp"); check("casa DNS barra", d == "0.0.0.0", d); d = digs("example.com", 15300, "+tcp"); check("casa DNS passa", re.search(r"\d+\.\d+", d) is not None and d != "0.0.0.0", d)
run("google-chrome", "--headless=new", "--no-sandbox", "--window-size=1280,900", "--virtual-time-budget=20000", "--proxy-server=http://127.0.0.1:18118", "--screenshot=telas/pc-uol.png", "https://www.uol.com.br", t=90)
run("google-chrome", "--headless=new", "--no-sandbox", "--window-size=900,1200", "--virtual-time-budget=6000", "--proxy-server=http://127.0.0.1:18118", "--proxy-bypass-list=127.0.0.1", "--screenshot=telas/pc-ajuda.png", "http://127.0.0.1:18118/", t=60)
sh(f"input swipe {W//2} {int(H*.8)} {W//2} {int(H*.25)} 400"); time.sleep(2); shot("casa-aparelhos"); say("aparelhos:", texts())
sh(f"input swipe {W//2} {int(H*.8)} {W//2} {int(H*.1)} 300"); shot("casa-embaixo")
# O mesmo script que o app roda com root
adb("root"); time.sleep(4); adb("wait-for-device"); forward()
script = f"IP={lan}\nPORTA=5300\nLIGAR=%d\n" + open("app/src/main/assets/casa.sh").read()
open("on.sh", "w").write(script % 1); open("off.sh", "w").write(script % 0); adb("push", "on.sh", "/data/local/tmp/on.sh"); adb("push", "off.sh", "/data/local/tmp/off.sh")
r = sh("sh /data/local/tmp/on.sh; sh /data/local/tmp/on.sh"); check("root liga duas vezes sem erro", r.count("PRONTO") == 2, r); say(sh("iptables -w -t nat -S | grep OLITT"))
say("direto na 5300:", udp53(lan, "ad.doubleclick.net", 5300)); r = udp53(lan, "ad.doubleclick.net"); check("root: porta 53 barra", r.startswith("1234") and r.endswith("00000000"), r); r = udp53(lan, "example.com"); check("root: porta 53 passa", r.startswith("1234") and not r.endswith("00000000"), r)
# Um "PC" separado, ligado por cabo virtual, com o endereço 10.0.2.77
def bits(d): return "\\x12\\x34\\x01\\x00\\x00\\x01" + "\\x00" * 6 + "".join("\\x%02x%s" % (len(x), x) for x in d.split(".")) + "\\x00\\x00\\x01\\x00\\x01"
open("pc.sh", "w").write(f"""cd /data/local/tmp
for i in 1 2 3 4 5 6 7 8 9 10; do ip link show olitt1 >/dev/null 2>&1 && break; sleep 1; done
ip link set lo up; ip addr add 10.0.2.77/24 dev olitt1; ip link set olitt1 up; sleep 3
(printf '{bits("ad.doubleclick.net")}'; sleep 2) | timeout 6 nc -u -w 3 {lan} 53 | xxd -p > pc1
(printf '{bits("example.com")}'; sleep 2) | timeout 6 nc -u -w 3 {lan} 53 | xxd -p > pc2
ip addr > pc3; ip neigh >> pc3
""")
open("cabo.sh", "w").write("""cd /data/local/tmp; rm -f pc1 pc2 pc3
unshare -n sh pc.sh & P=$!; sleep 1
ip link add olitt0 type veth peer name olitt1; ip link set olitt1 netns $P; ip link set olitt0 up
ip route add 10.0.2.77 dev olitt0 table 99; ip rule add to 10.0.2.77 lookup 99 prio 10
wait $P
ip rule del prio 10; ip link del olitt0
""")
for f in ("pc.sh", "cabo.sh"): adb("push", f, "/data/local/tmp/" + f)
say("cabo:", sh("sh /data/local/tmp/cabo.sh 2>&1; cat /data/local/tmp/pc3"))
r = "".join(sh("cat /data/local/tmp/pc1").split()); check("PC separado pela porta 53: barra", r.startswith("1234") and r.endswith("00000000"), r)
r = "".join(sh("cat /data/local/tmp/pc2").split()); check("PC separado pela porta 53: passa", r.startswith("1234") and not r.endswith("00000000"), r); say(sh("iptables -w -t nat -L OLITT -v -n"))
sh("sh /data/local/tmp/off.sh"); r = sh("iptables -w -t nat -S | grep -c OLITT").strip(); check("root desliga sem deixar rastro", r == "0", r)
tab("Início"); time.sleep(1)
sh("svc wifi disable; svc data disable"); time.sleep(4); sh("svc wifi enable; svc data enable"); time.sleep(12)
check("continua depois de trocar de rede", *barred("y3.doubleclick.net")); b, i = barred("example.org"); check("internet volta depois de trocar de rede", i is not None and not b, i)
old = sh("cat /proc/sys/kernel/random/boot_id").strip()
sh("svc power reboot")  # igual ao botão Reiniciar; "adb reboot" corta antes de o Android salvar as permissões
for _ in range(100):
    time.sleep(3); new = sh("cat /proc/sys/kernel/random/boot_id 2>/dev/null").strip()
    if len(new) == 36 and new != old: break
else: check("reiniciou", False)
for _ in range(90):
    if sh("getprop sys.boot_completed").strip() == "1": break
    time.sleep(2)
time.sleep(45); check("religa sozinho depois de reiniciar", vpn()); check("barra depois de reiniciar", *barred("y4.doubleclick.net"))
sh("input keyevent 82"); sh(f"am start -W -n {PKG}/.MainActivity"); time.sleep(5); shot("depois-de-reiniciar")
forward(); w = web("https://www.wikipedia.org"); check("modo casa volta depois de reiniciar", w.startswith("200"), w)
tab("Casa"); time.sleep(1); tap("Desligar o modo casa"); time.sleep(3); w = web("https://www.wikipedia.org"); check("modo casa desliga", not w.startswith("200"), w); tab("Início"); time.sleep(1)
x, y = wait("Proteção", exact=True); sh(f"input tap {x} {y}"); time.sleep(3); check("desliga no O", not vpn()); shot("desligado")
b, i = barred("googleads.g.doubleclick.net"); check("internet normal desligado", i is not None and not b, i)
end()
