package io.github.djmcc34.qrreader

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CodeTest {
    @Test
    fun readsACodeFromAFrameWithPaddedRows() {
        val text = "https://example.com/a?b=1"
        val code = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 300, 300)
        val stride = 672
        val frame = ByteArray(stride * 480) { 255.toByte() }
        for (y in 0 until 300) for (x in 0 until 300) {
            if (code.get(x, y)) frame[(y + 90) * stride + x + 170] = 0
        }
        assertEquals(text, readQr(frame, stride, 640, 480))
    }

    @Test
    fun blankFrameReadsNothing() = assertNull(readQr(ByteArray(640 * 480), 640, 640, 480))

    @Test
    fun onlyWebAddressesAreLinks() {
        assertEquals("https://Example.com/A", linkOf("HTTPS://Example.com/A"))
        assertEquals("http://a.b", linkOf(" http://a.b\n"))
        assertEquals("https://www.example.com", linkOf("www.example.com"))
        listOf(
            "hello", "https://", "see https://a.b", "javascript:alert(1)", "intent://x#Intent;end",
            "file:///sdcard/x", "tel:123", "WIFI:S:net;P:pw;;", "https://a.b/\u202Egpj.exe",
        ).forEach { assertNull(it, linkOf(it)) }
    }
}
