pragma Singleton
import QtQuick

QtObject {
    property bool dark: true
    property bool reducedMotion: false
    property int activeRealm: 0
    readonly property color canvas: dark ? "#09090B" : "#F2F1EE"
    readonly property color elevated: dark ? "#16161A" : "#FFFFFF"
    readonly property color playerBg: "#050507"
    readonly property color textPrimary: dark ? white(0.96) : ink(0.94)
    readonly property color textSecondary: dark ? white(0.72) : ink(0.68)
    readonly property color textMuted: dark ? white(0.48) : ink(0.48)
    readonly property color focusBg: dark ? "#FFFFFF" : "#141416"
    readonly property color focusInk: dark ? "#0B0B0E" : "#FFFFFF"

    readonly property list<color> darkRealmFg: ["#F5C66D", "#FF85B3", "#FF7862", "#4DE0C5"]
    readonly property list<color> darkRealmSolid: ["#E5A93C", "#F25590", "#F04A36", "#1DB99C"]
    readonly property list<color> lightRealmFg: ["#9A6300", "#B8235E", "#C22D1C", "#0B7A67"]
    readonly property list<color> lightRealmSolid: ["#C4820A", "#D93675", "#DC3B28", "#0F9981"]
    readonly property var realmFg: dark ? darkRealmFg : lightRealmFg
    readonly property var realmSolid: dark ? darkRealmSolid : lightRealmSolid
    readonly property var realmTint: [tint(0, dark), tint(1, dark), tint(2, dark), tint(3, dark)]
    readonly property var realmRim: [rim(0, dark), rim(1, dark), rim(2, dark), rim(3, dark)]
    readonly property color accentFg: realmFg[activeRealm]
    readonly property color accentSolid: realmSolid[activeRealm]
    readonly property color accentTint: realmTint[activeRealm]
    readonly property color accentRim: realmRim[activeRealm]

    readonly property color successFg: dark ? "#52E58E" : "#15803D"
    readonly property color successBg: alpha(successFg, dark ? 0.16 : 0.12)
    readonly property color warningFg: dark ? "#FBBF24" : "#B45309"
    readonly property color warningBg: alpha(warningFg, dark ? 0.16 : 0.12)
    readonly property color errorFg: dark ? "#F87171" : "#B91C1C"
    readonly property color errorBg: alpha(errorFg, dark ? 0.18 : 0.12)
    readonly property color infoFg: dark ? white(0.80) : ink(0.72)
    readonly property color infoBg: dark ? white(0.10) : ink(0.065)

    readonly property int radiusSm: 12
    readonly property int radiusMd: 18
    readonly property int radiusLg: 24
    readonly property int radiusSlab: 32
    readonly property int radiusPill: 999
    readonly property int durInstant: reducedMotion ? 0 : 80
    readonly property int durFast: reducedMotion ? 0 : 150
    readonly property int durBase: reducedMotion ? 50 : 240
    readonly property int durLiquid: reducedMotion ? 60 : 340
    readonly property int durAmbient: reducedMotion ? 80 : 540
    readonly property var easeCinema: [0.16, 1.0, 0.3, 1.0, 1.0, 1.0]
    readonly property var easeLiquid: [0.22, 1.0, 0.36, 1.0, 1.0, 1.0]
    readonly property var easeSpring: [0.28, 1.18, 0.48, 1.0, 1.0, 1.0]
    readonly property string fontFamily: "Segoe UI Variable Display, Microsoft YaHei UI"
    readonly property list<string> fontFamilies: ["Segoe UI Variable Display", "Microsoft YaHei UI"]
    readonly property int caption: 11
    readonly property int small: 12
    readonly property int body: 14
    readonly property int heading: 18
    readonly property int display: 28

    readonly property color surface: elevated
    readonly property color raised: dark ? "#222226" : "#E9E6E1"
    readonly property color edge: dark ? white(0.12) : ink(0.12)
    readonly property color text: textPrimary
    readonly property color muted: textMuted
    readonly property var accents: realmFg
    readonly property color error: errorFg
    readonly property color danger: errorFg
    readonly property color warning: warningFg
    readonly property color success: successFg
    readonly property int radius: radiusSm
    readonly property int spacing: 8
    readonly property color focusColor: accentSolid
    readonly property url brandIcon: Qt.resolvedUrl(dark ? "../resources/brand/brand_icon_dark_512.png" :
                                                          "../resources/brand/brand_icon_light_512.png")
    readonly property url brandMark: Qt.resolvedUrl(dark ? "../resources/brand/brand_mark_transparent_light.png" :
                                                          "../resources/brand/brand_mark_transparent_dark.png")
    readonly property url mark: brandMark

    readonly property color borderDefault: dark ? white(0.11) : ink(0.11)
    readonly property color borderSubtle: dark ? white(0.065) : ink(0.07)
    readonly property color borderStrong: dark ? white(0.20) : ink(0.18)
    readonly property color cardBg: dark ? white(0.055) : white(0.76)
    readonly property color cardHoverBg: dark ? white(0.095) : white(0.92)
    readonly property color inputBg: dark ? white(0.065) : ink(0.045)
    readonly property color inputFocusBg: dark ? white(0.10) : white(0.96)
    readonly property color accentInverseInk: dark ? "#0B0B0E" : "#FFFFFF"

    function white(opacity) { return Qt.rgba(1, 1, 1, opacity) }
    function ink(opacity) { return Qt.rgba(20 / 255, 20 / 255, 22 / 255, opacity) }
    function alpha(color, opacity) { return Qt.rgba(color.r, color.g, color.b, opacity) }
    function tint(realm, dim) {
        return alpha((dim ? darkRealmSolid : lightRealmSolid)[realm], dim ? (realm === 0 ? 0.22 : 0.24) : 0.14)
    }
    function rim(realm, dim) {
        return alpha((dim ? darkRealmFg : lightRealmSolid)[realm], dim ? 0.54 : 0.36)
    }
    function platformColor(platformId) {
        if (platformId === "bilibili") return "#FB7299"
        if (platformId === "douyu") return "#FF7849"
        if (platformId === "huya") return "#F5A623"
        return accentSolid
    }
}
