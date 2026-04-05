param(
    [ValidateSet("client", "transaction", "all")]
    [string[]]$Services = @("all"),

    # AGENT token (used for client scan when supplied).
    [string]$AgentToken,

    # ADMIN/ROOT_ADMIN token (optional, used for client scan when no agent token is provided).
    [string]$AdminToken,

    # Client service URLs.
    [string]$ClientZapTargetUrl = "http://client-service:8080",
    [string]$ClientAppUrl = "http://localhost:8082",

    # Transaction service URLs.
    [string]$TransactionZapTargetUrl = "http://transaction-service:8080",
    [string]$TransactionAppUrl = "http://localhost:7001",

    # Springdoc endpoint path generated from code.
    [string]$ApiDocsPath = "/v3/api-docs",

    # Root compose network name so ZAP can resolve service names.
    [string]$DockerNetwork = "cs301scroogeglobalbank_default",

    # API scan budget in minutes.
    [int]$MaxMinutes = 5,

    # Enable verbose ZAP API scan debug output.
    [switch]$DebugScan,

    # Skip unauthenticated authorization-negative checks.
    [switch]$SkipAuthNegativeChecks
)

$ErrorActionPreference = "Stop"

function Write-FileUtf8NoBom {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Path,
        [Parameter(Mandatory = $true)]
        [string]$Content
    )

    $directory = Split-Path -Parent $Path
    if ($directory -and -not (Test-Path $directory)) {
        New-Item -ItemType Directory -Force -Path $directory | Out-Null
    }

    $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllText($Path, $Content, $utf8NoBom)
}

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

function Invoke-AuthPreflightCheck {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Url,
        [Parameter(Mandatory = $true)]
        [string]$Token,
        [Parameter(Mandatory = $true)]
        [int[]]$AllowedStatusCodes,
        [Parameter(Mandatory = $true)]
        [string]$Label
    )

    Write-Host "Running auth preflight check ($Label) at $Url ..."

    try {
        Invoke-RestMethod -Method Get $Url -Headers @{ Authorization = "Bearer $Token" } | Out-Null
    } catch {
        $statusCode = Get-HttpStatusCodeFromError -ErrorRecord $_
        if ($statusCode -eq 401) {
            throw "Auth preflight failed with 401 Unauthorized ($Label). Token is invalid, expired, or not accepted."
        }
        if ($statusCode -and ($AllowedStatusCodes -contains $statusCode)) {
            return
        }
        throw "Auth preflight failed ($Label) at $Url (HTTP status: $statusCode). $($_.Exception.Message)"
    }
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
        Write-Warning "Health check skipped for $ServiceName at $healthUrl (HTTP: $statusCode). Continuing with auth preflight checks."
    }
}

function Invoke-OpenApiSpecRequest {
    param(
        [Parameter(Mandatory = $true)]
        [string]$ApiDocsEndpoint,
        [Parameter(Mandatory = $true)]
        [string]$Token,
        [Parameter(Mandatory = $true)]
        [string]$ServiceName
    )

    $candidateEndpoints = @($ApiDocsEndpoint)
    if ($ApiDocsEndpoint.EndsWith("/v3/api-docs")) {
        $candidateEndpoints += "$ApiDocsEndpoint.yaml"
    } elseif ($ApiDocsEndpoint.EndsWith("/v3/api-docs.yaml")) {
        $candidateEndpoints += ($ApiDocsEndpoint -replace "/v3/api-docs\.yaml$", "/v3/api-docs")
    }
    $candidateEndpoints = $candidateEndpoints | Select-Object -Unique

    foreach ($endpoint in $candidateEndpoints) {
        try {
            $response = Invoke-RestMethod -Method Get $endpoint -Headers @{ Authorization = "Bearer $Token" }
            if ($response -is [string]) {
                try {
                    $response = $response | ConvertFrom-Json -Depth 100
                } catch {
                    throw "Endpoint returned non-JSON OpenAPI payload: $endpoint"
                }
            }

            if ($response -and $response.openapi -and $response.paths) {
                Write-Host "Using OpenAPI endpoint ($ServiceName): $endpoint"
                return $response
            }

            throw "Endpoint did not return a valid OpenAPI document: $endpoint"
        } catch {
            $statusCode = Get-HttpStatusCodeFromError -ErrorRecord $_
            if ($statusCode -eq 404) {
                continue
            }
            if ($statusCode -eq 401) {
                throw "OpenAPI fetch failed with 401 ($ServiceName): $endpoint. Token is invalid/expired."
            }
        }
    }

    throw "Unable to fetch OpenAPI for $ServiceName. Tried: $($candidateEndpoints -join ', '). If you recently changed docs config, rebuild/restart the service."
}

