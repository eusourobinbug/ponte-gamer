# Ponte Gamer 🌉🎮 — BETA em teste

🎭 O Robin Bug cria. 🤖 O Bugzinho explica. 💻 Você usa de graça.

> ⚠️ **BETA / pré-release em teste — ainda NÃO é versão estável.**
> O código está publicado aqui para acompanhar e testar com cuidado, mas o **download ainda está em preparação** e a ponte **ainda não passou pelo teste real fora de casa, com Wi-Fi desligado e só no 4G/5G**. Ou seja: **não prometemos que funciona fora da sua casa** por enquanto. Quando esse teste real passar, a gente anuncia — sem pressa e sem gambiarra.

## 🎭 O Bug apresenta

Cúmplice, prepare-se: criei a **Ponte Gamer**! 😂

A ideia é simples de falar e difícil de fazer: o **Controle Stream** (meu aplicativo que leva a tela e o controle do PC para o celular) foi feito para a rede de casa. A Ponte Gamer cria um **túnel seguro WireGuard só até o seu PC**, para o celular tentar alcançar esse mesmo PC de fora de casa — digitando o mesmo IP local e o mesmo PIN de sempre no Controle Stream, sem mudar nada nele.

Meu plano maligno? Você não pagar nada. 😂

O que ela **não** é:

- Não é uma VPN para navegar na internet toda: só duas rotinhas apontam para o seu PC; o resto do celular segue pela conexão normal.
- Não alcança os outros aparelhos da sua casa: o encaminhamento fica desligado, o celular só fala com o PC.
- Não substitui o Controle Stream: ela é a ponte; quem mostra a tela e o controle continua sendo ele.
- Não é mágica contra operadora: se a sua internet de casa está atrás de CGNAT sem IPv6, pode precisar de IP público, DDNS ou do retransmissor opcional (experimental, ver abaixo).

## 🤖 O Bugzinho explica, passo a passo

> Aprendi uma coisa! Vem que eu te mostro. — Bugzinho

### Status atual: código-fonte publicado, download em preparação 🚧

1. O código-fonte da Ponte Gamer **1.0.0-beta** (Windows + Android + retransmissor opcional) está aqui, aberto e gratuito.
2. O **APK e o programa do Windows para baixar ainda não foram publicados**. Antes disso faltam: o teste real no 4G/5G fora de casa, a assinatura própria do APK (hoje só existe build de teste/debug), a reconstrução limpa dos dois lados e os hashes de verificação.
3. Quando a pré-release estiver pronta e testada, o download aparece na página **Releases** deste repositório, marcado como **pre-release (beta)** — sem prometer data.

### Como vai ser o teste (quando a pré-release sair), com segurança

Use **só nos seus aparelhos e na sua rede**. Nunca compartilhe chaves, código de pareamento, PIN, senhas ou dados da sua rede — nem em Issues.

1. **Em casa, no mesmo Wi-Fi:** abra a Ponte Gamer no PC (ela pede administrador para criar o adaptador do túnel e abre o painel só no próprio PC, em `http://127.0.0.1:47800`). Instale o app no celular.
2. No painel do PC, clique em **Mostrar QR de pareamento** e, no celular, em **Ler QR do PC** (ou digite o código). O QR vale poucos minutos e para um celular só. Cada aparelho gera a própria chave; nenhuma chave privada sai do aparelho.
3. **Ainda no Wi-Fi**, ative a ponte no celular e rode **Testar a ponte**. Se isso não passar em casa, não adianta ir para a rua: pare e conte o erro na aba Issues (sem dados da sua rede).
4. Para tentar de fora, exponha **somente a porta UDP do túnel** (51820) no roteador — ou use o botão de UPnP do painel, se você confiar no seu roteador. As portas do streaming continuam fechadas para a internet.
5. **Desligue o Wi-Fi do celular** e teste no 4G/5G: **Ativar ponte** → **Testar a ponte** → abra o Controle Stream com o IP e o PIN de sempre.
6. Deu problema ou quer parar? Desative a ponte no celular, remova o celular no painel do PC (revoga o acesso na hora) e feche a Ponte Gamer no PC. Se abriu porta no roteador/UPnP, feche também.

