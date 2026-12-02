// 1:1 Optical Prism Desktop 56px Floating / Frosted Top Header (DesktopApp.tsx:163-296)
pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Effects
import Irisoptic.Desktop

Item {
    id: header

    required property Item backdropSource
    required property Item contentSource
    required property string currentPage
    required property bool scrolled
    required property string siteName
    required property string repoName
    required property bool siteReady
    property string activeSiteKey: ""
    property var siteLatencies: ({})

    readonly property bool isHome: currentPage === "home"
    readonly property bool transparentHeroMode: isHome && !scrolled
    readonly property var navItems: [
        { id: "home", label: "放映室" },
        { id: "catalog", label: "片库" },
        { id: "live", label: "直播" },
        { id: "library", label: "片单" },
        { id: "records", label: "记录" },
        { id: "connect", label: "互联" },
        { id: "settings", label: "设置" }
    ]

    readonly property bool compactMode: width < 1140

    function trackGeometry(item: Item): void {
        for (let ancestor = item; ancestor; ancestor = ancestor.parent) {
            const _g = [ancestor.x, ancestor.y, ancestor.width, ancestor.height]
        }
    }

    signal homeRequested()
    signal tabSelected(string pageId)
    signal toggleThemeRequested()
    signal searchRequested()
    signal sitesRequested()

    height: 56

    // Frosted 88% Theme.bg bar + 1px Theme.line bottom hairline on workspace or scrolled Home
    Item {
        id: frostedBar
        anchors.fill: parent
        opacity: header.transparentHeroMode ? 0.0 : 1.0
        visible: opacity > 0.01
        Behavior on opacity { HeaderFade {} }

        ShaderEffectSource {
            id: pageSample
            visible: false
            sourceItem: header.contentSource
            live: frostedBar.visible
            smooth: true
            textureSize: Qt.size(
                Math.max(32, Math.round(frostedBar.width / 4)),
                Math.max(16, Math.round(frostedBar.height / 4))
            )
            sourceRect: {
                header.trackGeometry(header)
                header.trackGeometry(header.contentSource)
                return header.mapToItem(header.contentSource, 0, 0, header.width, header.height)
            }
        }
        MultiEffect {
            anchors.fill: parent
            source: pageSample
            autoPaddingEnabled: false
            blurEnabled: true
            blurMax: Theme.glassStrongBlurPx
            blur: 1
        }
        Rectangle {
            anchors.fill: parent
            color: Qt.rgba(Theme.bg.r, Theme.bg.g, Theme.bg.b, 0.88)
        }
        Rectangle {
            anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
            height: 1
            color: Theme.line
        }
    }

    // Zone 1 (Left): Irisoptic Crystal Icon (28x28 r7) + 17px Bold Wordmark
    Button {
        id: brandBtn
        anchors { left: parent.left; leftMargin: 24; verticalCenter: parent.verticalCenter }
        padding: 0
        hoverEnabled: true
        Accessible.name: "Irisoptic 放映室"
        onClicked: header.homeRequested()
        HoverHandler { cursorShape: Qt.PointingHandCursor }
        PressScale { pressed: brandBtn.down; hoverScale: 1.02; pressScale: 0.97 }

        background: null
        contentItem: RowLayout {
            spacing: 8
            opacity: brandBtn.hovered ? 0.85 : 1.0
            Behavior on opacity { HeaderFade {} }

            Item {
                Layout.preferredWidth: 28
                Layout.preferredHeight: 28
                Layout.alignment: Qt.AlignVCenter

                Rectangle {
                    id: iconMask
                    anchors.fill: parent
                    radius: 7
                    visible: false
                    layer.enabled: true
                    antialiasing: true
                    color: "#FFFFFF"
                }

                Image {
                    anchors.fill: parent
                    source: (header.transparentHeroMode || Theme.darkMode)
                        ? "qrc:/icons/brand_icon_dark_256.png"
                        : "qrc:/icons/brand_icon_light_256.png"
                    sourceSize.width: 56
                    sourceSize.height: 56
                    fillMode: Image.PreserveAspectCrop
                    smooth: true
                    mipmap: true
                    layer.enabled: true
                    layer.effect: MultiEffect {
                        autoPaddingEnabled: false
                        maskEnabled: true
                        maskSource: iconMask
                    }
                }
            }

            Text {
                Layout.alignment: Qt.AlignVCenter
                text: "Irisoptic"
                color: header.transparentHeroMode ? "#FFFFFF" : Theme.tx
                Behavior on color { HeaderInk {} }
                font.pixelSize: 17
                font.bold: true
                font.letterSpacing: -0.35
            }
        }
    }

    // Zone 2 (Center): Centered 7-Tab Navigation with Spring PrismBar Underline
    Item {
        id: navContainer
        anchors.verticalCenter: parent.verticalCenter
        height: header.height
        width: navRow.implicitWidth
        x: Math.max(
            brandBtn.x + brandBtn.width + 16,
            Math.min(
                rightZone.x - width - 16,
                Math.round((header.width - width) / 2)
            )
        )

        Row {
            id: navRow
            anchors.fill: parent
            spacing: Math.round(Math.max(10, Math.min(24, 24 - Math.max(0, 1140 - header.width) * 0.08)))

            Repeater {
                id: navRepeater
                model: header.navItems
                delegate: Button {
                    id: tabBtn
                    required property var modelData
                    required property int index
                    readonly property bool active: header.currentPage === modelData.id

                    height: header.height
                    padding: 0
                    leftPadding: 2
                    rightPadding: 2
                    hoverEnabled: true
                    Accessible.name: modelData.label
                    onClicked: header.tabSelected(modelData.id)

                    HoverHandler { cursorShape: Qt.PointingHandCursor }

                    background: null
                    contentItem: Text {
                        verticalAlignment: Text.AlignVCenter
                        horizontalAlignment: Text.AlignHCenter
                        text: tabBtn.modelData.label
                        font.pixelSize: 14
                        font.weight: tabBtn.active ? Font.DemiBold : Font.Medium
                        color: {
                            if (header.transparentHeroMode)
                                return tabBtn.active || tabBtn.hovered ? "#FFFFFF" : "#B3FFFFFF"
                            return tabBtn.active || tabBtn.hovered ? Theme.tx : Theme.tx3
                        }
                        Behavior on color { HeaderInk {} }
                    }
                }
            }
        }

        // Spring-animated 2.5px glowing PrismBar active underline
        PrismBar {
            id: activePrismUnderline
            readonly property Item targetTab: {
                const count = navRepeater.count
                if (count === 0) return null
                for (let i = 0; i < header.navItems.length && i < count; ++i) {
                    if (header.navItems[i].id === header.currentPage)
                        return navRepeater.itemAt(i)
                }
                return null
            }

            visible: targetTab !== null
            anchors.bottom: parent.bottom
            height: 2.5
            radius: 1.25
            glowing: true
            x: targetTab ? targetTab.x : 0
            width: targetTab ? targetTab.width : 0

            Behavior on x {
                enabled: activePrismUnderline.targetTab !== null && !Motion.reduced
                SpringAnimation { spring: 5.4; damping: 0.33; epsilon: 0.5 }
            }
            Behavior on width {
                enabled: activePrismUnderline.targetTab !== null && !Motion.reduced
                SpringAnimation { spring: 5.4; damping: 0.33; epsilon: 0.5 }
            }
        }
    }

    // Zone 3 (Right): Theme Toggle + Integrated Spotlight + Site Capsule (leaves 132px for WindowControlsOverlay)
    RowLayout {
        id: rightZone
        anchors { right: parent.right; rightMargin: 132; verticalCenter: parent.verticalCenter }
        spacing: 10

        Button {
            id: themeToggleBtn
            Layout.alignment: Qt.AlignVCenter
            Layout.preferredWidth: 36
            Layout.preferredHeight: 36
            padding: 0
            horizontalPadding: 0
            verticalPadding: 0
            topPadding: 0
            bottomPadding: 0
            leftPadding: 0
            rightPadding: 0
            hoverEnabled: true
            Accessible.name: Theme.darkMode ? "切换为浅色主题" : "切换为深色主题"
            ToolTip.visible: hovered
            ToolTip.text: Theme.darkMode ? "切换为浅色主题" : "切换为深色主题"
            onClicked: header.toggleThemeRequested()
            HoverHandler { cursorShape: Qt.PointingHandCursor }
            PressScale { pressed: themeToggleBtn.down; hoverScale: 1.03; pressScale: 0.96 }

            background: Item {
                Item {
                    id: themeBtnGlass
                    anchors.fill: parent
                    visible: header.transparentHeroMode
                    clip: true

                    Rectangle {
                        id: themeBtnMask
                        anchors.fill: parent
                        radius: 18
                        visible: false
                        layer.enabled: true
                        antialiasing: true
                        color: "#FFFFFF"
                    }

                    ShaderEffectSource {
                        id: themeBtnSample
                        visible: false
                        sourceItem: header.contentSource
                        live: themeBtnGlass.visible
                        smooth: true
                        textureSize: Qt.size(
                            Math.max(32, Math.round(themeBtnGlass.width / 4)),
                            Math.max(16, Math.round(themeBtnGlass.height / 4))
                        )
                        sourceRect: {
                            header.trackGeometry(themeToggleBtn)
                            header.trackGeometry(header.contentSource)
                            return themeToggleBtn.mapToItem(header.contentSource, 0, 0, themeToggleBtn.width, themeToggleBtn.height)
                        }
                    }

                    MultiEffect {
                        anchors.fill: parent
                        source: themeBtnSample
                        autoPaddingEnabled: false
                        blurEnabled: true
                        blurMax: Theme.glassSurfaceBlurPx
                        blur: 1
                        maskEnabled: true
                        maskSource: themeBtnMask
                    }
                }

                Rectangle {
                    anchors.fill: parent
                    radius: 18
                    color: header.transparentHeroMode
                        ? (themeToggleBtn.hovered ? "#2EFFFFFF" : "#52000000")
                        : (themeToggleBtn.hovered ? Theme.fill2 : Qt.rgba(Theme.bgElev.r, Theme.bgElev.g, Theme.bgElev.b, 0.90))
                    border.width: 1
                    border.color: header.transparentHeroMode ? "#33FFFFFF" : Theme.line2
                    Behavior on color { HeaderInk {} }
                }
            }

            contentItem: Item {
                implicitWidth: 36
                implicitHeight: 36

                IrisIcon {
                    id: themeToggleIcon
                    anchors.centerIn: parent
                    name: Theme.darkMode ? "sun" : "moon"
                    size: 16
                    color: header.transparentHeroMode
                        ? (themeToggleBtn.hovered ? "#FFFFFF" : "#D9FFFFFF")
                        : (themeToggleBtn.hovered ? Theme.tx : Theme.tx2)

                    Connections {
                        target: Theme
                        function onDarkModeChanged() {
                            if (!Motion.reduced) {
                                themeToggleAnim.restart()
                            }
                        }
                    }

                    ParallelAnimation {
                        id: themeToggleAnim
                        NumberAnimation {
                            target: themeToggleIcon
                            property: "rotation"
                            from: -24
                            to: 0
                            duration: Theme.durFastMs
                            easing.type: Easing.BezierSpline
                            easing.bezierCurve: Theme.easeAppleCurve
                        }
                        NumberAnimation {
                            target: themeToggleIcon
                            property: "scale"
                            from: 0.8
                            to: 1.0
                            duration: Theme.durFastMs
                            easing.type: Easing.BezierSpline
                            easing.bezierCurve: Theme.easeAppleCurve
                        }
                        NumberAnimation {
                            target: themeToggleIcon
                            property: "opacity"
                            from: 0.6
                            to: 1.0
                            duration: Theme.durFastMs
                            easing.type: Easing.BezierSpline
                            easing.bezierCurve: Theme.easeAppleCurve
                        }
                    }
                }
            }
        }

        Item {
            id: actionCapsule
            Layout.alignment: Qt.AlignVCenter
            Layout.preferredHeight: 36
            Layout.preferredWidth: capsuleRow.implicitWidth + 8

            // Frosted blur behind capsule on transparent Hero mode
            Item {
                id: capsuleGlass
                anchors.fill: parent
                visible: header.transparentHeroMode
                clip: true

                Rectangle {
                    id: capsuleMask
                    anchors.fill: parent
                    radius: 18
                    visible: false
                    layer.enabled: true
                    antialiasing: true
                    color: "#FFFFFF"
                }

                ShaderEffectSource {
                    id: capsuleSample
                    visible: false
                    sourceItem: header.contentSource
                    live: capsuleGlass.visible
                    smooth: true
                    textureSize: Qt.size(
                        Math.max(32, Math.round(capsuleGlass.width / 4)),
                        Math.max(16, Math.round(capsuleGlass.height / 4))
                    )
                    sourceRect: {
                        header.trackGeometry(actionCapsule)
                        header.trackGeometry(header.contentSource)
                        return actionCapsule.mapToItem(header.contentSource, 0, 0, actionCapsule.width, actionCapsule.height)
                    }
                }

                MultiEffect {
                    anchors.fill: parent
                    source: capsuleSample
                    autoPaddingEnabled: false
                    blurEnabled: true
                    blurMax: Theme.glassSurfaceBlurPx
                    blur: 1
                    maskEnabled: true
                    maskSource: capsuleMask
                }
            }

            Rectangle {
                anchors.fill: parent
                radius: 18
                color: header.transparentHeroMode
                    ? "#52000000"
                    : Qt.rgba(Theme.bgElev.r, Theme.bgElev.g, Theme.bgElev.b, 0.90)
                border.width: 1
                border.color: header.transparentHeroMode ? "#33FFFFFF" : Theme.line2
            }

            RowLayout {
                id: capsuleRow
                anchors.centerIn: parent
                spacing: 4

                // Left half: Search trigger + Ctrl+K keycap
                Button {
                    id: searchBtn
                    Layout.alignment: Qt.AlignVCenter
                    Layout.preferredHeight: 28
                    Layout.preferredWidth: Math.round(Math.max(108, Math.min(176, 176 - Math.max(0, 1140 - header.width) * 0.38)))
                    padding: 0
                    leftPadding: 10
                    rightPadding: 8
                    hoverEnabled: true
                    Accessible.name: "搜索剧集、电影 (Ctrl+K)"
                    onClicked: header.searchRequested()
                    HoverHandler { cursorShape: Qt.PointingHandCursor }
                    PressScale { pressed: searchBtn.down; hoverScale: 1.01; pressScale: 0.97 }

                    background: Rectangle {
                        radius: 14
                        color: searchBtn.hovered
                            ? (header.transparentHeroMode ? "#1AFFFFFF" : Theme.fill)
                            : "transparent"
                    }

                    contentItem: RowLayout {
                        spacing: 6

                        IrisIcon {
                            name: "search"
                            size: 13
                            color: header.transparentHeroMode
                                ? (searchBtn.hovered ? "#FFFFFF" : "#C7FFFFFF")
                                : (searchBtn.hovered ? Theme.tx : Theme.tx3)
                        }

                        Text {
                            Layout.fillWidth: true
                            text: "搜索剧集、电影…"
                            elide: Text.ElideRight
                            font.pixelSize: 12
                            color: header.transparentHeroMode
                                ? (searchBtn.hovered ? "#FFFFFF" : "#C7FFFFFF")
                                : (searchBtn.hovered ? Theme.tx : Theme.tx3)
                        }

                        Rectangle {
                            visible: header.width >= 1060
                            implicitWidth: kbdText.implicitWidth + 10
                            implicitHeight: 18
                            radius: 4
                            color: header.transparentHeroMode ? "#24FFFFFF" : Theme.fill2
                            border.width: 1
                            border.color: header.transparentHeroMode ? "#38FFFFFF" : Theme.line2

                            Text {
                                id: kbdText
                                anchors.centerIn: parent
                                text: "Ctrl+K"
                                font.pixelSize: 10
                                font.weight: Font.Medium
                                font.features: ({ "tnum": 1 })
                                color: header.transparentHeroMode ? "#E6FFFFFF" : Theme.tx2
                            }
                        }
                    }
                }

                // Right half: Subtle frosted site switcher
                Button {
                    id: siteBtn
                    Layout.alignment: Qt.AlignVCenter
                    Layout.preferredHeight: 28
                    padding: 0
                    leftPadding: 10
                    rightPadding: 10
                    hoverEnabled: true
                    Accessible.name: header.siteReady ? "切换站源 " + header.siteName : "选择站源"
                    onClicked: header.sitesRequested()
                    HoverHandler { cursorShape: Qt.PointingHandCursor }
                    PressScale { pressed: siteBtn.down; hoverScale: 1.02; pressScale: 0.97 }

                    background: Rectangle {
                        radius: 14
                        color: header.transparentHeroMode
                            ? (siteBtn.hovered ? "#2EFFFFFF" : "#1AFFFFFF")
                            : (siteBtn.hovered ? Theme.fill2 : Theme.fill)
                        border.width: 1
                        border.color: header.transparentHeroMode
                            ? (siteBtn.hovered ? "#47FFFFFF" : "#29FFFFFF")
                            : (siteBtn.hovered ? Theme.line2 : Theme.line)
                        Behavior on color { HeaderInk {} }
                        Behavior on border.color { HeaderInk {} }
                    }

                    contentItem: RowLayout {
                        spacing: 5

                        IrisIcon {
                            Layout.alignment: Qt.AlignVCenter
                            name: "globe"
                            size: 12
                            color: header.transparentHeroMode
                                ? (siteBtn.hovered ? "#E6FFFFFF" : "#B3FFFFFF")
                                : (siteBtn.hovered ? Theme.tx2 : Theme.tx3)
                        }

                        Text {
                            Layout.alignment: Qt.AlignVCenter
                            Layout.maximumWidth: header.compactMode ? 96 : 120
                            text: header.siteReady ? header.siteName : "选择站源"
                            color: header.transparentHeroMode
                                ? (siteBtn.hovered ? "#FFFFFF" : "#E6F5F7FC")
                                : (siteBtn.hovered ? Theme.tx : Theme.tx2)
                            font.pixelSize: 12
                            font.weight: Font.Medium
                            elide: Text.ElideRight
                        }
                    }
                }
            }
        }
    }

    component HeaderFade: NumberAnimation {
        duration: Motion.reduced ? 0 : Theme.durProgressMs
        easing.type: Easing.BezierSpline
        easing.bezierCurve: Theme.easeAppleCurve
    }

    component HeaderInk: ColorAnimation {
        duration: Motion.reduced ? 0 : Theme.durFastMs
        easing.type: Easing.BezierSpline
        easing.bezierCurve: Theme.easeAppleCurve
    }
}
