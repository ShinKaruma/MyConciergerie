param(
    [ValidateSet('Owner','Offline','Conflict','Activation')][string]$Phase,
    [string]$Root = (Join-Path $env:TEMP 'concierway-e2e110')
)
. (Join-Path $PSScriptRoot 'Recette.ps1') -Root $Root
Assert-FixtureDevice
$fixture=Get-Content -Raw (Join-Path $Root 'fixture.json') | ConvertFrom-Json
$pin=(Get-Content -Raw (Join-Path $Root 'device.pin')).Trim()
$ownerEmail='activated@e2e.example.test'
$staffEmail='camille@e2e.example.test'
$auth=Api-Request POST 'login_check' '' @{email=$staffEmail;password=$fixture.FIXTURE_PASSWORD}
Assert-E2e ($auth.Status -eq 200) 'Unexpected backend fixture staff.'
$jwt=$auth.Data.token

function Open-Agency {
    if (-not (Find-Node (Nodes) directorySearch)) { Tap homeAgencyLink }
    $null=Expect-Node directorySearch
}
function Go-Home {
    if (Find-Node (Nodes) directorySearch) { Tap 'Back' }
    $null=Expect-Node homeAgencyLink
}
function Tap-Prefix([string]$Prefix) {
    $target=Wait-Until { Nodes | Where-Object { $_.text -like "$Prefix*" } | Select-Object -First 1 } "label $Prefix" 12
    Tap-Node $target
}
function Published-Owner([string]$Email) {
    (Api-Request GET 'conciergerie/me/contacts' $jwt).Data.proprietaires | Where-Object email -CEQ $Email
}
function Find-Apartment([string]$Name,[string]$Token=$jwt) {
    (Api-Request GET 'appartements?page=1' $Token).Data | Where-Object nom -CEQ $Name
}
function Assert-ApartmentOwner([string]$Name,$Owner) {
    $apartment=Wait-Until { Find-Apartment $Name } "server apartment $Name" 45
    $details=(Api-Request GET "appartements/$($apartment.id)" $jwt).Data
    Assert-E2e ($details.proprietaire.id -eq $Owner.id) "Apartment did not retain the expected owner for $Name."
    return $details
}
function New-UiOwnerApartment([string]$First,[string]$Last,[string]$Email,[string]$Name) {
    Open-ApartmentForm
    Tap addOwnerFromApartment
    Precreate-Ui $First $Last $Email
    $selected=Expect-Node "$Last $First"
    Assert-E2e ($selected.text -eq "$Last $First") 'The newly drafted owner is not selected.'
    Fill-Apartment $Name '21'
    Tap action_save_form
    $null=Expect-Node homeSyncStatus
}
function Count-Mail([string]$Email) {
    $mail=Join-Path $Root 'mail.jsonl'
    if(-not (Test-Path -LiteralPath $mail)){return 0}
    @(Get-Content -LiteralPath $mail | ForEach-Object { $_ | ConvertFrom-Json } | Where-Object { $_.to -contains $Email }).Count
}
function Logout-Fixture {
    Tap action_account
    $null=Expect-Node accountSave
    for($i=0;$i -lt 4;$i++){
        $logout=Find-Node (Nodes) accountLogout
        if($logout){Tap-Node $logout; break}
        A shell input swipe 530 2010 530 670 350
    }
    $tree=Nodes
    if(Find-Node $tree button1){Tap button1}
    $null=Expect-Node pEmail
}

