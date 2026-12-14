param(
    [string]$Root = (Join-Path $env:TEMP 'concierway-e2e110'),
    [int]$ResumeRentalId
)
. (Join-Path $PSScriptRoot 'Recette.ps1') -Root $Root -Device 'emulator-5582' -ExpectedProfile 'ConcierwayLegacyE2E'
Assert-FixtureDevice
$null=Wait-Until { if ((A shell getprop sys.boot_completed) -eq '1') { $true } } 'second emulator boot' 50
$legacyApk=Join-Path $Root 'android-1.0.2\app\build\outputs\apk\debug\app-debug.apk'
$currentApk=Join-Path (Split-Path (Split-Path $PSScriptRoot -Parent) -Parent) 'app\build\outputs\apk\debug\app-debug.apk'
Confirm-E2eApk $legacyApk '1.0.2' 3
Confirm-E2eApk $currentApk '1.1.0' 4
$fixture=Get-Content -Raw (Join-Path $Root 'fixture.json') | ConvertFrom-Json
$email='camille@e2e.example.test'
$jwt=(Api-Request POST 'login_check' '' @{email=$email;password=$fixture.FIXTURE_PASSWORD}).Data.token
$apartment=(Api-Request GET 'appartements?page=1' $jwt).Data | Where-Object nom -CEQ 'Appartement Azur' | Select-Object -First 1
Assert-E2e ($null -ne $apartment.id) 'Legacy test apartment missing.'
$paris=[TimeZoneInfo]::FindSystemTimeZoneById('Europe/Paris')
$today=([TimeZoneInfo]::ConvertTime([DateTimeOffset]::FromUnixTimeSeconds([long](A shell date '+%s')),$paris)).Date
$arrival=$today.AddDays(5).AddHours(13)
$departure=$arrival.AddDays(1)
$start=[DateTimeOffset]::new($arrival,$paris.GetUtcOffset($arrival)).ToString('o')
$end=[DateTimeOffset]::new($departure,$paris.GetUtcOffset($departure)).ToString('o')
$rental=if ($ResumeRentalId) {
    Api-Request GET "locations/$ResumeRentalId" $jwt
} else {
    Api-Request POST locations $jwt @{appartementId=$apartment.id;dateDebut=$start;dateFin=$end;locataire=@{nom='AncienJcinq';prenom='Recette';telephone=''}}
}
Assert-E2e ($rental.Status -in @(200,201) -and $rental.Data.id -and $rental.Data.locataire.nom -eq 'AncienJcinq') "Legacy rental setup failed with HTTP $($rental.Status)."
$rentalDay=([TimeZoneInfo]::ConvertTime([DateTimeOffset]$rental.Data.dateDebut,$paris)).Date
Assert-E2e ($rentalDay -eq $arrival.Date) 'The legacy rental is not due in five days.'
$expectedTag="rental_reminder:$($rental.Data.id):ARRIVEE:$($arrival.ToString('yyyy-MM-dd')):5"
function Legacy-Notification {
    A shell dumpsys notification | Where-Object { $_ -match '^\s*NotificationRecord\(' -and $_.Contains($expectedTag) } | Select-Object -First 1
}
function Installed-At { A shell dumpsys package $AppId | Select-String 'firstInstallTime=' | Select-Object -First 1 -ExpandProperty Line }
$pin=(Get-Content -Raw (Join-Path $Root 'device.pin')).Trim()
function Wait-LegacyHome {
    $null=Wait-Until {
        $tree=Nodes
        if (Find-Node $tree permission_allow_button) { Tap permission_allow_button }
        else { Unlock-App $pin }
        Find-Node (Nodes) homeSyncStatus
    } 'authenticated Android home' 30
}
if (-not $ResumeRentalId) {
    A shell locksettings set-pin $pin | Out-Null
    A shell input keyevent KEYCODE_WAKEUP
    A shell wm dismiss-keyguard
    A install $legacyApk
    A shell am start -n "$AppId/.LauncherActivity"
    Set-Field pEmail $email; Set-Field pPassword $fixture.FIXTURE_PASSWORD; Back; Tap btnLogin
}
Assert-E2e ([bool](A shell dumpsys package $AppId | Select-String '^\s*versionCode=3\b')) 'Expected Android 1.0.2 before the update.'
$installed=Installed-At
Assert-E2e ([bool]$installed) 'Cannot read first install time.'
if (-not (Legacy-Notification)) {
    A shell am start -n "$AppId/.LauncherActivity"
    Wait-LegacyHome
    if (A shell dumpsys package $AppId | Select-String 'android.permission.POST_NOTIFICATIONS: granted=false') {
        A shell am start -a android.settings.APP_NOTIFICATION_SETTINGS --es android.provider.extra.APP_PACKAGE $AppId
        Tap switch_widget
        A shell am start -n "$AppId/.LauncherActivity"
        Wait-LegacyHome
    }
    A shell cmd jobscheduler run -f $AppId 4015 | Out-Null
    $null=Wait-Until { Legacy-Notification } 'actual 1.0.2 J−5 notification' 22
}
Record-E2e P1-14 'Connexion de 1.0.2 Debug sur une seconde instance isolée et exécution de la tâche 4015.' 'Un rappel J−5 est actif dans Android avant mise à jour.' BLOCKED "dumpsys notification, $expectedTag. Mise à jour à contrôler."
A install -r $currentApk
Assert-E2e ((Installed-At) -eq $installed) 'First install was replaced.'
$afterInstall=[bool](Legacy-Notification)
A shell am start -n "$AppId/.LauncherActivity"
Wait-LegacyHome
$null=Wait-Until { if (-not (Legacy-Notification)) { $true } } 'legacy J−5 cancellation' 15
A shell cmd jobscheduler run -f $AppId 4015 | Out-Null
Start-Sleep -Seconds 4
Assert-E2e (-not (Legacy-Notification)) 'The legacy J−5 notification was posted again.'
$observation=if ($afterInstall) { "Le rappel J−5 est encore présent après installation. Il disparaît à l’ouverture de 1.1.0 et ne revient pas après relance de la tâche 4015." } else { "Le rappel J−5 disparaît pendant la mise à jour. Il ne revient ni à l’ouverture de 1.1.0 ni après relance de la tâche 4015." }
Record-E2e P1-14 'Création du rappel J−5 avec 1.0.2, installation de 1.1.0 sur place et nouveau déclenchement de la tâche Android.' $observation PASS "dumpsys notification avant et après, $expectedTag, date de première installation inchangée."
