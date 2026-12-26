package app.chhuti

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.max

/**
 * One account's own pictures. Each is drawn anew in a sensible size when it comes in, which also leaves behind where it
 * was taken and with what. Nothing here is ever sent anywhere.
 */
internal class OwnPhotos(private val folder: File) {
    fun file(photo: DayPhoto) = File(folder, photo.id + ".jpg")

    /** Copies a picture in. It goes to [date], or when that is null to the day it was taken if [days] has it. */
    fun add(from: ContentResolver, uri: Uri, date: String?, days: List<String>): DayPhoto {
        fun open() = try { from.openInputStream(uri) } catch (e: SecurityException) { throw IOException(e) } ?: throw IOException("No picture")
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open().use { BitmapFactory.decodeStream(it, null, size) }
        if (size.outWidth <= 0) throw IOException("Not a picture")
        val exif = runCatching { open().use(::ExifInterface) }.getOrNull()
        val raw = open().use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample(max(size.outWidth, size.outHeight), EDGE) }) } ?: throw IOException("Not a picture")
        val scale = minOf(1f, EDGE / max(raw.width, raw.height).toFloat())
        val turn = when (exif?.getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) { ExifInterface.ORIENTATION_ROTATE_90 -> 90f; ExifInterface.ORIENTATION_ROTATE_180 -> 180f; ExifInterface.ORIENTATION_ROTATE_270 -> 270f; else -> 0f }
        val ready = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { setScale(scale, scale); postRotate(turn) }, true)
        val taken = exif?.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) ?: exif?.getAttribute(ExifInterface.TAG_DATETIME)
        val day = taken?.take(10)?.replace(':', '-')
        val photo = DayPhoto(UUID.randomUUID().toString(), date ?: day?.takeIf { it in days } ?: days.first(), System.currentTimeMillis())
        folder.mkdirs()
        val part = File(folder, photo.id + ".part")
        try {
            part.outputStream().use { if (!ready.compress(Bitmap.CompressFormat.JPEG, 86, it)) throw IOException("Could not write") }
            if (!part.renameTo(file(photo))) throw IOException("Could not write")
        } finally { part.delete() }
        return photo
    }

    /** A removed picture can be brought back for a while, so its file leaves later, with [sweep]. */
    fun release(photo: DayPhoto) { file(photo).setLastModified(System.currentTimeMillis()) }

    /** Deletes files that no trip of this account knows any more, not even a deleted one that can still come back. */
    fun sweep(state: AppState, now: Long = System.currentTimeMillis()) {
        val used = (state.trips + state.deleted.map { it.trip }).flatMap { it.photos }.map { it.id }.toSet()
        folder.listFiles().orEmpty().forEach { if (it.nameWithoutExtension !in used && it.lastModified() < now - 3_600_000) it.delete() }
    }

    fun moveTo(other: File) {
        if (other == folder) return
        val files = folder.listFiles().orEmpty()
        if (files.isNotEmpty()) other.mkdirs()
        files.forEach { file -> if (!file.renameTo(File(other, file.name))) { file.copyTo(File(other, file.name), overwrite = true); file.delete() } }
    }

    companion object {
        const val EDGE = 1600
        const val MOST = 300
        fun sample(edge: Int, wanted: Int): Int { var step = 1; while (edge / (step * 2) >= wanted) step *= 2; return step }
    }
}
