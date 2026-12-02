// API: wrap popover content in this Item and bind shown. Uses the
// SheetTransition API with the prototype's popover timing and transform.
import QtQuick
import Irisoptic.Desktop

SheetTransition {
    durationMs: Theme.durPopoverMs
    enterOffset: 6
    exitOffset: 4
    enterScale: 0.94
    exitScale: 0.96
}
