# Windows player module

Link `iris_desktop_player` and call `iris::player::MpvVideoItem::registerQmlTypes()` on the GUI thread before constructing the first Qt Quick window. This selects Qt Quick OpenGL and registers `MpvVideoItem` for `import Irisoptic.Player 1.0`.

```cmake
add_subdirectory(player)
target_link_libraries(iris_desktop PRIVATE iris_desktop_player)
```

The Windows x64 libmpv `20261111` package exposes `mpv/render_gl.h`. The item reports `renderBackend = "opengl"` and presents through a Qt Quick framebuffer. The module exposes neither D3D11 rendering nor native HDR output. `hwDecode` reports the decoder selected by mpv, independently of the render backend. The tested `libmpv-2.dll` SHA-256 is `88504ee5560942a955405e99dfb5971368e4cf851321f36565bf2a667271db1b`. Make the matching DLL discoverable by the Windows loader when running or packaging the host.

For `loadMedia`, use `loopback_proxy` to send the loopback address with an empty header list. Direct requests accept `User-Agent`, `Referer`, and custom headers. Set `formatHint` to `audio` or an `audio/*` MIME type for explicit audio-only playback. `hls`, `dash`, and their playlist MIME types select the corresponding demuxer. Subtitle entries accept a URI string or a map with `uri`, `title`, `lang`, and optional `selected`. Track IDs greater than zero select a track, `0` disables it, and negative IDs restore mpv's automatic selection.

Positions and seek bounds are in milliseconds, download speed is in bytes per second, and media bitrate is in bits per second. `-1` denotes unavailable seek bounds, buffer duration, buffering percentage, download speed, or bitrate. Dimensions, FPS, position, and duration start at zero. Use `firstFrameConfirmed(requestId)` to commit the current playback attempt. Use `frameCaptured(requestId, path, positionMs, ok)` to associate a PNG with the checkpoint that requested it.

Use `HistoryThumbStore::fileName` with all six checkpoint fields, then `pathFor` to obtain the capture destination. Persist the file name as the thumbnail reference and use `pathFor` when resolving stored references. Clean up unreferenced files against a complete snapshot of database references. The default grace period gives an in-flight capture time to commit its reference.

Standalone build from a VS2022 x64 developer shell with CMake and Ninja on `PATH`:

```bat
cmake -S apps/desktop/player -B "%TEMP%\iris-desktop-player-build" -G Ninja -DCMAKE_BUILD_TYPE=Release -DCMAKE_PREFIX_PATH=D:/Dev/SDKs/Qt/6.8.3/msvc2022_64 -DBUILD_TESTING=ON
cmake --build "%TEMP%\iris-desktop-player-build" --target iris_desktop_player_tests
ctest --test-dir "%TEMP%\iris-desktop-player-build" -V
```

`MPV_INCLUDE_DIR` and `MPV_IMPORT_LIB` can select a different matching SDK. Set `MPV_RUNTIME_DLL` if the DLL lives outside the corresponding SDK directory. When given only the DLL and headers, MSVC builds the matching import library from its exports.
