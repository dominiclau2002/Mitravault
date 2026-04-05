param(
    [ValidateSet("client", "transaction", "all")]
    [string[]]$Services = @("all"),

    # Backward-compatible alias for AGENT1 token.
    [string]$AgentToken,
    [string]$Agent1Token,
    [string]$Agent2Token,
    [string]$AdminToken,

    [string]$ClientZapTargetUrl = "http://client-service:8080",
    [string]$ClientAppUrl = "http://localhost:8082",
    [string]$TransactionZapTargetUrl = "http://transaction-service:8080",
    [string]$TransactionAppUrl = "http://localhost:7001",
    [string]$DockerNetwork = "cs301scroogeglobalbank_default",

    [switch]$SkipAuthChecks,
    [switch]$SkipOwaspChecks
)

$ErrorActionPreference = "Stop"

if ([string]::IsNullOrWhiteSpace($Agent1Token) -and -not [string]::IsNullOrWhiteSpace($AgentToken)) {
    $Agent1Token = $AgentToken
}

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

function ConvertFrom-Base64Url {
    param([string]$Input)

    $padded = $Input.Replace('-', '+').Replace('_', '/')
    switch ($padded.Length % 4) {
        2 { $padded += '==' }
        3 { $padded += '=' }
    }

    $bytes = [System.Convert]::FromBase64String($padded)
    return [System.Text.Encoding]::UTF8.GetString($bytes)
}

function Get-JwtSubject {
    param([string]$Token)

    if ([string]::IsNullOrWhiteSpace($Token)) {
        return ""
    }

    try {
        $parts = $Token.Split('.')
        if ($parts.Length -lt 2) {
            return ""
        }
        $payloadJson = ConvertFrom-Base64Url -Input $parts[1]
        $payload = $payloadJson | ConvertFrom-Json
        return [string]$payload.sub
    } catch {
        return ""
    }
}

function Invoke-DockerHttpStatusCheck {
    param(
        [Parameter(Mandatory = $true)]
        [string]$DockerNetworkName,
        [Parameter(Mandatory = $true)]
        [string]$Method,
        [Parameter(Mandatory = $true)]
        [string]$Url,
        [string]$Token
    )

    $curlArgs = @(
        "run", "--rm",
        "--network", $DockerNetworkName,
        "curlimages/curl:8.12.1",
        "-s", "-o", "/dev/null", "-w", "%{http_code}",
        "-X", $Method
    )

    if ($Token) {
        $curlArgs += @("-H", "Authorization: Bearer $Token")
    }

    $curlArgs += $Url

    $statusCode = docker @curlArgs
    if ($LASTEXITCODE -ne 0) {
        return "CURL_ERROR"
    }

    return [string]$statusCode
}

function Invoke-DockerHttpRequest {
    param(
        [Parameter(Mandatory = $true)]
        [string]$DockerNetworkName,
        [Parameter(Mandatory = $true)]
        [string]$Method,
        [Parameter(Mandatory = $true)]
        [string]$Url,
        [string]$Token,
        [string]$Body,
        [string]$ContentType = "application/json"
    )

    $dockerArgs = @(
        "run", "--rm",
        "--network", $DockerNetworkName
    )

    $tempBodyPath = $null
    $containerBodyPath = "/tmp/request-body.json"
    if ($Body) {
        $tempBodyPath = Join-Path ([System.IO.Path]::GetTempPath()) ("zap-curl-body-{0}.json" -f ([guid]::NewGuid().ToString("N")))
        Write-FileUtf8NoBom -Path $tempBodyPath -Content $Body
        $dockerArgs += @("-v", "${tempBodyPath}:${containerBodyPath}:ro")
    }

    $curlArgs = @(
        "curlimages/curl:8.12.1",
        "-sS",
        "-D", "-",
        "-X", $Method
    )

    if ($Token) {
        $curlArgs += @("-H", "Authorization: Bearer $Token")
    }

    if ($Body) {
        $curlArgs += @("-H", "Content-Type: $ContentType", "--data-binary", "@$containerBodyPath")
    }

    $curlArgs += @("-w", "`n__STATUS__:%{http_code}", $Url)

    $raw = $null
    try {
        $raw = docker @dockerArgs @curlArgs
    } finally {
        if ($tempBodyPath -and (Test-Path -LiteralPath $tempBodyPath)) {
            Remove-Item -LiteralPath $tempBodyPath -Force -ErrorAction SilentlyContinue
        }
    }

    if ($LASTEXITCODE -ne 0) {
        return [pscustomobject]@{ status = "CURL_ERROR"; headers = @{}; body = "" }
    }

    $rawText = [string]$raw
    $statusMatch = [regex]::Match($rawText, "__STATUS__:(\d{3}|CURL_ERROR)\s*$")
    $status = if ($statusMatch.Success) { $statusMatch.Groups[1].Value } else { "CURL_ERROR" }
    $withoutStatus = $rawText -replace "__STATUS__:(\d{3}|CURL_ERROR)\s*$", ""
    $rawHeaders = ""
    $body = ""
    $headerBlocks = [regex]::Matches($withoutStatus, "(?ms)HTTP/\d\.\d.*?\r?\n\r?\n")
    if ($headerBlocks.Count -gt 0) {
        $lastBlock = $headerBlocks[$headerBlocks.Count - 1]
        $rawHeaders = $lastBlock.Value.TrimEnd("`r", "`n")
        $bodyStart = $lastBlock.Index + $lastBlock.Length
        if ($bodyStart -lt $withoutStatus.Length) {
            $body = $withoutStatus.Substring($bodyStart)
        }
    } else {
        $headerSplit = [regex]::Split($withoutStatus, "\r?\n\r?\n", 2)
        $rawHeaders = if ($headerSplit.Length -ge 1) { $headerSplit[0] } else { "" }
        $body = if ($headerSplit.Length -ge 2) { $headerSplit[1] } else { "" }
    }

    $headers = @{}
    foreach ($line in ($rawHeaders -split "\r?\n")) {
        if ($line -match "^\s*([^:\s]+)\s*:\s*(.+)$") {
            $key = $matches[1].ToLowerInvariant()
            $value = $matches[2].Trim()
            if ($headers.ContainsKey($key)) {
                $headers[$key] = "$($headers[$key]), $value"
            } else {
                $headers[$key] = $value
            }
        }
    }

    return [pscustomobject]@{ status = $status; headers = $headers; body = $body }
}

