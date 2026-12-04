package com.luncher.launcher.content

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Encoded sources, validated and decoded by UriContentArtwork before [keep] is called in its job. */
internal class ContentArtworkDiskCache(
    private val directory: () -> File,
    private val maxBytes: Long = 64L * 1024 * 1024,
) {
    // Guarded by writes, which also serializes mutations across adapter instances in this process.
    private var retained: Set<String>? = null

    /** Read-only even on a late outside worker. Atomic replacements make a racing read safe. */
    fun read(uri: String, stopped: () -> Boolean): ByteArray? {
        return try {
            if (stopped()) null else {
                val file = File(directory(), key(uri))
                if (file.length() !in 1..MAX_ENTRY_BYTES.toLong()) null else file.inputStream().use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(8_192)
                    while (true) {
                        if (stopped()) return null
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        if (output.size().toLong() + count > MAX_ENTRY_BYTES) return null
                        output.write(buffer, 0, count)
                    }
                    if (stopped()) null else output.toByteArray()
                }
            }
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    /** Null bytes touch a successful disk hit; only the waiting job may write, never its worker. */
    fun keep(uri: String, bytes: ByteArray?, stopped: () -> Boolean) {
        try {
            synchronized(writes) {
                if (stopped()) return
                val name = key(uri)
                if (retained?.contains(name) == false) return
                val root = directory()
                val target = File(root, name)
                if (bytes == null) {
                    if (!stopped()) target.setLastModified(System.currentTimeMillis())
                    return
                }
                if (bytes.isEmpty() || bytes.size > MAX_ENTRY_BYTES || bytes.size > maxBytes ||
                    (!root.isDirectory && !root.mkdirs()) || !makeRoom(root, bytes.size.toLong(), stopped)) return
                val temporary = File.createTempFile("$name-", ".tmp", root)
                try {
                    temporary.outputStream().use { output ->
                        var offset = 0
                        while (offset < bytes.size) {
                            if (stopped()) return
                            val count = minOf(8_192, bytes.size - offset)
                            output.write(bytes, offset, count)
                            offset += count
                        }
                    }
                    // Same directory, one rename: a reader never sees part of a source. Do not
                    // delete the previous target first if replacing it fails.
                    if (!stopped()) temporary.renameTo(target)
                } finally {
                    temporary.delete()
                }
            }
        } catch (_: IOException) {
            // A cache failure must not discard the image the job successfully fetched.
        } catch (_: RuntimeException) {
            // Includes refused access to cacheDir; artwork can still be shown without a cache.
        }
    }

    fun retain(uris: Set<String>, stopped: () -> Boolean) {
        try {
            val names = mutableSetOf<String>()
            for (uri in uris) {
                if (stopped()) return
                names += key(uri)
            }
            synchronized(writes) {
                if (stopped()) return
                retained = names
                val root = directory()
                for (file in root.listFiles() ?: return) {
                    if (stopped()) return
                    if (file.name !in names) file.delete()
                }
                makeRoom(root, 0, stopped)
            }
        } catch (_: IOException) {
            // Retention is best effort when storage is unavailable.
        } catch (_: RuntimeException) {
            // A refused cache must not break the catalog refresh.
        }
    }

    /** Oldest last successful use first; reserve the temporary file too, not just committed files. */
    private fun makeRoom(root: File, additional: Long, stopped: () -> Boolean): Boolean {
        val entries = mutableListOf<File>()
        var total = 0L
        for (file in root.listFiles() ?: return false) {
            if (stopped()) return false
            val size = file.length()
            if (!NAME.matches(file.name) || !file.isFile || size !in 1..MAX_ENTRY_BYTES.toLong()) {
                // Also collects temporary files left by a process that died before its rename.
                if (!file.delete()) return false
            } else {
                entries += file
                total += size
            }
        }
        entries.sortWith(compareBy<File> { it.lastModified() }.thenBy { it.name })
        for (file in entries) {
            if (stopped()) return false
            if (total + additional <= maxBytes) return true
            val size = file.length()
            if (!file.delete()) return false
            total -= size
        }
        return !stopped() && total + additional <= maxBytes
    }

    companion object {
        const val MAX_ENTRY_BYTES = 4 * 1024 * 1024
        private val NAME = Regex("[0-9a-f]{64}")
        private val writes = Any()

        private fun key(uri: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(uri.toByteArray(Charsets.UTF_8))
            val hex = "0123456789abcdef"
            return buildString(64) {
                for (byte in digest) {
                    val value = byte.toInt() and 0xff
                    append(hex[value ushr 4])
                    append(hex[value and 0xf])
                }
            }
        }
    }
}
