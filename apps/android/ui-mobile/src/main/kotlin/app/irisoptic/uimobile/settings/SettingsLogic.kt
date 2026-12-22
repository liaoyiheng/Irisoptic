package app.irisoptic.uimobile.settings

/**
 * Three-tier appearance theme mode aligned with `public/mobile/settings.mjs`.
 */
internal enum class SettingsThemeMode(val id: String, val label: String) {
    System("system", "跟随系统"),
    Light("light", "浅色"),
    Dark("dark", "深色"),
}

/**
 * Resolves the active [SettingsThemeMode] from persisted dark-theme flag and follow-system state.
 */
internal fun resolveThemeMode(
    followSystem: Boolean,
    darkTheme: Boolean,
): SettingsThemeMode = when {
    followSystem -> SettingsThemeMode.System
    darkTheme -> SettingsThemeMode.Dark
    else -> SettingsThemeMode.Light
}

/**
 * Resolves the effective dark-theme boolean to persist for a selected [SettingsThemeMode].
 */
internal fun resolveDarkThemeForMode(
    mode: SettingsThemeMode,
    systemDarkTheme: Boolean,
): Boolean = when (mode) {
    SettingsThemeMode.System -> systemDarkTheme
    SettingsThemeMode.Light -> false
    SettingsThemeMode.Dark -> true
}

/**
 * Formats the Appearance section summary label for the settings navigation list.
 */
internal fun formatThemeModeSummary(
    mode: SettingsThemeMode,
    systemDarkTheme: Boolean,
): String = when (mode) {
    SettingsThemeMode.System -> if (systemDarkTheme) "跟随系统（深色）" else "跟随系统（浅色）"
    SettingsThemeMode.Light -> "浅色"
    SettingsThemeMode.Dark -> "深色"
}

/**
 * Back-navigation target for the Settings screen.
 */
internal enum class SettingsBackAction {
    ReturnToSectionList,
    ExitSettings,
}

/**
 * Decides whether pressing Back in Settings returns to the compact section list or exits Settings
 * directly back to the calling route.
 *
 * When Settings was opened directly to a specific [initialSectionId] (for example `"iptv"` or
 * `"pack"`) on a compact screen, pressing Back exits immediately to the source screen instead of
 * stepping through the Settings root directory.
 */
internal fun resolveSettingsBackAction(
    isWide: Boolean,
    initialSectionId: String?,
    activeSectionId: String?,
): SettingsBackAction {
    if (isWide || activeSectionId.isNullOrBlank()) return SettingsBackAction.ExitSettings
    val openedDirectlyToActive = !initialSectionId.isNullOrBlank() && initialSectionId == activeSectionId
    return if (openedDirectlyToActive) {
        SettingsBackAction.ExitSettings
    } else {
        SettingsBackAction.ReturnToSectionList
    }
}

/**
 * Classifies an IPTV subscription source URL as either a remote HTTP(S) subscription
 * (`"远程订阅"`) or a local playlist (`"本地清单"`).
 */
internal fun resolveIptvSourceTypeLabel(url: String?): String {
    val trimmed = url?.trim().orEmpty()
    val isRemote = trimmed.startsWith("http://", ignoreCase = true) ||
        trimmed.startsWith("https://", ignoreCase = true)
    return if (isRemote) "远程订阅" else "本地清单"
}

internal const val SettingsLightBackground = 0xFFF2F2F7L
internal const val SettingsLightGroup = 0xFFFFFFFFL
internal const val SettingsLightAccent = 0xFF0064CCL

internal fun stepEpgOffset(hours: Int, delta: Int): Int =
    (hours.coerceIn(-12, 12) + delta.coerceIn(-1, 1)).coerceIn(-12, 12)

internal fun resolveCanonicalPanBrandId(rawPanId: String?): String {
    val slug = rawPanId?.trim()?.lowercase().orEmpty()
    return when (slug) {
        "quark" -> "quark"
        "uc" -> "uc"
        "aliyun", "alipan" -> "aliyun"
        "baidu" -> "baidu"
        "p115", "115" -> "p115"
        "p189", "189", "tianyi" -> "p189"
        "p123", "123" -> "p123"
        "p139", "139", "yidong", "mobile_cloud" -> "p139"
        "xunlei", "thunder" -> "xunlei"
        "guangya" -> "guangya"
        else -> "fallback"
    }
}

internal fun resolveBulkSiteToggleTarget(enabledCount: Int, totalCount: Int): Boolean =
    totalCount > 0 && enabledCount < totalCount

internal fun formatEnabledSitesSummary(enabledCount: Int, totalCount: Int): String =
    "已启用 $enabledCount / 共 $totalCount"

internal data class CatalogRegionPair(
    val releaseRegion: String,
    val watchRegion: String,
)

internal fun resolveCatalogRegionPair(
    rawRegion: String?,
    rawWatchRegion: String?,
    fallback: String = "CN",
): CatalogRegionPair {
    val release = rawRegion?.trim().orEmpty().ifBlank { fallback }
    val watch = rawWatchRegion?.trim().orEmpty().ifBlank { release }
    return CatalogRegionPair(releaseRegion = release, watchRegion = watch)
}