function Invoke-DockerAuthPreflightCheck {
    param(
        [Parameter(Mandatory = $true)]
        [string]$DockerNetworkName,
        [Parameter(Mandatory = $true)]
        [string]$Url,
        [Parameter(Mandatory = $true)]
        [string]$Token,
        [Parameter(Mandatory = $true)]
        [string[]]$AllowedStatusCodes,
        [Parameter(Mandatory = $true)]
        [string]$Label
    )

    Write-Host "Running Docker-network auth preflight check ($Label) at $Url ..."

    $statusCode = docker run --rm `
        --network $DockerNetworkName `
        curlimages/curl:8.12.1 `
        -s -o /dev/null -w "%{http_code}" `
        -H "Authorization: Bearer $Token" `
        "$Url"

    if ($LASTEXITCODE -ne 0) {
        throw "Docker-network auth preflight failed to execute curl ($Label) against $Url."
    }

    if ($statusCode -eq "401") {
        throw "Docker-network auth preflight failed with 401 Unauthorized ($Label) at $Url."
    }

    if ($AllowedStatusCodes -notcontains $statusCode) {
        $expected = ($AllowedStatusCodes -join "/")
        throw "Docker-network auth preflight returned HTTP $statusCode ($Label) at $Url (expected $expected)."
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

    $bearerScheme = @{
        type = "http"
        scheme = "bearer"
        bearerFormat = "JWT"
    }

    Set-OpenApiProperty -Object $OpenApiSpec.components.securitySchemes -Name "bearerAuth" -Value $bearerScheme
    Set-OpenApiProperty -Object $OpenApiSpec -Name "security" -Value @(@{ bearerAuth = @() })
}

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

function Set-GenericOpenApiPathParameterExamples {
    param(
        [Parameter(Mandatory = $true)]
        $OpenApiSpec,
        [Parameter(Mandatory = $true)]
        [hashtable]$Examples
    )

    if (-not $OpenApiSpec.paths) {
        return
    }

    $methods = @("get", "post", "put", "patch", "delete", "head", "options", "trace")

    foreach ($pathEntry in $OpenApiSpec.paths.PSObject.Properties) {
        $pathItem = $pathEntry.Value
        if (-not $pathItem) {
            continue
        }

        foreach ($paramName in $Examples.Keys) {
            Set-OpenApiParameterExample -Parameters $pathItem.parameters -ParameterName $paramName -Value $Examples[$paramName]
        }

        foreach ($method in $methods) {
            $operation = $pathItem.$method
            if (-not $operation) {
                continue
            }

            foreach ($paramName in $Examples.Keys) {
                Set-OpenApiParameterExample -Parameters $operation.parameters -ParameterName $paramName -Value $Examples[$paramName]
            }
        }
    }
}

function Set-ClientOpenApiPathParameterExamples {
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

        $clientIdExample = $ClientId
        if ($pathName -eq "/api/v1/clients/{clientId}/gdpr/{erasureRequestId}") {
            $clientIdExample = $GdprClientId
        }

        Set-OpenApiParameterExample -Parameters $pathItem.parameters -ParameterName "clientId" -Value $clientIdExample
        Set-OpenApiParameterExample -Parameters $pathItem.parameters -ParameterName "erasureRequestId" -Value $ErasureRequestId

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

function Invoke-ZapApiScan {
    param(
        [Parameter(Mandatory = $true)]
        [string]$DockerNetworkName,
        [Parameter(Mandatory = $true)]
        [string]$Token,
        [Parameter(Mandatory = $true)]
        [string]$ReportDir,
        [Parameter(Mandatory = $true)]
        [string]$OpenApiFileName,
        [Parameter(Mandatory = $true)]
        [string]$ReportBaseName,
        [Parameter(Mandatory = $true)]
        [int]$Minutes,
        [switch]$DebugMode
    )

    $reportHtml = "$ReportBaseName.html"
    $reportJson = "$ReportBaseName.json"
    $reportMd = "$ReportBaseName.md"
    $reportXml = "$ReportBaseName.xml"

    Write-Host "Running OWASP ZAP API scan: $ReportBaseName"

    $zapArgs = @(
        "run", "--rm",
        "--network", $DockerNetworkName,
        "-e", "ZAP_AUTH_HEADER=Authorization",
        "-e", "ZAP_AUTH_HEADER_VALUE=Bearer $Token",
        "-v", "${ReportDir}:/zap/wrk:rw",
        "ghcr.io/zaproxy/zaproxy:stable",
        "zap-api-scan.py",
        "-t", "/zap/wrk/$OpenApiFileName",
        "-f", "openapi",
        "-r", $reportHtml,
        "-J", $reportJson,
        "-w", $reportMd,
        "-x", $reportXml,
        "-m", $Minutes,
        "-I",
        "-z",
        "-config autoupdate.checkOnStart=false -config autoupdate.downloadNewRelease=false -config autoupdate.downloadAddonUpdates=false"
    )

    if ($DebugMode) {
        $zapArgs += "-d"
    }

    docker @zapArgs

    $reportJsonPath = Join-Path $ReportDir $reportJson

    Write-Host "- HTML report: $(Join-Path $ReportDir $reportHtml)"
    Write-Host "- JSON report: $reportJsonPath"
    Write-Host "- Markdown report: $(Join-Path $ReportDir $reportMd)"
    Write-Host "- XML report: $(Join-Path $ReportDir $reportXml)"

    if (Test-Path $reportJsonPath) {
        try {
            $zapReport = Get-Content -Path $reportJsonPath -Raw | ConvertFrom-Json
            $alerts = @()
            foreach ($site in $zapReport.site) {
                if ($site.alerts) {
                    $alerts += $site.alerts
                }
            }

            if ($alerts.Count -eq 0) {
                Write-Host "- Alerts: none"
            } else {
                Write-Host "- Alerts total: $($alerts.Count)"
                $riskSummary = $alerts | Group-Object riskdesc | Sort-Object Name
                foreach ($risk in $riskSummary) {
                    Write-Host "  - $($risk.Name): $($risk.Count)"
                }
            }
        } catch {
            Write-Warning "Could not parse ZAP JSON summary: $($_.Exception.Message)"
        }
    }
}

function Invoke-AnonymousAuthzNegativeChecks {
    param(
        [Parameter(Mandatory = $true)]
        [string]$ServiceName,
        [Parameter(Mandatory = $true)]
        [string]$BaseUrl,
        [Parameter(Mandatory = $true)]
        [string]$DockerNetworkName,
        [Parameter(Mandatory = $true)]
        [string]$ReportDir,
        [Parameter(Mandatory = $true)]
        [array]$Checks
    )

    $role = "anonymous"
    $what = "authz-negative"
    $reportBaseName = "$ServiceName-$role-$what"
    $jsonPath = Join-Path $ReportDir "$reportBaseName.json"
    $mdPath = Join-Path $ReportDir "$reportBaseName.md"

    $results = @()

    foreach ($check in $Checks) {
        $method = if ($check.method) { [string]$check.method } else { "GET" }
        $path = [string]$check.path
        $name = [string]$check.name
        $expectedStatuses = @("401", "403")
        if ($check.expectedStatuses) {
            $expectedStatuses = @($check.expectedStatuses | ForEach-Object { [string]$_ })
        }

        $url = "$BaseUrl$path"
        $statusCode = docker run --rm `
            --network $DockerNetworkName `
            curlimages/curl:8.12.1 `
            -s -o /dev/null -w "%{http_code}" `
            -X $method `
            "$url"

        if ($LASTEXITCODE -ne 0) {
            $statusCode = "CURL_ERROR"
        }

        $isExpected = $expectedStatuses -contains $statusCode
        $is2xx = $statusCode -match "^2\d\d$"
        $result = if ($isExpected) { "PASS" } elseif ($is2xx) { "VULNERABLE" } else { "UNEXPECTED" }

        $results += [pscustomobject]@{
            service = $ServiceName
            role = $role
            check = $name
            method = $method
            path = $path
            url = $url
            expected = ($expectedStatuses -join "/")
            actual = $statusCode
            result = $result
        }
    }

    $summary = [pscustomobject]@{
        service = $ServiceName
        role = $role
        total = $results.Count
        pass = ($results | Where-Object { $_.result -eq "PASS" }).Count
        vulnerable = ($results | Where-Object { $_.result -eq "VULNERABLE" }).Count
        unexpected = ($results | Where-Object { $_.result -eq "UNEXPECTED" }).Count
    }

    $authzJson = [pscustomobject]@{
        generatedAtUtc = (Get-Date).ToUniversalTime().ToString("o")
        summary = $summary
        checks = $results
    } | ConvertTo-Json -Depth 8
    Write-FileUtf8NoBom -Path $jsonPath -Content $authzJson

    $md = @()
    $md += "# Anonymous Authorization Negative Checks ($ServiceName)"
    $md += ""
    $md += "- Total: $($summary.total)"
    $md += "- Pass: $($summary.pass)"
    $md += "- Vulnerable: $($summary.vulnerable)"
    $md += "- Unexpected: $($summary.unexpected)"
    $md += ""
    $md += "| check | method | path | expected | actual | result |"
    $md += "|---|---|---|---|---|---|"
    foreach ($r in $results) {
        $md += "| $($r.check) | $($r.method) | $($r.path) | $($r.expected) | $($r.actual) | $($r.result) |"
    }
    Write-FileUtf8NoBom -Path $mdPath -Content ($md -join "`n")

    Write-Host "- Auth-negative JSON report: $jsonPath"
    Write-Host "- Auth-negative Markdown report: $mdPath"

    if ($summary.vulnerable -gt 0) {
        Write-Warning "$($summary.vulnerable) unauthenticated checks returned 2xx for $ServiceName."
    }
}

