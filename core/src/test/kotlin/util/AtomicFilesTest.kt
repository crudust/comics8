package com.comics8.core.util

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class AtomicFilesTest {
    @Test
    fun writeAtomicCreatesAndReplacesWithoutLeavingTempFiles() {
        val dir = createTempDirectory("atomic-files").toFile()
        try {
            val target = File(dir, "nested/config.json")
            AtomicFiles.writeAtomic(target, """{"v":1}""")
            assertThat(target.readText(Charsets.UTF_8)).isEqualTo("""{"v":1}""")

            AtomicFiles.writeAtomic(target, """{"v":2}""", ownerOnly = true, sync = true)
            assertThat(target.readText(Charsets.UTF_8)).isEqualTo("""{"v":2}""")

            val leftovers = target.parentFile!!.listFiles().orEmpty().filter { it.name.endsWith(".part") }
            assertThat(leftovers).isEmpty()
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun toHexLowerMatchesStandardFormatting() {
        val bytes = byteArrayOf(0x00, 0x0a, 0x7f, 0x80.toByte(), 0xff.toByte())
        assertThat(bytes.toHexLower()).isEqualTo("000a7f80ff")
    }
}
