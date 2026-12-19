package com.comics8.core.util

private val HEX_LOWER = charArrayOf(
    '0', '1', '2', '3', '4', '5', '6', '7',
    '8', '9', 'a', 'b', 'c', 'd', 'e', 'f',
)

internal fun ByteArray.toHexLower(): String {
    val chars = CharArray(size * 2)
    for (i in indices) {
        val v = this[i].toInt() and 0xFF
        chars[i * 2] = HEX_LOWER[v ushr 4]
        chars[i * 2 + 1] = HEX_LOWER[v and 0x0F]
    }
    return String(chars)
}
