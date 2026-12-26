package app.chhuti

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class Guide(val city: Place, val tagline: String, val highlights: List<Place>)
private fun guide(name: String, area: String, lat: Double, lon: Double, country: String?, tagline: String,
                  vararg points: Triple<String, Double, Double>) =
    Guide(Place(name, area, lat, lon, country), tagline, points.map { (title, y, x) -> Place(title, name, y, x, country) })

val guides = listOf(
    guide("Krabi", "Thailand", 8.063, 98.916, "thailand", "Limestone cliffs & island hopping",
        Triple("Ao Nang Beach",8.0316,98.8225), Triple("Railay West",8.0119,98.8370),
        Triple("Phra Nang Cave Beach",8.0045,98.8386), Triple("Tiger Cave Temple",8.1266,98.9245)),
    guide("Kathmandu", "Nepal",27.7172,85.324,"nepal","Courtyards & mountain views",
        Triple("Durbar Square",27.7042,85.3064), Triple("Garden of Dreams",27.7142,85.3145),
        Triple("Swayambhunath",27.7149,85.2904), Triple("Boudhanath",27.7215,85.3620)),
    guide("Kuala Lumpur","Malaysia",3.139,101.6869,"malaysia","Street food & city lights",
        Triple("Petronas Twin Towers",3.1579,101.7116), Triple("KLCC Park",3.1551,101.7147),
        Triple("Central Market",3.1454,101.6953), Triple("Jalan Alor",3.1459,101.7087),
        Triple("Batu Caves",3.2379,101.6840), Triple("KL Bird Park",3.1428,101.6886)),
    guide("Malé","Maldives",4.1755,73.5093,"maldives","Coral islands & lagoon swims",
        Triple("Sultan Park",4.1771,73.5105), Triple("Malé Fish Market",4.1803,73.5078),
        Triple("Artificial Beach",4.1745,73.5186), Triple("Hulhumalé Beach",4.2155,73.5459)),
    guide("Tokyo","Japan",35.6762,139.6503,null,"Shrines & neon nights",
        Triple("Sensō-ji",35.7148,139.7967), Triple("Ueno Park",35.7156,139.7745),
        Triple("Shibuya Crossing",35.6595,139.7005), Triple("Meiji Shrine",35.6764,139.6993)),
    guide("Paris","France",48.8566,2.3522,null,"Art walks along the Seine",
        Triple("Eiffel Tower",48.8584,2.2945), Triple("Musée d’Orsay",48.8600,2.3266),
        Triple("Louvre Museum",48.8606,2.3376), Triple("Notre-Dame",48.853,2.3499)),
    guide("Istanbul","Türkiye",41.0082,28.9784,null,"Ferries & spice markets",
        Triple("Hagia Sophia",41.0086,28.9802), Triple("Blue Mosque",41.0054,28.9768),
        Triple("Grand Bazaar",41.0107,28.9681), Triple("Galata Tower",41.0256,28.9742)),
    guide("Singapore","Singapore",1.3521,103.8198,"singapore","Waterfront gardens & hawkers",
        Triple("Gardens by the Bay",1.2816,103.8636), Triple("Marina Bay Sands",1.2834,103.8607),
        Triple("Merlion Park",1.2868,103.8545), Triple("Maxwell Food Centre",1.2804,103.8445)),
    guide("Kyoto","Japan",35.0116,135.7681,null,"Temple paths & tea houses",
        Triple("Fushimi Inari",34.9671,135.7727), Triple("Kiyomizu-dera",34.9949,135.7850),
        Triple("Arashiyama Bamboo Grove",35.0170,135.6713), Triple("Kinkaku-ji",35.0394,135.7292)),
    guide("Osaka","Japan",34.6937,135.5023,null,"Markets & canals after dark",
        Triple("Osaka Castle",34.6873,135.5262), Triple("Dotonbori",34.6687,135.5013),
        Triple("Kuromon Market",34.6653,135.5065), Triple("Shinsekai",34.6525,135.5063)),
)

fun Trip.basePlace() = destination ?: guides.firstOrNull { countryId != null && it.city.country == countryId }?.city
fun Place.guideIndex() = guides.indexOfFirst { it.city == this }
fun Trip.coverIndex() = basePlace()?.guideIndex() ?: -1

private val countries = mapOf("TH" to "thailand","NP" to "nepal","MY" to "malaysia","MV" to "maldives","SG" to "singapore")

internal fun photonResults(body: String): List<Place> =
    (Json.parseToJsonElement(body).jsonObject["features"]?.jsonArray ?: throw java.io.IOException("Missing places")).mapNotNull { feature ->
        val props = feature.jsonObject["properties"]?.jsonObject ?: return@mapNotNull null
        fun prop(key: String) = props[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val coords = feature.jsonObject["geometry"]?.jsonObject?.get("coordinates")?.jsonArray ?: return@mapNotNull null
        val lat = coords.getOrNull(1)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
        val lon = coords.getOrNull(0)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return@mapNotNull null
        val title = prop("name") ?: prop("street") ?: return@mapNotNull null
        val area = listOfNotNull(prop("city"),prop("state"),prop("country")).distinct()
            .filterNot { it == title }.joinToString(", ")
        Place(title, area, lat, lon, countries[prop("countrycode")?.uppercase()])
    }.distinct()

suspend fun findPlaces(text: String, near: Place?): List<Place> = withContext(Dispatchers.IO) {
    val bias = near?.let { "&lat=${it.lat}&lon=${it.lon}" }.orEmpty()
    val query = URLEncoder.encode(text.trim(), "UTF-8")
    val connection = URL("https://photon.komoot.io/api/?q=$query&lang=en&limit=10$bias").openConnection() as HttpURLConnection
    try {
        connection.setRequestProperty("User-Agent", "Chhuti/3.1 (https://github.com/zarifceo/cchuti)")
        connection.connectTimeout = 6000
        connection.readTimeout = 8000
        connection.inputStream.bufferedReader().use { photonResults(it.readText()) }
    } finally {
        connection.disconnect()
    }
}

val guideTips = mapOf(
    "Krabi" to ("November to March for drier beach days" to "southern crab curry and roti in Ao Nang."),
    "Kathmandu" to ("October to November for clearer skies" to "steamed momos and a Newari lunch."),
    "Kuala Lumpur" to ("June to August, with morning walks" to "nasi lemak and a glass of teh tarik."),
    "Malé" to ("January to March for lagoon trips" to "mas huni with fresh roshi for breakfast."),
    "Tokyo" to ("March to April for spring walks" to "monjayaki on Tsukishima or a bowl of soba."),
    "Paris" to ("May or September for riverside walks" to "a warm galette in Montparnasse."),
    "Istanbul" to ("April to May for days by the water" to "simit on the ferry and grilled fish in Karaköy."),
    "Singapore" to ("February to March for less rain" to "kaya toast and chicken rice at a hawker centre."),
    "Kyoto" to ("November for autumn foliage" to "yudofu near Nanzen-ji and matcha sweets."),
    "Osaka" to ("October to November for cool evenings" to "takoyaki along the Dotonbori canal.")
)
