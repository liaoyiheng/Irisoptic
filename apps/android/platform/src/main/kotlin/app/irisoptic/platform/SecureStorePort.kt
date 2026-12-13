package app.irisoptic.platform

/** A synchronous, scoped credential store. Call from a worker thread and keep returned values private. */
interface SecureStorePort {
    fun get(scope: String, key: String): String?
    fun set(scope: String, key: String, value: String)
    fun delete(scope: String, key: String)
    fun listKeys(scope: String): List<String>
}

/** Process-local store for tests and explicit previews. */
class InMemorySecureStore : SecureStorePort {
    private val scopes = mutableMapOf<String, MutableMap<String, String>>()

    @Synchronized
    override fun get(scope: String, key: String): String? = scopes[scope]?.get(key)

    @Synchronized
    override fun set(scope: String, key: String, value: String) {
        scopes.getOrPut(scope) { mutableMapOf() }[key] = value
    }

    @Synchronized
    override fun delete(scope: String, key: String) {
        val entries = scopes[scope] ?: return
        entries.remove(key)
        if (entries.isEmpty()) scopes.remove(scope)
    }

    @Synchronized
    override fun listKeys(scope: String): List<String> = scopes[scope]?.keys?.sorted().orEmpty()
}
