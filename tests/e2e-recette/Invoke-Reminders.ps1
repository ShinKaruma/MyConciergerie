param(
    [string]$Root = (Join-Path $env:TEMP 'concierway-e2e110'),
    [ValidateSet('Seed','DayOne','DaySeven','EditDelete')][string]$Phase
)
. (Join-Path $PSScriptRoot 'Recette.ps1') -Root $Root
Assert-FixtureDevice
$fixture=Get-Content -Raw (Join-Path $Root 'fixture.json') | ConvertFrom-Json
$account='sam@e2e.example.test'
$token=(Api-Request POST 'login_check' '' @{email=$account;password=$fixture.FIXTURE_PASSWORD}).Data.token
$agency=(Api-Request GET 'conciergerie/me' $token).Data
Assert-E2e ($agency.nom -eq 'Agence Sable Test') 'Unexpected reminder fixture account.'
$paris=[TimeZoneInfo]::FindSystemTimeZoneById('Europe/Paris')
$deviceTime=[DateTimeOffset]::FromUnixTimeSeconds([long](A shell date '+%s'))
$today=([TimeZoneInfo]::ConvertTime($deviceTime,$paris)).Date
$stateFile=Join-Path $Root 'reminder-entities.json'

function Reminder-Tags {
    A shell dumpsys notification | Where-Object { $_ -match '^\s*NotificationRecord\(' -and $_ -match 'rental_reminder:' } |
        ForEach-Object { if ($_ -match '(rental_reminder:-?\d+:(?:ARRIVEE|DEPART):\d{4}-\d{2}-\d{2}:\d+)') { $Matches[1] } }
}

function Run-ReminderJob {
    $requests=Join-Path $Root 'http.jsonl'
    $before=@(Get-Content -LiteralPath $requests | Select-String '\\/api\\/planning"').Count
    A shell cmd jobscheduler run -f $AppId 4015 | Out-Null
    $null=Wait-Until { @(Get-Content -LiteralPath $requests | Select-String '\\/api\\/planning"').Count -gt $before } 'Android reminder fetch of the planning' 15
    Start-Sleep -Seconds 2
}

if ($Phase -eq 'Seed') {
    Assert-E2e (-not (Test-Path $stateFile)) 'Reminder fixture already exists. Reuse its saved IDs.'
    $apartment=(Api-Request GET 'appartements?page=1' $token).Data | Where-Object nom -CEQ 'Appartement Sable' | Select-Object -First 1
    Assert-E2e ($null -ne $apartment.id) 'Sable fixture apartment is missing.'
    $cases=@(
        @{Name='Contemporain';Start=0;End=0},
        @{Name='Demain';Start=1;End=2},
        @{Name='Jsept';Start=8;End=10}
    )
    $ids=[ordered]@{Date=$today.ToString('yyyy-MM-dd')}
    foreach($case in $cases){
        $arrive=$today.AddDays($case.Start).AddHours(13)
        $depart=$today.AddDays($case.End).AddHours(16)
        $from=[DateTimeOffset]::new($arrive,$paris.GetUtcOffset($arrive)).ToString('o')
        $to=[DateTimeOffset]::new($depart,$paris.GetUtcOffset($depart)).ToString('o')
        $response=Api-Request POST locations $token @{appartementId=$apartment.id;dateDebut=$from;dateFin=$to;locataire=@{nom=$case.Name;prenom='Recette';telephone=''}}
        Assert-E2e ($response.Status -eq 201 -and $response.Data.id) "Cannot set up reminder fixture $($case.Name), HTTP $($response.Status)."
        $ids[$case.Name]=$response.Data.id
    }
    $ids | ConvertTo-Json | Set-Content -LiteralPath $stateFile
    $ids | ConvertTo-Json -Compress
    return
}

