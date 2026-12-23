# Diagnóstico da Ponte Gamer no PC (só lê, não muda nada).
# Rode com a Ponte Gamer aberta:  powershell -ExecutionPolicy Bypass -File diagnostico.ps1
$ErrorActionPreference = 'SilentlyContinue'
$falhas = 0
function Ok($nome, $cond, $extra = '') {
    if ($cond) { Write-Host "OK    $nome $extra" -ForegroundColor Green }
    else { Write-Host "FALHA $nome $extra" -ForegroundColor Red; $script:falhas++ }
}

$cfgArq = Join-Path $env:ProgramData 'PonteGamer\config.json'
$cfg = if (Test-Path $cfgArq) { Get-Content $cfgArq -Raw | ConvertFrom-Json } else { $null }
$rede = if ($cfg) { $cfg.Rede } else { '10.77.0' }
$porta = if ($cfg) { $cfg.Porta } else { 51820 }
$portaTx = if ($cfg) { $cfg.PortaTransmissor } else { 9000 }
$ipPc = "$rede.1"

$ad = Get-NetAdapter -Name 'PonteGamer'
Ok 'Adaptador PonteGamer existe' ($ad -ne $null) "($($ad.InterfaceDescription), $($ad.Status))"
Ok 'Adaptador ligado' ($ad.Status -eq 'Up')
$ip = Get-NetIPAddress -InterfaceAlias 'PonteGamer' -AddressFamily IPv4
Ok "IP do túnel $ipPc/24" ($ip.IPAddress -eq $ipPc -and $ip.PrefixLength -eq 24) "($($ip.IPAddress)/$($ip.PrefixLength))"
$if = Get-NetIPInterface -InterfaceAlias 'PonteGamer' -AddressFamily IPv4
Ok 'Weak host receive (celular alcança o IP local do PC)' ($if.WeakHostReceive -eq 'Enabled')
Ok 'Weak host send (resposta volta pelo túnel)' ($if.WeakHostSend -eq 'Enabled')
Ok 'Encaminhamento desligado (só o PC, não a casa toda)' ($if.Forwarding -eq 'Disabled')
Ok 'MTU do túnel' ($if.NlMtu -ge 1200) "($($if.NlMtu))"
$rota = Get-NetRoute -DestinationPrefix "$rede.0/24" -InterfaceAlias 'PonteGamer'
Ok "Rota $rede.0/24 pelo túnel" ($rota -ne $null)

Ok 'Regra de firewall da porta UDP' ((Get-NetFirewallRule -DisplayName 'Ponte Gamer - WireGuard (UDP)') -ne $null)
Ok 'Regra de firewall dos serviços' ((Get-NetFirewallRule -DisplayName 'Ponte Gamer - servicos do tunel') -ne $null)
Ok "WireGuard escutando UDP $porta" ((Get-NetUDPEndpoint -LocalPort $porta) -ne $null)
Ok "Sonda em $ipPc`:47802" ((Get-NetUDPEndpoint -LocalAddress $ipPc -LocalPort 47802) -ne $null)
Ok 'Transmissor de teste TCP 47803' ((Get-NetTCPConnection -LocalPort 47803 -State Listen) -ne $null)
Ok 'Pareamento TCP 47801' ((Get-NetTCPConnection -LocalPort 47801 -State Listen) -ne $null)

$tx = Get-NetTCPConnection -LocalPort $portaTx -State Listen | Select-Object -First 1
$txProc = if ($tx) { (Get-Process -Id $tx.OwningProcess).ProcessName } else { '' }
Ok "Transmissor do streaming na porta $portaTx" ($tx -ne $null) "($txProc em $($tx.LocalAddress))"
if ($tx -and $tx.LocalAddress -ne '0.0.0.0') {
    Write-Host "      Atenção: o transmissor escuta só em $($tx.LocalAddress). Pelo túnel o celular usa esse mesmo IP; confira se é o que você digita." -ForegroundColor Yellow
}

Write-Host ''
$pares = if ($cfg) { $cfg.Celulares } else { @() }
Write-Host "Celulares pareados: $(@($pares).Count)"
foreach ($c in $pares) { Write-Host "  - $($c.Nome)  $($c.Ip)" }
Write-Host ''
if ($falhas -eq 0) { Write-Host 'Tudo certo no PC.' -ForegroundColor Green } else { Write-Host "$falhas item(ns) com problema." -ForegroundColor Red }
