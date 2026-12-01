// GENERATED FILE - DO NOT EDIT DIRECTLY.
// Source: shared/design-tokens/tokens.json
// Generator: tools/gen-design-tokens.ps1
package app.irisoptic.designsystem

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

@Immutable
data class IrisColorPalette(
    val bgSunk: Color,
    val bg: Color,
    val bgElev: Color,
    val bgElev2: Color,
    val fill: Color,
    val fill2: Color,
    val fill3: Color,
    val line: Color,
    val line2: Color,
    val tx: Color,
    val tx2: Color,
    val tx3: Color,
    val priBg: Color,
    val priTx: Color,
    val accent: Color,
    val accentTx: Color,
    val accentSoft: Color,
    val accentLine: Color,
    val ok: Color,
    val warn: Color,
    val err: Color,
    val info: Color
)

val IrisDarkPalette: IrisColorPalette = IrisColorPalette(
    bgSunk = Color(0xFF050507L),
    bg = Color(0xFF000000L),
    bgElev = Color(0xFF101014L),
    bgElev2 = Color(0xFF19191FL),
    fill = Color(0x0EFFFFFFL),
    fill2 = Color(0x18FFFFFFL),
    fill3 = Color(0x26FFFFFFL),
    line = Color(0x0EFFFFFFL),
    line2 = Color(0x24FFFFFFL),
    tx = Color(0xFFF5F5F7L),
    tx2 = Color(0xFFA1A1AAL),
    tx3 = Color(0xFF6E6E77L),
    priBg = Color(0xFFF5F5F7L),
    priTx = Color(0xFF09090BL),
    accent = Color(0xFF0A84FFL),
    accentTx = Color(0xFFFFFFFFL),
    accentSoft = Color(0x260A84FFL),
    accentLine = Color(0x5C0A84FFL),
    ok = Color(0xFF30D158L),
    warn = Color(0xFFFF9F0AL),
    err = Color(0xFFFF453AL),
    info = Color(0xFF0A84FFL)
)

val IrisLightPalette: IrisColorPalette = IrisColorPalette(
    bgSunk = Color(0xFFF5F5F7L),
    bg = Color(0xFFFFFFFFL),
    bgElev = Color(0xFFF4F4F7L),
    bgElev2 = Color(0xFFEAEAEFL),
    fill = Color(0x0B0B0B0EL),
    fill2 = Color(0x140B0B0EL),
    fill3 = Color(0x210B0B0EL),
    line = Color(0x0E0B0B0EL),
    line2 = Color(0x240B0B0EL),
    tx = Color(0xFF0B0B0EL),
    tx2 = Color(0xFF52525BL),
    tx3 = Color(0xFF85858FL),
    priBg = Color(0xFF0B0B0EL),
    priTx = Color(0xFFFFFFFFL),
    accent = Color(0xFF007AFFL),
    accentTx = Color(0xFFFFFFFFL),
    accentSoft = Color(0x1A007AFFL),
    accentLine = Color(0x47007AFFL),
    ok = Color(0xFF248A3DL),
    warn = Color(0xFFB25000L),
    err = Color(0xFFD70015L),
    info = Color(0xFF007AFFL)
)

object IrisMotionTokens {
    const val durPressMs: Int = 90
    const val durFastMs: Int = 170
    const val durMediumMs: Int = 300
    const val durExitMs: Int = 170
    const val durSlowMs: Int = 480
}

object IrisRadiusTokens {
    const val sm: Int = 6
    const val md: Int = 10
    const val lg: Int = 14
    const val xl: Int = 18
}
