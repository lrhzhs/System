package dev.cascade.launcher.data

import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Finished icons as small files in the app's cache folder, so a fresh start doesn't have to draw
 * every icon again. Names are hashes. Files older than [maxAgeMs] don't count: a phone-wide icon
 * theme changes icons without telling anyone, so a stale one must not stay forever. Anything that goes wrong just means "not cached":
 * Android may empty the folder at any time.
 */
internal class IconDiskCache(private val dir: File, private val maxAgeMs: Long = 7 * 24 * 60 * 60_000L) {

    fun get(key: String): ByteArray? = try {
        file(key).takeIf { it.isFile && System.currentTimeMillis() - it.lastModified() <= maxAgeMs }?.readBytes()?.takeIf { it.isNotEmpty() }
    } catch (_: IOException) {
        null
    }

    fun put(key: String, bytes: ByteArray) {
        try {
            if (!dir.isDirectory && !dir.mkdirs()) return
            // Written aside first: a crash must not leave half an icon behind.
            val part = File.createTempFile("new", null, dir)
            part.writeBytes(bytes)
            if (!part.renameTo(file(key))) part.delete()
        } catch (_: IOException) {
            // Storage full or folder gone: the icon is simply drawn again next time.
        }
    }

    /** Removes the oldest files beyond [maxFiles] (left over from other looks and old app versions). */
    fun trim(maxFiles: Int) {
        val files = dir.listFiles() ?: return
        if (files.size <= maxFiles) return
        files.map { it to it.lastModified() }.sortedByDescending { it.second }.drop(maxFiles).forEach { it.first.delete() }
    }

    private fun file(key: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        return File(dir, hash.take(16).joinToString("") { "%02x".format(it) })
    }
}
