#ifndef IRIS_DESKTOP_BRIDGE_H
#define IRIS_DESKTOP_BRIDGE_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct BridgeHandle BridgeHandle;
/* event_json is borrowed during the callback. Callbacks run on a background thread. */
typedef void (*IrisBridgeEventCallback)(const char *event_json, void *user_data);

/* Creation returns NULL on failure. An empty db_path uses an in-memory database and secure store. */
BridgeHandle *iris_bridge_create(const char *db_path_utf8, const char *cache_dir_utf8);
BridgeHandle *iris_bridge_create_preview(const char *cache_dir_utf8);
/* End concurrent calls and callbacks before destroying the handle. */
void iris_bridge_destroy(BridgeHandle *handle);

/* Callers own returned JSON and release it exactly once with iris_bridge_free_string. */
char *iris_bridge_call_json(BridgeHandle *handle, const char *method_utf8, const char *params_json_utf8);
void iris_bridge_free_string(char *value);

/* Returns zero on failure. Keep user_data valid through the terminal search_finished callback. */
uint64_t iris_bridge_search_stream(BridgeHandle *handle, const char *params_json_utf8,
                                  IrisBridgeEventCallback callback, void *user_data);
void iris_bridge_cancel_request(BridgeHandle *handle, uint64_t request_id);

/* Returns zero on failure. Keep user_data valid until unsubscribe returns or the handle is destroyed. */
uint64_t iris_bridge_subscribe_events(BridgeHandle *handle, IrisBridgeEventCallback callback,
                                     void *user_data);
void iris_bridge_unsubscribe_events(BridgeHandle *handle, uint64_t sub_id);

#ifdef __cplusplus
}
#endif

#endif
