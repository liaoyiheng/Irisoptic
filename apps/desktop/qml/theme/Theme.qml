// GENERATED FILE - DO NOT EDIT DIRECTLY.
// Source: shared/design-tokens/tokens.json
// Generator: tools/gen-design-tokens.ps1
pragma Singleton
import QtQuick

QtObject {
    property bool darkMode: true

    // Canonical color tokens
    readonly property color bgSunk: darkMode ? "#040508" : "#EAEEF5"
    readonly property color bg: darkMode ? "#090A0E" : "#F7F8FB"
    readonly property color bgElev: darkMode ? "#171A24" : "#FFFFFF"
    readonly property color bgElev2: darkMode ? "#11131B" : "#EEF1F7"
    readonly property color surfaceWell: darkMode ? "#131620" : "#E6EAF2"
    readonly property color fill: darkMode ? "#0FF5F7FC" : "#0B11131A"
    readonly property color fill2: darkMode ? "#1CF5F7FC" : "#1411131A"
    readonly property color fill3: darkMode ? "#296CCFF6" : "#1A2563EB"
    readonly property color line: darkMode ? "#17F5F7FC" : "#1411131A"
    readonly property color line2: darkMode ? "#2EF5F7FC" : "#2911131A"
    readonly property color tx: darkMode ? "#F5F7FC" : "#11131A"
    readonly property color tx2: darkMode ? "#BDF5F7FC" : "#B811131A"
    readonly property color tx3: darkMode ? "#7AF5F7FC" : "#7A11131A"
    readonly property color priBg: darkMode ? "#F5F7FC" : "#11131A"
    readonly property color priTx: darkMode ? "#090A0E" : "#FFFFFF"
    readonly property color accent: darkMode ? "#6CCFF6" : "#2563EB"
    readonly property color accentHover: darkMode ? "#8CDDFB" : "#1D4ED8"
    readonly property color accentTx: darkMode ? "#090A0E" : "#FFFFFF"
    readonly property color accentSoft: darkMode ? "#246CCFF6" : "#1A2563EB"
    readonly property color accentLine: darkMode ? "#576CCFF6" : "#472563EB"
    readonly property color cinemaAccent: darkMode ? "#6CCFF6" : "#6CCFF6"
    readonly property color prismStart: darkMode ? "#E2E8F0" : "#64748B"
    readonly property color prismMid: darkMode ? "#9ADBF6" : "#3B82F6"
    readonly property color prismEnd: darkMode ? "#6CCFF6" : "#0EA5E9"
    readonly property color ok: darkMode ? "#34D399" : "#169C5D"
    readonly property color warn: darkMode ? "#FBBF24" : "#D4830A"
    readonly property color err: darkMode ? "#F87171" : "#DC2626"
    readonly property color info: darkMode ? "#6CCFF6" : "#2563EB"
    readonly property color glassFillStart: darkMode ? "#1AFFFFFF" : "#E0FFFFFF"
    readonly property color glassFillMid: darkMode ? "#AD12141D" : "#CCFFFFFF"
    readonly property color glassFillEnd: darkMode ? "#B812141D" : "#C2FFFFFF"
    readonly property color glassStrongStart: darkMode ? "#DB161924" : "#F0FFFFFF"
    readonly property color glassStrongEnd: darkMode ? "#E610121A" : "#E6FCFDFF"
    readonly property color glassBorder: darkMode ? "#24FFFFFF" : "#1F11131A"
    readonly property color glassRimTop: darkMode ? "#2EFFFFFF" : "#F2FFFFFF"
    readonly property color glassRimBottom: darkMode ? "#0FFFFFFF" : "#1411131A"
    readonly property color glassShadowPrimary: darkMode ? "#D9000000" : "#24111827"
    readonly property color glassShadowSecondary: darkMode ? "#8C000000" : "#0D111827"
    readonly property color sheetBg: darkMode ? "#F010121A" : "#F2FCFDFF"
    readonly property color sheetBorder: darkMode ? "#1FF5F7FC" : "#1F11131A"
    readonly property color playerDockBg: darkMode ? "#DB0C0E15" : "#DB0C0E15"
    readonly property color playerDockBorder: darkMode ? "#24FFFFFF" : "#24FFFFFF"
    readonly property color phoneDockBg: darkMode ? "#A8141722" : "#B8FFFFFF"
    readonly property color phoneDockBorder: darkMode ? "#2EFFFFFF" : "#1A11131A"

    // Compatibility aliases for existing desktop QML surfaces
    readonly property color bgBase: bg
    readonly property color bgSurface: bgElev
    readonly property color bgOverlay: darkMode ? "#CC171A24" : "#CCFFFFFF"
    readonly property color bgInput: bgElev2
    readonly property color textPrimary: tx
    readonly property color textSecondary: tx2
    readonly property color textMuted: tx2
    readonly property color textTertiary: tx3
    readonly property color border: line
    readonly property color borderSubtle: line2
    readonly property color danger: err
    readonly property color errorText: err

    // Motion tokens (ms / spring params)
    readonly property int durPressMs: 150
    readonly property int durFastMs: 200
    readonly property int durMediumMs: 240
    readonly property int durExitMs: 170
    readonly property int durSlowMs: 480
    readonly property int durPopoverMs: 140
    readonly property int durFilterPopoverMs: 160
    readonly property int durSheetMs: 240
    readonly property int durOverlayMs: 200
    readonly property int durBackdropMs: 460
    readonly property int durBackdropRevealMs: 420
    readonly property int durAmbientMs: 700
    readonly property int durImageZoomMs: 500
    readonly property int durProgressMs: 250
    readonly property int durSpinMs: 1000
    readonly property int durPulseMs: 2400
    readonly property int durKenBurnsMs: 28000
    readonly property int springPillStiffness: 420
    readonly property int springPillDamping: 34
    readonly property int springPanelStiffness: 360
    readonly property int springPanelDamping: 32
    readonly property int springMorphStiffness: 380
    readonly property int springMorphDamping: 34
    readonly property int springToastStiffness: 420
    readonly property int springToastDamping: 32
    readonly property int springBarsStiffness: 320
    readonly property int springBarsDamping: 34
    // Easing: cubic-bezier for Easing.BezierSpline (control points + end point)
    readonly property var easeAppleCurve: [0.16, 1, 0.3, 1, 1, 1]

    // Glass material tokens
    readonly property real glassSurfaceBlurPx: 22
    readonly property real glassSurfaceSaturation: 1.65
    readonly property real glassStrongBlurPx: 28
    readonly property real glassStrongSaturation: 1.95

    // Fixed cinema dark optical glass tokens
    readonly property color cinemaGlassFillStart: "#9E10121C"
    readonly property color cinemaGlassFillMid: "#8F10121C"
    readonly property color cinemaGlassFillEnd: "#8510121C"
    readonly property color cinemaGlassBorder: "#29FFFFFF"
    readonly property color cinemaGlassRimTop: "#2EFFFFFF"
    readonly property color cinemaGlassRimBottom: "#0FFFFFFF"
    readonly property color cinemaGlassShadow: "#8C000000"
    readonly property real cinemaGlassBlurPx: 24
    readonly property real cinemaGlassSaturation: 1.65

    // Radius tokens (px)
    readonly property int radiusSm: 8
    readonly property int radiusMd: 12
    readonly property int radiusLg: 14
    readonly property int radiusXl: 16
    readonly property int radiusCard: 16
    readonly property int radiusTvCard: 18
    readonly property int radiusFeature: 20
    readonly property int radiusOverlay: 20
    readonly property int radiusDock: 22
    readonly property int radiusRail: 24
    readonly property int radiusSheet: 24

    // Typography scale tokens (px)
    readonly property int fontTvHero: 72
    readonly property int fontDesktopHero: 46
    readonly property int fontPhoneHero: 26
    readonly property int fontPageTitle: 20
    readonly property int fontModalTitle: 18
    readonly property int fontSectionTitle: 15
    readonly property int fontBody: 14
    readonly property int fontLabel: 13
    readonly property int fontCaption: 12
    readonly property int fontMicro: 11
}
