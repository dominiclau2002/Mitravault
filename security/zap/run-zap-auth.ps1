param(
    # Real AGENT access token copied from browser localStorage.
    [Parameter(Mandatory = $true)]
    [string]$AgentToken,
    # Docker-internal base URL for client-service.
    [string]$ZapTargetUrl = "http://client-service:8080",
    # Host URL used for local health checks.
    [string]$AppUrl = "http://localhost:8082",
    # Springdoc endpoint path generated from code.
    [string]$ApiDocsPath = "/v3/api-docs",
    # Root compose network name so ZAP can resolve service names.
    [string]$DockerNetwork = "cs301scroogeglobalbank_default",
    # API scan budget in minutes.
    [int]$MaxMinutes = 5,
    # Enable verbose ZAP API scan debug output.
    [switch]$DebugScan
)

$ErrorActionPreference = "Stop"

# Generic helper to set or add properties on OpenAPI objects regardless of
# whether they are dictionaries or PSCustomObjects.
function Set-OpenApiProperty {
    param(
        [Parameter(Mandatory = $true)]
        $Object,
        [Parameter(Mandatory = $true)]
        [string]$Name,
        [Parameter(Mandatory = $true)]
        $Value
    )

    if ($null -eq $Object) {
        return
    }

    if ($Object -is [System.Collections.IDictionary]) {
        $Object[$Name] = $Value
        return
    }

    $existing = $Object.PSObject.Properties[$Name]
    if ($null -ne $existing) {
        $Object.$Name = $Value
        return
    }

    $Object | Add-Member -NotePropertyName $Name -NotePropertyValue $Value -Force
}

# Extract HTTP status codes from Invoke-RestMethod exceptions in a way that works
# across different PowerShell response object shapes.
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

# Auth preflight check:
# Call a protected endpoint before seeding/scanning so we fail immediately if the
# provided bearer token is not accepted (especially HTTP 401).
function Invoke-AuthPreflightCheck {
    param(
        [Parameter(Mandatory = $true)]
        [string]$BaseUrl,
        [Parameter(Mandatory = $true)]
        [string]$Token
    )

    $preflightUrl = "$BaseUrl/api/v1/clients"
    Write-Host "Running auth preflight check at $preflightUrl ..."

    try {
        Invoke-RestMethod -Method Get $preflightUrl -Headers @{ Authorization = "Bearer $Token" } | Out-Null
    } catch {
        $statusCode = Get-HttpStatusCodeFromError -ErrorRecord $_
        if ($statusCode -eq 401) {
            throw "Auth preflight failed with 401 Unauthorized. The access token is invalid, expired, or not accepted by this environment."
        }
        throw "Auth preflight failed at $preflightUrl (HTTP status: $statusCode). $($_.Exception.Message)"
    }
}

