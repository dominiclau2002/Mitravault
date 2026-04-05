param(
    [ValidateSet("client", "transaction", "all")]
    [string[]]$Services = @("all"),

    [string]$ClientZapTargetUrl = "http://client-service:8080",
    [string]$ClientAppUrl = "http://localhost:8082",
    [string]$TransactionZapTargetUrl = "http://transaction-service:8080",
    [string]$TransactionAppUrl = "http://localhost:7001",
    [string]$DockerNetwork = "cs301scroogeglobalbank_default",

    [int]$BaselineMinutes = 2
)

$ErrorActionPreference = "Stop"

function Get-HttpStatusCodeFromError {
    param($ErrorRecord)

    if (-not $ErrorRecord -or -not $ErrorRecord.Exception) {
        return $null
    }

    if ($ErrorRecord.Exception.Response -and $ErrorRecord.Exception.Response.StatusCode) {
        return [int]$ErrorRecord.Exception.Response.StatusCode
    }

    if ($ErrorRecord.Exception.PSObject.Properties.Name -contains "Response") {
        $response = $ErrorRecord.Exception.Response
        if ($response -and $response.StatusCode) {
            return [int]$response.StatusCode
        }
    }

    return $null
}

function Invoke-OptionalHealthCheck {
    param(
        [Parameter(Mandatory = $true)]
        [string]$AppUrl,
        [Parameter(Mandatory = $true)]
        [string]$ServiceName
    )

    $healthUrl = "$AppUrl/actuator/health"
    try {
        Invoke-RestMethod -Method Get $healthUrl | Out-Null
        Write-Host "Health check OK ($ServiceName): $healthUrl"
    } catch {
        $statusCode = Get-HttpStatusCodeFromError -ErrorRecord $_
        Write-Warning "Health check failed/skipped for $ServiceName at $healthUrl (HTTP: $statusCode). Continuing."
    }
}

function Invoke-PassiveBaselineScan {
    param(
        [Parameter(Mandatory = $true)]
        [string]$ServiceName,
        [Parameter(Mandatory = $true)]
        [string]$TargetUrl,
        [Parameter(Mandatory = $true)]
        [string]$DockerNetworkName,
        [Parameter(Mandatory = $true)]
        [string]$ReportDir,
        [Parameter(Mandatory = $true)]
        [int]$Minutes
    )

    $reportBaseName = "$ServiceName-passive-baseline"
    $reportHtml = "$reportBaseName.html"
    $reportJson = "$reportBaseName.json"
    $reportMd = "$reportBaseName.md"

    Write-Host "Running ZAP passive baseline ($ServiceName): $TargetUrl"

    docker run --rm `
        --network $DockerNetworkName `
        -v "${ReportDir}:/zap/wrk:rw" `
        ghcr.io/zaproxy/zaproxy:stable `
        zap-baseline.py `
        -t "$TargetUrl" `
        -r "$reportHtml" `
        -J "$reportJson" `
        -w "$reportMd" `
        -m $Minutes `
        -I

    Write-Host "- Passive baseline HTML: $(Join-Path $ReportDir $reportHtml)"
    Write-Host "- Passive baseline JSON: $(Join-Path $ReportDir $reportJson)"
    Write-Host "- Passive baseline MD: $(Join-Path $ReportDir $reportMd)"
}

function Invoke-ServicePassiveScan {
    param(
        [Parameter(Mandatory = $true)]
        [string]$ServiceName,
        [Parameter(Mandatory = $true)]
        [string]$AppUrl,
        [Parameter(Mandatory = $true)]
        [string]$ZapTargetUrl,
        [Parameter(Mandatory = $true)]
        [string]$DockerNetworkName,
        [Parameter(Mandatory = $true)]
        [string]$ReportDir,
        [Parameter(Mandatory = $true)]
        [int]$Minutes
    )

    Write-Host ""
    Write-Host "=== ZAP focused passive scan ($ServiceName) ==="

    Invoke-OptionalHealthCheck -AppUrl $AppUrl -ServiceName $ServiceName

    Invoke-PassiveBaselineScan `
        -ServiceName $ServiceName `
        -TargetUrl $ZapTargetUrl `
        -DockerNetworkName $DockerNetworkName `
        -ReportDir $ReportDir `
        -Minutes $Minutes
}

$selectedServices = @()
if ($Services -contains "all") {
    $selectedServices = @("client", "transaction")
} else {
    $selectedServices = $Services | Select-Object -Unique
}

$reportsRootDir = Join-Path $PSScriptRoot "..\\zap\\reports"
New-Item -ItemType Directory -Force -Path $reportsRootDir | Out-Null

$timestamp = Get-Date -Format "yyyyMMdd-HHmmss"
$reportDir = Join-Path $reportsRootDir "ZAP-FOCUSED-$timestamp"
New-Item -ItemType Directory -Force -Path $reportDir | Out-Null

Write-Host "Output folder: $reportDir"

if ($selectedServices -contains "client") {
    Invoke-ServicePassiveScan `
        -ServiceName "client" `
        -AppUrl $ClientAppUrl `
        -ZapTargetUrl $ClientZapTargetUrl `
        -DockerNetworkName $DockerNetwork `
        -ReportDir $reportDir `
        -Minutes $BaselineMinutes
}

if ($selectedServices -contains "transaction") {
    Invoke-ServicePassiveScan `
        -ServiceName "transaction" `
        -AppUrl $TransactionAppUrl `
        -ZapTargetUrl $TransactionZapTargetUrl `
        -DockerNetworkName $DockerNetwork `
        -ReportDir $reportDir `
        -Minutes $BaselineMinutes
}

Write-Host ""
Write-Host "Focused ZAP scans complete."
Write-Host "Reports directory: $reportDir"
