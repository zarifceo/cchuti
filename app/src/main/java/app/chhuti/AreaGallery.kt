package app.chhuti

import android.graphics.BitmapFactory
import android.text.Html
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.net.HttpURLConnection
import java.net.URL

internal data class AreaPhoto(val title: String, val thumbnail: String, val source: String,
    val artist: String, val license: String, val licenseUrl: String)

internal suspend fun areaPhotos(place: Place): List<AreaPhoto> {
    val result = fetchData("https://commons.wikimedia.org/w/api.php?action=query&generator=geosearch&ggsnamespace=6" +
        "&ggscoord=${place.lat}%7C${place.lon}&ggsradius=300&ggslimit=8&prop=imageinfo&iiprop=url%7Cextmetadata%7Cmime" +
        "&iiextmetadatafilter=Artist%7CLicenseShortName%7CLicenseUrl%7CAttribution&iiurlwidth=600&format=json&formatversion=2")
    if ("error" in result) throw java.io.IOException()
    val pages = (result["query"] as? JsonObject)?.get("pages") as? JsonArray ?: return emptyList()
    return pages.mapNotNull { page ->
        val info = (page.jsonObject["imageinfo"] as? JsonArray)?.firstOrNull()?.jsonObject ?: return@mapNotNull null
        if (info.valueOfField("mime") != "image/jpeg") return@mapNotNull null
        val metadata = info["extmetadata"] as? JsonObject ?: return@mapNotNull null
        fun meta(key: String) = (metadata[key] as? JsonObject)?.valueOfField("value").orEmpty()
        val author = meta("Attribution").ifBlank { meta("Artist") }
        val license = meta("LicenseShortName")
        val rights = meta("LicenseUrl")
        if (author.isBlank() || !(license.startsWith("CC BY") || license.startsWith("CC0")) ||
            !rights.startsWith("https://creativecommons.org/")) return@mapNotNull null
        val image = info.valueOfField("thumburl")
        val source = info.valueOfField("descriptionurl")
        if (!source.startsWith("https://commons.wikimedia.org/") ||
            !(image.startsWith("https://thumb.wikimedia.org/") || image.startsWith("https://upload.wikimedia.org/"))) return@mapNotNull null
        AreaPhoto(page.jsonObject.valueOfField("title").removePrefix("File:"),image,source,author,license,rights)
    }.take(5)
}

internal suspend fun photoBytes(url: String): ByteArray = withContext(Dispatchers.IO) {
    val conn = URL(url).openConnection() as HttpURLConnection
    try {
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 6000
        conn.readTimeout = 10000
        conn.setRequestProperty("User-Agent","Chhuti/3.2 (https://github.com/zarifceo/cchuti)")
        if (conn.responseCode != 200 || conn.contentType?.startsWith("image/") != true) throw java.io.IOException()
        conn.inputStream.use { it.readBytes() }
    } finally { conn.disconnect() }
}

@Composable
internal fun AreaGallery(place: Place) {
    var photos by remember { mutableStateOf<List<AreaPhoto>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var index by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    if (photos.isNullOrEmpty()) {
        Caption("Search Wikimedia Commons within 300 m. These photos show the area and may depict other landmarks.")
        OutlinedButton({
            busy = true
            scope.launch {
                try { photos = areaPhotos(place) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { photos = emptyList() }
                finally { busy = false }
            }
        },enabled = !busy,modifier = Modifier.fillMaxWidth()) { Text(if (busy) "Looking for photos…" else "Load area photos") }
        if (photos != null) Caption("No area photos available. Try Google Maps below.")
    }
    photos?.getOrNull(index)?.let { item ->
        key(item) {
            var failed by remember { mutableStateOf(false) }
            val bitmap by produceState<android.graphics.Bitmap?>(null) {
                try {
                    val bytes = photoBytes(item.thumbnail)
                    value = withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(bytes,0,bytes.size) }
                    failed = value == null
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { failed = true }
            }
            Caption("AREA PHOTOS   ·   WIKIMEDIA COMMONS",pine)
            bitmap?.let { Image(it.asImageBitmap(),item.title,Modifier.fillMaxWidth().height(210.dp).clip(rounded)) }
                ?: if (failed) Caption("Photo unavailable.") else LinearProgressIndicator()
            SourceLink(item.title,item.source)
            Caption(Html.fromHtml(item.artist,Html.FROM_HTML_MODE_COMPACT).toString())
            SourceLink(item.license,item.licenseUrl)
        }
        ChoiceIndex(photos.orEmpty().indices.map { "Photo ${it+1}" },index) { index = it }
    }
}
