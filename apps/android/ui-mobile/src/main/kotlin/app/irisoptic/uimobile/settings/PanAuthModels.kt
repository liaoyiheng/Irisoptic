package app.irisoptic.uimobile.settings

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import app.irisoptic.featurestate.normalizePanId
import app.irisoptic.featurestate.toSourcePanId
import app.irisoptic.corebridge.bool
import app.irisoptic.corebridge.field
import app.irisoptic.corebridge.obj
import app.irisoptic.corebridge.text
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

@Immutable
internal data class PanFieldSpec(
    val key: String,
    val label: String,
    val placeholder: String,
    val secret: Boolean = true,
    val required: Boolean = false,
    val json: Boolean = false,
    val helpText: String = "",
)

@Immutable
internal data class PanMethodOption(
    val id: String,
    val label: String,
    val description: String = "",
)

@Immutable
internal data class PanProviderSpec(
    val id: String,
    val name: String,
    val shortMark: String,
    val webUrl: String,
    val brandStart: Color,
    val brandEnd: Color,
    val tags: List<String>,
    val guide: String,
    val defaultMethods: List<String>,
    val fallbackFields: List<PanFieldSpec>,
    val validateManual: (Map<String, String>) -> String? = { null },
)

@Immutable
internal data class PanAccountSummary(
    val panId: String,
    val bound: Boolean,
    val stateText: String,
    val accountLabel: String,
    val supportsCleanup: Boolean,
)

/**
 * Exact 10 cloud drive providers in strict prototype order (`public/mobile/pan-auth.mjs`).
 */
