# 下载项目内使用的 JDK 27 与 Maven 3.9.16 到 .tools 目录。
# 只影响当前项目，不修改系统环境变量。
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'

$root = Split-Path -Parent $PSScriptRoot
$tools = Join-Path $root '.tools'
New-Item -ItemType Directory -Force $tools | Out-Null

$jdkHome = Join-Path $tools 'jdk\jdk-27.0.1.1+4'
if (-not (Test-Path (Join-Path $jdkHome 'bin\java.exe'))) {
    Write-Host 'Downloading Temurin JDK 27...'
    $jdkZip = Join-Path $tools 'jdk27.zip'
    Invoke-WebRequest -UseBasicParsing `
        'https://api.adoptium.net/v3/binary/latest/27/ga/windows/x64/jdk/hotspot/normal/eclipse' `
        -OutFile $jdkZip -TimeoutSec 900
    Expand-Archive -Path $jdkZip -DestinationPath (Join-Path $tools 'jdk') -Force
    $found = Get-ChildItem (Join-Path $tools 'jdk') -Directory | Select-Object -First 1
    if ($found) {
        $jdkHome = $found.FullName
    }
}

$mavenHome = Join-Path $tools 'apache-maven-3.9.16'
if (-not (Test-Path (Join-Path $mavenHome 'bin\mvn.cmd'))) {
    Write-Host 'Downloading Apache Maven 3.9.16...'
    $mavenZip = Join-Path $tools 'maven.zip'
    Invoke-WebRequest -UseBasicParsing `
        'https://repo1.maven.org/maven2/org/apache/maven/apache-maven/3.9.16/apache-maven-3.9.16-bin.zip' `
        -OutFile $mavenZip -TimeoutSec 300
    Expand-Archive -Path $mavenZip -DestinationPath $tools -Force
}

Write-Host "JDK:   $jdkHome"
& (Join-Path $jdkHome 'bin\java.exe') -version
Write-Host "Maven: $mavenHome"
$env:JAVA_HOME = $jdkHome
& (Join-Path $mavenHome 'bin\mvn.cmd') -version
