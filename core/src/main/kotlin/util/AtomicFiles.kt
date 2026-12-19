package com.comics8.core.util

import java.io.File
import java.io.FileOutputStream
import java.nio.charset.Charset
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Shared atomic file write helpers using a unique sibling temporary file followed by
 * `Files.move(..., ATOMIC_MOVE, REPLACE_EXISTING)` (with non-atomic `REPLACE_EXISTING` fallback).
 * Never deletes the existing target file prior to moving.
 */
object AtomicFiles {
    fun writeAtomic(
        file: File,
        bytes: ByteArray,
        ownerOnly: Boolean = false,
        sync: Boolean = false,
    ) {
        val parent = file.parentFile ?: File(".")
        if (!parent.exists()) {
            parent.mkdirs()
        }
        val tmp = File.createTempFile(".${file.name}.", ".part", parent)
        try {
            if (ownerOnly) {
                applyOwnerOnlyPermissions(tmp)
            }
            if (sync) {
                FileOutputStream(tmp).use { out ->
                    out.write(bytes)
                    out.fd.sync()
                }
            } else {
                tmp.writeBytes(bytes)
            }
            moveReplacing(tmp, file)
            if (ownerOnly) {
                applyOwnerOnlyPermissions(file)
            }
        } finally {
            if (tmp.exists()) {
                tmp.delete()
            }
        }
    }

    fun writeAtomic(
        file: File,
        content: String,
        charset: Charset = Charsets.UTF_8,
        ownerOnly: Boolean = false,
        sync: Boolean = false,
    ) {
        writeAtomic(
            file = file,
            bytes = content.toByteArray(charset),
            ownerOnly = ownerOnly,
            sync = sync,
        )
    }

    fun moveReplacing(source: File, destination: File) {
        try {
            Files.move(
                source.toPath(),
                destination.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(
                source.toPath(),
                destination.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
        }
    }

    private fun applyOwnerOnlyPermissions(file: File) {
        file.setReadable(false, false)
        file.setWritable(false, false)
        file.setReadable(true, true)
        file.setWritable(true, true)
    }
}
