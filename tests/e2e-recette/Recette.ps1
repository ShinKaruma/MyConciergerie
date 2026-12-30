param(
    [string]$Root = (Join-Path $env:TEMP 'concierway-e2e110'),
    [string]$Device = 'emulator-5580',
    [string]$Sdk = 'C:\Users\hbana\AppData\Local\Android\Sdk',
    [ValidateSet('ConcierwayE2E','ConcierwayLegacyE2E')][string]$ExpectedProfile = 'ConcierwayE2E'
)

$ErrorActionPreference = 'Stop'
$AdbExe = Join-Path $Sdk 'platform-tools\adb.exe'
$ExpectedApi = 'http://10.0.2.2:8090/api/'
$HostApi = 'http://127.0.0.1:8090/api/'
$ReportFile = Join-Path (Split-Path (Split-Path $PSScriptRoot -Parent) -Parent) 'docs\concierway-1.1-recette-execution.md'
$AppId = 'com.ShinKaruma.conciergerie'

function Assert-E2e([bool]$Condition, [string]$Message) {
    if (-not $Condition) { throw $Message }
}

function A {
    & $AdbExe -s $Device @args
    if ($LASTEXITCODE -ne 0) { throw "ADB failed ($($args[0]))" }
}

function Assert-FixtureDevice {
    $activeAvd = A emu avd name
    Assert-E2e ($activeAvd -contains $ExpectedProfile) 'Unexpected emulator. Nothing will be installed or modified.'
}

function Confirm-E2eApk([string]$Apk, [string]$Version, [int]$VersionCode) {
    $aapt = Join-Path $Sdk 'build-tools\36.0.0\aapt2.exe'
    $badging = @(& $aapt dump badging $Apk)
    $success = $LASTEXITCODE -eq 0
    $manifest = $badging | Where-Object { $_ -like 'package:*' } | Select-Object -First 1
    Assert-E2e ($success -and ($badging -contains 'application-debuggable') -and $manifest.Contains("name='$AppId'") -and $manifest.Contains("versionName='$Version'") -and $manifest.Contains("versionCode='$VersionCode'")) 'Unexpected APK metadata.'
    $archive = [IO.Compression.ZipFile]::OpenRead((Resolve-Path -LiteralPath $Apk).Path)
    try {
        $urls = foreach ($dex in $archive.Entries | Where-Object Name -Match '^classes\d*\.dex$') {
            $input = $dex.Open()
            $buffer = [IO.MemoryStream]::new()
            try {
                $input.CopyTo($buffer)
                $bytes = [Text.Encoding]::Latin1.GetString($buffer.ToArray())
                [regex]::Matches($bytes, 'https?://[A-Za-z0-9.:-]+(?:/[A-Za-z0-9._-]+)*/api/') | ForEach-Object Value
            } finally {
                $input.Dispose()
                $buffer.Dispose()
            }
        }
        $urls = @($urls | Sort-Object -Unique)
        Assert-E2e ($urls.Count -eq 1 -and $urls[0] -ceq $ExpectedApi) 'The APK DEX does not contain exactly the expected API base URL.'
    } finally { $archive.Dispose() }
    [pscustomobject]@{Version=$Version; Code=$VersionCode; BaseUrl=$ExpectedApi; Sha256=(Get-FileHash -LiteralPath $Apk -Algorithm SHA256).Hash}
}

function Record-E2e([string]$Id,[string]$Steps,[string]$Observed,
                    [ValidateSet('PASS','FAIL','BLOCKED','NOT RUN')][string]$Status,[string]$Proof) {
    $lines = [IO.File]::ReadAllLines($ReportFile)
    $found = $false
    $escape = { param($text) (($text -replace '[\r\n]+', ' ') -replace '\|','&#124;') }
    for ($i=0; $i -lt $lines.Count; $i++) {
        if (-not $lines[$i].StartsWith("| $Id |")) { continue }
        $expected = $lines[$i].Split('|')[2].Trim()
        $lines[$i] = "| $Id | $expected | $(& $escape $Steps) | $(& $escape $Observed) | $Status | $(& $escape $Proof) |"
        $found = $true
        break
    }
    Assert-E2e $found "Unknown scenario $Id."
    [IO.File]::WriteAllLines($ReportFile, $lines, [Text.UTF8Encoding]::new($false))
    "$Id $Status — $Observed"
}

function Nodes {
    $dump = & $AdbExe -s $Device shell 'uiautomator dump --compressed /data/local/tmp/concierway-e2e.xml >/dev/null && cat /data/local/tmp/concierway-e2e.xml' 2>$null
    if ($LASTEXITCODE -ne 0 -or -not $dump) { return @() }
    try { ([xml]($dump -join '')).SelectNodes('//node') } catch { @() }
}

function Find-Node($Tree,[string]$Key,[int]$Index=0) {
    @($Tree | Where-Object { $_.'resource-id' -ceq $Key -or $_.'resource-id' -like "*/$Key" -or $_.text -ceq $Key -or $_.'content-desc' -ceq $Key }) | Select-Object -Skip $Index -First 1
}

