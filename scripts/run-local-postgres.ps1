param([ValidateSet('start', 'stop')][string]$Task = 'start')
$ErrorActionPreference = 'Stop'
$taskProject = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$taskTools = Join-Path $taskProject '.tools'
$taskBin = Join-Path $taskTools 'postgres-runtime/pgsql/bin'
$taskData = Join-Path $taskTools 'postgres-local-data'
$taskCredential = Join-Path $taskTools 'postgres-local-password.xml'
$taskLog = Join-Path $taskTools 'postgres-local.log'
if (-not (Test-Path (Join-Path $taskBin 'pg_ctl.exe'))) {
    throw 'Verified PostgreSQL 17.12 Windows binaries are required under .tools/postgres-runtime/pgsql. See server/README.md. No download or system installation is performed by this helper.'
}
if ($Task -eq 'stop') {
    if (-not (Test-Path (Join-Path $taskData 'PG_VERSION'))) { throw 'No isolated local PostgreSQL data directory exists.' }
    & (Join-Path $taskBin 'pg_ctl.exe') -D $taskData -m fast -w stop
    if ($LASTEXITCODE -ne 0) { throw 'Could not stop the isolated database. No data was deleted.' }
    return
}

if (-not (Test-Path $taskCredential)) {
    if (Test-Path (Join-Path $taskData 'PG_VERSION')) { throw 'The database exists but its local credential file is missing. Supply/recover its credential deliberately; do not reinitialize.' }
    $taskBytes = New-Object byte[] 32
    $taskRandom = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $taskRandom.GetBytes($taskBytes) } finally { $taskRandom.Dispose() }
    $taskSecure = ConvertTo-SecureString ([Convert]::ToBase64String($taskBytes)) -AsPlainText -Force
    # Windows DPAPI protects this ignored file for the current Windows user/machine.
    [pscredential]::new('tch_local', $taskSecure) | Export-Clixml -LiteralPath $taskCredential
}
$taskCredentials = Import-Clixml -LiteralPath $taskCredential
$env:TCH_DATABASE_URL = 'jdbc:postgresql://localhost:5433/tch_synthetic'
$env:TCH_DATABASE_USERNAME = 'tch_local'
$env:TCH_DATABASE_PASSWORD = $taskCredentials.GetNetworkCredential().Password

if (-not (Test-Path (Join-Path $taskData 'PG_VERSION'))) {
    $taskPasswordFile = Join-Path $taskTools ('postgres-init-' + [guid]::NewGuid().ToString('N') + '.tmp')
    try {
        [System.IO.File]::WriteAllText($taskPasswordFile, $env:TCH_DATABASE_PASSWORD, [System.Text.UTF8Encoding]::new($false))
        & (Join-Path $taskBin 'initdb.exe') -D $taskData -U tch_local --auth=scram-sha-256 --encoding=UTF8 --locale=C --pwfile=$taskPasswordFile
        if ($LASTEXITCODE -ne 0) { throw 'PostgreSQL initialization failed. Existing data was not deleted.' }
    } finally { Remove-Item -LiteralPath $taskPasswordFile -ErrorAction SilentlyContinue }
}
& (Join-Path $taskBin 'pg_ctl.exe') -D $taskData status *> $null
if ($LASTEXITCODE -ne 0) {
    & (Join-Path $taskBin 'pg_ctl.exe') -D $taskData -l $taskLog -o '-h 127.0.0.1 -p 5433' -w start
    if ($LASTEXITCODE -ne 0) { throw 'PostgreSQL did not start; check the ignored local PostgreSQL log and port 5433.' }
}
$taskPriorPassword = $env:PGPASSWORD
try {
    $env:PGPASSWORD = $env:TCH_DATABASE_PASSWORD
    $taskExists = & (Join-Path $taskBin 'psql.exe') -h 127.0.0.1 -p 5433 -U tch_local -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname = 'tch_synthetic'"
    if ($LASTEXITCODE -ne 0) { throw 'Could not authenticate to the isolated database.' }
    if ($taskExists -ne '1') {
        & (Join-Path $taskBin 'createdb.exe') -h 127.0.0.1 -p 5433 -U tch_local tch_synthetic
        if ($LASTEXITCODE -ne 0) { throw 'Could not create the isolated synthetic database.' }
    }
} finally { $env:PGPASSWORD = $taskPriorPassword }
Write-Output 'Isolated PostgreSQL is ready on loopback port 5433. TCH_DATABASE_* is configured for this PowerShell process. No H2 files were accessed.'
