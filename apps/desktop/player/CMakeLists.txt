cmake_minimum_required(VERSION 3.21)
if(CMAKE_CURRENT_SOURCE_DIR STREQUAL CMAKE_SOURCE_DIR)
    project(IrisopticDesktopPlayer LANGUAGES CXX)
    include(CTest)
endif()

find_package(Qt6 6.8 REQUIRED COMPONENTS Core Gui Quick OpenGL)
set(_mpv_roots "${CMAKE_CURRENT_SOURCE_DIR}/../third_party/libmpv"
    "D:/Dev/Caches/tool-downloads/libmpv/20261111")
find_path(MPV_INCLUDE_DIR NAMES mpv/client.h HINTS ${_mpv_roots} PATH_SUFFIXES include)
find_library(MPV_IMPORT_LIB NAMES mpv libmpv HINTS ${_mpv_roots} PATH_SUFFIXES lib)
find_file(MPV_RUNTIME_DLL NAMES libmpv-2.dll HINTS "${MPV_INCLUDE_DIR}/.." ${_mpv_roots}
    PATH_SUFFIXES bin)
if(NOT MPV_INCLUDE_DIR OR NOT EXISTS "${MPV_INCLUDE_DIR}/mpv/render_gl.h")
    message(FATAL_ERROR "Set MPV_INCLUDE_DIR to the libmpv include directory with mpv/render_gl.h")
endif()

if(NOT MPV_IMPORT_LIB)
    if(NOT MSVC OR NOT MPV_RUNTIME_DLL)
        message(FATAL_ERROR "Set MPV_IMPORT_LIB or provide libmpv-2.dll and MSVC")
    endif()
    get_filename_component(_msvc_tools "${CMAKE_CXX_COMPILER}" DIRECTORY)
    find_program(MPV_DUMPBIN dumpbin HINTS "${_msvc_tools}" REQUIRED)
    set(MPV_IMPORT_LIB "${CMAKE_CURRENT_BINARY_DIR}/mpv.lib")
    add_custom_command(OUTPUT "${MPV_IMPORT_LIB}"
        COMMAND "${CMAKE_COMMAND}" "-DDUMPBIN=${MPV_DUMPBIN}" "-DLIB_TOOL=${CMAKE_AR}"
            "-DDLL=${MPV_RUNTIME_DLL}" "-DOUTPUT=${MPV_IMPORT_LIB}"
            -P "${CMAKE_CURRENT_SOURCE_DIR}/make-mpv-import.cmake"
        DEPENDS "${MPV_RUNTIME_DLL}" "${CMAKE_CURRENT_SOURCE_DIR}/make-mpv-import.cmake"
        VERBATIM)
    add_custom_target(iris_desktop_mpv_import DEPENDS "${MPV_IMPORT_LIB}")
endif()

add_library(iris_desktop_player STATIC
    include/iris/player/MpvVideoItem.h
    src/MpvVideoItem.cpp src/MpvEvents.cpp src/MpvMedia.cpp src/MpvRenderer.cpp
    src/MpvTrackHelper.cpp src/HistoryThumbStore.cpp)
set_target_properties(iris_desktop_player PROPERTIES AUTOMOC ON)
target_compile_features(iris_desktop_player PUBLIC cxx_std_17)
target_include_directories(iris_desktop_player PUBLIC include "${MPV_INCLUDE_DIR}")
target_link_libraries(iris_desktop_player PUBLIC Qt6::Core Qt6::Gui Qt6::Quick Qt6::OpenGL
    PRIVATE "${MPV_IMPORT_LIB}")
if(TARGET iris_desktop_mpv_import)
    add_dependencies(iris_desktop_player iris_desktop_mpv_import)
endif()

if(BUILD_TESTING)
    enable_testing()
    add_executable(iris_desktop_player_tests tests/player_unit_tests.cpp)
    target_link_libraries(iris_desktop_player_tests PRIVATE iris_desktop_player)
    set(_player_test_path "$<TARGET_FILE_DIR:Qt6::Core>;$ENV{PATH}")
    add_test(NAME iris_desktop_player_tests COMMAND "${CMAKE_COMMAND}" -E env
        "PATH=${_player_test_path}" "$<TARGET_FILE:iris_desktop_player_tests>"
        $<$<BOOL:${MPV_RUNTIME_DLL}>:${MPV_RUNTIME_DLL}>)
endif()
