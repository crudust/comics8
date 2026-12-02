package com.comics8.core.image

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

class AvifDecoderTest {
    @Test
    fun detectsAndDecodesAvifSample() {
        val testFile = File("/tmp/test_001.avif")
        if (!testFile.exists()) return

        val bytes = testFile.readBytes()
        assertThat(AvifDecoder.isAvif(bytes)).isTrue()

        val decoded = AvifDecoder.decode(bytes)
        assertThat(decoded).isNotNull()
        assertThat(decoded!!.width).isEqualTo(2036)
        assertThat(decoded.height).isEqualTo(2880)
        assertThat(decoded.argbPixels.size).isEqualTo(2036 * 2880)
    }

    @Test
    fun returnsNullForNonAvifAcrossBufferAndScopedApis() = runBlocking {
        val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        assertThat(AvifDecoder.isAvif(pngBytes)).isFalse()
        assertThat(AvifDecoder.decode(pngBytes)).isNull()
        assertThat(AvifDecoder.decodeBuffer(pngBytes)).isNull()
        assertThat(AvifDecoder.withDecodedBuffer(pngBytes) { it }).isNull()
    }

    @Test
    fun isOutOfMemoryFailureDetectsDirectAndWrappedCauses() {
        val oom = OutOfMemoryError("Java heap space")
        val wrapped = ImageDecodeOutOfMemoryException("decode failed", oom)
        val nested = IllegalStateException("outer", wrapped)

        assertThat(oom.isOutOfMemoryFailure()).isTrue()
        assertThat(wrapped.isOutOfMemoryFailure()).isTrue()
        assertThat(nested.isOutOfMemoryFailure()).isTrue()
        assertThat(IllegalStateException("normal").isOutOfMemoryFailure()).isFalse()
        assertThat((null as Throwable?).isOutOfMemoryFailure()).isFalse()
    }

    @Test
    fun runWithOomRecoveryInvokesMemoryPressureAndRetriesOnce() {
        val pressureCalls = AtomicInteger(0)
        val attempts = AtomicInteger(0)
        AvifDecoder.onMemoryPressure = { pressureCalls.incrementAndGet() }
        try {
            val result = AvifDecoder.runWithOomRecovery(1234) {
                if (attempts.incrementAndGet() == 1) {
                    throw OutOfMemoryError("transient")
                }
                "ok"
            }
            assertThat(result).isEqualTo("ok")
            assertThat(attempts.get()).isEqualTo(2)
            assertThat(pressureCalls.get()).isEqualTo(1)
        } finally {
            AvifDecoder.onMemoryPressure = null
        }
    }

    @Test
    fun runWithOomRecoveryThrowsImageDecodeOutOfMemoryExceptionOnPersistentOom() {
        val pressureCalls = AtomicInteger(0)
        val attempts = AtomicInteger(0)
        AvifDecoder.onMemoryPressure = { pressureCalls.incrementAndGet() }
        try {
            val error = assertThrows(ImageDecodeOutOfMemoryException::class.java) {
                AvifDecoder.runWithOomRecovery(4096) {
                    attempts.incrementAndGet()
                    throw OutOfMemoryError("persistent")
                }
            }
            assertThat(error.isOutOfMemoryFailure()).isTrue()
            assertThat(error.cause).isInstanceOf(OutOfMemoryError::class.java)
            assertThat(attempts.get()).isEqualTo(2)
            assertThat(pressureCalls.get()).isEqualTo(1)
        } finally {
            AvifDecoder.onMemoryPressure = null
        }
    }
}
