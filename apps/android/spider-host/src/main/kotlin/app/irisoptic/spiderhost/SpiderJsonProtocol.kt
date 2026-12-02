package app.irisoptic.spiderhost

/**
 * Pure Kotlin parser for Rust `FfiJarSpiderRequest` payloads `(action, paramsJson, timeoutMs)`.
 *
 * Uses a self-contained RFC 8259 JSON parser so unit tests run cleanly on the JVM without
 * Android framework `org.json` stubs.
 */
object SpiderJsonProtocol {

    fun parseRequest(
        action: String,
        paramsJson: String,
        timeoutMs: Long = SpiderCallRequest.DEFAULT_TIMEOUT_MS,
    ): Result<SpiderCallRequest> = runCatching {
        val parsedAction = SpiderAction.fromWireName(action)
            ?: throw IllegalArgumentException("Unsupported spider action: '$action'")
        val params = if (paramsJson.isBlank()) {
            emptyMap()
        } else {
            JsonParser(paramsJson).parseRootObject()
        }

        when (parsedAction) {
            SpiderAction.HOME -> SpiderCallRequest(
                action = SpiderAction.HOME,
                filter = readBoolean(params, "filter", default = false),
                timeoutMs = timeoutMs,
            )

            SpiderAction.LIST -> SpiderCallRequest(
                action = SpiderAction.LIST,
                typeId = readString(params, "tid", default = ""),
                page = readString(params, "pg", default = "1").ifBlank { "1" },
                filter = readBoolean(params, "filter", default = false),
                extend = readStringMap(params, "extend"),
                timeoutMs = timeoutMs,
            )

            SpiderAction.SEARCH -> SpiderCallRequest(
                action = SpiderAction.SEARCH,
                keyword = readString(params, "key", default = ""),
                quick = readBoolean(params, "quick", default = false),
                page = readString(params, "pg", default = "1").ifBlank { "1" },
                timeoutMs = timeoutMs,
            )

            SpiderAction.DETAIL -> SpiderCallRequest(
                action = SpiderAction.DETAIL,
                ids = readStringList(params, "ids"),
                timeoutMs = timeoutMs,
            )

            SpiderAction.PLAY -> SpiderCallRequest(
                action = SpiderAction.PLAY,
                flag = readString(params, "flag", default = ""),
                playId = readString(params, "id", default = ""),
                vipFlags = readStringList(params, "vipFlags"),
                timeoutMs = timeoutMs,
            )
        }
    }

    private fun readBoolean(obj: Map<String, Any?>, key: String, default: Boolean): Boolean {
        val raw = obj[key] ?: return default
        return when (raw) {
            is Boolean -> raw
            is String -> when (raw.trim().lowercase()) {
                "true" -> true
                "false" -> false
                else -> throw IllegalArgumentException("Field '$key' must be a boolean, got '$raw'")
            }
            else -> throw IllegalArgumentException("Field '$key' must be a boolean")
        }
    }

    private fun readString(obj: Map<String, Any?>, key: String, default: String): String {
        val raw = obj[key] ?: return default
        return scalarToString(raw, key)
    }

    private fun readStringList(obj: Map<String, Any?>, key: String): List<String> {
        val raw = obj[key] ?: return emptyList()
        val list = raw as? List<*>
            ?: throw IllegalArgumentException("Field '$key' must be a JSON array")
        return list.mapIndexedNotNull { index, item ->
            item?.let { scalarToString(it, "$key[$index]") }
        }
    }

    private fun readStringMap(obj: Map<String, Any?>, key: String): Map<String, String> {
        val raw = obj[key] ?: return emptyMap()
        val map = raw as? Map<*, *>
            ?: throw IllegalArgumentException("Field '$key' must be a JSON object")
        val result = LinkedHashMap<String, String>(map.size)
        for ((entryKey, entryValue) in map) {
            val k = entryKey as? String ?: continue
            if (entryValue != null) {
                result[k] = scalarToString(entryValue, "$key.$k")
            }
        }
        return result
    }

    private fun scalarToString(value: Any, fieldName: String): String = when (value) {
        is String -> value
        is JsonNumber -> value.raw
        is Boolean -> value.toString()
        else -> throw IllegalArgumentException("Field '$fieldName' must be a scalar JSON value")
    }

    private data class JsonNumber(val raw: String)

    private class JsonParser(private val input: String) {
        private var pos: Int = 0

