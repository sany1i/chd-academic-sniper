# 构建 Project_6 的 Android 版（一键）
#
# 工具链在 D:\AndroidToolchain（独立目录，不属于任何项目），
# 本脚本按「环境变量 → 默认路径」的顺序自动查找，换机器时改环境变量即可。
#
# 用法:
#   .\build.ps1                 # 构建 debug + release，并跑单元测试
#   .\build.ps1 -Task test      # 只跑单元测试
#   .\build.ps1 -Task debug     # 只构建 debug
#   .\build.ps1 -Clean          # 先清理再构建
#   .\build.ps1 -Install        # 构建后通过 adb 安装到已连接的手机

param(
    [ValidateSet('all', 'debug', 'release', 'test')]
    [string]$Task = 'all',

    [switch]$Clean,

    [switch]$Install
)

$ErrorActionPreference = 'Stop'

$toolchain = 'D:\AndroidToolchain'
$projectRoot = $PSScriptRoot            # ...\Project_6\android
$appDir = Join-Path $projectRoot 'app'

function Find-Jdk {
    if ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME 'bin\java.exe'))) { return $env:JAVA_HOME }
    $fallback = Join-Path $toolchain 'jdk17'
    if (Test-Path (Join-Path $fallback 'bin\java.exe')) { return $fallback }
    throw "找不到 JDK。请设置 JAVA_HOME，或确认 $fallback 存在。"
}

function Find-Sdk {
    if ($env:ANDROID_HOME -and (Test-Path $env:ANDROID_HOME)) { return $env:ANDROID_HOME }
    if ($env:ANDROID_SDK_ROOT -and (Test-Path $env:ANDROID_SDK_ROOT)) { return $env:ANDROID_SDK_ROOT }
    # local.properties 里的 sdk.dir
    $lp = Join-Path $projectRoot 'local.properties'
    if (Test-Path $lp) {
        $line = Select-String -Path $lp -Pattern '^\s*sdk\.dir\s*=' | Select-Object -First 1
        if ($line) {
            $p = ($line.Line -split '=', 2)[1].Trim() -replace '\\', '\'
            if (Test-Path $p) { return $p }
        }
    }
    $fallback = Join-Path $toolchain 'android-sdk'
    if (Test-Path $fallback) { return $fallback }
    throw "找不到 Android SDK。请设置 ANDROID_HOME，或确认 $fallback 存在。"
}

function Find-Gradle {
    if ($env:GRADLE_HOME -and (Test-Path (Join-Path $env:GRADLE_HOME 'bin\gradle.bat'))) {
        return Join-Path $env:GRADLE_HOME 'bin\gradle.bat'
    }
    $onPath = Get-Command gradle -ErrorAction SilentlyContinue
    if ($onPath) { return $onPath.Source }
    $fallback = Join-Path $toolchain 'gradle-8.9\bin\gradle.bat'
    if (Test-Path $fallback) { return $fallback }
    throw "找不到 Gradle。请设置 GRADLE_HOME，或确认 $fallback 存在。"
}

$jdk = Find-Jdk
$sdk = Find-Sdk
$gradle = Find-Gradle

$env:JAVA_HOME = $jdk
$env:ANDROID_HOME = $sdk

Write-Host "========================================================"
Write-Host " 构建 Android 版 · 学术活动抢票助手"
Write-Host "========================================================"
Write-Host "  JDK    : $jdk"
Write-Host "  SDK    : $sdk"
Write-Host "  Gradle : $gradle"
Write-Host "  任务   : $Task$(if ($Clean) { ' (+clean)' })"
Write-Host ""

# 组装任务列表
$tasks = @()
if ($Clean) { $tasks += 'clean' }
switch ($Task) {
    'all' { $tasks += @('assembleDebug', 'assembleRelease', 'testDebugUnitTest') }
    'debug' { $tasks += 'assembleDebug' }
    'release' { $tasks += 'assembleRelease' }
    'test' { $tasks += 'testDebugUnitTest' }
}

& $gradle -p $projectRoot @tasks --console=plain
$code = $LASTEXITCODE
if ($code -ne 0) {
    Write-Host ""
    Write-Host "构建失败（退出码 $code）。" -ForegroundColor Red
    exit $code
}

# 汇报产物
Write-Host ""
Write-Host "--------------------------------------------------------"
Write-Host " 构建产物（Gradle 标准路径）"
Write-Host "--------------------------------------------------------"
$apkDirs = @('release', 'debug') | ForEach-Object { Join-Path $appDir "build\outputs\apk\$_" }
Get-ChildItem $apkDirs -Filter *.apk -ErrorAction SilentlyContinue |
    ForEach-Object { Write-Host ("  {0,-24} {1,7:N2} MB   {2}" -f $_.Name, ($_.Length / 1MB), $_.FullName) }

# ---- 导出到 dist\android\：构建目录可能被清理，这里留一份稳定的成品 ----
# 需要版本来命名；直接从 build.gradle.kts 里读 versionName，避免两处各写一份而漂移。
$verLine = Select-String -Path (Join-Path $appDir 'build.gradle.kts') -Pattern 'versionName\s*=\s*"([^"]+)"' |
    Select-Object -First 1
$ver = if ($verLine) { $verLine.Matches[0].Groups[1].Value } else { 'unknown' }

$exportDir = Join-Path (Split-Path $projectRoot -Parent) 'dist\android'
if (Test-Path $exportDir) {
    New-Item -ItemType Directory -Path $exportDir -Force | Out-Null
    $exported = @()
    foreach ($v in @('release', 'debug')) {
        $src = Join-Path $appDir "build\outputs\apk\$v\app-$v.apk"
        if (Test-Path $src) {
            $dst = Join-Path $exportDir "CHD_Academic_Sniper_Android_v${ver}_$v.apk"
            Copy-Item $src $dst -Force
            $exported += $dst
        }
    }
    if ($exported.Count -gt 0) {
        Write-Host ""
        Write-Host "--------------------------------------------------------"
        Write-Host " ★ 可直接传到手机安装的成品（构建目录被清理也不会丢）"
        Write-Host "--------------------------------------------------------"
        $exported | ForEach-Object {
            Write-Host ("  {0,7:N2} MB   {1}" -f ((Get-Item $_).Length / 1MB), $_)
        }
        Write-Host ""
        Write-Host "  安装：把上面 release 那个传到手机 → 点击安装（需允许「未知来源」）"
    }
}

$testXml = Join-Path $appDir 'build\test-results\testDebugUnitTest\TEST-com.chd.academicsniper.EngineRegressionTest.xml'
if (Test-Path $testXml) {
    [xml]$x = Get-Content $testXml
    Write-Host ("  回归测试: {0} 通过 / {1} 失败" -f `
        ([int]$x.testsuite.tests - [int]$x.testsuite.failures - [int]$x.testsuite.errors), $x.testsuite.failures)
}

if ($Install) {
    $adb = Join-Path $sdk 'platform-tools\adb.exe'
    if (-not (Test-Path $adb)) { Write-Host "找不到 adb，跳过安装。" -ForegroundColor Yellow; exit 0 }
    $apk = Join-Path $appDir 'build\outputs\apk\release\app-release.apk'
    if (-not (Test-Path $apk)) { $apk = Join-Path $appDir 'build\outputs\apk\debug\app-debug.apk' }
    Write-Host "通过 adb 安装 $apk ..."
    & $adb install -r $apk
}