# Runs an auth check from inside a Docker container against the Docker-network URL.
# This validates that the same token works on the same host/port ZAP will target.
function Invoke-DockerAuthPreflightCheck {
    param(
        [Parameter(Mandatory = $true)]
        [string]$DockerNetworkName,
        [Parameter(Mandatory = $true)]
        [string]$TargetBaseUrl,
        [Parameter(Mandatory = $true)]
        [string]$Token
    )

    $preflightUrl = "$TargetBaseUrl/api/v1/clients"
    Write-Host "Running Docker-network auth preflight check at $preflightUrl ..."

    # Use curl in a lightweight container so the check uses the same network path as ZAP.
    $statusCode = docker run --rm `
        --network $DockerNetworkName `
        curlimages/curl:8.12.1 `
        -s -o /dev/null -w "%{http_code}" `
        -H "Authorization: Bearer $Token" `
        "$preflightUrl"

    if ($LASTEXITCODE -ne 0) {
        throw "Docker-network auth preflight failed to execute curl against $preflightUrl."
    }

    if ($statusCode -eq "401") {
        throw "Docker-network auth preflight failed with 401 Unauthorized at $preflightUrl. Token is not being accepted on the container target URL."
    }

    if ($statusCode -notin @("200", "204")) {
        throw "Docker-network auth preflight returned HTTP $statusCode at $preflightUrl (expected 200/204)."
    }
}

function Ensure-OpenApiBearerSecurity {
    param(
        [Parameter(Mandatory = $true)]
        $OpenApiSpec
    )

    if (-not $OpenApiSpec.components) {
        Set-OpenApiProperty -Object $OpenApiSpec -Name "components" -Value @{}
    }
    if (-not $OpenApiSpec.components.securitySchemes) {
        Set-OpenApiProperty -Object $OpenApiSpec.components -Name "securitySchemes" -Value @{}
    }

    # Add bearer scheme so API scan understands auth requirements from the spec itself.
    $bearerScheme = @{
        type         = "http"
        scheme       = "bearer"
        bearerFormat = "JWT"
    }
    Set-OpenApiProperty -Object $OpenApiSpec.components.securitySchemes -Name "bearerAuth" -Value $bearerScheme
    Set-OpenApiProperty -Object $OpenApiSpec -Name "security" -Value @(@{ bearerAuth = @() })
}

# Update OpenAPI parameter examples so ZAP can use concrete values during scan.
function Set-OpenApiParameterExample {
    param(
        $Parameters,
        [Parameter(Mandatory = $true)]
        [string]$ParameterName,
        [Parameter(Mandatory = $true)]
        $Value
    )

    if (-not $Parameters) {
        return
    }

    foreach ($parameter in $Parameters) {
        if (-not $parameter) {
            continue
        }

        if ($parameter.name -eq $ParameterName) {
            if ($parameter.schema) {
                Set-OpenApiProperty -Object $parameter.schema -Name "example" -Value $Value
            }
            Set-OpenApiProperty -Object $parameter -Name "example" -Value $Value
        }
    }
}

# Walk every path+operation in the OpenAPI document and inject real seeded IDs
# for path parameters like {clientId} and {erasureRequestId}.
function Set-OpenApiPathParameterExamples {
    param(
        [Parameter(Mandatory = $true)]
        $OpenApiSpec,
        [Parameter(Mandatory = $true)]
        [long]$ClientId,
        [Parameter(Mandatory = $true)]
        [long]$GdprClientId,
        [Parameter(Mandatory = $true)]
        [string]$ErasureRequestId
    )

    if (-not $OpenApiSpec.paths) {
        return
    }

    $methods = @("get", "post", "put", "patch", "delete", "head", "options", "trace")

    foreach ($pathEntry in $OpenApiSpec.paths.PSObject.Properties) {
        $pathName = $pathEntry.Name
        $pathItem = $pathEntry.Value
        if (-not $pathItem) {
            continue
        }

        # The erasure request is created for the dedicated GDPR-seeded client.
        # Use that same clientId on the status path to avoid mismatched IDs.
        $clientIdExample = $ClientId
        if ($pathName -eq "/api/v1/clients/{clientId}/gdpr/{erasureRequestId}") {
            $clientIdExample = $GdprClientId
        }

        # Set path-level parameter examples.
        Set-OpenApiParameterExample -Parameters $pathItem.parameters -ParameterName "clientId" -Value $clientIdExample
        Set-OpenApiParameterExample -Parameters $pathItem.parameters -ParameterName "erasureRequestId" -Value $ErasureRequestId

        # Set operation-level parameter examples.
        foreach ($method in $methods) {
            $operation = $pathItem.$method
            if (-not $operation) {
                continue
            }
            Set-OpenApiParameterExample -Parameters $operation.parameters -ParameterName "clientId" -Value $clientIdExample
            Set-OpenApiParameterExample -Parameters $operation.parameters -ParameterName "erasureRequestId" -Value $ErasureRequestId
        }
    }
}

# Reports are persisted under security/zap/reports.
# Each run gets its own folder: zap-<scan-type>-<timestamp> (for example: zap-agent-20260405-054535).
$reportsRootDir = Join-Path $PSScriptRoot "reports"
New-Item -ItemType Directory -Force -Path $reportsRootDir | Out-Null
$timestamp = Get-Date -Format "yyyyMMdd-HHmmss"
$scanType = "agent"
$reportDir = Join-Path $reportsRootDir "zap-$scanType-$timestamp"
New-Item -ItemType Directory -Force -Path $reportDir | Out-Null

$apiDocsHostUrl = "$AppUrl$ApiDocsPath"

# Fail fast if app and springdoc endpoint are not reachable.
Write-Host "Checking app health at $AppUrl/actuator/health ..."
Invoke-RestMethod "$AppUrl/actuator/health" | Out-Null

if ([string]::IsNullOrWhiteSpace($AgentToken)) {
    throw "AgentToken is required. Pass your real Cognito access token via -AgentToken."
}

# Fail fast on invalid auth before seeding and scanning.
Invoke-AuthPreflightCheck -BaseUrl $AppUrl -Token $AgentToken
Invoke-DockerAuthPreflightCheck -DockerNetworkName $DockerNetwork -TargetBaseUrl $ZapTargetUrl -Token $AgentToken

# Build run-specific values:
# Use unique emails/phones to reduce duplicate-data conflicts across repeated runs.
$runSuffix = Get-Date -Format "yyyyMMddHHmmss"
$uniqueEmail = "zap-$runSuffix@example.com"
$uniquePhone = "659$((Get-Random -Minimum 1000000 -Maximum 9999999))"
$gdprEmail = "zap-gdpr-$runSuffix@example.com"
$gdprPhone = "658$((Get-Random -Minimum 1000000 -Maximum 9999999))"

# Seed real resources first so path-parameter operations in the OpenAPI scan hit existing records.
Write-Host "Seeding primary client for authenticated API scan ..."
$seedPayload = @{
    firstName = "Zap"
    lastName = "Scan"
    dateOfBirth = "1995-02-10"
    gender = "Female"
    email = $uniqueEmail
    phone = "+$uniquePhone"
    address = "1 Security Street"
    city = "Singapore"
    state = "Central"
    country = "Singapore"
    postalCode = "048946"
} | ConvertTo-Json

$seedResponse = Invoke-RestMethod -Method Post "$AppUrl/api/v1/clients" `
    -Headers @{ Authorization = "Bearer $AgentToken" } `
    -ContentType "application/json" `
    -Body $seedPayload

$clientId = $seedResponse.clientId
if (-not $clientId) {
    throw "Unable to determine seeded clientId from POST /api/v1/clients."
}

Write-Host "Seeding GDPR client for erasure-status path coverage ..."
$gdprPayload = @{
    firstName = "Zap"
    lastName = "Gdpr"
    dateOfBirth = "1994-01-11"
    gender = "Female"
    email = $gdprEmail
    phone = "+$gdprPhone"
    address = "2 Security Street"
    city = "Singapore"
    state = "Central"
    country = "Singapore"
    postalCode = "048947"
} | ConvertTo-Json

$gdprSeedResponse = Invoke-RestMethod -Method Post "$AppUrl/api/v1/clients" `
    -Headers @{ Authorization = "Bearer $AgentToken" } `
    -ContentType "application/json" `
    -Body $gdprPayload

$gdprClientId = $gdprSeedResponse.clientId
if (-not $gdprClientId) {
    throw "Unable to determine GDPR seeded clientId from POST /api/v1/clients."
}

Write-Host "Creating GDPR erasure request for /gdpr/{erasureRequestId} path coverage ..."
$gdprDeleteResponse = Invoke-RestMethod -Method Delete "$AppUrl/api/v1/clients/$gdprClientId/gdpr" `
    -Headers @{ Authorization = "Bearer $AgentToken" }

$erasureRequestId = $gdprDeleteResponse.erasureRequestId
if (-not $erasureRequestId) {
    throw "Unable to determine erasureRequestId from DELETE /api/v1/clients/{clientId}/gdpr."
}

Write-Host "Fetching OpenAPI spec at $apiDocsHostUrl ..."
$openApiSpec = Invoke-RestMethod $apiDocsHostUrl -Headers @{ Authorization = "Bearer $AgentToken" }

# Rewrite OpenAPI server target for containerized ZAP:
# ZAP runs inside Docker and must call the Docker-network hostname, not localhost.
Set-OpenApiProperty -Object $openApiSpec -Name "servers" -Value @(@{ url = $ZapTargetUrl })
Ensure-OpenApiBearerSecurity -OpenApiSpec $openApiSpec

# Force path parameters to use real seeded IDs (instead of synthetic values like 10).
Set-OpenApiPathParameterExamples `
    -OpenApiSpec $openApiSpec `
    -ClientId ([long]$clientId) `
    -GdprClientId ([long]$gdprClientId) `
    -ErasureRequestId $erasureRequestId

# Refresh example payload fields used by the API scan for POST/PUT/PATCH requests.
if ($openApiSpec.components -and $openApiSpec.components.schemas) {
    foreach ($schema in $openApiSpec.components.schemas.PSObject.Properties.Value) {
        if ($schema.properties) {
            if ($schema.properties.email) {
                Set-OpenApiProperty -Object $schema.properties.email -Name "example" -Value $uniqueEmail
            }
            if ($schema.properties.phone) {
                Set-OpenApiProperty -Object $schema.properties.phone -Name "example" -Value $uniquePhone
            }
            if ($schema.properties.firstName) {
                Set-OpenApiProperty -Object $schema.properties.firstName -Name "example" -Value "Zap"
            }
            if ($schema.properties.lastName) {
                Set-OpenApiProperty -Object $schema.properties.lastName -Name "example" -Value "Scan"
            }
        }
    }
}

$openApiFileName = "openapi-zap-$timestamp.json"
$openApiFilePath = Join-Path $reportDir $openApiFileName
# Persist the run-specific OpenAPI document that ZAP will import.
$openApiSpec | ConvertTo-Json -Depth 100 | Out-File -FilePath $openApiFilePath -Encoding utf8

# Report filenames inside the run folder stay stable (no timestamp in filename).
$reportHtml = "zap-api-auth.html"
$reportJson = "zap-api-auth.json"
$reportMd = "zap-api-auth.md"
$reportXml = "zap-api-auth.xml"

Write-Host "Running OWASP ZAP API scan against generated OpenAPI file $openApiFileName ..."
# API scan mode:
# -t points to the generated OpenAPI file mounted inside the container at /zap/wrk.
$zapArgs = @(
    "run", "--rm",
    "--network", $DockerNetwork,
    "-e", "ZAP_AUTH_HEADER=Authorization",
    "-e", "ZAP_AUTH_HEADER_VALUE=Bearer $AgentToken",
    "-v", "${reportDir}:/zap/wrk:rw",
    "ghcr.io/zaproxy/zaproxy:stable",
    "zap-api-scan.py",
    "-t", "/zap/wrk/$openApiFileName",
    "-f", "openapi",
    "-r", $reportHtml,
    "-J", $reportJson,
    "-w", $reportMd,
    "-x", $reportXml,
    "-m", $MaxMinutes,
    "-I"
)

if ($DebugScan) {
    Write-Host "Debug scan output enabled (-d)."
    $zapArgs += "-d"
}

docker @zapArgs

Write-Host ""
Write-Host "Authenticated API scan complete."
Write-Host "HTML report: $reportDir\$reportHtml"
Write-Host "JSON report: $reportDir\$reportJson"
Write-Host "Markdown report: $reportDir\$reportMd"
Write-Host "XML report: $reportDir\$reportXml"
Write-Host "OpenAPI used: $openApiFilePath"
Write-Host "Seeded clientId used in examples: $clientId"
Write-Host "Seeded erasureRequestId used in examples: $erasureRequestId"

$reportJsonPath = Join-Path $reportDir $reportJson
if (Test-Path $reportJsonPath) {
    try {
        $zapReport = Get-Content -Path $reportJsonPath -Raw | ConvertFrom-Json
        $alerts = @()
        foreach ($site in $zapReport.site) {
            if ($site.alerts) {
                $alerts += $site.alerts
            }
        }

        Write-Host ""
        Write-Host "ZAP summary:"
        if ($alerts.Count -eq 0) {
            Write-Host "- Alerts: none"
        } else {
            Write-Host "- Alerts total: $($alerts.Count)"
            $riskSummary = $alerts | Group-Object riskdesc | Sort-Object Name
            foreach ($risk in $riskSummary) {
                Write-Host "- $($risk.Name): $($risk.Count)"
            }

            $httpErrorAlert = $alerts | Where-Object { $_.pluginid -eq "100000" } | Select-Object -First 1
            if ($httpErrorAlert -and $httpErrorAlert.instances) {
                Write-Host "- HTTP status evidence from plugin 100000:"
                $codeSummary = $httpErrorAlert.instances | Group-Object evidence | Sort-Object Name
                foreach ($code in $codeSummary) {
                    Write-Host "  - $($code.Name): $($code.Count)"
                }
            }
        }
    } catch {
        Write-Warning "Could not parse JSON report summary: $($_.Exception.Message)"
    }
}
