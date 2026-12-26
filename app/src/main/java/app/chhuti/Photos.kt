package app.chhuti

import java.io.File
import java.security.MessageDigest
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.IOException
import java.util.Locale

/** A freely licensed photo with everything its licence asks us to show. */
internal data class AreaPhoto(val title: String, val thumbnail: String, val source: String, val artist: String, val license: String, val licenseUrl: String)

internal fun commonsPhotos(result: JsonObject): List<AreaPhoto> {
    if ("error" in result) throw IOException("Photo search refused")
    val pages = (result["query"] as? JsonObject)?.get("pages") as? JsonArray ?: return emptyList()
    return pages.objects().mapNotNull { page ->
        val info = (page["imageinfo"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return@mapNotNull null
        if (info.valueOfField("mime") != "image/jpeg") return@mapNotNull null
        val metadata = info["extmetadata"] as? JsonObject ?: return@mapNotNull null
        fun meta(key: String) = (metadata[key] as? JsonObject)?.valueOfField("value").orEmpty()
        val author = meta("Attribution").ifBlank { meta("Artist") }
        val license = meta("LicenseShortName")
        val rights = meta("LicenseUrl")
        if (author.isBlank() || !(license.startsWith("CC BY") || license.startsWith("CC0")) || "NC" in license || "ND" in license ||
            !(rights.startsWith("https://creativecommons.org/") || rights.startsWith("http://creativecommons.org/"))) return@mapNotNull null
        val image = info.valueOfField("thumburl")
        val source = info.valueOfField("descriptionurl")
        if (!source.startsWith("https://commons.wikimedia.org/") ||
            !(image.startsWith("https://thumb.wikimedia.org/") || image.startsWith("https://upload.wikimedia.org/"))) return@mapNotNull null
        AreaPhoto(page.valueOfField("title").removePrefix("File:").substringBeforeLast('.'), image, source, author, license, rights.replace("http://", "https://"))
    }.take(6)
}

/** Photos taken within 300 m. They show the area and not always the place itself. */
internal suspend fun areaPhotos(place: Place, fetch: Fetch): List<AreaPhoto> = commonsPhotos(fetch(
    "https://commons.wikimedia.org/w/api.php?action=query&generator=geosearch&ggsnamespace=6" +
        "&ggscoord=%.5f%%7C%.5f&ggsradius=300&ggslimit=14&prop=imageinfo&iiprop=url%%7Cextmetadata%%7Cmime".format(Locale.ROOT, place.lat, place.lon) +
        "&iiextmetadatafilter=Artist%7CLicenseShortName%7CLicenseUrl%7CAttribution&iiurlwidth=640&format=json&formatversion=2"))

/** Pictures stay on the phone once seen, so a trip looks the same on a plane. The oldest leave first when [LIMIT] is reached. */
internal class PictureCache(private val folder: File, private val limit: Long = 160L shl 20) {
    private val lanes = Semaphore(6)
    private fun file(url: String) = File(folder, MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) })

    suspend fun bytes(url: String, load: suspend (String) -> ByteArray): ByteArray = withContext(Dispatchers.IO) {
        val file = file(url)
        if (file.exists()) runCatching { file.readBytes().also { file.setLastModified(System.currentTimeMillis()) } }.getOrNull()?.let { return@withContext it }
        lanes.withPermit {
            load(url).also { bytes ->
                runCatching {
                    folder.mkdirs()
                    val part = File.createTempFile("new", null, folder)
                    part.writeBytes(bytes)
                    if (!part.renameTo(file)) part.delete()
                    if (Random.nextInt(20) == 0) trim()
                }
            }
        }
    }

    fun trim() {
        val files = folder.listFiles().orEmpty().sortedByDescending { it.lastModified() }
        var kept = 0L
        files.forEach { kept += it.length(); if (kept > limit) it.delete() }
    }
}

/** Only free pictures from Wikimedia and this app's own storage are ever loaded. */
internal suspend fun photoBytes(url: String, fetch: suspend (String) -> ByteArray = ::allowedPhoto): ByteArray = try { fetch(url) } catch (e: IOException) {
    // Wikimedia serves the same small pictures from two addresses, and one may be busy while the other answers.
    if (url.startsWith(THUMBS)) fetch("https://upload.wikimedia.org/" + url.removePrefix(THUMBS)) else throw e
}
private const val THUMBS = "https://thumb.wikimedia.org/"
private suspend fun allowedPhoto(url: String): ByteArray = fetchBytes(url) { type, host -> type.startsWith("image/") && (host.endsWith(".wikimedia.org") || host == BuildConfig.PROJECT_URL.substringAfter("://").substringBefore('/').substringBefore(':')) }