$ids=Get-Content -Raw -LiteralPath $stateFile | ConvertFrom-Json
$seed=[DateTime]::ParseExact($ids.Date,'yyyy-MM-dd',[Globalization.CultureInfo]::InvariantCulture)
if ($Phase -eq 'EditDelete') {
    Assert-E2e ($today -eq $seed) 'EditDelete requires the original J−1 notification date.'
    $rental=$ids.Demain
    $tag="rental_reminder:$($rental):ARRIVEE:$($seed.AddDays(1).ToString('yyyy-MM-dd')):1"
    Assert-E2e ((Reminder-Tags) -contains $tag) 'The initial J−1 notification is not active.'
    if (Find-Node (Nodes) directorySearch) { Tap 'Back' }
    Tap 'Apartments'; Tap 'Appartement Sable'
    $tenant=Wait-Until { Nodes | Where-Object { $_.'resource-id' -like '*/tvLocataire' -and $_.text -match '\bDemain\b' } | Select-Object -First 1 } 'test rental in the apartment details'
    Tap-Node $tenant
    $null=Expect-Node "Rental #$rental"
    Tap action_edit_detail; Tap editLocationArrival
    $newDate=$seed.AddDays(2)
    $datePattern='^' + [regex]::Escape($newDate.ToString('dd MMMM yyyy',[Globalization.CultureInfo]::GetCultureInfo('en-US')))
    $day=Wait-Until { Nodes | Where-Object { $_.'content-desc' -match $datePattern -or ($_.class -eq 'android.view.View' -and $_.text -eq $newDate.Day) } | Select-Object -First 1 } 'date-picker cell'
    Tap-Node $day; Tap button1; Tap button1; Tap action_save_form
    $null=Wait-Until {
        $record=(Api-Request GET "locations/$rental" $token).Data
        $record.dateDebut -and ([TimeZoneInfo]::ConvertTime([DateTimeOffset]$record.dateDebut,$paris)).Date -eq $newDate
    } 'edited Android rental saved' 32
    $null=Wait-Until { if ((Reminder-Tags) -notcontains $tag) { $true } } 'obsolete notification removed after edit' 14
    $scheduled=(A shell cmd jobscheduler get-job-state $AppId 4015) -join ' '
    Assert-E2e ($scheduled -match 'waiting|active|ready') 'The reminder job is missing after editing a rental.'
    Record-E2e P1-16 'Modification des dates depuis la fiche Android. Contrôle de la location et de la notification après synchronisation.' "Le rappel associé à l’ancienne arrivée disparaît et la tâche est reprogrammée. Suppression encore à contrôler." BLOCKED "GET /api/locations/$rental, dumpsys notification et jobscheduler 4015."
    Tap action_delete_detail; Tap button1
    $null=Wait-Until { (Api-Request GET "locations/$rental" $token).Status -eq 404 } 'Android rental deleted' 32
    Run-ReminderJob
    Assert-E2e (-not (Reminder-Tags | Where-Object { $_ -like "rental_reminder:$($rental):*" })) 'The deleted rental still has an active reminder.'
    Record-E2e P1-16 "Déplacement de l’arrivée puis suppression de la location depuis la fiche Android. Nouvelle exécution de la tâche de rappels." "Le rappel de l’ancienne arrivée disparaît après édition, la tâche est reprogrammée et aucun rappel de cette location ne revient après suppression." PASS "UI Automator Rental #$rental, GET mis à jour puis 404, jobscheduler 4015 et dumpsys notification."
    return
}
if ($Phase -eq 'DayOne') {
    Assert-E2e ($today -eq $seed) 'DayOne must be checked on the date the test rentals were seeded.'
    $due="rental_reminder:$($ids.Demain):ARRIVEE:$($seed.AddDays(1).ToString('yyyy-MM-dd')):1"
    Run-ReminderJob
    $first=@(Reminder-Tags)
    Assert-E2e ($first -contains $due) "Expected J−1 tag missing ($due)."
    Run-ReminderJob
    $next=@(Reminder-Tags)
    Assert-E2e (@($next | Where-Object { $_ -eq $due }).Count -eq 1) 'J−1 active reminder count changed after reprocessing.'
    Assert-E2e (-not ($first + $next -match "rental_reminder:$($ids.Contemporain):")) 'A same-day event produced a retroactive reminder.'
    Record-E2e P1-15 "Création de locations par l’API de recette puis double exécution de la tâche Android 4015 avec notification Android autorisée. Une location témoin commence le jour même." "Une seule notification active J−1 après deux passages et aucune notification pour la location témoin dont l’échéance est passée." PASS "dumpsys notification, $due, et deux lectures du planning par la tâche Android."
    Record-E2e P1-13 'Déclenchement de la tâche Android 4015 avec une arrivée prévue le lendemain.' 'Notification J−1 observée. La date de premier envoi J−7 est le lendemain de la mise à jour et sa qualification reste à faire.' BLOCKED "dumpsys notification et preuve $due."
} else {
    Assert-E2e ($today -eq $seed.AddDays(1)) 'DaySeven must be checked the day after the test rentals were seeded.'
    $due="rental_reminder:$($ids.Jsept):ARRIVEE:$($seed.AddDays(8).ToString('yyyy-MM-dd')):7"
    Run-ReminderJob
    Assert-E2e ((Reminder-Tags) -contains $due) "Expected J−7 tag missing ($due)."
    Record-E2e P1-13 'Déclenchement de la tâche Android 4015 après 09 h, à J−1 et J−7 des arrivées de recette respectives.' 'Les deux rappels sont présents dans le gestionnaire de notifications Android aux dates attendues.' PASS "dumpsys notification, $due et arrivée J−1, location $($ids.Demain)."
}