internal val PanProviders: List<PanProviderSpec> = listOf(
    PanProviderSpec(
        id = "quark",
        name = "夸克网盘",
        shortMark = "夸",
        webUrl = "https://pan.quark.cn/",
        brandStart = Color(0xFF2E5BFF),
        brandEnd = Color(0xFF6B46FF),
        tags = listOf("扫码登录", "网页登录", "Cookie"),
        guide = "支持夸克 App 扫码登录，也可在浏览器登录后粘贴 Cookie。",
        defaultMethods = listOf("provider_qr", "manual"),
        fallbackFields = listOf(
            PanFieldSpec("cookie", "Cookie", "粘贴夸克网盘 Cookie", secret = true, required = true),
        ),
    ),
    PanProviderSpec(
        id = "uc",
        name = "UC 网盘",
        shortMark = "UC",
        webUrl = "https://drive.uc.cn/",
        brandStart = Color(0xFFFF8E00),
        brandEnd = Color(0xFFFF4D00),
        tags = listOf("扫码登录", "网页登录", "Cookie"),
        guide = "支持 UC App 扫码登录，也可在浏览器登录后粘贴 Cookie。",
        defaultMethods = listOf("provider_qr", "manual"),
        fallbackFields = listOf(
            PanFieldSpec("cookie", "Cookie", "粘贴 UC 网盘 Cookie", secret = true, required = true),
        ),
    ),
    PanProviderSpec(
        id = "aliyun",
        name = "阿里云盘",
        shortMark = "阿",
        webUrl = "https://www.alipan.com/",
        brandStart = Color(0xFF4D6BFF),
        brandEnd = Color(0xFF7254FF),
        tags = listOf("扫码登录", "Refresh Token"),
        guide = "支持阿里云盘 App 扫码登录，或填写 Refresh Token。",
        defaultMethods = listOf("provider_qr", "manual"),
        fallbackFields = listOf(
            PanFieldSpec("refresh_token", "Refresh Token", "输入 Refresh Token", secret = true, required = true),
        ),
    ),
    PanProviderSpec(
        id = "baidu",
        name = "百度网盘",
        shortMark = "百",
        webUrl = "https://pan.baidu.com/",
        brandStart = Color(0xFF06A7FF),
        brandEnd = Color(0xFF1D6CE0),
        tags = listOf("扫码登录", "网页登录", "Cookie"),
        guide = "支持百度网盘 App 扫码登录，也可在浏览器登录后粘贴 Cookie（含 BDUSS / STOKEN）。",
        defaultMethods = listOf("provider_qr", "manual"),
        fallbackFields = listOf(
            PanFieldSpec("ukWhitelist", "分享者 UK 白名单", "可选", secret = false),
            PanFieldSpec("cookie", "Cookie", "粘贴百度网盘 Cookie（含 BDUSS / STOKEN）", secret = true, required = true),
        ),
    ),
    PanProviderSpec(
        id = "p115",
        name = "115 网盘",
        shortMark = "115",
        webUrl = "https://115.com/",
        brandStart = Color(0xFF1E96FF),
        brandEnd = Color(0xFF0064E5),
        tags = listOf("扫码登录", "网页登录", "Cookie"),
        guide = "支持 115 App 扫码登录，也可在浏览器登录后粘贴 Cookie。",
        defaultMethods = listOf("provider_qr", "manual"),
        fallbackFields = listOf(
            PanFieldSpec("cookie", "Cookie", "粘贴 115 网盘 Cookie", secret = true, required = true),
        ),
    ),
    PanProviderSpec(
        id = "p189",
        name = "天翼云盘",
        shortMark = "翼",
        webUrl = "https://cloud.189.cn/",
        brandStart = Color(0xFFE60027),
        brandEnd = Color(0xFFFF6B1A),
        tags = listOf("扫码登录", "Cookie", "TV Session"),
        guide = "支持天翼云盘 App 扫码登录、填写 Cookie，或填写 TV Session 三元组凭据。",
        defaultMethods = listOf("provider_qr", "manual"),
        fallbackFields = listOf(
            PanFieldSpec("cookie", "Cookie", "可选，浏览器 Cookie", secret = true, required = false),
            PanFieldSpec("access_token", "Access Token", "TV Session Access Token", secret = true, required = false),
            PanFieldSpec("session_key", "Session Key", "TV Session Key", secret = true, required = false),
            PanFieldSpec("family_session_key", "家庭 Session Key", "可选"),
            PanFieldSpec("family_session_secret", "家庭 Session Secret", "可选"),
            PanFieldSpec("refresh_token", "Refresh Token", "可选"),
            PanFieldSpec("session_secret", "Session Secret", "TV Session Secret", secret = true, required = false),
        ),
        validateManual = { values ->
            val hasCookie = !values["cookie"].isNullOrBlank()
            val hasTvSession = !values["access_token"].isNullOrBlank() &&
                !values["session_key"].isNullOrBlank() &&
                !values["session_secret"].isNullOrBlank()
            if (hasCookie || hasTvSession) null else "请填写 Cookie，或完整填写 TV Session 三元组。"
        },
    ),
    PanProviderSpec(
        id = "p123",
        name = "123 云盘",
        shortMark = "123",
        webUrl = "https://www.123pan.com/",
        brandStart = Color(0xFF3391FF),
        brandEnd = Color(0xFF1A5EE8),
        tags = listOf("账号密码", "网页登录", "Token"),
        guide = "可用手机号或邮箱加密码登录，也可直接填写 Token。",
        defaultMethods = listOf("manual"),
        fallbackFields = listOf(
            PanFieldSpec("cookie", "Cookie / Token", "粘贴登录凭据", required = true),
        ),
    ),
    PanProviderSpec(
        id = "p139",
        name = "中国移动云盘",
        shortMark = "移",
        webUrl = "https://yun.139.com/",
        brandStart = Color(0xFF0085D0),
        brandEnd = Color(0xFF00B87C),
        tags = listOf("会话 JSON", "Cookie"),
        guide = "请将移动云盘的完整 session JSON 粘贴到会话栏，保留外层花括号。也可以填写 Cookie。",
        defaultMethods = listOf("manual"),
        fallbackFields = listOf(
            PanFieldSpec("session", "会话 JSON", "粘贴完整 session 对象", json = true),
            PanFieldSpec("device", "设备 JSON", "可选，粘贴完整 device 对象", json = true),
            PanFieldSpec("cookie", "Cookie", "可选"),
            PanFieldSpec("user", "账号", "可选", secret = false),
        ),
        validateManual = { values ->
            if (!values["session"].isNullOrBlank() || !values["cookie"].isNullOrBlank()) null
            else "请粘贴会话 JSON 或填写 Cookie。"
        },
    ),
    PanProviderSpec(
        id = "xunlei",
        name = "迅雷云盘",
        shortMark = "迅",
        webUrl = "https://pan.xunlei.com/",
        brandStart = Color(0xFF2188FF),
        brandEnd = Color(0xFF0047CC),
        tags = listOf("账号密码", "配置 JSON"),
        guide = "可用账号密码登录，也可手动粘贴完整的 thunderCfg JSON。",
        defaultMethods = listOf("manual"),
        fallbackFields = listOf(
            PanFieldSpec("thunderCfg", "thunderCfg JSON", "粘贴完整配置对象", required = true, json = true),
        ),
    ),
    PanProviderSpec(
        id = "guangya",
        name = "光鸭网盘",
        shortMark = "光",
        webUrl = "https://www.guangyapan.com/",
        brandStart = Color(0xFFFFCA28),
        brandEnd = Color(0xFFFF8C00),
        tags = listOf("扫码 / 设备码", "Access Token"),
        guide = "扫码或使用设备码授权登录，也可手动填写 Access Token。",
        defaultMethods = listOf("device_code", "manual"),
        fallbackFields = listOf(
            PanFieldSpec("access_token", "Access Token", "输入 Access Token（必填）", secret = true, required = true),
            PanFieldSpec("refresh_token", "Refresh Token", "可选，输入 Refresh Token", secret = true, required = false),
            PanFieldSpec("token_type", "Token Type", "例如 Bearer", secret = false, required = false),
            PanFieldSpec("kaiser_folder", "转存目录", "可选", secret = false),
            PanFieldSpec("sub", "账号标识 (sub)", "可选，账号唯一标识", secret = false, required = false),
        ),
    ),
)

