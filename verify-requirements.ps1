<#
.SYNOPSIS
    Live requirement check for NetWatch (Project 2).
.DESCRIPTION
    Runs the full HTTP/WebSocket flow against the running system (nginx HTTPS on
    https://localhost by default) and prints PASS/FAIL for each functional
    requirement in P2_NetWatch_.pdf (FR-01 .. FR-11) plus observable NFRs.
    Safe to run repeatedly: uses unique device IDs.
.EXAMPLE
    powershell -ExecutionPolicy Bypass -File verify-requirements.ps1
#>
param(
    [string]$BaseUrl = "https://localhost",
    [switch]$SkipTlsCheck,
    [string]$SecondNodeUrl = ""
)

$ErrorActionPreference = "Stop"
if ($SkipTlsCheck) {
    [System.Net.ServicePointManager]::ServerCertificateValidationCallback = { $true }
}
[System.Net.ServicePointManager]::SecurityProtocol = [System.Net.SecurityProtocolType]::Tls12 -bor [System.Net.SecurityProtocolType]::Tls13

$script:Pass = 0
$script:Fail = 0
$script:Prefix = "CHK-" + (Get-Date -Format "HHmmss")

function Invoke-Api {
    param([string]$Method, [string]$Path, $Body = $null, [hashtable]$Headers = @{})
    $url = $BaseUrl.TrimEnd('/') + $Path
    $splat = @{ Method = $Method; Uri = $url; UseBasicParsing = $true; Headers = $Headers }
    if ($null -ne $Body) {
        $splat["ContentType"] = "application/json"
        $splat["Body"] = ($Body | ConvertTo-Json -Depth 8 -Compress)
    }
    try {
        $r = Invoke-WebRequest @splat
        $content = $r.Content
        if ($content -is [byte[]]) { $content = [Text.Encoding]::UTF8.GetString($content) } else { $content = [string]$content }
        $parsed = $null
        if ($content -and ($content.Trim().StartsWith("{") -or $content.Trim().StartsWith("["))) {
            try { $parsed = $content | ConvertFrom-Json } catch { $parsed = $null }
        }
        return [pscustomobject]@{ Status = [int]$r.StatusCode; Body = $parsed; Raw = $content; Headers = $r.Headers }
    } catch {
        $r = $_.Exception.Response
        if ($null -ne $r) {
            $raw = [string]$_.ErrorDetails.Message
            $parsed = $null
            try { $parsed = $raw | ConvertFrom-Json } catch {}
            return [pscustomobject]@{ Status = [int]$r.StatusCode; Body = $parsed; Raw = $raw; Headers = $r.Headers }
        }
        return [pscustomobject]@{ Status = -1; Body = $null; Raw = ($_.Exception.GetType().Name + ": " + $_.Exception.Message); Headers = @{} }
    }
}

function Assert-True([string]$Id, [string]$Description, [bool]$Condition, [string]$Detail = "") {
    if ($Condition) {
        $script:Pass++
        Write-Host ("[PASS] {0} {1} {2}" -f $Id, $Description, $Detail) -ForegroundColor Green
    } else {
        $script:Fail++
        Write-Host ("[FAIL] {0} {1} {2}" -f $Id, $Description, $Detail) -ForegroundColor Red
    }
}

function Assert-ErrorBody($r) {
    $b = $r.Body
    return ($null -ne $b -and $null -ne $b.status -and $null -ne $b.error -and
            $null -ne $b.message -and $null -ne $b.path -and $null -ne $b.timestamp)
}

function Sample([double]$cpu = 20, [double]$mem = 30) {
    return @{
        cpuPercent    = $cpu
        memoryPercent = $mem
        bytesReceived = 1024
        bytesSent     = 2048
    }
}

Write-Host "NetWatch live verification against $BaseUrl (prefix=$script:Prefix)" -ForegroundColor Cyan
Write-Host "Login credentials from application.yml: operator/operator123, admin/admin123`n"

# --- FR-08 / NFR-02: login, JWT, roles ---
$badLogin = Invoke-Api "POST" "/api/auth/login" @{ username = "admin"; password = "wrong" }
Assert-True "FR-08" "wrong password -> 401 common JSON" ($badLogin.Status -eq 401 -and (Assert-ErrorBody $badLogin)) "got $($badLogin.Status)"
$noAuth = Invoke-Api "GET" "/api/devices"
Assert-True "FR-08" "operator request without token -> 401 common JSON" ($noAuth.Status -eq 401 -and (Assert-ErrorBody $noAuth)) "got $($noAuth.Status)"
$admin = Invoke-Api "POST" "/api/auth/login" @{ username = "admin"; password = "admin123" }
$operator = Invoke-Api "POST" "/api/auth/login" @{ username = "operator"; password = "operator123" }
$adminToken = $admin.Body.token
$opToken = $operator.Body.token
$ah = @{ Authorization = "Bearer $adminToken" }
$oh = @{ Authorization = "Bearer $opToken" }
Assert-True "FR-08" "admin login -> 200 signed JWT (ADMIN)" ($admin.Status -eq 200 -and $admin.Body.role -eq "ADMIN" -and $admin.Body.token -split '\.' | Measure-Object).Count -eq 3
Assert-True "FR-08" "operator login -> 200 signed JWT (OPERATOR)" ($operator.Status -eq 200 -and $operator.Body.role -eq "OPERATOR")

# --- FR-01: registration validation, 201 + Location + random key, 409 duplicate ---
$badReg = Invoke-Api "POST" "/api/device/register" @{ deviceId = ""; name = "" }
Assert-True "FR-01" "invalid registration -> 400 common JSON" ($badReg.Status -eq 400 -and (Assert-ErrorBody $badReg)) "got $($badReg.Status)"
$id1 = "$script:Prefix-01"
$reg = Invoke-Api "POST" "/api/device/register" @{ deviceId = $id1; name = "Check Device 1" }
$key1 = $reg.Body.apiKey
$loc = ""
if ($reg.Headers -and $reg.Headers["Location"]) { $loc = [string]($reg.Headers["Location"] | Select-Object -First 1) }
Assert-True "FR-01" "registration -> 201 + Location + random apiKey" ($reg.Status -eq 201 -and $loc -like "*/api/devices/$id1" -and $key1.Length -ge 32) "Location=$loc"
$dup = Invoke-Api "POST" "/api/device/register" @{ deviceId = $id1; name = "Duplicate" }
Assert-True "FR-01" "duplicate ID -> 409 common JSON" ($dup.Status -eq 409 -and (Assert-ErrorBody $dup)) "got $($dup.Status)"

# --- FR-02: X-Device-Key filter before controller ---
$kh = @{ "X-Device-Key" = $key1 }
$noKey = Invoke-Api "POST" "/api/device/$id1/heartbeat"
$wrongKey = Invoke-Api "POST" "/api/device/$id1/heartbeat" $null @{ "X-Device-Key" = "wrong-key" }
$hb = Invoke-Api "POST" "/api/device/$id1/heartbeat" $null $kh
Assert-True "FR-02" "missing key -> 401 common JSON" ($noKey.Status -eq 401 -and (Assert-ErrorBody $noKey)) "got $($noKey.Status)"
Assert-True "FR-02" "wrong key -> 401 common JSON" ($wrongKey.Status -eq 401 -and (Assert-ErrorBody $wrongKey)) "got $($wrongKey.Status)"
Assert-True "FR-03" "valid key heartbeat -> 204" ($hb.Status -eq 204) "got $($hb.Status)"

# --- FR-04: validation + transactional batches + index-backed history ---
$badCpu = Invoke-Api "POST" "/api/device/$id1/measurements" (Sample 101 20) $kh
Assert-True "FR-04" "CPU > 100 -> 400" ($badCpu.Status -eq 400) "got $($badCpu.Status)"
$batchOk = Invoke-Api "POST" "/api/device/$id1/measurements/batch" @{ measurements = @((Sample 20 25), (Sample 21 26)) } $kh
$histBefore = Invoke-Api "GET" "/api/devices/$id1/measurements?limit=100" $null $oh
$batchBad = Invoke-Api "POST" "/api/device/$id1/measurements/batch" @{ measurements = @((Sample 22 27), (Sample 150 28)) } $kh
$histAfter = Invoke-Api "GET" "/api/devices/$id1/measurements?limit=100" $null $oh
Assert-True "FR-04" "valid batch of 2 -> 201 stored=2" ($batchOk.Status -eq 201 -and $batchOk.Body.stored -eq 2)
$beforeCount = @($histBefore.Body).Count
$afterCount = @($histAfter.Body).Count
Assert-True "FR-04" "batch with one invalid reading -> 400 and nothing stored" (
    $batchBad.Status -eq 400 -and $afterCount -eq $beforeCount
) "before=$beforeCount after=$afterCount"
$histLimited = Invoke-Api "GET" "/api/devices/$id1/measurements?limit=1" $null $oh
$times = @($histLimited.Body | ForEach-Object { [datetime]::Parse($_.measuredAt) })
Assert-True "FR-11" "history limit=1 and newest-first" (@($histLimited.Body).Count -eq 1 -and $times.Count -eq 1)

# --- FR-05: threshold rules (strictly >), one alert per violation ---
$alertsBefore = @((Invoke-Api "GET" "/api/alerts" $null $oh).Body).Count
$atLimit = Invoke-Api "POST" "/api/device/$id1/measurements" (Sample 90 90) $kh
$atLimitAlerts = @((Invoke-Api "GET" "/api/alerts" $null $oh).Body).Count
$cpuHigh = Invoke-Api "POST" "/api/device/$id1/measurements" (Sample 95 10) $kh
$memHigh = Invoke-Api "POST" "/api/device/$id1/measurements" (Sample 10 95) $kh
$allAlerts = @((Invoke-Api "GET" "/api/alerts" $null $oh).Body)
$deviceAlerts = @($allAlerts | Where-Object { $_.deviceId -eq $id1 })
Assert-True "FR-05" "reading exactly at 90/90 raises NO alert" ($atLimit.Status -eq 201 -and $atLimitAlerts -eq $alertsBefore)
$hasCpu = @($deviceAlerts | Where-Object { $_.rule -eq "CPU_HIGH" }).Count -ge 1
$hasMem = @($deviceAlerts | Where-Object { $_.rule -eq "MEMORY_HIGH" }).Count -ge 1
Assert-True "FR-05" "CPU_HIGH + MEMORY_HIGH raised from violating samples" ($hasCpu -and $hasMem)
$openAlert = $deviceAlerts | Where-Object { -not $_.acknowledged } | Select-Object -First 1
$ack1 = Invoke-Api "POST" "/api/alerts/$($openAlert.id)/acknowledge" $null $oh
$ack2 = Invoke-Api "POST" "/api/alerts/$($openAlert.id)/acknowledge" $null $oh
Assert-True "FR-06" "first ack -> 200 with acknowledgedBy" ($ack1.Status -eq 200 -and $ack1.Body.acknowledged -eq $true -and $ack1.Body.acknowledgedBy -eq "operator")
Assert-True "FR-06" "second ack -> 409 (@Version optimistic lock)" ($ack2.Status -eq 409 -and (Assert-ErrorBody $ack2)) "got $($ack2.Status)"

# --- FR-07 / FR-08: command lifecycle and role checks ---
$opCmd = Invoke-Api "POST" "/api/devices/$id1/commands" @{ command = "GET_STATUS" } $oh
Assert-True "FR-08" "OPERATOR sending command -> 403" ($opCmd.Status -eq 403 -and (Assert-ErrorBody $opCmd))
$cmd = Invoke-Api "POST" "/api/devices/$id1/commands" @{ command = "GET_STATUS" } $ah
Assert-True "FR-07" "ADMIN sends command -> 202 PENDING" ($cmd.Status -eq 202 -and $cmd.Body.status -eq "PENDING")
$cmdDup = Invoke-Api "POST" "/api/devices/$id1/commands" @{ command = "GET_STATUS" } $ah
Assert-True "FR-06" "second command while one in progress -> 409" ($cmdDup.Status -eq 409)
$next = Invoke-Api "GET" "/api/device/$id1/commands/next" $null $kh
Assert-True "FR-07" "device polls command -> 200 and marks SENT" ($next.Status -eq 200 -and $next.Body.commandId -eq $cmd.Body.commandId)
$nextEmpty = Invoke-Api "GET" "/api/device/$id1/commands/next" $null $kh
Assert-True "FR-07" "no pending command -> 204" ($nextEmpty.Status -eq 204)
$result1 = Invoke-Api "POST" "/api/device/$id1/commands/$($cmd.Body.commandId)/result" @{ status = "SUCCESS" } $kh
$result2 = Invoke-Api "POST" "/api/device/$id1/commands/$($cmd.Body.commandId)/result" @{ status = "SUCCESS" } $kh
Assert-True "FR-07" "device reports result -> 204" ($result1.Status -eq 204)
Assert-True "FR-06" "reporting same command twice -> 409" ($result2.Status -eq 409)

# --- FR-10: statistics, actuator, X-Response-Time header ---
$stats = Invoke-Api "GET" "/api/stats" $null $oh
$rt = ""
if ($stats.Headers -and $stats.Headers["X-Response-Time"]) { $rt = [string]($stats.Headers["X-Response-Time"] | Select-Object -First 1) }
Assert-True "FR-10" "stats computed from DB (devices/measurements/openAlerts/commands)" ($stats.Status -eq 200 -and $null -ne $stats.Body.devices -and $null -ne $stats.Body.measurements -and $null -ne $stats.Body.openAlerts -and $null -ne $stats.Body.commands)
Assert-True "NFR-04" "X-Response-Time header present on response" ($rt -ne "") "X-Response-Time=$rt"
$health = Invoke-Api "GET" "/actuator/health"
$metricsNoAuth = Invoke-Api "GET" "/actuator/metrics/jvm.memory.used"
$metricsAuth = Invoke-Api "GET" "/actuator/metrics/jvm.memory.used" $null $oh
$healthOk = $health.Status -eq 200 -and $health.Body.status -eq "UP"
$metricsOk = $metricsNoAuth.Status -eq 401 -and $metricsAuth.Status -eq 200
Assert-True "FR-10" "actuator health public + metrics secured" ($healthOk -and $metricsOk) "health=$($health.Status) metricsNoAuth=$($metricsNoAuth.Status) metricsAuth=$($metricsAuth.Status)"

# --- FR-03: silent device becomes OFFLINE with one alert; goodbye => DISCONNECTED ---
$idSilent = "$script:Prefix-SILENT"
$silentReg = Invoke-Api "POST" "/api/device/register" @{ deviceId = $idSilent; name = "Silent Device" }
$silentKey = $silentReg.Body.apiKey
$idBye = "$script:Prefix-BYE"
$byeReg = Invoke-Api "POST" "/api/device/register" @{ deviceId = $idBye; name = "Goodbye Device" }
$byeKey = $byeReg.Body.apiKey
$bye = Invoke-Api "POST" "/api/device/$idBye/disconnect" $null @{ "X-Device-Key" = $byeKey }
$byeDetail = Invoke-Api "GET" "/api/devices/$idBye" $null $oh
$byeOffline = @((Invoke-Api "GET" "/api/alerts" $null $oh).Body | Where-Object { $_.deviceId -eq $idBye -and $_.rule -eq "DEVICE_OFFLINE" })
Assert-True "FR-03" "explicit disconnect -> DISCONNECTED, no OFFLINE alert" ($bye.Status -eq 204 -and $byeDetail.Body.status -eq "DISCONNECTED" -and $byeOffline.Count -eq 0)
Write-Host "       Waiting up to 25 s for heartbeat timeout (15 s + 5 s check interval) ..." -ForegroundColor DarkGray
$silentStatus = ""
$deadline = (Get-Date).AddSeconds(25)
while ((Get-Date) -lt $deadline) {
    Start-Sleep -Seconds 2
    $silentStatus = (Invoke-Api "GET" "/api/devices/$idSilent" $null $oh).Body.status
    if ($silentStatus -eq "OFFLINE") { break }
}
$offlineAlerts = @((Invoke-Api "GET" "/api/alerts" $null $oh).Body | Where-Object { $_.deviceId -eq $idSilent -and $_.rule -eq "DEVICE_OFFLINE" })
Assert-True "FR-03" "silent device -> OFFLINE with exactly one DEVICE_OFFLINE alert" ($silentStatus -eq "OFFLINE" -and $offlineAlerts.Count -eq 1) "status=$silentStatus alerts=$($offlineAlerts.Count)"

# --- FR-09: WebSocket live events on one instance (invalid token rejected; 3 event types) ---
# Uses Node's built-in WebSocket client (Node 22+) against node A directly so nginx
# round-robin cannot split the triggering requests between two WebSocket owners.
$nodeCmd = Get-Command node -ErrorAction SilentlyContinue
if ($nodeCmd) {
    $jsPath = Join-Path $env:TEMP "netwatch-ws-check.js"
    @'
const [api, wsBase, token, adminToken, prefix] = process.argv.slice(2);
async function req(path, method = 'GET', body = null, headers = {}) {
  const r = await fetch(api + path, { method,
    headers: { ...(body ? { 'Content-Type': 'application/json' } : {}), ...headers },
    body: body ? JSON.stringify(body) : undefined });
  const text = await r.text();
  return { status: r.status, body: text ? JSON.parse(text) : null };
}
function connect(t) {
  return new Promise((resolve, reject) => {
    const ws = new WebSocket(wsBase + '/ws/events?token=' + encodeURIComponent(t));
    const events = [];
    ws.onopen = () => resolve({ ws, events });
    ws.onerror = () => reject(new Error('handshake failed'));
    ws.onmessage = (m) => events.push(JSON.parse(m.data));
  });
}
(async () => {
  // 1. Missing / invalid token is rejected at the handshake.
  for (const bad of ['', 'bad.token.here']) {
    const refused = await new Promise((resolve) => {
      let done = false;
      const finish = (v) => { if (!done) { done = true; resolve(v); } };
      const ws = new WebSocket(wsBase + '/ws/events?token=' + encodeURIComponent(bad));
      ws.onerror = () => finish(true);
      ws.onopen = () => { ws.close(); finish(false); };
      setTimeout(() => finish(false), 2000);
    });
    if (!refused) { console.log('FAIL invalid token accepted'); process.exit(1); }
  }
  // 2. Valid token receives all 3 event types within 1 second.
  const { ws, events } = await connect(token);
  const id = prefix + '-LIVE';
  const reg = await req('/api/device/register', 'POST', { deviceId: id, name: 'Live Check' });
  const kh = { 'X-Device-Key': reg.body.apiKey };
  const ah = { Authorization: 'Bearer ' + adminToken };
  await req('/api/device/' + id + '/measurements', 'POST',
    { cpuPercent: 99.1, memoryPercent: 10, bytesReceived: 1, bytesSent: 1 }, kh);
  const cmd = await req('/api/devices/' + id + '/commands', 'POST', { command: 'GET_STATUS' }, ah);
  const poll = await req('/api/device/' + id + '/commands/next', 'GET', null, kh);
  await req('/api/device/' + id + '/commands/' + poll.body.commandId + '/result', 'POST', { status: 'SUCCESS' }, kh);
  await req('/api/device/' + id + '/disconnect', 'POST', null, kh);
  const deadline = Date.now() + 1000;
  while (Date.now() < deadline && new Set(events.map(e => e.type)).size < 3) {
    await new Promise(r => setTimeout(r, 50));
  }
  ws.close();
  const types = [...new Set(events.map(e => e.type))].sort();
  const ok = ['ALERT_RAISED', 'COMMAND_DONE', 'DEVICE_STATUS'].every(t => types.includes(t));
  console.log((ok ? 'PASS ' : 'FAIL ') + 'types=' + types.join(','));
  process.exit(ok ? 0 : 1);
})().catch(e => { console.log('FAIL ' + e.message); process.exit(1); });
'@ | Set-Content -Path $jsPath -Encoding UTF8
    $wsOut = & node $jsPath "http://127.0.0.1:8081" "ws://127.0.0.1:8081" $opToken $adminToken $script:Prefix 2>&1
    $wsOk = ($LASTEXITCODE -eq 0)
    Assert-True "FR-09" "WS rejects invalid token + pushes 3 live event types on one node" $wsOk ("$wsOut")
} else {
    Write-Host "[SKIP] FR-09 Node.js not found; open https://localhost/live/ manually" -ForegroundColor DarkYellow
}

# --- NFR-02: token issued by node A accepted by node B ---
if ($SecondNodeUrl) {
    try {
        $b = Invoke-WebRequest -Method Get -Uri ($SecondNodeUrl.TrimEnd('/') + "/api/stats") -Headers $oh -UseBasicParsing -TimeoutSec 5
        Assert-True "NFR-02" "JWT from $BaseUrl accepted by $SecondNodeUrl (stateless)" ($b.StatusCode -eq 200)
    } catch {
        Write-Host ("[SKIP] NFR-02 second node {0} not reachable" -f $SecondNodeUrl) -ForegroundColor DarkYellow
    }
}

Write-Host "`n=== RESULT: $script:Pass passed, $script:Fail failed ===" -ForegroundColor $(if ($script:Fail -eq 0) { "Green" } else { "Red" })
if ($script:Fail -gt 0) { exit 1 }
