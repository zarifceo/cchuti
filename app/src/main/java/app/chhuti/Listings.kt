package app.chhuti

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.net.URL
import java.net.HttpURLConnection
import java.net.URLEncoder

internal val LocalCloudAccount = staticCompositionLocalOf<Account?> { null }

internal fun String.webQuery() = URLEncoder.encode(this,"UTF-8")
internal fun Place.toursUrl() = "https://www.getyourguide.com/s/?q=" + name.webQuery()
internal fun Place.mapsUrl() = "https://www.google.com/maps/search/?api=1&query=" +
    "$name near $lat,$lon".webQuery()

internal fun JsonObject.valueOfField(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
private fun JsonObject.items(key: String) = (get(key) as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
private fun JsonObject.field(key: String) = (get(key) as? JsonObject)?.valueOfField("text").orEmpty()

@Composable
internal fun SourceLink(label: String, url: String) {
    val context = LocalContext.current
    if (url.startsWith("https://")) {
        Text(label, Modifier.clickable { context.openOfficialPage(url) }.padding(vertical = 6.dp),
            fontWeight = FontWeight.SemiBold,color = pine)
    } else if (label.isNotBlank()) Text(label)
}

@Composable
internal fun ListingButton(place: Place) {
    var show by remember { mutableStateOf(false) }
    OutlinedButton({ show = true }, Modifier.fillMaxWidth()) { Text("Photos, reviews & tickets") }
    if (!show) return
    val account = LocalCloudAccount.current
    val context = LocalContext.current
    var result by remember { mutableStateOf<JsonObject?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Sheet(place.name, { show = false }) {
        Caption(place.area)
        AreaGallery(place)
        if (account != null && result == null) {
            Caption("Look up this name and location with Google Maps. Check the matched address before relying on a listing.")
            Button({
                loading = true
                error = ""
                scope.launch {
                    try {
                        val user = requireNotNull(account.user)
                        result = account.api.listing(user.access,place)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = if (e is ServiceError && e.status == 429) "Daily lookup limit reached. Open Google Maps below."
                            else "No listing available here. Try Google Maps below."
                    } finally { loading = false }
                }
            },enabled = !loading, modifier = Modifier.fillMaxWidth()) {
                Text(if (loading) "Looking up listing…" else "Load Google Maps listing")
            }
            if (error.isNotBlank()) Caption(error,ChhutiRedDark)
        }
        result?.let { Listing(it) }
        Heading("Check before you go")
        OutlinedButton({ context.openOfficialPage(place.mapsUrl()) }, Modifier.fillMaxWidth()) {
            Text("Photos & reviews on Google Maps")
        }
        OutlinedButton({ context.openOfficialPage(place.toursUrl()) }, Modifier.fillMaxWidth()) {
            Text("Tours & tickets on GetYourGuide")
        }
        Caption("Check prices, dates and cancellation terms with the provider. Save confirmed bookings in Details → Add reservation.")
    }
}

@Composable
private fun Listing(data: JsonObject) {
    Caption("Google Maps · Possible match",pine)
    Heading(data.field("displayName"))
    Text(data.valueOfField("formattedAddress"))
    val rating = data.valueOfField("rating")
    if (rating.isNotBlank()) Text("★ $rating / 5   ·   ${data.valueOfField("userRatingCount")} ratings",fontWeight = FontWeight.Bold)
    val image = data["image"] as? JsonObject
    if (image != null) {
        val url = image.valueOfField("url")
        val photo by produceState<android.graphics.Bitmap?>(null,url) {
            value = withContext(Dispatchers.IO) {
                try {
                    val src = URL(url)
                    if (src.protocol != "https" || !src.host.endsWith(".googleusercontent.com")) return@withContext null
                    val conn = src.openConnection() as HttpURLConnection
                    try {
                        conn.instanceFollowRedirects = false
                        conn.connectTimeout = 6000
                        conn.readTimeout = 8000
                        conn.useCaches = false
                        conn.inputStream.use { BitmapFactory.decodeStream(it) }
                    } finally { conn.disconnect() }
                } catch (_: java.io.IOException) { null }
            }
        }
        photo?.let {
            Image(it.asImageBitmap(),data.field("displayName"),Modifier.fillMaxWidth().height(200.dp).clip(rounded),
                contentScale = ContentScale.Crop)
            image.items("authors").forEach { author ->
                SourceLink("Photo · " + author.valueOfField("displayName"),author.valueOfField("uri"))
            }
        }
    }
    SourceLink("See listing on Google Maps",data.valueOfField("googleMapsUri"))
    data.items("attributions").forEach { SourceLink(it.valueOfField("provider"),it.valueOfField("providerUri")) }
    val hours = (data["regularOpeningHours"] as? JsonObject)?.get("weekdayDescriptions") as? JsonArray
    if (!hours.isNullOrEmpty()) {
        Heading("Weekly hours")
        hours.forEach { Caption(it.jsonPrimitive.content) }
    }
    if (data.valueOfField("nationalPhoneNumber").isNotBlank()) Text(data.valueOfField("nationalPhoneNumber"))
    if (data.valueOfField("websiteUri").startsWith("https://")) SourceLink("Visit website",data.valueOfField("websiteUri"))
    if (data.items("reviews").isNotEmpty()) Heading("Reviews by relevance")
    data.items("reviews").forEach { review ->
        val author = review["authorAttribution"] as? JsonObject ?: return@forEach
        Panel {
            SourceLink(author.valueOfField("displayName"),author.valueOfField("uri"))
            Caption("★ ${review.valueOfField("rating")} · ${review.valueOfField("relativePublishTimeDescription")}")
            Text(review.field("text").ifBlank { review.field("originalText") })
            if (review.valueOfField("googleMapsUri").isNotBlank()) SourceLink("Read on Google Maps",review.valueOfField("googleMapsUri"))
        }
    }
}
