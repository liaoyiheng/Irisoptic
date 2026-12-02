[CmdletBinding()]
param(
    [ValidateSet('release', 'debug')]
    [string]$Profile = 'release',

    [string[]]$Abis = @('arm64-v8a', 'armeabi-v7a', 'x86_64'),

    [int]$Platform = 23,

    [switch]$DisableJsRuntime,

    [switch]$SkipBindgen
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

function Resolve-AndroidNdkHome {
    foreach ($envNdk in @($env:ANDROID_NDK_HOME, $env:ANDROID_NDK_LATEST_HOME, $env:ANDROID_NDK_ROOT)) {
        if ($envNdk -and (Test-Path -LiteralPath $envNdk -PathType Container)) {
            return $envNdk
        }
    }

    $ndkRoots = @()
    if ($env:ANDROID_HOME) {
        $ndkRoots += (Join-Path $env:ANDROID_HOME 'ndk')
    }
    if ($env:ANDROID_SDK_ROOT) {
        $ndkRoots += (Join-Path $env:ANDROID_SDK_ROOT 'ndk')
    }
    $ndkRoots += 'D:\Dev\SDKs\Android\ndk'

    foreach ($root in ($ndkRoots | Select-Object -Unique)) {
        if (-not (Test-Path -LiteralPath $root -PathType Container)) {
            continue
        }

        $candidates = @(Get-ChildItem -LiteralPath $root -Directory -ErrorAction SilentlyContinue)
        if ($candidates.Count -eq 0) {
            continue
        }

        $selected = $candidates |
            Sort-Object -Descending -Property {
                $parsed = $null
                if ([version]::TryParse($_.Name, [ref]$parsed)) {
                    $parsed
                } else {
                    [version]'0.0.0.0'
                }
            }, Name |
            Select-Object -First 1

        if ($selected) {
            return $selected.FullName
        }
    }

    throw 'ANDROID_NDK_HOME is not set and no Android NDK directory was found under ANDROID_HOME\ndk, ANDROID_SDK_ROOT\ndk, or D:\Dev\SDKs\Android\ndk.'
}

if (-not $Abis -or $Abis.Count -eq 0) {
    throw 'At least one ABI must be specified via -Abis.'
}

$repoRoot = Split-Path -Parent $PSScriptRoot
$jniLibsDir = Join-Path $repoRoot 'apps\android\core-bridge\src\main\jniLibs'
$kotlinOutDir = Join-Path $repoRoot 'apps\android\core-bridge\src\main\kotlin'

$ndkHome = Resolve-AndroidNdkHome
$env:ANDROID_NDK_HOME = $ndkHome

New-Item -ItemType Directory -Force -Path $jniLibsDir | Out-Null
New-Item -ItemType Directory -Force -Path $kotlinOutDir | Out-Null

Write-Host "Repo root        : $repoRoot"
Write-Host "ANDROID_NDK_HOME : $env:ANDROID_NDK_HOME"
Write-Host "Profile          : $Profile"
Write-Host "Platform         : android-$Platform"
Write-Host "ABIs             : $($Abis -join ', ')"
Write-Host "JS runtime       : $(-not $DisableJsRuntime)"
Write-Host "Skip bindgen     : $SkipBindgen"
Write-Host "jniLibs dir      : $jniLibsDir"
Write-Host "Kotlin out dir   : $kotlinOutDir"

Push-Location $repoRoot
try {
    $ndkArgs = @('ndk')
    foreach ($abi in $Abis) {
        $ndkArgs += @('-t', $abi)
    }
    $ndkArgs += @(
        '-P', $Platform.ToString(),
        '-o', $jniLibsDir,
        'build',
        '-p', 'iris-ffi',
        '--no-default-features'
    )
    if (-not $DisableJsRuntime) {
        $ndkArgs += @('--features', 'js-runtime')
    }
    $ndkArgs += '--lib'
    if ($Profile -eq 'release') {
        $ndkArgs += '--release'
    }

    Write-Host ""
    Write-Host "==> Running: cargo $($ndkArgs -join ' ')"
    & cargo @ndkArgs
    if ($LASTEXITCODE -ne 0) {
        throw "cargo ndk build failed with exit code $LASTEXITCODE."
    }

    if (-not $SkipBindgen) {
        $bindgenAbi = if ($Abis -contains 'arm64-v8a') { 'arm64-v8a' } else { $Abis[0] }
        $bindgenLib = Join-Path (Join-Path $jniLibsDir $bindgenAbi) 'libiris_ffi.so'
        if (-not (Test-Path -LiteralPath $bindgenLib -PathType Leaf)) {
            throw "Expected native library not found for uniffi-bindgen: $bindgenLib"
        }

        $bindgenArgs = @(
            'run',
            '-p', 'iris-uniffi-bindgen',
            '--',
            'generate',
            '--library', $bindgenLib,
            '--language', 'kotlin',
            '--out-dir', $kotlinOutDir
        )

        Write-Host ""
        Write-Host "==> Running: cargo $($bindgenArgs -join ' ')"
        & cargo @bindgenArgs
        if ($LASTEXITCODE -ne 0) {
            throw "uniffi-bindgen generate failed with exit code $LASTEXITCODE."
        }
    }

    Write-Host ""
    Write-Host "==> Built native libraries:"
    foreach ($abi in $Abis) {
        $soPath = Join-Path (Join-Path $jniLibsDir $abi) 'libiris_ffi.so'
        if (-not (Test-Path -LiteralPath $soPath -PathType Leaf)) {
            throw "Expected output library missing: $soPath"
        }
        $soItem = Get-Item -LiteralPath $soPath
        $sizeMb = [math]::Round($soItem.Length / 1MB, 2)
        Write-Host ("  [{0}] {1} ({2:N0} bytes / {3:N2} MB)" -f $abi, $soItem.FullName, $soItem.Length, $sizeMb)
    }

    Write-Host ""
    if ($SkipBindgen) {
        Write-Host "==> Kotlin bindings generation skipped (-SkipBindgen)."
    } else {
        Write-Host "==> Generated Kotlin bindings:"
        $ktFiles = @(Get-ChildItem -LiteralPath $kotlinOutDir -Filter '*.kt' -Recurse -File | Sort-Object FullName)
        if ($ktFiles.Count -eq 0) {
            throw "No .kt files were generated under $kotlinOutDir"
        }
        foreach ($kt in $ktFiles) {
            $sizeKb = [math]::Round($kt.Length / 1KB, 2)
            Write-Host ("  {0} ({1:N0} bytes / {2:N2} KB)" -f $kt.FullName, $kt.Length, $sizeKb)
        }
    }
} finally {
    Pop-Location
}
