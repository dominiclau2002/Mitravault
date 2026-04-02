# Scrooge Fraud Detection - Automated Test Script
# Run: .\test-fraud.ps1

$BASE   = "http://localhost:8080"
$DATE   = "2026-03-19"
$PASSED = 0
$FAILED = 0

function Post-Transaction($clientId, [double]$amount, $country, $status) {
    $body = "{`"clientId`":`"$clientId`",`"type`":`"D`",`"amount`":$amount,`"date`":`"$DATE`",`"status`":`"$status`",`"country`":`"$country`"}"
    $res  = Invoke-RestMethod -Uri "$BASE/api/v1/transactions" -Method POST -ContentType "application/json" -Body $body
    return $res.id
}

function Flag-Transaction($txId, [int]$riskScore, $signals) {
    $body = "{`"riskScore`":$riskScore,`"signals`":`"$signals`"}"
    Invoke-RestMethod -Uri "$BASE/api/v1/fraud/$txId/flag" -Method POST -ContentType "application/json" -Body $body | Out-Null
}

function Get-Pending() {
    return Invoke-RestMethod -Uri "$BASE/api/v1/fraud/pending" -Method GET
}

function Resolve-Transaction($txId, $action) {
    $body = "{`"action`":`"$action`",`"note`":`"automated test`"}"
    return Invoke-RestMethod -Uri "$BASE/api/v1/fraud/$txId/resolve" -Method POST -ContentType "application/json" -Body $body
}

function Find-ById($list, $id) {
    return $list | Where-Object { $_.id -eq $id } | Select-Object -First 1
}

function Pass($label) {
    Write-Host "  [PASS] $label" -ForegroundColor Green
    $script:PASSED++
}

function Fail($label, $reason) {
    Write-Host "  [FAIL] $label -- $reason" -ForegroundColor Red
    $script:FAILED++
}

function Check-Contains($label, $actual, $expected) {
    if ($actual -and $actual.Contains($expected)) { Pass $label }
    else { Fail $label "expected '$expected' in '$actual'" }
}

function Check-Equals($label, $actual, $expected) {
    if ($actual -eq $expected) { Pass $label }
    else { Fail $label "expected '$expected' but got '$actual'" }
}

function Check-NotNull($label, $value) {
    if ($null -ne $value) { Pass $label } else { Fail $label "was null" }
}

# ── Test 1: Z-score ───────────────────────────────────────────

Write-Host ""
Write-Host "-- Test 1: Z-score signal --" -ForegroundColor Cyan
$c1 = "test-zscore-" + [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
Write-Host "  Seeding 10 baseline transactions..."
1..10 | ForEach-Object { Post-Transaction $c1 100.00 "SG" "COMPLETED" | Out-Null }
Write-Host "  Posting anomalous transaction..."
$tx1 = Post-Transaction $c1 999999.00 "SG" "COMPLETED"
Write-Host "  Flagging as PENDING_REVIEW..."
Flag-Transaction $tx1 66 "Z_SCORE"

$match1 = Find-ById (Get-Pending) $tx1
Check-NotNull "Z-score tx in pending queue" $match1
if ($match1) {
    Check-Contains "Z-score signal present"  $match1.triggeredSignals "Z_SCORE"
    Check-Equals   "Risk level is MEDIUM"    $match1.riskLevel "MEDIUM"
    Resolve-Transaction $tx1 "APPROVE" | Out-Null
}

# ── Test 2: Velocity ──────────────────────────────────────────

Write-Host ""
Write-Host "-- Test 2: Velocity signal --" -ForegroundColor Cyan
$c2 = "test-velocity-" + [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
Write-Host "  Posting 7 rapid transactions..."
$tx2 = $null
1..7 | ForEach-Object {
    $tx2 = Post-Transaction $c2 50.00 "SG" "COMPLETED"
    Start-Sleep -Milliseconds 50
}
Write-Host "  Flagging last transaction..."
Flag-Transaction $tx2 33 "VELOCITY"

$match2 = Find-ById (Get-Pending) $tx2
Check-NotNull "Velocity tx in pending queue" $match2
if ($match2) {
    Check-Contains "Velocity signal present" $match2.triggeredSignals "VELOCITY"
    Check-Equals   "Risk level is LOW"       $match2.riskLevel "LOW"
    Resolve-Transaction $tx2 "BLOCK" | Out-Null
}

# ── Test 3: Geo-shift ─────────────────────────────────────────

Write-Host ""
Write-Host "-- Test 3: Geo-shift signal --" -ForegroundColor Cyan
$c3 = "test-geo-" + [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
Write-Host "  Seeding 5 baseline transactions in SG..."
1..5 | ForEach-Object { Post-Transaction $c3 200.00 "SG" "COMPLETED" | Out-Null }
Write-Host "  Posting transaction from US..."
$tx3 = Post-Transaction $c3 200.00 "US" "COMPLETED"
Flag-Transaction $tx3 33 "GEO_SHIFT"

$match3 = Find-ById (Get-Pending) $tx3
Check-NotNull "Geo-shift tx in pending queue" $match3
if ($match3) {
    Check-Contains "Geo-shift signal present" $match3.triggeredSignals "GEO_SHIFT"
    Check-Equals   "Country preserved as US"  $match3.country "US"
    Resolve-Transaction $tx3 "SMS_NOTIFY" | Out-Null
}

# ── Test 4: Resolve actions ───────────────────────────────────

Write-Host ""
Write-Host "-- Test 4: Resolve actions --" -ForegroundColor Cyan
$c4 = "test-resolve-" + [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()

$r1 = Post-Transaction $c4 300.00 "SG" "COMPLETED"
Flag-Transaction $r1 33 "Z_SCORE"
Check-Equals "APPROVE sets status to APPROVED" (Resolve-Transaction $r1 "APPROVE").status "APPROVED"

$r2 = Post-Transaction $c4 300.00 "SG" "COMPLETED"
Flag-Transaction $r2 66 "VELOCITY"
Check-Equals "BLOCK sets status to REJECTED" (Resolve-Transaction $r2 "BLOCK").status "REJECTED"

$r3 = Post-Transaction $c4 300.00 "SG" "COMPLETED"
Flag-Transaction $r3 33 "GEO_SHIFT"
Check-Equals "SMS_NOTIFY sets status to PENDING" (Resolve-Transaction $r3 "SMS_NOTIFY").status "PENDING"

# ── Test 5: Double-resolve error handling ─────────────────────

Write-Host ""
Write-Host "-- Test 5: Double-resolve error handling --" -ForegroundColor Cyan
$r4 = Post-Transaction $c4 300.00 "SG" "COMPLETED"
Flag-Transaction $r4 33 "Z_SCORE"
Resolve-Transaction $r4 "APPROVE" | Out-Null
try {
    Resolve-Transaction $r4 "BLOCK" | Out-Null
    Fail "Double-resolve should be rejected" "no error thrown"
} catch {
    Pass "Double-resolve correctly returns error"
}

# ── Summary ───────────────────────────────────────────────────

Write-Host ""
Write-Host "================================================="
$color = if ($FAILED -eq 0) { "Green" } else { "Red" }
Write-Host "  Results: $PASSED passed, $FAILED failed" -ForegroundColor $color
Write-Host "================================================="
if ($FAILED -gt 0) { exit 1 }