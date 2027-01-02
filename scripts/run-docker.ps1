# Starts the published Tower Defense optimizer image with the Timefold Enterprise license mounted read-only.
# PowerShell version of run-docker.sh for Windows (Windows PowerShell 5.1 and PowerShell 7), Docker Desktop running.
#
# Usage:   powershell -ExecutionPolicy Bypass -File scripts\run-docker.ps1 [-License C:\path\timefold-license.pem]
#                      [-Port 8081] [-Tag 1.5.0] [-Name td-optimizer]
# Env:     PORT, TAG, TD_NAME, TIMEFOLD_LICENSE_PATH (used when the matching parameter is not given)
#
# The license is looked up in this order: -License, $env:TIMEFOLD_LICENSE_PATH, $HOME\timefold-license.pem. Its
# content is never read or printed; the file is only mounted. Without a license the server still starts (solving and
# battles work) but the score explanation is unavailable. If the host port is taken, the next free one is used.
# Stop and remove with:  docker rm -f td-optimizer
param(
  [string]$License = '',
  [int]$Port = 0,
  [string]$Tag = '',
  [string]$Name = ''
)
$ErrorActionPreference = 'Continue'

function Stop-WithError([string]$Message) {
  Write-Host "ERROR: $Message" -ForegroundColor Red
  exit 1
}
function Invoke-Docker {
  # Runs docker with the given arguments; returns @{ Code; Text } with stdout and stderr together.
  $text = (& docker @args 2>&1 | ForEach-Object { "$_" }) -join "`n"
  return @{ Code = $LASTEXITCODE; Text = $text }
}

if (-not $Tag) { $Tag = if ($env:TAG) { $env:TAG } else { '1.5.0' } }
if (-not $Name) { $Name = if ($env:TD_NAME) { $env:TD_NAME } else { 'td-optimizer' } }
if ($Port -le 0) { $Port = if ($env:PORT) { [int]$env:PORT } else { 8081 } }
$Image = "vladislavstemirjovs/tower-defense-optimizer:$Tag"
$Secret = '/run/secrets/timefold-license.pem'

if (-not (Get-Command docker -ErrorAction SilentlyContinue)) { Stop-WithError 'docker not found; install Docker Desktop' }
if ((Invoke-Docker info).Code -ne 0) { Stop-WithError 'the Docker daemon is not running; start Docker Desktop and retry' }

# --- 1. license ------------------------------------------------------------------------------------------------------
$lic = ''
if ($License) {
  # an explicit path must exist: do not silently fall back to another license
  if (-not (Test-Path -LiteralPath $License -PathType Leaf)) { Stop-WithError "license file '$License' not found" }
  $lic = (Resolve-Path -LiteralPath $License).Path
} else {
  foreach ($candidate in @($env:TIMEFOLD_LICENSE_PATH, (Join-Path $HOME 'timefold-license.pem'))) {
    if ($candidate -and (Test-Path -LiteralPath $candidate -PathType Leaf)) { $lic = (Resolve-Path -LiteralPath $candidate).Path; break }
  }
}

$mount = @()
if ($lic) {
  $mount = @('-v', "${lic}:${Secret}:ro")
  Write-Host "License: $lic (mounted read-only)"
} else {
  Write-Host 'WARNING: no Timefold license found - starting without it (score explanation will be unavailable).' -ForegroundColor Yellow
  Write-Host '         Pass the path: scripts\run-docker.ps1 -License C:\path\timefold-license.pem' -ForegroundColor Yellow
}

# --- 2. image --------------------------------------------------------------------------------------------------------
Write-Host "Pulling $Image ..."
$pull = Invoke-Docker pull $Image
if ($pull.Code -ne 0) { Stop-WithError "could not pull ${Image}: $($pull.Text)" }

# --- 3. container on the first free port -----------------------------------------------------------------------------
Invoke-Docker rm -f $Name | Out-Null
$started = 0
foreach ($p in $Port..($Port + 20)) {
  $run = Invoke-Docker run -d --name $Name -p "${p}:8080" @mount $Image
  if ($run.Code -eq 0) { $started = $p; break }
  Invoke-Docker rm -f $Name | Out-Null
  if ($run.Text -match 'already allocated|not available|address already in use|Only one usage|forbidden by its access permissions') {
    Write-Host "Port $p is taken, trying $($p + 1) ..."
  } else {
    Stop-WithError "docker run failed: $($run.Text)"
  }
}
if (-not $started) { Stop-WithError "no free port in $Port..$($Port + 20); pass -Port <port> and retry" }
$url = "http://localhost:$started"

# --- 4. wait until the server answers --------------------------------------------------------------------------------
Write-Host -NoNewline 'Starting'
$info = ''
for ($i = 0; $i -lt 90; $i++) {
  if (-not (Invoke-Docker ps -q --filter "name=^${Name}$").Text) {
    Write-Host ''
    (Invoke-Docker logs --tail 20 $Name).Text | Write-Host
    Stop-WithError 'the container stopped during start-up'
  }
  $probe = Invoke-Docker exec $Name wget -qO- http://localhost:8080/api/info
  if ($probe.Code -eq 0 -and $probe.Text) { $info = $probe.Text; break }
  Write-Host -NoNewline '.'
  Start-Sleep -Seconds 2
}
Write-Host ''
if (-not $info) { Stop-WithError "the server did not answer within 3 minutes; see: docker logs $Name" }

if ($info -match '"scoreAnalysis":true') {
  Write-Host 'Timefold license: OK (score analysis available)' -ForegroundColor Green
} else {
  Write-Host 'WARNING: Timefold license not loaded - score explanation unavailable (the UI shows a warning).' -ForegroundColor Yellow
}
Write-Host ''
Write-Host "Ready:  $url"
Write-Host "Stop:   docker rm -f $Name"