function Invoke-ClientZapScan {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Token,
        [Parameter(Mandatory = $true)]
        [string]$Role,
        [Parameter(Mandatory = $true)]
        [string]$AppUrl,
        [Parameter(Mandatory = $true)]
        [string]$ZapTargetUrl,
        [Parameter(Mandatory = $true)]
        [string]$ApiDocsEndpoint,
        [Parameter(Mandatory = $true)]
        [string]$DockerNetworkName,
        [Parameter(Mandatory = $true)]
        [string]$ReportDir,
        [Parameter(Mandatory = $true)]
        [int]$Minutes,
        [switch]$DebugMode
    )

    Write-Host ""
    Write-Host "=== Client scan (role: $Role) ==="

    Invoke-OptionalHealthCheck -AppUrl $AppUrl -ServiceName "client"
    Invoke-AuthPreflightCheck -Url "$AppUrl/api/v1/clients" -Token $Token -AllowedStatusCodes @(200, 204) -Label "client host"
    Invoke-DockerAuthPreflightCheck -DockerNetworkName $DockerNetworkName -Url "$ZapTargetUrl/api/v1/clients" -Token $Token -AllowedStatusCodes @("200", "204") -Label "client docker"

    $runSuffix = Get-Date -Format "yyyyMMddHHmmss"
    $uniqueEmail = "zap-$runSuffix@example.com"
    $uniquePhone = "659$((Get-Random -Minimum 1000000 -Maximum 9999999))"
    $gdprEmail = "zap-gdpr-$runSuffix@example.com"
    $gdprPhone = "658$((Get-Random -Minimum 1000000 -Maximum 9999999))"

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
        -Headers @{ Authorization = "Bearer $Token" } `
        -ContentType "application/json" `
        -Body $seedPayload

    $clientId = $seedResponse.clientId
    if (-not $clientId) {
        throw "Unable to determine seeded clientId from POST /api/v1/clients."
    }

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
        -Headers @{ Authorization = "Bearer $Token" } `
        -ContentType "application/json" `
        -Body $gdprPayload

    $gdprClientId = $gdprSeedResponse.clientId
    if (-not $gdprClientId) {
        throw "Unable to determine GDPR seeded clientId from POST /api/v1/clients."
    }

    $gdprDeleteResponse = Invoke-RestMethod -Method Delete "$AppUrl/api/v1/clients/$gdprClientId/gdpr" `
        -Headers @{ Authorization = "Bearer $Token" }

    $erasureRequestId = $gdprDeleteResponse.erasureRequestId
    if (-not $erasureRequestId) {
        throw "Unable to determine erasureRequestId from DELETE /api/v1/clients/{clientId}/gdpr."
    }

    $openApiSpec = Invoke-OpenApiSpecRequest -ApiDocsEndpoint $ApiDocsEndpoint -Token $Token -ServiceName "client"

    Set-OpenApiProperty -Object $openApiSpec -Name "servers" -Value @(@{ url = $ZapTargetUrl })
    Ensure-OpenApiBearerSecurity -OpenApiSpec $openApiSpec

    Set-ClientOpenApiPathParameterExamples `
        -OpenApiSpec $openApiSpec `
        -ClientId ([long]$clientId) `
        -GdprClientId ([long]$gdprClientId) `
        -ErasureRequestId $erasureRequestId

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

    $openApiFileName = "client-$Role-openapi-spec.json"
    $openApiFilePath = Join-Path $ReportDir $openApiFileName
    $clientOpenApiJson = $openApiSpec | ConvertTo-Json -Depth 100
    Write-FileUtf8NoBom -Path $openApiFilePath -Content $clientOpenApiJson

    $reportBaseName = "client-$Role-openapi-auth"
    Invoke-ZapApiScan `
        -DockerNetworkName $DockerNetworkName `
        -Token $Token `
        -ReportDir $ReportDir `
        -OpenApiFileName $openApiFileName `
        -ReportBaseName $reportBaseName `
        -Minutes $Minutes `
        -DebugMode:$DebugMode

    Write-Host "- OpenAPI used: $openApiFilePath"
    Write-Host "- Seeded clientId: $clientId"
    Write-Host "- Seeded erasureRequestId: $erasureRequestId"
}

