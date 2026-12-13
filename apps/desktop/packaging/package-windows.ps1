param(
    [ValidateSet('Release', 'Debug')][string]$BuildType = 'Release',
    [string]$QtPrefix = $(if ($env:IRIS_QT_PREFIX) { $env:IRIS_QT_PREFIX } else { 'D:\Dev\SDKs\Qt\6.8.3\msvc2022_64' }),
    [switch]$DryRun
)
$ErrorActionPreference = 'Stop'
$desktop = Split-Path -Parent $PSScriptRoot
$workspace = (Resolve-Path (Join-Path $desktop '../..')).Path
$build = Join-Path $desktop 'build'
$profile = $BuildType.ToLowerInvariant()
$exe = Join-Path $build 'irisoptic_desktop.exe'
$mpv = Join-Path $build 'libmpv-2.dll'
$bridge = Join-Path $workspace "target/$profile/iris_desktop_bridge.dll"
if (!(Test-Path $bridge)) { $bridge = Join-Path $build 'iris_desktop_bridge.dll' }
$deploy = Join-Path $QtPrefix 'bin/windeployqt.exe'
foreach ($file in @($exe, $mpv, $deploy)) {
    if (!(Test-Path $file -PathType Leaf)) { throw "Missing packaging input: $file" }
}
if (Test-Path "$build/CMakeCache.txt") {
    $expected = "CMAKE_BUILD_TYPE:STRING=$BuildType"
    if (!(Select-String -LiteralPath "$build/CMakeCache.txt" -Pattern $expected -SimpleMatch -Quiet) -and
        !(Select-String -LiteralPath "$build/CMakeCache.txt" -Pattern "CMAKE_BUILD_TYPE:UNINITIALIZED=$BuildType" -SimpleMatch -Quiet)) {
        throw "Desktop executable must be built with -BuildType $BuildType."
    }
}
if ($DryRun) {
    if (!(Test-Path $bridge)) {
        if ($BuildType -ne 'Debug') { throw "Missing packaging input: $bridge" }
        Write-Output "Rust bridge pending at $bridge (Debug dry run)."
    } else { Write-Output "Found $bridge" }
    Write-Output "Validated $exe, $mpv and $deploy"
    Write-Output 'SMOKE_TEST_OK'
    return
}
if ($BuildType -ne 'Release') { throw 'Portable packages require a Release build.' }
if (!(Test-Path $bridge -PathType Leaf)) { throw "Missing packaging input: $bridge" }
$dist = New-Item -ItemType Directory -Force (Join-Path $workspace 'dist')
$archive = Join-Path $dist.FullName 'irisoptic-v0.1.0-win-x64-portable.zip'
$stage = New-Item -ItemType Directory (Join-Path ([IO.Path]::GetTempPath()) ([guid]::NewGuid().ToString()))
try {
    Copy-Item @($exe, $mpv, $bridge) $stage.FullName
    & $deploy --release --no-compiler-runtime --no-translations --no-system-d3d-compiler --no-system-dxc-compiler --qmldir (Join-Path $desktop 'qml') (Join-Path $stage.FullName 'irisoptic_desktop.exe')
    if ($LASTEXITCODE) { throw "windeployqt failed with exit code $LASTEXITCODE" }
    foreach ($style in @('FluentWinUI3', 'Imagine', 'Material', 'Universal', 'Windows')) {
        $dir = Join-Path $stage.FullName "qml/QtQuick/Controls/$style"
        if (Test-Path $dir) { Remove-Item -Recurse -Force $dir }
        Get-ChildItem -Path $stage.FullName -Filter "Qt6QuickControls2*$style*.dll" -ErrorAction SilentlyContinue | Remove-Item -Force
    }
    foreach ($crt in @('vcruntime140.dll', 'vcruntime140_1.dll', 'msvcp140.dll', 'msvcp140_1.dll', 'msvcp140_2.dll')) {
        $sysDll = Join-Path $env:SystemRoot "System32/$crt"
        if (Test-Path $sysDll -PathType Leaf) { Copy-Item $sysDll $stage.FullName -Force }
    }
    Compress-Archive -Path "$($stage.FullName)/*" -DestinationPath $archive -Force
    $hash = (Get-FileHash $archive -Algorithm SHA256).Hash.ToLowerInvariant()
    "$hash  $([IO.Path]::GetFileName($archive))" | Set-Content -Encoding ASCII "$archive.sha256"
    Write-Output $archive
} finally { Remove-Item -Recurse -Force $stage.FullName }
