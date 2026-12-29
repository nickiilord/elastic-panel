# 一键启动演示：启动本地模拟 Elasticsearch、写入演示数据源并打开 elastic-panel。
# 仅用于开发演示，不会连接真实 Elasticsearch。
$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $PSScriptRoot
$jdk = Join-Path $root '.tools\jdk\jdk-27.0.1.1+4'
$java = Join-Path $jdk 'bin\java.exe'
$classes = Join-Path $root 'target\classes'
$libDir = Join-Path $root 'target\lib'
$demoDir = Join-Path $root '.demo-data'

if (-not (Test-Path $java)) {
    throw "未找到 JDK 27：$java。请先运行 scripts\setup-tools.ps1。"
}
if (-not (Test-Path $classes) -or -not (Test-Path $libDir)) {
    throw '未找到构建产物。请先运行 build.cmd 或 mvn clean package。'
}

$mockProcess = $null
$portInUse = $false
try {
    $connection = Get-NetTCPConnection -LocalPort 9200 -State Listen -ErrorAction SilentlyContinue
    $portInUse = $null -ne $connection
} catch {
    $portInUse = $false
}

if (-not $portInUse) {
    Write-Host '启动本地模拟 Elasticsearch（127.0.0.1:9200）...'
    $mockProcess = Start-Process -FilePath 'python' -ArgumentList @('scripts\mock_es.py', '--port', '9200') `
        -WorkingDirectory $root -PassThru -WindowStyle Hidden
    for ($i = 0; $i -lt 20; $i++) {
        Start-Sleep -Milliseconds 300
        try {
            $connection = Get-NetTCPConnection -LocalPort 9200 -State Listen -ErrorAction SilentlyContinue
            if ($null -ne $connection) { break }
        } catch {
            # 端口尚未监听，继续等待。
        }
    }
} else {
    Write-Host '检测到 127.0.0.1:9200 已有服务在监听，直接复用。'
}

try {
    Write-Host '写入演示数据源...'
    & $java "-Delasticpanel.dataDir=$demoDir" -cp "$classes;$libDir\*" "$root\scripts\SeedDemoData.java"
    if ($LASTEXITCODE -ne 0) {
        throw '写入演示数据源失败。'
    }

    $fxJars = Get-ChildItem (Join-Path $env:USERPROFILE '.m2\repository\org\openjfx') -Recurse `
        -Filter '*-27.0.1.1-win.jar' | Select-Object -ExpandProperty FullName
    if (-not $fxJars) {
        throw '未找到 JavaFX 27.0.1.1 Windows 依赖，请先运行 build.cmd。'
    }
    $modulePath = $fxJars -join ';'
    $runtimeJars = Get-ChildItem $libDir -Filter '*.jar' |
        Where-Object { $_.Name -notmatch '^javafx-' } |
        Select-Object -ExpandProperty FullName
    $classPath = "$classes;" + ($runtimeJars -join ';')

    Write-Host '启动 elastic-panel（演示数据目录：.demo-data）...'
    & $java --module-path $modulePath --add-modules javafx.controls `
        --enable-native-access=javafx.graphics "-Delasticpanel.dataDir=$demoDir" `
        -cp $classPath com.elasticpanel.Launcher
} finally {
    if ($null -ne $mockProcess -and -not $mockProcess.HasExited) {
        Write-Host '停止本地模拟 Elasticsearch...'
        Stop-Process -Id $mockProcess.Id -Force -ErrorAction SilentlyContinue
    }
}
