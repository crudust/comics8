package com.comics8.core.image

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.glavo.avif.AvifImage
import org.glavo.avif.AvifImageReaderFactory
import org.glavo.avif.AvifPixelFormat
import java.nio.IntBuffer
import java.util.Collections
import java.util.IdentityHashMap

class ImageDecodeOutOfMemoryException(
    message: String,
    cause: OutOfMemoryError,
) : RuntimeException(message, cause)

fun Throwable?.isOutOfMemoryFailure(): Boolean {
    if (this == null) return false
    val visited = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
    var current: Throwable? = this
    var depth = 0
    while (current != null && depth < 32 && visited.add(current)) {
        if (current is OutOfMemoryError || current is ImageDecodeOutOfMemoryException) {
            return true
        }
        current = current.cause
        depth++
    }
    return false
}

data class DecodedAvif(
    val width: Int,
    val height: Int,
    val argbPixels: IntArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DecodedAvif) return false
        return width == other.width && height == other.height && argbPixels.contentEquals(other.argbPixels)
    }

    override fun hashCode(): Int {
        var result = width
        result = 31 * result + height
        result = 31 * result + argbPixels.contentHashCode()
        return result
    }
}

data class DecodedAvifBuffer(
    val width: Int,
    val height: Int,
    val argbPixels: IntBuffer,
)

object AvifDecoder {
    private val READER_FACTORY = AvifImageReaderFactory.DEFAULT.withOutputPixelFormat(AvifPixelFormat.ARGB_8888)
    private val decodeSemaphore = Semaphore(1)

    @Volatile
    var onMemoryPressure: (() -> Unit)? = null

    fun isAvif(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        val isFtyp = bytes[4] == 0x66.toByte() && bytes[5] == 0x74.toByte() &&
            bytes[6] == 0x79.toByte() && bytes[7] == 0x70.toByte()
        if (!isFtyp) return false
        val limit = minOf(bytes.size, 64)
        val header = String(bytes, 8, limit - 8, Charsets.US_ASCII)
        return "avif" in header || "avis" in header || "mif1" in header
    }

    internal inline fun <T> runWithOomRecovery(
        inputSizeBytes: Int,
        attemptBlock: () -> T,
    ): T {
        var lastOom: OutOfMemoryError? = null
        for (attempt in 0..1) {
            try {
                return attemptBlock()
            } catch (oom: OutOfMemoryError) {
                lastOom = oom
                System.err.println(
                    "AvifDecoder.decode OOM on attempt ${attempt + 1} ($inputSizeBytes bytes): ${oom.message}",
                )
                if (attempt == 0) {
                    runCatching { onMemoryPressure?.invoke() }
                }
            }
        }
        throw ImageDecodeOutOfMemoryException(
            "Out of memory decoding AVIF ($inputSizeBytes bytes)",
            lastOom ?: OutOfMemoryError(),
        )
    }

    private fun readFrameBuffer(bytes: ByteArray): DecodedAvifBuffer? = try {
        val image = AvifImage.read(bytes, READER_FACTORY)
        val frame = image.firstFrame()
        val w = frame.width()
        val h = frame.height()
        val pixels = frame.intPixelBuffer()
        require(w > 0 && h > 0 && pixels.remaining() == w * h) {
            "Invalid frame dimensions or pixel buffer"
        }
        DecodedAvifBuffer(w, h, pixels)
    } catch (e: Throwable) {
        if (e is CancellationException || e is OutOfMemoryError) throw e
        if (e is VirtualMachineError) throw e
        if (isAvif(bytes)) {
            System.err.println("AvifDecoder.decode failed (${bytes.size} bytes): ${e.javaClass.simpleName}: ${e.message}")
        }
        null
    }

    fun decodeBuffer(bytes: ByteArray): DecodedAvifBuffer? =
        runWithOomRecovery(bytes.size) { readFrameBuffer(bytes) }

    suspend fun <T> withDecodedBuffer(
        bytes: ByteArray,
        block: (DecodedAvifBuffer) -> T,
    ): T? {
        currentCoroutineContext().ensureActive()
        return decodeSemaphore.withPermit {
            currentCoroutineContext().ensureActive()
            runWithOomRecovery(bytes.size) {
                val decoded = readFrameBuffer(bytes) ?: return@runWithOomRecovery null
                block(decoded)
            }
        }
    }

    fun decode(bytes: ByteArray): DecodedAvif? {
        val decoded = decodeBuffer(bytes) ?: return null
        val pixels = IntArray(decoded.width * decoded.height)
        decoded.argbPixels.slice().get(pixels)
        return DecodedAvif(decoded.width, decoded.height, pixels)
    }
}