        fun parseRootObject(): Map<String, Any?> {
            skipWhitespace()
            if (peek() != '{') {
                throw IllegalArgumentException("Expected JSON object at index $pos")
            }
            val result = parseObject()
            skipWhitespace()
            if (pos < input.length) {
                throw IllegalArgumentException("Unexpected trailing character '${input[pos]}' at index $pos")
            }
            return result
        }

        private fun parseValue(): Any? {
            skipWhitespace()
            val ch = peek() ?: throw IllegalArgumentException("Unexpected end of JSON input")
            return when (ch) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't', 'f' -> parseBoolean()
                'n' -> parseNull()
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected character '$ch' at index $pos")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            expect('{')
            skipWhitespace()
            val map = LinkedHashMap<String, Any?>()
            if (peek() == '}') {
                pos++
                return map
            }
            while (true) {
                skipWhitespace()
                if (peek() != '"') {
                    throw IllegalArgumentException("Expected string key at index $pos")
                }
                val key = parseString()
                skipWhitespace()
                expect(':')
                map[key] = parseValue()
                skipWhitespace()
                when (val next = peek()) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at index $pos, got '$next'")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            expect('[')
            skipWhitespace()
            val list = ArrayList<Any?>()
            if (peek() == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWhitespace()
                when (val next = peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at index $pos, got '$next'")
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < input.length) {
                val ch = input[pos++]
                when {
                    ch == '"' -> return sb.toString()
                    ch == '\\' -> sb.append(parseEscape())
                    ch < ' ' -> throw IllegalArgumentException("Unescaped control char in JSON string at index ${pos - 1}")
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("Unterminated JSON string")
        }

        private fun parseEscape(): Char {
            if (pos >= input.length) {
                throw IllegalArgumentException("Unterminated escape sequence in JSON string")
            }
            return when (val esc = input[pos++]) {
                '"' -> '"'
                '\\' -> '\\'
                '/' -> '/'
                'b' -> '\b'
                'f' -> '\u000C'
                'n' -> '\n'
                'r' -> '\r'
                't' -> '\t'
                'u' -> parseUnicodeEscape()
                else -> throw IllegalArgumentException("Invalid JSON escape '\\$esc' at index ${pos - 1}")
            }
        }

        private fun parseUnicodeEscape(): Char {
            if (pos + 4 > input.length) {
                throw IllegalArgumentException("Incomplete unicode escape at index $pos")
            }
            val hex = input.substring(pos, pos + 4)
            pos += 4
            val codePoint = hex.toIntOrNull(16)
                ?: throw IllegalArgumentException("Invalid unicode escape '\\u$hex'")
            return codePoint.toChar()
        }

        private fun parseBoolean(): Boolean {
            return if (input.startsWith("true", pos)) {
                pos += 4
                true
            } else if (input.startsWith("false", pos)) {
                pos += 5
                false
            } else {
                throw IllegalArgumentException("Invalid boolean literal at index $pos")
            }
        }

        private fun parseNull(): Any? {
            if (!input.startsWith("null", pos)) {
                throw IllegalArgumentException("Invalid null literal at index $pos")
            }
            pos += 4
            return null
        }

        private fun parseNumber(): JsonNumber {
            val start = pos
            if (peek() == '-') pos++
            when (peek()) {
                '0' -> pos++
                in '1'..'9' -> while (peek()?.isDigit() == true) pos++
                else -> throw IllegalArgumentException("Invalid JSON number at index $start")
            }
            if (peek() == '.') {
                pos++
                if (peek()?.isDigit() != true) {
                    throw IllegalArgumentException("Invalid JSON fraction at index $start")
                }
                while (peek()?.isDigit() == true) pos++
            }
            if (peek() == 'e' || peek() == 'E') {
                pos++
                if (peek() == '+' || peek() == '-') pos++
                if (peek()?.isDigit() != true) {
                    throw IllegalArgumentException("Invalid JSON exponent at index $start")
                }
                while (peek()?.isDigit() == true) pos++
            }
            return JsonNumber(input.substring(start, pos))
        }

        private fun skipWhitespace() {
            while (pos < input.length && isJsonWhitespace(input[pos])) {
                pos++
            }
        }

        private fun isJsonWhitespace(ch: Char): Boolean =
            ch == ' ' || ch == '\t' || ch == '\n' || ch == '\r'

        private fun expect(expected: Char) {
            if (pos >= input.length || input[pos] != expected) {
                val actual = peek()?.toString() ?: "EOF"
                throw IllegalArgumentException("Expected '$expected' at index $pos, got '$actual'")
            }
            pos++
        }

        private fun peek(): Char? = if (pos < input.length) input[pos] else null
    }
}
