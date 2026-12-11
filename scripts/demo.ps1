# Order system demo: one order that is CONFIRMED and one that is CANCELLED.
#
# Usage (PowerShell, from the repo folder):
#   .\scripts\demo.ps1                                   # gateway at http://localhost:8080
#   .\scripts\demo.ps1 -BaseUrl http://localhost:18080   # other port
#   .\scripts\demo.ps1 -BaseUrl https://xyz.trycloudflare.com -DemoUser demo   # asks for the password
#   .\scripts\demo.ps1 -ComposeProject microservices-day16   # Compose project for the log lines
param(
    [string]$BaseUrl = "http://localhost:8080",
    [long]$ProductId = 9001,
    [string]$DemoUser = "",
    [string]$ComposeProject = ""
)
$ErrorActionPreference = "Stop"

$headers = @{}
if ($DemoUser) {
    $secure = Read-Host "Password for $DemoUser" -AsSecureString
    $plain = [System.Net.NetworkCredential]::new("", $secure).Password
    $token = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes("${DemoUser}:$plain"))
    $headers["Authorization"] = "Basic $token"
}

function Send-Post([string]$Path, [hashtable]$Body) {
    Invoke-RestMethod -Method Post -Uri "$BaseUrl$Path" -Headers $headers `
        -ContentType "application/json" -Body ($Body | ConvertTo-Json -Compress)
}

Write-Host "== Gateway: $BaseUrl"
Write-Host "== 1. Add 5 units of stock to product $ProductId"
Send-Post "/api/inventory" @{ productId = $ProductId; quantity = 5 } | Format-List

Write-Host "== 2. Place a normal order (1 unit) and a too-large order (9999 units)"
$normal = (Send-Post "/api/orders" @{ userId = 1; productId = $ProductId; quantity = 1 }).id
$large = (Send-Post "/api/orders" @{ userId = 1; productId = $ProductId; quantity = 9999 }).id
Write-Host "   order $normal (1 unit), order $large (9999 units): both start as PENDING"

Write-Host "== 3. Wait for Kafka to process both orders"
foreach ($order in @($normal, $large)) {
    $status = "PENDING"
    for ($i = 0; $i -lt 30 -and $status -eq "PENDING"; $i++) {
        $status = (Invoke-RestMethod -Uri "$BaseUrl/api/orders/$order").status
        if ($status -eq "PENDING") { Start-Sleep -Seconds 1 }
    }
    Write-Host "   order $order -> $status"
}

Write-Host "== 4. Stock now"
Invoke-RestMethod -Uri "$BaseUrl/api/inventory/$ProductId" | Format-List

if (Get-Command docker -ErrorAction SilentlyContinue) {
    Write-Host "== 5. Notification log lines"
    $composeArgs = @("compose")
    if ($ComposeProject) { $composeArgs += @("-p", $ComposeProject) }
    $composeArgs += @("logs", "--no-log-prefix", "notification-service")
    $lines = & docker @composeArgs 2>$null |
        Select-String -Pattern "orderId=($normal|$large) " |
        ForEach-Object { ($_.Line -replace '^.*NotificationService\s+:\s*', '') }
    if ($lines) { $lines | ForEach-Object { Write-Host "   $_" } }
    else { Write-Host "   (no log lines found; run from the repo folder or use -ComposeProject)" }
}
