package app.irisoptic.player.exo

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.DefaultDashChunkSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleExtractor
import app.irisoptic.player.engine.SubtitleSpec
import app.irisoptic.player.engine.DeliveryMode
import app.irisoptic.player.engine.MediaFormatHint
import app.irisoptic.player.engine.PlaybackMediaSpec
import okhttp3.OkHttpClient

@OptIn(UnstableApi::class)
internal class ExoMediaSources(
    private val context: Context,
    client: OkHttpClient,
    private val tracker: ExoMediaTransferTracker,
) {
    private val client = if (client.cache == null) client else client.newBuilder().cache(null).build()
    private var loopback: LoopbackHttpDataSource.Factory? = null

    fun create(spec: PlaybackMediaSpec, mediaId: String, forceHls: Boolean = false): MediaSource {
        val uri = Uri.parse(spec.uri)
        val item = MediaItem.Builder().setUri(uri).setMediaId(mediaId).build()
        val main = when (spec.delivery) {
            DeliveryMode.LOOPBACK_PROXY -> LoopbackHttpDataSource.Factory(spec.headers).also { loopback = it }
            else -> regularFactory(spec.headers)
        }
        // A loopback or LAN relay read cannot report the upstream network rate.
        val media = if (spec.delivery == DeliveryMode.DIRECT) track(main) else main
        val type = when {
            forceHls || spec.formatHint == MediaFormatHint.HLS -> C.CONTENT_TYPE_HLS
            spec.formatHint == MediaFormatHint.DASH -> C.CONTENT_TYPE_DASH
            spec.formatHint == MediaFormatHint.AUTO -> {
                val address = spec.uri.lowercase()
                when {
                    ".m3u8" in address || "format=m3u8" in address || "type=m3u8" in address -> C.CONTENT_TYPE_HLS
                    ".mpd" in address -> C.CONTENT_TYPE_DASH
                    else -> Util.inferContentType(uri)
                }
            }
            else -> C.CONTENT_TYPE_OTHER
        }
        val primary = when (type) {
            C.CONTENT_TYPE_HLS -> HlsMediaSource.Factory { type ->
                (if (type == C.DATA_TYPE_MEDIA) media else main).createDataSource()
            }.createMediaSource(item)
            C.CONTENT_TYPE_DASH -> DashMediaSource.Factory(DefaultDashChunkSource.Factory(media), main).createMediaSource(item)
            else -> ProgressiveMediaSource.Factory(media).createMediaSource(item)
        }
        val subtitles = spec.subtitles.mapNotNull(::subtitleSource)
        return if (subtitles.isEmpty()) primary else MergingMediaSource(primary, *subtitles.toTypedArray())
    }

    private fun subtitleSource(subtitle: SubtitleSpec): MediaSource? {
        val uri = Uri.parse(subtitle.uri)
        val format = Format.Builder().setId(subtitle.id).setLabel(subtitle.label).setLanguage(subtitle.language)
            .setSampleMimeType(subtitle.mimeType ?: subtitleMime(uri)).build()
        val parser = DefaultSubtitleParserFactory()
        if (!parser.supportsFormat(format)) return null
        val extractors = ExtractorsFactory { arrayOf(SubtitleExtractor(parser.create(format), format)) }
        return ProgressiveMediaSource.Factory(regularFactory(), extractors).createMediaSource(MediaItem.fromUri(uri))
    }

    fun pendingReadCancellation() = loopback?.pendingReadCancellation()

    fun close() {
        loopback?.retire()
        loopback = null
    }

    private fun regularFactory(headers: Map<String, String> = emptyMap()): DataSource.Factory =
        DefaultDataSource.Factory(context, OkHttpDataSource.Factory(client).setDefaultRequestProperties(headers))

    private fun track(factory: DataSource.Factory): DataSource.Factory = DataSource.Factory {
        factory.createDataSource().apply {
            addTransferListener(object : TransferListener {
                private var sampleEpoch: Long? = null

                override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
                    sampleEpoch = if (isNetwork && dataSpec.httpMethod == DataSpec.HTTP_METHOD_GET) tracker.currentEpoch() else null
                }

                override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
                    if (isNetwork) sampleEpoch?.let(tracker::startSampling)
                }

                override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
                    if (isNetwork) sampleEpoch?.let { tracker.addBytes(it, bytesTransferred) }
                }

                override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
                    sampleEpoch = null
                }
            })
        }
    }

    private fun subtitleMime(uri: Uri): String = when (uri.path.orEmpty().substringAfterLast('.').lowercase()) {
        "vtt" -> MimeTypes.TEXT_VTT
        "ass", "ssa" -> MimeTypes.TEXT_SSA
        "ttml", "xml", "dfxp" -> MimeTypes.APPLICATION_TTML
        else -> MimeTypes.APPLICATION_SUBRIP
    }
}
