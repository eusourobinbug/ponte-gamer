"""Compara o QR da Ponte Gamer (C#) com a biblioteca Python qrcode, módulo a módulo.
Uso: python -I comparar_qr.py <PonteGamer.exe>"""
import random, string, subprocess, sys, os, tempfile
import qrcode

exe = sys.argv[1]
random.seed(7)
casos = []
for n in [5, 14, 30, 60, 85, 106, 122, 140, 152, 180, 213, 251, 287, 331, 362, 412]:
    txt = "pontegamer://parear?" + "".join(random.choice(string.ascii_lowercase + string.digits + "-_=&") for _ in range(max(0, n - 20)))
    casos.append((random.randrange(8), txt))
tmp = tempfile.mkdtemp()
ent, sai = os.path.join(tmp, "e.txt"), os.path.join(tmp, "s.txt")
open(ent, "w", encoding="utf-8").write("\n".join(f"{m}|{t}" for m, t in casos))
subprocess.run([exe, "--qr-dump", ent, sai], check=True)
blocos = open(sai, encoding="utf-8").read().split("# ")[1:]
falhas = 0
for (mask, txt), bloco in zip(casos, blocos):
    linhas = bloco.strip().splitlines()
    cab, mat = linhas[0], linhas[1:]
    ver = int(cab.split()[0][1:])
    q = qrcode.QRCode(version=ver, error_correction=qrcode.constants.ERROR_CORRECT_M, border=0, mask_pattern=mask)
    q.add_data(txt.encode(), optimize=0)
    q.make(fit=False)
    ref = ["".join("1" if c else "0" for c in row) for row in q.get_matrix()]
    ok = ref == mat
    falhas += not ok
    print(("OK   " if ok else "FALHA"), f"versão {ver:2d} máscara {mask} ({len(txt)} bytes)")
print("TODOS IGUAIS" if not falhas else f"{falhas} DIFERENTES")
sys.exit(1 if falhas else 0)
