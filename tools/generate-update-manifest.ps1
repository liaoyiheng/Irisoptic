<#
.SYNOPSIS
    Generates a static update-manifest.json (schemaVersion 1) for Irisoptic releases.
.DESCRIPTION
    Computes SHA-256 checksums and byte sizes for provided release artifacts and writes
    a UTF-8 (without BOM) update-manifest.json matching the Irisoptic update contract.
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$Version,

    [int]$VersionCode = 0,

    [string]$Channel = 'stable',

    [string]$MinVersion = '',

    [string]$ReleaseNotes = '',

    [string]$ReleaseNotesFile = '',

    [switch]$Mandatory,

    [Parameter(Mandatory = $true)]
    [string]$BaseUrl,

    [string[]]$MirrorBaseUrls = @(),

    [string]$WindowsInstaller = '',
    [string]$WindowsZip = '',
    [string]$AndroidMobileArm64 = '',
    [string]$AndroidMobileArmv7 = '',
    [string]$AndroidMobileUniversal = '',
    [string]$AndroidTvArm64 = '',
    [string]$AndroidTvArmv7 = '',
    [string]$AndroidTvUniversal = '',

    [string]$OutputPath = 'update-manifest.json'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

function Normalize-BaseUrl {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Url
    )
    $trimmed = $Url.Trim()
    if ([string]::IsNullOrWhiteSpace($trimmed)) {
        throw 'Base URL must not be empty.'
    }
    return $trimmed.TrimEnd('/')
}

function Resolve-ReleaseNotesText {
    param(
        [string]$InlineNotes,
        [string]$NotesFilePath
    )

    $hasInline = -not [string]::IsNullOrEmpty($InlineNotes)
    $hasFile = -not [string]::IsNullOrWhiteSpace($NotesFilePath)

    if ($hasInline -and $hasFile) {
        throw 'Specify either -ReleaseNotes or -ReleaseNotesFile, not both.'
    }

    if ($hasFile) {
        if (-not (Test-Path -LiteralPath $NotesFilePath -PathType Leaf)) {
            throw "Release notes file not found: $NotesFilePath"
        }
        $resolvedNotesPath = (Resolve-Path -LiteralPath $NotesFilePath).Path
        $content = [System.IO.File]::ReadAllText($resolvedNotesPath, [System.Text.Encoding]::UTF8)
        return $content.TrimEnd("`r", "`n")
    }

    return $InlineNotes
}

$trimmedVersion = $Version.Trim()
if ([string]::IsNullOrWhiteSpace($trimmedVersion)) {
    throw 'Parameter -Version must not be empty.'
}

$trimmedChannel = $Channel.Trim()
if ([string]::IsNullOrWhiteSpace($trimmedChannel)) {
    throw 'Parameter -Channel must not be empty.'
}

$normalizedBaseUrl = Normalize-BaseUrl -Url $BaseUrl

$normalizedMirrors = New-Object 'System.Collections.Generic.List[string]'
foreach ($mirror in $MirrorBaseUrls) {
    if (-not [string]::IsNullOrWhiteSpace($mirror)) {
        $normalizedMirrors.Add((Normalize-BaseUrl -Url $mirror))
    }
}

$resolvedNotes = Resolve-ReleaseNotesText -InlineNotes $ReleaseNotes -NotesFilePath $ReleaseNotesFile

$artifactSpecs = @(
    @{ ParamName = 'WindowsInstaller';       Path = $WindowsInstaller;       Platform = 'windows';        Arch = 'x64';         PackageType = 'installer' }
    @{ ParamName = 'WindowsZip';             Path = $WindowsZip;             Platform = 'windows';        Arch = 'x64';         PackageType = 'portable_zip' }
    @{ ParamName = 'AndroidMobileArm64';     Path = $AndroidMobileArm64;     Platform = 'android-mobile'; Arch = 'arm64-v8a';   PackageType = 'apk' }
    @{ ParamName = 'AndroidMobileArmv7';     Path = $AndroidMobileArmv7;     Platform = 'android-mobile'; Arch = 'armeabi-v7a'; PackageType = 'apk' }
    @{ ParamName = 'AndroidMobileUniversal'; Path = $AndroidMobileUniversal; Platform = 'android-mobile'; Arch = 'universal';   PackageType = 'apk' }
    @{ ParamName = 'AndroidTvArm64';         Path = $AndroidTvArm64;         Platform = 'android-tv';     Arch = 'arm64-v8a';   PackageType = 'apk' }
    @{ ParamName = 'AndroidTvArmv7';         Path = $AndroidTvArmv7;         Platform = 'android-tv';     Arch = 'armeabi-v7a'; PackageType = 'apk' }
    @{ ParamName = 'AndroidTvUniversal';     Path = $AndroidTvUniversal;     Platform = 'android-tv';     Arch = 'universal';   PackageType = 'apk' }
)

$packages = New-Object 'System.Collections.Generic.List[object]'
foreach ($spec in $artifactSpecs) {
    if ([string]::IsNullOrWhiteSpace($spec.Path)) {
        continue
    }

    if (-not (Test-Path -LiteralPath $spec.Path -PathType Leaf)) {
        throw "Artifact file not found for -$($spec.ParamName): $($spec.Path)"
    }

    $fileItem = Get-Item -LiteralPath $spec.Path
    $hashResult = Get-FileHash -LiteralPath $fileItem.FullName -Algorithm SHA256
    $sha256Hex = $hashResult.Hash.ToLowerInvariant()
    $encodedFileName = [System.Uri]::EscapeDataString($fileItem.Name)

    $mirrorUrls = New-Object 'System.Collections.Generic.List[string]'
    foreach ($mirrorBase in $normalizedMirrors) {
        $mirrorUrls.Add("$mirrorBase/$encodedFileName")
    }

    $packages.Add([ordered]@{
        platform    = $spec.Platform
        arch        = $spec.Arch
        packageType = $spec.PackageType
        url         = "$normalizedBaseUrl/$encodedFileName"
        mirrors     = @($mirrorUrls.ToArray())
        sha256      = $sha256Hex
        size        = [int64]$fileItem.Length
    })
}

if ($packages.Count -eq 0) {
    throw 'At least one artifact path must be specified (for example -WindowsInstaller or -AndroidMobileArm64).'
}

$manifest = [ordered]@{
    schemaVersion = 1
    channel       = $trimmedChannel
    version       = $trimmedVersion
    versionCode   = $VersionCode
    publishedAt   = (Get-Date).ToUniversalTime().ToString('yyyy-MM-ddTHH:mm:ssZ')
    releaseNotes  = $resolvedNotes
    mandatory     = [bool]$Mandatory
    minVersion    = $MinVersion.Trim()
    packages      = @($packages.ToArray())
}

$resolvedOutputPath = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputPath)
$outputDir = Split-Path -Parent $resolvedOutputPath
if (-not [string]::IsNullOrWhiteSpace($outputDir) -and -not (Test-Path -LiteralPath $outputDir -PathType Container)) {
    New-Item -ItemType Directory -Path $outputDir -Force | Out-Null
}

$json = ConvertTo-Json -InputObject $manifest -Depth 10
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
[System.IO.File]::WriteAllText($resolvedOutputPath, ($json + "`n"), $utf8NoBom)

Write-Output "Generated update manifest: $resolvedOutputPath ($($packages.Count) package(s))"
