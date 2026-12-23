# Starts Docker Desktop on machines where it leaves a stale "sailor-ingest.sock" behind and then
# refuses to start ("initializing Ingest server ... The file cannot be accessed by the system").
#
# What it does: if Docker is not running, it renames the folders that hold the stale socket files
# (nothing is deleted; Docker recreates them), starts Docker Desktop and waits for the engine.
#
# Usage:  powershell -ExecutionPolicy Bypass -File scripts\start-docker.ps1

$ErrorActionPreference = 'Stop'

function Test-DockerEngine {
    # "Engine not running" is an expected answer here, not an error: don't let Stop abort the script.
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $null = docker version --format '{{.Server.Version}}' 2>$null
        return ($LASTEXITCODE -eq 0)
    } finally {
        $ErrorActionPreference = $previous
    }
}

if (Test-DockerEngine) {
    Write-Host 'Docker engine is already running.'
    exit 0
}

# Only touch the socket folders when Docker Desktop is not running, otherwise we would break a live engine.
$running = Get-Process -Name 'Docker Desktop', 'com.docker.backend' -ErrorAction SilentlyContinue
if ($running) {
    Write-Host 'Docker Desktop is open but its engine is down; closing it first.'
    $running | Stop-Process -Force
    Start-Sleep -Seconds 3
}

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
foreach ($folder in @("$env:LOCALAPPDATA\Docker\run", "$env:LOCALAPPDATA\docker-secrets-engine")) {
    if (Test-Path -LiteralPath $folder) {
        $name = (Split-Path $folder -Leaf) + ".old-$stamp"
        Rename-Item -LiteralPath $folder -NewName $name
        Write-Host "Moved aside: $folder -> $name"
    }
}

Start-Process "C:\Program Files\Docker\Docker\Docker Desktop.exe"
Write-Host 'Starting Docker Desktop, waiting for the engine (up to 3 minutes)...'
for ($i = 1; $i -le 36; $i++) {
    Start-Sleep -Seconds 5
    if (Test-DockerEngine) {
        Write-Host "Docker engine is up after $($i * 5) seconds."
        exit 0
    }
}
Write-Error 'Docker did not start. Open Docker Desktop and read the error dialog.'
