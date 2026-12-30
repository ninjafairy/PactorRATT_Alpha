# Build the test jar and run the two-station test rig. See docs\Test_Rig.md.
#
#   .\testStations.ps1 -List                             show the scenarios
#   .\testStations.ps1 -Show <capture file>             print a capture as readable steps
#   .\testStations.ps1 -Sim                              try the rig with simulated TNCs
#   .\testStations.ps1 -Port1 COM5 -Port2 COM6 -Cable    two real PK-232s joined by an audio cable
#   .\testStations.ps1 -Sim -Modem ptc2                  the same with PTC-IIs. -Modem2 is for station B
#
#   .\testStations.ps1 -CheckPtc2 COM13 -NoRadio         one real PTC-II by itself, or -Modem ptc2e for a PTC-IIe. Without -NoRadio nothing is transmitted
#   .\testStations.ps1 -CheckPk232 COM13                 the settings of one real PK-232 by itself, or -Modem pk900 for a PK-900. Nothing is transmitted
#   .\testStations.ps1 -Sim -Only on-air*               on-air reports, to a server on this PC. -Reports <address> passes them on to another
#   .\testStations.ps1 -Sim -Modem ptc2 -Modem2 ptc2e -Only try-*   settings that stay locked until a try on real modems has passed
#   .\testStations.ps1 -Sim -Only wander -Minutes 10    a random mix of everything. -Seed makes the same one again
#
# -Cable says that no radio is connected to either TNC. The test jar stays in target\teststation. It never
# goes in Builds, because Run.txt starts the newest jar there.
param(
    [switch]$List,
    [string]$Show,
    [switch]$Sim,
    [switch]$SimNewFirmware,
    [switch]$SimPatched,
    [string]$Port1,
    [string]$Port2,
    [switch]$Cable,
    [string]$CheckPtc2,
    [string]$CheckPk232,
    [switch]$NoRadio,
    [string]$Call1,
    [string]$Call2,
    [string]$Modem,
    [string]$Modem2,
    [int]$Baud,
    [string[]]$Only,
    [string]$Compare,
    [string]$SaveBaseline,
    [switch]$NoBuild,
    [switch]$WithReports,
    [string]$Reports,
    [int]$Minutes,
    [long]$Seed
)
$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

$station = Join-Path $PSScriptRoot "target\teststation"
$testJar = Join-Path $station "PactorRATT_TestStation.jar"

if (-not $NoBuild -or -not (Test-Path $testJar)) {
    & (Join-Path $PSScriptRoot ".tools\apache-maven-3.9.6\bin\mvn.cmd") -q package
    if ($LASTEXITCODE -ne 0) {
        exit $LASTEXITCODE
    }
    New-Item -ItemType Directory -Force -Path $station | Out-Null
    Copy-Item -Force (Join-Path $PSScriptRoot "target\PactorRATT_Alpha.jar") $testJar

    # The normal jar plus the rig's classes, marked as an experimental build and starting as a station.
    Add-Type -AssemblyName System.IO.Compression
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [System.IO.Compression.ZipFile]::Open($testJar, "Update")
    try {
        $package = "com/pactorratt/alpha/testrig"
        foreach ($class in Get-ChildItem (Join-Path $PSScriptRoot "target\test-classes\$package") -Filter *.class) {
            if ($class.Name -notmatch 'Test(\$.*)?\.class$') {
                [void][System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $class.FullName, "$package/$($class.Name)")
            }
        }
        # What the simulated PTC-II says at its prompt.
        $recording = "ptc2-first-contact/settings-from-terminal.log"
        [void][System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, (Join-Path $PSScriptRoot "target\test-classes\$recording"), $recording)
        foreach ($edit in @(
                @("META-INF/MANIFEST.MF", "(?m)^Main-Class: .*?(\r?)$", 'Main-Class: com.pactorratt.alpha.testrig.StationMain$1'),
                @("build-info.properties", "(?m)^experimentalId=.*?(\r?)$", 'experimentalId=multimodem-test$1'))) {
            $entry = $zip.GetEntry($edit[0])
            $reader = New-Object System.IO.StreamReader($entry.Open())
            $text = $reader.ReadToEnd()
            $reader.Close()
            $entry.Delete()
            if ($text -notmatch $edit[1]) {
                throw "Could not find what to change in $($edit[0])"
            }
            $writer = New-Object System.IO.StreamWriter($zip.CreateEntry($edit[0]).Open())
            $writer.Write(($text -replace $edit[1], $edit[2]))
            $writer.Close()
        }
    } finally {
        $zip.Dispose()
    }
}

if ($CheckPtc2) {
    $out = Join-Path $station ("ptc2-" + (Get-Date -Format "yyyyMMdd-HHmmss"))
    $check = @($CheckPtc2.ToUpper(), $out)
    if ($NoRadio) { $check += "--no-radio" }
    if ($Modem -eq "ptc2e") { $check += "--ptc2e" }
    & java --enable-native-access=ALL-UNNAMED -cp $testJar com.pactorratt.alpha.testrig.Ptc2Check @check
    exit $LASTEXITCODE
}

if ($CheckPk232) {
    $out = Join-Path $station ("pk232-" + (Get-Date -Format "yyyyMMdd-HHmmss") + "-$PID")
    $check = @($CheckPk232.ToUpper(), $out)
    if ($Modem -eq "pk900") { $check += "--pk900" }
    & java --enable-native-access=ALL-UNNAMED -cp $testJar com.pactorratt.alpha.testrig.Pk232Check @check
    exit $LASTEXITCODE
}

$options = @()
if ($List) { $options += "--list" }
if ($Show) { $options += "--show", $Show }
if ($Sim) { $options += "--sim" }
if ($SimNewFirmware) { $options += "--sim-new-firmware" }
if ($SimPatched) { $options += "--sim-patched" }
if ($Cable) { $options += "--cable" }
if ($Port1) { $options += "--port1", $Port1.ToUpper() }
if ($Port2) { $options += "--port2", $Port2.ToUpper() }
if ($Modem) { $options += "--modem", $Modem }
if ($Modem2) { $options += "--modem2", $Modem2 }
if ($Baud) { $options += "--baud", $Baud }
if ($Call1) { $options += "--call1", $Call1.ToUpper() }
if ($Call2) { $options += "--call2", $Call2.ToUpper() }
if ($Only) { $options += "--only", ($Only -join ",") }
if ($Compare) { $options += "--compare", $Compare }
if ($SaveBaseline) { $options += "--save-baseline", $SaveBaseline }
if ($WithReports) { $options += "--with-reports" }
if ($Reports) { $options += "--reports", $Reports }
if (-not $List -and -not $Show) {
    $options += "--out", (Join-Path $station ("run-" + (Get-Date -Format "yyyyMMdd-HHmmss") + "-$PID"))
}
$how = @("--enable-native-access=ALL-UNNAMED")
if ($Minutes) { $how += "-Dptr.testrig.minutes=$Minutes" }
if ($Seed) { $how += "-Dptr.testrig.seed=$Seed" }
& java @how -cp $testJar com.pactorratt.alpha.testrig.RunnerMain @options
exit $LASTEXITCODE
