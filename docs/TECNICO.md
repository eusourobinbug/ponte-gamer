# Ponte Gamer — documento técnico (beta)

> ⚠️ **Beta em teste.** Este documento descreve o desenho e o que foi provado
> em laboratório. **Ainda não há prova em aparelho real fora de casa, com
> Wi-Fi desligado e só no 4G/5G** — esse é o teste que falta (roteiro em
> [`../PENDENCIAS.md`](../PENDENCIAS.md)). Não trate nada aqui como promessa
> de funcionamento fora de casa nem de estabilidade.

A Ponte Gamer leva o aplicativo de streaming **Controle Stream** para fora da
rede de casa, sem mudar nada nele: no celular você continua digitando **o
mesmo IP local do PC** (ex.: `192.168.0.10`) e **o mesmo PIN**. A ponte cria um
túnel **WireGuard** só até o seu PC e faz esse IP local ser alcançável de fora.

- **Windows:** programa em C#/.NET 10 (bandeja + painel web local), usando o
  driver oficial wireguard-nt (baixado da fonte oficial; ver
  `windows/PonteGamer/nativo/LEIA-ME.txt`).
- **Android:** aplicativo Java com o backend oficial do WireGuard embutido via
  Gradle; não precisa instalar aplicativo de VPN separado.
- O Controle Stream (código, instalador, ajustes e interface) **não foi
  alterado** por este projeto.

```
 Celular (4G/5G)                              Internet                          PC de casa
┌──────────────────────────┐                                         ┌───────────────────────────────┐
│ Controle Stream (app)    │                                         │ Controle Stream (PC)          │
│   conecta no IP local    │                                         │   escuta na rede local        │
│        │ rota só p/ esse IP                                        │        ▲ (weak host)          │
│ Ponte Gamer (VpnService) │══ WireGuard, UDP 51820 (única porta) ══▶│ Ponte Gamer (wireguard-nt)    │
│   10.77.0.2              │      criptografado de ponta a ponta     │   adaptador "PonteGamer"      │
│ resto do celular → 4G/5G │                                         │   10.77.0.1                   │
└──────────────────────────┘                                         └───────────────────────────────┘
```

## Como funciona

**No Android:** o app usa o `VpnService` do Android com o backend oficial do
WireGuard (`com.wireguard.android:tunnel`, o mesmo motor do app WireGuard). A
VPN instala **só duas rotas /32**: o IP local do PC e o IP do PC dentro do
túnel (`10.77.0.1`). Todo o resto do celular segue pela conexão normal (sem
DNS, sem rota padrão).

**No Windows:** a Ponte Gamer cria o adaptador `PonteGamer` com o driver
oficial **wireguard-nt**, dá a ele o IP `10.77.0.1/24` e liga o **weak host**
só nesse adaptador. Com isso o Windows aceita, pelo túnel, pacotes para o
próprio IP local do PC e responde por ele. O encaminhamento fica desligado:
o celular alcança **só o PC**, não os outros aparelhos da casa.

**IP digitado ≠ endereço da internet:** o IP que você digita no streaming é
sempre o IP local. A ponte, por baixo, liga o celular a um endereço de
internet (DDNS, IPv6, IPv4 público ou retransmissor). Esses endereços nunca
aparecem no app de streaming.

**Limite conhecido:** a busca automática de PC na rede (broadcast) não
atravessa uma VPN. Digite o IP local (ou use o QR do Controle Stream, que já
traz esse IP).

## Compilar

Pré-requisitos (ajuste pelas variáveis de ambiente dos scripts):

- Windows: .NET SDK 10 (`DOTNET` ou `dotnet` no PATH) e o `wireguard.dll`
  oficial em `windows/PonteGamer/nativo/` (ver o LEIA-ME dessa pasta).
- Android: Java 17+ (`JAVA_HOME`), Gradle (`GRADLE` ou no PATH) e Android
  SDK 36 (`ANDROID_HOME`).

```powershell
windows\compilar.bat   # saída em dist\PonteGamer-Windows\
android\compilar.bat   # saída em dist\PonteGamer.apk (DEBUG, só para teste)
```

Componentes de terceiros e licenças: [`../THIRD_PARTY_NOTICES.md`](../THIRD_PARTY_NOTICES.md).

## Pareamento e segurança

- Pareamento em casa, no mesmo Wi-Fi, por QR (vale poucos minutos, um celular
  só; códigos errados repetidos fecham o pareamento) ou código digitado.
- Cada lado gera a própria chave WireGuard; só as **chaves públicas** são
  trocadas, autenticadas com HMAC-SHA256 do segredo do QR/código. Nenhuma
  chave privada sai do aparelho.
- Só a porta UDP do túnel fica exposta. O WireGuard não responde a quem não
  tem uma chave pareada (a porta parece fechada).
- O celular pareado só alcança o PC (sem encaminhamento para a casa).
  Remover um celular no painel revoga o acesso na hora.
- Chave privada do PC: guardada no próprio PC, protegida com DPAPI, fora
  deste repositório. No celular: armazenamento privado do app, sem backup.
- O painel só escuta em `127.0.0.1`, exige um token por sessão e recusa Host
  estranho (proteção contra DNS rebinding).
- O PIN do streaming continua sendo gerado e conferido só pelo Controle
  Stream.
- Para descobrir o IP público, o programa consulta um serviço público de
  "qual é meu IP"; o UPnP (abrir a porta do túnel no roteador) só acontece
  pelo botão do painel.

## Internet de casa: CGNAT, DDNS, IPv6 e retransmissor

No painel, o cartão **Internet de casa** mostra o IPv4 público, o IPv4 na WAN
do roteador (UPnP), o IPv6 do PC e se há **CGNAT**. Exponha **somente** a
porta do túnel; as portas do streaming continuam fechadas para a internet.

