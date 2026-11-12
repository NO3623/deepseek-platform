param(
    [string]$BaseUrl = "http://localhost:8088",
    [string]$AdminToken = $env:PLATFORM_ADMIN_TOKEN
)

$ErrorActionPreference = "Stop"
if (-not $AdminToken) {
    throw "请通过 -AdminToken 或环境变量 PLATFORM_ADMIN_TOKEN 提供管理令牌"
}
$adminHeaders = @{ "X-Admin-Token" = $AdminToken }
$results = New-Object System.Collections.Generic.List[string]

function J($obj) { return ($obj | ConvertTo-Json -Depth 12 -Compress) }
function Pass($msg) { $script:results.Add("PASS  $msg"); Write-Host "PASS  $msg" -ForegroundColor Green }
function Fail($msg) { $script:results.Add("FAIL  $msg"); Write-Host "FAIL  $msg" -ForegroundColor Red }
function Info($msg) { Write-Host "INFO  $msg" -ForegroundColor Cyan }

function Send-WsText($ws, $text, $ct) {
    $bytes = [System.Text.Encoding]::UTF8.GetBytes($text)
    $seg = [System.ArraySegment[byte]]::new($bytes)
    $ws.SendAsync($seg, [System.Net.WebSockets.WebSocketMessageType]::Text, $true, $ct).Wait()
}

function Receive-WsText($ws, $ct) {
    $buf = New-Object byte[] 131072
    $sb = New-Object System.Text.StringBuilder
    do {
        $seg = [System.ArraySegment[byte]]::new($buf)
        $r = $ws.ReceiveAsync($seg, $ct).Result
        if ($r.MessageType -eq [System.Net.WebSockets.WebSocketMessageType]::Close) { return $null }
        [void]$sb.Append([System.Text.Encoding]::UTF8.GetString($buf, 0, $r.Count))
    } while (-not $r.EndOfMessage)
    return $sb.ToString()
}

function Invoke-Entry($entryPath) {
    $session = New-Object Microsoft.PowerShell.Commands.WebRequestSession
    Invoke-WebRequest -Uri "$BaseUrl$entryPath" -WebSession $session -UseBasicParsing | Out-Null
    return $session
}

function Get-HttpStatus($scriptBlock) {
    try {
        & $scriptBlock | Out-Null
        return 200
    } catch {
        if ($_.Exception.Response) { return [int]$_.Exception.Response.StatusCode }
        return -1
    }
}

$suffix = Get-Date -Format "HHmmss"

