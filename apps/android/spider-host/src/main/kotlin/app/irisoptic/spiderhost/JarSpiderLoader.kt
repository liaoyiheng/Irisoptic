package app.irisoptic.spiderhost

import android.content.Context
import com.github.catvod.crawler.Spider
import dalvik.system.DexClassLoader
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

data class IsolatedJar(
    val jarFile: File,
    val optimizedDir: File,
    val sha256: String,
)

/**
 * Loads CatVod [Spider] implementations from cached JAR/DEX artifacts with SHA-256 verification
 * and per-hash isolated storage directories.
 */
class JarSpiderLoader(
    private val cacheRootDir: File,
    private val parentClassLoader: ClassLoader = Spider::class.java.classLoader
        ?: ClassLoader.getSystemClassLoader(),
    private val classLoaderFactory: (File, File, ClassLoader) -> ClassLoader = ::defaultDexClassLoaderFactory,
) {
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
    )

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
        if (!optimizedDir.exists() && !optimizedDir.mkdirs()) {
            throw IllegalStateException("Failed to create spider opt dir: ${optimizedDir.absolutePath}")
        }

        val targetJar = File(isolationDir, "plugin.jar")
        if (!targetJar.exists() || computeSha256(targetJar) != actualSha256) {
            if (targetJar.exists()) {
                targetJar.setWritable(true)
            }
            sourceJar.copyTo(targetJar, overwrite = true)
            // Android 14+ DCL requires dynamically loaded code files to be read-only.
            targetJar.setReadOnly()
        }

        return IsolatedJar(
            jarFile = targetJar,
            optimizedDir = optimizedDir,
            sha256 = actualSha256,
        )
    }

    fun loadSpider(
        jarFile: File,
        className: String,
        expectedSha256: String? = null,
        context: Context? = null,
        extend: String = "",
        invokeInit: Boolean = true,
    ): Spider {
        val isolated = prepareIsolatedJar(jarFile, expectedSha256)
        val loader = classLoaderFactory(isolated.jarFile, isolated.optimizedDir, parentClassLoader)
        return loadSpiderFromClassLoader(
            className = className,
            classLoader = loader,
            context = context,
            extend = extend,
            invokeInit = invokeInit,
        )
    }

    fun loadSpiderFromClassLoader(
        className: String,
        classLoader: ClassLoader = parentClassLoader,
        context: Context? = null,
        extend: String = "",
        invokeInit: Boolean = true,
    ): Spider {
        val trimmedName = className.trim()
        require(trimmedName.isNotEmpty()) { "Spider className must not be blank" }

        val loadedClass = classLoader.loadClass(trimmedName)
        require(Spider::class.java.isAssignableFrom(loadedClass)) {
            "Class '$trimmedName' does not extend ${Spider::class.java.name}"
        }

        val instance = loadedClass.getDeclaredConstructor().newInstance() as Spider
        if (invokeInit) {
            instance.init(context, extend)
        }
        return instance
    }

    companion object {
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

        private fun defaultDexClassLoaderFactory(
            jarFile: File,
            optimizedDir: File,
            parent: ClassLoader,
        ): ClassLoader = DexClassLoader(
            jarFile.absolutePath,
            optimizedDir.absolutePath,
            null,
            parent,
        )
    }
}