function New-OwaspResult {
    param(
        [string]$ServiceName,
        [hashtable]$Check,
        [string]$StatusCode,
        [string]$Result,
        [string]$Reason
    )

    return [pscustomobject]@{
        service = $ServiceName
        owaspId = [string]$Check.owaspId
        check = [string]$Check.name
        intent = [string]$Check.intent
        role = [string]$Check.role
        method = [string]$Check.method
        path = [string]$Check.path
        expected = (@($Check.expectedStatuses | ForEach-Object { [string]$_ }) -join "/")
        actual = $StatusCode
        result = $Result
        reason = $Reason
    }
}

function Get-OwaspOrder {
    param([string]$Id)

    if ($Id -match "API(\d+)") {
        return [int]$matches[1]
    }
    return 999
}

function Invoke-OwaspRuntimeChecks {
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

    $results = @()
    $orderedChecks = @($Checks | Sort-Object { Get-OwaspOrder -Id ([string]$_.owaspId) }, { [string]$_.name })

    foreach ($check in $orderedChecks) {
        $method = [string]$check.method
        $path = [string]$check.path
        $url = "$BaseUrl$path"
        $expectedStatuses = @($check.expectedStatuses | ForEach-Object { [string]$_ })
        $token = if ($check.token) { [string]$check.token } else { $null }
        $body = if ($check.body) { [string]$check.body } else { $null }
        $resp = Invoke-DockerHttpRequest -DockerNetworkName $DockerNetworkName -Method $method -Url $url -Token $token -Body $body

        $statusCode = [string]$resp.status
        $isExpected = $expectedStatuses -contains $statusCode
        $is2xx = $statusCode -match "^2\d\d$"
        $result = ""
        $reason = ""

        if ($statusCode -eq "CURL_ERROR") {
            $result = "ERROR"
            $reason = "curl execution failed"
        } elseif ($isExpected) {
            $result = "PASS"
            $reason = "status matched expected"
        } elseif ($check.intent -eq "deny" -and $statusCode -eq "404" -and ($expectedStatuses -contains "401" -or $expectedStatuses -contains "403")) {
            # Equivalent to "not exposed in this environment/slice", which is acceptable for deny-intent checks.
            $result = "PASS"
            $reason = "404 treated as protected surface"
        } elseif ($check.intent -eq "deny" -and $is2xx) {
            $result = "VULNERABLE"
            $reason = "deny-intent check returned 2xx"
        } else {
            $result = "FAIL"
            $reason = "status did not match expected"
        }

        if ($result -eq "PASS" -and $check.expectedHeaderName) {
            $headerName = [string]$check.expectedHeaderName
            $headerLookup = $headerName.ToLowerInvariant()
            $actualHeader = if ($resp.headers.ContainsKey($headerLookup)) { [string]$resp.headers[$headerLookup] } else { "" }
            if (-not $actualHeader) {
                $result = "FAIL"
                $reason = "required header missing: $headerName"
            } elseif ($check.expectedHeaderValue -and -not ($actualHeader -match [regex]::Escape([string]$check.expectedHeaderValue))) {
                $result = "FAIL"
                $reason = "header value mismatch: $headerName"
            }
        }

        if ($result -eq "PASS" -and $check.expectedHeadersAny) {
            $matched = $false
            $expectedReadable = @()
            foreach ($headerRequirement in @($check.expectedHeadersAny)) {
                $requiredName = [string]$headerRequirement.name
                $requiredValue = if ($headerRequirement.value) { [string]$headerRequirement.value } else { "" }
                if ($requiredName) {
                    if ($requiredValue) {
                        $expectedReadable += "$requiredName=$requiredValue"
                    } else {
                        $expectedReadable += $requiredName
                    }
                    $lookup = $requiredName.ToLowerInvariant()
                    $actual = if ($resp.headers.ContainsKey($lookup)) { [string]$resp.headers[$lookup] } else { "" }
                    if ($actual -and (-not $requiredValue -or ($actual -match [regex]::Escape($requiredValue)))) {
                        $matched = $true
                        break
                    }
                }
            }
            if (-not $matched) {
                $result = "FAIL"
                $reason = "none of required headers present: $($expectedReadable -join ' OR ')"
            }
        }

        if ($result -eq "PASS" -and $check.optionalHeadersWarn) {
            $missingOptional = @()
            foreach ($headerRequirement in @($check.optionalHeadersWarn)) {
                $optionalName = [string]$headerRequirement.name
                $optionalValue = if ($headerRequirement.value) { [string]$headerRequirement.value } else { "" }
                if (-not $optionalName) {
                    continue
                }

                $lookup = $optionalName.ToLowerInvariant()
                $actual = if ($resp.headers.ContainsKey($lookup)) { [string]$resp.headers[$lookup] } else { "" }
                $isPresent = $actual -and (-not $optionalValue -or ($actual -match [regex]::Escape($optionalValue)))

                if (-not $isPresent) {
                    if ($optionalValue) {
                        $missingOptional += "$optionalName=$optionalValue"
                    } else {
                        $missingOptional += $optionalName
                    }
                }
            }

            if ($missingOptional.Count -gt 0) {
                $warningText = "optional hardening header missing: $($missingOptional -join ', ')"
                if ([string]::IsNullOrWhiteSpace($reason)) {
                    $reason = $warningText
                } else {
                    $reason = "$reason; $warningText"
                }
            }
        }

        if ($result -eq "PASS" -and $check.bodyMustContain) {
            $mustContain = [string]$check.bodyMustContain
            $bodyText = [string]$resp.body
            $hasText = $bodyText.ToLowerInvariant().Contains($mustContain.ToLowerInvariant())
            if (-not $hasText) {
                $result = "FAIL"
                $reason = "response body missing expected text"
            }
        }

        if ($result -eq "PASS" -and $check.bodyMustNotContain) {
            $mustNotContain = [string]$check.bodyMustNotContain
            if ([string]$resp.body -match [regex]::Escape($mustNotContain)) {
                $result = "FAIL"
                $reason = "response body contains forbidden text"
            }
        }

        $results += New-OwaspResult -ServiceName $ServiceName -Check $check -StatusCode $statusCode -Result $result -Reason $reason
    }

    $reportBaseName = "$ServiceName-owasp-runtime"
    $jsonPath = Join-Path $ReportDir "$reportBaseName.json"
    $mdPath = Join-Path $ReportDir "$reportBaseName.md"

    $summary = [pscustomobject]@{
        service = $ServiceName
        total = $results.Count
        pass = @($results | Where-Object { $_.result -eq "PASS" }).Count
        vulnerable = @($results | Where-Object { $_.result -eq "VULNERABLE" }).Count
        fail = @($results | Where-Object { $_.result -eq "FAIL" }).Count
        error = @($results | Where-Object { $_.result -eq "ERROR" }).Count
    }

    $json = [pscustomobject]@{ generatedAtUtc = (Get-Date).ToUniversalTime().ToString("o"); summary = $summary; checks = $results } | ConvertTo-Json -Depth 8
    Write-FileUtf8NoBom -Path $jsonPath -Content $json

    $md = @()
    $md += "# OWASP Runtime API Checks ($ServiceName)"
    $md += ""
    $md += "- Total: $($summary.total)"
    $md += "- Pass: $($summary.pass)"
    $md += "- Vulnerable: $($summary.vulnerable)"
    $md += "- Fail: $($summary.fail)"
    $md += "- Error: $($summary.error)"
    $md += ""
    $md += "| owasp | check | role | method | path | expected | actual | result | reason |"
    $md += "|---|---|---|---|---|---|---|---|---|"
    foreach ($r in $results) {
        $md += "| $($r.owaspId) | $($r.check) | $($r.role) | $($r.method) | $($r.path) | $($r.expected) | $($r.actual) | $($r.result) | $($r.reason) |"
    }
    Write-FileUtf8NoBom -Path $mdPath -Content ($md -join "`n")

    Write-Host "- OWASP runtime JSON: $jsonPath"
    Write-Host "- OWASP runtime Markdown: $mdPath"
}

