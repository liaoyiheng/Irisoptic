param(
    [ValidateSet('debug', 'release')]
    [string]$Profile = 'debug',
    [ValidateSet('arm64-v8a', 'armeabi-v7a', 'x86_64')]
    [string[]]$Abis = @('arm64-v8a'),
    [switch]$SkipBindgen
)

$ErrorActionPreference = 'Stop'
$ndk = $env:ANDROID_NDK_HOME
if (-not $ndk) { $ndk = 'D:\Dev\SDKs\Android\ndk\27.3.13750724' }
if (-not (Test-Path -LiteralPath $ndk -PathType Container)) {
    throw "Android NDK directory does not exist: $ndk"
}
if ($Abis.Count -eq 0) { throw 'At least one ABI is required.' }

$abiMap = @{
    'arm64-v8a'   = @{ Triple = 'aarch64-linux-android';   EnvUpper = 'AARCH64_LINUX_ANDROID';   EnvLower = 'aarch64_linux_android';   ClangPrefix = 'aarch64-linux-android23';  SysrootArch = 'aarch64-linux-android' }
    'armeabi-v7a' = @{ Triple = 'armv7-linux-androideabi'; EnvUpper = 'ARMV7_LINUX_ANDROIDEABI'; EnvLower = 'armv7_linux_androideabi'; ClangPrefix = 'armv7a-linux-androideabi23'; SysrootArch = 'arm-linux-androideabi' }
    'x86_64'      = @{ Triple = 'x86_64-linux-android';    EnvUpper = 'X86_64_LINUX_ANDROID';    EnvLower = 'x86_64_linux_android';    ClangPrefix = 'x86_64-linux-android23';   SysrootArch = 'x86_64-linux-android' }
}

$llvmBin = Join-Path $ndk 'toolchains\llvm\prebuilt\windows-x86_64\bin'
$sysroot = (Join-Path $ndk 'toolchains\llvm\prebuilt\windows-x86_64\sysroot') -replace '\\', '/'
$clangIncItem = Get-ChildItem (Join-Path $ndk 'toolchains\llvm\prebuilt\windows-x86_64\lib\clang') -Directory -ErrorAction SilentlyContinue | Select-Object -First 1
$clangInc = if ($clangIncItem) { (Join-Path $clangIncItem.FullName 'include') -replace '\\', '/' } else { '' }
$llvmAr = Join-Path $llvmBin 'llvm-ar.exe'
$llvmRanlib = Join-Path $llvmBin 'llvm-ranlib.exe'
$clangExe = Join-Path $llvmBin 'clang.exe'

$savedEnv = @{}
function Set-TempEnv([string]$Name, [string]$Value) {
    if (-not $savedEnv.ContainsKey($Name)) {
        $savedEnv[$Name] = [Environment]::GetEnvironmentVariable($Name, 'Process')
    }
    [Environment]::SetEnvironmentVariable($Name, $Value, 'Process')
}

Push-Location (Split-Path -Parent $PSScriptRoot)
try {
    Set-TempEnv 'ANDROID_NDK_HOME' $ndk
    if (-not $env:LIBCLANG_PATH -and (Test-Path 'C:\Program Files\LLVM\bin\libclang.dll')) {
        Set-TempEnv 'LIBCLANG_PATH' 'C:\Program Files\LLVM\bin'
    }
    if (Test-Path $clangExe) {
        Set-TempEnv 'CLANG_PATH' $clangExe
    }

    $jniDir = 'apps/android/core-bridge/src/main/jniLibs'
    $kotlinDir = 'apps/android/core-bridge/src/main/kotlin'

    foreach ($abi in $Abis) {
        $info = $abiMap[$abi]
        $cc = Join-Path $llvmBin "$($info.ClangPrefix)-clang.cmd"
        $cxx = Join-Path $llvmBin "$($info.ClangPrefix)-clang++.cmd"
        $bindgenArgs = "--sysroot=$sysroot -I$sysroot/usr/include/$($info.SysrootArch)"
        if ($clangInc) { $bindgenArgs = "$bindgenArgs -isystem $clangInc" }

        Set-TempEnv "CC_$($info.EnvLower)" $cc
        Set-TempEnv "CXX_$($info.EnvLower)" $cxx
        Set-TempEnv "AR_$($info.EnvLower)" $llvmAr
        Set-TempEnv "RANLIB_$($info.EnvLower)" $llvmRanlib
        Set-TempEnv "CARGO_TARGET_$($info.EnvUpper)_LINKER" $cc
        Set-TempEnv "CARGO_TARGET_$($info.EnvUpper)_AR" $llvmAr
        Set-TempEnv "BINDGEN_EXTRA_CLANG_ARGS_$($info.EnvLower)" $bindgenArgs
        if ($abi -in @('arm64-v8a', 'x86_64')) {
            $rustflagsName = "CARGO_TARGET_$($info.EnvUpper)_RUSTFLAGS"
            $rustflags = [Environment]::GetEnvironmentVariable($rustflagsName, 'Process')
            Set-TempEnv $rustflagsName ("$rustflags -C link-arg=-Wl,-z,max-page-size=16384".Trim())
        }

        $cargoArgs = @('build', '--target', $info.Triple, '-p', 'iris-ffi', '--lib')
        if ($Profile -eq 'release') { $cargoArgs += '--release' }
        & cargo @cargoArgs
        if ($LASTEXITCODE -ne 0) { throw "Android core build failed for $abi ($LASTEXITCODE)." }

        $builtSo = Join-Path "target\$($info.Triple)\$Profile" 'libiris_ffi.so'
        $destDir = Join-Path $jniDir $abi
        New-Item -ItemType Directory -Force -Path $destDir | Out-Null
        Copy-Item -LiteralPath $builtSo -Destination (Join-Path $destDir 'libiris_ffi.so') -Force
    }

    if (-not $SkipBindgen) {
        $library = Join-Path $jniDir "$($Abis[0])/libiris_ffi.so"
        & cargo run -p iris-uniffi-bindgen -- generate --library $library --language kotlin --out-dir $kotlinDir
        if ($LASTEXITCODE -ne 0) { throw "Kotlin bindgen failed ($LASTEXITCODE)." }
    }
} finally {
    Pop-Location
    foreach ($kv in $savedEnv.GetEnumerator()) {
        [Environment]::SetEnvironmentVariable($kv.Key, $kv.Value, 'Process')
    }
}