function Invoke-TransactionZapScan {
    param(
        [Parameter(Mandatory = $true)]
        [string]$TransactionJwt,
        [Parameter(Mandatory = $true)]
        [string]$TransactionRole,
        [Parameter(Mandatory = $true)]
        [string]$AppUrl,
        [Parameter(Mandatory = $true)]
        [string]$ZapTargetUrl,
        [Parameter(Mandatory = $true)]
        [string]$ApiDocsEndpoint,
        [Parameter(Mandatory = $true)]
        [string]$DockerNetworkName,
        [Parameter(Mandatory = $true)]
        [string]$ReportDir,
        [Parameter(Mandatory = $true)]
        [int]$Minutes,
        [switch]$DebugMode
    )

    Write-Host ""
    Write-Host "=== Transaction scan (role: $TransactionRole) ==="

    Invoke-OptionalHealthCheck -AppUrl $AppUrl -ServiceName "transaction"
    Invoke-AuthPreflightCheck -Url "$AppUrl/api/v1/transactions/agent" -Token $TransactionJwt -AllowedStatusCodes @(200, 204) -Label "transaction host $TransactionRole"
    Invoke-DockerAuthPreflightCheck -DockerNetworkName $DockerNetworkName -Url "$ZapTargetUrl/api/v1/transactions/agent" -Token $TransactionJwt -AllowedStatusCodes @("200", "204") -Label "transaction docker $TransactionRole"

    $runSuffix = Get-Date -Format "yyyyMMddHHmmss"
    $seedClientId = "zap-client-$runSuffix"

    $jwtSub = "zap-agent-$runSuffix"
    try {
        $parts = $TransactionJwt.Split('.')
        if ($parts.Length -ge 2) {
            $payloadB64 = $parts[1].Replace('-', '+').Replace('_', '/')
            switch ($payloadB64.Length % 4) {
                2 { $payloadB64 += '==' }
                3 { $payloadB64 += '=' }
            }
            $payloadJson = [System.Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($payloadB64))
            $payload = $payloadJson | ConvertFrom-Json
            if ($payload.sub) {
                $jwtSub = [string]$payload.sub
            }
        }
    } catch {}

    $seedPayload = @{
        clientId = $seedClientId
        accountId = "zap-acct-$runSuffix"
        agentId = $jwtSub
        type = "D"
        amount = 100.50
        date = (Get-Date).ToString("yyyy-MM-dd")
        status = "COMPLETED"
        country = "SG"
    } | ConvertTo-Json

    $seedResponse = Invoke-RestMethod -Method Post "$AppUrl/api/v1/transactions" `
        -Headers @{ Authorization = "Bearer $TransactionJwt" } `
        -ContentType "application/json" `
        -Body $seedPayload

    $transactionId = $seedResponse.id
    if (-not $transactionId) {
        throw "Unable to determine seeded transaction ID from POST /api/v1/transactions."
    }

    # Seed pending-fraud route coverage for /api/v1/fraud/{id}/resolve paths.
    Invoke-RestMethod -Method Post "$AppUrl/api/v1/fraud/$transactionId/flag" `
        -Headers @{ Authorization = "Bearer $TransactionJwt" } `
        -ContentType "application/json" `
        -Body (@{ riskScore = 75; signals = "ZAP_TEST" } | ConvertTo-Json) | Out-Null

    $openApiSpec = Invoke-OpenApiSpecRequest -ApiDocsEndpoint $ApiDocsEndpoint -Token $TransactionJwt -ServiceName "transaction"

    Set-OpenApiProperty -Object $openApiSpec -Name "servers" -Value @(@{ url = $ZapTargetUrl })
    Ensure-OpenApiBearerSecurity -OpenApiSpec $openApiSpec

    Set-GenericOpenApiPathParameterExamples -OpenApiSpec $openApiSpec -Examples @{
        id = $transactionId
        clientId = $seedClientId
    }

    if ($openApiSpec.components -and $openApiSpec.components.schemas) {
        foreach ($schema in $openApiSpec.components.schemas.PSObject.Properties.Value) {
            if ($schema.properties) {
                if ($schema.properties.clientId) {
                    Set-OpenApiProperty -Object $schema.properties.clientId -Name "example" -Value $seedClientId
                }
                if ($schema.properties.id) {
                    Set-OpenApiProperty -Object $schema.properties.id -Name "example" -Value $transactionId
                }
                if ($schema.properties.transactionId) {
                    Set-OpenApiProperty -Object $schema.properties.transactionId -Name "example" -Value $transactionId
                }
            }
        }
    }

    $openApiFileName = "transaction-$TransactionRole-openapi-spec.json"
    $openApiFilePath = Join-Path $ReportDir $openApiFileName
    $transactionOpenApiJson = $openApiSpec | ConvertTo-Json -Depth 100
    Write-FileUtf8NoBom -Path $openApiFilePath -Content $transactionOpenApiJson

    $reportBaseName = "transaction-$TransactionRole-openapi-auth"
    Invoke-ZapApiScan `
        -DockerNetworkName $DockerNetworkName `
        -Token $TransactionJwt `
        -ReportDir $ReportDir `
        -OpenApiFileName $openApiFileName `
        -ReportBaseName $reportBaseName `
        -Minutes $Minutes `
        -DebugMode:$DebugMode

    Write-Host "- OpenAPI used: $openApiFilePath"
    Write-Host "- Seeded transactionId: $transactionId"
    Write-Host "- Seeded clientId: $seedClientId"

    if (-not $SkipAuthNegativeChecks) {
        $authzChecks = @(
            @{ name = "transactions-by-client"; method = "GET"; path = "/api/v1/transactions?clientId=$seedClientId"; expectedStatuses = @("401", "403") },
            @{ name = "transaction-by-id"; method = "GET"; path = "/api/v1/transactions/$transactionId"; expectedStatuses = @("401", "403") },
            @{ name = "transactions-global-view"; method = "GET"; path = "/api/v1/transactions/global-view?clientId=$seedClientId"; expectedStatuses = @("401", "403") },
            @{ name = "fraud-pending"; method = "GET"; path = "/api/v1/fraud/pending"; expectedStatuses = @("401", "403") },
            @{ name = "transactions-admin"; method = "GET"; path = "/api/v1/transactions/admin?limit=1"; expectedStatuses = @("401", "403") }
        )

        Invoke-AnonymousAuthzNegativeChecks `
            -ServiceName "transaction" `
            -BaseUrl $ZapTargetUrl `
            -DockerNetworkName $DockerNetworkName `
            -ReportDir $ReportDir `
            -Checks $authzChecks
    }
}

