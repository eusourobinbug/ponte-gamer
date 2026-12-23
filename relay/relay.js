// Ponte Gamer — retransmissor UDP opcional (experimental), para casas em CGNAT.
//
// Roda num servidor com IP público (VPS). Não vê nada do conteúdo: só repassa os pacotes
// WireGuard, que continuam criptografados de ponta a ponta entre o celular e o PC.
// ATENÇÃO: com retransmissor, TODO o vídeo passa pelo servidor (≈ 5,4 GB por hora a 12 Mbit/s)
// e a latência aumenta (ida e volta até o servidor).
//
// Uso:   node relay.js 51900
//   porta 51900 = lado do celular  (no painel do PC: Retransmissor = host-do-servidor:51900)
//   porta 51901 = lado do PC       (o PC fala com ela sozinho, com keepalive de 25 s)
// Libere as duas portas UDP no firewall do servidor.
"use strict";
const dgram = require("dgram");

const portaCel = parseInt(process.argv[2] || "51900", 10);
const portaPc = portaCel + 1;
const host = process.argv[3]; // opcional: endereço para escutar (padrão: todos, IPv4 e IPv6)
const TAM_MAX = 1600;

function lado(porta, nome) {
  const s = host && !host.includes(":") ? dgram.createSocket("udp4") : dgram.createSocket({ type: "udp6", ipv6Only: false });
  s.ultimo = null;
  s.on("error", (e) => { console.error(nome, e.message); });
  s.bind(porta, host, () => console.log(`${nome}: UDP ${porta}`));
  return s;
}

const cel = lado(portaCel, "celular");
const pc = lado(portaPc, "PC");
const cont = { celParaPc: 0, pcParaCel: 0, bytes: 0 };

function repassar(de, para, chave) {
  de.on("message", (msg, rinfo) => {
    if (msg.length > TAM_MAX) return;
    const novo = `${rinfo.address}|${rinfo.port}`;
    if (de.ultimo !== novo) {
      // O WireGuard de cada ponta autentica os pacotes; aqui só lembramos o endereço mais recente
      // (o celular troca de endereço ao alternar Wi-Fi/4G).
      de.ultimo = novo;
      de.destino = { address: rinfo.address, port: rinfo.port };
      console.log(new Date().toISOString(), `${chave}: novo endereço ${rinfo.address}:${rinfo.port}`);
    }
    if (!para.destino) return;
    para.send(msg, para.destino.port, para.destino.address);
    cont[chave === "celular" ? "celParaPc" : "pcParaCel"]++;
    cont.bytes += msg.length;
  });
}

repassar(cel, pc, "celular");
repassar(pc, cel, "PC");

setInterval(() => {
  if (cont.celParaPc || cont.pcParaCel)
    console.log(new Date().toISOString(), `celular→PC ${cont.celParaPc} pac · PC→celular ${cont.pcParaCel} pac · ${(cont.bytes / 1e6).toFixed(1)} MB`);
  cont.celParaPc = cont.pcParaCel = cont.bytes = 0;
}, 60000).unref();
