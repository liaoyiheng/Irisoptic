package app.irisoptic.uimobile.settings

import app.irisoptic.corebridge.child
import app.irisoptic.corebridge.obj
import app.irisoptic.corebridge.text
import app.irisoptic.featurestate.normalizePanId
import app.irisoptic.featurestate.toSourcePanId

/**
 * Standalone JVM unit tests for Settings pure logic:
 * 1. IPTV source URL remote vs local subtitle classification;
 * 2. Three-tier theme mode resolution & summary formatting;
 * 3. Compact-screen back-navigation decision when opened with an external `initialSection`.
 */
object SettingsIptvLabelTest {
    @JvmStatic
    fun main(args: Array<String>) {
        check(torrentCacheLimits == listOf(1073741824L, 2147483648L, 4294967296L))
        check(torrentCacheLimits.map(::torrentCacheLabel) == listOf("1 GB", "2 GB", "4 GB"))
        check(torrentCacheLabel(0) == "0 B" && torrentCacheLabel(480L shl 20) == "480 MB")
        iptvSourceTypeClassification()
        threeTierThemeModeMapping()
        compactDirectSectionBackDecision()
        check(SettingsLightBackground == 0xFFF2F2F7L && SettingsLightGroup == 0xFFFFFFFFL)
        check(SettingsLightAccent == 0xFF0064CCL)
        check(stepEpgOffset(0, 1) == 1 && stepEpgOffset(0, -1) == -1)
        check(stepEpgOffset(12, 1) == 12 && stepEpgOffset(-12, -1) == -12)
        check(stepEpgOffset(-12, 1) == -11 && stepEpgOffset(12, -1) == 11)
        check(stepEpgOffset(99, 5) == 12 && stepEpgOffset(-99, -5) == -12)
        panBrandMatchingCoversAllTenProviders()
        siteBulkToggleAndSummaryLogic()
        dualRegionPreferencesResolution()
        activePackMustMatchSubmission()
        sourceTierFiltering()
        normalizedPanCredentials()
        wholeJsonFields()
        println("12 settings logic test suites passed")
    }

    private fun sourceTierFiltering() {
        check(SiteTierLabels == listOf("全部", "4K 网盘", "在线站", "CMS 采集", "磁力"))
        val sites = (1..4).map { obj("tier" to it, "siteKey" to "Site$it") }
        val unclassified = listOf(obj(), obj("tier" to 5), obj("tier" to "invalid"))
        val all = sites + unclassified
        check(filterSites(all, 0, "") == all)
        check(unclassified.all { siteTier(it) == null })
        for (tier in 1..4) {
            check(filterSites(all, tier, "site") == listOf(sites[tier - 1]))
            check(filterSites(all, tier, "missing").isEmpty())
        }
        check(siteTier(obj("irisMeta" to obj("tier" to 3))) == 3)
    }

    private fun normalizedPanCredentials() {
        val ids = mapOf(
            "quark" to "quark", "uc" to "uc", "baidu" to "baidu", "aliyun" to "aliyun",
            "guangya" to "guangya", "p115" to "115", "p123" to "123", "p139" to "139",
            "p189" to "189", "thunder" to "xunlei",
        )
        val accounts = ids.values.map { obj("panId" to it, "state" to "ready") }
        val caps = ids.keys.map { obj("sourcePanId" to it, "supportsCleanup" to true) }
        for ((source, internalId) in ids) {
            check(normalizePanId(" ${source.uppercase()} ") == internalId)
            check(toSourcePanId(internalId) == source)
            check(findPanProvider(source) != null && findPanProvider(source) == findPanProvider(internalId))
            val summary = resolvePanAccountSummary(source, accounts, caps)
            check(summary.bound && summary.supportsCleanup && summary.panId == internalId)
        }
        check(countBoundPans(accounts + accounts) == 10)
        check(normalizePanId(" DIRECT ") == "direct" && toSourcePanId("direct") == "direct")
        check(findPanProvider("direct") == null)
    }

