param(
    [string]$QtPrefix = "D:\Dev\SDKs\Qt\6.8.3\msvc2022_64",
    [string]$BuildType = "Release"
)

$ErrorActionPreference = "Stop"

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

$VsRoot = "C:\Program Files (x86)\Microsoft Visual Studio\2022\BuildTools"
$VcVars = Join-Path $VsRoot "VC\Auxiliary\Build\vcvars64.bat"
$CmakeExe = Join-Path $VsRoot "Common7\IDE\CommonExtensions\Microsoft\CMake\CMake\bin\cmake.exe"
$NinjaExe = Join-Path $VsRoot "Common7\IDE\CommonExtensions\Microsoft\CMake\Ninja\ninja.exe"

if (-not (Test-Path $VcVars)) {
    throw "vcvars64.bat not found at: $VcVars"
}
if (-not (Test-Path $CmakeExe)) {
    throw "cmake.exe not found at: $CmakeExe"
}
if (-not (Test-Path $NinjaExe)) {
    throw "ninja.exe not found at: $NinjaExe"
}
if (-not (Test-Path $QtPrefix)) {
    throw "Qt prefix not found at: $QtPrefix"
}
if (-not (Test-Path $MpvDll)) {
    throw "libmpv-2.dll not found at: $MpvDll"
}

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

if (-not (Test-Path $BridgeDll)) {
    throw "iris_desktop_bridge.dll not found at: $BridgeDll"
}
if (-not (Test-Path $BridgeLib)) {
    throw "iris_desktop_bridge.dll.lib not found at: $BridgeLib"
}

New-Item -ItemType Directory -Force -Path $BuildDir | Out-Null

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

Write-Host "[5/5] Building irisoptic_desktop..."
& $CmakeExe --build $BuildDir
if ($LASTEXITCODE -ne 0) {
    throw "CMake build failed"
}

Copy-Item -Force $MpvDll (Join-Path $BuildDir "libmpv-2.dll")
Copy-Item -Force $BridgeDll (Join-Path $BuildDir "iris_desktop_bridge.dll")
Write-Host "Build succeeded: $(Join-Path $BuildDir 'irisoptic_desktop.exe')"
