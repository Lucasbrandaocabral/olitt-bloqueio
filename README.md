# Olitt Bloqueio

App Android da **Olitt** que barra a maior parte dos anúncios em sites, jogos e apps, no Wi-Fi e no 4G/5G. Sem root e sem servidor.
Também pode barrar **casas de aposta** e **conteúdo adulto**.

Não barra anúncios que vêm do mesmo endereço do conteúdo: YouTube, Instagram, Facebook e TikTok.

## Como funciona

O app liga uma VPN local que recebe **só os pedidos de DNS** (a pergunta "qual é o endereço deste site?").
Endereço de anúncio recebe a resposta "não existe"; os outros seguem para o DNS da própria rede.
O resto da internet nem passa pela VPN. Nada é enviado para a Olitt.

| Parte | O que faz |
|---|---|
| `dns/Dns` | Lê e monta pacotes IPv4/UDP e mensagens DNS. Kotlin puro, com testes. |
| `dns/BlockList` | Lista em números de 64 bits ordenados: ~20 mil endereços em 150 KB. |
| `vpn/DnsEngine` | Laço da VPN: responde, repassa, guarda respostas e pega rastreador escondido em CNAME. |
| `vpn/BlockService` | Serviço da VPN, notificação, pausa e troca de rede. |
| `data/` | Filtro, regras da pessoa, números e atualização das listas. |
| `ci/listas.py` | Monta as listas só com fontes que permitem uso comercial (`licencas/LISTAS.md`). |
| `ci/telas.py` | Usa o app em Android 11 e 14 virtuais. A versão só é publicada se tudo passar. |

As listas são refeitas toda segunda e quinta e publicadas no release `listas`, de onde o app baixa.
A chave em `ci/debug.keystore.b64` é de **teste** e pública: trocar por uma secreta antes de distribuir.
