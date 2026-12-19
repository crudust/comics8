package com.comics8.shared.image

import coil3.asImage
import coil3.decode.DecodeResult
import coil3.request.Options
import com.comics8.core.source.local.ThumbSizing
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.Semaphore as JvmSemaphore
import kotlin.math.roundToInt

internal object MacNativeAvifBridge {
    @JvmStatic
    external fun nativeProbe(encoded: ByteArray): IntArray?

    @JvmStatic
    external fun nativeDecodeInto(
        encoded: ByteArray,
        targetWidth: Int,
        targetHeight: Int,
        dstAddr: Long,
        dstRowBytes: Int,
    ): Boolean
}

internal object MacNativeAvifDecoder {
    private val decodeSemaphore = Semaphore(3)
    private val thumbDecodeSemaphore = JvmSemaphore(2, true)

    val isAvailable: Boolean by lazy { loadLibrary() }

    private fun currentMacArch(): String? {
        val osName = System.getProperty("os.name").orEmpty().lowercase()
        if (!osName.contains("mac")) return null
        return when (System.getProperty("os.arch").orEmpty().lowercase()) {
            "aarch64", "arm64" -> "arm64"
            "x86_64", "amd64" -> "x64"
            else -> null
        }
    }

    private fun loadLibrary(): Boolean {
        val arch = currentMacArch() ?: return false
        val resourcePath = "/native/macos-$arch/libcomics8_avif.dylib"
        val bytes = MacNativeAvifDecoder::class.java.getResourceAsStream(resourcePath)?.use { it.readBytes() }
            ?: return false
        val hash12 = MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .take(6)
            .joinToString("") { "%02x".format(it) }
        val fileName = "libcomics8_avif-$arch-$hash12.dylib"

        val primaryDir = File(System.getProperty("user.home"), ".comics8/cache/native")
        val target = prepareNativeFile(primaryDir, fileName, bytes)
            ?: prepareNativeFile(File(System.getProperty("java.io.tmpdir"), "comics8-native"), fileName, bytes)
            ?: return false

        return runCatching {
            System.load(target.absolutePath)
            true
        }.getOrDefault(false)
    }

    private fun prepareNativeFile(dir: File, fileName: String, bytes: ByteArray): File? {
        return runCatching {
            dir.mkdirs()
            val target = File(dir, fileName)
            if (target.isFile && target.length() == bytes.size.toLong()) {
                return target
            }
            val tmp = File(dir, "$fileName.tmp.${UUID.randomUUID()}")
            try {
                tmp.writeBytes(bytes)
                try {
                    Files.move(
                        tmp.toPath(),
                        target.toPath(),
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            } finally {
                tmp.delete()
            }
            target
        }.getOrNull()
    }

    suspend fun decodeBitmap(bytes: ByteArray, options: Options): DecodeResult? {
        if (!isAvailable || bytes.isEmpty()) return null
        currentCoroutineContext().ensureActive()
        return decodeSemaphore.withPermit {
            currentCoroutineContext().ensureActive()
            val (bitmap, sampled) = decodeProbed(bytes) { srcW, srcH ->
                computeTargetBitmapSize(srcW, srcH, options)
            } ?: return@withPermit null
            DecodeResult(
                image = bitmap.asImage(shareable = true),
                isSampled = sampled,
            )
        }
    }

    suspend fun decodeImage(bytes: ByteArray, maxLongEdgePx: Int? = null): Image? {
        if (!isAvailable || bytes.isEmpty()) return null
        currentCoroutineContext().ensureActive()
        return decodeSemaphore.withPermit {
            currentCoroutineContext().ensureActive()
            val (bitmap, _) = decodeProbed(bytes) { srcW, srcH ->
                if (maxLongEdgePx != null && maxLongEdgePx > 0) {
                    val longEdge = maxOf(srcW, srcH)
                    if (longEdge <= maxLongEdgePx) {
                        srcW to srcH
                    } else {
                        val scale = maxLongEdgePx.toDouble() / longEdge
                        (srcW * scale).roundToInt().coerceAtLeast(1) to (srcH * scale).roundToInt().coerceAtLeast(1)
                    }
                } else {
                    srcW to srcH
                }
            } ?: return@withPermit null
            bitmap.use { Image.makeFromBitmap(it) }
        }
    }

    fun decodeImageForThumb(bytes: ByteArray, shortEdgePx: Int): Image? {
        if (!isAvailable || bytes.isEmpty()) return null
        thumbDecodeSemaphore.acquireUninterruptibly()
        val (bitmap, _) = try {
            decodeProbed(bytes) { srcW, srcH ->
                val plan = ThumbSizing.compute(srcW, srcH, shortEdgePx)
                val desiredScale = minOf(1.0, plan.targetWidth.toDouble() / plan.cropWidth)
                val longEdge = maxOf(srcW, srcH)
                val maxAllowedScale = if (longEdge > MAX_THUMB_AVIF_DECODE_EDGE_PX) {
                    MAX_THUMB_AVIF_DECODE_EDGE_PX.toDouble() / longEdge
                } else {
                    1.0
                }
                val scale = minOf(desiredScale, maxAllowedScale)
                if (scale >= 1.0) {
                    srcW to srcH
                } else {
                    (srcW * scale).roundToInt().coerceAtLeast(1) to (srcH * scale).roundToInt().coerceAtLeast(1)
                }
            }
        } finally {
            thumbDecodeSemaphore.release()
        } ?: return null
        return bitmap.use { Image.makeFromBitmap(it) }
    }

    private const val MAX_THUMB_AVIF_DECODE_EDGE_PX = 4096

    private inline fun decodeProbed(
        bytes: ByteArray,
        computeTarget: (srcW: Int, srcH: Int) -> Pair<Int, Int>,
    ): Pair<Bitmap, Boolean>? {
        val dims = MacNativeAvifBridge.nativeProbe(bytes) ?: return null
        val srcW = dims.getOrNull(0) ?: return null
        val srcH = dims.getOrNull(1) ?: return null
        if (srcW <= 0 || srcH <= 0) return null

        val (targetW, targetH) = computeTarget(srcW, srcH)
        val bitmap = decodeIntoBitmap(bytes, targetW, targetH) ?: return null
        return bitmap to (targetW < srcW || targetH < srcH)
    }

    private fun decodeIntoBitmap(bytes: ByteArray, targetW: Int, targetH: Int): Bitmap? {
        val info = ImageInfo(
            width = targetW,
            height = targetH,
            colorType = ColorType.BGRA_8888,
            alphaType = ColorAlphaType.PREMUL,
        )
        val bmp = Bitmap()
        if (!bmp.allocPixels(info)) {
            bmp.close()
            return null
        }
        return try {
            val ok = bmp.peekPixels()?.use { pixmap ->
                MacNativeAvifBridge.nativeDecodeInto(bytes, targetW, targetH, pixmap.addr, pixmap.rowBytes)
            } ?: false
            if (!ok) {
                bmp.close()
                return null
            }
            bmp.notifyPixelsChanged()
            bmp.setImmutable()
            bmp
        } catch (t: Throwable) {
            bmp.close()
            if (t is VirtualMachineError && t !is OutOfMemoryError) throw t
            null
        }
    }
}
