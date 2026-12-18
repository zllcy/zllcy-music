<#
.SYNOPSIS
    将 ZLLCY MUSIC 打包为 Windows 可执行程序。

.DESCRIPTION
    使用 Maven 构建项目，再通过 JDK 21 自带的 jpackage 生成：
      - 免安装便携版：dist\ZLLCY MUSIC\ZLLCY MUSIC.exe（自带 Java 运行时）
      - 便携版压缩包：dist\ZLLCY-MUSIC-<版本>-windows-x64.zip
    指定 -Installer 时，还会生成 EXE 安装包（需要 WiX Toolset v3）。

.PARAMETER Installer
    生成 EXE 安装包。需要安装 WiX Toolset v3，并把它的 bin 目录加入 PATH。

.PARAMETER NoZip
    跳过便携版压缩包。

.PARAMETER Console
    生成带控制台窗口的程序，便于查看运行日志，仅用于调试。

.PARAMETER JdkPath
    指定 JDK 21 根目录。默认依次使用 JAVA_HOME、PATH 中的 jpackage。

.PARAMETER MavenPath
    指定 mvn.cmd 的路径。默认依次从 PATH、MAVEN_HOME、M2_HOME 中查找。

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File package\package-windows.ps1

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File package\package-windows.ps1 -Installer
#>
[CmdletBinding()]
param(
    [switch]$Installer,
    [switch]$NoZip,
    [switch]$Console,
    [string]$JdkPath,
    [string]$MavenPath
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
$vendor = 'zllcy'
$distDir = Join-Path $root 'dist'
$stageDir = Join-Path $root 'target\package'
$inputDir = Join-Path $stageDir 'input'
$iconPath = Join-Path $stageDir 'app.ico'
$jpackageTemp = Join-Path $stageDir 'jpackage-tmp'
$imageDir = Join-Path $distDir $appName
$exePath = Join-Path $imageDir ($appName + '.exe')
$zipPath = $null
$installerPath = $null

function Write-Step([string]$message) {
    Write-Host ''
    Write-Host "==> $message" -ForegroundColor Cyan
}

function Fail([string]$message) {
    throw $message
}

function Invoke-Native {
    param(
        [string]$FilePath,
        [string[]]$Arguments
    )
    & $FilePath @Arguments
    if ($LASTEXITCODE -ne 0) {
        Fail "命令执行失败（退出码 $LASTEXITCODE）：$FilePath"
    }
}

# 判断目录是否为带 jpackage 的 JDK 21。
function Test-Jdk21 {
    param([string]$JdkHome)
    if (-not $JdkHome) {
        return $false
    }
    $jpackage = Join-Path $JdkHome 'bin\jpackage.exe'
    if (-not (Test-Path -LiteralPath $jpackage)) {
        return $false
    }
    try {
        $version = (& $jpackage --version 2>$null | Select-Object -First 1)
    }
    catch {
        return $false
    }
    return ($version -and $version.Trim() -match '^21(\.|$)')
}

# 查找 JDK 21，返回 JDK 根目录。
function Resolve-Jdk {
    param([string]$Preferred)
    if ($Preferred) {
        if (-not (Test-Jdk21 -JdkHome $Preferred)) {
            Fail "指定的 JDK 不是有效的 JDK 21：$Preferred"
        }
        return $Preferred
    }

    $candidates = New-Object System.Collections.Generic.List[string]
    if ($env:JAVA_HOME) {
        $candidates.Add($env:JAVA_HOME)
    }
    if ($env:JDK_HOME) {
        $candidates.Add($env:JDK_HOME)
    }
    $jpackageCommand = Get-Command jpackage.exe -ErrorAction SilentlyContinue
    if ($jpackageCommand) {
        $candidates.Add((Split-Path (Split-Path $jpackageCommand.Source -Parent) -Parent))
    }

    # 在常见安装目录中查找：机器上的 JAVA_HOME 可能仍指向旧版本，需要自动找到 JDK 21。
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
        $searchRoots += @(
            (Join-Path $env:LOCALAPPDATA 'Programs\Eclipse Adoptium'),
            (Join-Path $env:LOCALAPPDATA 'Programs\Microsoft')
        )
    }
    foreach ($searchRoot in $searchRoots) {
        if (Test-Path -LiteralPath $searchRoot) {
            foreach ($dir in Get-ChildItem -LiteralPath $searchRoot -Directory -ErrorAction SilentlyContinue) {
                $candidates.Add($dir.FullName)
            }
        }
    }

    foreach ($candidate in $candidates) {
        if (Test-Jdk21 -JdkHome $candidate) {
            return $candidate
        }
    }
    Fail '未找到 JDK 21。请安装 JDK 21，或用 -JdkPath 指定 JDK 21 目录。'
}

