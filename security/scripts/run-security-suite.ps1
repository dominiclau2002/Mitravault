param(
    [ValidateSet("client", "transaction", "all")]
    [string[]]$Services = @("all"),

    [string]$EnvFile = "security/.env",
    [switch]$SkipTokenCapture,
    [switch]$SkipRuntimeChecks,
    [switch]$SkipZapAuth,
    [switch]$SkipZapFocused,
    [switch]$HeadedLogin,
    [int]$FocusedBaselineMinutes = 2,
    [int]$TokenMinValidityMinutes = 15
)

$ErrorActionPreference = "Stop"

function Import-EnvFile {
    param([string]$Path)

    if (-not (Test-Path $Path)) {
        Write-Warning "Env file not found: $Path"
        return
    }

    Get-Content $Path | ForEach-Object {
        if ($_ -match '^\s*#' -or $_ -match '^\s*$') { return }
        $k, $v = $_ -split '=', 2
        if ($k) {
            Set-Item -Path "Env:$($k.Trim())" -Value ($v.Trim())
        }
    }
}

function Capture-TokenForRole {
    param(
        [string]$Role,
        [string]$Username,
        [string]$Password,
        [switch]$Headed
    )

    if ([string]::IsNullOrWhiteSpace($Username) -or [string]::IsNullOrWhiteSpace($Password)) {
        throw "Missing credentials for role '$Role'."
    }

    $scriptParams = @{
        Role = $Role
        Username = $Username
        Password = $Password
        InstallIfMissing = $true
    }

    if ($Headed) {
        $scriptParams.Headed = $true
    }

    & "$PSScriptRoot/get-auth-token-playwright.ps1" @scriptParams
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

function Get-JwtExpiryUtc {
    param([string]$Token)

    if ([string]::IsNullOrWhiteSpace($Token)) {
        return $null
    }

    try {
        $parts = $Token.Split('.')
        if ($parts.Length -lt 2) {
            return $null
        }

        $payloadJson = ConvertFrom-Base64Url -Input $parts[1]
        $payload = $payloadJson | ConvertFrom-Json
        if (-not $payload.exp) {
            return $null
        }

        $epoch = [long]$payload.exp
        return [DateTimeOffset]::FromUnixTimeSeconds($epoch).UtcDateTime
    } catch {
        return $null
    }
}

function Test-TokenFreshEnough {
    param(
        [string]$Token,
        [int]$MinValidityMinutes
    )

    $expiry = Get-JwtExpiryUtc -Token $Token
    if (-not $expiry) {
        return $false
    }

    $cutoff = (Get-Date).ToUniversalTime().AddMinutes($MinValidityMinutes)
    return $expiry -gt $cutoff
}

function Ensure-RoleToken {
    param(
        [string]$Role,
        [string]$TokenEnvVar,
        [string]$Username,
        [string]$Password,
        [switch]$Headed,
        [int]$MinValidityMinutes
    )

    $existingToken = [Environment]::GetEnvironmentVariable($TokenEnvVar, "Process")
    if (Test-TokenFreshEnough -Token $existingToken -MinValidityMinutes $MinValidityMinutes) {
        $expiresUtc = Get-JwtExpiryUtc -Token $existingToken
        Write-Host "Using existing $TokenEnvVar (valid until $($expiresUtc.ToString("o")) UTC)."
        return
    }

    Write-Host "Refreshing $TokenEnvVar (missing/invalid/expiring within $MinValidityMinutes minutes)."
    Capture-TokenForRole -Role $Role -Username $Username -Password $Password -Headed:$Headed
}

Import-EnvFile -Path $EnvFile

if (-not $SkipTokenCapture) {
    Ensure-RoleToken -Role "agent1" -TokenEnvVar "AGENT1_TOKEN" -Username $env:AGENT1_USERNAME -Password $env:AGENT1_PASSWORD -Headed:$HeadedLogin -MinValidityMinutes $TokenMinValidityMinutes
    Ensure-RoleToken -Role "agent2" -TokenEnvVar "AGENT2_TOKEN" -Username $env:AGENT2_USERNAME -Password $env:AGENT2_PASSWORD -Headed:$HeadedLogin -MinValidityMinutes $TokenMinValidityMinutes
    Ensure-RoleToken -Role "admin" -TokenEnvVar "ADMIN_TOKEN" -Username $env:ADMIN_USERNAME -Password $env:ADMIN_PASSWORD -Headed:$HeadedLogin -MinValidityMinutes $TokenMinValidityMinutes
}

# Backward compatibility for scripts that still reference AGENT_TOKEN.
if (-not [string]::IsNullOrWhiteSpace($env:AGENT1_TOKEN)) {
    Set-Item -Path "Env:AGENT_TOKEN" -Value $env:AGENT1_TOKEN
}

if (-not $SkipRuntimeChecks) {
    & "$PSScriptRoot/run-api-runtime-checks.ps1" `
        -Services $Services `
        -Agent1Token $env:AGENT1_TOKEN `
        -Agent2Token $env:AGENT2_TOKEN `
        -AdminToken $env:ADMIN_TOKEN
}

if (-not $SkipZapAuth) {
    & "$PSScriptRoot/run-zap-auth.ps1" `
        -Services $Services `
        -AgentToken $env:AGENT1_TOKEN `
        -AdminToken $env:ADMIN_TOKEN
}

if (-not $SkipZapFocused) {
    & "$PSScriptRoot/run-zap-focused.ps1" `
        -Services $Services `
        -BaselineMinutes $FocusedBaselineMinutes
}

Write-Host ""
Write-Host "Security script suite complete."
