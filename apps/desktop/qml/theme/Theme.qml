// GENERATED FILE - DO NOT EDIT DIRECTLY.
// Source: shared/design-tokens/tokens.json
// Generator: tools/gen-design-tokens.ps1
pragma Singleton
import QtQuick

QtObject {
    property bool darkMode: true

    // Canonical color tokens (Projection-Booth Warm Graphite / Archival Contact-Sheet Paper)
    readonly property color bgSunk: darkMode ? "#050507" : "#F5F5F7"
    readonly property color bg: darkMode ? "#000000" : "#FFFFFF"
    readonly property color bgElev: darkMode ? "#101014" : "#F4F4F7"
    readonly property color bgElev2: darkMode ? "#19191F" : "#EAEAEF"
    readonly property color fill: darkMode ? "#0EFFFFFF" : "#0B0B0B0E"
    readonly property color fill2: darkMode ? "#18FFFFFF" : "#140B0B0E"
    readonly property color fill3: darkMode ? "#26FFFFFF" : "#210B0B0E"
    readonly property color line: darkMode ? "#0EFFFFFF" : "#0E0B0B0E"
    readonly property color line2: darkMode ? "#24FFFFFF" : "#240B0B0E"
    readonly property color tx: darkMode ? "#F5F5F7" : "#0B0B0E"
    readonly property color tx2: darkMode ? "#A1A1AA" : "#52525B"
    readonly property color tx3: darkMode ? "#6E6E77" : "#85858F"
    readonly property color priBg: darkMode ? "#F5F5F7" : "#0B0B0E"
    readonly property color priTx: darkMode ? "#09090B" : "#FFFFFF"
    readonly property color accent: darkMode ? "#0A84FF" : "#007AFF"
    readonly property color accentTx: darkMode ? "#FFFFFF" : "#FFFFFF"
    readonly property color accentSoft: darkMode ? "#260A84FF" : "#1A007AFF"
    readonly property color accentLine: darkMode ? "#5C0A84FF" : "#47007AFF"
    readonly property color ok: darkMode ? "#30D158" : "#248A3D"
    readonly property color warn: darkMode ? "#FF9F0A" : "#B25000"
    readonly property color err: darkMode ? "#FF453A" : "#D70015"
    readonly property color info: darkMode ? "#0A84FF" : "#007AFF"

    // Compatibility aliases for existing desktop QML surfaces
    readonly property color bgBase: bg
    readonly property color bgSurface: bgElev
    readonly property color bgOverlay: darkMode ? "#CC101014" : "#CCF4F4F7"
    readonly property color bgInput: bgElev2
    readonly property color textPrimary: tx
    readonly property color textSecondary: tx2
    readonly property color textMuted: tx2
    readonly property color textTertiary: tx3
    readonly property color accentHover: darkMode ? "#E5AA4B" : "#B57816"
    readonly property color border: line
    readonly property color borderSubtle: line2
    readonly property color danger: err
    readonly property color errorText: err

    // Motion tokens (ms)
    readonly property int durPressMs: 90
    readonly property int durFastMs: 170
    readonly property int durMediumMs: 300
    readonly property int durExitMs: 170
    readonly property int durSlowMs: 480

    // Radius tokens (px)
    readonly property int radiusSm: 6
    readonly property int radiusMd: 10
    readonly property int radiusLg: 14
    readonly property int radiusXl: 18
}
