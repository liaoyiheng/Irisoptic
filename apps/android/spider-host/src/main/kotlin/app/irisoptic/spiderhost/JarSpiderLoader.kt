package app.irisoptic.spiderhost

import android.content.Context
import android.os.Build
import com.github.catvod.Proxy
import com.github.catvod.crawler.Spider
import com.github.catvod.crawler.SpiderApi
import com.github.catvod.crawler.SpiderDebug
import dalvik.system.DexClassLoader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipException
import java.util.zip.ZipFile

data class IsolatedJar(
    val jarFile: File,
    val optimizedDir: File,
    val sha256: String,
    val nativeLibDir: File = File(optimizedDir.parentFile, "lib"),
)

/**
 * Loads CatVod [Spider] implementations from cached JAR/DEX artifacts with SHA-256 verification,
 * per-hash isolated storage directories, ABI-matched `.so` extraction, and CatVod runtime setup.
 */
class JarSpiderLoader(
    private val cacheRootDir: File,
    private val parentClassLoader: ClassLoader = Spider::class.java.classLoader
        ?: ClassLoader.getSystemClassLoader(),
    private val classLoaderFactory: (File, File, ClassLoader) -> ClassLoader = DEFAULT_DEX_CLASS_LOADER_FACTORY,
    private val supportedAbis: List<String> = defaultSupportedAbis(),
) {
    private val classLoaderCache = ConcurrentHashMap<String, ClassLoader>()
    private val initializedClassLoaders = ConcurrentHashMap.newKeySet<ClassLoader>()
    private val jarPrepareLocks = ConcurrentHashMap<String, Any>()
    private val jarProxyMethods = ConcurrentHashMap<String, Method>()
    private val siteJarKeys = ConcurrentHashMap<String, String>()
    private val jarKeyByClassLoader = ConcurrentHashMap<ClassLoader, String>()

    @Volatile
    private var recentJarKey: String? = null

    @Volatile
    private var proxyPort: Int = Proxy.getPort()

    private var skipDexValidation: Boolean = false

    /**
     * Secondary constructor allowing JVM tests to inject a custom [ClassLoader] directly.
     */
    constructor(
        cacheRootDir: File,
        injectedClassLoader: ClassLoader,
    ) : this(
        cacheRootDir = cacheRootDir,
        parentClassLoader = injectedClassLoader,
        classLoaderFactory = { _, _, _ -> injectedClassLoader },
    ) {
        skipDexValidation = true
    }

    fun updateProxyPort(port: Int) {
        if (port <= 0) return
        proxyPort = port
        Proxy.set(port)
        classLoaderCache.values.forEach { loader ->
            injectProxyPort(loader, port)
        }
    }

    fun prepareIsolatedJar(sourceJar: File, expectedSha256: String? = null): IsolatedJar {
        require(sourceJar.exists() && sourceJar.isFile) {
            "Spider JAR does not exist: ${sourceJar.absolutePath}"
        }
        val actualSha256 = computeSha256(sourceJar)
        if (!expectedSha256.isNullOrBlank()) {
            val normalizedExpected = expectedSha256.trim().lowercase()
            check(actualSha256 == normalizedExpected) {
                "SHA-256 mismatch for ${sourceJar.name}: expected=$normalizedExpected actual=$actualSha256"
            }
        }

        val isolationDir = File(cacheRootDir, actualSha256)
        val optimizedDir = File(isolationDir, "opt")
        val nativeLibDir = File(isolationDir, "lib")
        val targetJar = File(isolationDir, "plugin.jar")

        val prepareLock = jarPrepareLocks.computeIfAbsent(actualSha256) { Any() }
        synchronized(prepareLock) {
            if (!optimizedDir.exists() && !optimizedDir.mkdirs()) {
                throw IllegalStateException("Failed to create spider opt dir: ${optimizedDir.absolutePath}")
            }
            if (!nativeLibDir.exists() && !nativeLibDir.mkdirs()) {
                throw IllegalStateException("Failed to create spider native lib dir: ${nativeLibDir.absolutePath}")
            }

            val jarUpdated = !targetJar.exists() || computeSha256(targetJar) != actualSha256
            if (jarUpdated) {
                if (targetJar.exists()) {
                    targetJar.setWritable(true)
                }
                sourceJar.copyTo(targetJar, overwrite = true)
                // Android 14+ DCL requires dynamically loaded code files to be read-only.
                targetJar.setReadOnly()
            }

            extractNativeLibrariesIfZip(targetJar, nativeLibDir, forceRefresh = jarUpdated)
        }

        return IsolatedJar(
            jarFile = targetJar,
            optimizedDir = optimizedDir,
            sha256 = actualSha256,
            nativeLibDir = nativeLibDir,
        )
    }

    fun loadSpider(
        jarFile: File,
        className: String,
        expectedSha256: String? = null,
        context: Context? = null,
        extend: String = "",
        invokeInit: Boolean = true,
        siteKey: String = "",
    ): Spider {
        val isolated = prepareIsolatedJar(jarFile, expectedSha256)
        val loader = getOrCreateClassLoader(sourceJar = jarFile, isolated = isolated)
        recentJarKey = isolated.sha256
        if (siteKey.isNotBlank()) {
            siteJarKeys[siteKey] = isolated.sha256
        }
        return loadSpiderFromClassLoader(
            className = className,
            classLoader = loader,
            context = context,
            extend = extend,
            invokeInit = invokeInit,
            siteKey = siteKey,
            jarKey = isolated.sha256,
        )
    }

    fun loadSpiderFromClassLoader(
        className: String,
        classLoader: ClassLoader = parentClassLoader,
        context: Context? = null,
        extend: String = "",
        invokeInit: Boolean = true,
        siteKey: String = "",
        jarKey: String = "",
    ): Spider {
        val trimmedName = className.trim()
        require(trimmedName.isNotEmpty()) { "Spider className must not be blank" }

        val effectiveJarKey = jarKey.ifBlank {
            jarKeyByClassLoader[classLoader] ?: "cl:${System.identityHashCode(classLoader)}"
        }
        jarKeyByClassLoader.putIfAbsent(classLoader, effectiveJarKey)
        recentJarKey = effectiveJarKey
        if (siteKey.isNotBlank()) {
            siteJarKeys[siteKey] = effectiveJarKey
        }

        maybeInitCatVodRuntime(classLoader, context, effectiveJarKey)

        val candidates = resolveCandidateClassNames(trimmedName)
        var loadedClass: Class<*>? = null
        var lastNotFound: ClassNotFoundException? = null
        for (candidate in candidates) {
            try {
                loadedClass = classLoader.loadClass(candidate)
                break
            } catch (e: ClassNotFoundException) {
                lastNotFound = e
            }
        }
        if (loadedClass == null) {
            throw ClassNotFoundException(
                "Spider class '$trimmedName' not found; tried candidates: ${candidates.joinToString(", ")}",
                lastNotFound,
            )
        }
        require(Spider::class.java.isAssignableFrom(loadedClass)) {
            "Class '${loadedClass.name}' (requested '$trimmedName') does not extend ${Spider::class.java.name}"
        }

        val constructor = loadedClass.getDeclaredConstructor().apply { isAccessible = true }
        val instance = constructor.newInstance() as Spider
        instance.siteKey = siteKey
        instance.initApi(SpiderApi())
        if (invokeInit) {
            instance.init(context, extend)
        }
        return instance
    }

    fun invokeJarProxy(params: MutableMap<String, String>, siteKey: String = ""): Array<Any?>? {
        val tried = HashSet<String>()
        if (siteKey.isNotBlank()) {
            val mappedKey = siteJarKeys[siteKey]
            if (!mappedKey.isNullOrBlank()) {
                tried.add(mappedKey)
                invokeProxyMethod(jarProxyMethods[mappedKey], params)?.let { return it }
            }
        }
        val recent = recentJarKey
        if (!recent.isNullOrBlank() && tried.add(recent)) {
            invokeProxyMethod(jarProxyMethods[recent], params)?.let { return it }
        }
        for ((key, method) in jarProxyMethods) {
            if (!tried.add(key)) continue
            invokeProxyMethod(method, params)?.let { return it }
        }
        return null
    }

    private fun invokeProxyMethod(method: Method?, params: MutableMap<String, String>): Array<Any?>? {
        if (method == null) return null
        return try {
            @Suppress("UNCHECKED_CAST")
            method.invoke(null, params) as? Array<Any?>
        } catch (t: Throwable) {
            SpiderDebug.log(t)
            null
        }
    }

    private fun getOrCreateClassLoader(sourceJar: File, isolated: IsolatedJar): ClassLoader {
        classLoaderCache[isolated.sha256]?.let { existing ->
            injectProxyPort(existing, proxyPort)
            return existing
        }
        val loader = classLoaderCache.computeIfAbsent(isolated.sha256) {
            if (!skipDexValidation && classLoaderFactory === DEFAULT_DEX_CLASS_LOADER_FACTORY) {
                validateDexArchive(sourceJar, isolated.jarFile)
                DexClassLoader(
                    isolated.jarFile.absolutePath,
                    isolated.optimizedDir.absolutePath,
                    isolated.nativeLibDir.absolutePath,
                    parentClassLoader,
                )
            } else {
                classLoaderFactory(isolated.jarFile, isolated.optimizedDir, parentClassLoader)
            }
        }
        jarKeyByClassLoader[loader] = isolated.sha256
        injectProxyPort(loader, proxyPort)
        return loader
    }

    private fun validateDexArchive(sourceJar: File, isolatedJarFile: File) {
        val hasClassesDex = try {
            ZipFile(isolatedJarFile).use { zip ->
                zip.getEntry("classes.dex") != null
            }
        } catch (e: Exception) {
            throw IllegalStateException(
                "Spider JAR '${sourceJar.name}' is not a valid ZIP/DEX archive: ${e.message}",
                e,
            )
        }
        check(hasClassesDex) {
            "Spider JAR '${sourceJar.name}' does not contain classes.dex (pure JVM .class JAR cannot be loaded by Android DexClassLoader)"
        }
    }

    private fun extractNativeLibrariesIfZip(jarFile: File, nativeLibDir: File, forceRefresh: Boolean) {
        val effectiveAbis = if (supportedAbis.isNotEmpty()) supportedAbis else FALLBACK_ABIS
        val marker = File(nativeLibDir, ".extracted_abi")
        val abiSignature = effectiveAbis.joinToString(",")
        if (!forceRefresh && marker.exists() && runCatching { marker.readText() }.getOrNull() == abiSignature) {
            return
        }

        val zip = try {
            ZipFile(jarFile)
        } catch (_: ZipException) {
            return
        } catch (_: IOException) {
            return
        }

        zip.use { archive ->
            val abiEntries = LinkedHashMap<String, MutableList<Pair<String, java.util.zip.ZipEntry>>>()
            val assetAbiEntries = LinkedHashMap<String, MutableList<Pair<String, java.util.zip.ZipEntry>>>()
            val flatAssetEntries = ArrayList<Pair<String, java.util.zip.ZipEntry>>()

            val entries = archive.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                val name = entry.name.replace('\\', '/')
                if (!name.endsWith(".so", ignoreCase = true)) continue

                when {
                    name.startsWith("lib/") -> {
                        val parts = name.split('/')
                        if (parts.size == 3 && parts[1].isNotBlank() && parts[2].isNotBlank()) {
                            abiEntries.getOrPut(parts[1]) { ArrayList() }.add(parts[2] to entry)
                        }
                    }
                    name.startsWith("assets/") -> {
                        val parts = name.split('/')
                        if (parts.size == 3 && parts[1].isNotBlank() && parts[2].isNotBlank()) {
                            assetAbiEntries.getOrPut(parts[1]) { ArrayList() }.add(parts[2] to entry)
                        } else if (parts.size == 2 && parts[1].isNotBlank()) {
                            flatAssetEntries.add(parts[1] to entry)
                        }
                    }
                }
            }

            val extractedNames = HashSet<String>()
            val chosenAbi = effectiveAbis.firstOrNull { abiEntries.containsKey(it) }
                ?: effectiveAbis.firstOrNull { assetAbiEntries.containsKey(it) }

            if (chosenAbi != null) {
                abiEntries[chosenAbi]?.forEach { (soName, entry) ->
                    if (extractSoEntry(archive, entry, nativeLibDir, soName)) {
                        extractedNames.add(soName)
                    }
                }
                assetAbiEntries[chosenAbi]?.forEach { (soName, entry) ->
                    if (soName !in extractedNames && extractSoEntry(archive, entry, nativeLibDir, soName)) {
                        extractedNames.add(soName)
                    }
                }
            }

            flatAssetEntries.forEach { (soName, entry) ->
                if (soName !in extractedNames && extractSoEntry(archive, entry, nativeLibDir, soName)) {
                    extractedNames.add(soName)
                }
            }

            runCatching {
                if (marker.exists()) marker.setWritable(true)
                marker.writeText(abiSignature)
            }
        }
    }

    private fun extractSoEntry(
        archive: ZipFile,
        entry: java.util.zip.ZipEntry,
        nativeLibDir: File,
        rawName: String,
    ): Boolean {
        val safeName = rawName.substringAfterLast('/')
        if (safeName.isEmpty() || safeName == "." || safeName == ".." || safeName.contains("..")) {
            return false
        }
        val outFile = File(nativeLibDir, safeName)
        if (outFile.exists()) {
            outFile.setWritable(true)
        }
        archive.getInputStream(entry).use { input ->
            FileOutputStream(outFile).use { output ->
                input.copyTo(output)
            }
        }
        outFile.setReadable(true, false)
        outFile.setExecutable(true, false)
        outFile.setReadOnly()
        return true
    }

    private fun maybeInitCatVodRuntime(classLoader: ClassLoader, context: Context?, jarKey: String) {
        synchronized(initializedClassLoaders) {
            if (!initializedClassLoaders.add(classLoader)) return
            injectProxyPort(classLoader, proxyPort)
            cacheJarProxyMethod(classLoader, jarKey)

            try {
                val initClass = classLoader.loadClass(CATVOD_INIT_CLASS)
                val isProtected = hasProtectedNativeLoader(classLoader)
                if (isProtected && context != null) {
                    invokeProtectedInit(initClass, classLoader, context)
                }
                invokeStandardInit(initClass, context)
            } catch (_: ClassNotFoundException) {
                // Non-fatal: many spiders do not bundle Init.
            } catch (e: Throwable) {
                SpiderDebug.log(e)
            }
        }
    }

    private fun hasProtectedNativeLoader(classLoader: ClassLoader): Boolean {
        return try {
            classLoader.loadClass(CATVOD_DEX_NATIVE_CLASS)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun invokeProtectedInit(initClass: Class<*>, classLoader: ClassLoader, context: Context) {
        val initInstance = runCatching {
            initClass.getMethod("get").invoke(null)
        }.getOrNull()

        if (initInstance != null) {
            bindContextField(initClass, initInstance, context)
            runCatching {
                val nativeClass = classLoader.loadClass(CATVOD_DEX_NATIVE_CLASS)
                val getLoader = nativeClass.getMethod("getLoader", Any::class.java)
                val innerLoader = getLoader.invoke(null, context)
                if (innerLoader is DexClassLoader) {
                    bindDexLoaderField(initClass, initInstance, innerLoader)
                }
            }.onFailure { SpiderDebug.log(it) }
        }

        invokeOptionalNoArg(initClass, initInstance, "saveConfig")
        invokeOptionalNoArg(initClass, initInstance, "replaceCloudDiskNames")
        runCatching {
            val startGoProxy = initClass.getMethod("startGoProxy", Context::class.java)
            val target = if (Modifier.isStatic(startGoProxy.modifiers)) null else initInstance
            if (Modifier.isStatic(startGoProxy.modifiers) || target != null) {
                startGoProxy.invoke(target, context)
            }
        }
    }

    private fun bindContextField(initClass: Class<*>, initInstance: Any, context: Context) {
        runCatching {
            val field = initClass.getDeclaredField("c")
            if (!Modifier.isStatic(field.modifiers) && field.type.isAssignableFrom(context.javaClass)) {
                field.isAccessible = true
                field.set(initInstance, context)
                return
            }
        }
        var type: Class<*>? = initClass
        while (type != null && type != Any::class.java) {
            for (field in type.declaredFields) {
                if (Modifier.isStatic(field.modifiers)) continue
                if (Context::class.java.isAssignableFrom(field.type)) {
                    runCatching {
                        field.isAccessible = true
                        field.set(initInstance, context)
                    }
                }
            }
            type = type.superclass
        }
    }

    private fun bindDexLoaderField(initClass: Class<*>, initInstance: Any, loader: DexClassLoader) {
        var type: Class<*>? = initClass
        while (type != null && type != Any::class.java) {
            for (field in type.declaredFields) {
                if (Modifier.isStatic(field.modifiers)) continue
                if (DexClassLoader::class.java.isAssignableFrom(field.type)) {
                    runCatching {
                        field.isAccessible = true
                        field.set(initInstance, loader)
                    }
                }
            }
            type = type.superclass
        }
    }

    private fun invokeOptionalNoArg(initClass: Class<*>, initInstance: Any?, methodName: String) {
        runCatching {
            val method = initClass.getDeclaredMethod(methodName).apply { isAccessible = true }
            val target = if (Modifier.isStatic(method.modifiers)) null else initInstance
            if (Modifier.isStatic(method.modifiers) || target != null) {
                method.invoke(target)
            }
        }.onFailure { err ->
            if (err !is NoSuchMethodException) {
                SpiderDebug.log(err)
            }
        }
    }

    private fun invokeStandardInit(initClass: Class<*>, context: Context?) {
        val initWithContext = findMethod(initClass, "init", Context::class.java)
        if (initWithContext != null && context != null) {
            val target = resolveInvocationTarget(initClass, initWithContext)
            if (Modifier.isStatic(initWithContext.modifiers) || target != null) {
                initWithContext.invoke(target, context)
                return
            }
        }

        val initNoArg = findMethod(initClass, "init")
        if (initNoArg != null) {
            val target = resolveInvocationTarget(initClass, initNoArg)
            if (Modifier.isStatic(initNoArg.modifiers) || target != null) {
                initNoArg.invoke(target)
            }
        }
    }

    private fun findMethod(clazz: Class<*>, name: String, vararg paramTypes: Class<*>): Method? {
        return runCatching {
            clazz.getMethod(name, *paramTypes)
        }.getOrElse {
            runCatching {
                clazz.getDeclaredMethod(name, *paramTypes).apply { isAccessible = true }
            }.getOrNull()
        }
    }

    private fun resolveInvocationTarget(clazz: Class<*>, method: Method): Any? {
        if (Modifier.isStatic(method.modifiers)) return null
        return runCatching { clazz.getMethod("get").invoke(null) }.getOrNull()
            ?: runCatching { clazz.getDeclaredConstructor().apply { isAccessible = true }.newInstance() }.getOrNull()
    }

    private fun cacheJarProxyMethod(classLoader: ClassLoader, jarKey: String) {
        runCatching {
            val proxyClass = classLoader.loadClass(CATVOD_SPIDER_PROXY_CLASS)
            val method = proxyClass.getMethod("proxy", Map::class.java)
            if (Modifier.isStatic(method.modifiers)) {
                jarProxyMethods[jarKey] = method
            }
        }
    }

    private fun injectProxyPort(classLoader: ClassLoader, port: Int) {
        if (port <= 0) return
        Proxy.set(port)
        runCatching {
            val proxyClass = classLoader.loadClass(CATVOD_HOST_PROXY_CLASS)
            val setMethod = proxyClass.getMethod("set", Int::class.javaPrimitiveType)
            if (Modifier.isStatic(setMethod.modifiers)) {
                setMethod.invoke(null, port)
            }
        }
    }

    companion object {
        private const val CATVOD_SPIDER_PACKAGE = "com.github.catvod.spider"
        private const val CATVOD_INIT_CLASS = "$CATVOD_SPIDER_PACKAGE.Init"
        private const val CATVOD_DEX_NATIVE_CLASS = "$CATVOD_SPIDER_PACKAGE.DexNative"
        private const val CATVOD_SPIDER_PROXY_CLASS = "$CATVOD_SPIDER_PACKAGE.Proxy"
        private const val CATVOD_HOST_PROXY_CLASS = "com.github.catvod.Proxy"
        private const val CSP_PREFIX = "csp_"

        private val FALLBACK_ABIS = listOf("arm64-v8a", "armeabi-v7a", "armeabi", "x86_64", "x86")

        private val DEFAULT_DEX_CLASS_LOADER_FACTORY: (File, File, ClassLoader) -> ClassLoader =
            { jarFile, optimizedDir, parent ->
                DexClassLoader(
                    jarFile.absolutePath,
                    optimizedDir.absolutePath,
                    null,
                    parent,
                )
            }

        private fun defaultSupportedAbis(): List<String> {
            val abis = runCatching { Build.SUPPORTED_ABIS?.toList().orEmpty() }.getOrDefault(emptyList())
            return abis.filter { it.isNotBlank() }
        }

        fun resolveCandidateClassNames(rawName: String): List<String> {
            val trimmed = rawName.trim()
            if (trimmed.isEmpty()) return emptyList()
            if ('.' in trimmed) return listOf(trimmed)

            val candidates = LinkedHashSet<String>()
            if (trimmed.startsWith(CSP_PREFIX)) {
                val simpleName = trimmed.removePrefix(CSP_PREFIX)
                if (simpleName.isNotEmpty()) {
                    candidates.add("$CATVOD_SPIDER_PACKAGE.$simpleName")
                }
                candidates.add(trimmed)
                candidates.add("$CATVOD_SPIDER_PACKAGE.$trimmed")
            } else {
                candidates.add("$CATVOD_SPIDER_PACKAGE.$trimmed")
                candidates.add(trimmed)
            }
            return candidates.toList()
        }

        fun computeSha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
        }
    }
}
