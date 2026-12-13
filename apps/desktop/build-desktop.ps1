param(
    [ValidateSet('Release', 'Debug')][string]$BuildType = 'Release',
    [string]$QtPrefix = $(if ($env:IRIS_QT_PREFIX) { $env:IRIS_QT_PREFIX } else { 'D:\Dev\SDKs\Qt\6.8.3\msvc2022_64' }),
    [string]$LibMpvDir = 'D:\Dev\Caches\tool-downloads\libmpv\20261111',
    [switch]$SkipRust,
    [switch]$ForceConfigure
)
$ErrorActionPreference = 'Stop'
$workspace = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$build = Join-Path $PSScriptRoot 'build'
$profile = $BuildType.ToLowerInvariant()
$bridge = Join-Path $workspace "target/$profile/iris_desktop_bridge.dll"
$vswhere = Join-Path ${env:ProgramFiles(x86)} 'Microsoft Visual Studio/Installer/vswhere.exe'
$vs = & $vswhere -latest -products '*' -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath
if (!$vs) { throw 'Visual Studio 2022 x64 C++ tools were not found.' }
$vcvars = Join-Path $vs 'VC/Auxiliary/Build/vcvars64.bat'
$environment = & cmd.exe /d /c "call `"$vcvars`" >nul && set"
if ($LASTEXITCODE) { throw "vcvars64 failed with exit code $LASTEXITCODE" }
foreach ($line in $environment) {
    if ($line -match '^([^=]+)=(.*)$') {
        [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2], 'Process')
    }
}
$cmakeTools = Join-Path $vs 'Common7/IDE/CommonExtensions/Microsoft/CMake'
$env:Path = "$(Join-Path $cmakeTools 'CMake/bin');$(Join-Path $cmakeTools 'Ninja');$env:Path"
if (!(Test-Path "$QtPrefix/lib/cmake/Qt6/Qt6Config.cmake")) { throw "Qt kit not found: $QtPrefix" }
if (!(Test-Path "$LibMpvDir/libmpv-2.dll")) { throw "libmpv-2.dll not found: $LibMpvDir" }

if (!$SkipRust) {
    Push-Location $workspace
    try {
        $cargoArgs = @('build', '-p', 'iris-desktop-bridge', '--lib', '--target-dir', (Join-Path $workspace 'target'))
        if ($BuildType -eq 'Release') { $cargoArgs += '--release' }
        & cargo @cargoArgs
        if ($LASTEXITCODE) { throw "Cargo failed with exit code $LASTEXITCODE" }
        if (!(Test-Path $bridge)) { throw "Rust bridge was not produced: $bridge" }
    } finally { Pop-Location }
}

$configure = @('-S', $PSScriptRoot, '-B', $build, '-G', 'Ninja',
    "-DCMAKE_BUILD_TYPE=$BuildType", "-DCMAKE_PREFIX_PATH=$QtPrefix",
    "-DMPV_INCLUDE_DIR=$LibMpvDir/include", "-DMPV_RUNTIME_DLL=$LibMpvDir/libmpv-2.dll",
    "-DIRIS_BRIDGE_DLL=$bridge")
if ($ForceConfigure) { $configure = @('--fresh') + $configure }
& cmake @configure
if ($LASTEXITCODE) { throw "CMake configuration failed with exit code $LASTEXITCODE" }
& cmake --build $build --target irisoptic_desktop
if ($LASTEXITCODE) { throw "CMake build failed with exit code $LASTEXITCODE" }
if (Test-Path $bridge) { Copy-Item $bridge (Join-Path $build 'iris_desktop_bridge.dll') -Force }
Write-Output (Join-Path $build 'irisoptic_desktop.exe')