    private fun wholeJsonFields() {
        val raw = "  {\n  \"nested\": [1, true] }  \n"
        for ((id, key) in listOf("p139" to "session", "p139" to "device", "thunder" to "thunderCfg")) {
            val spec = checkNotNull(findPanProvider(id))
            val fields = resolveChallengeFields(listOf(obj("key" to key)), spec)
            check(fields.single().json)
            val input = if (key == "device") mapOf("session" to "{}", key to raw) else mapOf(key to raw)
            check(validatePanSubmit("manual", fields, input, "", spec) == null)
            check(validatePanSubmit("manual", fields, input + (key to "{"), "", spec) != null)
            check(validatePanSubmit("manual", fields, input + (key to "[]"), "", spec) != null)
            val saved = buildPanAuthPayload("manual", obj(), input, "").child("fields")
            check(saved.keys == input.keys && saved.text(key) == raw)
        }
        val declared = resolveChallengeFields(listOf(obj("key" to "custom", "type" to "JSON")), null)
        check(declared.single().json)
        check(validatePanSubmit("manual", declared, mapOf("custom" to "["), "", null) != null)
        check(validatePanSubmit("manual", declared, mapOf("custom" to "[1]"), "", null) == null)
    }

    private fun activePackMustMatchSubmission() {
        val path = "/cache/selected.json"
        val source = obj("origin_path" to path)
        val selected = obj("isActive" to true, "source" to source)
        val inactive = obj("isActive" to false, "source" to source)
        check(importedPackActive(path, listOf(inactive), listOf(selected)))
        check(!importedPackActive(path, emptyList(), listOf(inactive)))
        check(!importedPackActive("/another", emptyList(), listOf(selected)))
        check(!importedPackActive(path, listOf(selected), listOf(selected, inactive)))
    }

    private fun iptvSourceTypeClassification() {
        check(resolveIptvSourceTypeLabel("https://iptv-org.github.io/iptv/index.m3u") == "远程订阅")
        check(resolveIptvSourceTypeLabel("HTTP://example.com/live.m3u8") == "远程订阅")
        check(resolveIptvSourceTypeLabel("  HtTpS://mirror.test/channels.m3u  ") == "远程订阅")

        check(resolveIptvSourceTypeLabel("") == "本地清单")
        check(resolveIptvSourceTypeLabel("   ") == "本地清单")
        check(resolveIptvSourceTypeLabel(null) == "本地清单")
        check(resolveIptvSourceTypeLabel("content://com.android.providers.downloads/document/42") == "本地清单")
        check(resolveIptvSourceTypeLabel("/storage/emulated/0/Download/tv.m3u") == "本地清单")
        check(resolveIptvSourceTypeLabel("file:///data/user/0/app.irisoptic/playlist.m3u") == "本地清单")
    }

    private fun threeTierThemeModeMapping() {
        check(resolveThemeMode(followSystem = true, darkTheme = true) == SettingsThemeMode.System)
        check(resolveThemeMode(followSystem = true, darkTheme = false) == SettingsThemeMode.System)
        check(resolveThemeMode(followSystem = false, darkTheme = true) == SettingsThemeMode.Dark)
        check(resolveThemeMode(followSystem = false, darkTheme = false) == SettingsThemeMode.Light)

        check(resolveDarkThemeForMode(SettingsThemeMode.System, systemDarkTheme = true))
        check(!resolveDarkThemeForMode(SettingsThemeMode.System, systemDarkTheme = false))
        check(!resolveDarkThemeForMode(SettingsThemeMode.Light, systemDarkTheme = true))
        check(resolveDarkThemeForMode(SettingsThemeMode.Dark, systemDarkTheme = false))

        check(formatThemeModeSummary(SettingsThemeMode.System, systemDarkTheme = true) == "跟随系统（深色）")
        check(formatThemeModeSummary(SettingsThemeMode.System, systemDarkTheme = false) == "跟随系统（浅色）")
        check(formatThemeModeSummary(SettingsThemeMode.Light, systemDarkTheme = true) == "浅色")
        check(formatThemeModeSummary(SettingsThemeMode.Dark, systemDarkTheme = false) == "深色")
    }

