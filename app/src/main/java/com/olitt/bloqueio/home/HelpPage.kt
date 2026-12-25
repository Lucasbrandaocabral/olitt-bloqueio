package com.olitt.bloqueio.home

/** Página que o PC ou outro celular abre para se ligar ao modo casa. */
object HelpPage {
    /** Script de proxy. O "DIRECT" no fim mantém a internet se este celular desligar. */
    fun pac(base: String) = """
        function FindProxyForURL(url, host) {
          if (isPlainHostName(host) || shExpMatch(host, "*.local") || /^(10|127|192\.168|169\.254|172\.(1[6-9]|2\d|3[01]))\./.test(host)) return "DIRECT";
          return "PROXY $base; DIRECT";
        }
    """.trimIndent()

    private class Guide(val id: String, val name: String, val steps: List<String>)

    private fun guides(url: String, host: String, port: String) = listOf(
        Guide("pc", "PC com Windows", listOf(
            "Abra <b>Configurações</b> e entre em <b>Rede e Internet</b>, depois <b>Proxy</b>.",
            "Em <b>Usar script de instalação</b>, clique em <b>Configurar</b> e ligue a chave.",
            "Cole o endereço acima e clique em <b>Salvar</b>.")),
        Guide("iphone", "iPhone ou iPad", listOf(
            "Abra <b>Ajustes</b>, <b>Wi-Fi</b>, e toque no <b>i</b> ao lado da sua rede.",
            "No fim da tela, toque em <b>Configurar Proxy</b> e escolha <b>Automático</b>.",
            "Cole o endereço acima em URL e toque em <b>Salvar</b>.")),
        Guide("android", "Outro Android", listOf(
            "O jeito mais fácil é instalar o <b>Olitt Bloqueio</b> nele também: funciona até fora de casa.",
            "Sem instalar: em <b>Configurações</b>, <b>Wi-Fi</b>, abra os detalhes da sua rede e edite.",
            "Em <b>Proxy</b>, escolha a <b>configuração automática</b>, cole o endereço acima e salve.")),
        Guide("mac", "Mac", listOf(
            "Abra <b>Ajustes do Sistema</b>, <b>Wi-Fi</b>, <b>Detalhes</b> da sua rede, <b>Proxies</b>.",
            "Ligue a <b>configuração automática de proxy</b>, cole o endereço acima e confirme.")),
        Guide("tv", "TV", listOf(
            "Nas configurações de rede da TV, procure <b>Proxy</b> e escolha <b>Manual</b>. Nem toda TV tem.",
            "Em servidor, coloque <b>$host</b>. Em porta, <b>$port</b>.",
            "Se a TV não tiver essa opção, só o filtro pelo roteador resolve.")),
    )

    fun html(base: String, agent: String): String {
        val url = "http://$base/proxy.pac"
        val mine = when (HouseServer.kind(agent)) {
            "iPhone", "iPad" -> "iphone"; "Android" -> "android"; "Mac" -> "mac"; "TV" -> "tv"; else -> "pc"
        }
        val all = guides(url, base.substringBefore(':'), base.substringAfter(':')).sortedBy { it.id != mine }
        val blocks = all.joinToString("") { g ->
            "<details${if (g.id == mine) " open" else ""}><summary>${g.name}</summary><ol>${g.steps.joinToString("") { "<li>$it</li>" }}</ol></details>"
        }
        return """<!doctype html><html lang="pt-BR"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Olitt Bloqueio em casa</title><style>
*{box-sizing:border-box}body{margin:0;background:#fff;color:#16123f;font:17px/1.5 system-ui,sans-serif}
header{background:#ff5a4f;padding:36px 20px;border-radius:0 0 36px 36px}main,header>div{max-width:620px;margin:auto}main{padding:24px 20px 48px}
h1{font-size:34px;line-height:1.1;margin:18px 0 8px;letter-spacing:-.5px;text-wrap:balance}header p{margin:0}h2{font-size:21px;margin:0 0 6px}
.box,details{background:#f1f2fd;border-radius:22px;padding:18px;margin:0 0 14px}.url{display:flex;gap:10px;flex-wrap:wrap;margin-top:10px}
input{flex:1 1 240px;min-width:0;font:600 17px ui-monospace,monospace;color:#16123f;border:2px solid #16123f;border-radius:14px;padding:12px;background:#fff}
button{font:700 17px system-ui,sans-serif;color:#fff;background:#16123f;border:0;border-radius:50px;padding:12px 24px;cursor:pointer}
summary{font-weight:700;font-size:19px;cursor:pointer}ol{padding-left:22px;margin:12px 0 0}li{margin:8px 0}small{color:#625f85;font-size:15px}
#ok{display:none;background:#14794a;color:#fff}:focus-visible{outline:3px solid #ffc629;outline-offset:2px}
</style></head><body><header><div><svg width="72" height="72" viewBox="0 0 60 60" aria-hidden="true"><circle cx="28" cy="32" r="22.75" fill="none" stroke="#fff" stroke-width="10.5"/><path d="M14 18l28 28" stroke="#fff" stroke-width="9.5"/><circle cx="46" cy="14" r="12" fill="#ff5a4f"/><circle cx="46" cy="14" r="9" fill="#ffc629"/></svg>
<h1>Tire os anúncios deste aparelho.</h1><p>Um celular desta casa está barrando propaganda. Ligue este aparelho a ele uma vez e pronto.</p></div></header><main>
<div class="box" id="ok" role="status"><h2>Este aparelho já está protegido.</h2>Não precisa fazer mais nada.</div>
<div class="box"><h2>Copie este endereço</h2><div class="url"><input id="u" readonly aria-label="Endereço de configuração" value="$url"><button id="c">Copiar</button></div></div>
$blocks
<small>Vale só neste Wi-Fi. Se o celular que filtra desligar, a internet daqui continua, só que com anúncios. YouTube, Instagram, Facebook e TikTok continuam com os deles, e alguns apps ignoram esta configuração.</small></main>
<script>var u=document.getElementById('u'),c=document.getElementById('c');c.onclick=function(){u.focus();u.select();u.setSelectionRange(0,999);try{document.execCommand('copy');c.textContent='Copiado'}catch(e){}};
var i=new Image();i.onload=function(){document.getElementById('ok').style.display='block'};i.src='http://${HouseServer.NAME}:${base.substringAfter(':')}/ok.svg?'+Date.now()</script></body></html>"""
    }
}
