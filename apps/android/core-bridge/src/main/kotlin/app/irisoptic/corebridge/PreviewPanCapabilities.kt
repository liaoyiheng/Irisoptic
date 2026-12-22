package app.irisoptic.corebridge

import kotlinx.serialization.json.JsonObject

internal fun previewPan(id: String): JsonObject {
    val source = when (id) {
        "115", "123", "139", "189" -> "p$id"
        "xunlei" -> "thunder"
        else -> id
    }
    return obj("panId" to id, "sourcePanId" to source)
}

private val previewPans = mapOf(
    "quark" to "夸克", "uc" to "UC", "aliyun" to "阿里云盘", "baidu" to "百度网盘", "115" to "115",
    "xunlei" to "迅雷", "189" to "天翼云盘", "123" to "123 云盘", "139" to "中国移动云盘", "guangya" to "光鸭云盘",
)

internal fun previewPanCapabilities(): List<JsonObject> = previewPans.map { (id, name) ->
    val login = when (id) {
        "123" -> "password"
        "139", "xunlei" -> "sms"
        else -> "qr"
    }
    val keys = when (id) {
        "baidu" -> listOf("cookie", "ukWhitelist")
        "139" -> listOf("device", "session", "cookie", "user")
        "189" -> listOf("access_token", "session_key", "session_secret", "family_session_key",
            "family_session_secret", "refresh_token", "cookie")
        "guangya" -> listOf("access_token", "refresh_token", "token_type", "sub", "kaiser_folder")
        "xunlei" -> listOf("thunderCfg")
        "aliyun" -> listOf("refresh_token")
        else -> listOf("cookie")
    }
    val fields = keys.map { key ->
        val optional = key == "ukWhitelist" || (id == "189" && key in setOf("refresh_token", "cookie"))
        obj("key" to key, "label" to key, "type" to "text", "required" to !optional)
    }
    previewPan(id).with("name" to name, "nativeLoginMethods" to listOf(login, "manual"),
        "fields" to fields, "supportsCleanup" to true, "supportsSubs" to false,
        "methods" to listOf(obj("id" to "manual", "name" to "手动授权")))
}
