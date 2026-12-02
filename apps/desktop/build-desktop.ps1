param(
    [string]$QtPrefix = "",
    [string]$BuildType = "Release",
    [switch]$SkipRust,
    [switch]$ForceConfigure
)

$ErrorActionPreference = "Stop"

function Normalize-QtPrefixPath {
    param([string]$RawPath)
    if (-not $RawPath) {
        return $null
    }
    $trimmed = $RawPath.Trim().TrimEnd('\', '/')
    if ($trimmed -match '^(.*)[\\/]+lib[\\/]+cmake[\\/]+Qt6$') {
        return $Matches[1]
    }
    return $trimmed
}

function Resolve-QtPrefixPath {
    param([string]$ExplicitPrefix)

    $candidates = @(
        $ExplicitPrefix,
        $env:IRIS_QT_PREFIX,
        $env:QT_ROOT_DIR,
        $env:Qt6_DIR,
        $env:QT_PREFIX,
        "D:\Dev\SDKs\Qt\6.8.3\msvc2022_64"
    )
    foreach ($raw in $candidates) {
        $norm = Normalize-QtPrefixPath -RawPath $raw
        if ($norm -and (Test-Path -LiteralPath (Join-Path $norm "bin\qmake.exe") -PathType Leaf)) {
            return (Resolve-Path -LiteralPath $norm).Path
        }
        if ($norm -and (Test-Path -LiteralPath (Join-Path $norm "lib\cmake\Qt6\Qt6Config.cmake") -PathType Leaf)) {
            return (Resolve-Path -LiteralPath $norm).Path
        }
    }
    throw "Qt 6 prefix not found. Pass -QtPrefix or set QT_ROOT_DIR / Qt6_DIR."
}

function Resolve-VsRootPath {
    $candidates = New-Object System.Collections.Generic.List[string]
    $vswhere = "C:\Program Files (x86)\Microsoft Visual Studio\Installer\vswhere.exe"
    if (Test-Path -LiteralPath $vswhere -PathType Leaf) {
        $detected = & $vswhere -latest -products * -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath 2>$null
        foreach ($path in @($detected)) {
            if ($path) {
                $candidates.Add($path.Trim())
            }
        }
    }
    foreach ($fallback in @(
        "C:\Program Files (x86)\Microsoft Visual Studio\2022\BuildTools",
        "C:\Program Files\Microsoft Visual Studio\2022\Enterprise",
        "C:\Program Files\Microsoft Visual Studio\2022\Professional",
        "C:\Program Files\Microsoft Visual Studio\2022\Community"
    )) {
        $candidates.Add($fallback)
    }

    foreach ($root in ($candidates | Select-Object -Unique)) {
        $vcvars = Join-Path $root "VC\Auxiliary\Build\vcvars64.bat"
        if (Test-Path -LiteralPath $vcvars -PathType Leaf) {
            return $root
        }
    }
    throw "Visual Studio installation with VC\Auxiliary\Build\vcvars64.bat not found."
}

function Resolve-BuildTool {
    param(
        [string]$ToolName,
        [string[]]$PreferredPaths
    )
    foreach ($path in $PreferredPaths) {
        if ($path -and (Test-Path -LiteralPath $path -PathType Leaf)) {
            return $path
        }
    }
    $cmd = Get-Command $ToolName -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($cmd -and $cmd.Source) {
        return $cmd.Source
    }
    throw "$ToolName not found in Visual Studio or PATH."
}

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$RepoRoot = (Resolve-Path (Join-Path $ScriptDir "..\..")).Path
$BuildDir = Join-Path $ScriptDir "build"
$MpvDir = Join-Path $ScriptDir "third_party\libmpv"
$MpvDll = Join-Path $MpvDir "libmpv-2.dll"
$MpvDef = Join-Path $BuildDir "mpv.def"
$MpvLib = Join-Path $BuildDir "mpv.lib"

$CargoProfile = if ($BuildType -eq "Debug") { "debug" } else { "release" }
$RustTargetDir = Join-Path $RepoRoot ("target\" + $CargoProfile)
$BridgeDll = Join-Path $RustTargetDir "iris_desktop_bridge.dll"
$BridgeLib = Join-Path $RustTargetDir "iris_desktop_bridge.dll.lib"

$QtPrefix = Resolve-QtPrefixPath -ExplicitPrefix $QtPrefix
$VsRoot = Resolve-VsRootPath
$VcVars = Join-Path $VsRoot "VC\Auxiliary\Build\vcvars64.bat"
$CmakeExe = Resolve-BuildTool -ToolName "cmake.exe" -PreferredPaths @(
    (Join-Path $VsRoot "Common7\IDE\CommonExtensions\Microsoft\CMake\CMake\bin\cmake.exe")
)
$NinjaExe = Resolve-BuildTool -ToolName "ninja.exe" -PreferredPaths @(
    (Join-Path $VsRoot "Common7\IDE\CommonExtensions\Microsoft\CMake\Ninja\ninja.exe")
)

if (-not (Test-Path -LiteralPath $MpvDll -PathType Leaf)) {
    throw "libmpv-2.dll not found at: $MpvDll"
}

Write-Host "Using VS root  : $VsRoot"
Write-Host "Using Qt prefix: $QtPrefix"
Write-Host "Using CMake    : $CmakeExe"
Write-Host "Using Ninja    : $NinjaExe"

Write-Host "[1/5] Importing MSVC x64 environment..."
$envLines = cmd.exe /c "`"$VcVars`" >nul && set"
if ($LASTEXITCODE -ne 0) {
    throw "Failed to initialize MSVC environment via vcvars64.bat"
}
foreach ($line in $envLines) {
    $idx = $line.IndexOf("=")
    if ($idx -gt 0) {
        $name = $line.Substring(0, $idx)
        $value = $line.Substring($idx + 1)
        [System.Environment]::SetEnvironmentVariable($name, $value, "Process")
    }
}

if ($SkipRust) {
    Write-Host "[2/5] Skipping Rust build (-SkipRust)."
} else {
    Write-Host "[2/5] Building Rust crate iris-desktop-bridge ($CargoProfile)..."
    Push-Location $RepoRoot
    try {
        if ($CargoProfile -eq "release") {
            & cargo build -p iris-desktop-bridge --lib --release
        } else {
            & cargo build -p iris-desktop-bridge --lib
        }
        if ($LASTEXITCODE -ne 0) {
            throw "cargo build -p iris-desktop-bridge failed"
        }
    } finally {
        Pop-Location
    }
}

if (-not (Test-Path $BridgeDll)) {
    throw "iris_desktop_bridge.dll not found at: $BridgeDll"
}
if (-not (Test-Path $BridgeLib)) {
    throw "iris_desktop_bridge.dll.lib not found at: $BridgeLib"
}

New-Item -ItemType Directory -Force -Path $BuildDir | Out-Null

Write-Host "[1.5/5] Ensuring jar-host runtime is built and synchronized..."
$JarHostDir = Join-Path $RepoRoot "apps\desktop\jar-host"
$JarHostJavaExe = Join-Path $JarHostDir "build\runtime\bin\java.exe"
$JarHostJarFile = Join-Path $JarHostDir "build\libs\irisoptic-jar-host-0.1.0-all.jar"
if (-not (Test-Path -LiteralPath $JarHostJavaExe -PathType Leaf) -or -not (Test-Path -LiteralPath $JarHostJarFile -PathType Leaf)) {
    $BuilderScript = Join-Path $JarHostDir "build-jar-host.ps1"
    if (Test-Path -LiteralPath $BuilderScript -PathType Leaf) {
        Write-Host "jar-host runtime missing. Running build-jar-host.ps1..."
        & powershell -NoProfile -ExecutionPolicy Bypass -File $BuilderScript
        if ($LASTEXITCODE -ne 0) {
            Write-Warning "build-jar-host.ps1 exited with code $LASTEXITCODE. jar-host spiders might fail if JDK is not configured."
        }
    } else {
        Write-Warning "build-jar-host.ps1 not found at $BuilderScript."
    }
}

$DestJarHostRuntime = Join-Path $BuildDir "jar-host\runtime"
$SourceJarHostRuntime = Join-Path $JarHostDir "build\runtime"
$SourceJarHostJar = Join-Path $SourceJarHostRuntime "jar-host.jar"
$DestJarHostJava = Join-Path $DestJarHostRuntime "bin\java.exe"
$DestJarHostJar = Join-Path $DestJarHostRuntime "jar-host.jar"
if (Test-Path -LiteralPath $SourceJarHostRuntime) {
    $needCopyJarHost = $true
    if ((Test-Path -LiteralPath $DestJarHostJava -PathType Leaf) -and (Test-Path -LiteralPath $DestJarHostJar -PathType Leaf)) {
        $srcJarTime = if (Test-Path -LiteralPath $SourceJarHostJar -PathType Leaf) {
            (Get-Item -LiteralPath $SourceJarHostJar).LastWriteTimeUtc
        } else {
            (Get-Item -LiteralPath $SourceJarHostRuntime).LastWriteTimeUtc
        }
        $dstJarTime = (Get-Item -LiteralPath $DestJarHostJar).LastWriteTimeUtc
        $srcJavaTime = (Get-Item -LiteralPath $JarHostJavaExe).LastWriteTimeUtc
        $dstJavaTime = (Get-Item -LiteralPath $DestJarHostJava).LastWriteTimeUtc
        if (($dstJarTime -ge $srcJarTime) -and ($dstJavaTime -ge $srcJavaTime)) {
            $needCopyJarHost = $false
        }
    }
    if ($needCopyJarHost) {
        New-Item -ItemType Directory -Force -Path $DestJarHostRuntime | Out-Null
        Copy-Item -Path "$SourceJarHostRuntime\*" -Destination $DestJarHostRuntime -Recurse -Force
        Write-Host "Copied jar-host runtime to $DestJarHostRuntime"
    } else {
        Write-Host "jar-host runtime up to date, skipping copy."
    }
}

$needMpvLib = $true
if ((Test-Path -LiteralPath $MpvLib -PathType Leaf) -and ((Get-Item -LiteralPath $MpvLib).LastWriteTimeUtc -ge (Get-Item -LiteralPath $MpvDll).LastWriteTimeUtc)) {
    $needMpvLib = $false
}
if ($needMpvLib) {
    Write-Host "[3/5] Generating MSVC import library mpv.lib from libmpv-2.dll..."
    $dumpOut = & dumpbin.exe /nologo /exports $MpvDll
    if ($LASTEXITCODE -ne 0) {
        throw "dumpbin /exports failed for $MpvDll"
    }

    $symbols = New-Object System.Collections.Generic.List[string]
    foreach ($line in $dumpOut) {
        if ($line -match '^\s*\d+\s+[0-9A-Fa-f]+\s+[0-9A-Fa-f]+\s+([A-Za-z0-9_@?$]+)') {
            $symbols.Add($Matches[1])
        }
    }
    if ($symbols.Count -eq 0) {
        throw "No exported symbols parsed from $MpvDll"
    }

    $defLines = New-Object System.Collections.Generic.List[string]
    $defLines.Add("LIBRARY libmpv-2.dll")
    $defLines.Add("EXPORTS")
    foreach ($sym in $symbols) {
        $defLines.Add("    $sym")
    }
    [System.IO.File]::WriteAllLines($MpvDef, $defLines, (New-Object System.Text.UTF8Encoding($false)))

    & lib.exe /nologo /def:$MpvDef /out:$MpvLib /machine:x64
    if ($LASTEXITCODE -ne 0) {
        throw "lib.exe failed to generate $MpvLib"
    }
    Write-Host "Generated $MpvLib ($($symbols.Count) exports)."
} else {
    Write-Host "[3/5] mpv.lib is up to date, skipping import library generation."
}

$BuildNinja = Join-Path $BuildDir "build.ninja"
$CMakeLists = Join-Path $ScriptDir "CMakeLists.txt"
$CMakeCache = Join-Path $BuildDir "CMakeCache.txt"
$needConfigure = $true
if (-not $ForceConfigure -and (Test-Path -LiteralPath $BuildNinja -PathType Leaf) -and (Test-Path -LiteralPath $CMakeCache -PathType Leaf)) {
    $ninjaTime = (Get-Item -LiteralPath $BuildNinja).LastWriteTimeUtc
    $cmakeListsTime = (Get-Item -LiteralPath $CMakeLists).LastWriteTimeUtc
    if ($ninjaTime -gt $cmakeListsTime) {
        $cacheLine = Get-Content -LiteralPath $CMakeCache -ErrorAction SilentlyContinue | Where-Object { $_ -match '^CMAKE_BUILD_TYPE:STRING=(.*)$' } | Select-Object -First 1
        if ($cacheLine -and ($cacheLine -replace '^CMAKE_BUILD_TYPE:STRING=', '') -eq $BuildType) {
            $needConfigure = $false
        }
    }
}

if ($needConfigure) {
    Write-Host "[4/5] Configuring CMake (Ninja)..."
    & $CmakeExe `
        -S $ScriptDir `
        -B $BuildDir `
        -G Ninja `
        "-DCMAKE_MAKE_PROGRAM=$NinjaExe" `
        "-DCMAKE_BUILD_TYPE=$BuildType" `
        "-DCMAKE_PREFIX_PATH=$QtPrefix" `
        "-DMPV_IMPORT_LIB=$MpvLib" `
        "-DIRIS_BRIDGE_IMPORT_LIB=$BridgeLib" `
        "-DIRIS_BRIDGE_DLL=$BridgeDll"
    if ($LASTEXITCODE -ne 0) {
        throw "CMake configure failed"
    }
} else {
    Write-Host "[4/5] build.ninja is up to date, skipping CMake configure."
}

Write-Host "[5/5] Building irisoptic_desktop..."
& $CmakeExe --build $BuildDir
if ($LASTEXITCODE -ne 0) {
    throw "CMake build failed"
}

foreach ($dllPath in @($MpvDll, $BridgeDll)) {
    $destDll = Join-Path $BuildDir (Split-Path -Leaf $dllPath)
    if (-not (Test-Path -LiteralPath $destDll -PathType Leaf) -or ((Get-Item -LiteralPath $dllPath).LastWriteTimeUtc -gt (Get-Item -LiteralPath $destDll).LastWriteTimeUtc)) {
        Copy-Item -Force $dllPath $destDll
    }
}
Write-Host "Build succeeded: $(Join-Path $BuildDir 'irisoptic_desktop.exe')"
