#pragma once

#include <cstdint>

extern "C" {
struct BridgeHandle;
using IrisEventCallback = void (*)(const char*, void*);
BridgeHandle* iris_bridge_create(const char*, const char*);
BridgeHandle* iris_bridge_create_preview(const char*);
void iris_bridge_destroy(BridgeHandle*);
void iris_bridge_free_string(char*);
char* iris_bridge_call_json(BridgeHandle*, const char*, const char*);
std::uint64_t iris_bridge_search_stream(BridgeHandle*, const char*, IrisEventCallback, void*);
void iris_bridge_cancel_request(BridgeHandle*, std::uint64_t);
std::uint64_t iris_bridge_subscribe_events(BridgeHandle*, IrisEventCallback, void*);
void iris_bridge_unsubscribe_events(BridgeHandle*, std::uint64_t);
}

namespace iris::desktop {
struct IrisBridgeApi {
    decltype(&iris_bridge_create) create = nullptr;
    decltype(&iris_bridge_create_preview) createPreview = nullptr;
    decltype(&iris_bridge_destroy) destroy = nullptr;
    decltype(&iris_bridge_free_string) freeString = nullptr;
    decltype(&iris_bridge_call_json) call = nullptr;
    decltype(&iris_bridge_search_stream) search = nullptr;
    decltype(&iris_bridge_cancel_request) cancel = nullptr;
    decltype(&iris_bridge_subscribe_events) subscribe = nullptr;
    decltype(&iris_bridge_unsubscribe_events) unsubscribe = nullptr;
};
}
