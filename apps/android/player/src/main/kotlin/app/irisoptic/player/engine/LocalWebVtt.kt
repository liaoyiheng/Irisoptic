package app.irisoptic.player.engine

import android.content.ContentResolver
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.Subtitle
import androidx.media3.extractor.text.webvtt.WebvttParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException

private const val MAX_SUBTITLE_BYTES = 4 * 1024 * 1024

@OptIn(UnstableApi::class)
internal suspend fun readWebVtt(resolver: ContentResolver, spec: SubtitleSpec): Subtitle? = withTimeoutOrNull(10_000) {
    runInterruptible(Dispatchers.IO) {
        try {
            val input = resolver.openInputStream(Uri.parse(spec.uri)) ?: return@runInterruptible null
            val bytes = input.use { stream ->
                val output = ByteArrayOutputStream()
                val chunk = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val count = stream.read(chunk)
                    if (count < 0) break
                    if (output.size() + count > MAX_SUBTITLE_BYTES) return@runInterruptible null
                    output.write(chunk, 0, count)
                }
                output.toByteArray()
            }
            WebvttParser().parseToLegacySubtitle(bytes, 0, bytes.size).takeIf { it.eventTimeCount > 0 }
        } catch (error: IOException) {
            null
        } catch (error: RuntimeException) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            // Content providers can reject stale permissions; invalid WebVTT also fails parsing.
            null
        }
    }
}
