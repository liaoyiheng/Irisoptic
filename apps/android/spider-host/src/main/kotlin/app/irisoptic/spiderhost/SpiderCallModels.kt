package app.irisoptic.spiderhost

enum class SpiderAction(val wireName: String) {
    HOME("home"),
    LIST("list"),
    SEARCH("search"),
    DETAIL("detail"),
    PLAY("play");

    companion object {
        fun fromWireName(value: String?): SpiderAction? {
            if (value.isNullOrBlank()) return null
            return entries.firstOrNull { it.wireName.equals(value.trim(), ignoreCase = true) }
        }
    }
}

data class SpiderCallRequest(
    val action: SpiderAction,
    val filter: Boolean = false,
    val typeId: String = "",
    val page: String = "1",
    val extend: Map<String, String> = emptyMap(),
    val keyword: String = "",
    val quick: Boolean = false,
    val ids: List<String> = emptyList(),
    val flag: String = "",
    val playId: String = "",
    val vipFlags: List<String> = emptyList(),
    val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
) {
    companion object {
        const val DEFAULT_TIMEOUT_MS: Long = 15_000L
    }
}

data class SpiderCallResult(
    val ok: Boolean,
    val payloadJson: String? = null,
    val error: String? = null,
) {
    companion object {
        fun success(payloadJson: String): SpiderCallResult =
            SpiderCallResult(ok = true, payloadJson = payloadJson, error = null)

        fun failure(error: String): SpiderCallResult =
            SpiderCallResult(ok = false, payloadJson = null, error = error)
    }
}
