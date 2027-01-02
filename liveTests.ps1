# Runs every automatic test that is still open on real modems, one setup at a time. See docs\Live_Test_Plan.md.
#
#   .\liveTests.ps1 -Setup pk232 -Port1 COM12 -Port2 COM13 -NoRadio    PK-232 7.0a on Port1, 7.2 on Port2
#   .\liveTests.ps1 -Setup ptc   -Port1 COM12 -Port2 COM13 -NoRadio    PTC-II on Port1, PTC-IIe on Port2
#   .\liveTests.ps1 -Setup mixed -Port1 COM12 -Port2 COM13 -NoRadio    PK-232 on Port1, PTC-II on Port2
#
#   -NoRadio       your word that the two are joined by an audio cable and no radio is connected to either
#   -NoBuild       use the last test jar. Without it, all unit tests run first
#   -From 4        start at that part, after a run that was stopped
#   -Parts 2,3     only these parts
#   -Sim           simulated modems, to try this script. It proves nothing about real ones
#   -Quiet         without try-chobell, the only one that makes the PTCs beep
#   -PutBack       only give the PTCs their own TXDELAY, CSDELAY and CHOBELL back, after a run that was cut off
#
# A scenario that fails is run once more, and the rest goes on. The end lists what failed twice, and what failed only once.
# Look at those too: a fault that comes and goes is still one.
# Don't add > or 2>&1 to the command: Windows PowerShell then stops at the first harmless message of Java. All of it is in
# summary.txt anyway.
param(
    [Parameter(Mandatory = $true)][ValidateSet("pk232", "ptc", "mixed")][string]$Setup,
    [string]$Port1,
    [string]$Port2,
    [switch]$NoRadio,
    [switch]$NoBuild,
    [int]$From = 1,
    [int[]]$Parts,
    [switch]$Sim,
    [switch]$Quiet,
    [switch]$PutBack
)
$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

$station = Join-Path $PSScriptRoot "target\teststation"
$testJar = Join-Path $station "PactorRATT_TestStation.jar"
$run = Join-Path $station ("live-$Setup-" + (Get-Date -Format "yyyyMMdd-HHmmss"))
$modem1, $modem2 = switch ($Setup) { "pk232" { "pk232", "pk232" } "ptc" { "ptc2", "ptc2e" } "mixed" { "pk232", "ptc2" } }

if (-not $Sim) {
    if (-not $Port1 -or -not $Port2) {
        throw "Give -Port1 and -Port2. This PC has: $([System.IO.Ports.SerialPort]::GetPortNames() -join ', ')"
    }
    foreach ($port in $Port1, $Port2) {
        if ([System.IO.Ports.SerialPort]::GetPortNames() -notcontains $port) {
            throw "There is no $port. This PC has: $([System.IO.Ports.SerialPort]::GetPortNames() -join ', ')"
        }
    }
    if (-not $NoRadio -and -not $PutBack) {
        throw "These tests transmit without asking. Disconnect both radios, join the two modems with the audio cable, and add -NoRadio."
    }
}

# ---- what the PTCs need: other delays, because with 31 and 30, as on the PTC-II 9902-167, no normal call works, and CHOBELL 0,
# because the owner wants the bell off in every live test.

$ptcs = @(@($modem1, $Port1), @($modem2, $Port2) | Where-Object { $_[0] -like "ptc2*" })

function Invoke-Delays([string]$what) {
    # Nothing that Java says on the side may stop this, or a PTC keeps the wrong delays. The exit code counts.
    $ErrorActionPreference = "Continue"
    $ok = $true
    foreach ($ptc in $ptcs) {
        $words = @("--enable-native-access=ALL-UNNAMED", "-cp", $testJar, "com.pactorratt.alpha.testrig.PtcDelays",
            $what, $ptc[0], $ptc[1].ToUpper(), (Join-Path $station "delays-$($ptc[0])"))
        & java @words | ForEach-Object { Write-Line $_ }
        if ($LASTEXITCODE -ne 0) { $ok = $false }
    }
    return $ok
}

