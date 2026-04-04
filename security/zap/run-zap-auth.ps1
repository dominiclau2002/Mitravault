param(
    [string]$ZapTargetUrl = "http://host.docker.internal:8080",
    [string]$AppUrl = "http://localhost:8080",
    [string]$CognitoUrl = "http://localhost:9999"
)

$ErrorActionPreference = "Stop"

$reportDir = Join-Path $PSScriptRoot "reports"
New-Item -ItemType Directory -Force -Path $reportDir | Out-Null
$timestamp = Get-Date -Format "yyyyMMdd-HHmmss"

Write-Host "Checking app health at $AppUrl/actuator/health ..."
Invoke-RestMethod "$AppUrl/actuator/health" | Out-Null

Write-Host "Getting JWTs from $CognitoUrl ..."
$agentToken = (Invoke-RestMethod "$CognitoUrl/token?sub=agent-1&groups=AGENT&issuer=http://localhost:9999").access_token
$adminToken = (Invoke-RestMethod "$CognitoUrl/token?sub=admin-1&groups=ADMIN&issuer=http://localhost:9999").access_token
$serviceToken = (Invoke-RestMethod -Method Post "$CognitoUrl/oauth2/token" `
    -Headers @{ Authorization = "Basic " + [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes("metrics-checker-local:metrics-checker-local-secret")) } `
    -ContentType "application/x-www-form-urlencoded" `
    -Body "grant_type=client_credentials&scope=monitoring.inbox.read").access_token

Write-Host "Seeding a client record for ID-based endpoint coverage ..."
$seedPayload = @{
    firstName = "Zap"
    lastName = "Scan"
    dateOfBirth = "1995-02-10"
    gender = "Female"
    email = "zap.$timestamp@example.com"
    phone = "+6599999999"
    address = "1 Security Street"
    city = "Singapore"
    state = "Central"
    country = "Singapore"
    postalCode = "048946"
} | ConvertTo-Json

$seedResponse = Invoke-RestMethod -Method Post "$AppUrl/api/v1/clients" `
    -Headers @{ Authorization = "Bearer $agentToken" } `
    -ContentType "application/json" `
    -Body $seedPayload

$clientId = $seedResponse.clientId
if (-not $clientId) {
    throw "Unable to determine seeded clientId."
}

function Invoke-ZapEndpointScan {
    param(
        [string]$Name,
        [string]$Url,
        [string]$Token
    )

    $reportHtml = "zap-$Name-$timestamp.html"
    $reportJson = "zap-$Name-$timestamp.json"
    $zapConfig = "-config replacer.full_list(0).description=auth -config replacer.full_list(0).enabled=true -config replacer.full_list(0).matchtype=REQ_HEADER -config replacer.full_list(0).matchstr=Authorization -config replacer.full_list(0).regex=false -config replacer.full_list(0).replacement=Bearer $Token"

    Write-Host "Scanning $Url ..."
    docker run --rm `
      -v "${reportDir}:/zap/wrk:rw" `
      ghcr.io/zaproxy/zaproxy:stable `
      zap-full-scan.py `
      -t "$Url" `
      -r "$reportHtml" `
      -J "$reportJson" `
      -m 5 `
      -I `
      -z "$zapConfig"
}

$scanTargets = @(
    @{ Name = "agent-clients-list"; Url = "$ZapTargetUrl/api/v1/clients"; Token = $agentToken },
    @{ Name = "agent-client-by-id"; Url = "$ZapTargetUrl/api/v1/clients/$clientId"; Token = $agentToken },
    @{ Name = "agent-client-verify"; Url = "$ZapTargetUrl/api/v1/clients/$clientId/verify"; Token = $agentToken },
    @{ Name = "agent-client-export"; Url = "$ZapTargetUrl/api/v1/clients/$clientId/export"; Token = $agentToken },
    @{ Name = "service-monitoring-inbox"; Url = "$ZapTargetUrl/api/v1/monitoring/inbox"; Token = $serviceToken },
    @{ Name = "admin-monitoring-test-email"; Url = "$ZapTargetUrl/api/v1/monitoring/test-email"; Token = $adminToken }
)

foreach ($target in $scanTargets) {
    Invoke-ZapEndpointScan -Name $target.Name -Url $target.Url -Token $target.Token
}

Write-Host ""
Write-Host "Authenticated scans complete."
Write-Host "Reports folder: $reportDir"
