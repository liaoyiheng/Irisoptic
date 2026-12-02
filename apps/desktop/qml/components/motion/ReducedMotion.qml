// API: Motion.reduced is a writable, process-wide override for motion components.
// Qt 6.8 does not expose the Windows animation preference to QML.
pragma Singleton
import QtQml

QtObject {
    property bool reduced: false
}