function Write-Line([string]$text) {
    Write-Host $text
    if (Test-Path $run) { Add-Content -Path (Join-Path $run "summary.txt") -Value $text -Encoding UTF8 }
}

function Get-Commit {
    $ErrorActionPreference = "Continue"
    $changes = if (git status --porcelain -- src) { " with uncommitted changes in src" }
    return "commit $(git rev-parse --short HEAD)$changes"
}

if ($PutBack) {
    if ($Sim -or $ptcs.Count -eq 0) { throw "-PutBack is for the real PTCs of -Setup ptc or mixed." }
    if (-not (Invoke-Delays "back")) { exit 1 }
    exit 0
}

# ---- how one part is run

$twice = New-Object System.Collections.Generic.List[string]
$once = New-Object System.Collections.Generic.List[string]
$passed = 0

# Turn 1 has the modem on Port1 as station A, turn 2 the one on Port2.
function Invoke-Scenarios([int]$turn, [hashtable]$more) {
    $common = @{ NoBuild = $true }
    if ($turn -eq 1) { $common.Modem = $modem1; $common.Modem2 = $modem2 } else { $common.Modem = $modem2; $common.Modem2 = $modem1 }
    if ($Sim) {
        $common.Sim = $true
    } else {
        $common.Cable = $true
        $common.Port1 = if ($turn -eq 1) { $Port1 } else { $Port2 }
        $common.Port2 = if ($turn -eq 1) { $Port2 } else { $Port1 }
    }
    Write-Line "-- $($common.Modem) as station A, $(Get-Date -Format HH:mm)"
    $failed = @(Invoke-Rig $common $more)
    if ($failed.Count -gt 0 -and $failed[0] -ne "?") {
        Write-Line "-- once more: $($failed -join ', ')"
        $again = $more.Clone()
        $again.Only = $failed
        $first = $failed
        $failed = @(Invoke-Rig $common $again)
        if ($failed.Count -eq 0 -or $failed[0] -ne "?") {
            foreach ($name in $first | Where-Object { $failed -notcontains $_ }) { $once.Add("part $part, $($common.Modem) as station A: $name") }
        }
    }
    foreach ($name in $failed -replace '^\?$', 'the run broke off, see above') { $twice.Add("part $part, $($common.Modem) as station A: $name") }
}

# Returns the names of those that failed, or "?" when the run itself broke off.
function Invoke-Rig([hashtable]$common, [hashtable]$more) {
    $failed = @()
    $results = 0
    & (Join-Path $PSScriptRoot "testStations.ps1") @common @more | ForEach-Object {
        Write-Line $_
        if ($_ -match '^\s*(ok|FAIL)\s+(\S+)\s+[\d.,]+ s') {
            $results++
            if ($Matches[1] -eq "ok") { $script:passed++ } else { $failed += $Matches[2] }
        }
    }
    if ($LASTEXITCODE -ne 0 -and $failed.Count -eq 0) { return "?" }
    if ($results -eq 0) { return "?" }
    return $failed
}

# Each modem by itself. PK-232s both at once, because each has its own port. PTCs call and send FEC here, and on 2026-12-29 each heard
# the other over the cable, so they take turns.
function Invoke-Alone {
    $running = foreach ($one in @(@($modem1, $Port1, "a"), @($modem2, $Port2, "b"))) {
        $check = Start-Check $one[0] $one[1] $one[2]
        if ($ptcs.Count -gt 0) { $check.Process.WaitForExit() }
        # On 2026-12-29 both began in the same instant, and one couldn't open its port.
        Start-Sleep -Seconds 5
        $check
    }
    $again = @()
    foreach ($check in $running) {
        if (-not (Wait-Check $check)) { $again += @($check) }
    }
    foreach ($check in $again) {
        Write-Line "-- once more: $($check.Name)"
        $second = Start-Check $check.Modem $check.Port "$($check.Letter)2"
        if (Wait-Check $second) { $once.Add("part $part, $($check.Name) by itself") } else { $twice.Add("part $part, $($check.Name) by itself. See $($second.Out).txt") }
    }
}

