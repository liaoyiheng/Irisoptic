package app.irisoptic.featurestate

import app.irisoptic.corebridge.*
import app.irisoptic.player.danmaku.DanmakuStyleConfig
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

internal class DanmakuPreferences(private val runtime: FeatureRuntime, private val flows: PlaybackFlows) {
    private val lock = Mutex()
    private val key = "playback_danmaku"
    private var revision = 0L

    fun save() {
        val version = ++revision
        val state = flows.state.value
        val style = state.danmakuStyle
        val value = obj("enabled" to state.danmaku, "fontSizeSp" to style.fontSizeSp,
            "opacity" to style.opacity, "areaRatio" to style.areaRatio, "speedFactor" to style.speedFactor)
        runtime.launch {
            lock.withLock {
                if (version == revision) runtime.request("settings.set", obj("key" to key, "value" to value.toString()))
            }
        }
    }

    suspend fun restore() = lock.withLock {
        val version = revision
        val value = runtime.request("settings.get", obj("key" to key))?.text("value") ?: return@withLock
        if (version != revision || value.isBlank()) return@withLock
        val data = try { Json.parseToJsonElement(value) as? JsonObject } catch (_: IllegalArgumentException) { null }
            ?: return@withLock
        fun number(name: String, fallback: Float) =
            data.text(name).toFloatOrNull()?.takeIf { it.isFinite() } ?: fallback
        val defaults = DanmakuStyleConfig()
        val style = DanmakuStyleConfig(
            number("fontSizeSp", defaults.fontSizeSp).coerceIn(1f, 100f),
            number("opacity", defaults.opacity).coerceIn(0f, 1f),
            number("areaRatio", defaults.areaRatio).coerceIn(0f, 1f),
            number("speedFactor", defaults.speedFactor).coerceIn(0.1f, 10f),
        )
        flows.update { it.copy(danmaku = data.bool("enabled", true), danmakuStyle = style) }
    }
}
