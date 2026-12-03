param([int]$Port = 8765)
$ErrorActionPreference = 'Stop'
$listener = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue
if (-not $listener) {
    $root = Split-Path -Parent $PSScriptRoot
    $relay = Join-Path $root 'backend\relay.py'
    $python = (Get-Command python.exe -ErrorAction Stop).Source
    Start-Process -FilePath $python -ArgumentList @('-u', ('"' + $relay + '"'), '--port', $Port) -WorkingDirectory $root -WindowStyle Hidden
}
$health = "http://127.0.0.1:$Port/health"
$headers = @{}
if ($env:BOOK_RELAY_KEY) { $headers.Authorization = "Bearer $env:BOOK_RELAY_KEY" }
for ($attempt = 0; $attempt -lt 12; $attempt++) {
    try {
        $reply = Invoke-RestMethod -Uri $health -Headers $headers -TimeoutSec 2
        break
    } catch {
        if ($attempt -eq 11) { throw '后台健康检查失败。请确认端口和访问密钥设置。' }
        Start-Sleep -Milliseconds 250
    }
}
adb reverse "tcp:$Port" "tcp:$Port"
if ($LASTEXITCODE -ne 0) { throw '手机 USB 端口转发失败。请检查 ADB 连接。' }
$reply
