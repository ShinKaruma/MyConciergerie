param([string]$Root = (Join-Path $env:TEMP 'concierway-e2e110'))
. (Join-Path $PSScriptRoot 'Recette.ps1') -Root $Root
$fixture=Get-Content -Raw (Join-Path $Root 'fixture.json') | ConvertFrom-Json
$account=Api-Request POST 'login_check' '' @{email='camille@e2e.example.test';password=$fixture.FIXTURE_PASSWORD}
Assert-E2e ($account.Status -eq 200) 'Unexpected staff login.'
$token=$account.Data.token
$meta=(Api-Request GET 'conciergerie/me' $token).Data
Assert-E2e ($meta.nom -eq 'Agence Azur Test') 'Unexpected agency.'
$created=Api-Request POST 'proprietaires' $token @{nom='Invitation';prenom='Fictif';email='invitation@e2e.example.test'}
Assert-E2e ($created.Status -eq 201) 'Could not create separate invitation fixture.'
$ownerPath="proprietaires/$($created.Data.id)/invitation"
$site='http://127.0.0.1:8090'
$login=Invoke-WebRequest -Uri "$site/admin/login" -SessionVariable admin -TimeoutSec 7
Assert-E2e ($login.Content -match 'name="_csrf_token" value="([^"]+)"') 'Admin login CSRF missing.'
$csrf=$Matches[1]
$logged=Invoke-WebRequest -Uri "$site/admin/login" -Method Post -WebSession $admin -Body @{
    _csrf_token=$csrf; _username='admin@e2e.example.test'; _password=$fixture.FIXTURE_PASSWORD
} -TimeoutSec 7
Assert-E2e ($logged.Content -match 'Tableau de bord') 'Admin session did not reach the platform dashboard.'
$agencyPath="/admin/agencies/$($meta.id)"
$permissionPath="$agencyPath/concierges/$($meta.compte.id)/owner-invitations"
function Change-Permission([string]$Action) {
    $agency=Invoke-WebRequest -Uri "$site$agencyPath" -WebSession $admin -TimeoutSec 7
    $offset=$agency.Content.IndexOf('action="'+$permissionPath+'"')
    Assert-E2e ($offset -ge 0) 'Admin permission form missing.'
    $form=$agency.Content.Substring($offset)
    Assert-E2e ($form -match 'name="_token" value="([^"]+)"') 'Permission CSRF missing.'
    $csrf=$Matches[1]
    $updated=Invoke-WebRequest -Uri "$site$permissionPath" -Method Post -WebSession $admin -Body @{_token=$csrf;action=$Action} -TimeoutSec 7
    Assert-E2e ($updated.Content -match 'Invitations propriétaire') 'No return to the real agency administration page.'
}
Assert-E2e ((Api-Request POST $ownerPath $token).Status -eq 403) 'Invitation succeeded before grant.'
Change-Permission grant
Assert-E2e ((Api-Request GET 'conciergerie/me' $token).Data.compte.peutInviter) 'Grant not seen by existing JWT.'
$allowed=Api-Request POST $ownerPath $token
Assert-E2e ($allowed.Status -eq 202) 'Invitation did not succeed after grant.'
Change-Permission revoke
Record-E2e P1-11 "Connexion au back-office local et soumission des deux formulaires HTML réels de la fiche Azur avec cookies et CSRF." "Attribution puis révocation enregistrées. Invitation autorisée entre les deux actions, HTTP 202." PASS "POST des formulaires Symfony réels, retour fiche agence et GET /api/conciergerie/me."
$rejected=Api-Request POST $ownerPath $token
Assert-E2e ($rejected.Status -eq 403 -and -not (Api-Request GET 'conciergerie/me' $token).Data.compte.peutInviter) 'Existing JWT could invite after revocation.'
Record-E2e P1-12 "Envoi de la même demande depuis le JWT concierge émis avant l’attribution et la révocation." "Le serveur refuse immédiatement la nouvelle invitation, HTTP 403, et indique peutInviter=false." PASS "POST /api/proprietaires/{id}/invitation et lecture du périmètre avec JWT inchangé."
