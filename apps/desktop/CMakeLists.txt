cmake_minimum_required(VERSION 3.21)
project(irisoptic_desktop VERSION 0.1.0 LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_AUTOMOC ON)

find_package(Qt6 6.8 REQUIRED COMPONENTS Core Gui Network Qml Quick QuickControls2 OpenGL Svg)

qt_standard_project_setup(REQUIRES 6.8)

set(LIBMPV_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/third_party/libmpv")
set(LIBMPV_INCLUDE_DIR "${LIBMPV_ROOT}/include")
set(LIBMPV_DLL "${LIBMPV_ROOT}/libmpv-2.dll")

if(NOT DEFINED MPV_IMPORT_LIB OR "${MPV_IMPORT_LIB}" STREQUAL "")
    set(MPV_IMPORT_LIB "${CMAKE_CURRENT_BINARY_DIR}/mpv.lib")
endif()

if(NOT EXISTS "${MPV_IMPORT_LIB}")
    message(FATAL_ERROR "MPV import library not found: ${MPV_IMPORT_LIB}. Run build-desktop.ps1 to generate it from libmpv-2.dll.")
endif()

if(NOT DEFINED IRIS_BRIDGE_IMPORT_LIB OR "${IRIS_BRIDGE_IMPORT_LIB}" STREQUAL "")
    set(IRIS_BRIDGE_IMPORT_LIB "${CMAKE_CURRENT_SOURCE_DIR}/../../target/release/iris_desktop_bridge.dll.lib")
endif()

if(NOT DEFINED IRIS_BRIDGE_DLL OR "${IRIS_BRIDGE_DLL}" STREQUAL "")
    set(IRIS_BRIDGE_DLL "${CMAKE_CURRENT_SOURCE_DIR}/../../target/release/iris_desktop_bridge.dll")
endif()

if(NOT EXISTS "${IRIS_BRIDGE_IMPORT_LIB}")
    message(FATAL_ERROR "Rust bridge import library not found: ${IRIS_BRIDGE_IMPORT_LIB}. Run build-desktop.ps1 to build iris-desktop-bridge.")
endif()

if(NOT EXISTS "${IRIS_BRIDGE_DLL}")
    message(FATAL_ERROR "Rust bridge DLL not found: ${IRIS_BRIDGE_DLL}. Run build-desktop.ps1 to build iris-desktop-bridge.")
endif()

qt_add_executable(irisoptic_desktop
    cpp/main.cpp
    cpp/CdpWebSocketCodec.h
    cpp/CoreBridge.h
    cpp/CoreBridgeInternal.h
    cpp/CoreBridge.cpp
    cpp/CoreBridgeCast.cpp
    cpp/CoreBridgeExtras.cpp
    cpp/CoreBridgeSourcePackPan.cpp
    cpp/CoreBridgeUpdate.cpp
    cpp/CoreBridgeUserAndSystem.cpp
    cpp/CoreBridgeVod.cpp
    cpp/DesktopWindowController.h
    cpp/DesktopWindowController.cpp
    cpp/HeadlessSniffer.h
    cpp/HeadlessSniffer.cpp
    cpp/HistoryThumbStore.h
    cpp/HistoryThumbStore.cpp
    cpp/MpvHeaderUtils.h
    cpp/MpvHeaderUtils.cpp
    cpp/MpvRenderer.h
    cpp/MpvRenderer.cpp
    cpp/MpvStreamFilter.h
    cpp/MpvStreamFilter.cpp
    cpp/MpvTrackHelper.h
    cpp/MpvTrackHelper.cpp
    cpp/MpvVideoControls.cpp
    cpp/MpvVideoItem.h
    cpp/MpvVideoItem.cpp
    cpp/NativeHdrPlayer.h
    cpp/NativeHdrPlayer.cpp
    cpp/PosterDiskCache.h
    cpp/PosterDiskCache.cpp
    cpp/PosterImageProvider.h
    cpp/PosterImageProvider.cpp
    cpp/PosterImageWorkers.h
    cpp/PosterImageWorkers.cpp
    cpp/WebSniffer.h
    cpp/WebSniffer.cpp
    resources/irisoptic.rc
)

qt_add_resources(irisoptic_desktop "app_icons"
    PREFIX "/icons"
    BASE "resources/icons"
    FILES
        resources/icons/app_icon_dark.ico
        resources/icons/app_icon_light.ico
        resources/icons/brand_icon_dark_256.png
        resources/icons/brand_icon_light_256.png
        resources/icons/brand_mark_mono.svg
        resources/icons/brand_mark_transparent_dark.png
        resources/icons/brand_mark_transparent_light.png
        resources/icons/optic_bg_dark.webp
        resources/icons/optic_bg_light.webp
        resources/icons/splash_wide.jpg
        resources/icons/tray_color.ico
)

qt_add_resources(irisoptic_desktop "app_fonts"
    PREFIX "/fonts"
    BASE "resources/fonts"
    FILES
        resources/fonts/PlusJakartaSans-Regular.ttf
        resources/fonts/PlusJakartaSans-Medium.ttf
        resources/fonts/PlusJakartaSans-SemiBold.ttf
        resources/fonts/PlusJakartaSans-Bold.ttf
        resources/fonts/PlusJakartaSans-ExtraBold.ttf
)

set_source_files_properties(qml/theme/Theme.qml
    PROPERTIES
        QT_QML_SINGLETON_TYPE TRUE
)

set_source_files_properties(qml/components/motion/ReducedMotion.qml
    PROPERTIES
        QT_QML_SINGLETON_TYPE TRUE
        QT_QML_SOURCE_TYPENAME Motion
)

qt_add_qml_module(irisoptic_desktop
    URI Irisoptic.Desktop
    VERSION 1.0
    QML_FILES
        qml/Main.qml
        qml/shell/FramelessResizeHandles.qml
        qml/shell/MandatoryUpdatePopup.qml
        qml/shell/MainPageStack.qml
        qml/shell/MainOverlays.qml
        qml/theme/Theme.qml
        qml/components/IrisIcon.qml
        qml/components/SplashScreen.qml
        qml/components/ContextMenuPopup.qml
        qml/components/PanNoticeBanner.qml
        qml/components/PanQrLoginDialog.qml
        qml/components/SourcePackAndPanSection.qml
        qml/components/AppUpdateSection.qml
        qml/components/detail/DetailEpisodeMatrix.qml
        qml/components/detail/TitleDetailPage.qml
        qml/components/detail/TmdbDetailPage.qml
        qml/components/detail/TmdbSeasonSection.qml
        qml/components/detail/TmdbCastAndMediaSection.qml
        qml/components/search/SearchSpinner.qml
        qml/components/search/SearchHeaderBar.qml
        qml/components/search/SearchSiteQueuePane.qml
        qml/components/SourceModal.qml
        qml/components/source/SourceSitesTab.qml
        qml/components/source/SourceImportTab.qml
        qml/components/source/SourceParsersTab.qml
        qml/components/CommandPaletteModal.qml
        qml/components/overlays/ModalScrim.qml
        qml/components/HdrOverlayBar.qml
        qml/components/HomeHeroBanner.qml
        qml/components/home/DesktopHeader.qml
        qml/components/home/HomeStage.qml
        qml/components/home/HomeSectionHeader.qml
        qml/components/home/HomePosterShelf.qml
        qml/components/home/HomeContinueTrack.qml
        qml/components/home/HomeHeroSection.qml
        qml/components/live/LiveChannelUtils.js
        qml/components/live/LiveAddDrawer.qml
        qml/components/live/LiveChannelGrid.qml
        qml/components/settings/CompactSettingRow.qml
        qml/components/settings/TmdbSettingsSection.qml
        qml/components/settings/BackupRestoreSection.qml
        qml/components/PlayerControlBar.qml
        qml/components/PlayerCenterOverlay.qml
        qml/components/PlayerDanmakuOverlay.qml
        qml/components/PlayerLineDrawer.qml
        qml/components/CastPanel.qml
        qml/components/PlayerMenuPopup.qml
        qml/components/player/PlayerHudButton.qml
        qml/components/player/PlayerTimeline.qml
        qml/components/player/PlayerStageEffects.qml
        qml/components/player/PlayerStageInput.qml
        qml/components/player/PlayerEdgePillar.qml
        qml/components/player/PlayerHeader.qml
        qml/components/player/PlayerUtils.js
        qml/components/player/PlayerCastPanel.qml
        qml/components/player/PlayerOverlayWidgets.qml
        qml/components/player/PlayerResolveController.qml
        qml/components/player/PlayerSessionLogic.qml
        qml/components/player/PlayerDockTextButton.qml
        qml/components/player/PlayerDockPopovers.qml
        qml/components/player/PlayerCompactDock.qml
        qml/components/motion/GlassSurface.qml
        qml/components/motion/CrossfadeBackdrop.qml
        qml/components/motion/PressScale.qml
        qml/components/motion/SlidingPill.qml
        qml/components/motion/SheetTransition.qml
        qml/components/motion/PopoverTransition.qml
        qml/components/motion/PipelinePulse.qml
        qml/components/motion/CinemaRange.qml
        qml/components/motion/ReducedMotion.qml
        qml/components/shared/HairlineRow.qml
        qml/components/shared/HairlineSectionHeader.qml
        qml/components/shared/AppleSwitch.qml
        qml/components/shared/CinemaPillButton.qml
        qml/components/shared/LibraryFilterBar.qml
        qml/components/shared/MediaPosterCard.qml
        qml/components/shared/ContinueWideCard.qml
        qml/components/shared/OpticalBrandBackdrop.qml
        qml/components/shared/PrismBar.qml
        qml/components/shared/QrCodeView.qml
        qml/components/shared/SiteCapabilityUtils.js
        qml/components/shared/StandardTextField.qml
        qml/components/shared/WindowControlsOverlay.qml
        qml/pages/HomePage.qml
        qml/components/catalog/CatalogArtwork.qml
        qml/components/catalog/CatalogScrollBar.qml
        qml/pages/CatalogPage.qml
        qml/pages/SearchRanking.js
        qml/pages/SearchPage.qml
        qml/pages/PlayerPage.qml
        qml/pages/LibraryPage.qml
        qml/pages/LivePage.qml
        qml/pages/RecordsPage.qml
        qml/pages/ConnectPage.qml
        qml/pages/SettingsPage.qml
        qml/pages/AccountSettingsPage.qml
)

target_compile_definitions(irisoptic_desktop PRIVATE
    IRISOPTIC_APP_VERSION="${PROJECT_VERSION}"
)

target_include_directories(irisoptic_desktop PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}/cpp"
    "${LIBMPV_INCLUDE_DIR}"
)

