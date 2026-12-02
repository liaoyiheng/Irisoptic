package app.irisoptic.featurestate

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import uniffi.iris_ffi.FfiDlnaDevice

internal class IrisLiveCastOps(
    private val host: IrisViewModelHost,
) {
    fun discoverCastDevices() {
        val state = host.currentState
        if (state.castDiscovering || state.castSending) return
        val activeCore = host.core
        if (activeCore == null) {
            host.updateState { it.copy(castError = "Rust 核心未初始化") }
            return
        }
        host.updateState {
            it.copy(castDiscovering = true, castDevices = emptyList(), castError = null, castResult = null)
        }
        host.scope.launch(host.ioDispatcher) {
            try {
                val devices = activeCore.discoverDlnaRenderers(3_000uL)
                host.updateState { it.copy(castDiscovering = false, castDevices = devices) }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                host.updateState {
                    it.copy(castDiscovering = false, castError = exception.message ?: "搜索设备失败")
                }
            }
        }
    }

    fun castCurrent(device: FfiDlnaDevice, playbackUrl: String? = null) {
        val state = host.currentState
        if (state.castSending || state.castDiscovering) return
        val url = playbackUrl ?: state.activePlayback?.url ?: return
        val activeCore = host.core ?: return
        if (!isDlnaCastUrl(url)) {
            host.updateState { it.copy(castResult = CastResult.Failure("本地文件暂不支持投屏")) }
            return
        }
        host.updateState { it.copy(castSending = true, castResult = null) }
        host.scope.launch(host.ioDispatcher) {
            val result = try {
                activeCore.castToDlnaRenderer(device.location, url, metadata = null)
                CastResult.Success(device.friendlyName)
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                CastResult.Failure(exception.message ?: "投屏失败")
            }
            host.updateState { current ->
                current.copy(
                    castSending = false,
                    castResult = result.takeIf { state.activePlayback?.requestId == current.activePlayback?.requestId },
                )
            }
        }
    }

    fun loadLiveChannels(sourceUrl: String? = null) {
        val activeCore = host.core ?: return
        host.liveJob?.cancel()
        host.liveJob = host.scope.launch(host.ioDispatcher) {
            host.updateState { it.copy(liveLoading = true, liveError = null) }
            try {
                var sources = host.currentState.liveSources
                if (sourceUrl.isNullOrBlank() && sources.isEmpty()) {
                    val cfg = host.currentState.activeConfig
                    val cfgUrl = cfg?.sourceUrl?.trim().orEmpty()
                    if (cfgUrl.startsWith("http://", ignoreCase = true) ||
                        cfgUrl.startsWith("https://", ignoreCase = true)
                    ) {
                        val discovered = runCatching {
                            activeCore.previewConfigUrl(cfgUrl).lives.map {
                                IrisLiveSourceEntry(it.name, it.url, it.epg)
                            }
                        }.getOrDefault(emptyList())
                        if (discovered.isNotEmpty()) {
                            sources = discovered
                            runCatching {
                                activeCore.setSetting(
                                    "$SETTING_CONFIG_LIVES_PREFIX${cfg?.id}",
                                    encodeLiveSourcesJson(discovered),
                                )
                            }
                        }
                    }
                }

                val targetUrl = sourceUrl?.trim()?.takeIf { it.isNotEmpty() }
                    ?: sources.firstOrNull()?.url?.trim()?.takeIf { it.isNotEmpty() }
                if (targetUrl == null) {
                    host.updateState {
                        it.copy(
                            liveSources = sources,
                            liveLoading = false,
                            liveError = if (it.customLiveChannels.isEmpty()) {
                                "当前配置未包含直播源，可手动添加自定义频道"
                            } else {
                                null
                            },
                        )
                    }
                    return@launch
                }

                val matchedSource = sources.firstOrNull { it.url == targetUrl }
                    ?: sources.firstOrNull { !it.epg.isNullOrBlank() }
                val rawPlaylist = if (targetUrl.startsWith("http://", ignoreCase = true) ||
                    targetUrl.startsWith("https://", ignoreCase = true)
                ) {
                    host.httpGetText(targetUrl, IrisViewModelHelpers.LIVE_HTTP_TIMEOUT_MS)
                } else {
                    targetUrl
                }
                val groups = activeCore.parseLivePlaylist(rawPlaylist)
                val epgUrl = matchedSource?.epg?.trim().orEmpty()
                val epgGuide = if (epgUrl.startsWith("http://", ignoreCase = true) ||
                    epgUrl.startsWith("https://", ignoreCase = true)
                ) {
                    runCatching {
                        val rawXml = host.httpGetText(epgUrl, IrisViewModelHelpers.LIVE_HTTP_TIMEOUT_MS)
                        activeCore.parseXmltvGuide(rawXml)
                    }.getOrNull()
                } else {
                    null
                }

                host.updateState {
                    it.copy(
                        liveSources = sources,
                        liveGroups = groups,
                        selectedLiveGroupIndex = 0,
                        liveEpgGuide = epgGuide ?: it.liveEpgGuide,
                        liveLoading = false,
                        liveError = if (groups.isEmpty()) "直播源未解析出可用频道" else null,
                    )
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                host.updateState {
                    it.copy(
                        liveLoading = false,
                        liveError = exception.message ?: "加载直播频道失败",
                    )
                }
            }
        }
    }

    fun selectLiveGroup(index: Int) {
        val groups = host.currentState.liveGroups
        val clamped = if (groups.isEmpty()) 0 else index.coerceIn(0, groups.lastIndex)
        host.updateState { it.copy(selectedLiveGroupIndex = clamped) }
    }

    fun addCustomLiveChannel(name: String, url: String) {
        val trimmedName = name.trim()
        val trimmedUrl = url.trim()
        if (trimmedName.isEmpty() || trimmedUrl.isEmpty()) {
            host.updateState { it.copy(liveError = "请输入频道名称和播放地址") }
            return
        }
        val entry = IrisCustomLiveChannel(name = trimmedName, url = trimmedUrl)
        val updated = host.currentState.customLiveChannels.filterNot { it.url == trimmedUrl } + entry
        host.updateState {
            it.copy(
                customLiveChannels = updated,
                liveError = null,
                statusMessage = "已添加自定义频道：$trimmedName",
            )
        }
        val activeCore = host.core ?: return
        host.scope.launch(host.ioDispatcher) {
            runCatching {
                activeCore.setSetting(SETTING_CUSTOM_LIVES, encodeCustomLiveChannelsJson(updated))
            }
        }
    }

    fun removeCustomLiveChannel(url: String) {
        val trimmedUrl = url.trim()
        val updated = host.currentState.customLiveChannels.filterNot { it.url == trimmedUrl }
        host.updateState {
            it.copy(
                customLiveChannels = updated,
                statusMessage = "已移除自定义频道",
            )
        }
        val activeCore = host.core ?: return
        host.scope.launch(host.ioDispatcher) {
            runCatching {
                activeCore.setSetting(SETTING_CUSTOM_LIVES, encodeCustomLiveChannelsJson(updated))
            }
        }
    }

    fun playLiveChannel(
        name: String,
        url: String,
        group: String = "",
        headers: Map<String, String> = emptyMap(),
    ) {
        val trimmedUrl = url.trim()
        if (trimmedUrl.isEmpty()) return
        host.clearActivePlaybackSession()
        val requestId = host.nextPlaybackRequestId()
        val displayTitle = name.trim().ifEmpty { trimmedUrl }
        host.updateState {
            it.copy(
                activePlayback = PlaybackLaunchSpec(
                    title = displayTitle,
                    url = trimmedUrl,
                    headers = headers,
                    startPositionMs = 0L,
                    requestId = requestId,
                    isLive = true,
                    skipIntroMs = 0L,
                    skipOutroMs = 0L,
                    effectiveStartMs = 0L,
                ),
                castResult = null,
                activePlayerLines = emptyList(),
                activePlayerLineIndex = 0,
                activePlayerEpisodeName = group.trim(),
                activePlayerLineProbeMap = emptyMap(),
                playerSwitchNotice = null,
                activeDanmakuItems = emptyList(),
                isLoadingDanmaku = false,
                isResolvingEpisode = false,
            )
        }
    }
}
