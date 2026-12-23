# Gera o ícone da Ponte Gamer (logo do Estilo Bug: quadrado arredondado vermelho com carinha + ponte)
# Saída: PonteGamer\icone.ico e ..\android\app\src\main\res\mipmap-*\ic_launcher.png
Add-Type -AssemblyName System.Drawing
$raiz = Split-Path -Parent $MyInvocation.MyCommand.Path

function Desenhar([int]$t) {
    $bmp = New-Object System.Drawing.Bitmap $t, $t
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = 'AntiAlias'
    $g.Clear([System.Drawing.Color]::Transparent)
    $s = $t / 64.0
    $fundo = [System.Drawing.Color]::FromArgb(255, 7, 9, 15)
    $vermelho = [System.Drawing.Color]::FromArgb(255, 255, 46, 69)
    $azul = [System.Drawing.Color]::FromArgb(255, 58, 168, 255)
    $r = 14 * $s; $x = 4 * $s; $w = 56 * $s
    $path = New-Object System.Drawing.Drawing2D.GraphicsPath
    $path.AddArc($x, $x, $r, $r, 180, 90); $path.AddArc($x + $w - $r, $x, $r, $r, 270, 90)
    $path.AddArc($x + $w - $r, $x + $w - $r, $r, $r, 0, 90); $path.AddArc($x, $x + $w - $r, $r, $r, 90, 90)
    $path.CloseFigure()
    $g.FillPath((New-Object System.Drawing.SolidBrush $fundo), $path)
    $caneta = New-Object System.Drawing.Pen $vermelho, (4 * $s)
    $g.DrawPath($caneta, $path)
    $olho = New-Object System.Drawing.Pen $azul, (4.5 * $s)
    $olho.StartCap = 'Round'; $olho.EndCap = 'Round'
    $g.DrawLine($olho, 20 * $s, 25 * $s, 28 * $s, 25 * $s)
    $g.DrawLine($olho, 36 * $s, 25 * $s, 44 * $s, 25 * $s)
    # sorriso em arco, que também lembra uma ponte
    $boca = New-Object System.Drawing.Pen $vermelho, (4.5 * $s)
    $boca.StartCap = 'Round'; $boca.EndCap = 'Round'
    $g.DrawArc($boca, 18 * $s, 26 * $s, 28 * $s, 18 * $s, 20, 140)
    $g.Dispose()
    return $bmp
}

function Png([System.Drawing.Bitmap]$b) { $ms = New-Object System.IO.MemoryStream; $b.Save($ms, [System.Drawing.Imaging.ImageFormat]::Png); return ,$ms.ToArray() }

$tamanhos = 16, 32, 48, 256
$pngs = foreach ($t in $tamanhos) { ,(Png (Desenhar $t)) }
$ms = New-Object System.IO.MemoryStream
$bw = New-Object System.IO.BinaryWriter $ms
$bw.Write([UInt16]0); $bw.Write([UInt16]1); $bw.Write([UInt16]$tamanhos.Count)
$off = 6 + 16 * $tamanhos.Count
for ($i = 0; $i -lt $tamanhos.Count; $i++) {
    $t = $tamanhos[$i]; $d = $pngs[$i]
    $bw.Write([byte]($(if ($t -ge 256) { 0 } else { $t }))); $bw.Write([byte]($(if ($t -ge 256) { 0 } else { $t })))
    $bw.Write([byte]0); $bw.Write([byte]0); $bw.Write([UInt16]1); $bw.Write([UInt16]32)
    $bw.Write([UInt32]$d.Length); $bw.Write([UInt32]$off); $off += $d.Length
}
foreach ($d in $pngs) { $bw.Write($d) }
[System.IO.File]::WriteAllBytes((Join-Path $raiz 'PonteGamer\icone.ico'), $ms.ToArray())

$mip = @{ 'mdpi' = 48; 'hdpi' = 72; 'xhdpi' = 96; 'xxhdpi' = 144; 'xxxhdpi' = 192 }
foreach ($k in $mip.Keys) {
    $dir = Join-Path $raiz "..\android\app\src\main\res\mipmap-$k"
    New-Item -ItemType Directory -Force $dir | Out-Null
    (Desenhar $mip[$k]).Save((Join-Path $dir 'ic_launcher.png'), [System.Drawing.Imaging.ImageFormat]::Png)
}
(Desenhar 256).Save((Join-Path $raiz 'PonteGamer\web\icone.png'), [System.Drawing.Imaging.ImageFormat]::Png)
"ok"