# 查找 Maven 可执行文件。
function Resolve-Maven {
    param([string]$Preferred)
    if ($Preferred) {
        if (Test-Path -LiteralPath $Preferred) {
            return (Resolve-Path -LiteralPath $Preferred).Path
        }
        Fail "指定的 Maven 路径不存在：$Preferred"
    }
    $command = Get-Command mvn.cmd -ErrorAction SilentlyContinue
    if (-not $command) {
        $command = Get-Command mvn -ErrorAction SilentlyContinue
    }
    if ($command) {
        return $command.Source
    }
    foreach ($mavenHome in @($env:MAVEN_HOME, $env:M2_HOME)) {
        if ($mavenHome) {
            $candidate = Join-Path $mavenHome 'bin\mvn.cmd'
            if (Test-Path -LiteralPath $candidate) {
                return $candidate
            }
        }
    }
    Fail '未找到 Maven。请把 mvn.cmd 加入 PATH、设置 MAVEN_HOME，或用 -MavenPath 指定。'
}

# 从应用自带的 PNG 图标生成多尺寸 .ico，保证 exe 图标与界面内图标一致。
function New-AppIcon {
    param(
        [string[]]$PngFiles,
        [string]$OutputPath
    )

    $signature = @(137, 80, 78, 71, 13, 10, 26, 10)
    $images = New-Object System.Collections.Generic.List[object]
    foreach ($file in $PngFiles) {
        $bytes = [IO.File]::ReadAllBytes($file)
        if ($bytes.Length -lt 24) {
            Fail "图标文件无效：$file"
        }
        for ($i = 0; $i -lt $signature.Count; $i++) {
            if ($bytes[$i] -ne $signature[$i]) {
                Fail "不是 PNG 文件：$file"
            }
        }
        $width = ([int]$bytes[16] -shl 24) -bor ([int]$bytes[17] -shl 16) -bor ([int]$bytes[18] -shl 8) -bor [int]$bytes[19]
        $height = ([int]$bytes[20] -shl 24) -bor ([int]$bytes[21] -shl 16) -bor ([int]$bytes[22] -shl 8) -bor [int]$bytes[23]
        if ($width -ne $height) {
            Fail "图标必须是正方形：$file"
        }
        if ($width -lt 1 -or $width -gt 256) {
            continue
        }
        $images.Add([pscustomobject]@{
            Size = $width
            Bytes = $bytes
        })
    }
    if ($images.Count -eq 0) {
        Fail '没有可用的 PNG 图标（需要 1~256 像素的正方形 PNG）。'
    }

    $sorted = @($images | Sort-Object Size)
    $stream = [IO.File]::Open($OutputPath, [IO.FileMode]::Create)
    $writer = New-Object IO.BinaryWriter($stream)
    try {
        # ICO 头：保留位、类型（1 = 图标）、图像数量。
        $writer.Write([UInt16]0)
        $writer.Write([UInt16]1)
        $writer.Write([UInt16]$sorted.Count)

        # 每条目录项 16 字节，PNG 数据紧跟在目录之后。
        $offset = 6 + 16 * $sorted.Count
        foreach ($image in $sorted) {
            $dimension = if ($image.Size -ge 256) { 0 } else { $image.Size }
            $writer.Write([byte]$dimension)
            $writer.Write([byte]$dimension)
            $writer.Write([byte]0)       # 调色板颜色数
            $writer.Write([byte]0)       # 保留位
            $writer.Write([UInt16]1)     # 颜色平面
            $writer.Write([UInt16]32)    # 位深
            $writer.Write([UInt32]$image.Bytes.Length)
            $writer.Write([UInt32]$offset)
            $offset += $image.Bytes.Length
        }
        foreach ($image in $sorted) {
            $writer.Write([byte[]]$image.Bytes)
        }
        $writer.Flush()
    }
    finally {
        $writer.Dispose()
    }
}