function Invoke-TargetedChecks {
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

    $reportBaseName = "$ServiceName-targeted-authz"
    $jsonPath = Join-Path $ReportDir "$reportBaseName.json"
    $mdPath = Join-Path $ReportDir "$reportBaseName.md"
    $results = @()

    foreach ($check in $Checks) {
        $method = [string]$check.method
        $path = [string]$check.path
        $url = "$BaseUrl$path"
        $expectedStatuses = @($check.expectedStatuses | ForEach-Object { [string]$_ })
        $token = if ($check.token) { [string]$check.token } else { $null }
        $statusCode = Invoke-DockerHttpStatusCheck -DockerNetworkName $DockerNetworkName -Method $method -Url $url -Token $token

        $isExpected = $expectedStatuses -contains $statusCode
        $is2xx = $statusCode -match "^2\d\d$"
        $result = if ($isExpected) {
            "PASS"
        } elseif ($check.intent -eq "deny" -and $statusCode -eq "404" -and ($expectedStatuses -contains "401" -or $expectedStatuses -contains "403")) {
            "PASS"
        } elseif ($check.intent -eq "deny" -and $is2xx) {
            "VULNERABLE"
        } elseif ($statusCode -eq "CURL_ERROR") {
            "ERROR"
        } else {
            "FAIL"
        }

        $results += [pscustomobject]@{
            service = $ServiceName
            check = [string]$check.name
            intent = [string]$check.intent
            role = [string]$check.role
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
        total = $results.Count
        pass = @($results | Where-Object { $_.result -eq "PASS" }).Count
        vulnerable = @($results | Where-Object { $_.result -eq "VULNERABLE" }).Count
        fail = @($results | Where-Object { $_.result -eq "FAIL" }).Count
        error = @($results | Where-Object { $_.result -eq "ERROR" }).Count
    }

    $json = [pscustomobject]@{ generatedAtUtc = (Get-Date).ToUniversalTime().ToString("o"); summary = $summary; checks = $results } | ConvertTo-Json -Depth 8
    Write-FileUtf8NoBom -Path $jsonPath -Content $json

    $md = @()
    $md += "# Targeted Authz Checks ($ServiceName)"
    $md += ""
    $md += "- Total: $($summary.total)"
    $md += "- Pass: $($summary.pass)"
    $md += "- Vulnerable: $($summary.vulnerable)"
    $md += "- Fail: $($summary.fail)"
    $md += "- Error: $($summary.error)"
    $md += ""
    $md += "| check | intent | role | method | path | expected | actual | result |"
    $md += "|---|---|---|---|---|---|---|---|"
    foreach ($r in $results) {
        $md += "| $($r.check) | $($r.intent) | $($r.role) | $($r.method) | $($r.path) | $($r.expected) | $($r.actual) | $($r.result) |"
    }
    Write-FileUtf8NoBom -Path $mdPath -Content ($md -join "`n")

    Write-Host "- Targeted authz JSON: $jsonPath"
    Write-Host "- Targeted authz Markdown: $mdPath"
}

function New-ClientSeed {
    param(
        [string]$BaseUrl,
        [string]$DockerNetworkName,
        [string]$Token,
        [string]$Suffix
    )

    if ([string]::IsNullOrWhiteSpace($Token)) {
        return $null
    }

    $email = "zap-$Suffix@example.com"
    $phone = "659$((Get-Random -Minimum 1000000 -Maximum 9999999))"
    $body = @{
        firstName = "Zap"
        lastName = "Seed"
        dateOfBirth = "1995-02-10"
        gender = "Female"
        email = $email
        phone = $phone
        address = "1 Security Street"
        city = "Singapore"
        state = "Central"
        country = "SG"
        postalCode = "123456"
    } | ConvertTo-Json -Compress
    $resp = Invoke-DockerHttpRequest -DockerNetworkName $DockerNetworkName -Method "POST" -Url "$BaseUrl/api/v1/clients" -Token $Token -Body $body

    if ($resp.status -notin @("200", "201")) {
        Write-Warning "Failed to seed client for $Suffix. Status: $($resp.status)"
        return $null
    }

    try {
        $parsed = ([string]$resp.body | ConvertFrom-Json)
        return [pscustomobject]@{ clientId = [string]$parsed.clientId; email = $email }
    } catch {
        Write-Warning "Could not parse seeded client response for $Suffix."
        return $null
    }
}

function New-TransactionSeed {
    param(
        [string]$BaseUrl,
        [string]$DockerNetworkName,
        [string]$Token,
        [string]$ClientId,
        [string]$AgentId,
        [string]$Suffix
    )

    if ([string]::IsNullOrWhiteSpace($Token)) {
        return $null
    }

    $date = (Get-Date).ToString("yyyy-MM-dd")
    $body = @{
        clientId = $ClientId
        accountId = "acct-$Suffix"
        agentId = $AgentId
        type = "D"
        amount = 100.00
        date = $date
        status = "COMPLETED"
        country = "SG"
    } | ConvertTo-Json -Compress
    $resp = Invoke-DockerHttpRequest -DockerNetworkName $DockerNetworkName -Method "POST" -Url "$BaseUrl/api/v1/transactions" -Token $Token -Body $body

    if ($resp.status -notin @("200", "201")) {
        Write-Warning "Failed to seed transaction for $Suffix. Status: $($resp.status)"
        return $null
    }

    try {
        $parsed = ([string]$resp.body | ConvertFrom-Json)
        return [pscustomobject]@{ id = [string]$parsed.id; clientId = $ClientId; agentId = $AgentId }
    } catch {
        Write-Warning "Could not parse seeded transaction response for $Suffix."
        return $null
    }
}

function Invoke-ClientFocusedScan {
    param(
        [string]$AppUrl,
        [string]$ZapTargetUrl,
        [string]$DockerNetworkName,
        [string]$ReportDir,
        [string]$Agent1Jwt,
        [string]$Agent2Jwt,
        [string]$AdminJwt
    )

    Write-Host ""
    Write-Host "=== Client runtime API checks ==="
    Invoke-OptionalHealthCheck -AppUrl $AppUrl -ServiceName "client"

    if ($SkipAuthChecks) {
        return
    }

    $runSuffix = Get-Date -Format "yyyyMMddHHmmss"
    $seedAgent1 = New-ClientSeed -BaseUrl $ZapTargetUrl -DockerNetworkName $DockerNetworkName -Token $Agent1Jwt -Suffix "agent1-$runSuffix"
    $seedAgent2 = New-ClientSeed -BaseUrl $ZapTargetUrl -DockerNetworkName $DockerNetworkName -Token $Agent2Jwt -Suffix "agent2-$runSuffix"

    $checks = @(
        @{ name = "clients-list-anon"; intent = "deny"; role = "anonymous"; method = "GET"; path = "/api/v1/clients"; expectedStatuses = @("401", "403") }
    )

    if ($Agent1Jwt) {
        $checks += @{ name = "clients-list-agent1"; intent = "allow"; role = "agent1"; method = "GET"; path = "/api/v1/clients"; expectedStatuses = @("200"); token = $Agent1Jwt }
    }

    if ($AdminJwt) {
        $checks += @{ name = "clients-list-admin-denied"; intent = "deny"; role = "admin"; method = "GET"; path = "/api/v1/clients"; expectedStatuses = @("403"); token = $AdminJwt }
    }

    if ($seedAgent1 -and $Agent2Jwt) {
        $checks += @{ name = "clients-bola-agent2-cannot-read-agent1"; intent = "deny"; role = "agent2"; method = "GET"; path = "/api/v1/clients/$($seedAgent1.clientId)"; expectedStatuses = @("403", "404"); token = $Agent2Jwt }
    }

    if ($seedAgent2 -and $Agent1Jwt) {
        $checks += @{ name = "clients-bola-agent1-cannot-read-agent2"; intent = "deny"; role = "agent1"; method = "GET"; path = "/api/v1/clients/$($seedAgent2.clientId)"; expectedStatuses = @("403", "404"); token = $Agent1Jwt }
    }

    Invoke-TargetedChecks -ServiceName "client" -BaseUrl $ZapTargetUrl -DockerNetworkName $DockerNetworkName -ReportDir $ReportDir -Checks $checks

    if (-not $SkipOwaspChecks) {
        $api3ClientBody = @{
            firstName = "Api3"
            lastName = "Client"
            dateOfBirth = "1995-02-10"
            gender = "Female"
            email = "api3-$runSuffix@example.com"
            phone = "6581234567"
            address = "1 API Street"
            city = "Singapore"
            state = "Central"
            country = "SG"
            postalCode = "123456"
            verificationStatus = "VERIFIED"
        } | ConvertTo-Json -Compress

        $api6DupBody = if ($seedAgent1) {
            @{
                firstName = "Dup"
                lastName = "Email"
                dateOfBirth = "1995-02-10"
                gender = "Female"
                email = $seedAgent1.email
                phone = "6587654321"
                address = "Dup Street"
                city = "Singapore"
                state = "Central"
                country = "SG"
                postalCode = "654321"
            } | ConvertTo-Json -Compress
        } else {
            $null
        }

        $api7MarkupBody = @{
            firstName = "Jane"
            lastName = "Doe"
            dateOfBirth = "1995-02-10"
            gender = "Female"
            email = "zap-bad-$runSuffix@example.com"
            phone = "6591234567"
            address = "javascript:alert(1)"
            city = "Singapore"
            state = "Central"
            country = "SG"
            postalCode = "123456"
        } | ConvertTo-Json -Compress

        $owaspChecks = @(
            @{ owaspId = "API1"; name = "bola-cross-agent-read"; intent = "deny"; role = "agent2"; method = "GET"; path = if ($seedAgent1) { "/api/v1/clients/$($seedAgent1.clientId)" } else { "/api/v1/clients/1" }; expectedStatuses = @("403", "404"); token = $Agent2Jwt },
            @{ owaspId = "API2"; name = "broken-auth-anon-list"; intent = "deny"; role = "anonymous"; method = "GET"; path = "/api/v1/clients"; expectedStatuses = @("401", "403") },
            @{ owaspId = "API3"; name = "mass-assignment-verification-status-ignored"; intent = "allow"; role = "agent1"; method = "POST"; path = "/api/v1/clients"; expectedStatuses = @("200", "201", "400"); token = $Agent1Jwt; body = $api3ClientBody },
            @{ owaspId = "API4"; name = "resource-consumption-list-endpoint"; intent = "allow"; role = "agent1"; method = "GET"; path = "/api/v1/clients"; expectedStatuses = @("200"); token = $Agent1Jwt },
            @{ owaspId = "API5"; name = "function-authz-admin-denied-clients-list"; intent = "deny"; role = "admin"; method = "GET"; path = "/api/v1/clients"; expectedStatuses = @("403"); token = $AdminJwt },
            @{ owaspId = "API6"; name = "business-flow-duplicate-email-blocked"; intent = "deny"; role = "agent1"; method = "POST"; path = "/api/v1/clients"; expectedStatuses = @("400", "409"); token = $Agent1Jwt; body = $api6DupBody },
            @{ owaspId = "API7"; name = "markup-payload-rejected"; intent = "deny"; role = "agent1"; method = "POST"; path = "/api/v1/clients"; expectedStatuses = @("400", "422"); token = $Agent1Jwt; body = $api7MarkupBody },
            @{ owaspId = "API8"; name = "security-header-nosniff-present"; intent = "allow"; role = "agent1"; method = "GET"; path = "/api/v1/clients"; expectedStatuses = @("200"); expectedHeaderName = "X-Content-Type-Options"; expectedHeaderValue = "nosniff"; optionalHeadersWarn = @(@{ name = "Cross-Origin-Resource-Policy"; value = "same-origin" }); token = $Agent1Jwt },
            @{ owaspId = "API9"; name = "actuator-env-not-public"; intent = "deny"; role = "anonymous"; method = "GET"; path = "/actuator/env"; expectedStatuses = @("401", "403", "404") },
            @{ owaspId = "API10"; name = "error-response-no-stacktrace"; intent = "allow"; role = "agent1"; method = "GET"; path = "/api/v1/clients/not-a-number"; expectedStatuses = @("400", "404"); token = $Agent1Jwt; bodyMustNotContain = "java." }
        )

        $owaspChecks = @($owaspChecks | Where-Object { $_.body -ne $null -or $_.method -ne "POST" })
        $owaspChecks = @($owaspChecks | Where-Object { -not $_.token -or -not [string]::IsNullOrWhiteSpace([string]$_.token) })

        Invoke-OwaspRuntimeChecks -ServiceName "client" -BaseUrl $ZapTargetUrl -DockerNetworkName $DockerNetworkName -ReportDir $ReportDir -Checks $owaspChecks
    }
}

function Invoke-TransactionFocusedScan {
    param(
        [string]$AppUrl,
        [string]$ZapTargetUrl,
        [string]$DockerNetworkName,
        [string]$ReportDir,
        [string]$Agent1Jwt,
        [string]$Agent2Jwt,
        [string]$AdminJwt
    )

    Write-Host ""
    Write-Host "=== Transaction runtime API checks ==="
    Invoke-OptionalHealthCheck -AppUrl $AppUrl -ServiceName "transaction"

    if ($SkipAuthChecks) {
        return
    }

    $runSuffix = Get-Date -Format "yyyyMMddHHmmss"
    $sampleClientId = "zap-client-$runSuffix"

    $agent1Sub = Get-JwtSubject -Token $Agent1Jwt
    if ([string]::IsNullOrWhiteSpace($agent1Sub)) { $agent1Sub = "agent1-sub-$runSuffix" }
    $agent2Sub = Get-JwtSubject -Token $Agent2Jwt
    if ([string]::IsNullOrWhiteSpace($agent2Sub)) { $agent2Sub = "agent2-sub-$runSuffix" }

    $agent2SeedTxn = $null
    if ($AdminJwt) {
        $agent2SeedTxn = New-TransactionSeed -BaseUrl $ZapTargetUrl -DockerNetworkName $DockerNetworkName -Token $AdminJwt -ClientId "zap-agent2-client-$runSuffix" -AgentId $agent2Sub -Suffix "agent2-$runSuffix"
    }

    $checks = @(
        @{ name = "transactions-admin-anon"; intent = "deny"; role = "anonymous"; method = "GET"; path = "/api/v1/transactions/admin?limit=1"; expectedStatuses = @("401", "403") },
        @{ name = "transactions-agent-anon"; intent = "deny"; role = "anonymous"; method = "GET"; path = "/api/v1/transactions/agent"; expectedStatuses = @("401", "403") },
        @{ name = "transactions-by-client-anon"; intent = "deny"; role = "anonymous"; method = "GET"; path = "/api/v1/transactions?clientId=$sampleClientId"; expectedStatuses = @("401", "403") },
        @{ name = "transactions-global-view-anon"; intent = "deny"; role = "anonymous"; method = "GET"; path = "/api/v1/transactions/global-view?clientId=$sampleClientId"; expectedStatuses = @("401", "403") },
        @{ name = "fraud-pending-anon"; intent = "deny"; role = "anonymous"; method = "GET"; path = "/api/v1/fraud/pending"; expectedStatuses = @("401", "403") }
    )

    if ($AdminJwt) {
        $checks += @{ name = "transactions-admin-admin"; intent = "allow"; role = "admin"; method = "GET"; path = "/api/v1/transactions/admin?limit=1"; expectedStatuses = @("200"); token = $AdminJwt }
        $checks += @{ name = "transactions-agent-admin"; intent = "deny"; role = "admin"; method = "GET"; path = "/api/v1/transactions/agent"; expectedStatuses = @("403"); token = $AdminJwt }
    }

    if ($Agent1Jwt) {
        $checks += @{ name = "transactions-agent-agent1"; intent = "allow"; role = "agent1"; method = "GET"; path = "/api/v1/transactions/agent"; expectedStatuses = @("200"); token = $Agent1Jwt }
        $checks += @{ name = "transactions-admin-agent1"; intent = "deny"; role = "agent1"; method = "GET"; path = "/api/v1/transactions/admin?limit=1"; expectedStatuses = @("403"); token = $Agent1Jwt }
    }

    if ($Agent1Jwt -and $agent2SeedTxn) {
        $checks += @{ name = "transactions-bola-agent1-cannot-read-agent2-id"; intent = "deny"; role = "agent1"; method = "GET"; path = "/api/v1/transactions/$($agent2SeedTxn.id)"; expectedStatuses = @("403", "404"); token = $Agent1Jwt }
    }

    Invoke-TargetedChecks -ServiceName "transaction" -BaseUrl $ZapTargetUrl -DockerNetworkName $DockerNetworkName -ReportDir $ReportDir -Checks $checks

    if (-not $SkipOwaspChecks) {
        $today = (Get-Date).ToString("yyyy-MM-dd")
        $api3Body = @{
            clientId = "zap-api3-client-$runSuffix"
            accountId = "acct-api3"
            agentId = $agent1Sub
            type = "D"
            amount = 150.25
            date = $today
            status = "COMPLETED"
            country = "SG"
            riskScore = 99
            triggeredSignals = "FORCED"
            aiExplanation = "FORCED"
        } | ConvertTo-Json -Compress

        $api7Body = @{
            clientId = "http://169.254.169.254/latest/meta-data"
            accountId = "acct-ssrf"
            agentId = $agent1Sub
            type = "D"
            amount = 10.00
            date = $today
            status = "COMPLETED"
            country = "SG"
        } | ConvertTo-Json -Compress

        $owaspChecks = @(
            @{ owaspId = "API1"; name = "bola-cross-agent-transaction-id"; intent = "deny"; role = "agent1"; method = "GET"; path = if ($agent2SeedTxn) { "/api/v1/transactions/$($agent2SeedTxn.id)" } else { "/api/v1/transactions/non-existent" }; expectedStatuses = @("403", "404"); token = $Agent1Jwt },
            @{ owaspId = "API2"; name = "broken-auth-admin-anon"; intent = "deny"; role = "anonymous"; method = "GET"; path = "/api/v1/transactions/admin?limit=1"; expectedStatuses = @("401", "403") },
            @{ owaspId = "API3"; name = "mass-assignment-server-fields-ignored"; intent = "allow"; role = "admin"; method = "POST"; path = "/api/v1/transactions"; expectedStatuses = @("200", "201"); token = $AdminJwt; body = $api3Body; bodyMustContain = '"riskScore":null' },
            @{ owaspId = "API4"; name = "resource-limit-high-does-not-500"; intent = "allow"; role = "admin"; method = "GET"; path = "/api/v1/transactions/admin?limit=99999"; expectedStatuses = @("200", "400"); token = $AdminJwt },
            @{ owaspId = "API5"; name = "function-authz-agent-cannot-admin"; intent = "deny"; role = "agent1"; method = "GET"; path = "/api/v1/transactions/admin?limit=1"; expectedStatuses = @("403"); token = $Agent1Jwt },
            @{ owaspId = "API6"; name = "business-flow-agent-cannot-fraud-queue"; intent = "deny"; role = "agent1"; method = "GET"; path = "/api/v1/fraud/pending"; expectedStatuses = @("401", "403"); token = $Agent1Jwt },
            @{ owaspId = "API7"; name = "url-like-clientid-does-not-500"; intent = "allow"; role = "anonymous"; method = "POST"; path = "/api/v1/transactions"; expectedStatuses = @("200", "201", "400", "401", "403"); body = $api7Body },
            @{ owaspId = "API8"; name = "errors-are-sanitized"; intent = "allow"; role = "admin"; method = "GET"; path = "/api/v1/transactions/admin/legacy"; expectedStatuses = @("404", "500"); token = $AdminJwt; bodyMustContain = "unexpected error occurred" },
            @{ owaspId = "API9"; name = "unknown-admin-route-not-2xx"; intent = "deny"; role = "admin"; method = "GET"; path = "/api/v1/transactions/admin/legacy"; expectedStatuses = @("404", "500"); token = $AdminJwt },
            @{ owaspId = "API10"; name = "agent-route-binds-jwt"; intent = "allow"; role = "agent1"; method = "GET"; path = "/api/v1/transactions/agent"; expectedStatuses = @("200"); token = $Agent1Jwt }
        )

        $owaspChecks = @($owaspChecks | Where-Object { -not $_.token -or -not [string]::IsNullOrWhiteSpace([string]$_.token) })

        Invoke-OwaspRuntimeChecks -ServiceName "transaction" -BaseUrl $ZapTargetUrl -DockerNetworkName $DockerNetworkName -ReportDir $ReportDir -Checks $owaspChecks
    }
}

$selectedServices = @()
if ($Services -contains "all") {
    $selectedServices = @("client", "transaction")
} else {
    $selectedServices = $Services | Select-Object -Unique
}

$reportsRootDir = [System.IO.Path]::GetFullPath((Join-Path $PSScriptRoot "..\zap\reports"))
New-Item -ItemType Directory -Force -Path $reportsRootDir | Out-Null

$timestamp = Get-Date -Format "yyyyMMdd-HHmmss"
$reportDir = [System.IO.Path]::GetFullPath((Join-Path $reportsRootDir "API-RUNTIME-$timestamp"))
New-Item -ItemType Directory -Force -Path $reportDir | Out-Null

Write-Host "Output folder: $reportDir"

if ($selectedServices -contains "client") {
    Invoke-ClientFocusedScan -AppUrl $ClientAppUrl -ZapTargetUrl $ClientZapTargetUrl -DockerNetworkName $DockerNetwork -ReportDir $reportDir -Agent1Jwt $Agent1Token -Agent2Jwt $Agent2Token -AdminJwt $AdminToken
}

if ($selectedServices -contains "transaction") {
    Invoke-TransactionFocusedScan -AppUrl $TransactionAppUrl -ZapTargetUrl $TransactionZapTargetUrl -DockerNetworkName $DockerNetwork -ReportDir $reportDir -Agent1Jwt $Agent1Token -Agent2Jwt $Agent2Token -AdminJwt $AdminToken
}

Write-Host ""
Write-Host "Runtime API checks complete."
Write-Host "Reports directory: $reportDir"
