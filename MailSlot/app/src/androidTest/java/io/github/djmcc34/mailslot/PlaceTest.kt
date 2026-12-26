package io.github.djmcc34.mailslot

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Runs on the phone, as it uses Android's own reader for pictures. */
@RunWith(AndroidJUnit4::class)
class PlaceTest {
    private fun picture(place: Boolean) = File.createTempFile("place", ".jpg", InstrumentationRegistry.getInstrumentation().targetContext.cacheDir).apply {
        deleteOnExit()
        outputStream().use { Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }
        ExifInterface(this).run {
            setAttribute(ExifInterface.TAG_ORIENTATION, "6")
            if (place) {
                setAttribute(ExifInterface.TAG_GPS_LATITUDE, "12/1,34/1,56/1")
                setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
                setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "65/1,43/1,21/1")
                setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "E")
            }
            saveAttributes()
        }
    }

    @Test
    fun thePlaceGoesAndThePictureStays() {
        val f = picture(place = true)
        assertTrue(ExifInterface(f).getLatLong(FloatArray(2)))
        val before = BitmapFactory.decodeFile(f.path)
        assertFalse(keepsPlace(f, "a.jpg"))
        assertFalse(ExifInterface(f).getLatLong(FloatArray(2)))
        assertEquals("6", ExifInterface(f).getAttribute(ExifInterface.TAG_ORIENTATION))
        assertTrue(before.sameAs(BitmapFactory.decodeFile(f.path)))
    }

    @Test
    fun otherFilesAreLeftAlone() {
        val f = picture(place = false)
        val before = f.readBytes()
        for (name in listOf("a.jpg", "a.txt")) assertFalse(keepsPlace(f, name))
        assertArrayEquals(before, f.readBytes())
        f.writeText("neither a picture nor a video")
        for (name in listOf("a.jpg", "a.heic", "a.mp4")) assertFalse(keepsPlace(f, name))
        assertEquals("neither a picture nor a video", f.readText())
    }
}
