pragma ComponentBehavior: Bound
import QtQuick
import QtQuick.Window

Item {
    id: resizeHandles

    required property Window targetWindow
    readonly property bool canResizeWindow: targetWindow !== null
        && targetWindow.visibility !== Window.Maximized
        && targetWindow.visibility !== Window.FullScreen

    anchors.fill: parent
    z: 200

    MouseArea {
        anchors.top: parent.top; anchors.left: parent.left; anchors.right: parent.right
        height: 5; z: 200; enabled: resizeHandles.canResizeWindow; cursorShape: Qt.SizeVerCursor
        onPressed: resizeHandles.targetWindow.startSystemResize(Qt.TopEdge)
    }
    MouseArea {
        anchors.left: parent.left; anchors.right: parent.right; anchors.bottom: parent.bottom
        height: 5; z: 200; enabled: resizeHandles.canResizeWindow; cursorShape: Qt.SizeVerCursor
        onPressed: resizeHandles.targetWindow.startSystemResize(Qt.BottomEdge)
    }
    MouseArea {
        anchors.top: parent.top; anchors.bottom: parent.bottom; anchors.left: parent.left
        width: 5; z: 200; enabled: resizeHandles.canResizeWindow; cursorShape: Qt.SizeHorCursor
        onPressed: resizeHandles.targetWindow.startSystemResize(Qt.LeftEdge)
    }
    MouseArea {
        anchors.top: parent.top; anchors.bottom: parent.bottom; anchors.right: parent.right
        width: 5; z: 200; enabled: resizeHandles.canResizeWindow; cursorShape: Qt.SizeHorCursor
        onPressed: resizeHandles.targetWindow.startSystemResize(Qt.RightEdge)
    }
    MouseArea {
        anchors.left: parent.left; anchors.top: parent.top
        width: 12; height: 12; z: 201; enabled: resizeHandles.canResizeWindow; cursorShape: Qt.SizeFDiagCursor
        onPressed: resizeHandles.targetWindow.startSystemResize(Qt.LeftEdge | Qt.TopEdge)
    }
    MouseArea {
        anchors.right: parent.right; anchors.top: parent.top
        width: 12; height: 12; z: 201; enabled: resizeHandles.canResizeWindow; cursorShape: Qt.SizeBDiagCursor
        onPressed: resizeHandles.targetWindow.startSystemResize(Qt.RightEdge | Qt.TopEdge)
    }
    MouseArea {
        anchors.left: parent.left; anchors.bottom: parent.bottom
        width: 12; height: 12; z: 201; enabled: resizeHandles.canResizeWindow; cursorShape: Qt.SizeBDiagCursor
        onPressed: resizeHandles.targetWindow.startSystemResize(Qt.LeftEdge | Qt.BottomEdge)
    }
    MouseArea {
        anchors.right: parent.right; anchors.bottom: parent.bottom
        width: 12; height: 12; z: 201; enabled: resizeHandles.canResizeWindow; cursorShape: Qt.SizeFDiagCursor
        onPressed: resizeHandles.targetWindow.startSystemResize(Qt.RightEdge | Qt.BottomEdge)
    }
}
