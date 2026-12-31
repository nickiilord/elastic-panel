$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $PSScriptRoot
$version = [regex]::Match((Get-Content (Join-Path $root 'pom.xml') -Raw), '<version>([^<]+)</version>').Groups[1].Value
if (-not $version) {
    throw 'Cannot read project version from pom.xml'
}

$localJdk = Join-Path $root '.tools\jdk\jdk-27.0.1.1+4'
$jdk = if (Test-Path (Join-Path $localJdk 'bin\jpackage.exe')) {
    $localJdk
} elseif ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME 'bin\jpackage.exe'))) {
    $env:JAVA_HOME
} else {
    $localJdk
}
$jpackage = Join-Path $jdk 'bin\jpackage.exe'
if (-not (Test-Path $jpackage)) {
    throw "jpackage not found: $jpackage. Install JDK 27 and set JAVA_HOME."
}
$env:JAVA_HOME = $jdk
$env:Path = "$jdk\bin;$env:Path"

$mvn = if (Test-Path (Join-Path $root '.tools\apache-maven-3.9.16\bin\mvn.cmd')) {
    Join-Path $root '.tools\apache-maven-3.9.16\bin\mvn.cmd'
} else {
    'mvn.cmd'
}

Write-Host '==> Maven build'
& $mvn -B -ntp clean package
if ($LASTEXITCODE -ne 0) {
    throw 'Maven build failed'
}

$stage = Join-Path $root 'target\package-input'
$dist = Join-Path $root 'dist'
Remove-Item $stage -Recurse -Force -ErrorAction SilentlyContinue
Remove-Item $dist -Recurse -Force -ErrorAction SilentlyContinue
New-Item $stage -ItemType Directory -Force | Out-Null
New-Item $dist -ItemType Directory -Force | Out-Null

Copy-Item (Join-Path $root "target\elastic-panel-$version.jar") $stage
Get-ChildItem (Join-Path $root 'target\lib') -Filter '*.jar' |
    Where-Object { $_.Name -notmatch '^javafx-' } |
    Copy-Item -Destination $stage

$modules = 'javafx.controls,java.sql,java.net.http'
$upgradeUuid = '050dd660-c803-4873-8511-e07862154299'
$common = @(
    '--name', 'elastic-panel',
    '--app-version', $version,
    '--dest', $dist,
    '--input', $stage,
    '--main-jar', "elastic-panel-$version.jar",
    '--main-class', 'com.elasticpanel.Launcher',
    '--module-path', (Join-Path $root 'target\lib'),
    '--add-modules', $modules,
    '--java-options', '--enable-native-access=javafx.graphics',
    '--icon', (Join-Path $root 'packaging\icons\app.ico'),
    '--vendor', 'elastic-panel',
    '--description', 'Elasticsearch desktop client',
    '--copyright', 'Copyright (c) 2026 elastic-panel'
)
$appImageArgs = $common + @(
    '--jlink-options', '--strip-native-commands --strip-debug --no-man-pages --no-header-files --compress zip-6'
)

Write-Host '==> Building portable app-image'
& $jpackage --type app-image @appImageArgs
if ($LASTEXITCODE -ne 0) {
    throw 'app-image build failed'
}

Write-Host '==> Building EXE installer'
& $jpackage --type exe @common `
    --win-per-user-install `
    --win-menu `
    --win-shortcut `
    --win-dir-chooser `
    --win-menu-group 'elastic-panel' `
    --win-upgrade-uuid $upgradeUuid
if ($LASTEXITCODE -ne 0) {
    throw 'EXE installer build failed. Install WiX Toolset v3.14 or v4/v5 and ensure it is on PATH.'
}

Write-Host '==> Building MSI installer'
& $jpackage --type msi @common `
    --win-menu `
    --win-shortcut `
    --win-dir-chooser `
    --win-menu-group 'elastic-panel' `
    --win-upgrade-uuid $upgradeUuid
if ($LASTEXITCODE -ne 0) {
    throw 'MSI installer build failed. Install WiX Toolset v3.14 or v4/v5 and ensure it is on PATH.'
}

if ($env:WINDOWS_CERTIFICATE -and $env:WINDOWS_CERTIFICATE_PASSWORD) {
    Write-Host '==> Signing with Authenticode certificate'
    $signtoolPath = $null
    $signtoolCommand = Get-Command signtool.exe -ErrorAction SilentlyContinue
    if ($signtoolCommand) {
        $signtoolPath = $signtoolCommand.Source
    }
    if (-not $signtoolPath) {
        $kits = Join-Path ${env:ProgramFiles(x86)} 'Windows Kits\10\bin'
        if (Test-Path $kits) {
            $found = Get-ChildItem $kits -Recurse -Filter signtool.exe -ErrorAction SilentlyContinue |
                Sort-Object FullName -Descending |
                Select-Object -First 1
            if ($found) {
                $signtoolPath = $found.FullName
            }
        }
    }
    if (-not $signtoolPath) {
        throw 'signtool.exe not found; cannot sign Windows installers'
    }
    $certPath = Join-Path $env:TEMP 'elastic-panel-signing.pfx'
    try {
        [IO.File]::WriteAllBytes($certPath, [Convert]::FromBase64String($env:WINDOWS_CERTIFICATE))
        $targets = @()
        $targets += Get-ChildItem $dist -Filter '*.exe' -File
        $targets += Get-ChildItem $dist -Filter '*.msi' -File
        $appExe = Join-Path $dist 'elastic-panel\elastic-panel.exe'
        if (Test-Path $appExe) {
            $targets += Get-Item $appExe
        }
        foreach ($target in $targets) {
            & $signtoolPath sign /fd SHA256 /tr 'http://timestamp.digicert.com' /td SHA256 `
                /f $certPath /p $env:WINDOWS_CERTIFICATE_PASSWORD $target.FullName
            if ($LASTEXITCODE -ne 0) {
                throw "Signing failed: $($target.FullName)"
            }
        }
    } finally {
        Remove-Item $certPath -Force -ErrorAction SilentlyContinue
    }
} else {
    Write-Host 'WINDOWS_CERTIFICATE / WINDOWS_CERTIFICATE_PASSWORD not configured; skipping Windows signing.'
}

Write-Host '==> Packaging complete'
Get-ChildItem $dist | Select-Object Name, Length | Format-Table -AutoSize
