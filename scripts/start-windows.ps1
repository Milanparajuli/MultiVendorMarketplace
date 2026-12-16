# Windows: starts every microservice, Postgres, Mailpit, pgAdmin and the frontend in Docker Desktop.
# Creates only the platform database (mvm_platform) with the super-admin below; no marketplace. Create marketplaces
# in the platform console. Run it with scripts\start-windows.cmd (double-click, or from a terminal):
#   scripts\start-windows.cmd           build and start (first run takes several minutes)
#   scripts\start-windows.cmd -Stop     stop everything, keep the data
#   scripts\start-windows.cmd -Reset    stop and DELETE all data (databases, pgAdmin), then start fresh
# Needs: Docker Desktop (running). Nothing else: no Java, Node or OpenSSL on Windows.
param(
    [switch]$Stop,
    [switch]$Reset,
    # The frontend repository, relative to the backend repository.
    [string]$FrontendDir = "..\multi-vendor-marketplace-fe"
)
$ErrorActionPreference = "Stop"
Set-Location (Split-Path -Parent $PSScriptRoot)
$root = (Get-Location).Path

# Local development only. Used when .env is first created; an existing .env keeps its values. The account is
# created on the first start only, when no super-admin exists yet.
$SuperAdminEmail = "admin@himalbazaar.local"
$SuperAdminPassword = "SuperAdmin-2026"

function Fail($message) { Write-Host $message -ForegroundColor Red; exit 1 }

# Windows PowerShell 5.1 turns redirected stderr of a program into an error: relax that for this one check.
$ErrorActionPreference = "Continue"
docker info *> $null
$dockerUp = $LASTEXITCODE -eq 0
$ErrorActionPreference = "Stop"
if (-not $dockerUp) { Fail "Docker is not running. Start Docker Desktop, wait until it says it is running, and try again." }

$compose = @("compose", "-f", "infra/docker-compose.yml", "--env-file", ".env")
$withFrontend = Test-Path (Join-Path $FrontendDir "package.json")
if ($withFrontend) {
    $env:FRONTEND_DIR = (Resolve-Path $FrontendDir).Path
    $compose += @("-f", "infra/docker-compose.frontend.yml")
} else {
    Write-Host "No frontend at $FrontendDir (use -FrontendDir); starting the backend only." -ForegroundColor Yellow
}

if ($Stop) { & docker @compose down; exit $LASTEXITCODE }
if ($Reset) { & docker @compose down -v }

# ---- .env with random secrets (only missing keys are added; existing values never change) -------------------------
$utf8 = New-Object System.Text.UTF8Encoding $false   # no BOM: Docker Compose reads the first key wrongly with one
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
function RandomBytes([int]$n) { $b = New-Object byte[] $n; $rng.GetBytes($b); return $b }
function RandomText([int]$n) { return ([Convert]::ToBase64String((RandomBytes 48)) -replace '[/+=]', '').Substring(0, $n) }
function RandomKey { return [Convert]::ToBase64String((RandomBytes 32)) }

$envFile = Join-Path $root ".env"
if (-not (Test-Path $envFile)) { [System.IO.File]::WriteAllText($envFile, "", $utf8) }
$present = @{}
foreach ($line in [System.IO.File]::ReadAllLines($envFile)) {
    if ($line -match '^([A-Z0-9_]+)=') { $present[$Matches[1]] = $true }
}
$added = New-Object System.Collections.Generic.List[string]
function Ensure([string]$key, [string]$value) {
    if (-not $present.ContainsKey($key)) {
        [System.IO.File]::AppendAllText($envFile, "$key=$value`n", $utf8)
        $present[$key] = $true
        $added.Add($key)
    }
}

Ensure POSTGRES_PASSWORD (RandomText 32)
foreach ($svc in "AUTH", "VENDOR", "CATALOG", "INVENTORY", "DEVICE", "ORDER", "PAYMENT", "SCHEDULER", "TENANT",
                 "COMMUNICATION", "TRANSFER", "FINANCE", "ACCOUNTING") {
    Ensure "${svc}_DB_PASSWORD" (RandomText 32)
}
Ensure JWT_ISSUER "mvm-auth"
Ensure JWT_PRIVATE_KEY_PATH ((Join-Path $root "secrets\jwt-signing.pem") -replace '\\', '/')
foreach ($svc in "AUTH", "VENDOR", "CATALOG", "INVENTORY", "DEVICE", "ORDER", "PAYMENT", "SCHEDULER", "TENANT",
                 "GATEWAY", "COMMUNICATION", "TRANSFER", "FINANCE", "ACCOUNTING") {
    Ensure "${svc}_SERVICE_CLIENT_SECRET" (RandomText 48)
}
Ensure COMMUNICATION_CODE_SECRET (RandomText 48)
Ensure AUTH_DATA_KEY (RandomKey)
Ensure VENDOR_DATA_KEY (RandomKey)
Ensure PAYMENT_MASTER_KEY (RandomKey)
Ensure PAYMENT_RETURN_ORIGINS "http://localhost:3000"
Ensure BOOTSTRAP_ADMIN_EMAIL $SuperAdminEmail
Ensure BOOTSTRAP_ADMIN_PASSWORD $SuperAdminPassword
Ensure SUPPORT_EMAIL "acc@xyz.com"
Ensure GATEWAY_ALLOWED_ORIGINS "http://localhost:3000"
Ensure API_PUBLIC_URL "http://localhost:8088"
if ($added.Count -gt 0) { Write-Host "Added to .env: $($added -join ' ')" } else { Write-Host ".env already complete; nothing changed" }