# 查找 WiX Toolset v3；jpackage 生成 exe/msi 安装包时需要 candle.exe 和 light.exe。
function Find-WixDirectory {
    $command = Get-Command candle.exe -ErrorAction SilentlyContinue
    if ($command) {
        return (Split-Path $command.Source -Parent)
    }
    $candidates = New-Object System.Collections.Generic.List[string]
    foreach ($base in @(${env:ProgramFiles(x86)}, $env:ProgramFiles)) {
        if ($base) {
            foreach ($version in @('v3.14', 'v3.11', 'v3.10', 'v3.8')) {
                $candidates.Add((Join-Path $base "WiX Toolset $version\bin"))
            }
        }
    }
    foreach ($candidate in $candidates) {
        if (Test-Path -LiteralPath (Join-Path $candidate 'candle.exe')) {
            return $candidate
        }
    }
    return $null
}

# ---------- 工具链 ----------

$jdkHome = Resolve-Jdk -Preferred $JdkPath
$jpackage = Join-Path $jdkHome 'bin\jpackage.exe'
$mvn = Resolve-Maven -Preferred $MavenPath

$env:JAVA_HOME = $jdkHome
$env:Path = (Join-Path $jdkHome 'bin') + ';' + $env:Path

$jpackageVersion = (& $jpackage --version | Select-Object -First 1).Trim()
if ($jpackageVersion -notmatch '^21(\.|$)') {
    Fail "需要 JDK 21，当前 jpackage 版本为 $jpackageVersion。"
}
Write-Host "JDK：$jdkHome（jpackage $jpackageVersion）"
Write-Host "Maven：$mvn"

# 安装包需要 WiX v3，这里提前检查，避免构建完才发现缺少依赖。
$wixBin = $null
if ($Installer) {
    Write-Step '检查 WiX Toolset'
    $wixBin = Find-WixDirectory
    if (-not $wixBin) {
        Fail @'
未找到 WiX Toolset v3，无法生成 EXE 安装包。
请安装 WiX Toolset v3.11 或 v3.14：
  https://github.com/wixtoolset/wix3/releases
安装后把 WiX 的 bin 目录加入 PATH，再重新运行本脚本。
如果只需要免安装版本，可去掉 -Installer 参数。
'@
    }
    Write-Host "WiX：$wixBin"
    $env:Path = $wixBin + ';' + $env:Path
}

# ---------- 构建 ----------

[xml]$rootPom = Get-Content -LiteralPath (Join-Path $root 'pom.xml') -Raw -Encoding UTF8
[xml]$desktopPom = Get-Content -LiteralPath (Join-Path $root 'desktop\pom.xml') -Raw -Encoding UTF8
$version = [string]$rootPom.project.version
$artifactId = [string]$desktopPom.project.artifactId
if (-not $version -or -not $artifactId) {
    Fail '无法读取 pom.xml 中的版本号或 artifactId。'
}
$jarName = "$artifactId-$version.jar"
$desktopTarget = Join-Path $root 'desktop\target'

Write-Step "构建 $appName $version（Windows 版本）"
Invoke-Native -FilePath $mvn -Arguments @('-B', '-DskipTests', 'clean', 'package')

Write-Step '复制应用与运行时依赖'
New-Item -ItemType Directory -Force -Path $inputDir | Out-Null
Copy-Item -LiteralPath (Join-Path $desktopTarget $jarName) -Destination $inputDir
Copy-Item -Path (Join-Path $desktopTarget 'lib\*.jar') -Destination $inputDir

Write-Step '生成应用图标'
$iconResources = Join-Path $root 'desktop\src\main\resources\com\zllcy\music\images'
$iconFiles = @()
foreach ($size in @(16, 20, 24, 32, 40, 48, 64, 128, 256)) {
    $candidate = Join-Path $iconResources "app-icon-$size.png"
    if (Test-Path -LiteralPath $candidate) {
        $iconFiles += $candidate
    }
}
if ($iconFiles.Count -eq 0) {
    Fail '未找到应用图标 PNG（desktop\src\main\resources\com\zllcy\music\images）。'
}
New-AppIcon -PngFiles $iconFiles -OutputPath $iconPath

