# Package the shaded jar and move it to Builds as PactorRATT_Alpha_<build number>.jar.
# The build number is what the program shows after "Build:": the version, or the experimental ID on an
# experimental build. Both come from version.properties, which is set by hand; Maven only reads it.
# A jar already in Builds is never replaced. Without a version bump, the new jar stays in target.
$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

$mvn = Join-Path $PSScriptRoot ".tools\apache-maven-3.9.6\bin\mvn.cmd"
if (-not (Test-Path $mvn)) {
    Write-Error "Maven not found at $mvn"
}

& $mvn -q package
if ($LASTEXITCODE -ne 0) {
    exit $LASTEXITCODE
}

$jar = Join-Path $PSScriptRoot "target\PactorRATT_Alpha.jar"
if (-not (Test-Path $jar)) {
    Write-Error "Packaged jar not found at $jar"
}

# The test rig can press this program's buttons from a script, so it must never be in a released jar.
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::OpenRead($jar)
$rig = @($zip.Entries | Where-Object { $_.FullName -like "*/testrig/*" })
$zip.Dispose()
if ($rig.Count -gt 0) {
    Write-Error "The jar contains test rig code, so it was not added to Builds."
}

$versionFile = Join-Path $PSScriptRoot "version.properties"
$version = (Select-String -Path $versionFile -Pattern '^pactorrattVersion=(.*)$').Matches[0].Groups[1].Value.Trim()
$idMatch = Select-String -Path $versionFile -Pattern '^experimentalId=(.*)$'
$experimentalId = if ($idMatch) { $idMatch.Matches[0].Groups[1].Value.Trim() } else { "" }
$buildNumber = if ($experimentalId) { $experimentalId } else { $version }

$destDir = Join-Path $PSScriptRoot "Builds"
New-Item -ItemType Directory -Force -Path $destDir | Out-Null
$dest = Join-Path $destDir "PactorRATT_Alpha_$buildNumber.jar"
if (Test-Path $dest) {
    Write-Host "Build $buildNumber is already in Builds, so it was not replaced. The new jar is $jar"
    Write-Host "To add it to Builds, raise the version in version.properties and run this again."
    exit 0
}
Move-Item $jar $dest

if ($experimentalId) {
    Write-Host "PactorRATT $experimentalId (experimental, from $version) packaged to $dest"
} else {
    Write-Host "PactorRATT $version packaged to $dest"
}
exit 0
