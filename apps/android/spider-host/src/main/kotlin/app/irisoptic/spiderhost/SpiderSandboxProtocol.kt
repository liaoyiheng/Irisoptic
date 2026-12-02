package app.irisoptic.spiderhost

import android.os.Bundle

data class SpiderSandboxRequest(
    val requestId: Long,
    val jarPath: String,
    val expectedSha256: String? = null,
    val className: String,
    val initExtend: String = "",
    val call: SpiderCallRequest,
    val siteKey: String = "",
)

internal object SpiderSandboxProtocol {
    const val MSG_EXECUTE = 1
    const val MSG_RESULT = 2
    const val MSG_DESTROY_ALL = 3

    const val KEY_REQUEST_ID = "request_id"
    const val KEY_JAR_PATH = "jar_path"
    const val KEY_EXPECTED_SHA256 = "expected_sha256"
    const val KEY_CLASS_NAME = "class_name"
    const val KEY_INIT_EXTEND = "init_extend"
    const val KEY_SITE_KEY = "site_key"
    const val KEY_ACTION = "action"
    const val KEY_FILTER = "filter"
    const val KEY_TYPE_ID = "type_id"
    const val KEY_PAGE = "page"
    const val KEY_EXTEND_KEYS = "extend_keys"
    const val KEY_EXTEND_VALUES = "extend_values"
    const val KEY_KEYWORD = "keyword"
    const val KEY_QUICK = "quick"
    const val KEY_IDS = "ids"
    const val KEY_FLAG = "flag"
    const val KEY_PLAY_ID = "play_id"
    const val KEY_VIP_FLAGS = "vip_flags"
    const val KEY_TIMEOUT_MS = "timeout_ms"

    const val KEY_OK = "ok"
    const val KEY_PAYLOAD_JSON = "payload_json"
    const val KEY_ERROR = "error"

    fun toBundle(request: SpiderSandboxRequest): Bundle {
        val extendEntries = request.call.extend.entries.toList()
        return Bundle().apply {
            putLong(KEY_REQUEST_ID, request.requestId)
            putString(KEY_JAR_PATH, request.jarPath)
            putString(KEY_EXPECTED_SHA256, request.expectedSha256)
            putString(KEY_CLASS_NAME, request.className)
            putString(KEY_INIT_EXTEND, request.initExtend)
            putString(KEY_SITE_KEY, request.siteKey)
            putString(KEY_ACTION, request.call.action.wireName)
            putBoolean(KEY_FILTER, request.call.filter)
            putString(KEY_TYPE_ID, request.call.typeId)
            putString(KEY_PAGE, request.call.page)
            putStringArrayList(KEY_EXTEND_KEYS, ArrayList(extendEntries.map { it.key }))
            putStringArrayList(KEY_EXTEND_VALUES, ArrayList(extendEntries.map { it.value }))
            putString(KEY_KEYWORD, request.call.keyword)
            putBoolean(KEY_QUICK, request.call.quick)
            putStringArrayList(KEY_IDS, ArrayList(request.call.ids))
            putString(KEY_FLAG, request.call.flag)
            putString(KEY_PLAY_ID, request.call.playId)
            putStringArrayList(KEY_VIP_FLAGS, ArrayList(request.call.vipFlags))
            putLong(KEY_TIMEOUT_MS, request.call.timeoutMs)
        }
    }

    fun fromRequestBundle(bundle: Bundle): SpiderSandboxRequest {
        val actionName = bundle.getString(KEY_ACTION)
        val action = SpiderAction.fromWireName(actionName)
            ?: throw IllegalArgumentException("Unsupported spider action: '$actionName'")

        val extendKeys = bundle.getStringArrayList(KEY_EXTEND_KEYS).orEmpty()
        val extendValues = bundle.getStringArrayList(KEY_EXTEND_VALUES).orEmpty()
        val extendMap = LinkedHashMap<String, String>(extendKeys.size)
        for (i in 0 until minOf(extendKeys.size, extendValues.size)) {
            extendMap[extendKeys[i]] = extendValues[i]
        }

        return SpiderSandboxRequest(
            requestId = bundle.getLong(KEY_REQUEST_ID, -1L),
            jarPath = bundle.getString(KEY_JAR_PATH).orEmpty(),
            expectedSha256 = bundle.getString(KEY_EXPECTED_SHA256),
            className = bundle.getString(KEY_CLASS_NAME).orEmpty(),
            initExtend = bundle.getString(KEY_INIT_EXTEND).orEmpty(),
            siteKey = bundle.getString(KEY_SITE_KEY).orEmpty(),
            call = SpiderCallRequest(
                action = action,
                filter = bundle.getBoolean(KEY_FILTER, false),
                typeId = bundle.getString(KEY_TYPE_ID).orEmpty(),
                page = bundle.getString(KEY_PAGE).orEmpty(),
                extend = extendMap,
                keyword = bundle.getString(KEY_KEYWORD).orEmpty(),
                quick = bundle.getBoolean(KEY_QUICK, false),
                ids = bundle.getStringArrayList(KEY_IDS).orEmpty(),
                flag = bundle.getString(KEY_FLAG).orEmpty(),
                playId = bundle.getString(KEY_PLAY_ID).orEmpty(),
                vipFlags = bundle.getStringArrayList(KEY_VIP_FLAGS).orEmpty(),
                timeoutMs = bundle.getLong(KEY_TIMEOUT_MS, SpiderCallRequest.DEFAULT_TIMEOUT_MS),
            ),
        )
    }

    fun toResultBundle(requestId: Long, result: SpiderCallResult): Bundle = Bundle().apply {
        putLong(KEY_REQUEST_ID, requestId)
        putBoolean(KEY_OK, result.ok)
        putString(KEY_PAYLOAD_JSON, result.payloadJson)
        putString(KEY_ERROR, result.error)
    }

    fun fromResultBundle(bundle: Bundle): Pair<Long, SpiderCallResult> {
        val requestId = bundle.getLong(KEY_REQUEST_ID, -1L)
        val result = SpiderCallResult(
            ok = bundle.getBoolean(KEY_OK, false),
            payloadJson = bundle.getString(KEY_PAYLOAD_JSON),
            error = bundle.getString(KEY_ERROR),
        )
        return requestId to result
    }
}
