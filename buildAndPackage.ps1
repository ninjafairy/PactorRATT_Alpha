# Package the shaded jar and copy it to Builds\Most Recent Build.
# The version comes from version.properties, which is set by hand; Maven only reads it.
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

$destDir = Join-Path $PSScriptRoot "Builds\Most Recent Build"
New-Item -ItemType Directory -Force -Path $destDir | Out-Null
$dest = Join-Path $destDir "PactorRATT_Alpha.jar"
Copy-Item -Force $jar $dest

$versionFile = Join-Path $PSScriptRoot "version.properties"
$version = (Select-String -Path $versionFile -Pattern '^pactorrattVersion=(.*)$').Matches[0].Groups[1].Value.Trim()
$idMatch = Select-String -Path $versionFile -Pattern '^experimentalId=(.*)$'
$experimentalId = if ($idMatch) { $idMatch.Matches[0].Groups[1].Value.Trim() } else { "" }
if ($experimentalId) {
    Write-Host "PactorRATT $experimentalId (experimental, from $version) packaged to $dest"
} else {
    Write-Host "PactorRATT $version packaged to $dest"
}
exit 0
