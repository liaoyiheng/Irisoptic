pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Irisoptic.Desktop

Button {
    id: card
    property var item: ({})
    property var entry: item
    property string title: entry.title || entry.name || qsTr("未命名")
    property string subtitle: entry.siteName || entry.site_name || entry.anchorName || entry.episodeName ||
        entry.episode_name || (entry.year ? String(entry.year) : "")
    property color accent: Theme.accentFg
    property string badge: ""
    property string detail: subtitle
    property bool compact: false
    property int rank: 0
    property url thumbnail: entry.frameUrl || entry.frame_url || entry.thumbnailUrl || ""
    property url poster: entry.posterUrl || entry.poster_url || entry.coverUrl || entry.cover_url || entry.logoUrl || ""
    property bool showImage: true
    property string ratingText: ""
    property bool favorited: Boolean(entry && entry.favorited)
    property bool showHoverBar: false
    readonly property real mediaDuration: entry.durationMs || entry.duration_ms || 0
    readonly property real mediaPosition: entry.positionMs || entry.position_ms || 0
    property bool wide: !!thumbnail.toString() || mediaDuration > 0
    property real progress: mediaDuration > 0 ? Math.min(1, Math.max(0, mediaPosition / mediaDuration)) : 0
    property var actions: []
    readonly property string resolvedRating: ratingText.length > 0 ? ratingText
        : (Number(entry && entry.rating) > 0 ? "★ " + Number(entry.rating).toFixed(1) : "")
    readonly property bool hasTopLeftBadge: rank > 0 || badge.length > 0
    readonly property color rankColor: rank === 1 ? "#F5C66D" : rank === 2 ? "#CBD5E1" : rank === 3 ? "#FDBA74" : "#FFFFFF"
    readonly property bool barActive: card.hovered || card.activeFocus || searchBtn.hovered || favBtn.hovered

    signal contextRequested(real x, real y)
    signal searchClicked()
    signal favoriteClicked()

    text: title
    implicitWidth: wide ? 224 : 164
    implicitHeight: !showImage ? 54 : wide ? 162 : compact ? 204 : 280
    padding: showImage ? 0 : 10
    hoverEnabled: true
    Accessible.name: title + (detail ? " · " + detail : "")

    background: Rectangle { radius: card.wide ? 15 : 16; color: !card.showImage && (card.hovered || card.activeFocus) ? Theme.infoBg : "transparent"; border.width: card.visualFocus ? 2 : 0; border.color: card.accent }
    transform: Translate { y: card.hovered && card.showImage && !Theme.reducedMotion ? -2 : 0; Behavior on y { NumberAnimation { duration: Theme.durBase; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeLiquid } } }
    TapHandler { acceptedButtons: Qt.RightButton; onTapped: (point, button) => card.contextRequested(point.position.x, point.position.y) }

    contentItem: ColumnLayout {
        spacing: 0
        Rectangle {
            id: art
            visible: card.showImage
            Layout.fillWidth: true
            Layout.fillHeight: true
            Layout.minimumHeight: 48
            Layout.preferredHeight: card.wide ? width * 9 / 16 : width * 3 / 2
            radius: card.wide ? 15 : 16
            color: Theme.dark ? "#12131A" : "#D4D1CA"
            clip: true
            gradient: Gradient {
                GradientStop { position: 0.0; color: Theme.dark ? "#22242E" : "#E5E3DE" }
                GradientStop { position: 1.0; color: Theme.dark ? "#12131A" : "#D4D1CA" }
            }

            Rectangle {
                anchors.fill: parent; visible: artwork.status !== Image.Ready
                gradient: Gradient {
                    GradientStop { position: 0.0; color: Theme.alpha(card.accent, Theme.dark ? 0.14 : 0.16) }
                    GradientStop { position: 0.55; color: "transparent" }
                }
            }
            Item {
                anchors.fill: parent
                visible: artwork.status !== Image.Ready
                IrisIcon {
                    anchors.top: parent.top; anchors.left: parent.left
                    anchors.topMargin: card.hasTopLeftBadge ? 34 : 10; anchors.leftMargin: 10
                    name: card.wide ? "tv" : "drama"; size: 15
                    color: Theme.dark ? Theme.white(0.45) : Theme.ink(0.45)
                }
                Label {
                    anchors.centerIn: parent; width: parent.width - 28
                    text: card.title; maximumLineCount: 2; wrapMode: Text.Wrap; elide: Text.ElideRight
                    horizontalAlignment: Text.AlignHCenter; font.pixelSize: 13; font.weight: Font.DemiBold; lineHeight: 1.3
                    color: Theme.dark ? Theme.white(0.88) : Theme.ink(0.84)
                }
                Label {
                    anchors.horizontalCenter: parent.horizontalCenter; anchors.bottom: parent.bottom
                    anchors.bottomMargin: card.progress > 0 ? 18 : 12; text: qsTr("暂无海报资料")
                    font.pixelSize: 11; color: Theme.dark ? Theme.white(0.46) : Theme.ink(0.46)
                }
            }

            Image {
                id: artwork
                anchors.fill: parent
                readonly property url frame: card.thumbnail
                source: frame.toString() ? frame : card.poster
                onFrameChanged: source = frame.toString() ? frame : card.poster
                Connections { target: card; function onPosterChanged() { artwork.source = artwork.frame.toString() ? artwork.frame : card.poster } }
                onStatusChanged: if (status === Image.Error && source.toString() !== card.poster.toString()) source = card.poster
                asynchronous: true; cache: true
                sourceSize: card.wide ? Qt.size(448, 252) : Qt.size(328, 492)
                fillMode: Image.PreserveAspectCrop; transformOrigin: Item.Center
                scale: card.hovered && !Theme.reducedMotion ? 1.045 : 1.0
                Behavior on scale { NumberAnimation { duration: Theme.reducedMotion ? 0 : 300; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeLiquid } }
            }

            Rectangle {
                anchors.left: parent.left; anchors.right: parent.right; anchors.bottom: parent.bottom; height: 30; visible: card.progress > 0
                gradient: Gradient { GradientStop { position: 0.0; color: "transparent" } GradientStop { position: 1.0; color: "#B8050609" } }
            }
            Rectangle {
                visible: card.progress > 0; anchors.left: parent.left; anchors.right: parent.right; anchors.bottom: parent.bottom; anchors.margins: 8
                height: 3.5; radius: 999; color: Theme.white(0.28)
                Rectangle { width: parent.width * card.progress; height: parent.height; radius: 999; color: Theme.accentSolid }
            }

            Rectangle {
                id: tlBadge
                visible: card.hasTopLeftBadge
                anchors.top: parent.top; anchors.left: parent.left; anchors.margins: 8
                height: 22; radius: 999; color: "#BA080A0F"; border.width: 1; border.color: Theme.white(0.16)
                width: Math.min(tlText.implicitWidth + 16, Math.max(40, art.width - (trBadge.visible ? trBadge.width + 24 : 16)))
                Label {
                    id: tlText
                    anchors.centerIn: parent; width: parent.width - 14; horizontalAlignment: Text.AlignHCenter
                    text: (card.rank > 0 ? "#" + card.rank : "") + (card.rank > 0 && card.badge ? "  " : "") + card.badge
                    color: card.rankColor; font.pixelSize: 11; font.bold: true; elide: Text.ElideRight
                }
            }
            Rectangle {
                id: trBadge
                visible: card.resolvedRating.length > 0
                anchors.top: parent.top; anchors.right: parent.right; anchors.margins: 8
                height: 22; width: trText.implicitWidth + 16; radius: 999
                color: "#BA080A0F"; border.width: 1; border.color: Theme.white(0.16)
                Label { id: trText; anchors.centerIn: parent; text: card.resolvedRating; color: "#F5C66D"; font.pixelSize: 11; font.bold: true }
            }

            Item {
                id: hoverBar
                anchors.left: parent.left; anchors.right: parent.right; anchors.bottom: parent.bottom; height: 56
                opacity: card.showHoverBar && card.barActive ? 1 : 0
                visible: card.showHoverBar && opacity > 0
                Behavior on opacity { NumberAnimation { duration: Theme.reducedMotion ? 0 : 160 } }
                transform: Translate {
                    y: card.barActive || Theme.reducedMotion ? 0 : 6
                    Behavior on y { NumberAnimation { duration: Theme.reducedMotion ? 0 : 180; easing.type: Easing.BezierSpline; easing.bezierCurve: Theme.easeLiquid } }
                }
                Rectangle { anchors.fill: parent; gradient: Gradient { GradientStop { position: 0.0; color: "transparent" } GradientStop { position: 1.0; color: "#E008090D" } } }
                RowLayout {
                    anchors.left: parent.left; anchors.right: parent.right; anchors.bottom: parent.bottom; anchors.margins: 8; spacing: 6
                    AbstractButton {
                        id: searchBtn
                        Layout.fillWidth: true; Layout.preferredHeight: 28; hoverEnabled: true
                        scale: down && !Theme.reducedMotion ? 0.94 : 1; onClicked: card.searchClicked()
                        background: Rectangle { radius: 999; color: searchBtn.hovered ? "#FFFFFF" : "#EBFFFFFF" }
                        contentItem: Row {
                            anchors.centerIn: parent; spacing: 4
                            IrisIcon { name: "search"; size: 12; color: "#0B0B0E"; anchors.verticalCenter: parent.verticalCenter }
                            Label { text: qsTr("搜源"); color: "#0B0B0E"; font.pixelSize: 11; font.bold: true; anchors.verticalCenter: parent.verticalCenter }
                        }
                    }
                    AbstractButton {
                        id: favBtn
                        Layout.preferredWidth: 28; Layout.preferredHeight: 28; hoverEnabled: true
                        scale: down && !Theme.reducedMotion ? 0.92 : 1; onClicked: card.favoriteClicked()
                        Accessible.name: card.favorited ? qsTr("取消收藏") : qsTr("收藏")
                        background: Rectangle {
                            radius: 14; color: card.favorited ? Theme.accentSolid : (favBtn.hovered ? Theme.white(0.32) : Theme.white(0.22))
                            border.width: card.favorited ? 0 : 1; border.color: Theme.white(0.18)
                        }
                        contentItem: Item {
                            IrisIcon { anchors.centerIn: parent; name: card.favorited ? "heartFilled" : "heart"; size: 13; color: card.favorited ? (Theme.dark ? "#0B0B0E" : "#FFFFFF") : "#FFFFFF" }
                        }
                    }
                }
            }

            RowLayout {
                anchors.right: parent.right; anchors.bottom: parent.bottom; anchors.margins: 7; spacing: 5
                opacity: !card.showHoverBar && card.actions.length > 0 && (card.hovered || card.activeFocus) ? 1 : 0
                visible: opacity > 0
                Behavior on opacity { NumberAnimation { duration: Theme.durFast } }
                Repeater {
                    model: card.actions
                    delegate: LiquidGlassButton {
                        required property var modelData
                        variant: "orb"; forceDark: true; iconName: modelData.icon || "play"
                        accessibleName: modelData.text || card.title
                        onClicked: if (typeof modelData.action === "function") modelData.action(); else card.clicked()
                    }
                }
            }

            Rectangle {
                anchors.fill: parent; radius: parent.radius; color: "transparent"; border.width: 1
                border.color: card.hovered || card.activeFocus ? Theme.accentRim : (Theme.dark ? Theme.white(0.08) : Theme.ink(0.08))
            }
        }

        Item { Layout.preferredHeight: 7; visible: card.showImage }
        Label { text: card.title; Layout.fillWidth: true; maximumLineCount: 1; elide: Text.ElideRight; font.pixelSize: 14; font.weight: Font.DemiBold; color: Theme.textPrimary }
        Label { text: card.detail; Layout.fillWidth: true; Layout.topMargin: 2; maximumLineCount: 1; elide: Text.ElideRight; color: Theme.textMuted; font.pixelSize: 12; visible: text.length > 0 }
    }
}
