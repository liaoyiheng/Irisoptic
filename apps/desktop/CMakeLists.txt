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
    cpp/CoreBridge.h
    cpp/CoreBridge.cpp
    cpp/HeadlessSniffer.h
    cpp/HeadlessSniffer.cpp
    cpp/MpvRenderer.h
    cpp/MpvRenderer.cpp
    cpp/MpvStreamFilter.h
    cpp/MpvStreamFilter.cpp
    cpp/MpvTrackHelper.h
    cpp/MpvTrackHelper.cpp
    cpp/MpvVideoItem.h
    cpp/MpvVideoItem.cpp
    cpp/NativeHdrPlayer.h
    cpp/NativeHdrPlayer.cpp
    cpp/PosterImageProvider.h
    cpp/PosterImageProvider.cpp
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
        resources/icons/tray_color.ico
)

set_source_files_properties(qml/theme/Theme.qml
    PROPERTIES
        QT_QML_SINGLETON_TYPE TRUE
)

qt_add_qml_module(irisoptic_desktop
    URI Irisoptic.Desktop
    VERSION 1.0
    QML_FILES
        qml/Main.qml
        qml/theme/Theme.qml
        qml/components/IrisIcon.qml
        qml/components/OpticBackdrop.qml
        qml/components/ContextMenuPopup.qml
        qml/components/SidebarNav.qml
        qml/components/DossierDrawer.qml
        qml/components/SourceModal.qml
        qml/components/CommandPaletteModal.qml
        qml/components/HdrOverlayBar.qml
        qml/components/HomeHeroBanner.qml
        qml/components/HomePosterGrid.qml
        qml/components/PlayerControlBar.qml
        qml/components/PlayerCenterOverlay.qml
        qml/components/PlayerDanmakuOverlay.qml
        qml/components/PlayerLineDrawer.qml
        qml/components/PlayerMenuPopup.qml
        qml/components/PlayerTopOverlay.qml
        qml/pages/HomePage.qml
        qml/pages/CatalogPage.qml
        qml/pages/SearchPage.qml
        qml/pages/DetailPage.qml
        qml/pages/PlayerPage.qml
        qml/pages/LibraryPage.qml
        qml/pages/LivePage.qml
        qml/pages/RecordsPage.qml
        qml/pages/ConnectPage.qml
        qml/pages/SettingsPage.qml
        qml/pages/AccountSettingsPage.qml
)

target_include_directories(irisoptic_desktop PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}/cpp"
    "${LIBMPV_INCLUDE_DIR}"
)

target_link_libraries(irisoptic_desktop PRIVATE
    Qt6::Core
    Qt6::Gui
    Qt6::Network
    Qt6::Qml
    Qt6::Quick
    Qt6::QuickControls2
    Qt6::OpenGL
    Qt6::Svg
    "${MPV_IMPORT_LIB}"
    "${IRIS_BRIDGE_IMPORT_LIB}"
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
