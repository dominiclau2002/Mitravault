param(
    # Docker-internal target URL scanned by ZAP container.
    [string]$ZapTargetUrl = "http://client-service:8080",
    # Host URL used for app health check.
    [string]$AppUrl = "http://localhost:8082",
    # Root compose network name so ZAP can resolve service names.
    [string]$DockerNetwork = "cs301scroogeglobalbank_default",
    # Spider/ajax scan budget in minutes.
    [int]$MaxMinutes = 3
)

$ErrorActionPreference = "Stop"

# Reports are persisted under security/zap/reports.
# Each run gets its own folder: zap-<scan-type>-<timestamp> (for example: zap-baseline-20260405-054535).
$reportsRootDir = Join-Path $PSScriptRoot "..\\zap\\reports"
New-Item -ItemType Directory -Force -Path $reportsRootDir | Out-Null

# Per-run output folder for this baseline scan execution.
$timestamp = Get-Date -Format "yyyyMMdd-HHmmss"
$scanType = "baseline"
$reportDir = Join-Path $reportsRootDir "zap-$scanType-$timestamp"
New-Item -ItemType Directory -Force -Path $reportDir | Out-Null
# Report filenames inside the run folder stay stable (no timestamp in filename).
$reportHtml = "zap-baseline.html"
$reportJson = "zap-baseline.json"
 
# Fail fast if app is not reachable before running ZAP.
Write-Host "Checking app health at $AppUrl/actuator/health ..."
Invoke-RestMethod "$AppUrl/actuator/health" | Out-Null

Write-Host "Running OWASP ZAP baseline scan against $ZapTargetUrl ..."
# Baseline mode performs passive checks and lightweight crawling/spidering.
docker run --rm `
  --network $DockerNetwork `
  -v "${reportDir}:/zap/wrk:rw" `
  ghcr.io/zaproxy/zaproxy:stable `
  zap-baseline.py `
  -t "$ZapTargetUrl" `
  -r "$reportHtml" `
  -J "$reportJson" `
  -m $MaxMinutes `
  -I

Write-Host ""
Write-Host "Baseline scan complete."
Write-Host "HTML report: $reportDir\$reportHtml"
Write-Host "JSON report: $reportDir\$reportJson"
