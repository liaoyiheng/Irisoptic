package app.irisoptic.player.mpv

import android.content.Context
import android.util.AttributeSet
import `is`.xyz.mpv.BaseMPVView
import `is`.xyz.mpv.MPV

class IrisMpvView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : BaseMPVView(context, attrs) {

    var preferHardwareDecode: Boolean = true

    override fun initOptions() {
        setVo("gpu")
        mpv.setOptionString("profile", "fast")
        mpv.setOptionString("gpu-context", "android")
        mpv.setOptionString("opengl-es", "yes")
        mpv.setOptionString("hwdec", hwdecValue(preferHardwareDecode))
        mpv.setOptionString("hwdec-codecs", "h264,hevc,mpeg4,mpeg2video,vp8,vp9,av1")
        mpv.setOptionString("ao", "audiotrack,opensles")
        mpv.setOptionString("keep-open", "yes")
        mpv.setOptionString("cache", "yes")
        mpv.setOptionString("cache-secs", "30")
        mpv.setOptionString("demuxer-max-bytes", "96MiB")
        mpv.setOptionString("demuxer-max-back-bytes", "24MiB")
        mpv.setOptionString("demuxer-readahead-secs", "30")
        mpv.setOptionString("network-timeout", "20")
        mpv.setOptionString("tls-verify", "no")
        mpv.setOptionString(
            "stream-lavf-o",
            "reconnect=1,reconnect_streamed=1,reconnect_delay_max=5",
        )
    }

    fun setHardwareDecodeEnabled(enabled: Boolean) {
        preferHardwareDecode = enabled
        val value = hwdecValue(enabled)
        if (mpv.isInitialized) {
            runCatching { mpv.setOptionString("hwdec", value) }
            runCatching { mpv.setPropertyString("hwdec", value) }
        }
    }

    override fun postInitOptions() {
        // Additional runtime properties are applied per media item by MpvPlayerEngine.
    }

    override fun observeProperties() {
        mpv.observeProperty("pause", MPV.mpvFormat.MPV_FORMAT_FLAG)
        mpv.observeProperty("paused-for-cache", MPV.mpvFormat.MPV_FORMAT_FLAG)
        mpv.observeProperty("eof-reached", MPV.mpvFormat.MPV_FORMAT_FLAG)
        mpv.observeProperty("time-pos", MPV.mpvFormat.MPV_FORMAT_DOUBLE)
        mpv.observeProperty("duration", MPV.mpvFormat.MPV_FORMAT_DOUBLE)
        mpv.observeProperty("speed", MPV.mpvFormat.MPV_FORMAT_DOUBLE)
        mpv.observeProperty("cache-buffering-state", MPV.mpvFormat.MPV_FORMAT_INT64)
        mpv.observeProperty("hwdec-current", MPV.mpvFormat.MPV_FORMAT_STRING)
        mpv.observeProperty("aid", MPV.mpvFormat.MPV_FORMAT_STRING)
        mpv.observeProperty("sid", MPV.mpvFormat.MPV_FORMAT_STRING)
        mpv.observeProperty("vid", MPV.mpvFormat.MPV_FORMAT_STRING)
    }

    companion object {
        private const val HWDEC_ENABLED_VALUE = "auto-safe"
        private const val HWDEC_DISABLED_VALUE = "no"

        internal fun hwdecValue(enabled: Boolean): String =
            if (enabled) HWDEC_ENABLED_VALUE else HWDEC_DISABLED_VALUE
    }
}
