package app.irisoptic.featurestate

import uniffi.iris_ffi.FfiSecureStore
import java.util.concurrent.ConcurrentHashMap

internal class InMemorySecureStore : FfiSecureStore {
    private val entries = ConcurrentHashMap<String, String>()

    override fun get(key: String): String? = entries[key]

    override fun set(key: String, value: String) {
        entries[key] = value
    }

    override fun delete(key: String) {
        entries.remove(key)
    }

    fun size(): Int = entries.size
}
