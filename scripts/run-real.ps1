# Launch elastic-panel with the test-machine data source stored in .real-data.
# This script does not start the mock Elasticsearch service.
$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $PSScriptRoot
$jdk = Join-Path $root '.tools\jdk\jdk-27.0.1.1+4'
$java = Join-Path $jdk 'bin\java.exe'
$classes = Join-Path $root 'target\classes'
$libDir = Join-Path $root 'target\lib'
$dataDir = Join-Path $root '.real-data'

if (-not (Test-Path $java)) {
    throw "JDK 27 not found: $java. Run scripts\setup-tools.ps1 first."
}
if (-not (Test-Path $classes) -or -not (Test-Path $libDir)) {
    throw 'Build artifacts not found. Run build.cmd first.'
}
if (-not (Test-Path $dataDir)) {
    throw 'Data directory .real-data not found. Run scripts\SeedRealData.java first.'
}

$fxJars = Get-ChildItem (Join-Path $env:USERPROFILE '.m2\repository\org\openjfx') -Recurse `
    -Filter '*-27.0.1.1-win.jar' | Select-Object -ExpandProperty FullName
if (-not $fxJars) {
    throw 'JavaFX 27.0.1.1 Windows dependencies not found. Run build.cmd first.'
}
$modulePath = $fxJars -join ';'
$runtimeJars = Get-ChildItem $libDir -Filter '*.jar' |
    Where-Object { $_.Name -notmatch '^javafx-' } |
    Select-Object -ExpandProperty FullName
$classPath = "$classes;" + ($runtimeJars -join ';')

Write-Host 'Launching elastic-panel with .real-data ...'
& $java --module-path $modulePath --add-modules javafx.controls `
    --enable-native-access=javafx.graphics "-Delasticpanel.dataDir=$dataDir" `
    -cp $classPath com.elasticpanel.Launcher