target_link_libraries(irisoptic_desktop PRIVATE
    Qt6::Core
    Qt6::Gui
    Qt6::GuiPrivate
    Qt6::Network
    Qt6::Qml
    Qt6::Quick
    Qt6::QuickControls2
    Qt6::OpenGL
    Qt6::Svg
    d3d11
    "${MPV_IMPORT_LIB}"
    "${IRIS_BRIDGE_IMPORT_LIB}"
)

target_precompile_headers(irisoptic_desktop PRIVATE
    <QtCore/QCoreApplication>
    <QtCore/QDir>
    <QtCore/QFile>
    <QtCore/QFileInfo>
    <QtCore/QJsonArray>
    <QtCore/QJsonDocument>
    <QtCore/QJsonObject>
    <QtCore/QObject>
    <QtCore/QPointer>
    <QtCore/QString>
    <QtCore/QStringList>
    <QtCore/QTimer>
    <QtCore/QUrl>
    <QtCore/QVariant>
    <QtCore/QVariantList>
    <QtCore/QVariantMap>
)

set_target_properties(irisoptic_desktop PROPERTIES
    WIN32_EXECUTABLE FALSE
)

add_custom_command(TARGET irisoptic_desktop POST_BUILD
    COMMAND ${CMAKE_COMMAND} -E copy_if_different
        "${LIBMPV_DLL}"
        "$<TARGET_FILE_DIR:irisoptic_desktop>/libmpv-2.dll"
    COMMAND ${CMAKE_COMMAND} -E copy_if_different
        "${IRIS_BRIDGE_DLL}"
        "$<TARGET_FILE_DIR:irisoptic_desktop>/iris_desktop_bridge.dll"
    COMMENT "Copying libmpv-2.dll and iris_desktop_bridge.dll next to irisoptic_desktop.exe"
)
