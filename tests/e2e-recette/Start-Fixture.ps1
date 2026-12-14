param(
    [string]$Root = (Join-Path $env:TEMP 'concierway-e2e110'),
    [string]$Backend = 'D:\Dev\Paint-html\api-conciergerie',
    [string]$PgBin = 'C:\Program Files\PostgreSQL\18\bin',
    [string]$Php = 'C:\Users\hbana\scoop\apps\php83\current\php.exe'
)

$ErrorActionPreference = 'Stop'
if (Get-NetTCPConnection -LocalPort 8090,55431 -State Listen -ErrorAction SilentlyContinue) {
    throw 'A fixture port is already in use. No server was replaced.'
}
[void](New-Item -ItemType Directory -Path $Root -Force)
$pgData = Join-Path $Root 'postgres'
if (Test-Path -LiteralPath $pgData) { throw 'Fixture PostgreSQL directory already exists.' }
$password = [guid]::NewGuid().ToString()
$secretFile = Join-Path $Root 'bootstrap-password.tmp'
[IO.File]::WriteAllText($secretFile, $password + [char]10)
try {
    & (Join-Path $PgBin 'initdb.exe') -D $pgData -U concierway_e2e --encoding=UTF8 --locale=C --auth=scram-sha-256 "--pwfile=$secretFile" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Could not initialize PostgreSQL fixtures.' }
} finally {
    Remove-Item -LiteralPath $secretFile
}
& (Join-Path $PgBin 'pg_ctl.exe') -D $pgData -l (Join-Path $Root 'postgres.log') -o '-h 127.0.0.1 -p 55431' -w -t 25 start
if ($LASTEXITCODE -ne 0) { throw 'Could not start fixture PostgreSQL.' }
$env:PGPASSWORD = $password
& (Join-Path $PgBin 'createdb.exe') -h 127.0.0.1 -p 55431 -U concierway_e2e concierway_e2e_test
if ($LASTEXITCODE -ne 0) { throw 'Could not create fixture database.' }
$fixture = @{
    APP_ENV='test'; APP_DEBUG='1'; APP_SECRET=[guid]::NewGuid().ToString()
    FIXTURE_PASSWORD=('Qa-' + [guid]::NewGuid().ToString('N'))
    DATABASE_URL="postgresql://concierway_e2e:$password@127.0.0.1:55431/concierway_e2e?serverVersion=18"
    JWT_SECRET_KEY=(Join-Path $Root 'fixture-private.pem'); JWT_PUBLIC_KEY=(Join-Path $Root 'fixture-public.pem')
    JWT_PASSPHRASE=[guid]::NewGuid().ToString(); DEFAULT_URI='http://127.0.0.1:8090'
    CONCIERWAY_PUBLIC_URL='http://127.0.0.1:8090'; CONCIERWAY_MAIL_FROM='no-reply@example.test'
    CONCIERWAY_CONTACT_TO='contact@example.test'; MAILER_DSN='null://null'; CORS_ALLOW_ORIGIN='^http://127\.0\.0\.1:8090$'
    API_USER_BURST='400'; API_AGENCY_BURST='400'
}
[IO.File]::WriteAllText((Join-Path $Root 'fixture.json'), ($fixture | ConvertTo-Json -Compress))
$env:CONCIERWAY_E2E_ROOT=$Root; $env:CONCIERWAY_E2E_BACKEND=$Backend
$env:OPENSSL_CONF=Join-Path (Split-Path -Parent $Php) 'extras\ssl\openssl.cnf'
$ini=Join-Path $Root 'php-ini'
[void](New-Item -ItemType Directory -Path $ini)
Set-Content -LiteralPath (Join-Path $ini 'qa.ini') -Value 'extension=mbstring' -Encoding Ascii
$env:PHP_INI_SCAN_DIR=(@($env:PHP_INI_SCAN_DIR,$ini) -join ';')
$router=Join-Path $PSScriptRoot 'fixture.php'
& $Php $router
if ($LASTEXITCODE -ne 0) { throw 'Unable to seed the fictional fixture.' }
$server=Start-Process -FilePath $Php -ArgumentList ('-S 127.0.0.1:8090 "'+$router+'"') -WorkingDirectory $Backend -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $Root 'http-out.log') -RedirectStandardError (Join-Path $Root 'http-error.log')
Set-Content -LiteralPath (Join-Path $Root 'http.pid') -Value $server.Id
Write-Output "Symfony de recette sur http://127.0.0.1:8090, PID $($server.Id)."
