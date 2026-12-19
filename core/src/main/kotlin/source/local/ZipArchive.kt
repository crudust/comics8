package com.comics8.core.source.local

import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.util.Enumeration
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

class ZipArchive(file: File) : ComicArchive {
    private val zip = ZipFile(file)
    private val images: List<String> by lazy { listImageEntries() }

    override fun imageEntries(): List<String> = images

    override fun firstImageEntry(): String? = images.firstOrNull()

    override fun open(entryName: String): InputStream {
        val normalized = normalizeZipEntry(entryName)
        val entry = findEntry(normalized, entryName)
            ?: throw IllegalArgumentException("missing zip entry: $entryName")
        val size = entry.size
        if (size > MAX_ENTRY_BYTES) {
            throw IllegalArgumentException("zip entry too large: ${entry.name} ($size bytes)")
        }
        // Always cap actual bytes: DEFLATED entries can inflate past a lying CEN size.
        return CappedInputStream(zip.getInputStream(entry), MAX_ENTRY_BYTES)
    }

    override fun close() {
        zip.close()
    }

    private fun listImageEntries(): List<String> =
        collectImageEntryNames(
            entries = zip.entries(),
            isDirectory = { it.isDirectory },
            nameOf = { it.name },
        )

    private fun findEntry(normalized: String, requested: String): ZipEntry? =
        findZipEntry(
            requested = requested,
            normalized = normalized,
            lookupByName = { zip.getEntry(it) },
            entries = { zip.entries() },
            isDirectory = { it.isDirectory },
            nameOf = { it.name },
        )

    internal class CappedInputStream(
        inner: InputStream,
        private val maxBytes: Long,
    ) : FilterInputStream(inner) {
        private var seen = 0L

        override fun read(): Int {
            val b = super.read()
            if (b >= 0) account(1)
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) account(n.toLong())
            return n
        }

        override fun skip(n: Long): Long {
            if (n <= 0L) return 0L
            val buf = ByteArray(minOf(n, 8192L).toInt())
            var skipped = 0L
            while (skipped < n) {
                val r = read(buf, 0, minOf(buf.size.toLong(), n - skipped).toInt())
                if (r < 0) break
                skipped += r
            }
            return skipped
        }

        private fun account(n: Long) {
            seen += n
            if (seen > maxBytes) {
                throw IllegalArgumentException("zip entry exceeds $maxBytes bytes")
            }
        }
    }

    companion object {
        const val MAX_ENTRY_BYTES: Long = 75L * 1024 * 1024

        fun normalizeZipEntry(name: String): String {
            val n = name.replace('\\', '/').trimStart('/')
            require(n.isNotEmpty() && n.split('/').none { it == ".." }) { "illegal zip entry: $name" }
            return n
        }

        internal fun tryNormalizeZipEntry(name: String): String? =
            try {
                normalizeZipEntry(name)
            } catch (_: IllegalArgumentException) {
                null
            }

        internal fun <E> collectImageEntryNames(
            entries: Enumeration<out E>,
            isDirectory: (E) -> Boolean,
            nameOf: (E) -> String,
        ): List<String> {
            val names = ArrayList<String>()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (isDirectory(entry)) continue
                val normalized = tryNormalizeZipEntry(nameOf(entry)) ?: continue
                if (!ZipImageNames.isImageEntry(normalized)) continue
                names += normalized
            }
            names.sortWith(NaturalSort)
            return names
        }

        internal fun <E> findZipEntry(
            requested: String,
            normalized: String,
            lookupByName: (String) -> E?,
            entries: () -> Enumeration<out E>,
            isDirectory: (E) -> Boolean,
            nameOf: (E) -> String,
        ): E? {
            lookupByName(requested)?.let { return it }
            lookupByName(normalized)?.let { return it }
            val enumeration = entries()
            while (enumeration.hasMoreElements()) {
                val entry = enumeration.nextElement()
                if (isDirectory(entry)) continue
                val raw = nameOf(entry)
                val candidate = tryNormalizeZipEntry(raw) ?: raw
                if (candidate == normalized || candidate == requested) return entry
            }
            return null
        }
    }
}
