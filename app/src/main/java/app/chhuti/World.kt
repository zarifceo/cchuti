package app.chhuti

import android.content.res.AssetManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos

/** A closed line of longitudes and latitudes, in degrees. */
class Ring(val lon: FloatArray, val lat: FloatArray) {
    private val west = lon.min(); private val east = lon.max(); private val south = lat.min(); private val north = lat.max()
    val size get() = lon.size

    fun touches(w: Float, s: Float, e: Float, n: Float) = west <= e && east >= w && south <= n && north >= s

    fun holds(x: Float, y: Float): Boolean {
        if (x < west || x > east || y < south || y > north) return false
        var inside = false
        var j = size - 1
        for (i in 0 until size) {
            if ((lat[i] > y) != (lat[j] > y) && x < (lon[j] - lon[i]) * (y - lat[i]) / (lat[j] - lat[i]) + lon[i]) inside = !inside
            j = i
        }
        return inside
    }
}

/** A country's shape. The smallest ones have no [rings] on the globe and are only the point [lat], [lon]. */
class Land(val iso: String, val lat: Float, val lon: Float, val rings: List<Ring>) {
    fun holds(x: Float, y: Float) = rings.count { it.holds(x, y) } % 2 == 1
}

/**
 * Natural Earth's public-domain country shapes, as tools/build-world.mjs packs them. [land] is the coast alone, and
 * [borders] are the lines between two countries. Borders are drawn as they are held on the ground, for orientation only.
 */
class World(bytes: ByteArray) {
    val lands: List<Land>
    val land: List<Ring>
    val borders: List<Ring>
    private val byIso: Map<String, Land>

    init {
        var at = 0
        fun byte() = bytes[at++].toInt() and 0xff
        fun number(): Int { var value = 0; var shift = 0; while (true) { val b = byte(); value = value or ((b and 127) shl shift); if (b < 128) return value; shift += 7 } }
        fun signed(): Int = number().let { if (it and 1 == 1) -(it + 1) / 2 else it / 2 }
        val scale = byte().toFloat()
        val arcs = ArrayList<FloatArray>()
        val kinds = ArrayList<Int>()
        var x = 0; var y = 0
        repeat(number()) {
            kinds += byte()
            arcs += FloatArray(number() * 2).also { for (i in it.indices step 2) { x += signed(); y += signed(); it[i] = x / scale; it[i + 1] = y / scale } }
        }
        fun rings() = List(number()) {
            join(List(number()) { number() }.map { ref -> arcs[ref shr 1].let { if (ref and 1 == 1) it.turned() else it } }, closed = true)
        }
        lands = List(number()) {
            val iso = "${byte().toChar()}${byte().toChar()}"
            val lon = signed() / scale; val lat = signed() / scale
            Land(iso, lat, lon, rings())
        }
        land = rings()
        borders = arcs.filterIndexed { i, _ -> kinds[i] == 2 }.map { join(listOf(it), closed = false) }
        byIso = lands.associateBy { it.iso }
    }

    fun country(iso: String): Land? = byIso[iso.uppercase()]

    /** The country at a point, or the nearest one within [slack] degrees, for places on a coast the shapes have rounded off. */
    fun countryAt(lat: Double, lon: Double, slack: Float = 0f): String? {
        val x = lon.toFloat(); val y = lat.toFloat()
        lands.find { it.iso != "--" && it.holds(x, y) }?.let { return it.iso }
        if (slack <= 0f) return null
        val squeeze = cos(Math.toRadians(lat)).toFloat().coerceAtLeast(0.05f)
        var best: String? = null
        var near = slack * slack
        fun look(iso: String, px: Float, py: Float) { val dx = (px - x) * squeeze; val dy = py - y; (dx * dx + dy * dy).let { if (it < near) { near = it; best = iso } } }
        for (country in lands) if (country.iso != "--") {
            if (country.rings.isEmpty()) look(country.iso, country.lon, country.lat)
            for (ring in country.rings) if (ring.touches(x - slack / squeeze, y - slack, x + slack / squeeze, y + slack)) for (i in 0 until ring.size) look(country.iso, ring.lon[i], ring.lat[i])
        }
        return best
    }

    private fun FloatArray.turned() = FloatArray(size) { i -> this[size - 2 - i / 2 * 2 + i % 2] }

    /** Long straight lines get points in between, because on a globe they are curves. */
    private fun join(lines: List<FloatArray>, closed: Boolean): Ring {
        val lon = ArrayList<Float>(); val lat = ArrayList<Float>()
        for (line in lines) for (i in line.indices step 2) {
            val x = line[i]; val y = line[i + 1]
            if (lon.isNotEmpty()) {
                val fromX = lon.last(); val fromY = lat.last()
                if (fromX == x && fromY == y) continue
                val steps = ceil(maxOf(abs(x - fromX), abs(y - fromY)) / LONGEST).toInt()
                for (s in 1 until steps) { lon += fromX + (x - fromX) * s / steps; lat += fromY + (y - fromY) * s / steps }
            }
            lon += x; lat += y
        }
        if (closed && lon.size > 1 && lon.first() == lon.last() && lat.first() == lat.last()) { lon.removeAt(lon.lastIndex); lat.removeAt(lat.lastIndex) }
        return Ring(lon.toFloatArray(), lat.toFloatArray())
    }

    companion object {
        private const val LONGEST = 2.5f
        private val turn = Mutex()
        private val held = mutableMapOf<String, World>()

        /** The whole world in few points. */
        suspend fun globe(assets: AssetManager) = load(assets, "data/world.bin")
        /** The same countries in more detail, for maps of a region. It leaves out Antarctica. */
        suspend fun region(assets: AssetManager) = load(assets, "data/region.bin")

        private suspend fun load(assets: AssetManager, path: String): World = turn.withLock {
            held[path] ?: withContext(Dispatchers.Default) { World(assets.open(path).use { it.readBytes() }) }.also { held[path] = it }
        }
    }
}
