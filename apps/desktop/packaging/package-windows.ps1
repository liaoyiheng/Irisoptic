[CmdletBinding()]
param(
    [string]$QtPrefix = '',
    [string]$BuildDir = '',
    [string]$OutputDir = '',
    [string]$Version = '',
    [switch]$DryRun,
    [switch]$BuildInstaller,
    [switch]$KeepStage
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

function Resolve-QtPrefixPath {
    param([string]$ExplicitPrefix)

    $rawCandidates = @(
        $ExplicitPrefix,
        $env:IRIS_QT_PREFIX,
        $env:QT_ROOT_DIR,
        $env:Qt6_DIR,
        $env:QT_PREFIX,
        'D:\Dev\SDKs\Qt\6.8.3\msvc2022_64'
    )
    $checked = New-Object System.Collections.Generic.List[string]

    foreach ($raw in $rawCandidates) {
        if (-not $raw) {
            continue
        }
        $cand = $raw.Trim().TrimEnd('\', '/')
        if ($cand -match '^(.*)[\\/]+lib[\\/]+cmake[\\/]+Qt6$') {
            $cand = $Matches[1]
        }
        $checked.Add($cand)
        if ($cand -and (Test-Path -LiteralPath (Join-Path $cand 'bin\windeployqt.exe') -PathType Leaf)) {
            return (Resolve-Path -LiteralPath $cand).Path
        }
    }

    throw "windeployqt.exe not found. Checked Qt prefixes: $($checked -join ', ')"
}

function Resolve-FirstExistingFile {
    param(
        [string]$Label,
        [string[]]$Candidates
    )

    foreach ($cand in $Candidates) {
        if ($cand -and (Test-Path -LiteralPath $cand -PathType Leaf)) {
            return (Resolve-Path -LiteralPath $cand).Path
        }
    }

    throw "$Label not found. Checked: $($Candidates -join ', ')"
}

function Find-MsvcCrtDir {
    $vsRoots = New-Object System.Collections.Generic.List[string]
    $vswhere = 'C:\Program Files (x86)\Microsoft Visual Studio\Installer\vswhere.exe'
    if (Test-Path -LiteralPath $vswhere -PathType Leaf) {
        $detected = & $vswhere -latest -products * -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath 2>$null
        foreach ($path in @($detected)) {
            if ($path) {
                $vsRoots.Add($path.Trim())
            }
        }
    }
    foreach ($fallback in @(
        'C:\Program Files (x86)\Microsoft Visual Studio\2022\BuildTools',
        'C:\Program Files\Microsoft Visual Studio\2022\Enterprise',
        'C:\Program Files\Microsoft Visual Studio\2022\Professional',
        'C:\Program Files\Microsoft Visual Studio\2022\Community'
    )) {
        $vsRoots.Add($fallback)
    }

    foreach ($root in ($vsRoots | Select-Object -Unique)) {
        $redistBase = Join-Path $root 'VC\Redist\MSVC'
        if (-not (Test-Path -LiteralPath $redistBase -PathType Container)) {
            continue
        }
        $crtDir = Get-ChildItem -LiteralPath $redistBase -Directory -ErrorAction SilentlyContinue |
            Sort-Object Name -Descending |
            ForEach-Object { Join-Path $_.FullName 'x64\Microsoft.VC143.CRT' } |
            Where-Object { Test-Path -LiteralPath $_ -PathType Container } |
            Select-Object -First 1
        if ($crtDir) {
            return $crtDir
        }
    }

    return $null
}

function Write-Sha256File {
    param(
        [string]$FilePath
    )

    $hash = (Get-FileHash -LiteralPath $FilePath -Algorithm SHA256).Hash.ToLowerInvariant()
    $fileName = Split-Path -Leaf $FilePath
    $shaPath = "$FilePath.sha256"
    $line = "$hash  $fileName"
    [System.IO.File]::WriteAllText($shaPath, "$line`n", (New-Object System.Text.UTF8Encoding($false)))
    return @{
        Hash = $hash
        Path = $shaPath
    }
}

$packagingDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$desktopDir = Split-Path -Parent $packagingDir
$repoRoot = (Resolve-Path -LiteralPath (Join-Path $desktopDir '..\..')).Path
$cmakeFile = Join-Path $desktopDir 'CMakeLists.txt'
$qmlDir = Join-Path $desktopDir 'qml'
$pyHostDir = Join-Path $desktopDir 'py-host'
$jarHostRuntimeDir = Join-Path $desktopDir 'jar-host\build\runtime'

if (-not $BuildDir) {
    $BuildDir = Join-Path $desktopDir 'build'
}
if (-not $OutputDir) {
    $OutputDir = Join-Path $repoRoot 'dist'
}

# Parse version from CMakeLists.txt unless overridden
if (-not $Version) {
    $cmakeText = Get-Content -Raw -Encoding UTF8 -LiteralPath $cmakeFile
    if ($cmakeText -notmatch 'project\s*\(\s*irisoptic_desktop\s+VERSION\s+(\d+)\.(\d+)\.(\d+)') {
        throw "Could not parse PROJECT_VERSION from $cmakeFile"
    }
    $Version = "$($Matches[1]).$($Matches[2]).$($Matches[3])"
}
$numericVersion = if ($Version -match '^(\d+)\.(\d+)\.(\d+)') {
    "$($Matches[1]).$($Matches[2]).$($Matches[3]).0"
} else {
    '0.1.0.0'
}

# Resolve required build outputs and Qt toolchain
$resolvedQtPrefix = Resolve-QtPrefixPath -ExplicitPrefix $QtPrefix
$windeployqt = Join-Path $resolvedQtPrefix 'bin\windeployqt.exe'

$exePath = Resolve-FirstExistingFile -Label 'irisoptic_desktop.exe' -Candidates @(
    (Join-Path $BuildDir 'irisoptic_desktop.exe'),
    (Join-Path $BuildDir 'Release\irisoptic_desktop.exe')
)
$runtimeDir = Split-Path -Parent $exePath

$libmpvDll = Resolve-FirstExistingFile -Label 'libmpv-2.dll' -Candidates @(
    (Join-Path $runtimeDir 'libmpv-2.dll'),
    (Join-Path $desktopDir 'third_party\libmpv\libmpv-2.dll')
)
$bridgeDll = Resolve-FirstExistingFile -Label 'iris_desktop_bridge.dll' -Candidates @(
    (Join-Path $runtimeDir 'iris_desktop_bridge.dll'),
    (Join-Path $repoRoot 'target\release\iris_desktop_bridge.dll'),
    (Join-Path $repoRoot 'target\debug\iris_desktop_bridge.dll')
)

$hasPyHost = Test-Path -LiteralPath $pyHostDir -PathType Container
$hasJarHost = Test-Path -LiteralPath $jarHostRuntimeDir -PathType Container
$crtDir = Find-MsvcCrtDir

$zipFileName = "irisoptic-v$Version-win-x64-portable.zip"
$zipPath = Join-Path $OutputDir $zipFileName
$shaPath = "$zipPath.sha256"
$stageDir = Join-Path $BuildDir ('stage-' + [Guid]::NewGuid().ToString('N'))

Write-Output "=== Irisoptic Windows Packaging ==="
Write-Output "Version                 : $Version (numeric $numericVersion)"
Write-Output "irisoptic_desktop.exe   : $exePath"
Write-Output "windeployqt.exe         : $windeployqt"
Write-Output "libmpv-2.dll            : $libmpvDll"
Write-Output "iris_desktop_bridge.dll : $bridgeDll"
Write-Output "QML directory           : $qmlDir"
Write-Output "py-host directory       : $(if ($hasPyHost) { $pyHostDir } else { '<not found, skipped>' })"
Write-Output "jar-host runtime        : $(if ($hasJarHost) { $jarHostRuntimeDir } else { '<not built, skipped>' })"
Write-Output "MSVC CRT directory      : $(if ($crtDir) { $crtDir } else { '<not found, skipped>' })"
Write-Output "Output ZIP              : $zipPath"
Write-Output "Output SHA-256          : $shaPath"

if ($DryRun) {
    Write-Output ""
    Write-Output "[DryRun] Planned steps (no files copied or created):"
    Write-Output "  1. Create staging directory under $BuildDir"
    Write-Output "  2. Copy irisoptic_desktop.exe, libmpv-2.dll, iris_desktop_bridge.dll"
    Write-Output "  3. Run: `"$windeployqt`" --release --qmldir `"$qmlDir`" --no-translations --no-compiler-runtime <stage>\irisoptic_desktop.exe"
    if ($crtDir) {
        Write-Output "  4. Bundle MSVC 14.3 x64 CRT DLLs from $crtDir"
    }
    if ($hasPyHost) {
        Write-Output "  5. Copy py-host scripts to <stage>\py-host"
    }
    if ($hasJarHost) {
        Write-Output "  6. Copy jar-host runtime to <stage>\jar-host"
    }
    Write-Output "  7. Compress staging directory to $zipPath"
    Write-Output "  8. Compute SHA-256 checksum to $shaPath"
    if ($BuildInstaller) {
        Write-Output "  9. Build Inno Setup installer via ISCC.exe using irisoptic.iss"
    }
    Write-Output "[DryRun] All required binaries and tools verified successfully."
    exit 0
}

New-Item -ItemType Directory -Force -Path $stageDir | Out-Null
New-Item -ItemType Directory -Force -Path $OutputDir | Out-Null

try {
    Write-Output ""
    Write-Output "[1/6] Staging core executable and native DLLs in $stageDir..."
    Copy-Item -LiteralPath $exePath -Destination $stageDir -Force
    Copy-Item -LiteralPath $libmpvDll -Destination $stageDir -Force
    Copy-Item -LiteralPath $bridgeDll -Destination $stageDir -Force

    Write-Output "[2/6] Running windeployqt..."
    $stagedExe = Join-Path $stageDir 'irisoptic_desktop.exe'
    & $windeployqt --release --qmldir $qmlDir --no-translations --no-compiler-runtime $stagedExe
    if ($LASTEXITCODE -ne 0) {
        throw "windeployqt failed with exit code $LASTEXITCODE"
    }

    Write-Output "[3/6] Bundling MSVC CRT and helper hosts..."
    if ($crtDir) {
        foreach ($dll in @('vcruntime140.dll', 'vcruntime140_1.dll', 'msvcp140.dll', 'msvcp140_1.dll', 'msvcp140_2.dll', 'concrt140.dll')) {
            $srcDll = Join-Path $crtDir $dll
            if (Test-Path -LiteralPath $srcDll -PathType Leaf) {
                Copy-Item -LiteralPath $srcDll -Destination $stageDir -Force
            }
        }
    }

    if ($hasPyHost) {
        $stagePyHost = Join-Path $stageDir 'py-host'
        New-Item -ItemType Directory -Force -Path $stagePyHost | Out-Null
        Get-ChildItem -LiteralPath $pyHostDir -File |
            Where-Object { $_.Extension -ne '.pyc' } |
            ForEach-Object { Copy-Item -LiteralPath $_.FullName -Destination $stagePyHost -Force }
    }

    if ($hasJarHost) {
        Copy-Item -LiteralPath $jarHostRuntimeDir -Destination (Join-Path $stageDir 'jar-host') -Recurse -Force
    }

    Write-Output "[4/6] Verifying staged runtime..."
    $requiredStaged = @(
        'irisoptic_desktop.exe',
        'libmpv-2.dll',
        'iris_desktop_bridge.dll',
        'Qt6Core.dll',
        'Qt6Quick.dll'
    )
    foreach ($rel in $requiredStaged) {
        if (-not (Test-Path -LiteralPath (Join-Path $stageDir $rel) -PathType Leaf)) {
            throw "Missing required staged file: $rel"
        }
    }

    Write-Output "[5/6] Creating portable ZIP: $zipPath..."
    if (Test-Path -LiteralPath $zipPath) {
        Remove-Item -LiteralPath $zipPath -Force
    }
    Compress-Archive -Path (Join-Path $stageDir '*') -DestinationPath $zipPath -CompressionLevel Optimal

    Write-Output "[6/6] Computing SHA-256 checksum..."
    $zipSha = Write-Sha256File -FilePath $zipPath
    Write-Output "SHA-256 ($zipFileName): $($zipSha.Hash)"

    if ($BuildInstaller) {
        $isccCandidates = @(
            "$env:LOCALAPPDATA\Programs\Inno Setup 6\ISCC.exe",
            'C:\Program Files (x86)\Inno Setup 6\ISCC.exe',
            'C:\Program Files\Inno Setup 6\ISCC.exe'
        )
        $iscc = $isccCandidates | Where-Object { Test-Path -LiteralPath $_ -PathType Leaf } | Select-Object -First 1
        if (-not $iscc) {
            throw 'Inno Setup 6 (ISCC.exe) not found.'
        }
        $issFile = Join-Path $packagingDir 'irisoptic.iss'
        & $iscc "/DMyAppVersion=$Version" "/DMyAppNumericVersion=$numericVersion" "/DMyStageDir=$stageDir" "/DMyOutputDir=$OutputDir" $issFile
        if ($LASTEXITCODE -ne 0) {
            throw "ISCC failed with exit code $LASTEXITCODE"
        }
        $setupExe = Join-Path $OutputDir "irisoptic-v$Version-win-x64-setup.exe"
        if (Test-Path -LiteralPath $setupExe -PathType Leaf) {
            $setupSha = Write-Sha256File -FilePath $setupExe
            Write-Output "SHA-256 ($(Split-Path -Leaf $setupExe)): $($setupSha.Hash)"
        }
    }

    Write-Output ""
    Write-Output "=== Packaged Artifacts in $OutputDir ==="
    Get-ChildItem -LiteralPath $OutputDir -Filter "irisoptic-v$Version-win-x64*" |
        Sort-Object Name |
        Format-Table Name, @{ n = 'SizeMB'; e = { '{0:N2}' -f ($_.Length / 1MB) } }, LastWriteTime -AutoSize
} finally {
    if (-not $KeepStage -and (Test-Path -LiteralPath $stageDir)) {
        Remove-Item -LiteralPath $stageDir -Recurse -Force -ErrorAction SilentlyContinue
    }
}
