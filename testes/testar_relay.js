// Teste do retransmissor no loopback: "PC" registra, "celular" manda, os dois lados recebem.
const { spawn } = require("child_process");
const dgram = require("dgram");
const r = spawn(process.execPath, [__dirname + "/../relay/relay.js", "51990", "127.0.0.1"], { stdio: "inherit" });
const pc = dgram.createSocket("udp4"), cel = dgram.createSocket("udp4");
let ok = 0;
setTimeout(() => {
  pc.on("message", (m) => { if (m.toString() === "do-celular") { console.log("OK PC recebeu do celular"); ok++; pc.send("do-pc", 51991, "127.0.0.1"); } });
  cel.on("message", (m) => { if (m.toString() === "do-pc") { console.log("OK celular recebeu do PC"); ok++; fim(); } });
  pc.send("keepalive", 51991, "127.0.0.1");               // PC registra no lado dele
  setTimeout(() => cel.send("do-celular", 51990, "127.0.0.1"), 200);
}, 500);
function fim() { console.log(ok === 2 ? "RETRANSMISSOR OK" : "FALHA"); r.kill(); process.exit(ok === 2 ? 0 : 1); }
setTimeout(() => { console.log("FALHA (tempo)"); r.kill(); process.exit(1); }, 4000);
