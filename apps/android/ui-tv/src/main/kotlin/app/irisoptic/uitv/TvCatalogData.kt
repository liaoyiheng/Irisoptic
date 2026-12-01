package app.irisoptic.uitv

import androidx.compose.ui.graphics.Color

fun tvArchivalToneColor(seed: Int): Color = when (Math.floorMod(seed, 6)) {
    0 -> Color(0xFF14161D)
    1 -> Color(0xFF121822)
    2 -> Color(0xFF181820)
    3 -> Color(0xFF131B20)
    4 -> Color(0xFF1A1722)
    else -> Color(0xFF141A19)
}

fun tvArchivalAccentColor(seed: Int): Color = when (Math.floorMod(seed, 6)) {
    0 -> Color(0xFF23293A)
    1 -> Color(0xFF1E2D42)
    2 -> Color(0xFF2A2A36)
    3 -> Color(0xFF1E323D)
    4 -> Color(0xFF2C253D)
    else -> Color(0xFF1E312E)
}
