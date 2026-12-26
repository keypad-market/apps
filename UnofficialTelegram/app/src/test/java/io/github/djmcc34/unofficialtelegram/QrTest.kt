package io.github.djmcc34.unofficialtelegram

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** Reads our codes back with ZXing, which is used in tests only. */
class QrTest {
    private fun read(code: Array<BooleanArray>): String {
        val scale = 5
        val side = (code.size + 8) * scale
        val pixels = IntArray(side * side) { i ->
            if (code.getOrNull(i / side / scale - 4)?.getOrNull(i % side / scale - 4) == true) 0 else 0xFFFFFF
        }
        return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(side, side, pixels)))).text
    }

    @Test fun everyLengthCanBeRead() {
        for (length in 1..106) {
            val text = String(CharArray(length) { 'a' + it % 26 })
            assertEquals(text, read(qr(text)))
        }
    }

    @Test fun randomLoginLinksCanBeRead() {
        val random = Random(1)
        val letters = ('A'..'Z') + ('a'..'z') + ('0'..'9') + '-' + '_'
        repeat(500) {
            val link = "tg://login?token=" + String(CharArray(random.nextInt(30, 89)) { letters.random(random) })
            assertEquals(link, read(qr(link)))
        }
    }

    @Test fun tooLongIsRefused() {
        assertThrows(IllegalArgumentException::class.java) { qr("a".repeat(107)) }
    }
}
