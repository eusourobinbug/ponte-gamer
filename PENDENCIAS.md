# Ponte Gamer — pendências antes de qualquer download (beta)

Estado em 23/12/2026: **código-fonte em preparação para publicação como
BETA; nenhum download publicado; NÃO é versão estável.** A pasta original foi
inventariada e este pacote foi montado por lista de permissão (sem chaves,
certificados, configs reais, builds antigos nem binários de terceiros).
Enquanto os itens abaixo não fecharem, **não anunciar que funciona fora de
casa** e não prometer download.

## O que já foi conferido no pacote limpo

- [x] Inventário da pasta original: Windows C#/.NET 10, Android Java
      (minSdk 26, compile/target SDK 36), retransmissor Node opcional e
      testes. Versões encontradas: Android `1.0`, Windows `1.0.0` —
      remarcadas para **1.0.0-beta** neste pacote.
- [x] Nenhum arquivo de chave/certificado/config real na pasta original
      (sem `.key`, `.conf`, `.pem`, `.pfx`, `.jks`, `.keystore`); a config
      real do PC fica fora da pasta, protegida com DPAPI, e a do celular no
      armazenamento privado do app. Nada disso entrou no pacote, então não
      há segredo para rotacionar a partir daqui.
- [x] Excluídos: `dist/` (APK e EXE antigos), builds (`build/`, `bin/`,
      `obj/`, `.class`), `local.properties`, ferramentas/SDKs e a pasta
      `terceiros/` inteira (zip e `wireguard.dll` de todas as arquiteturas).
      O DLL oficial virou dependência da fonte oficial
      (`windows/PonteGamer/nativo/LEIA-ME.txt`).
- [x] Licenças registradas em `THIRD_PARTY_NOTICES.md`: wireguard-nt
      (licença de binários pré-compilados, texto em `licencas/`),
      WireGuard Android (Apache-2.0, via Gradle), leitor de QR do Google
      Play Services (termos do Google, via Gradle) e fontes OFL 1.1 com
      textos incluídos. Não há FFmpeg/ViGEmBus neste projeto.
- [x] Assinatura debug removida do `release` Android: release agora exige
      chave própria fora do repositório.

## Teste real obrigatório do Jairo (4G/5G, fora de casa) — o bloqueio principal

Faça nesta ordem e anote o resultado de cada passo (sem mandar chaves, PIN,
IP público ou dados da rede para ninguém):

1. [ ] Reconstruir os dois lados a partir deste pacote limpo (Windows com o
       `wireguard.dll` oficial conferido; Android debug para o teste) e
       confirmar que sobem sem erro.
2. [ ] No PC, abrir a Ponte Gamer aceitando o UAC e rodar
       `windows\diagnostico.ps1` — tem que dar "Tudo certo no PC".
3. [ ] Parear o celular **no Wi-Fi de casa** pelo QR; o painel lista o
       celular.
4. [ ] **Ainda no Wi-Fi**, ativar a ponte e rodar **Testar a ponte**: o PC
       tem que ver o celular como IP do túnel e o UDP/vídeo simulado tem que
       passar. Se falhar aqui, parar e registrar o diagnóstico — é o passo
       que prova o caminho até o IP local do PC (weak host).
5. [ ] Abrir **só a UDP 51820** no roteador (ou UPnP pelo painel), ou
       liberar o IPv6, conforme o painel indicar. Anotar a situação:
       IPv4 público, DDNS, IPv6 ou CGNAT.
6. [ ] **Desligar o Wi-Fi do celular.** No 4G/5G, de preferência fora de
       casa: **Ativar ponte** → esperar **Conectada · direta** (ou
       "retransmitida", se for o caso) → **Testar a ponte** a 12 Mbit/s.
       Anotar latência, perda, quedas e reconexão.
7. [ ] **Teste final:** copiar o IP, abrir o Controle Stream, digitar IP e
       PIN e conferir **tela e joystick funcionando ao mesmo tempo** por
       pelo menos alguns minutos de jogo.
8. [ ] Com o jogo aberto, ligar e desligar o Wi-Fi do celular e conferir se
       a sessão se recupera sozinha (troca Wi-Fi ↔ 4G/5G).
9. [ ] Se houver travadas em cenas pesadas, rodar o **Teste de MTU** e
       anotar o resultado.
10. [ ] Repetir em outro dia e, se possível, outra rede/operadora. Testar
        também os negativos: celular removido no painel não conecta mais;
        código de pareamento errado é recusado; PC desligado não deixa a
        ponte "conectada" mentindo.
11. [ ] Só com 6–8 aprovados: preparar a pré-release (abaixo) e baixar dela
        para retestar fora de casa antes de divulgar qualquer download.

## Antes da pré-release para baixar

- [ ] APK **release assinado com chave própria** guardada fora do
      repositório (nunca debug), versão alinhada `1.0.0-beta` nos dois lados.
- [ ] ZIP do Windows reconstruído do pacote limpo, levando `PonteGamer.exe`
      + `wireguard.dll` oficial + `wireguard-nt-LICENSE.txt` juntos (a
      licença não permite o DLL solto) e avisos Apache-2.0 do WireGuard
      Android no pacote do APK, se aplicável.
- [ ] Publicar como **pre-release** no GitHub, com `SHA256SUMS.txt`, notas
      deixando o beta e os limites claros (latência, operadora, CGNAT) e
      sem promessa de estabilidade.
- [ ] Desinstalação/recuperação documentadas e testadas: remover adaptador,
      regras de firewall, tarefa agendada (se ligada), config/logs do PC e
      fechar a porta do roteador/UPnP. Hoje não há desinstalador.
- [ ] Revisão de segurança de rede final: menor privilégio do túnel (só o
      PC), revogação/expiração de pareamento, limite de tentativas,
      comportamento do retransmissor (logs de endereços, abuso, custo de
      franquia) e do UPnP.
- [ ] Capturas de tela sem dados reais (IPs, nomes de aparelhos, DDNS) para
      README/divulgação, sem rosto humano.

## Regras que continuam valendo

- Nunca publicar a pasta original inteira; só pacotes limpos por lista de
  permissão, com varredura de segredos antes de cada publicação.
- Chave privada, config real, PIN, código de pareamento e dados da rede
  nunca vão para o repositório, Issues ou divulgação.
- Sem o teste real aprovado, a Ponte Gamer é **beta em teste**: pode-se
  mostrar a construção e o código, sem prometer download nem funcionamento
  fora de casa.