| Situação da sua internet | Caminho | Custo |
|---|---|---|
| IPv4 público (sem CGNAT) | Roteador: encaminhar **UDP 51820 → IP local do PC**, ou botão **Abrir porta por UPnP** | grátis |
| IPv4 público que muda | Além do acima, um DDNS grátis no campo **Nome fixo (DDNS)** e parear de novo | grátis |
| CGNAT, mas com IPv6 | Liberar **UDP 51820 para o IPv6 do PC** no firewall IPv6 do roteador (precisa o 4G/5G também ter IPv6) | grátis |
| CGNAT sem IPv6 | Pedir IP público à operadora, ou usar o **retransmissor** | operadora / servidor seu |

### Retransmissor (opcional, experimental)

`relay/relay.js` é um repassador UDP simples para um servidor com IP público
(qualquer VPS com Node.js): `node relay.js 51900`, liberando UDP 51900 e
51901 no servidor. O conteúdo continua criptografado de ponta a ponta (o
servidor só vê pacotes WireGuard), mas **todo o vídeo passa pelo servidor**
(≈ 5,4 GB por hora a 12 Mbit/s), a latência aumenta e o retransmissor
registra no log os endereços que conectam. Experimental: não foi testado pela
internet de verdade.

## Qualidade da conexão (desenho, a provar no aparelho)

- A tela do app mostra estado, direta/retransmitida, latência (mediana e
  p95, com e sem vídeo chegando), perda de pacotes, se o transmissor está
  aberto no PC, rede do celular e último handshake. Uma sonda manda pacotes
  pequenos até `10.77.0.1:47802`.
- Troca Wi-Fi ↔ 4G/5G: o túnel não é refeito durante o jogo; quem resolve é
  o roaming do WireGuard, com keepalive de 25 s para segurar o NAT da
  operadora. Só reconecta se o PC ficar sem responder ou o endereço deixar
  de valer.
- A ponte não tem fila própria nem buffer: os pacotes vão direto do driver
  para a rede. Se o atraso piorar muito com vídeo, o gargalo costuma ser a
  fila da rede (bufferbloat) e quem resolve é baixar a taxa de bits no app
  de streaming.
- MTU 1280 do túnel, dimensionado para o maior pacote do streaming caber sem
  fragmentar na maioria das redes móveis. O app tem **Teste de MTU** para
  conferir no aparelho.

## Testes da ponte (no celular)

Com a ponte conectada, **Testar a ponte** conversa com um "transmissor de
teste" no PC, em portas próprias (TCP 47803, UDP 47804), imitando o padrão de
rede do Controle Stream: TCP no IP local do PC informando uma porta UDP de
vídeo, conferência de que a origem é o IP do túnel, UDP de "controle" de
outra porta e "vídeo" simulado na taxa escolhida enquanto o controle é
medido.

## O que foi testado em laboratório e o que falta no aparelho

Ambiente do desenvolvimento: PC Windows sem administrador na sessão, sem
celular e sem 4G/5G. Executado e aprovado na época (repetível pelos testes
deste repositório):

| Teste | Como | Resultado registrado |
|---|---|---|
| Curve25519 das chaves do PC | autoteste do programa Windows (vetores da RFC 7748) | 4/4 OK |
| QR do pareamento | `testes/comparar_qr.py` contra biblioteca de referência, versões 2–15 | 16/16 iguais |
| Código real do app Android (pareamento, sonda, teste) contra o PC simulado | `testes/java/Harness.java` em JVM de desktop | 25/25 OK |
| Retransmissor nos dois sentidos | `testes/testar_relay.js` | OK |
| APK contém o motor WireGuard e o serviço de VPN | inspeção do pacote | OK |

**Não provado ainda (precisa do aparelho e da rua):**

- Subir o túnel de verdade com administrador (UAC) e celular real.
- O weak host do Windows entregando o tráfego ao Controle Stream pelo túnel,
  com tela e joystick funcionando ao mesmo tempo.
- Pareamento pela câmera, `VpnService`, troca Wi-Fi ↔ 4G/5G, latência e
  perda reais na operadora, CGNAT/IPv6/DDNS/retransmissor pela internet.

## Pastas

```
windows/PonteGamer/   C# (.NET 10, WinForms na bandeja + painel web local)
  WireGuardNt.cs        interface com o wireguard-nt (API pública)
  RedeWindows.cs        IP do túnel, MTU, weak host, firewall, IPs locais/IPv6
  Pareamento.cs         pareamento com HMAC (porta 47801, só rede local)
  Servicos.cs           sonda (47802, só no túnel) e transmissor de teste (47803/47804)
  Internet.cs           IP público, UPnP (só a UDP do túnel), detecção de CGNAT
  Qr.cs, X25519.cs      QR code e Curve25519 próprios (sem dependências)
  web/index.html        painel local
windows/diagnostico.ps1 conferência do PC (só leitura)
android/              app Java (sem AndroidX)
  PonteService.java     túnel, endereços, reconexão, notificação
  Sonda.java            latência/perda e teste de MTU
  TestePonte.java       teste TCP/UDP/vídeo simulado
relay/relay.js        retransmissor opcional (experimental)
testes/               testes repetíveis (QR, harness Java, retransmissor)
licencas/             textos de licença de terceiros incluídos
```

Portas da Ponte Gamer: UDP 51820 (túnel, a única exposta), TCP 47800 (painel,
só `127.0.0.1`), TCP 47801 (pareamento, só rede local e só com o pareamento
aberto), UDP 47802 (sonda, só dentro do túnel), TCP 47803 / UDP 47804
(transmissor de teste, só aceita IPs do túnel).

---
PONTE GAMER · por Robin Bug — @eusourobinbug