function Start-Check([string]$modem, [string]$port, [string]$letter) {
    $name = if ($Sim) { "SIM1" } else { $port.ToUpper() }
    $out = Join-Path $run "alone-$letter-$modem-$name"
    $class = if ($modem -eq "pk232") { "Pk232Check" } else { "Ptc2Check" }
    $words = @("--enable-native-access=ALL-UNNAMED", "-cp", "`"$testJar`"", "com.pactorratt.alpha.testrig.$class", $name, "`"$out`"")
    if ($class -eq "Ptc2Check") { $words += "--no-radio" }
    if ($modem -eq "ptc2e") { $words += "--ptc2e" }
    $process = Start-Process java -ArgumentList $words -NoNewWindow -PassThru -RedirectStandardOutput "$out.txt" -RedirectStandardError "$out.err"
    # Without this, Windows PowerShell forgets the exit code.
    [void]$process.Handle
    return [pscustomobject]@{ Name = "$modem on $name"; Modem = $modem; Port = $port; Letter = $letter; Out = $out; Process = $process }
}

function Wait-Check($check) {
    $check.Process.WaitForExit()
    $lines = @(Get-Content "$($check.Out).txt" -Encoding UTF8)
    $ok = @($lines | Where-Object { $_ -match '^ok' }).Count
    Write-Line "$($check.Name): $ok ok, exit $($check.Process.ExitCode)"
    $lines | Where-Object { $_ -match '^FAIL|FAILED|warn' } | ForEach-Object { Write-Line "   $_" }
    if ($check.Process.ExitCode -ne 0) { return $false }
    $script:passed++
    return $true
}

# PR is Packet, PT is Pactor. PactorRATT refuses both, so this is done as another program would.
function Set-PtcMode([string]$command) {
    if ($Sim) { Write-Line "${command}: only with a real PTC-IIe"; return }
    $said = & python (Join-Path $PSScriptRoot "src\test\ptc2\ptc2e_packet.py") $Port2.ToUpper() $command
    $said | ForEach-Object { Write-Line $_ }
    if ($LASTEXITCODE -ne 0) { $twice.Add("part $part, $command didn't work. Switch the PTC-IIe off and on") }
}

# Whatever the others don't think of. Half an hour with each as station A.
function Invoke-Wander {
    Invoke-Scenarios 1 @{ Only = "wander"; Minutes = 30 }
    Invoke-Scenarios 2 @{ Only = "wander"; Minutes = 30 }
    Invoke-Scenarios 1 @{ Only = "clash"; Minutes = 15 }
}

# ---- the parts of each setup

$links = "call-answered,call-answered-listening,call-incoming,call-no-answer,call-cancel,call-longpath,text-both-ways,text-long," +
    "cho-*,seize,disc-*,emergency-*,close-*,abort-*,fec-normal,fec-cq,fec-abort"

$tries = @("try-*")
if ($Quiet) { $tries += "!try-chobell" }

$all = switch ($Setup) {
    "pk232" {
        @{ Name = "Each PK-232 by itself: settings, crash, backup. Nothing is transmitted"; Do = { Invoke-Alone } }
        @{ Name = "All 44 scenarios against the recordings, both ways round"; Do = {
                Invoke-Scenarios 1 @{ Compare = "src\test\resources\pk232-baseline" }
                Invoke-Scenarios 2 @{ Compare = "src\test\resources\pk232-baseline-swapped" } } }
        @{ Name = "Long and broken-off ones, with the new check every 15 seconds"; Do = {
                Invoke-Scenarios 1 @{ Only = "five-minutes-link", "fec-long", "leftover-text", "leftover-text-fec", "disconnect-calling", "disconnect-fec" } } }
        @{ Name = "On-air reports switched on: the TNC gets the same commands"; Do = {
                Invoke-Scenarios 1 @{ Only = "call-answered", "text-both-ways", "fec-cq"; WithReports = $true; Compare = "src\test\resources\pk232-baseline" } } }
        @{ Name = "Settings that wait for a try, both ways round"; Do = {
                Invoke-Scenarios 1 @{ Only = $tries }
                Invoke-Scenarios 2 @{ Only = $tries } } }
        @{ Name = "A random mix, half an hour each way round, and changeovers that clash, both ways round"; Do = {
                Invoke-Wander
                Invoke-Scenarios 2 @{ Only = "clash"; Minutes = 15 } } }
    }
    "ptc" {
        @{ Name = "Each PTC by itself: settings, crash, FEC, calls, MAXERR 255"; Do = { Invoke-Alone } }
        @{ Name = "All 35 scenarios against the recordings, both ways round"; Do = {
                Invoke-Scenarios 1 @{ Compare = "src\test\resources\ptc2-baseline" }
                Invoke-Scenarios 2 @{ Compare = "src\test\resources\ptc2-baseline-swapped" } } }
        @{ Name = "Text left over, Modem > Disconnect while sending, long FEC"; Do = {
                Invoke-Scenarios 1 @{ Only = "leftover-text", "leftover-text-fec", "disconnect-calling", "disconnect-fec", "fec-long" }
                Invoke-Scenarios 2 @{ Only = "leftover-text", "leftover-text-fec", "disconnect-calling", "disconnect-fec", "fec-long" } } }
        @{ Name = "TONES, now set by the driver, and calls right after an unanswered one"; Do = {
                Invoke-Scenarios 1 @{ Only = "on-air-tones", "on-air-quiet" }
                Invoke-Scenarios 2 @{ Only = "on-air-tones", "on-air-quiet" } } }
        @{ Name = "On-air reports switched on: the modem gets the same commands"; Do = {
                Invoke-Scenarios 1 @{ Only = "call-answered", "text-both-ways", "fec-cq"; WithReports = $true; Compare = "src\test\resources\ptc2-baseline" } } }
        @{ Name = "Settings that wait for a try, both ways round"; Do = {
                Invoke-Scenarios 1 @{ Only = $tries }
                Invoke-Scenarios 2 @{ Only = $tries } } }
        @{ Name = "A PTC-IIe that another program left in Packet. If it fails, switch the PTC-IIe off and on"; Do = {
                Set-PtcMode "PR"
                try { Invoke-Scenarios 2 @{ Only = "call-incoming", "call-answered" } } finally { Set-PtcMode "PT" } } }
        @{ Name = "A random mix, half an hour each way round, and changeovers that clash"; Do = { Invoke-Wander } }
        @{ Name = "What was left over on 2026-12-30: all on-air reports, the long text in 10 links, and clashes the other way round"; Do = {
                Invoke-Scenarios 1 @{ Only = "on-air-listening", "on-air-frequency", "on-air-cq", "on-air-status", "on-air-link", "on-air-qrt",
                    "on-air-exit-linked", "on-air-settings", "on-air-server-down", "five-minutes-link", "five-minutes-cq" }
                Invoke-Scenarios 1 @{ Only = "text-repeat" }
                Invoke-Scenarios 2 @{ Only = "clash"; Minutes = 15 } } }
    }
    "mixed" {
        @{ Name = "The first link between a PK-232 and a PTC-II, with compressed text"; Stop = $true; Do = {
                Invoke-Scenarios 1 @{ Only = "call-answered", "text-both-ways", "text-long" } } }
        @{ Name = "Links, changeovers and FEC, both ways round"; Do = {
                Invoke-Scenarios 1 @{ Only = $links }
                Invoke-Scenarios 2 @{ Only = $links } } }
        @{ Name = "The PK-232's answerback, asked for by the PTC"; Do = {
                Invoke-Scenarios 1 @{ Only = "try-aab" } } }
        @{ Name = "A random mix, half an hour each way round, and changeovers that clash, both ways round"; Do = {
                Invoke-Wander
                Invoke-Scenarios 2 @{ Only = "clash"; Minutes = 15 } } }
    }
}
$all = @($all)
for ($i = 0; $i -lt $all.Count; $i++) { $all[$i].Number = $i + 1 }
$chosen = @($all | Where-Object { $_.Number -ge $From -and (-not $Parts -or $Parts -contains $_.Number) })
if ($chosen.Count -eq 0) { throw "-Setup $Setup has the parts 1 to $($all.Count)." }

# ---- the run

if (-not $NoBuild -or -not (Test-Path $testJar)) {
    Write-Host "Building the test jar, with all unit tests. That takes some minutes, and nothing goes to the modems yet."
    # A timing test that fails under load gets a second try. Only for this script: the setting goes with it.
    $env:MAVEN_ARGS = "-Dsurefire.rerunFailingTestsCount=1"
    try { & (Join-Path $PSScriptRoot "testStations.ps1") -List | Out-Null } finally { $env:MAVEN_ARGS = $null }
    if ($LASTEXITCODE -ne 0) { throw "The build failed, so nothing was sent to the modems." }
}
New-Item -ItemType Directory -Force -Path $run | Out-Null

# Standby would stop the tests halfway. This holds only as long as the script runs.
$signature = '[DllImport("kernel32.dll")] public static extern uint SetThreadExecutionState(uint esFlags);'
$awake = Add-Type -MemberDefinition $signature -Name Awake -Namespace LiveTests -PassThru
[void]$awake::SetThreadExecutionState([uint32]"0x80000003")

Write-Line "$(if ($Sim) { 'SIMULATED ' })$Setup, $(Get-Date -Format 'yyyy-MM-dd HH:mm'), $(Get-Commit)"
if ((Get-CimInstance Win32_Battery -ErrorAction SilentlyContinue).BatteryStatus -eq 1) {
    Write-Line "ON BATTERY. Plug the charger in: timing goes wrong on battery."
}
Write-Line "Leave the PC, the modems and the test windows alone until it says finished."

$delaysSet = $false
$part = 0
try {
    foreach ($one in $chosen) {
        $part = $one.Number
        Write-Line ""
        Write-Line "== Part $part of $($all.Count): $($one.Name)"
        if ($ptcs.Count -gt 0 -and -not $delaysSet -and -not $Sim) {
            $delaysSet = $true
            if (-not (Invoke-Delays "set")) { throw "The PTCs didn't take their delays and CHOBELL 0, so no call would work." }
        }
        $before = $twice.Count
        try {
            & $one.Do
        } catch {
            Write-Line "This part broke off: $_"
            $twice.Add("part $part broke off: $_")
        }
        if ($one.Stop -and $twice.Count -gt $before) {
            Write-Line "Stopped here: without this, the other parts can't work."
            break
        }
    }
} finally {
    if ($delaysSet) {
        Write-Line ""
        Write-Line "== The PTCs' own delays and bell again"
        if (-not (Invoke-Delays "back")) {
            Write-Line "NOT PUT BACK. Run: .\liveTests.ps1 -Setup $Setup -Port1 $Port1 -Port2 $Port2 -PutBack"
            $twice.Add("a PTC doesn't have its own TXDELAY, CSDELAY and CHOBELL again")
        }
    }
    [void]$awake::SetThreadExecutionState([uint32]"0x80000000")
    Write-Line ""
    Write-Line "== Finished $(Get-Date -Format HH:mm): $passed passed, $($twice.Count) failed twice"
    $twice | ForEach-Object { Write-Line "   $_" }
    if ($once.Count -gt 0) {
        Write-Line "Failed once, then passed. Look at why:"
        $once | ForEach-Object { Write-Line "   $_" }
    }
    Write-Line "All of this is in $run\summary.txt"
}
exit $(if ($twice.Count -eq 0) { 0 } else { 1 })