function Expect-Node([string]$Key,[int]$Timeout=12,[int]$Index=0) {
    $deadline=(Get-Date).AddSeconds($Timeout)
    do {
        $found=Find-Node (Nodes) $Key $Index
        if($found){return $found}
        Start-Sleep -Milliseconds 250
    } while((Get-Date) -lt $deadline)
    throw "UI element not found: $Key"
}

function Tap([string]$Key,[int]$Index=0) {
    $node=Expect-Node $Key 12 $Index
    Tap-Node $node
}

function Tap-Node($Node) {
    if ($Node.bounds -notmatch '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') { throw 'UI element has no coordinates' }
    A shell input tap ([int](([int]$Matches[1]+[int]$Matches[3])/2)) ([int](([int]$Matches[2]+[int]$Matches[4])/2))
}

function View-E2e([string]$Filter='.',[int]$Limit=28) {
    Nodes | Where-Object {
        $_.class -ne 'android.widget.EditText' -and
        (($_.'resource-id' + ' ' + $_.text + ' ' + $_.'content-desc') -match $Filter) -and
        ($_.'resource-id' -or $_.text -or $_.'content-desc')
    } | Select-Object -First $Limit @{n='id';e={$_.'resource-id' -replace '^.*/',''}},text,@{n='desc';e={$_.'content-desc'}},bounds,enabled | Format-Table -AutoSize
}

function Back { A shell input keyevent KEYCODE_BACK }
function Text([string]$Value) {
    Assert-E2e ($Value -match '^[A-Za-z0-9@._+ -]+$') 'Input accepts only simple fictitious values.'
    A shell input text ($Value.Replace(' ','%s'))
}
function Clear-Input {
    A shell input keycombination 113 29
    A shell input keyevent KEYCODE_DEL
}
function Set-Field([string]$Id,[string]$Value) {
    Tap $Id; Clear-Input
    if ($Value) { Text $Value }
}
function Set-Network([bool]$Online) {
    if($Online){
        A shell cmd connectivity airplane-mode disable
        A shell svc wifi enable
        A shell svc data enable
    }else{
        A shell cmd connectivity airplane-mode enable
        A shell svc wifi disable
        A shell svc data disable
    }
}
function Unlock-App([string]$Pin) {
    $tree=Nodes
    if (Find-Node $tree 'permission_deny_button') { Tap permission_deny_button; $tree=Nodes }
    if (Find-Node $tree 'localLockUnlock') {
        Tap localLockUnlock
        Start-Sleep -Milliseconds 900
        $tree=Nodes
    }
    if ($tree | Where-Object { $_.'resource-id' -match '(^|/)(pinEntry|pin_entry|passwordEntry|cred_pin_pad)$' }) {
        $fallback=Find-Node $tree 'Use PIN'
        if ($fallback) { Tap-Node $fallback; Start-Sleep -Milliseconds 700 }
        Text $Pin
        A shell input keyevent KEYCODE_ENTER
    }
}
function Sign-In([string]$Email,[string]$Password,[string]$Pin) {
    Set-Field pEmail $Email; Set-Field pPassword $Password; Back; Tap btnLogin
    $end=(Get-Date).AddSeconds(18)
    do {
        $tree=Nodes
        if(Find-Node $tree 'homeSyncStatus'){return}
        if((Find-Node $tree 'localLockUnlock') -or (Find-Node $tree 'permission_deny_button')){ Unlock-App $Pin }
    } while((Get-Date) -lt $end)
    throw 'No authenticated home screen.'
}
function Open-ApartmentForm { Tap homeActionsToggle; Tap homeActionAddApartment; $null=Expect-Node txtAppartmentName }
function Fill-Apartment([string]$Name,[string]$Number) {
    Set-Field txtAppartmentName $Name; Set-Field txtAddress 'Rue Test'; Set-Field txtAppartmentNumber $Number; Back
}
function Precreate-Ui([string]$First,[string]$Last,[string]$Email) {
    Tap 'First name'; Text $First; Tap 'Last name'; Text $Last; Tap 'Email address'; Text $Email; Back; Tap action_save_form
}
function Api-Request([string]$Method,[string]$Route,[string]$Token='', [object]$Body=$null) {
    $request = @{Uri=($HostApi+$Route); Method=$Method; Headers=@{Accept='application/json'}; SkipHttpErrorCheck=$true; TimeoutSec=7}
    if($Token){$request.Headers.Authorization="Bearer $Token"}
    if($null -ne $Body){$request.Body=$Body | ConvertTo-Json -Compress; $request.ContentType='application/json'}
    $response=Invoke-WebRequest @request
    $data=$null
    if($response.Content){try{$data=$response.Content | ConvertFrom-Json -NoEnumerate}catch{}}
    [pscustomobject]@{Status=$response.StatusCode; Data=$data}
}
function Wait-Until([scriptblock]$Condition,[string]$Description,[int]$Timeout=26) {
    $end=(Get-Date).AddSeconds($Timeout)
    do {
        $result=& $Condition
        if($result){ return $result }
        Start-Sleep -Milliseconds 750
    } while((Get-Date) -lt $end)
    throw "Timed out: $Description"
}
