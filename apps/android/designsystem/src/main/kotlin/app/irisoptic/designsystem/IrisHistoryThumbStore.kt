package app.irisoptic.designsystem

import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest

/** Stores JPEG frames in an app-private directory. Persist only the reference returned by [write]. */
class IrisHistoryThumbStore(directory: File) {
    private val root = directory.canonicalFile

    /** Include config ID, site key, item ID, line key, episode key and checkpoint ID in that order. */
    fun referenceFor(vararg keyParts: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val length = ByteBuffer.allocate(Int.SIZE_BYTES)
        keyParts.forEach { part ->
            val bytes = part.toByteArray(Charsets.UTF_8)
            length.putInt(0, bytes.size)
            digest.update(length.array())
            digest.update(bytes)
        }
        val hex = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return "$hex.jpg"
    }

    fun write(jpeg: ByteArray, vararg keyParts: String): String {
        val reference = referenceFor(*keyParts)
        val file = resolve(reference)
        if (!root.mkdirs() && !root.isDirectory) throw IOException("Cannot create history thumbnail directory")
        val staged = File.createTempFile("iris-thumb-", ".tmp", root)
        try {
            staged.writeBytes(jpeg)
            if (!staged.renameTo(file)) throw IOException("Cannot publish history thumbnail")
            return reference
        } finally {
            staged.delete()
        }
    }

    fun read(reference: String): ByteArray? = resolve(reference).takeIf(File::isFile)?.readBytes()

    fun delete(reference: String): Boolean = resolve(reference).delete()

    private fun resolve(reference: String): File {
        require(referencePattern.matches(reference)) { "Invalid history thumbnail reference" }
        val file = File(root, reference)
        require(file.canonicalFile == file) { "Invalid history thumbnail path" }
        return file
    }

    private companion object {
        val referencePattern = Regex("[0-9a-f]{64}\\.jpg")
    }
}