switch($Phase) {
    'Owner' {
        Open-Agency
        $null=Expect-Node 'Concierges'
        $null=Expect-Node 'Landlords'
        Record-E2e P1-01 "Appui sur le nom de la conciergerie dans la toolbar." "Ouverture de My agency et des sections Concierges et Landlords." PASS "UI Automator directorySearch et les deux en-têtes."
        Tap directorySearch; Text Roche; Back
        $tree=Nodes
        Assert-E2e ((Find-Node $tree 'Mila Roche') -and -not (Find-Node $tree 'Camille Dural')) 'Unexpected search results.'
        Record-E2e P1-03 "Recherche Roche dans l’annuaire." "Mila Roche reste affichée et Camille Dural est filtrée." PASS "UI Automator directorySearch et lignes de résultats."
        Go-Home
        Record-E2e P1-02 "Appui Retour dans la toolbar de My agency." "La toolbar d’accueil réapparaît." PASS "UI Automator homeAgencyLink."
        Open-Agency
        $before=Count-Mail $ownerEmail
        Tap directoryAddOwner
        Precreate-Ui 'Iris' 'Activation' $ownerEmail
        $owner=Wait-Until { Published-Owner $ownerEmail } 'pending owner' 36
        Assert-E2e ($owner.statut -eq 'PENDING' -and @($owner).Count -eq 1) 'Unexpected owner state.'
        Go-Home; Open-Agency
        $null=Expect-Node 'Iris Activation' 20
        Record-E2e P0-05 "Depuis My agency, ajout de la fiche fictive Iris Activation." "L’annuaire affiche la fiche. L’API renvoie un unique propriétaire PENDING, ID $($owner.id)." PASS "UI Automator et GET /api/conciergerie/me/contacts."
        Assert-E2e ((Count-Mail $ownerEmail) -eq $before) 'Precreation sent mail.'
        Record-E2e P0-07 "Comptage des messages destinés à la fiche avant et après précréation." "Aucun nouveau message destiné au propriétaire précréé." PASS "Journal du transport Symfony null, capture locale après kernel.terminate."
        Go-Home
        Open-ApartmentForm
        Tap proprietaireSpinner
        Tap 'Activation Iris'
        Fill-Apartment 'AppartementActivation' '22'
        Tap action_save_form
        $null=Expect-Node homeSyncStatus
        $apartment=Assert-ApartmentOwner 'AppartementActivation' $owner
        Tap homeActionsToggle; Tap homeActionAddRental
        Tap addLocationApartment
        Tap-Prefix 'AppartementActivation'
        Set-Field addLocationTenantName 'LocataireTest'
        Set-Field addLocationTenantFirstName 'Fictif'
        Back; Tap action_save_form
        $null=Expect-Node homeSyncStatus
        $rental=Wait-Until {
            $p=(Api-Request GET "appartements/$($apartment.id)" $jwt).Data
            @($p.locations | Where-Object { $_.id } | Select-Object -First 1)
        } 'server rental after real Android booking' 45
        $identity=@{owner=$owner.id; apartment=$apartment.id; rental=$rental.id}
        Set-Content -LiteralPath (Join-Path $Root 'activation-entities.json') -Value ($identity | ConvertTo-Json)
        Record-E2e P0-06 "Création dans Android de l’appartement en choisissant Iris Activation, puis de la location depuis le formulaire de réservation." "Appartement $($apartment.id) rattaché au propriétaire $($owner.id). Location $($rental.id) rattachée à l’appartement." PASS "Formulaires Android, reçus HTTP et détail GET /api/appartements/$($apartment.id)."
    }
    'Offline' {
        Go-Home
        Set-Network $false
        New-UiOwnerApartment 'Noa' 'Horsligne' 'offline@e2e.example.test' 'AppartementOffline'
        Assert-E2e (-not (Published-Owner 'offline@e2e.example.test') -and -not (Find-Apartment 'AppartementOffline')) 'Fixture unexpectedly saw a queued offline object.'
        Open-Agency
        $null=Expect-Node 'Noa Horsligne'
        $null=Expect-Node 'Mila Roche'
        Record-E2e P1-07 "Ouverture de l’annuaire en mode avion, après synchronisation préalable." "Le concierge Mila Roche est consultable depuis le cache. La fiche locale Noa Horsligne est visible." PASS "UI Automator, aucun accès réseau de l’application."
        $trace=Join-Path $Root 'http.jsonl'
        $offset=@(Get-Content -LiteralPath $trace).Count
        Set-Network $true
        $owner=Wait-Until { Published-Owner 'offline@e2e.example.test' } 'offline owner synced' 42
        $apartment=Assert-ApartmentOwner 'AppartementOffline' $owner
        $posts=@(Get-Content -LiteralPath $trace | Select-Object -Skip $offset | ForEach-Object { $_|ConvertFrom-Json } |
            Where-Object { $_.method -eq 'POST' -and $_.status -eq 201 -and $_.path -in @('/api/proprietaires','/api/appartements') })
        Assert-E2e ($posts.Count -eq 2 -and $posts[0].path -eq '/api/proprietaires' -and $posts[1].path -eq '/api/appartements') 'Unexpected POST order.'
        Record-E2e P0-11 "Création de Noa Horsligne dans le formulaire d’appartement, sélection locale et passage du mode avion au réseau." "Le serveur reçoit d’abord le propriétaire $($owner.id), puis l’appartement $($apartment.id) lié à ce propriétaire." PASS "UI Android, absence d’objet serveur avant reconnexion et journal HTTP 201 propriétaire puis appartement."
    }
    'Conflict' {
        Go-Home
        Set-Network $false
        New-UiOwnerApartment 'Dana' 'Doublon' 'lea@e2e.example.test' 'AppartementConflit'
        Set-Network $true
        Open-Agency
        $null=Wait-Until { Nodes | Where-Object text -Like '*already in use*' | Select-Object -First 1 } 'duplicate email visible in directory' 42
        Assert-E2e (-not (Find-Apartment 'AppartementConflit')) 'Dependent apartment was sent before conflict resolution.'
        Tap 'Dana Doublon'
        Tap 'lea@e2e.example.test'; Clear-Input; Text 'resolved@e2e.example.test'; Back; Tap action_save_form
        $owner=Wait-Until { Published-Owner 'resolved@e2e.example.test' } 'corrected owner synced' 45
        $apartment=Assert-ApartmentOwner 'AppartementConflit' $owner
        Record-E2e P0-12 "En mode avion, création de Dana Doublon avec une adresse existante et d’un appartement dépendant. Reconnexion, constat du conflit dans l’annuaire, correction de l’adresse dans le formulaire Android." "L’appartement reste absent du serveur avant correction. Après correction, le propriétaire $($owner.id) et l’appartement $($apartment.id) sont confirmés ensemble." PASS "État de conflit dans UI Automator, POST propriétaire 409, puis détail Symfony de l’appartement."
    }
    'Activation' {
        Go-Home
        Logout-Fixture
        Set-Field pEmail $ownerEmail; Set-Field pPassword $fixture.FIXTURE_PASSWORD; Back; Tap btnLogin
        $failure=Wait-Until { $n=Find-Node (Nodes) lblError; if($n -and $n.text){$n} } 'Android pre-activation denial'
        Assert-E2e (-not (Find-Node (Nodes) homeSyncStatus)) 'Pending owner signed in.'
        $direct=Api-Request POST 'login_check' '' @{email=$ownerEmail;password=$fixture.FIXTURE_PASSWORD}
        Assert-E2e ($direct.Status -eq 401) 'Pending owner API login was not refused.'
        Record-E2e P0-08 "Tentative de connexion depuis Android avec le propriétaire en attente et demande API de contrôle." "Le client reste sur la connexion. Le serveur renvoie 401." PASS "UI Automator lblError et POST /api/login_check."
        Tap accountLinkHelp; Tap 'Activate a landlord account'
        $message=Wait-Until {
            $file=Join-Path $Root 'mail.jsonl'
            if(Test-Path -LiteralPath $file){ Get-Content -LiteralPath $file | ForEach-Object {$_|ConvertFrom-Json} | Where-Object { $_.to -contains $ownerEmail } | Select-Object -Last 1 }
        } 'actual activation message from the fixture transport' 22
        Assert-E2e ($message.body -match 'http://127\.0\.0\.1:8090/compte/action/[a-f0-9]{64}') 'Captured activation message does not contain a local test link.'
        $url=$Matches[0]
        $page=Invoke-WebRequest -Uri $url -SessionVariable activationBrowser -TimeoutSec 7
        Assert-E2e ($page.Content -match 'name="_token" value="([^"]+)"') 'Activation form CSRF is missing.'
        $csrf=$Matches[1]
        $result=Invoke-WebRequest -Uri $url -WebSession $activationBrowser -Method Post -Body @{_token=$csrf;password=$fixture.FIXTURE_PASSWORD;confirm=$fixture.FIXTURE_PASSWORD} -TimeoutSec 7
        Assert-E2e ([Net.WebUtility]::HtmlDecode($result.Content) -match 'L.opération a réussi') 'Activation form did not confirm success.'
        Record-E2e P0-09 "Demande d’un lien depuis l’aide de connexion Android. Ouverture de l’URL exacte issue du transport de test et soumission du formulaire HTML avec son jeton CSRF." "Le serveur confirme l’activation après choix du mot de passe." PASS "Capture du transport null, GET puis POST 200 du formulaire réel. Lien à usage unique non recopié dans la preuve."
        Sign-In $ownerEmail $fixture.FIXTURE_PASSWORD $pin
        Tap 'Apartments'
        $null=Expect-Node 'AppartementActivation' 24
        Tap 'Planning'
        $null=Wait-Until { Nodes | Where-Object text -Match 'AppartementActivation|LocataireTest' | Select-Object -First 1 } 'owner booking visible on Android' 24
        $entities=Get-Content -Raw (Join-Path $Root 'activation-entities.json') | ConvertFrom-Json
        $ownerAuth=Api-Request POST 'login_check' '' @{email=$ownerEmail;password=$fixture.FIXTURE_PASSWORD}
        $ownerToken=$ownerAuth.Data.token
        $me=(Api-Request GET me $ownerToken).Data
        Assert-E2e ($me.proprietaire.id -eq $entities.owner -and (Api-Request GET "locations/$($entities.rental)" $ownerToken).Status -eq 200) 'Activated owner did not retain the originally assigned data.'
        Record-E2e P0-10 "Connexion du propriétaire activé. Ouverture des onglets Appartements puis Planning." "AppartementActivation et sa réservation sont visibles. Le propriétaire conserve son identifiant $($entities.owner)." PASS "UI Automator, GET /api/me et GET /api/locations/$($entities.rental)."
        Open-Agency
        $tree=Nodes
        Assert-E2e ((Find-Node $tree 'Mila Roche') -and -not (Find-Node $tree 'Landlords') -and -not (Find-Node $tree 'Camille Dural' 1)) 'Unexpected owner directory visibility.'
        Record-E2e P1-06 "Comparaison de l’annuaire du concierge et du propriétaire activé." "Le concierge voit les propriétaires de son agence. La vue propriétaire affiche les concierges, sans section des propriétaires." PASS "UI Automator des deux sessions."
        Go-Home
        Logout-Fixture
        Sign-In 'sam@e2e.example.test' $fixture.FIXTURE_PASSWORD $pin
        Tap 'Apartments'
        $null=Expect-Node 'Appartement Sable' 25
        Assert-E2e (-not (Find-Node (Nodes) 'AppartementActivation')) 'Previous agency apartment leaked after account switch.'
        Open-Agency
        $null=Expect-Node 'Sam Sable' 20
        Assert-E2e (-not (Find-Node (Nodes) 'Iris Activation') -and -not (Find-Node (Nodes) 'Mila Roche')) 'Previous agency contacts leaked after account switch.'
        $foreign=(Api-Request POST 'login_check' '' @{email='sam@e2e.example.test';password=$fixture.FIXTURE_PASSWORD}).Data.token
        Assert-E2e ((Api-Request GET "appartements/$($entities.apartment)" $foreign).Status -eq 404) 'Cross-agency entity accepted.'
        Record-E2e P0-13 "Déconnexion du propriétaire Azur et connexion du concierge Sable. Consultation de ses appartements et de son annuaire, puis tentative d’accès direct au bien Azur." "Appartement Sable et le compte Sable sont visibles. Le bien et les contacts Azur sont absents. Accès direct 404." PASS "UI des deux sessions et GET inter-agences."
    }
}
