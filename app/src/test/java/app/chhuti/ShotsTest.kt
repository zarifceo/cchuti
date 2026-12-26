package app.chhuti

import android.graphics.*
import android.media.ExifInterface
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.random.Random

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShotsTest {
    private val app = ApplicationProvider.getApplicationContext<ChhutiApp>()
    private fun file(name: String, picture: Bitmap, format: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG) = File(app.cacheDir, name).also { f -> f.outputStream().use { picture.compress(format, 100, it) } }
    private fun read(shot: Snap) = BitmapFactory.decodeByteArray(shot.jpeg, 0, shot.jpeg.size)
    private fun near(expected: Int, actual: Int) = listOf(Color.red(expected) - Color.red(actual), Color.green(expected) - Color.green(actual), Color.blue(expected) - Color.blue(actual)).all { kotlin.math.abs(it) < 40 }

    /** Left half red, right half blue, taken with the camera on its side. */
    private fun sideways(): File = file("side.jpg", Bitmap.createBitmap(2400, 1200, Bitmap.Config.ARGB_8888).also {
        Canvas(it).apply { drawColor(Color.BLUE); drawRect(0f, 0f, 1200f, 1200f, Paint().apply { color = Color.RED }) }
    }).also { f ->
        ExifInterface(f.path).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, "6"); setAttribute(ExifInterface.TAG_GPS_LATITUDE, "8/1,1/1,0/1"); setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N")
            setAttribute(ExifInterface.TAG_MODEL, "SECRETCAMERA"); setAttribute(ExifInterface.TAG_DATETIME, "2027:02:08 09:00:00"); saveAttributes()
        }
        assertTrue("SECRETCAMERA" in f.readBytes().decodeToString())
    }

    private fun check(shot: Snap) {
        assertEquals(800 to 1600, shot.width to shot.height)
        val picture = read(shot)
        assertEquals(800 to 1600, picture.width to picture.height)
        assertTrue("turned upright", near(Color.RED, picture.getPixel(400, 200)) && near(Color.BLUE, picture.getPixel(400, 1400)))
        assertTrue(shot.jpeg.size <= SHOT_BYTES)
        val raw = shot.jpeg.toString(Charsets.ISO_8859_1)
        for (word in listOf("SECRETCAMERA", "Exif", "2027")) assertFalse(word, word in raw)
    }

    @Test fun photosComeOutUprightSmallAndWithoutPlaceOrTime() = runBlocking<Unit> { check(shot(app.contentResolver, Uri.fromFile(sideways()))) }
    @Test fun olderPhonesDoTheSame() { check(decodedBefore28(app.contentResolver, Uri.fromFile(sideways()), SHOT_SIDE).asShot()) }

    @Test fun aNoisyPhotoStillFits() {
        val random = Random(1)
        val noise = Bitmap.createBitmap(IntArray(1600 * 1600) { random.nextInt() or (0xff shl 24) }, 1600, 1600, Bitmap.Config.ARGB_8888)
        val shot = noise.asShot()
        assertTrue("${shot.jpeg.size}", shot.jpeg.size <= SHOT_BYTES)
        assertEquals(shot.width, read(shot).width)
    }

    @Test fun transparencyTurnsWhiteAndSmallPicturesStayTheirSize() = runBlocking<Unit> {
        val png = file("clear.png", Bitmap.createBitmap(90, 60, Bitmap.Config.ARGB_8888), Bitmap.CompressFormat.PNG)
        val shot = shot(app.contentResolver, Uri.fromFile(png))
        assertEquals(90 to 60, shot.width to shot.height)
        assertTrue(near(Color.WHITE, read(shot).getPixel(40, 30)))
    }

    @Test fun somethingElseIsRefusedCalmly() {
        val text = File(app.cacheDir, "notes.jpg").apply { writeText("not a picture") }
        for (uri in listOf(Uri.fromFile(text), Uri.fromFile(File("/nowhere.jpg")))) assertThrows(UnreadablePhoto::class.java) { runBlocking { shot(app.contentResolver, uri) } }
        assertEquals(1600 to 1, fitted(100_000, 3, 1600))
    }
}