$selectedServices = @()
if ($Services -contains "all") {
    $selectedServices = @("client", "transaction")
} else {
    $selectedServices = $Services | Select-Object -Unique
}

$clientRole = ""
$clientToken = ""
if ($AgentToken) {
    $clientRole = "agent"
    $clientToken = $AgentToken
} elseif ($AdminToken) {
    $clientRole = "admin"
    $clientToken = $AdminToken
}

if (($selectedServices -contains "client") -and [string]::IsNullOrWhiteSpace($clientToken)) {
    throw "Client scan selected but no token provided. Pass -AgentToken or -AdminToken."
}

if (($selectedServices -contains "transaction") -and [string]::IsNullOrWhiteSpace($AgentToken)) {
    throw "Transaction scan requires agent authentication. Pass -AgentToken (AGENT JWT)."
}

$reportsRootDir = Join-Path $PSScriptRoot "..\\zap\\reports"
New-Item -ItemType Directory -Force -Path $reportsRootDir | Out-Null

$timestamp = Get-Date -Format "yyyyMMdd-HHmmss"
$reportDir = Join-Path $reportsRootDir "ZAP-$timestamp"
New-Item -ItemType Directory -Force -Path $reportDir | Out-Null

$clientApiDocs = "$ClientAppUrl$ApiDocsPath"
$transactionApiDocs = "$TransactionAppUrl$ApiDocsPath"

Write-Host "Output folder: $reportDir"

if ($selectedServices -contains "client") {
    Invoke-ClientZapScan `
        -Token $clientToken `
        -Role $clientRole `
        -AppUrl $ClientAppUrl `
        -ZapTargetUrl $ClientZapTargetUrl `
        -ApiDocsEndpoint $clientApiDocs `
        -DockerNetworkName $DockerNetwork `
        -ReportDir $reportDir `
        -Minutes $MaxMinutes `
        -DebugMode:$DebugScan
}

if ($selectedServices -contains "transaction") {
    Invoke-TransactionZapScan `
        -TransactionJwt $AgentToken `
        -TransactionRole "agent" `
        -AppUrl $TransactionAppUrl `
        -ZapTargetUrl $TransactionZapTargetUrl `
        -ApiDocsEndpoint $transactionApiDocs `
        -DockerNetworkName $DockerNetwork `
        -ReportDir $reportDir `
        -Minutes $MaxMinutes `
        -DebugMode:$DebugScan
}

Write-Host ""
Write-Host "ZAP scans complete."
Write-Host "Reports directory: $reportDir"
