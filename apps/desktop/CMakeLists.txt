cmake_minimum_required(VERSION 3.21)
project(IrisopticDesktop VERSION 0.1.0 LANGUAGES CXX)

find_package(Qt6 6.8 REQUIRED COMPONENTS Quick QuickControls2 OpenGL)
qt_standard_project_setup(REQUIRES 6.8)
add_subdirectory(player)
get_property(MPV_RUNTIME_DLL CACHE MPV_RUNTIME_DLL PROPERTY VALUE)
if(NOT EXISTS "${MPV_RUNTIME_DLL}")
    message(FATAL_ERROR "libmpv-2.dll is required at runtime")
endif()

qt_add_executable(irisoptic_desktop
    cpp/main.cpp cpp/CoreBridge.cpp cpp/CoreBridge.h cpp/IrisBridgeApi.h
    cpp/FeaturePresenter.cpp cpp/FeaturePresenter.h
    cpp/BrowsePresenters.cpp cpp/BrowsePresenters.h cpp/CatalogPresenter.cpp cpp/LibraryPresenter.cpp
    cpp/PlaybackPresenter.cpp cpp/PlaybackPresenter.h
    cpp/DevicePresenters.cpp cpp/DevicePresenters.h cpp/LoginQr.cpp cpp/LoginQr.h cpp/CastPresenter.cpp
    cpp/SettingsPresenter.cpp cpp/SettingsPresenter.h
    cpp/DesktopLogger.cpp cpp/DesktopLogger.h
    cpp/DesktopVerifyRunner.cpp cpp/DesktopVerifyRunner.h
    cpp/PreviewCore.cpp cpp/PreviewCore.h)
target_compile_features(irisoptic_desktop PRIVATE cxx_std_17)
target_compile_definitions(irisoptic_desktop PRIVATE IRIS_WORKSPACE="${CMAKE_CURRENT_SOURCE_DIR}/../..")
target_link_libraries(irisoptic_desktop PRIVATE iris_desktop_player Qt6::QuickControls2)
if(MSVC)
    target_compile_options(irisoptic_desktop PRIVATE /utf-8)
endif()
if(WIN32)
    target_sources(irisoptic_desktop PRIVATE resources/app.rc)
endif()

set_source_files_properties(qml/Theme.qml PROPERTIES QT_QML_SINGLETON_TYPE TRUE)
qt_add_qml_module(irisoptic_desktop URI Irisoptic.Desktop VERSION 1.0
    QML_FILES
        qml/Main.qml qml/Theme.qml
        qml/pages/DramaPage.qml qml/pages/AnimePage.qml qml/pages/CatalogPage.qml
        qml/pages/SearchSourcePage.qml qml/pages/LivePage.qml qml/pages/IptvPage.qml
        qml/pages/LibraryPage.qml qml/pages/SettingsPage.qml qml/pages/PlayerPage.qml
        qml/components/CastPanel.qml qml/components/PanAuthDialog.qml
        qml/components/PlayerDanmakuOverlay.qml qml/components/ItemCard.qml
        qml/components/IptvPicker.qml qml/components/SkeletonBlock.qml qml/components/SkeletonGrid.qml
        qml/components/IrisIcon.qml qml/components/LiquidGlassPanel.qml
        qml/components/LiquidGlassButton.qml qml/components/LiquidGlassSwitch.qml
        qml/components/LiquidGlassInput.qml qml/components/MacSegment.qml
        qml/components/AmbientBackdrop.qml qml/components/CommandPalette.qml
        qml/components/ContextMenu.qml qml/components/ToastLayer.qml qml/components/ShortcutModal.qml
    RESOURCES
        resources/brand/brand_icon_dark_512.png resources/brand/brand_icon_light_512.png
        resources/brand/brand_mark_transparent_dark.png resources/brand/brand_mark_transparent_light.png)
add_custom_command(TARGET irisoptic_desktop POST_BUILD
    COMMAND ${CMAKE_COMMAND} -E copy_if_different "${MPV_RUNTIME_DLL}" "$<TARGET_FILE_DIR:irisoptic_desktop>"
    VERBATIM)
string(TOLOWER "${CMAKE_BUILD_TYPE}" _iris_profile)
set(IRIS_BRIDGE_DLL "${CMAKE_CURRENT_SOURCE_DIR}/../../target/${_iris_profile}/iris_desktop_bridge.dll"
    CACHE FILEPATH "Optional iris_desktop_bridge.dll to stage beside the executable")
if(EXISTS "${IRIS_BRIDGE_DLL}")
    add_custom_target(iris_stage_bridge ALL
        COMMAND ${CMAKE_COMMAND} -E copy_if_different "${IRIS_BRIDGE_DLL}" "$<TARGET_FILE_DIR:irisoptic_desktop>"
        DEPENDS irisoptic_desktop VERBATIM)
endif()