internal fun PanProviderSpec.supportsWebLogin(): Boolean =
    normalizePanId(id) in setOf("quark", "uc", "baidu", "115", "123")

internal fun findPanProvider(panId: String): PanProviderSpec? =
    PanProviders.firstOrNull { toSourcePanId(it.id) == toSourcePanId(panId) }

internal fun JsonObject.normalizedPanId(): String = normalizePanId(
    text("panId").ifBlank { text("sourcePanId") }.ifBlank { text("pan") }
        .ifBlank { text("provider") }.ifBlank { text("id") },
)

internal fun List<JsonObject>.forPan(panId: String): JsonObject? =
    firstOrNull { it.normalizedPanId() == normalizePanId(panId) }

internal fun resolvePanAccountSummary(
    panId: String,
    accounts: List<JsonObject>,
    capabilities: List<JsonObject>,
): PanAccountSummary {
    val account = accounts.forPan(panId)
    val cap = capabilities.forPan(panId)
    val stateText = account?.text("state").orEmpty()
    val bound = account != null && stateText.isNotBlank() && stateText != "missing"
    val label = account?.text("accountRef", account.text("accountLabel", account.text("label"))).orEmpty()
    val supportsCleanup = cap?.bool("supportsCleanup") == true
    return PanAccountSummary(
        panId = normalizePanId(panId),
        bound = bound,
        stateText = stateText,
        accountLabel = label,
        supportsCleanup = supportsCleanup,
    )
}

internal fun countBoundPans(accounts: List<JsonObject>): Int =
    PanProviders.count { resolvePanAccountSummary(it.id, accounts, emptyList()).bound }

internal fun defaultPanMethodLabel(id: String): String = when (id) {
    "provider_qr", "qr" -> "扫码登录"
    "device_code", "device" -> "设备码授权"
    "browser_oauth", "browser" -> "浏览器授权"
    "manual" -> "手动凭据"
    else -> id
}

private fun panMethodOrder(id: String): Int = when (id) {
    "provider_qr", "qr" -> 0
    "device_code", "device" -> 1
    "browser_oauth", "browser" -> 2
    "manual" -> 3
    else -> 4
}

internal fun parsePanAuthMethods(auth: JsonObject, spec: PanProviderSpec?): List<PanMethodOption> {
    val raw = auth.field("methods") as? JsonArray
    val parsed = raw?.mapNotNull { el ->
        when (el) {
            is JsonObject -> {
                if (!el.bool("available", true)) null
                else {
                    val id = el.text("id", el.text("methodId", el.text("kind", el.text("type"))))
                    if (id.isBlank()) null
                    else PanMethodOption(
                        id = id,
                        label = el.text("label", el.text("name", defaultPanMethodLabel(id))),
                        description = el.text("description"),
                    )
                }
            }
            is JsonPrimitive -> el.contentOrNull?.trim()?.takeIf(String::isNotBlank)?.let {
                PanMethodOption(it, defaultPanMethodLabel(it))
            }
            else -> null
        }
    }.orEmpty().distinctBy { it.id }.sortedBy { panMethodOrder(it.id) }
    if (parsed.isNotEmpty()) return parsed
    val fallback = spec?.defaultMethods.orEmpty().ifEmpty { listOf("manual") }
    return fallback.map { PanMethodOption(it, defaultPanMethodLabel(it), auth.text("manualHint")) }
}

internal fun resolveChallengeFields(
    challengeFields: List<JsonObject>,
    spec: PanProviderSpec?,
): List<PanFieldSpec> {
    val provider = spec?.id?.let(::normalizePanId)
    return challengeFields.mapNotNull { field ->
        val key = field.text("key").trim()
        if (key.isBlank()) return@mapNotNull null
        val json = field.text("type").equals("json", true) ||
            (provider == "139" && key in setOf("session", "device")) ||
            (provider == "xunlei" && key == "thunderCfg")
        PanFieldSpec(
            key = key,
            label = field.text("label").ifBlank { key },
            placeholder = field.text("placeholder").ifBlank { field.text("label", key) },
            secret = field.bool("secret", true),
            required = field.bool("required"),
            json = json,
            helpText = field.text("helpText"),
        )
    }.distinctBy { it.key }.ifEmpty { spec?.fallbackFields.orEmpty() }
}

internal fun buildPanAuthPayload(
    type: String,
    auth: JsonObject,
    input: Map<String, String>,
    callbackUrl: String,
): JsonObject = when (type) {
    "manual" -> {
        val fields = input.filterValues { it.isNotBlank() }
        obj("type" to "manual", "fields" to obj(*fields.toList().toTypedArray()))
    }
    "browser" -> obj(
        "type" to "browserCallback",
        "panId" to auth.normalizedPanId(),
        "url" to callbackUrl.trim(),
    )
    "qr", "device" -> obj("type" to "poll")
    else -> obj()
}
