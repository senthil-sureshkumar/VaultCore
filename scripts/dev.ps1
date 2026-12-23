# One command to run VaultCore locally:  powershell -ExecutionPolicy Bypass -File scripts\dev.ps1
#
#   1. makes sure Docker is up (see start-docker.ps1 if its engine will not start)
#   2. starts Postgres and Redis (docker compose)
#   3. opens the Spring Boot API   in its own window  -> http://localhost:8080
#   4. opens the React app         in its own window  -> http://localhost:5173
#
# The React dev server forwards /api/* to port 8080, so the browser only ever talks to localhost:5173.
#
# A local admin is created on first start so you can try deposits and the audit log. These are DEV-ONLY
# values (override with $env:ADMIN_EMAIL / $env:ADMIN_PASSWORD before running). Never reuse them anywhere real.

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot

$null = docker version --format '{{.Server.Version}}' 2>$null
if ($LASTEXITCODE -ne 0) {
    Write-Host 'Docker engine is not running. Run scripts\start-docker.ps1 first.' -ForegroundColor Yellow
    exit 1
}

Push-Location $root
try {
    # If 5432 / 6379 are already used (another project's database, say), pick free ports for VaultCore.
    function Test-PortFree([int]$port) {
        return -not (Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue)
    }
    # Already running from an earlier run? Reuse its ports instead of starting a second copy.
    function Get-ComposePort([string]$service, [int]$inner) {
        $mapped = docker compose port $service $inner 2>$null
        if ($LASTEXITCODE -eq 0 -and $mapped) { return [int](($mapped | Select-Object -First 1) -split ':')[-1] }
        return $null
    }
    $pgPort = Get-ComposePort 'postgres' 5432
    if (-not $pgPort) { $pgPort = 5432; while (-not (Test-PortFree $pgPort)) { $pgPort++ } }
    $redisPort = Get-ComposePort 'redis' 6379
    if (-not $redisPort) { $redisPort = 6379; while (-not (Test-PortFree $redisPort)) { $redisPort++ } }
    $env:POSTGRES_PORT = "$pgPort"; $env:REDIS_PORT = "$redisPort"
    $env:DB_URL = "jdbc:postgresql://localhost:$pgPort/vaultcore"
    if ($pgPort -ne 5432 -or $redisPort -ne 6379) {
        Write-Host "Default ports are busy; using Postgres on $pgPort and Redis on $redisPort."
    }

    docker compose up -d --wait
    if ($LASTEXITCODE -ne 0) { throw 'docker compose failed' }

    if (-not $env:ADMIN_EMAIL)    { $env:ADMIN_EMAIL    = 'admin@vaultcore.local' }
    if (-not $env:ADMIN_PASSWORD) { $env:ADMIN_PASSWORD = 'dev-admin-change-me-2026' }

    if (-not (Test-Path (Join-Path $root 'frontend\node_modules'))) {
        Write-Host 'Installing frontend packages (first run only)...'
        Push-Location (Join-Path $root 'frontend'); npm install; Pop-Location
    }

    Start-Process powershell -ArgumentList '-NoExit', '-Command', "Set-Location '$root'; mvn spring-boot:run"
    Start-Process powershell -ArgumentList '-NoExit', '-Command', "Set-Location '$root\frontend'; npm run dev"

    Write-Host ''
    Write-Host 'Open http://localhost:5173 once the API window says "Started VaultCoreApplication".'
    Write-Host "Admin sign-in (dev only): $env:ADMIN_EMAIL"
} finally {
    Pop-Location
}
