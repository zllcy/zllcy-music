<#
.SYNOPSIS
    将 ZLLCY MUSIC 打包为 Android 可安装 APK。

.DESCRIPTION
    使用 Android 端的 Gradle Wrapper 构建发布版 APK（测试签名），并复制到：
      dist\ZLLCY-MUSIC-<版本>-android-universal.apk
    发布版为非调试构建，使用仓库内的测试签名密钥（android\zllcy-test.jks）签名，
    可直接安装到手机或模拟器。
    当前 Android 端为纯 Java 实现，不包含原生库，单个 APK 支持所有 CPU 架构，
    因此文件名中的架构标识为 universal。

.PARAMETER JdkPath
    指定 JDK 17 或更高版本的根目录。默认依次使用 JAVA_HOME、PATH 中的 java
    以及常见安装目录中的 JDK。

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File package\package-android.ps1

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File package\package-android.ps1 -JdkPath "C:\Program Files\Java\jdk-21"
#>
[CmdletBinding()]
param(
    [string]$JdkPath
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

# 统一拦截错误，只输出简洁提示，避免用户看到完整的异常堆栈。
trap {
    Write-Host ''
    Write-Host "打包失败：$($_.Exception.Message)" -ForegroundColor Red
    exit 1
}

$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$appName = 'ZLLCY MUSIC'
$filePrefix = 'ZLLCY-MUSIC'
$androidDir = Join-Path $root 'android'
$distDir = Join-Path $root 'dist'
$gradlew = Join-Path $androidDir 'gradlew.bat'
$localProperties = Join-Path $androidDir 'local.properties'

function Write-Step([string]$message) {
    Write-Host ''
    Write-Host "==> $message" -ForegroundColor Cyan
}

function Fail([string]$message) {
    throw $message
}

# 读取 java.exe 的主版本号，失败返回 0。
function Get-JavaMajor {
    param([string]$JavaExe)
    if (-not $JavaExe -or -not (Test-Path -LiteralPath $JavaExe)) {
        return 0
    }
    $jdkHome = Split-Path (Split-Path $JavaExe -Parent) -Parent
    $releaseFile = Join-Path $jdkHome 'release'
    if (Test-Path -LiteralPath $releaseFile) {
        $versionLine = Get-Content -LiteralPath $releaseFile -ErrorAction SilentlyContinue |
            Where-Object { $_ -match '^JAVA_VERSION="' } |
            Select-Object -First 1
        if ($versionLine) {
            $match = [regex]::Match([string]$versionLine, 'JAVA_VERSION="(\d+)(?:\.(\d+))?')
            if ($match.Success) {
                $first = [int]$match.Groups[1].Value
                if ($first -eq 1 -and $match.Groups[2].Success) {
                    return [int]$match.Groups[2].Value
                }
                return $first
            }
        }
    }
    return 0
}

function Test-Jdk {
    param([string]$JdkHome)
    if (-not $JdkHome) {
        return $false
    }
    return ((Get-JavaMajor (Join-Path $JdkHome 'bin\java.exe')) -ge 17)
}

# 查找 JDK 17+，返回 JDK 根目录。
function Resolve-Jdk {
    param([string]$Preferred)
    if ($Preferred) {
        if (-not (Test-Jdk $Preferred)) {
            Fail "指定的 JDK 不是有效的 JDK 17 或更高版本：$Preferred"
        }
        return (Resolve-Path $Preferred).Path
    }

    $candidates = New-Object System.Collections.Generic.List[string]
    if ($env:JAVA_HOME) {
        $candidates.Add($env:JAVA_HOME)
    }
    if ($env:JDK_HOME) {
        $candidates.Add($env:JDK_HOME)
    }
    $javaCommand = Get-Command java.exe -ErrorAction SilentlyContinue
    if ($javaCommand) {
        $candidates.Add((Split-Path (Split-Path $javaCommand.Source -Parent) -Parent))
    }

    # 在常见安装目录中查找 JDK。
    $searchRoots = @()
    if ($env:ProgramFiles) {
        $searchRoots += @(
            (Join-Path $env:ProgramFiles 'Java'),
            (Join-Path $env:ProgramFiles 'Eclipse Adoptium'),
            (Join-Path $env:ProgramFiles 'Microsoft'),
            (Join-Path $env:ProgramFiles 'Zulu'),
            (Join-Path $env:ProgramFiles 'Amazon Corretto'),
            (Join-Path $env:ProgramFiles 'BellSoft'),
            (Join-Path $env:ProgramFiles 'Semeru'),
            (Join-Path $env:ProgramFiles 'RedHat')
        )
    }
    if ($env:LOCALAPPDATA) {
        $searchRoots += @((Join-Path $env:LOCALAPPDATA 'Programs\Eclipse Adoptium'))
    }
    foreach ($searchRoot in $searchRoots) {
        if (Test-Path -LiteralPath $searchRoot) {
            Get-ChildItem -LiteralPath $searchRoot -Directory -ErrorAction SilentlyContinue |
                Sort-Object Name -Descending |
                ForEach-Object { $candidates.Add($_.FullName) }
        }
    }

    foreach ($candidate in $candidates) {
        if (Test-Jdk $candidate) {
            return (Resolve-Path $candidate).Path
        }
    }
    Fail '未找到 JDK 17 或更高版本。请安装 JDK 21，或通过 -JdkPath 指定 JDK 目录。'
}

Write-Step '检查 Android 构建环境…'
if (-not (Test-Path -LiteralPath $gradlew)) {
    Fail "未找到 Gradle Wrapper：$gradlew"
}
if (-not (Test-Path -LiteralPath $localProperties) -and -not $env:ANDROID_HOME -and -not $env:ANDROID_SDK_ROOT) {
    Fail '未找到 Android SDK。请先在 IDEA 的 SDK Manager 中配置 SDK，或创建 android\local.properties 写入 sdk.dir=<SDK 路径>。'
}

[xml]$rootPom = Get-Content -LiteralPath (Join-Path $root 'pom.xml') -Raw -Encoding UTF8
$version = [string]$rootPom.project.version
if (-not $version) {
    Fail '无法读取 pom.xml 中的版本号。'
}

$jdk = Resolve-Jdk -Preferred $JdkPath
Write-Step "使用 JDK：$jdk"
Write-Step "构建 $appName $version（Android 版本）"
Write-Step '执行 Gradle 构建（:app:assembleRelease），首次构建可能需要较长时间…'

$buildTimer = [System.Diagnostics.Stopwatch]::StartNew()
$previousJavaHome = $env:JAVA_HOME
try {
    $env:JAVA_HOME = $jdk
    # 通过 Start-Process 直接继承控制台输出，构建过程可实时看到 Gradle 的任务日志。
    $gradleProcess = Start-Process -FilePath $gradlew `
        -ArgumentList ':app:assembleRelease', '--console=plain' `
        -WorkingDirectory $androidDir -NoNewWindow -PassThru -Wait
    if ($gradleProcess.ExitCode -ne 0) {
        Fail "Gradle 构建失败（退出码 $($gradleProcess.ExitCode)）。"
    }
}
finally {
    $env:JAVA_HOME = $previousJavaHome
}
$buildTimer.Stop()
Write-Step ("Gradle 构建完成，耗时 {0:N1} 秒" -f $buildTimer.Elapsed.TotalSeconds)
Write-Step '检查并复制 APK 到 dist 目录…'

$apkPath = Join-Path $androidDir 'app\build\outputs\apk\release\app-release.apk'
if (-not (Test-Path -LiteralPath $apkPath)) {
    Fail "构建完成但未找到 APK：$apkPath"
}

New-Item -ItemType Directory -Force -Path $distDir | Out-Null
$arch = 'universal'
$outPath = Join-Path $distDir "$filePrefix-$version-android-$arch.apk"
if (Test-Path -LiteralPath $outPath) {
    Remove-Item -LiteralPath $outPath -Force
}
Copy-Item -LiteralPath $apkPath -Destination $outPath

Write-Host ''
Write-Host '打包完成。' -ForegroundColor Green
Write-Host "  APK：$outPath"
Write-Host ''
Write-Host '说明：当前 APK 为发布版（非调试），使用测试签名，可直接安装到手机（需允许安装未知来源应用）；'
Write-Host '      工程暂未包含原生库，单个 APK 支持所有 CPU 架构，因此架构标识为 universal。'
