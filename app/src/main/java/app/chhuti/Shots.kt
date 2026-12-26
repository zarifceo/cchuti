package app.chhuti

import android.content.ContentResolver
import android.graphics.*
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

/** A photo ready to be sent: upright, small, and without anything the camera wrote about where and when. */
internal class Shot(val jpeg: ByteArray, val width: Int, val height: Int, val id: String = UUID.randomUUID().toString())

/** The chosen file isn't a picture this phone can read. */
internal class UnreadablePhoto(cause: Throwable? = null) : Exception("Unreadable photo", cause)

internal const val SHOT_SIDE = 1600
internal const val SHOT_BYTES = 450 * 1024

internal fun fitted(width: Int, height: Int, side: Int): Pair<Int, Int> {
    val scale = (side.toDouble() / max(width, height)).coerceAtMost(1.0)
    return (width * scale).roundToInt().coerceAtLeast(1) to (height * scale).roundToInt().coerceAtLeast(1)
}

/** Reads what the photo picker returned. Only the pixels are kept, so the place and time in the original stay on the phone. */
internal suspend fun shot(files: ContentResolver, photo: Uri, side: Int = SHOT_SIDE): Shot = withContext(Dispatchers.Default) {
    try {
        val picture = if (Build.VERSION.SDK_INT >= 28) decoded(files, photo, side) else decodedBefore28(files, photo, side)
        picture.asShot()
    } catch (e: OutOfMemoryError) { throw UnreadablePhoto(e) }
    catch (e: IOException) { throw UnreadablePhoto(e) }
    catch (e: IllegalArgumentException) { throw UnreadablePhoto(e) }
    catch (e: SecurityException) { throw UnreadablePhoto(e) }
}

/** Turns the picture upright by itself. */
@androidx.annotation.RequiresApi(28)
private fun decoded(files: ContentResolver, photo: Uri, side: Int): Bitmap =
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(files, photo)) { decoder, info, _ ->
        val (width, height) = fitted(info.size.width, info.size.height, side)
        decoder.setTargetSize(width, height)
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
    }

internal fun decodedBefore28(files: ContentResolver, photo: Uri, side: Int): Bitmap {
    fun <T> read(action: (java.io.InputStream) -> T): T = (files.openInputStream(photo) ?: throw UnreadablePhoto()).use(action)
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    read { BitmapFactory.decodeStream(it, null, size) }
    if (size.outWidth <= 0 || size.outHeight <= 0) throw UnreadablePhoto()
    var step = 1
    while (max(size.outWidth, size.outHeight) / (step * 2) >= side) step *= 2
    val rough = read { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = step }) } ?: throw UnreadablePhoto()
    val turn = Matrix().apply {
        when (runCatching { read { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) } }.getOrDefault(1)) {
            2 -> postScale(-1f, 1f); 3 -> postRotate(180f); 4 -> postScale(1f, -1f)
            5 -> { postRotate(90f); postScale(-1f, 1f) }; 6 -> postRotate(90f)
            7 -> { postRotate(270f); postScale(-1f, 1f) }; 8 -> postRotate(270f)
        }
    }
    val (width, height) = fitted(rough.width, rough.height, side)
    turn.preScale(width / rough.width.toFloat(), height / rough.height.toFloat())
    return Bitmap.createBitmap(rough, 0, 0, rough.width, rough.height, turn, true)
}

/** Writes the pixels into a new file, with less detail and then smaller until it fits. */
internal fun Bitmap.asShot(most: Int = SHOT_BYTES): Shot {
    // JPEG has no transparency. Without this a transparent picture turns black.
    var picture = if (!hasAlpha()) this else createBitmap(width, height).also { Canvas(it).apply { drawColor(Color.WHITE); drawBitmap(this@asShot, 0f, 0f, null) } }
    while (true) {
        for (quality in intArrayOf(88, 80, 72, 62, 50)) {
            val out = ByteArrayOutputStream()
            if (!picture.compress(Bitmap.CompressFormat.JPEG, quality, out)) throw UnreadablePhoto()
            if (out.size() <= most) return Shot(out.toByteArray(), picture.width, picture.height)
        }
        if (max(picture.width, picture.height) < 64) throw UnreadablePhoto()
        picture = picture.scale((picture.width * 0.75).roundToInt().coerceAtLeast(1), (picture.height * 0.75).roundToInt().coerceAtLeast(1))
    }
}
