package app.irisoptic.designsystem

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * Plus Jakarta Sans（原型 `--font-sans`）。只覆盖拉丁字母和数字，中文字形由系统字体回退。
 * 字体文件来源与授权见 `shared/assets/fonts/plus-jakarta-sans`。
 */
val IrisFontFamily: FontFamily = FontFamily(
    Font(R.font.plus_jakarta_sans_regular, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans_medium, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans_semibold, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans_bold, FontWeight.Bold),
    Font(R.font.plus_jakarta_sans_extrabold, FontWeight.ExtraBold),
)

/** 原型 `font-variant-numeric: tabular-nums`：时间、延迟、进度等数字列使用。 */
val TabularNums: TextStyle = TextStyle(fontFeatureSettings = "tnum")

/** Applies `tabular-nums` font feature settings to any [TextStyle]. */
fun TextStyle.tabularNums(): TextStyle = copy(fontFeatureSettings = "tnum")

/** 原型标题字距 `tracking-[-0.02em]` 到 `tracking-[-0.035em]`。 */
object IrisTracking {
    val title = (-0.03).em
    val heading = (-0.02).em
}

/** Semantic typography scale aligned 1:1 with [IrisTypographyTokens]. */
object IrisTypography {
    val tvHero: TextStyle = TextStyle(
        fontFamily = IrisFontFamily,
        fontSize = IrisTypographyTokens.tvHero.sp,
        lineHeight = 82.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = IrisTracking.title,
    )
    val desktopHero: TextStyle = TextStyle(
        fontFamily = IrisFontFamily,
        fontSize = IrisTypographyTokens.desktopHero.sp,
        lineHeight = 64.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = IrisTracking.title,
    )
    val phoneHero: TextStyle = TextStyle(
        fontFamily = IrisFontFamily,
        fontSize = IrisTypographyTokens.phoneHero.sp,
        lineHeight = 39.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = IrisTracking.title,
    )
    val pageTitle: TextStyle = TextStyle(
        fontFamily = IrisFontFamily,
        fontSize = IrisTypographyTokens.pageTitle.sp,
        lineHeight = 34.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = IrisTracking.title,
    )
    val modalTitle: TextStyle = TextStyle(
        fontFamily = IrisFontFamily,
        fontSize = IrisTypographyTokens.modalTitle.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = IrisTracking.heading,
    )
    val sectionTitle: TextStyle = TextStyle(
        fontFamily = IrisFontFamily,
        fontSize = IrisTypographyTokens.sectionTitle.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = IrisTracking.heading,
    )
    val body: TextStyle = TextStyle(
        fontFamily = IrisFontFamily,
        fontSize = IrisTypographyTokens.body.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal,
    )
    val label: TextStyle = TextStyle(
        fontFamily = IrisFontFamily,
        fontSize = IrisTypographyTokens.label.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Medium,
    )
    val caption: TextStyle = TextStyle(
        fontFamily = IrisFontFamily,
        fontSize = IrisTypographyTokens.caption.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Normal,
    )
    val micro: TextStyle = TextStyle(
        fontFamily = IrisFontFamily,
        fontSize = IrisTypographyTokens.micro.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
    )
}

internal fun irisTypography(): Typography {
    val base = Typography()
    fun TextStyle.withIrisFont() = copy(fontFamily = IrisFontFamily)
    return Typography(
        displayLarge = base.displayLarge.withIrisFont(),
        displayMedium = base.displayMedium.withIrisFont(),
        displaySmall = base.displaySmall.withIrisFont(),
        headlineLarge = base.headlineLarge.withIrisFont(),
        headlineMedium = base.headlineMedium.withIrisFont(),
        headlineSmall = base.headlineSmall.withIrisFont(),
        titleLarge = base.titleLarge.withIrisFont(),
        titleMedium = base.titleMedium.withIrisFont(),
        titleSmall = base.titleSmall.withIrisFont(),
        bodyLarge = base.bodyLarge.withIrisFont(),
        bodyMedium = base.bodyMedium.withIrisFont(),
        bodySmall = base.bodySmall.withIrisFont(),
        labelLarge = base.labelLarge.withIrisFont(),
        labelMedium = base.labelMedium.withIrisFont(),
        labelSmall = base.labelSmall.withIrisFont(),
    )
}