    private fun compactDirectSectionBackDecision() {
        // External deep-link into "iptv" / "pack" / "appearance" on compact screen -> exit directly to source route
        check(
            resolveSettingsBackAction(
                isWide = false,
                initialSectionId = "iptv",
                activeSectionId = "iptv",
            ) == SettingsBackAction.ExitSettings,
        )
        check(
            resolveSettingsBackAction(
                isWide = false,
                initialSectionId = "pack",
                activeSectionId = "pack",
            ) == SettingsBackAction.ExitSettings,
        )
        check(
            resolveSettingsBackAction(
                isWide = false,
                initialSectionId = "appearance",
                activeSectionId = "appearance",
            ) == SettingsBackAction.ExitSettings,
        )

        // Opened from Settings root (initialSectionId == null) and navigated into a section -> return to directory
        check(
            resolveSettingsBackAction(
                isWide = false,
                initialSectionId = null,
                activeSectionId = "iptv",
            ) == SettingsBackAction.ReturnToSectionList,
        )

        // Compact root menu (activeSectionId == null) -> exit settings
        check(
            resolveSettingsBackAction(
                isWide = false,
                initialSectionId = null,
                activeSectionId = null,
            ) == SettingsBackAction.ExitSettings,
        )

        // Wide tablet layout always exits settings on top-bar back
        check(
            resolveSettingsBackAction(
                isWide = true,
                initialSectionId = null,
                activeSectionId = "appearance",
            ) == SettingsBackAction.ExitSettings,
        )
    }

    private fun panBrandMatchingCoversAllTenProviders() {
        val canonicalTen = listOf(
            "quark", "uc", "aliyun", "baidu", "p115",
            "p189", "p123", "p139", "xunlei", "guangya",
        )
        canonicalTen.forEach { id ->
            check(resolveCanonicalPanBrandId(id) == id)
            check(resolveCanonicalPanBrandId("  ${id.uppercase()}  ") == id)
        }
        check(resolveCanonicalPanBrandId("115") == "p115")
        check(resolveCanonicalPanBrandId("tianyi") == "p189")
        check(resolveCanonicalPanBrandId("123") == "p123")
        check(resolveCanonicalPanBrandId("yidong") == "p139")
        check(resolveCanonicalPanBrandId("alipan") == "aliyun")
        check(resolveCanonicalPanBrandId("thunder") == "xunlei")
        check(resolveCanonicalPanBrandId("unknown_drive") == "fallback")
        check(resolveCanonicalPanBrandId(null) == "fallback")
    }

    private fun siteBulkToggleAndSummaryLogic() {
        check(formatEnabledSitesSummary(3, 18) == "已启用 3 / 共 18")
        check(resolveBulkSiteToggleTarget(enabledCount = 0, totalCount = 5))
        check(resolveBulkSiteToggleTarget(enabledCount = 3, totalCount = 5))
        check(!resolveBulkSiteToggleTarget(enabledCount = 5, totalCount = 5))
        check(!resolveBulkSiteToggleTarget(enabledCount = 0, totalCount = 0))
    }

    private fun dualRegionPreferencesResolution() {
        val defaultPair = resolveCatalogRegionPair(rawRegion = null, rawWatchRegion = null)
        check(defaultPair.releaseRegion == "CN" && defaultPair.watchRegion == "CN")

        val splitPair = resolveCatalogRegionPair(rawRegion = "US", rawWatchRegion = "JP")
        check(splitPair.releaseRegion == "US" && splitPair.watchRegion == "JP")

        val inheritedWatch = resolveCatalogRegionPair(rawRegion = "HK", rawWatchRegion = "   ")
        check(inheritedWatch.releaseRegion == "HK" && inheritedWatch.watchRegion == "HK")
    }
}
