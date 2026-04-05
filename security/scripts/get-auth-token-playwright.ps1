param(
    [ValidateSet("agent", "agent1", "agent2", "admin", "custom")]
    [string]$Role = "agent1",

    [string]$LoginUrl = "http://localhost:5173/login",
    [string]$EnvVarName,

    [string]$Username,
    [string]$Password,

    [switch]$Headed,
    [int]$TimeoutSeconds = 180,
    [switch]$InstallIfMissing,
    [switch]$PersistUser,
    [switch]$ShowJson
)

$ErrorActionPreference = "Stop"
$SecurityDir = [System.IO.Path]::GetFullPath((Join-Path $PSScriptRoot ".."))

if (-not $EnvVarName) {
    switch ($Role) {
        "agent" { $EnvVarName = "AGENT_TOKEN" }
        "agent1" { $EnvVarName = "AGENT1_TOKEN" }
        "agent2" { $EnvVarName = "AGENT2_TOKEN" }
        "admin" { $EnvVarName = "ADMIN_TOKEN" }
        default { throw "Provide -EnvVarName when -Role custom is used." }
    }
}

function Test-PlaywrightInstalled {
    Push-Location $SecurityDir
    try {
        node -e "import('playwright').then(()=>process.exit(0)).catch(()=>process.exit(1))" | Out-Null
        return ($LASTEXITCODE -eq 0)
    } finally {
        Pop-Location
    }
}

function Ensure-PlaywrightInstalled {
    if (Test-PlaywrightInstalled) {
        return
    }

    if (-not $InstallIfMissing) {
        throw "Playwright is not installed in security. Re-run with -InstallIfMissing or install manually: Push-Location security; npm install; npx playwright install chromium; Pop-Location"
    }

    Write-Host "Installing Playwright in security ..."
    Push-Location $SecurityDir
    try {
        npm install
        npx playwright install chromium
    } finally {
        Pop-Location
    }
}

Ensure-PlaywrightInstalled

$scriptPath = Join-Path $PSScriptRoot "get-token-playwright.mjs"
$scriptPath = [System.IO.Path]::GetFullPath($scriptPath)

$nodeArgs = @(
    $scriptPath,
    "--login-url", $LoginUrl,
    "--timeout-ms", ([string]($TimeoutSeconds * 1000))
)

if ($Headed) {
    $nodeArgs += "--headed"
}

if ($Username) {
    $nodeArgs += @("--username", $Username)
}

if ($Password) {
    $nodeArgs += @("--password", $Password)
}

$raw = node @nodeArgs
if ($LASTEXITCODE -ne 0) {
    throw "Playwright token capture failed."
}

$result = $raw | ConvertFrom-Json
if (-not $result.token) {
    throw "No token was captured from localStorage."
}

Set-Item -Path "Env:$EnvVarName" -Value ([string]$result.token)
if ($PersistUser) {
    [Environment]::SetEnvironmentVariable($EnvVarName, [string]$result.token, "User")
}

Write-Host "Captured token from storage key '$($result.storageKey)' and set Env:$EnvVarName in this shell."
Write-Host "Current URL after capture: $($result.currentUrl)"

if ($ShowJson) {
    $result | ConvertTo-Json -Depth 6
}
