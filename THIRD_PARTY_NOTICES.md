# Avisos de terceiros — Ponte Gamer (beta)

O código próprio da Ponte Gamer é MIT (ver `LICENSE`). Os componentes abaixo
são de terceiros, mantêm as próprias licenças e **não** estão cobertos pela
licença MIT deste repositório. Nenhum binário de terceiro é distribuído neste
repositório: cada um é obtido da fonte oficial, como descrito abaixo.

## WireGuard para Windows — wireguard-nt (`wireguard.dll`)

- O que é: driver/biblioteca oficial do WireGuard para Windows, usado pelo
  programa do PC para criar o adaptador do túnel. Versão usada no
  desenvolvimento: wireguard-nt 0.10.1.
- **Não incluído neste repositório.** Baixe o pacote oficial em
  https://download.wireguard.com/ (wireguard-nt) e coloque o
  `bin/amd64/wireguard.dll` em `windows/PonteGamer/nativo/wireguard.dll`
  (ver `windows/PonteGamer/nativo/LEIA-ME.txt`). Confira a assinatura do
  arquivo (WireGuard LLC) antes de usar.
- Licença: "Prebuilt Binaries License" da WireGuard LLC — texto completo em
  [`licencas/wireguard-nt-LICENSE.txt`](licencas/wireguard-nt-LICENSE.txt).
  Em resumo: uso permitido pela API pública (`wireguard.h`); redistribuição
  só junto de software que usa essa API, sem remover avisos e sem usar o nome
  WireGuard para endossar o produto. Por isso, uma futura pré-release para
  baixar precisa levar o `wireguard.dll` junto do programa **e** esse texto
  de licença no mesmo pacote — nunca o DLL solto.
- O código próprio que conversa com essa API está em
  `windows/PonteGamer/WireGuardNt.cs` (MIT, como o resto do código próprio).

## WireGuard para Android — `com.wireguard.android:tunnel`

- O que é: backend oficial do WireGuard para Android (GoBackend +
  `libwg-go.so`), o mesmo motor do aplicativo WireGuard, usado dentro do app
  Android via `VpnService`. Versão fixada no build: `1.0.20230706`.
- **Não incluído neste repositório.** É buscado pelo Gradle no Maven Central
  ao compilar (`android/app/build.gradle`).
- Licença: Apache License 2.0, conforme o projeto oficial
  (https://www.wireguard.com/ e o repositório wireguard-android). Ao
  distribuir um APK, inclua os avisos exigidos pela Apache-2.0.

## Leitor de QR — Google Play Services Code Scanner

- O que é: `com.google.android.gms:play-services-code-scanner:16.1.0`, usado
  para ler o QR de pareamento sem pedir permissão de câmera ao app.
- **Não incluído neste repositório.** É buscado pelo Gradle no repositório
  Google ao compilar.
- Licença/termos: termos do Google Play Services / Android SDK, dos
  respectivos donos. Quem compila e distribui o APK deve conferir esses
  termos.

## Ferramentas de compilação e plataforma

- .NET 10 / Windows Forms (Microsoft): o programa do Windows é compilado com
  o SDK oficial; a publicação autocontida embute o runtime da Microsoft, que
  mantém a própria licença. Não há código da Microsoft neste repositório.
- Android SDK, Gradle e Java: usados só para compilar; nada deles é
  distribuído aqui.
- Node.js: o retransmissor opcional (`relay/relay.js`) usa só a biblioteca
  padrão do Node; nenhum pacote de terceiro é necessário.

## Fontes (tipografia)

Incluídas neste repositório junto dos textos de licença, como a licença pede:

- **Chakra Petch**, **Inter** e **JetBrains Mono** — SIL Open Font License
  1.1. Textos em `android/app/src/main/assets/fonts/OFL-*.txt`. As mesmas
  fontes aparecem também em `windows/PonteGamer/web/` para o painel local.

## Serviços consultados em tempo de execução (não são código)

- Serviço público de "qual é meu IP" (`api.ipify.org`): o programa do PC o
  consulta para descobrir o IP público da casa e mostrar no painel. Nenhuma
  chave ou conteúdo do túnel é enviado a ele.
- DDNS (ex.: DuckDNS, No-IP) e retransmissor: opcionais, contratados/
  hospedados pelo próprio usuário, sob os termos de cada serviço.

## O que NÃO há neste projeto

Conferido no inventário de 23/12/2026: não há FFmpeg, ViGEmBus nem outros
drivers embutidos na Ponte Gamer. Se um dia entrarem, entram aqui primeiro,
com licença e crédito.