# ---------- 打包 ----------

$running = @(Get-Process -Name $appName -ErrorAction SilentlyContinue)
if ($running.Count -gt 0) {
    Fail "检测到 $appName 正在运行，请先关闭程序再重新打包。"
}

New-Item -ItemType Directory -Force -Path $distDir | Out-Null
if (Test-Path -LiteralPath $imageDir) {
    Remove-Item -LiteralPath $imageDir -Recurse -Force
}
New-Item -ItemType Directory -Force -Path $jpackageTemp | Out-Null

$commonArgs = @(
    '--name', $appName,
    '--app-version', $version,
    '--vendor', $vendor,
    '--description', 'ZLLCY MUSIC 本地音乐播放器',
    '--input', $inputDir,
    '--main-jar', $jarName,
    '--main-class', 'com.zllcy.music.Launcher',
    '--icon', $iconPath,
    # java.se 不包含 SunEC 提供者；缺少 jdk.crypto.ec 时 HTTPS 会在 TLS 握手阶段失败。
    '--add-modules', 'java.se,jdk.unsupported,jdk.httpserver,jdk.crypto.ec'
)
if ($Console) {
    $commonArgs += '--win-console'
}

Write-Step '生成便携版 Windows 应用'
$appImageArgs = @('--type', 'app-image') + $commonArgs + @('--temp', $jpackageTemp, '--dest', $distDir)
Invoke-Native -FilePath $jpackage -Arguments $appImageArgs

if (-not (Test-Path -LiteralPath $exePath)) {
    Fail "打包完成但未找到可执行文件：$exePath"
}

if (-not $NoZip) {
    Write-Step '压缩便携版'
    $zipPath = Join-Path $distDir "$filePrefix-$version-windows-x64.zip"
    if (Test-Path -LiteralPath $zipPath) {
        Remove-Item -LiteralPath $zipPath -Force
    }
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    [System.IO.Compression.ZipFile]::CreateFromDirectory(
        $imageDir,
        $zipPath,
        [System.IO.Compression.CompressionLevel]::Optimal,
        $true)
}

if ($Installer) {
    $installerDir = Join-Path $distDir 'installer'
    $installerTemp = Join-Path $stageDir 'jpackage-tmp-installer'
    if (Test-Path -LiteralPath $installerDir) {
        Remove-Item -LiteralPath $installerDir -Recurse -Force
    }
    New-Item -ItemType Directory -Force -Path $installerDir | Out-Null
    New-Item -ItemType Directory -Force -Path $installerTemp | Out-Null

    $installerArgs = @('--type', 'exe') + $commonArgs + @(
        '--temp', $installerTemp,
        '--dest', $installerDir,
        '--win-menu',
        '--win-shortcut',
        '--win-dir-chooser',
        '--win-per-user-install'
    )
    Write-Step '生成 EXE 安装包'
    Invoke-Native -FilePath $jpackage -Arguments $installerArgs

    $generatedInstaller = Join-Path $installerDir "$appName-$version.exe"
    if (-not (Test-Path -LiteralPath $generatedInstaller)) {
        Fail "安装包生成结束但未找到文件：$generatedInstaller"
    }
    $installerPath = Join-Path $installerDir "$filePrefix-$version.exe"
    if (Test-Path -LiteralPath $installerPath) {
        Remove-Item -LiteralPath $installerPath -Force
    }
    Rename-Item -LiteralPath $generatedInstaller -NewName (Split-Path -Leaf $installerPath)
}

# ---------- 输出 ----------

Write-Host ''
Write-Host '打包完成。' -ForegroundColor Green
Write-Host "  可执行文件：$exePath"
if ($zipPath) {
    Write-Host "  便携版压缩包：$zipPath"
}
if ($installerPath) {
    Write-Host "  EXE 安装包：$installerPath"
}
Write-Host ''
Write-Host '说明：便携版解压后直接运行 ZLLCY MUSIC.exe；用户配置仍保存在 %USERPROFILE%\.zllcy-music。'
