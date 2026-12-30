package io.github.djmcc34.qrreader

import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

/** The text of the QR code in a camera frame's brightness plane, or null if none can be read. */
fun readQr(y: ByteArray, rowStride: Int, width: Int, height: Int): String? = try {
    val source = PlanarYUVLuminanceSource(y, rowStride, height, 0, 0, width, height, false)
    QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text
} catch (e: Exception) {
    null // no code in this frame, or a broken one: a stranger's picture must not crash us
}

/** The web address OK may open, or null. Nothing but http and https is ever launched. */
fun linkOf(text: String): String? {
    val t = text.trim()
    // Format characters can reverse the text on screen and disguise an address.
    if (t.any { it.isWhitespace() || it.isISOControl() || it.category == CharCategory.FORMAT }) return null
    val scheme = Regex("(?i)^https?://").find(t)?.value
    return when {
        // Android matches schemes by exact case, and QR codes often use capitals.
        scheme != null && t.length > scheme.length -> scheme.lowercase() + t.substring(scheme.length)
        t.startsWith("www.", ignoreCase = true) -> "https://$t"
        else -> null
    }
}