try {
    Info "health check"
    $health = Invoke-RestMethod -Uri "$BaseUrl/api/health"
    if ($health.status -eq "ok" -or $health -eq "ok") { Pass "backend health" } else { Fail "unexpected health: $(J $health)" }

    Info "create user A via admin API"
    $userA = Invoke-RestMethod -Method Post -Uri "$BaseUrl/api/admin/users" -Headers $adminHeaders `
        -ContentType "application/json" -Body (J @{ displayName = "E2E A $suffix"; maxConcurrent = 2 })
    $uidA = $userA.user.id
    $tokenA = $userA.entryPath -replace '^/u/', ''
    Pass "user A created uid=$uidA"

    Info "create user B and an unstarted session to populate another tenant directory"
    $userB = Invoke-RestMethod -Method Post -Uri "$BaseUrl/api/admin/users" -Headers $adminHeaders `
        -ContentType "application/json" -Body (J @{ displayName = "E2E B $suffix"; maxConcurrent = 2 })
    $uidB = $userB.user.id
    $webB = Invoke-Entry $userB.entryPath
    $sessionB = Invoke-RestMethod -Method Post -Uri "$BaseUrl/api/sessions" -WebSession $webB `
        -ContentType "application/json" -Body (J @{ title = "other-tenant-$suffix" })
    Pass "user B session created uid=$uidB sid=$($sessionB.id)"

    Info "enter as user A and create session"
    $webA = Invoke-Entry $userA.entryPath
    $me = Invoke-RestMethod -Uri "$BaseUrl/api/me" -WebSession $webA
    if ($me.user.id -eq $uidA) { Pass "entry cookie maps to user A" } else { Fail "entry cookie maps to $($me.user.id)" }
    $sessionA = Invoke-RestMethod -Method Post -Uri "$BaseUrl/api/sessions" -WebSession $webA `
        -ContentType "application/json" -Body (J @{ title = "compose-e2e-$suffix" })
    $sidA = $sessionA.id
    Pass "session A created sid=$sidA"

    Info "connect WebSocket and subscribe"
    $wsUrl = ($BaseUrl -replace '^http:', 'ws:') + "/ws/agent"
    $ws = New-Object System.Net.WebSockets.ClientWebSocket
    $ws.Options.SetRequestHeader("Cookie", "dsh_token=$tokenA")
    $wsCt = New-Object System.Threading.CancellationTokenSource
    $wsCt.CancelAfter(180000)
    $ws.ConnectAsync([Uri]$wsUrl, $wsCt.Token).Wait()
    Send-WsText $ws (J @{ type = "subscribe"; sessionId = $sidA }) $wsCt.Token
    $subscribed = $false
    for ($i = 0; $i -lt 10 -and -not $subscribed; $i++) {
        $raw = Receive-WsText $ws $wsCt.Token
        if (-not $raw) { break }
        $frame = $raw | ConvertFrom-Json
        if ($frame.type -eq "subscribed") { $subscribed = $true }
        if ($frame.type -eq "error") { Fail "websocket error: $raw"; break }
    }
    if ($subscribed) { Pass "websocket subscribed" } else { Fail "websocket subscribe failed" }

    Info "send prompt"
    $prompt = Invoke-RestMethod -Method Post -Uri "$BaseUrl/api/sessions/$sidA/messages" -WebSession $webA `
        -ContentType "application/json" -Body (J @{ text = "List the workspace files." })
    if ($prompt.ok) { Pass "prompt accepted" } else { Fail "prompt result: $(J $prompt)" }

    Info "collect live events (auto-approving tool requests)"
    $types = New-Object System.Collections.Generic.List[string]
    $approvals = 0
    $turnEnded = $false
    $deadline = (Get-Date).AddSeconds(150)
    while (-not $turnEnded -and (Get-Date) -lt $deadline) {
        $raw = Receive-WsText $ws $wsCt.Token
        if (-not $raw) { break }
        $frame = $raw | ConvertFrom-Json
        switch ($frame.type) {
            "event" {
                $t = [string]$frame.event.type
                $types.Add($t)
                Write-Host "event $t seq=$($frame.event.seq)"
                if ($t -eq "turn/end") { $turnEnded = $true }
            }
            "approval" {
                $approvals++
                $requestId = [string]$frame.requestId
                $decision = J @{ outcome = "allowed-once" }
                Invoke-RestMethod -Method Post -Uri "$BaseUrl/api/sessions/$sidA/approvals/$requestId" `
                    -WebSession $webA -ContentType "application/json" -Body $decision | Out-Null
                Pass "approval $requestId allowed-once"
            }
            "status" {
                Write-Host "status $($frame.status)"
            }
            "error" {
                Fail "websocket frame error: $raw"
            }
        }
    }
    if ($turnEnded) { Pass "turn/end received over WebSocket" } else { Fail "no turn/end within timeout" }
    if ($types -contains "tool/call") { Pass "tool/call event received" } else { Fail "no tool/call event" }
    if ($types -contains "tool/result") { Pass "tool/result event received" } else { Fail "no tool/result event" }

    Info "verify stored events for replay"
    $stored = Invoke-RestMethod -Uri "$BaseUrl/api/sessions/$sidA/events?afterSeq=0" -WebSession $webA
    $storedTypes = @($stored | ForEach-Object { [string]$_.type })
    if ($stored.Count -gt 0) { Pass "stored events count=$($stored.Count)" } else { Fail "no stored events" }
    if ($storedTypes -contains "turn/end") { Pass "stored turn/end present" } else { Fail "stored turn/end missing" }

    Info "inspect session container mount isolation"
    $inspect = docker inspect "dsh-$sidA" | ConvertFrom-Json
    $mount = $inspect[0].Mounts | Select-Object -First 1
    Write-Host ("mount type={0} name={1} destination={2} rw={3}" -f $mount.Type, $mount.Name, $mount.Destination, $mount.RW)
    if ($mount.Destination -eq "/data/users/$uidA/sessions/$sidA") { Pass "container mount points at its own session dir" } else { Fail "unexpected mount destination $($mount.Destination)" }
    if ($mount.Type -eq "volume") { Pass "session directory is mounted from named volume subpath" } else { Fail "unexpected mount type $($mount.Type)" }

    Info "probe the live container filesystem"
    $lsUsers = docker exec "dsh-$sidA" sh -c "ls /data/users"
    Write-Host "container /data/users => $lsUsers"
    if (($lsUsers -join ",").Trim() -eq $uidA) { Pass "container sees only its own user directory" } else { Fail "container /data/users leaked: $lsUsers" }
    $otherVisible = docker exec "dsh-$sidA" sh -c "test -e /data/users/$uidB && echo LEAK || echo ISOLATED"
    if (($otherVisible -join "").Trim() -eq "ISOLATED") { Pass "other tenant directory is not visible" } else { Fail "other tenant directory visible" }
    $otherSession = docker exec "dsh-$sidA" sh -c "test -e /data/users/$uidA/sessions/$($sessionB.id) && echo LEAK || echo ISOLATED"
    if (($otherSession -join "").Trim() -eq "ISOLATED") { Pass "other session directory is not visible" } else { Fail "other session directory visible" }

    Info "cross-user access must return 404"
    $status = Get-HttpStatus { Invoke-RestMethod -Uri "$BaseUrl/api/sessions/$sidA" -WebSession $webB }
    if ($status -eq 404) { Pass "user B cannot read user A session (404)" } else { Fail "cross-user status $status" }

    Info "stop session and verify the container is removed"
    Invoke-RestMethod -Method Post -Uri "$BaseUrl/api/sessions/$sidA/stop" -WebSession $webA -ContentType "application/json" -Body "{}" | Out-Null
    Start-Sleep -Seconds 3
    $left = @(docker ps -a --filter "name=dsh-$sidA" --format "{{.Names}}")
    if ($left.Count -eq 0) { Pass "session container removed after stop" } else { Fail "container still present: $left" }

    Info "revoke user A token and verify 401"
    $tokens = Invoke-RestMethod -Uri "$BaseUrl/api/admin/users/$uidA/tokens" -Headers $adminHeaders
    $active = @($tokens | Where-Object { -not $_.revoked }) | Select-Object -First 1
    if ($active) {
        Invoke-RestMethod -Method Post -Uri "$BaseUrl/api/admin/tokens/$($active.id)/revoke" -Headers $adminHeaders `
            -ContentType "application/json" -Body "{}" | Out-Null
        $status = Get-HttpStatus { Invoke-RestMethod -Uri "$BaseUrl/api/me" -WebSession $webA }
        if ($status -eq 401) { Pass "revoked token rejected with 401" } else { Fail "revoked token status $status" }
    } else {
        Fail "no active token to revoke"
    }

    try { $ws.Dispose() } catch {}
} catch {
    Fail "unhandled: $($_.Exception.Message)"
    Write-Host $_.ScriptStackTrace
}

Write-Host ""
Write-Host "===== SUMMARY ====="
$results | ForEach-Object { Write-Host $_ }
$failed = @($results | Where-Object { $_ -like "FAIL*" }).Count
Write-Host "FAILED=$failed TOTAL=$($results.Count)"
if ($failed -gt 0) { exit 1 }
