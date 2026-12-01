#Requires -Version 5.1
Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$TokensPath = Join-Path $RepoRoot "shared\design-tokens\tokens.json"
$QmlOutPath = Join-Path $RepoRoot "apps\desktop\qml\theme\Theme.qml"
$KtOutPath = Join-Path $RepoRoot "apps\android\designsystem\src\main\kotlin\app\irisoptic\designsystem\IrisThemeTokens.kt"

if (-not (Test-Path -LiteralPath $TokensPath)) {
    throw "Design tokens file not found: $TokensPath"
}

$tokens = Get-Content -LiteralPath $TokensPath -Raw -Encoding UTF8 | ConvertFrom-Json

$colorKeys = @(
    "bgSunk",
    "bg",
    "bgElev",
    "bgElev2",
    "fill",
    "fill2",
    "fill3",
    "line",
    "line2",
    "tx",
    "tx2",
    "tx3",
    "priBg",
    "priTx",
    "accent",
    "accentTx",
    "accentSoft",
    "accentLine",
    "ok",
    "warn",
    "err",
    "info"
)

$motionKeys = @(
    "durPressMs",
    "durFastMs",
    "durMediumMs",
    "durExitMs",
    "durSlowMs"
)

$radiusKeys = @(
    "sm",
    "md",
    "lg",
    "xl"
)

function Convert-CssColorToArgb {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Value
    )

    $trimmed = $Value.Trim()
    if ($trimmed -match '^#([0-9A-Fa-f]{6})$') {
        $rgb = $Matches[1].ToUpperInvariant()
        return [pscustomobject]@{
            Qml    = "#$rgb"
            Kotlin = "Color(0xFF$($rgb)L)"
            RgbHex = $rgb
        }
    }

    if ($trimmed -match '^rgba\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*,\s*([0-9]*\.?[0-9]+)\s*\)$') {
        $r = [int]$Matches[1]
        $g = [int]$Matches[2]
        $b = [int]$Matches[3]
        $aFloat = [double]::Parse($Matches[4], [System.Globalization.CultureInfo]::InvariantCulture)
        if ($r -lt 0 -or $r -gt 255 -or $g -lt 0 -or $g -gt 255 -or $b -lt 0 -or $b -gt 255 -or $aFloat -lt 0.0 -or $aFloat -gt 1.0) {
            throw "Color component out of range: $Value"
        }
        $a = [int][Math]::Round($aFloat * 255.0, [System.MidpointRounding]::AwayFromZero)
        if ($a -lt 0) { $a = 0 }
        if ($a -gt 255) { $a = 255 }
        $aHex = $a.ToString("X2")
        $rHex = $r.ToString("X2")
        $gHex = $g.ToString("X2")
        $bHex = $b.ToString("X2")
        return [pscustomobject]@{
            Qml    = "#$aHex$rHex$gHex$bHex"
            Kotlin = "Color(0x$aHex$rHex$gHex$($bHex)L)"
            RgbHex = "$rHex$gHex$bHex"
        }
    }

    throw "Unsupported CSS color format: $Value"
}

function Write-Utf8NoBom {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Path,
        [Parameter(Mandatory = $true)]
        [string]$Content
    )

    $dir = Split-Path -Path $Path -Parent
    if (-not (Test-Path -LiteralPath $dir)) {
        New-Item -ItemType Directory -Path $dir -Force | Out-Null
    }
    $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllText($Path, $Content, $utf8NoBom)
}

$darkParsed = @{}
$lightParsed = @{}
foreach ($key in $colorKeys) {
    $darkVal = $tokens.dark.$key
    $lightVal = $tokens.light.$key
    if ([string]::IsNullOrWhiteSpace($darkVal)) {
        throw "Missing dark.$key in $TokensPath"
    }
    if ([string]::IsNullOrWhiteSpace($lightVal)) {
        throw "Missing light.$key in $TokensPath"
    }
    $darkParsed[$key] = Convert-CssColorToArgb -Value $darkVal
    $lightParsed[$key] = Convert-CssColorToArgb -Value $lightVal
}

