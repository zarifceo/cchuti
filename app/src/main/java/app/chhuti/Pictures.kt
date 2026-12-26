package app.chhuti

import android.content.res.AssetManager
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.security.MessageDigest

/** A freely licensed photo on Wikimedia Commons: file name, author and licence. [w] is the original's width when it is too small for the largest thumbnail. */
@Serializable
data class Shot(val f: String, val a: String, val l: String, val w: Int? = null) {
    private val file get() = f.replace(' ', '_')

    /**
     * An address at least [width] pixels wide, up to 1280. Wikimedia refuses other sizes than its own, and never enlarges,
     * so a small photo comes as it is.
     */
    fun url(width: Int): String {
        val size = widths.firstOrNull { it >= width } ?: widths.last()
        val hash = MessageDigest.getInstance("MD5").digest(file.toByteArray()).joinToString("") { "%02x".format(it) }
        val path = "${hash[0]}/${hash.take(2)}/${encoded(file)}"
        if (w != null && w <= size) return "$commons/$path"
        // Names over 160 bytes would be too long twice in one address.
        val thumb = if (file.toByteArray().size > 160) "thumbnail.${file.substringAfterLast('.')}" else encoded(file)
        return "$commons/thumb/$path/${size}px-$thumb"
    }

    /** The photo's own page, with its full history and licence. Every credit links here. */
    val page get() = "https://commons.wikimedia.org/wiki/File:${encoded(file)}"

    /** The licence text. Public domain has none, so the photo's page explains why it is free. */
    val licenceUrl: String get() {
        if (l == "CC0") return "https://creativecommons.org/publicdomain/zero/1.0/"
        val (share, version, port) = ccName.matchEntire(l)?.destructured ?: return page
        return "https://creativecommons.org/licenses/by${share.lowercase()}/$version/" + if (port.isEmpty()) "" else "${port.trim()}/"
    }

    val credit get() = "$a · $l"

    companion object {
        val widths = listOf(330, 500, 960, 1280)
        private const val commons = "https://upload.wikimedia.org/wikipedia/commons"
        private val ccName = Regex("""CC BY(-SA)? (\d\.\d)( [a-z]{2,4})?""")

        private fun encoded(name: String) = buildString {
            for (byte in name.toByteArray()) {
                val c = byte.toInt().toChar()
                if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-_.~") append(c) else append("%%%02X".format(byte))
            }
        }
    }
}

/** A dish or drink worth trying. [local] is its name where it comes from, [halal] says what a Muslim traveller can expect: "usually", "ask" or "no". */
@Serializable
data class Dish(val id: String, val name: String, val nameBn: String, val local: String? = null, val text: String, val textBn: String, val halal: String, val photo: Shot? = null)

/** Every picture we chose and looked at ourselves. A missing one stays missing: a wrong picture would be worse. */
class Gallery(val photos: Map<String, Shot> = emptyMap(), val dishes: Map<String, List<Dish>> = emptyMap()) {
    fun guide(id: String?): Shot? = photos[id]
    /** [id] is "guide/place". */
    fun place(id: String?): Shot? = photos[id]
    fun country(id: String?): Shot? = photos["country:$id"]
    fun food(countryId: String?): List<Dish> = dishes[countryId].orEmpty()
}

internal fun parseGallery(photos: String?, food: String?) = Gallery(
    photos?.let { contentJson.decodeFromString(MapSerializer(String.serializer(), Shot.serializer()), it) }.orEmpty(),
    food?.let { contentJson.decodeFromString(MapSerializer(String.serializer(), ListSerializer(Dish.serializer())), it) }.orEmpty())

internal fun AssetManager.gallery(): Gallery {
    fun optional(name: String) = runCatching { open("destinations/$name").bufferedReader().use { it.readText() } }.getOrNull()
    return parseGallery(optional("photos.json"), optional("food.json"))
}
