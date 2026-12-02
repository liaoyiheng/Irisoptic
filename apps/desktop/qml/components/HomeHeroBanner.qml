// 1:1 Optical Prism Full-Bleed 472px Cinema Hero Foreground (DesktopApp.tsx:324-407)
pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Effects
import Irisoptic.Desktop

Item {
    id: heroBanner

    property string recommendMode: "tmdb"
    property string activeSiteKey: ""
    property string activeSiteName: ""
    property var heroSlides: []
    property var currentHero: null
    property int heroIndex: 0
    property bool loadingRecs: false
    property string loadError: ""
    property bool tmdbMissingKey: false
    property bool isCurrentFavorited: false
    property Item backdropSource: null

    readonly property alias hovered: heroHoverHandler.hovered
    readonly property bool showTmdbSetup: tmdbMissingKey || loadError.indexOf("TMDB_KEY_MISSING") >= 0
    readonly property string primaryContinueLabel: currentHero && currentHero.continueLabel
        ? String(currentHero.continueLabel)
        : ""
    readonly property bool primaryIsPlay: primaryContinueLabel.length > 0
        || (currentHero && Boolean(currentHero.isDemo))
        || recommendMode === "site"
    readonly property string sourceChipText: recommendMode !== "site" && recommendMode !== "off"
        ? "TMDB 放映室"
        : (activeSiteName.length > 0 ? activeSiteName : "站源推荐")

    signal heroIndexSelected(int index)
    signal cardActivated(var item)
    signal compareSourcesRequested(var item)
    signal searchHeroRequested(var item)
    signal toggleFavoriteRequested(var item)
    signal openTmdbSettingsRequested()
    signal switchSourceRequested()
    signal reloadRequested()

    visible: recommendMode !== "off"

    HoverHandler { id: heroHoverHandler }

    onCurrentHeroChanged: if (currentHero && !Motion.reduced) heroEnter.restart()

    ParallelAnimation {
        id: heroEnter
        HeroMotion { target: heroCopy; property: "opacity"; from: 0.35; to: 1 }
        HeroMotion { target: heroOffset; property: "y"; from: 10; to: 0 }
    }

    // Active Hero Copy + Cinema CTA + Frosted Secondary Actions + Prism Switcher Dots
    ColumnLayout {
        id: heroCopy
        visible: heroBanner.currentHero !== null
        transform: Translate { id: heroOffset }
        anchors {
            left: parent.left
            leftMargin: 40
            bottom: parent.bottom
            bottomMargin: Theme.darkMode ? 48 : 96
        }
        width: Math.min(580, Math.max(300, parent.width - (heroBanner.heroSlides.length > 1 ? 180 : 80)))
        spacing: 10

        Text {
            Layout.fillWidth: true
            text: heroBanner.currentHero ? String(heroBanner.currentHero.title || "") : ""
            color: "#FFFFFF"
            font.pixelSize: heroBanner.width < 1060 ? 38 : 46
            font.bold: true
            font.letterSpacing: -1.3
            lineHeight: 1.06
            wrapMode: Text.Wrap
            maximumLineCount: 2
            elide: Text.ElideRight
            layer.enabled: true
            layer.effect: MultiEffect {
                shadowEnabled: true
                shadowBlur: 0.55
                shadowVerticalOffset: 4
                shadowColor: "#73000000"
            }
        }

        RowLayout {
            Layout.fillWidth: true
            spacing: 8
            visible: heroBanner.currentHero !== null
            readonly property string scoreVal: heroBanner.currentHero ? String(heroBanner.currentHero.score || "").trim() : ""
            readonly property string metaStr: heroBanner.currentHero
                ? String(heroBanner.currentHero.metaLine || heroBanner.currentHero.subtitle || "")
                : ""

            Text {
                visible: parent.scoreVal.length > 0
                Layout.alignment: Qt.AlignVCenter
                text: parent.scoreVal + "分"
                color: "#FFFFFF"
                font.pixelSize: 15
                font.bold: true
                font.features: ({ "tnum": 1 })
            }

            Text {
                visible: parent.scoreVal.length > 0 && parent.metaStr.length > 0
                Layout.alignment: Qt.AlignVCenter
                text: "·"
                color: "#66FFFFFF"
                font.pixelSize: 14
            }

            Text {
                Layout.alignment: Qt.AlignVCenter
                Layout.fillWidth: true
                text: {
                    const s = parent.scoreVal
                    const m = parent.metaStr
                    if (s.length > 0 && m.indexOf("评分 " + s) === 0)
                        return m.replace("评分 " + s + " · ", "").replace("评分 " + s, "")
                    return m
                }
                color: "#DBFFFFFF"
                font.pixelSize: 14
                font.weight: Font.Medium
                font.features: ({ "tnum": 1 })
                elide: Text.ElideRight
            }
        }

        Text {
            Layout.fillWidth: true
            Layout.maximumWidth: 500
            text: heroBanner.currentHero ? String(heroBanner.currentHero.synopsis || "") : ""
            color: "#C7FFFFFF"
            font.pixelSize: 14
            lineHeight: 1.5
            wrapMode: Text.Wrap
            maximumLineCount: 2
            elide: Text.ElideRight
            visible: text.length > 0
        }

        // Primary Cinema Pill + Frosted Secondary Actions (1 Primary + 1 Secondary + 1 Favorite)
        Flow {
            Layout.fillWidth: true
            Layout.topMargin: 8
            spacing: 10

            CinemaPillButton {
                variant: "cinema"
                buttonHeight: 40
                fontSize: 14
                fontWeight: Font.DemiBold
                iconName: heroBanner.primaryIsPlay ? "play" : "info"
                iconSize: 14
                text: "查看作品详情"
                onClicked: if (heroBanner.currentHero) heroBanner.cardActivated(heroBanner.currentHero)
                HoverHandler { cursorShape: Qt.PointingHandCursor }
            }

            CinemaPillButton {
                variant: "frosted"
                backdropSource: heroBanner.backdropSource
                buttonHeight: 40
                fontSize: 13
                fontWeight: Font.Medium
                iconName: "search"
                iconSize: 14
                text: "全站检索片源"
                onClicked: if (heroBanner.currentHero) heroBanner.searchHeroRequested(heroBanner.currentHero)
                HoverHandler { cursorShape: Qt.PointingHandCursor }
            }

            CinemaPillButton {
                variant: "frosted"
                backdropSource: heroBanner.backdropSource
                buttonHeight: 40
                leftPadding: 0
                rightPadding: 0
                implicitWidth: 40
                iconName: "heart"
                iconSize: 16
                active: heroBanner.isCurrentFavorited
                Accessible.name: heroBanner.isCurrentFavorited ? "移出片单" : "加入片单"
                ToolTip.visible: hovered
                ToolTip.text: heroBanner.isCurrentFavorited ? "移出片单" : "加入片单"
                onClicked: if (heroBanner.currentHero) heroBanner.toggleFavoriteRequested(heroBanner.currentHero)
                HoverHandler { cursorShape: Qt.PointingHandCursor }
            }
        }
    }

    // Independent Bottom-Right Hero Slide Switcher Dots (click-to-switch only)
    Row {
        id: dotsRow
        visible: heroBanner.currentHero !== null && heroBanner.heroSlides.length > 1
        anchors {
            right: parent.right
            bottom: parent.bottom
            rightMargin: 40
            bottomMargin: Theme.darkMode ? 50 : 98
        }
        spacing: 6

        Repeater {
            model: heroBanner.heroSlides
            delegate: Button {
                id: dotBtn
                required property var modelData
                required property int index
                readonly property bool selected: index === heroBanner.heroIndex

                width: selected ? 28 : 10
                height: 20
                padding: 0
                hoverEnabled: true
                Accessible.name: "切换封面 " + String(modelData.title || "")
                ToolTip.visible: hovered
                ToolTip.text: String(modelData.title || "")
                ToolTip.delay: 350
                onClicked: heroBanner.heroIndexSelected(index)
                HoverHandler { cursorShape: Qt.PointingHandCursor }

                Behavior on width {
                    NumberAnimation {
                        duration: Motion.reduced ? 0 : Theme.durFastMs
                        easing.type: Easing.BezierSpline
                        easing.bezierCurve: Theme.easeAppleCurve
                    }
                }

                background: Item {
                    Rectangle {
                        anchors.centerIn: parent
                        width: dotBtn.selected ? 28 : 8
                        height: 6
                        radius: 3
                        color: dotBtn.selected
                            ? "#FFFFFF"
                            : (dotBtn.hovered ? "#BFFFFFFF" : "#59FFFFFF")

                        Behavior on width {
                            NumberAnimation {
                                duration: Motion.reduced ? 0 : Theme.durFastMs
                                easing.type: Easing.BezierSpline
                                easing.bezierCurve: Theme.easeAppleCurve
                            }
                        }
                        Behavior on color {
                            ColorAnimation {
                                duration: Motion.reduced ? 0 : Theme.durFastMs
                                easing.type: Easing.BezierSpline
                                easing.bezierCurve: Theme.easeAppleCurve
                            }
                        }
                    }
                }
                contentItem: null
            }
        }
    }

    // Loading Skeleton (renders clean poster & typography placeholders while fetching recommendations)
    Item {
        id: heroSkeleton
        visible: heroBanner.currentHero === null && heroBanner.loadingRecs
        anchors.fill: parent
        property real pulseAlpha: 0.72

        SequentialAnimation {
            running: heroSkeleton.visible && !Motion.reduced
            loops: Animation.Infinite
            NumberAnimation { target: heroSkeleton; property: "pulseAlpha"; from: 0.55; to: 0.92; duration: 950; easing.type: Easing.InOutSine }
            NumberAnimation { target: heroSkeleton; property: "pulseAlpha"; from: 0.92; to: 0.55; duration: 950; easing.type: Easing.InOutSine }
        }

        Rectangle {
            visible: heroBanner.width >= 760
            anchors {
                right: parent.right
                bottom: parent.bottom
                rightMargin: 40
                bottomMargin: 44
            }
            width: 176
            height: 264
            radius: Theme.radiusXl
            color: Theme.bgElev2
            border.width: 1
            border.color: Theme.line
            opacity: heroSkeleton.pulseAlpha

            IrisIcon {
                anchors.centerIn: parent
                name: "film"
                size: 32
                color: Theme.tx3
                opacity: 0.5
            }
        }

        ColumnLayout {
            anchors {
                left: parent.left
                leftMargin: 40
                bottom: parent.bottom
                bottomMargin: 44
            }
            width: Math.min(540, Math.max(280, parent.width - (heroBanner.width >= 760 ? 280 : 80)))
            spacing: 12
            opacity: heroSkeleton.pulseAlpha

            Rectangle {
                Layout.preferredWidth: Math.min(320, parent.width * 0.75)
                Layout.preferredHeight: 34
                radius: 10
                color: Theme.fill2
            }

            Row {
                spacing: 10
                Rectangle { width: 56; height: 14; radius: 7; color: Theme.fill2 }
                Rectangle { width: 170; height: 14; radius: 7; color: Theme.fill }
            }

            Column {
                Layout.fillWidth: true
                spacing: 8
                Rectangle { width: Math.min(440, parent.width); height: 14; radius: 7; color: Theme.fill }
                Rectangle { width: Math.min(280, parent.width * 0.65); height: 14; radius: 7; color: Theme.fill }
            }

            Row {
                Layout.topMargin: 6
                spacing: 10
                Rectangle { width: 124; height: 40; radius: 20; color: Theme.fill2 }
                Rectangle { width: 120; height: 40; radius: 20; color: Theme.fill }
                Rectangle { width: 40; height: 40; radius: 20; color: Theme.fill }
            }

            RowLayout {
                Layout.topMargin: 2
                spacing: 6
                IrisIcon {
                    Layout.alignment: Qt.AlignVCenter
                    name: "film"
                    size: 13
                    color: Theme.tx3
                }
                Text {
                    Layout.alignment: Qt.AlignVCenter
                    text: heroBanner.recommendMode !== "site" && heroBanner.recommendMode !== "off"
                        ? "正在加载 TMDB 放映室片单..."
                        : "正在加载站点推荐..."
                    color: Theme.tx3
                    font.pixelSize: Theme.fontCaption
                }
            }
        }
    }

    // TMDB Key Missing Optical Cinema Guide Card
    Rectangle {
        visible: heroBanner.currentHero === null && !heroBanner.loadingRecs && heroBanner.showTmdbSetup
        anchors {
            left: parent.left
            leftMargin: 40
            bottom: parent.bottom
            bottomMargin: Theme.darkMode ? 48 : 96
        }
        width: Math.min(580, parent.width - 80)
        implicitHeight: tmdbSetupCol.implicitHeight + 48
        radius: Theme.radiusXl
        color: Theme.bgElev
        border.width: 1
        border.color: Theme.line

        ColumnLayout {
            id: tmdbSetupCol
            anchors {
                left: parent.left
                right: parent.right
                top: parent.top
                margins: 24
            }
            spacing: 12

            Rectangle {
                Layout.preferredWidth: 44
                Layout.preferredHeight: 44
                radius: Theme.radiusLg
                color: Theme.bgElev2
                border.width: 1
                border.color: Theme.line

                IrisIcon {
                    anchors.centerIn: parent
                    name: "key"
                    size: 20
                    color: Theme.accent
                }
            }

            Text {
                Layout.fillWidth: true
                text: "配置 TMDB 开启高清放映室"
                color: Theme.tx
                font.pixelSize: Theme.fontPageTitle
                font.weight: Font.DemiBold
                wrapMode: Text.WordWrap
            }

            Text {
                Layout.fillWidth: true
                text: "在设置中填入 TMDB API Key 与地区后，即可浏览 4K 剧照、全球趋势榜单、演职员与分季分集档案"
                color: Theme.tx2
                font.pixelSize: Theme.fontCaption
                lineHeight: 1.5
                wrapMode: Text.WordWrap
            }

            CinemaPillButton {
                Layout.topMargin: 4
                variant: "primary"
                buttonHeight: 38
                fontSize: Theme.fontLabel
                fontWeight: Font.DemiBold
                iconName: "gear"
                iconSize: 14
                text: "前往设置配置 TMDB"
                onClicked: heroBanner.openTmdbSettingsRequested()
                HoverHandler { cursorShape: Qt.PointingHandCursor }
            }
        }
    }

    // Error / Empty Hero Fallback (renders on Theme.bg without dark veil)
    ColumnLayout {
        visible: heroBanner.currentHero === null && !heroBanner.loadingRecs && !heroBanner.showTmdbSetup
        anchors {
            left: parent.left
            leftMargin: 40
            bottom: parent.bottom
            bottomMargin: Theme.darkMode ? 48 : 96
        }
        width: Math.min(580, parent.width - 80)
        spacing: 12

        Rectangle {
            Layout.preferredWidth: 44
            Layout.preferredHeight: 44
            radius: Theme.radiusLg
            color: Theme.bgElev2
            border.width: 1
            border.color: Theme.line

            IrisIcon {
                anchors.centerIn: parent
                name: heroBanner.loadError.length > 0 ? "info" : "film"
                size: 20
                color: heroBanner.loadError.length > 0 ? Theme.warn : Theme.tx2
            }
        }

        Text {
            text: heroBanner.loadError.length > 0 ? "推荐加载失败" : "Irisoptic 放映室"
            color: Theme.tx
            font.pixelSize: Theme.fontPageTitle
            font.weight: Font.DemiBold
        }

        Text {
            Layout.fillWidth: true
            text: heroBanner.loadError.length > 0
                ? heroBanner.loadError
                : (heroBanner.recommendMode === "site" && heroBanner.activeSiteKey.length === 0
                    ? "请通过顶栏导入配置仓，或在设置中切换首页推荐来源。"
                    : "暂无推荐影片。")
            visible: text.length > 0
            color: heroBanner.loadError.length > 0 ? Theme.warn : Theme.tx2
            font.pixelSize: Theme.fontCaption
            wrapMode: Text.WordWrap
        }

        CinemaPillButton {
            visible: heroBanner.loadError.length > 0
            variant: "primary"
            buttonHeight: 36
            fontSize: Theme.fontMicro
            text: "重新加载"
            onClicked: heroBanner.reloadRequested()
            HoverHandler { cursorShape: Qt.PointingHandCursor }
        }
    }

    component HeroMotion: NumberAnimation {
        duration: Motion.reduced ? 0 : Theme.durProgressMs
        easing.type: Easing.BezierSpline
        easing.bezierCurve: Theme.easeAppleCurve
    }
}