# Build Theme.qml
$qmlLines = New-Object System.Collections.Generic.List[string]
$qmlLines.Add("// GENERATED FILE - DO NOT EDIT DIRECTLY.")
$qmlLines.Add("// Source: shared/design-tokens/tokens.json")
$qmlLines.Add("// Generator: tools/gen-design-tokens.ps1")
$qmlLines.Add("pragma Singleton")
$qmlLines.Add("import QtQuick")
$qmlLines.Add("")
$qmlLines.Add("QtObject {")
$qmlLines.Add("    property bool darkMode: true")
$qmlLines.Add("")
$qmlLines.Add("    // Canonical color tokens (Projection-Booth Warm Graphite / Archival Contact-Sheet Paper)")
foreach ($key in $colorKeys) {
    $d = $darkParsed[$key].Qml
    $l = $lightParsed[$key].Qml
    $qmlLines.Add("    readonly property color ${key}: darkMode ? `"$d`" : `"$l`"")
}
$qmlLines.Add("")
$qmlLines.Add("    // Compatibility aliases for existing desktop QML surfaces")
$qmlLines.Add("    readonly property color bgBase: bg")
$qmlLines.Add("    readonly property color bgSurface: bgElev")
$qmlLines.Add("    readonly property color bgOverlay: darkMode ? `"#CC$($darkParsed['bgElev'].RgbHex)`" : `"#CC$($lightParsed['bgElev'].RgbHex)`"")
$qmlLines.Add("    readonly property color bgInput: bgElev2")
$qmlLines.Add("    readonly property color textPrimary: tx")
$qmlLines.Add("    readonly property color textSecondary: tx2")
$qmlLines.Add("    readonly property color textMuted: tx2")
$qmlLines.Add("    readonly property color textTertiary: tx3")
$qmlLines.Add("    readonly property color accentHover: darkMode ? `"#E5AA4B`" : `"#B57816`"")
$qmlLines.Add("    readonly property color border: line")
$qmlLines.Add("    readonly property color borderSubtle: line2")
$qmlLines.Add("    readonly property color danger: err")
$qmlLines.Add("    readonly property color errorText: err")
$qmlLines.Add("")
$qmlLines.Add("    // Motion tokens (ms)")
foreach ($mKey in $motionKeys) {
    $mVal = [int]$tokens.motion.$mKey
    $qmlLines.Add("    readonly property int ${mKey}: $mVal")
}
$qmlLines.Add("")
$qmlLines.Add("    // Radius tokens (px)")
foreach ($rKey in $radiusKeys) {
    $rVal = [int]$tokens.radius.$rKey
    $pascal = $rKey.Substring(0, 1).ToUpperInvariant() + $rKey.Substring(1)
    $qmlLines.Add("    readonly property int radius${pascal}: $rVal")
}
$qmlLines.Add("}")

$qmlContent = ($qmlLines -join "`n") + "`n"
Write-Utf8NoBom -Path $QmlOutPath -Content $qmlContent

# Build IrisThemeTokens.kt
$ktLines = New-Object System.Collections.Generic.List[string]
$ktLines.Add("// GENERATED FILE - DO NOT EDIT DIRECTLY.")
$ktLines.Add("// Source: shared/design-tokens/tokens.json")
$ktLines.Add("// Generator: tools/gen-design-tokens.ps1")
$ktLines.Add("package app.irisoptic.designsystem")
$ktLines.Add("")
$ktLines.Add("import androidx.compose.runtime.Immutable")
$ktLines.Add("import androidx.compose.ui.graphics.Color")
$ktLines.Add("")
$ktLines.Add("@Immutable")
$ktLines.Add("data class IrisColorPalette(")
for ($i = 0; $i -lt $colorKeys.Count; $i++) {
    $key = $colorKeys[$i]
    $suffix = if ($i -lt ($colorKeys.Count - 1)) { "," } else { "" }
    $ktLines.Add("    val ${key}: Color$suffix")
}
$ktLines.Add(")")
$ktLines.Add("")
$ktLines.Add("val IrisDarkPalette: IrisColorPalette = IrisColorPalette(")
for ($i = 0; $i -lt $colorKeys.Count; $i++) {
    $key = $colorKeys[$i]
    $val = $darkParsed[$key].Kotlin
    $suffix = if ($i -lt ($colorKeys.Count - 1)) { "," } else { "" }
    $ktLines.Add("    $key = $val$suffix")
}
$ktLines.Add(")")
$ktLines.Add("")
$ktLines.Add("val IrisLightPalette: IrisColorPalette = IrisColorPalette(")
for ($i = 0; $i -lt $colorKeys.Count; $i++) {
    $key = $colorKeys[$i]
    $val = $lightParsed[$key].Kotlin
    $suffix = if ($i -lt ($colorKeys.Count - 1)) { "," } else { "" }
    $ktLines.Add("    $key = $val$suffix")
}
$ktLines.Add(")")
$ktLines.Add("")
$ktLines.Add("object IrisMotionTokens {")
foreach ($mKey in $motionKeys) {
    $mVal = [int]$tokens.motion.$mKey
    $ktLines.Add("    const val ${mKey}: Int = $mVal")
}
$ktLines.Add("}")
$ktLines.Add("")
$ktLines.Add("object IrisRadiusTokens {")
foreach ($rKey in $radiusKeys) {
    $rVal = [int]$tokens.radius.$rKey
    $ktLines.Add("    const val ${rKey}: Int = $rVal")
}
$ktLines.Add("}")

$ktContent = ($ktLines -join "`n") + "`n"
Write-Utf8NoBom -Path $KtOutPath -Content $ktContent

Write-Output "Generated: $QmlOutPath"
Write-Output "Generated: $KtOutPath"
