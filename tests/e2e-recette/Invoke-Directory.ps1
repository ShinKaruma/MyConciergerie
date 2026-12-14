param(
    [string]$Root = (Join-Path $env:TEMP 'concierway-e2e110'),
    [ValidateSet('Display','Publish','Actions','Withdraw')][string[]]$Phase = @('Display','Publish','Actions','Withdraw')
)
. (Join-Path $PSScriptRoot 'Recette.ps1') -Root $Root
Assert-FixtureDevice
$pin=(Get-Content -Raw (Join-Path $Root 'device.pin')).Trim()
$fixture=Get-Content -Raw (Join-Path $Root 'fixture.json') | ConvertFrom-Json
$ema='sam@e2e.example.test'
$token=(Api-Request POST 'login_check' '' @{email=$ema;password=$fixture.FIXTURE_PASSWORD}).Data.token
Assert-E2e ((Api-Request GET 'conciergerie/me' $token).Data.nom -eq 'Agence Sable Test') 'Unexpected settings test account.'
function Open-Directory {
    if (-not (Find-Node (Nodes) directorySearch)) { Tap homeAgencyLink }
    $null=Expect-Node directorySearch
}
function Return-To-App {
    for ($i=0;$i -lt 3;$i++) {
        $tree=Nodes
        if(Find-Node $tree 'directorySearch'){return}
        if(Find-Node $tree localLockUnlock){Unlock-App $pin}
        else {Back}
    }
    Open-Directory
}
$person=(Api-Request GET 'me' $token).Data
if ($Phase -contains 'Display') {
    Open-Directory
    Tap directorySearch; Text Sable; Back
    A shell cmd uimode night yes | Out-Null
    Start-Sleep -Seconds 2
    Unlock-App $pin
    $null=Expect-Node 'Sam Sable'
    $dark=(A shell cmd uimode night) -join ''
    A shell cmd uimode night no | Out-Null
    Start-Sleep -Seconds 2
    Unlock-App $pin
    $null=Expect-Node 'Sam Sable'
    $light=(A shell cmd uimode night) -join ''
    Assert-E2e ($dark -match 'yes' -and $light -match 'no') 'uimode did not switch.'
    Record-E2e P1-04 "Bascule Android vers sombre, puis clair, avec annuaire ouvert." "L’annuaire reste utilisable et la ligne Sam Sable est présente dans les deux modes. Contraste visuel non évalué par ce contrôle structurel." PASS "cmd uimode night et UI Automator."

    A shell wm user-rotation lock 1
    Start-Sleep -Seconds 2
    Unlock-App $pin
    $wide=Expect-Node directorySearch
    Assert-E2e ($wide.text -eq 'Sable') 'Search state was lost after rotation.'
    $rotation=(A shell wm user-rotation) -join ''
    A shell wm user-rotation lock 0
    Start-Sleep -Seconds 2
    Unlock-App $pin
    $portrait=Expect-Node directorySearch
    Assert-E2e ($portrait.text -eq 'Sable' -and $rotation -match '1') 'Rotation was not preserved.'
    Record-E2e P1-05 "Passage en paysage puis retour en portrait avec la recherche Sable active." "L’écran, la recherche et la session sont restaurés." PASS "wm user-rotation et valeur directorySearch dans UI Automator."
}

if ($Phase -contains 'Publish') {
    if (Find-Node (Nodes) directorySearch) { Tap 'Back' }
    Tap action_account
    $null=Expect-Node saveProfessionalContact
    $before=(Api-Request GET 'me/professional-contact' $token).Data
    Assert-E2e (-not $before.professionalEmail -and -not $before.professionalPhone) 'Unexpected pre-existing fictional contact.'
    Tap copyAccountEmail; Tap copyAccountPhone
    Tap saveProfessionalContact
    $status=Expect-Node professionalContactStatus 15
    if ($status.text -eq 'Could not connect to the server.') { Tap saveProfessionalContact }
    $null=Wait-Until { $r=(Api-Request GET 'me/professional-contact' $token).Data; $r.professionalEmail -eq $person.email -and $r.professionalPhone -eq $person.telephone } 'contact publication' 18
    $after=(Api-Request GET 'me' $token).Data
    Assert-E2e ($after.email -eq $person.email -and $after.telephone -eq $person.telephone) 'Personal contact modified unexpectedly.'
    Record-E2e P1-08 "Compte → coordonnées professionnelles. Copie volontaire de l’email et du téléphone du compte puis enregistrement depuis Android." "Les deux champs professionnels sont publiés. Les champs personnels sont identiques." PASS "Assertions sur /api/me et /api/me/professional-contact avec interactions Android."
}

