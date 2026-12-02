package app.irisoptic.featurestate

import kotlinx.coroutines.launch

internal class IrisCatalogOps(
    private val host: IrisViewModelHost,
    private val onLoadTmdbHomeFeed: () -> Unit,
) {
    fun setHomeRecommendMode(mode: String) {
        val normalized = normalizeHomeRecommendMode(mode)
        val activeCore = host.core ?: return
        host.scope.launch(host.ioDispatcher) {
            runCatching {
                activeCore.setHomeRecommendMode(normalized)
            }.onSuccess {
                host.updateState {
                    it.copy(
                        homeRecommendMode = normalized,
                        statusMessage = if (normalized == IrisUiState.HOME_MODE_TMDB) {
                            "首页推荐已切换为 TMDB 榜单"
                        } else {
                            "已关闭首页推荐"
                        },
                    )
                }
                if (normalized == IrisUiState.HOME_MODE_TMDB && host.currentState.tmdbHomeFeed.isEmpty) {
                    onLoadTmdbHomeFeed()
                }
            }.onFailure { error ->
                host.updateState { it.copy(lastError = error.message ?: error.javaClass.simpleName) }
            }
        }
    }

    fun loadTmdbCatalogHome() {
        val activeCore = host.core ?: return
        host.siteHomeJob?.cancel()
        host.catalogJob?.cancel()
        host.siteHomeJob = host.scope.launch(host.ioDispatcher) {
            host.updateState { it.copy(isLoadingSiteHome = true, siteHomeError = null) }
            runCatching {
                activeCore.siteHome(TMDB_SITE_KEY)
            }.onSuccess { home ->
                val firstCat = home.categories.firstOrNull()?.id
                host.updateState { current ->
                    current.copy(
                        isLoadingSiteHome = false,
                        siteHome = home,
                        siteHomeError = null,
                        selectedCategoryId = firstCat,
                        selectedFilters = emptyMap(),
                        catalogItems = emptyList(),
                        catalogPage = 1u,
                        catalogPageCount = null,
                    )
                }
                if (firstCat != null) {
                    loadCatalog(
                        categoryId = firstCat,
                        filters = emptyMap(),
                        page = 1u,
                        append = false,
                    )
                }
            }.onFailure { error ->
                host.updateState {
                    it.copy(
                        isLoadingSiteHome = false,
                        siteHomeError = cleanTmdbErrorMessage(error),
                    )
                }
            }
        }
    }

    fun openTmdbCatalogPreset(categoryId: String, sortValue: String = "") {
        val cleanCategory = categoryId.trim()
        if (cleanCategory.isEmpty()) return
        val nextFilters = if (sortValue.isNotBlank()) {
            mapOf("sort" to sortValue.trim())
        } else {
            emptyMap()
        }
        host.updateState {
            it.copy(
                selectedTab = NavTab.Vod,
                selectedCategoryId = cleanCategory,
                selectedFilters = nextFilters,
                catalogItems = emptyList(),
                catalogPage = 1u,
                catalogPageCount = null,
                catalogError = null,
            )
        }
        if (host.currentState.siteHome == null) {
            ensureSiteHomeMetadataLoaded()
        }
        loadCatalog(categoryId = cleanCategory, filters = nextFilters, page = 1u, append = false)
    }

    fun refreshCatalogAfterConfigSave() {
        val state = host.currentState
        val catId = state.selectedCategoryId
        if (state.siteHome != null && catId != null) {
            loadCatalog(
                categoryId = catId,
                filters = state.selectedFilters,
                page = 1u,
                append = false,
            )
        } else {
            loadTmdbCatalogHome()
        }
    }

    fun selectCategory(categoryId: String) {
        host.updateState {
            it.copy(
                selectedCategoryId = categoryId,
                selectedFilters = emptyMap(),
                catalogItems = emptyList(),
                catalogPage = 1u,
                catalogPageCount = null,
                catalogError = null,
            )
        }
        loadCatalog(categoryId = categoryId, filters = emptyMap(), page = 1u, append = false)
    }

    fun updateFilter(groupKey: String, optionValue: String) {
        val state = host.currentState
        val categoryId = state.selectedCategoryId ?: return
        val nextFilters = state.selectedFilters.toMutableMap()
        if (optionValue.isBlank()) {
            nextFilters.remove(groupKey)
        } else {
            nextFilters[groupKey] = optionValue
        }
        host.updateState {
            it.copy(
                selectedFilters = nextFilters,
                catalogItems = emptyList(),
                catalogPage = 1u,
                catalogPageCount = null,
                catalogError = null,
            )
        }
        loadCatalog(categoryId = categoryId, filters = nextFilters, page = 1u, append = false)
    }

    fun clearFilters() {
        val categoryId = host.currentState.selectedCategoryId ?: return
        host.updateState {
            it.copy(
                selectedFilters = emptyMap(),
                catalogItems = emptyList(),
                catalogPage = 1u,
                catalogPageCount = null,
                catalogError = null,
            )
        }
        loadCatalog(categoryId = categoryId, filters = emptyMap(), page = 1u, append = false)
    }

    fun loadMoreCatalog() {
        val state = host.currentState
        if (state.isLoadingCatalog) return
        val categoryId = state.selectedCategoryId ?: return
        val maxPage = state.catalogPageCount
        if (maxPage != null && state.catalogPage >= maxPage) return
        loadCatalog(
            categoryId = categoryId,
            filters = state.selectedFilters,
            page = state.catalogPage + 1u,
            append = true,
        )
    }

    private fun ensureSiteHomeMetadataLoaded() {
        val activeCore = host.core ?: return
        host.siteHomeJob?.cancel()
        host.siteHomeJob = host.scope.launch(host.ioDispatcher) {
            runCatching {
                activeCore.siteHome(TMDB_SITE_KEY)
            }.onSuccess { home ->
                host.updateState { current ->
                    current.copy(
                        isLoadingSiteHome = false,
                        siteHome = home,
                        siteHomeError = null,
                    )
                }
            }
        }
    }

    private fun loadCatalog(
        categoryId: String,
        filters: Map<String, String>,
        page: UInt,
        append: Boolean,
    ) {
        val activeCore = host.core ?: return
        host.catalogJob?.cancel()
        host.catalogJob = host.scope.launch(host.ioDispatcher) {
            host.updateState { it.copy(isLoadingCatalog = true, catalogError = null) }
            runCatching {
                activeCore.siteList(
                    siteKey = TMDB_SITE_KEY,
                    categoryId = categoryId,
                    filtersJson = IrisViewModelHelpers.encodeFiltersJson(filters),
                    page = page,
                )
            }.onSuccess { result ->
                host.updateState { current ->
                    val merged = if (append) current.catalogItems + result.items else result.items
                    current.copy(
                        isLoadingCatalog = false,
                        catalogItems = merged,
                        catalogPage = result.page,
                        catalogPageCount = result.pageCount,
                        catalogError = null,
                        tmdbMissingKey = false,
                    )
                }
            }.onFailure { error ->
                val missing = isTmdbKeyMissingError(error)
                host.updateState {
                    it.copy(
                        isLoadingCatalog = false,
                        catalogError = cleanTmdbErrorMessage(error),
                        tmdbMissingKey = missing || it.tmdbMissingKey,
                    )
                }
            }
        }
    }
}
