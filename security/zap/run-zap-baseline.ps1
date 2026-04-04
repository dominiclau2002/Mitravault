param(
    [string]$ZapTargetUrl = "http://host.docker.internal:8080",
    [string]$AppUrl = "http://localhost:8080"
)

$ErrorActionPreference = "Stop"

$reportDir = Join-Path $PSScriptRoot "reports"
New-Item -ItemType Directory -Force -Path $reportDir | Out-Null

$timestamp = Get-Date -Format "yyyyMMdd-HHmmss"
$reportHtml = "zap-baseline-$timestamp.html"
$reportJson = "zap-baseline-$timestamp.json"

Write-Host "Checking app health at $AppUrl/actuator/health ..."
Invoke-RestMethod "$AppUrl/actuator/health" | Out-Null

Write-Host "Running OWASP ZAP baseline scan against $ZapTargetUrl ..."
docker run --rm `
  -v "${reportDir}:/zap/wrk:rw" `
  ghcr.io/zaproxy/zaproxy:stable `
  zap-baseline.py `
  -t "$ZapTargetUrl" `
  -r "$reportHtml" `
  -J "$reportJson" `
  -m 3 `
  -I

Write-Host ""
Write-Host "Baseline scan complete."
Write-Host "HTML report: $reportDir\$reportHtml"
Write-Host "JSON report: $reportDir\$reportJson"