# ---- JWT signing key (RSA 3072, PKCS#8 PEM) -------------------------------------------------------------------------
$secrets = Join-Path $root "secrets"
$pem = Join-Path $secrets "jwt-signing.pem"
New-Item -ItemType Directory -Force -Path $secrets | Out-Null
# A folder or an empty file in its place (e.g. left by an earlier failed run) is replaced with a new key.
if (Test-Path $pem -PathType Container) { Remove-Item -Recurse -Force $pem }
if ((Test-Path $pem -PathType Leaf) -and (Get-Item $pem).Length -eq 0) { Remove-Item -Force $pem }
if (-not (Test-Path $pem)) {
    if ($PSVersionTable.PSVersion.Major -ge 7) {
        $rsa = [System.Security.Cryptography.RSA]::Create(3072)
        $b64 = [Convert]::ToBase64String($rsa.ExportPkcs8PrivateKey(), [Base64FormattingOptions]::InsertLineBreaks)
        [System.IO.File]::WriteAllText($pem, "-----BEGIN PRIVATE KEY-----`n$($b64 -replace "`r`n", "`n")`n-----END PRIVATE KEY-----`n", $utf8)
    } else {
        # Windows PowerShell 5.1 cannot export the key: let a small Linux container make it.
        & docker run --rm -v "${secrets}:/out" alpine:3.22 sh -c "apk add --no-cache openssl >/dev/null && openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:3072 -out /out/jwt-signing.pem && chmod 644 /out/jwt-signing.pem"
        if ($LASTEXITCODE -ne 0) { Fail "Could not create secrets\jwt-signing.pem" }
    }
    Write-Host "Created secrets\jwt-signing.pem"
}
if (-not ((Test-Path $pem -PathType Leaf) -and (Get-Item $pem).Length -gt 0)) {
    Fail "The signing key is missing: $pem. Delete the secrets folder and run this script again."
}
Write-Host "Signing key: $pem"

# ---- pgAdmin's registered server (mounted by infra/docker-compose.yml) ----------------------------------------------
# If Compose ever started without it, Docker created a folder with this name: replace it with the file.
$servers = Join-Path $root "infra\pgadmin\servers.json"
if (Test-Path $servers -PathType Container) { Remove-Item -Recurse -Force $servers }
if (-not (Test-Path $servers)) {
    New-Item -ItemType Directory -Force -Path (Split-Path $servers) | Out-Null
    $serversJson = @'
{
  "Servers": {
    "1": {
      "Name": "mvm (local)",
      "Group": "Servers",
      "Host": "postgres",
      "Port": 5432,
      "MaintenanceDB": "postgres",
      "Username": "postgres",
      "PassFile": "/var/lib/pgadmin/pgpass",
      "SSLMode": "prefer"
    }
  }
}
'@
    [System.IO.File]::WriteAllText($servers, ($serversJson -replace "`r`n", "`n") + "`n", $utf8)
    Write-Host "Created infra\pgadmin\servers.json"
}

# ---- Build and start ------------------------------------------------------------------------------------------------
& docker @compose up --build -d
if ($LASTEXITCODE -ne 0) { Fail "docker compose up failed (see the messages above)." }

function WaitFor([string]$name, [string]$url) {
    Write-Host -NoNewline "Waiting for $name "
    $deadline = (Get-Date).AddMinutes(10)
    while ((Get-Date) -lt $deadline) {
        try {
            Invoke-WebRequest -Uri $url -UseBasicParsing -TimeoutSec 3 -MaximumRedirection 0 | Out-Null
            Write-Host " up"; return
        } catch {
            # Any HTTP answer (even an error or a redirect) means it is listening.
            if ($_.Exception.Response) { Write-Host " up"; return }
        }
        Write-Host -NoNewline "."
        Start-Sleep -Seconds 3
    }
    Write-Host " not up after 10 minutes; see: docker $($compose -join ' ') logs" -ForegroundColor Yellow
}
WaitFor "gateway" "http://localhost:8088/actuator/health"
if ($withFrontend) { WaitFor "frontend" "http://localhost:3000" }

$values = @{}
foreach ($line in [System.IO.File]::ReadAllLines($envFile)) {
    if ($line -match '^([A-Z0-9_]+)=(.*)$') { $values[$Matches[1]] = $Matches[2] }
}
Write-Host ""
Write-Host "Platform console   http://admin.localhost:3000" -ForegroundColor Green
Write-Host "  super-admin      $($values['BOOTSTRAP_ADMIN_EMAIL'])"
Write-Host "  password         $($values['BOOTSTRAP_ADMIN_PASSWORD'])"
Write-Host "API docs           http://localhost:8088/docs"
Write-Host "pgAdmin            http://localhost:5050   (server 'mvm (local)'; database mvm_platform)"
Write-Host "Emails (Mailpit)   http://localhost:8025"
Write-Host "A marketplace you create is at http://<slug>.localhost:3000 (Chrome or Edge)"
Write-Host "Stop: scripts\start-windows.cmd -Stop"