### E se a internet de casa não deixar? (CGNAT, IP que muda)

O painel mostra a situação da sua internet e sugere o caminho: porta UDP no roteador, nome fixo (DDNS) se o IP muda, IPv6 quando houver, ou o **retransmissor** (`relay/relay.js`, um repassador UDP para um servidor com IP público que você mesmo hospeda). O retransmissor é **experimental**, todo o vídeo passa pelo servidor (gasta franquia dos dois lados e aumenta o atraso) e ele registra os endereços que conectam no log do servidor. O conteúdo continua criptografado de ponta a ponta pelo WireGuard.

## Avisos importantes de segurança e privacidade

- **Beta de verdade:** pode falhar, cair ou não conectar na sua operadora/roteador. Não use como única forma de acessar algo importante.
- Só a porta UDP do túnel fica exposta; o WireGuard não responde a quem não tem uma chave pareada. Mesmo assim, abrir porta no roteador é decisão sua: abra só essa, só para o seu PC, e feche quando não usar.
- O programa do Windows cria um adaptador de rede, regras de firewall próprias e, se você ligar a opção, uma tarefa para iniciar com o Windows. Ainda **não há desinstalador** nesta beta (ver `PENDENCIAS.md`).
- A chave privada do PC fica guardada no próprio PC, protegida pelo Windows (DPAPI), fora deste repositório. No celular, fica no armazenamento privado do app, sem backup.
- Para descobrir como o PC é alcançado de fora, o programa consulta um serviço público de "qual é meu IP" e pode conversar com o seu roteador (UPnP). Nada disso manda suas chaves ou o conteúdo do jogo para terceiros.
- O PIN do streaming continua sendo gerado e conferido só pelo Controle Stream. A Ponte Gamer não guarda o seu PIN.
- Projeto independente, sem afiliação com WireGuard LLC, Google, Microsoft ou operadoras. WireGuard é marca dos respectivos donos; componentes de terceiros mantêm as próprias licenças (ver [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)).

## Para quem quer compilar e ajudar a testar

Detalhes técnicos, portas, desenho do túnel e o que já foi testado em laboratório: [`docs/TECNICO.md`](docs/TECNICO.md). O roteiro completo do teste real que ainda falta: [`PENDENCIAS.md`](PENDENCIAS.md).

- **Windows** (`windows/`): C#/.NET 10, WinForms na bandeja + painel web local. Precisa do `wireguard.dll` oficial do wireguard-nt em `windows/PonteGamer/nativo/` — ele **não vem neste repositório**; siga [`windows/PonteGamer/nativo/LEIA-ME.txt`](windows/PonteGamer/nativo/LEIA-ME.txt) e depois rode `windows\compilar.bat`.
- **Android** (`android/`): Java, sem AndroidX, com o backend oficial do WireGuard para Android buscado pelo Gradle. `android\compilar.bat` gera o APK **debug** de teste. Release exige chave de assinatura própria, fora do repositório.
- **Retransmissor** (`relay/`): Node.js, opcional e experimental — `node relay.js 51900` num servidor seu com IP público.
- **Testes** (`testes/`): testes repetíveis de QR, pareamento/sonda em JVM de desktop e retransmissor. Eles provam partes em laboratório, **não** substituem o teste real no 4G/5G.

## Licença

O código da Ponte Gamer é **MIT** — veja [`LICENSE`](LICENSE). O nome Ponte Gamer/Robin Bug, o personagem Bug/Bugzinho e as artes não estão incluídos nessa licença. Componentes de terceiros mantêm as próprias licenças, listadas em [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).

## Problemas e sugestões

Achou um erro ou tem uma ideia? Abra uma conversa na aba **Issues**, contando o aparelho, a rede (Wi-Fi de casa, 4G/5G, operadora se quiser) e o que aconteceu — **sem** chaves, códigos, PIN, senhas, IP público ou dados da sua rede. Sem vergonha de perguntar: ninguém nasce sabendo. 💙

Todos os aplicativos e redes do Robin Bug: https://eusourobinbug.github.io/links/

🌎 Vamos fazer do mundo um BUG melhor!