if ($Phase -contains 'Actions') {
    if (Find-Node (Nodes) saveProfessionalContact) { Tap 'Back' }
    Open-Directory
    $null=Wait-Until { Nodes | Where-Object { $_.text -match [regex]::Escape($person.email) } | Select-Object -First 1 } 'public contact displayed'
    Tap 'Sam Sable'; Tap 'Open dialer'
    $digits=Expect-Node 'digits'
    $phoneWindow=Wait-Until { A shell dumpsys window | Select-String 'mCurrentFocus=.+dialer' | Select-Object -First 1 } 'dialer window' 8
    Assert-E2e ($phoneWindow -match 'dialer' -and ($digits.text -replace '\D','') -eq ($person.telephone -replace '\D','')) 'Dialer did not receive the fixture number.'
    Back; Return-To-App
    Tap 'Sam Sable'
    $emailStart=(A shell date '+%m-%d_%H:%M:%S.000') -replace '_',' '
    Tap 'Write an email'
    $null=Wait-Until { A logcat -d -T $emailStart -s ActivityTaskManager | Select-String 'ComposeActivityGmailExternal|act=android.intent.action.SENDTO' | Select-Object -Last 1 } 'email compose intent' 12
    Return-To-App
    Tap 'Sam Sable'; Tap 'Copy phone number'
    Tap directorySearch
    A shell input keycombination 113 50
    $search=Expect-Node directorySearch
    Assert-E2e ($search.text -eq $person.telephone) 'Copied number did not paste.'
    Clear-Input; Back
    Record-E2e P1-10 "Ouverture du composeur, de l’action email et copie puis collage du numéro fictif dans le champ de recherche." "Composeur actif avec numéro prérempli, Android transmet l’intention de composition email. Numéro collé identique. Aucun appel ni email envoyé." PASS "UI Automator digits et directorySearch, ActivityTaskManager SENDTO ou activité de composition."
}

if ($Phase -contains 'Withdraw') {
    if (Find-Node (Nodes) directorySearch) { Tap 'Back' }
    if (-not (Find-Node (Nodes) saveProfessionalContact)) { Tap action_account }
    $null=Expect-Node saveProfessionalContact
    Tap professionalEmail; Clear-Input; Back; Tap saveProfessionalContact
    $null=Wait-Until { $r=(Api-Request GET 'me/professional-contact' $token).Data; $null -eq $r.professionalEmail -and $r.professionalPhone -eq $person.telephone } 'contact withdrawal' 18
    Tap 'Back'; Open-Directory
    $null=Wait-Until {
        $row=Find-Node (Nodes) 'Sam Sable'
        if($row){
            $details=($row.ParentNode.ChildNodes | Where-Object { $_.'resource-id' -eq 'android:id/text2' } | Select-Object -First 1).text
            if($details -and $details -match [regex]::Escape($person.telephone) -and $details -notmatch [regex]::Escape($person.email)){ return $true }
        }
    } 'withdrawn email absent on the staff row'
    Record-E2e P1-09 "Contrôle de la publication, vidage du champ email professionnel dans Android, enregistrement et retour dans l’annuaire." "L’email professionnel disparaît après synchronisation, sans retirer le téléphone." PASS "UI Automator de la ligne Sam Sable et lecture de /api/me/professional-contact."
}
