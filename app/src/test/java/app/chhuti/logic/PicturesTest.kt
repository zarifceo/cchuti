package app.chhuti.logic

import app.chhuti.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class PicturesTest {
    private fun file(name: String) = File("../destinations/$name").readText()
    private val gallery by lazy { parseGallery(file("photos.json"), file("food.json")) }
    private val countries by lazy { File("../destinations").listFiles { f -> f.name.endsWith(".json") && f.name !in besideGuides }!!.map { parseDestination(it.readText()) } }

    @Test fun addressesFollowCommons() {
        val taj = Shot("Taj Mahal (Edited).jpeg", "Yann Forget", "CC BY-SA 4.0")
        assertEquals("https://thumb.wikimedia.org/wikipedia/commons/thumb/1/1d/Taj_Mahal_%28Edited%29.jpeg/960px-Taj_Mahal_%28Edited%29.jpeg", taj.url(700))
        assertEquals("https://commons.wikimedia.org/wiki/File:Taj_Mahal_%28Edited%29.jpeg", taj.page)
        // Only Wikimedia's own sizes are asked for, whatever the screen wants.
        assertEquals(listOf("330px", "330px", "500px", "960px", "1280px", "1280px"), listOf(1, 330, 331, 501, 961, 5000).map { taj.url(it).substringAfterLast('/').substringBefore('-') })
        assertTrue(Shot("Phở bò, “Hà Nội”.jpg", "A", "CC0").url(500).endsWith("/500px-Ph%E1%BB%9F_b%C3%B2%2C_%E2%80%9CH%C3%A0_N%E1%BB%99i%E2%80%9D.jpg"))
        assertTrue(Shot("a".repeat(170) + ".jpg", "A", "CC0").url(500).endsWith("/500px-thumbnail.jpg"))
    }

    @Test fun smallPhotosComeAsTheyAre() {
        val small = Shot("Small one.jpg", "A", "CC0", 1100)
        assertTrue("/960px-" in small.url(960))
        assertTrue(small.url(1280).endsWith("/Small_one.jpg") && "/thumb/" !in small.url(1280))
    }

    @Test fun licencesHaveTheirText() {
        fun url(licence: String) = Shot("A.jpg", "A", licence).licenceUrl
        assertEquals("https://creativecommons.org/licenses/by-sa/4.0/", url("CC BY-SA 4.0"))
        assertEquals("https://creativecommons.org/licenses/by/2.5/", url("CC BY 2.5"))
        assertEquals("https://creativecommons.org/licenses/by-sa/3.0/de/", url("CC BY-SA 3.0 de"))
        assertEquals("https://creativecommons.org/publicdomain/zero/1.0/", url("CC0"))
        assertEquals("https://commons.wikimedia.org/wiki/File:A.jpg", url("Public domain"))
    }

    @Test fun missingFilesAndNamesAreNoProblem() {
        val empty = parseGallery(null, null)
        assertNull(empty.guide("osaka")); assertNull(empty.place(null)); assertNull(empty.country(null)); assertEquals(emptyList<Dish>(), empty.food("japan"))
    }

    @Test fun everyPhotoBelongsSomewhereAndMostPlacesHaveOne() {
        val guides = countries.flatMap { it.guides }
        val known = countries.map { "country:${it.id}" } + guides.flatMap { g -> listOf(g.id) + g.places.map { "${g.id}/${it.id}" } }
        assertEquals(emptySet<String>(), gallery.photos.keys - known.toSet())
        assertTrue(guides.count { gallery.guide(it.id) != null } >= guides.size * 9 / 10)
        assertTrue(guides.sumOf { g -> g.places.count { gallery.place("${g.id}/${it.id}") != null } } >= guides.sumOf { it.places.size } * 2 / 3)
        countries.forEach { assertEquals(it.id, 6, gallery.food(it.id).size) }
        (gallery.photos.values + gallery.dishes.values.flatten().mapNotNull { it.photo }).forEach { assertTrue(it.f, it.a.isNotBlank() && it.licenceUrl.startsWith("https://")) }
    }

    /** The oddest names we ship must really open. Slow on purpose: Wikimedia is a shared service. */
    @Test fun aBusyAddressIsNotTheEnd() = kotlinx.coroutines.runBlocking {
        val asked = mutableListOf<String>()
        val bytes = photoBytes("https://thumb.wikimedia.org/a/b.jpg") { asked += it; if ("thumb" in it) throw java.io.IOException("HTTP 429") else byteArrayOf(7) }
        assertEquals(1, bytes.size)
        assertEquals(listOf("https://thumb.wikimedia.org/a/b.jpg", "https://upload.wikimedia.org/a/b.jpg"), asked)
    }

    @Test fun oddNamesOpenOnWikimedia() {
        assumeTrue(System.getenv("CHHUTI_ONLINE_TESTS") == "1")
        val shots = gallery.photos.values + gallery.dishes.values.flatten().mapNotNull { it.photo }
        val odd = listOf<(Shot) -> Boolean>({ ',' in it.f }, { '\'' in it.f || '"' in it.f }, { s -> s.f.any { it.code > 0x2ff } }, { '(' in it.f }, { it.w != null }, { it.f.endsWith(".png", true) })
            .mapNotNull { shots.firstOrNull(it) } + shots.maxBy { it.f.toByteArray().size }
        for (shot in odd) for (width in listOf(330, 1280)) assertEquals(shot.url(width), 200, status(shot.url(width)))
    }

    private fun status(url: String): Int {
        repeat(8) { attempt ->
            Thread.sleep(1500)
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.setRequestProperty("User-Agent", "travel-research/1.0")
            val code = try { connection.responseCode } finally { connection.disconnect() }
            if (code != 429) return code
            Thread.sleep(((connection.getHeaderField("Retry-After")?.toLongOrNull() ?: 15) + 3 * attempt) * 1000)
        }
        return 429
    }
}
