package app.chhuti.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.*

/** A place on the globe. With a [photo] it is a round picture, otherwise a dot. [label] is written next to it and read aloud. */
@Immutable internal data class GlobePin(val id: String, val lat: Double, val lon: Double, val label: String = "", val photo: ImageBitmap? = null)

/** A journey between two points. A flight rises above the ground and carries a plane, anything else stays low. */
@Immutable internal data class GlobeArc(val fromLat: Double, val fromLon: Double, val toLat: Double, val toLon: Double, val flight: Boolean = true)

@Immutable internal data class GlobeColors(
    val sea: Color, val deep: Color, val land: Color, val border: Color, val visited: Color, val visitedBorder: Color,
    val grid: Color, val glow: Color, val arc: Color, val plane: Color, val pin: Color, val rim: Color, val text: Color, val halo: Color, val night: Color,
)

@Composable internal fun globeColors(): GlobeColors = MaterialTheme.colorScheme.let { c ->
    // The scheme's own hues, as strong as a map needs them.
    val gold = c.tertiary.tuned(0.72f, 0.95f)
    // At night the ball is grey like everything around it, so only the places somebody has been to have a colour.
    if (LocalDark.current) GlobeColors(
        sea = Color(0xFF33373A), deep = Color(0xFF141516), land = Color(0xFF5E6467),
        border = Color(0xFF33373A), visited = c.primary, visitedBorder = lerp(c.primaryContainer, c.primary, 0.35f), grid = Color.White.copy(alpha = 0.07f), glow = Color(0xFF9DA3A6),
        arc = gold, plane = Color.White, pin = gold, rim = Color(0xFFC9CED1), text = Color.White, halo = c.background, night = Color(0xFF050606))
    else GlobeColors(
        sea = c.secondary.tuned(0.36f, 0.80f), deep = c.secondary.tuned(0.80f, 0.42f), land = c.surfaceContainerLow,
        border = lerp(c.outlineVariant, c.outline, 0.45f), visited = c.primary, visitedBorder = c.primaryContainer, grid = Color.White.copy(alpha = 0.17f), glow = c.secondary.tuned(0.36f, 0.78f),
        arc = gold, plane = Color.White, pin = gold, rim = Color.White, text = Color.White, halo = c.onSecondaryContainer, night = c.onSecondaryContainer)
}

/** The same hue with another [strength] and [light]. */
internal fun Color.tuned(strength: Float, light: Float): Color = FloatArray(3).let { android.graphics.Color.colorToHSV(toArgb(), it); Color.hsv(it[0], strength, light) }

/**
 * Where the globe is turned to: the point in its middle and how close it is. [spin] lets it turn slowly by itself.
 * Everything here may be called from click handlers.
 */
@Stable
internal class GlobeState(lat: Double = 18.0, lon: Double = 88.0, zoom: Float = 1f, spin: Boolean = true) {
    var lat by mutableFloatStateOf(lat.toFloat().coerceIn(-MAX_LAT, MAX_LAT)); private set
    var lon by mutableFloatStateOf(wrap(lon.toFloat())); private set
    var zoom by mutableFloatStateOf(zoom.coerceIn(1f, MAX_ZOOM)); private set
    var spin by mutableStateOf(spin)
    /** Seconds the journeys have been playing. */
    internal var clock by mutableFloatStateOf(0f); private set
    /** The shapes are loaded and drawn. */
    var ready by mutableStateOf(false); internal set
    internal var goal by mutableStateOf<Goal?>(null)
    private var calm = 0f
    /** A finger or a throw is turning it right now. */
    internal var moving by mutableStateOf(false)

    internal class Goal(val lat: Float, val lon: Float, val zoom: Float)

    /** Turns to a place and stays there until somebody drags the globe or [release] is called. */
    fun flyTo(lat: Double, lon: Double, zoom: Float = this.zoom) { held = true; goal = Goal(lat.toFloat().coerceIn(-MAX_LAT, MAX_LAT), wrap(lon.toFloat()), zoom.coerceIn(1f, MAX_ZOOM)) }
    /** Lets it turn by itself again after [flyTo]. */
    fun release() { held = false }
    var held by mutableStateOf(false); private set

    internal fun turn(dLat: Float, dLon: Float) { lat = (lat + dLat).coerceIn(-MAX_LAT, MAX_LAT); lon = wrap(lon + dLon) }
    internal fun show(lat: Float, lon: Float, zoom: Float) { this.lat = lat; this.lon = wrap(lon); this.zoom = zoom.coerceIn(1f, MAX_ZOOM) }
    internal fun touched() { goal = null; held = false; calm = 0f }
    internal fun step(seconds: Float, playing: Boolean) {
        if (playing) clock = (clock + seconds) % 36_000f
        if (!spin || held) { calm = 0f; return }
        calm += seconds
        // It rests a moment after every touch and then picks up speed.
        if (goal == null) lon = wrap(lon - SPEED * ((calm - REST) / 2f).coerceIn(0f, 1f) / zoom * seconds)
    }

    companion object {
        internal const val MAX_LAT = 80f
        internal const val MAX_ZOOM = 5f
        private const val SPEED = 4f
        private const val REST = 1.5f
        internal fun wrap(lon: Float): Float = ((lon + 180f) % 360f + 360f) % 360f - 180f
        internal val Saver = listSaver<GlobeState, Any>({ listOf(it.lat, it.lon, it.zoom, it.spin, it.held) }, {
            GlobeState((it[0] as Float).toDouble(), (it[1] as Float).toDouble(), it[2] as Float, it[3] as Boolean).apply { held = it[4] as Boolean }
        })
    }
}

@Composable internal fun rememberGlobeState(lat: Double = 18.0, lon: Double = 88.0, zoom: Float = 1f, spin: Boolean = true): GlobeState =
    rememberSaveable(saver = GlobeState.Saver) { GlobeState(lat, lon, zoom, spin) }

/**
 * An interactive globe. [visited] holds ISO codes of countries to fill, [chosen] is one to outline. With [sun] the night
 * side of that moment is shaded. Give the [modifier] a size; the globe fills its smaller side.
 *
 * In a page that scrolls, set [scrolls]: then only sideways drags turn it, and the page keeps the others.
 * It stands still when the phone is told to reduce motion or when [still] is set, and it stops while nobody can see it.
 */
@Composable internal fun Globe(
    state: GlobeState,
    visited: Set<String>,
    pins: List<GlobePin>,
    arcs: List<GlobeArc>,
    colors: GlobeColors = globeColors(),
    onCountry: ((String) -> Unit)? = null,
    onPin: ((GlobePin) -> Unit)? = null,
    modifier: Modifier = Modifier,
    chosen: String? = null,
    sun: Instant? = null,
    scrolls: Boolean = false,
    still: Boolean = false,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val calm = still || remember(context) { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val shapes by produceState(Spheres.held) { if (value == null) value = Spheres.load(World.globe(context.assets)) }
    val globe = shapes
    // Close up, and at rest, the coast is worth more detail than a moving picture could keep up with.
    val fine by produceState(Spheres.fine, state.zoom > FINE) { if (value == null && state.zoom > FINE) value = Spheres.fine(World.globe(context.assets), World.region(context.assets)) }
    val painter = remember(globe, fine, visited, pins, arcs, colors, density, chosen, sun) {
        GlobePainter(globe, fine, visited, pins, arcs, colors, density, chosen, sun, ResourcesCompat.getFont(context, R.font.anek_bangla_semibold))
    }
    LaunchedEffect(globe) { if (globe != null) state.ready = true }

    // Frames are only asked for while something moves and somebody can see it.
    var seen by remember { mutableStateOf(false) }
    val life by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val awake = seen && life.isAtLeast(Lifecycle.State.RESUMED) && globe != null && !calm
    if (awake && (arcs.isNotEmpty() || state.spin && !state.held)) LaunchedEffect(state, arcs.isNotEmpty()) {
        var last = 0L
        while (true) withInfiniteAnimationFrameNanos { now -> if (last != 0L) state.step(((now - last) / 1e9f).coerceAtMost(0.1f), arcs.isNotEmpty()); last = now }
    }
    val goal = state.goal
    LaunchedEffect(goal, calm) {
        if (goal == null) return@LaunchedEffect
        if (!calm) state.travel(goal) else state.show(goal.lat, goal.lon, goal.zoom)
        if (state.goal === goal) state.goal = null
    }

    var size by remember { mutableStateOf(IntSize.Zero) }
    val press by rememberUpdatedState<(Offset) -> Unit> { spot ->
        painter.look(size.width.toFloat(), size.height.toFloat(), state.lat, state.lon, state.zoom)
        val pin = painter.pinAt(spot.x, spot.y)
        if (pin != null && onPin != null) onPin(pin) else if (onCountry != null) painter.countryAt(spot.x, spot.y)?.let(onCountry)
    }
    val locale = locale()
    val words = androidx.compose.ui.platform.LocalResources.current
    val names = remember(visited, locale) { visited.map { countryName(it, locale) }.sorted() }
    val flights = arcs.count { it.flight }
    val summary = listOfNotNull(t(R.string.art_globe),
        names.takeIf { it.isNotEmpty() }?.let { words.getQuantityString(R.plurals.art_countries, it.size, num(it.size)) + ": " + it.joinToString(", ") },
        pins.map { it.label }.filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }?.let { t(R.string.art_places, it.joinToString(", ")) },
        flights.takeIf { it > 0 }?.let { words.getQuantityString(R.plurals.art_flights, it, num(it)) }).joinToString(". ")
    val actions = buildList {
        fun act(id: Int, vararg args: Any, run: () -> Unit) { add(CustomAccessibilityAction(words.getString(id, *args)) { run(); true }) }
        if (onPin != null) pins.filter { it.label.isNotBlank() }.take(12).forEach { pin -> act(R.string.art_open, pin.label) { onPin(pin) } }
        if (onCountry != null) visited.take(12).forEach { iso -> act(R.string.art_open, countryName(iso, locale)) { onCountry(iso) } }
        act(R.string.art_east) { state.flyTo(state.lat.toDouble(), state.lon + 40.0) }
        act(R.string.art_west) { state.flyTo(state.lat.toDouble(), state.lon - 40.0) }
        if (state.zoom < GlobeState.MAX_ZOOM) act(R.string.art_closer) { state.flyTo(state.lat.toDouble(), state.lon.toDouble(), state.zoom * 1.6f) }
        if (state.zoom > 1f) act(R.string.art_further) { state.flyTo(state.lat.toDouble(), state.lon.toDouble(), state.zoom / 1.6f) }
    }

    // Two layers: while only the planes move, the ball itself is a finished picture that isn't drawn again.
    Box(modifier.clipToBounds().onVisibilityChanged(minDurationMs = 0, minFractionVisible = 0.01f) { seen = it }.onSizeChanged { size = it }
        .globeTouch(state, scrolls, calm) { press(it) }
        .semantics { contentDescription = summary; role = Role.Image; customActions = actions }) {
        Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
            drawIntoCanvas { painter.drawBall(it.nativeCanvas, this.size.width, this.size.height, state.lat, state.lon, state.zoom, detail = !state.moving && state.goal == null) }
        }
        Canvas(Modifier.fillMaxSize()) {
            drawIntoCanvas { painter.drawTop(it.nativeCanvas, this.size.width, this.size.height, state.lat, state.lon, state.zoom, if (calm) -1f else state.clock) }
        }
    }
}

private const val FINE = 1.6f

/** A country's name in the app's language, from the phone's own list. */
internal fun countryName(iso: String, locale: Locale): String = Locale("", iso).getDisplayCountry(locale).ifBlank { iso }


private suspend fun GlobeState.travel(goal: GlobeState.Goal) {
    val fromLat = lat; val fromLon = lon; val fromZoom = zoom
    val turn = GlobeState.wrap(goal.lon - fromLon); val rise = goal.lat - fromLat
    val seconds = 0.5f + hypot(turn, rise) / 140f
    // Going far, it steps back a little on the way.
    val back = if (fromZoom > 1.2f || goal.zoom > 1.2f) (hypot(turn, rise) / 90f).coerceAtMost(1f) else 0f
    var start = 0L
    while (true) {
        val part = withFrameNanos { now -> if (start == 0L) start = now; ((now - start) / 1e9f / seconds).coerceAtMost(1f) }
        val eased = part * part * part * (part * (part * 6 - 15) + 10)
        val zoom = exp(ln(fromZoom) + (ln(goal.zoom) - ln(fromZoom)) * eased) / (1 + back * 0.6f * sin(PI.toFloat() * eased))
        show(fromLat + rise * eased, fromLon + turn * eased, zoom)
        if (part >= 1f) return
    }
}

/** One finger turns, two come closer, and a throw keeps it turning for a while. */
private fun Modifier.globeTouch(state: GlobeState, scrolls: Boolean, calm: Boolean, tap: (Offset) -> Unit) = pointerInput(state, scrolls, calm) {
    coroutineScope {
        var glide: Job? = null
        val slop = viewConfiguration.touchSlop
        fun degreesPerPixel() = 57.2958f / GlobePainter.radius(size.width.toFloat(), size.height.toFloat(), state.zoom).coerceAtLeast(1f)
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val gliding = glide?.isActive == true
            glide?.cancel()
            if (gliding) state.moving = false
            val speed = VelocityTracker()
            var path = Offset.Zero
            var turning = false
            var given = false
            while (true) {
                val event = awaitPointerEvent()
                val fingers = event.changes.count { it.pressed }
                if (fingers == 0) {
                    if (turning) event.changes.forEach { it.consume() } else if (!given && !gliding && (event.changes.first().uptimeMillis - down.uptimeMillis) < viewConfiguration.longPressTimeoutMillis) { event.changes.forEach { it.consume() }; tap(down.position) }
                    break
                }
                if (given || !turning && event.changes.any { it.isConsumed }) { given = true; continue }
                val pan = event.calculatePan()
                path += pan
                if (!turning && (fingers > 1 || path.getDistance() > slop)) {
                    if (scrolls && fingers == 1 && abs(path.y) > abs(path.x)) { given = true; continue }
                    turning = true; state.moving = true; state.touched()
                }
                if (turning) {
                    val degrees = degreesPerPixel()
                    if (fingers > 1) {
                        state.show(state.lat, state.lon, state.zoom * event.calculateZoom()); speed.resetTracking()
                    } else event.changes.first { it.pressed }.let { speed.addPosition(it.uptimeMillis, it.position) }
                    state.turn(pan.y * degrees, -pan.x * degrees / cos(Math.toRadians(state.lat.toDouble())).toFloat().coerceAtLeast(0.35f))
                    event.changes.forEach { it.consume() }
                }
            }
            if (turning) {
                state.touched(); state.moving = false
                val thrown = speed.calculateVelocity()
                if (!calm && hypot(thrown.x, thrown.y) > 120f) glide = launch {
                    state.moving = true
                    val degrees = degreesPerPixel()
                    var x = -thrown.x * degrees; var y = thrown.y * degrees; var last = 0L
                    hypot(x, y).let { if (it > 260f) { x *= 260f / it; y *= 260f / it } }
                    while (hypot(x, y) > 2f) withFrameNanos { now ->
                        if (last != 0L) { val dt = ((now - last) / 1e9f).coerceAtMost(0.05f); state.turn(y * dt, x * dt); val rub = exp(-2.4f * dt); x *= rub; y *= rub * rub }
                        last = now
                    }
                    state.moving = false; state.touched()
                }
            }
        }
    }
}

/** The world as points on a ball, x right, y north, z towards somebody looking at 0°, 0°. Worked out once for the whole app. */
internal class Spheres private constructor(val world: World, extra: Spheres? = null) {
    /** [cut] marks lines that only exist because the flat map ends at the date line. */
    class Round(val ring: Ring?, val xyz: FloatArray) {
        val size get() = xyz.size / 3
        val cut = ring?.let { BooleanArray(it.size) { i -> val j = if (i == 0) it.size - 1 else i - 1; abs(it.lon[i]) > 179.99f && abs(it.lon[j]) > 179.99f || it.lat[i] < -89.9f && it.lat[j] < -89.9f } }?.takeIf { it.any { cut -> cut } }
    }

    val land = world.land.map(::round) + extra?.countries?.get("AQ").orEmpty()
    val borders = world.borders.map(::round)
    val countries: Map<String, List<Round>> = extra?.countries.orEmpty() + world.lands.associate { it.iso to it.rings.map(::round) }
    val grid = buildList {
        for (lon in -180 until 180 step 30) add(line(33) { i -> (-80f + i * 5f) to lon.toFloat() })
        for (lat in -60..60 step 30) add(line(73) { i -> lat.toFloat() to -180f + i * 5f })
    }
    val longest = maxOf(73, (land + borders + countries.values.flatten()).maxOf { it.size })

    private fun round(ring: Ring) = Round(ring, FloatArray(ring.size * 3).also { for (i in 0 until ring.size) put(it, i, ring.lat[i], ring.lon[i]) })
    private fun line(count: Int, at: (Int) -> Pair<Float, Float>) = Round(null, FloatArray(count * 3).also { for (i in 0 until count) at(i).let { (lat, lon) -> put(it, i, lat, lon) } })

    companion object {
        @Volatile var held: Spheres? = null; private set
        suspend fun load(world: World): Spheres = held?.takeIf { it.world === world } ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Spheres(world) }.also { held = it }

        @Volatile var fine: Spheres? = null; private set
        /** [region] in detail. What it leaves out comes from the plain [globe]. */
        suspend fun fine(globe: World, region: World): Spheres = fine ?: load(globe).let { plain -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Spheres(region, plain) } }.also { fine = it }

        fun put(into: FloatArray, i: Int, lat: Float, lon: Float) {
            val a = Math.toRadians(lat.toDouble()); val b = Math.toRadians(lon.toDouble())
            into[i * 3] = (cos(a) * sin(b)).toFloat(); into[i * 3 + 1] = sin(a).toFloat(); into[i * 3 + 2] = (cos(a) * cos(b)).toFloat()
        }
    }
}

/**
 * Draws the globe with paints, paths and arrays it makes once, so a frame creates no garbage. Not a Compose type:
 * exports and tests can draw on any Android canvas with it.
 */
internal class GlobePainter(
    private val globe: Spheres?, private val fine: Spheres?, visited: Set<String>, private val pins: List<GlobePin>, private val arcs: List<GlobeArc>,
    private val colors: GlobeColors, density: Density, chosen: String? = null, sun: Instant? = null, font: android.graphics.Typeface? = null,
) {
    private val dp = density.density
    private fun shapes(from: Spheres?, codes: Collection<String>) = codes.mapNotNull { from?.countries?.get(it.uppercase()) }.flatten()
    private val filled = shapes(globe, visited)
    private val filledFine = shapes(fine, visited)
    // Countries without a shape at this scale are still somewhere to be proud of.
    private val dots = visited.mapNotNull { globe?.world?.country(it) }.filter { it.rings.isEmpty() }
    private val dotXyz = FloatArray(dots.size * 3).also { dots.forEachIndexed { i, land -> Spheres.put(it, i, land.lat, land.lon) } }
    private val outline = shapes(globe, listOfNotNull(chosen))
    private val outlineFine = shapes(fine, listOfNotNull(chosen))
    private val pinXyz = FloatArray(pins.size * 3).also { pins.forEachIndexed { i, pin -> Spheres.put(it, i, pin.lat.toFloat(), pin.lon.toFloat()) } }
    private val pinAt = FloatArray(pins.size * 3)
    private val pinWide: FloatArray
    private val faces = arrayOfNulls<Bitmap>(pins.size)
    private val boxes = FloatArray((pins.size + 1) * 4)
    private var boxed = 0

    private fun paint(color: Color, line: Float = 0f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color.toArgb()
        if (line > 0) { style = Paint.Style.STROKE; strokeWidth = line * dp; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    }
    private val landPaint = paint(colors.land)
    private val borderPaint = paint(colors.border, 0.6f)
    private val visitedPaint = paint(colors.visited)
    private val visitedLine = paint(colors.visitedBorder, 0.9f)
    private val chosenLine = paint(colors.pin, 2.2f)
    private val gridPaint = paint(colors.grid, 0.7f)
    private val nightPaint = paint(colors.night.copy(alpha = 0.08f))
    private val arcPaint = paint(colors.arc.copy(alpha = 0.9f), 1.8f)
    private val arcEdge = paint(colors.halo.copy(alpha = 0.30f), 3.6f)
    private val trailPaint = paint(colors.arc, 3f)
    private val planePaint = paint(colors.plane)
    private val planeEdge = paint(colors.halo, 2.4f)
    private val pinPaint = paint(colors.pin)
    private val pinRing = paint(Color.White)
    private val pinShade = paint(Color.Black.copy(alpha = 0.22f))
    private val textPaint = paint(colors.text).apply { textSize = 12.5f * dp * density.fontScale.coerceAtMost(1.5f); typeface = font }
    private val textEdge = Paint(textPaint).apply { color = colors.halo.toArgb(); style = Paint.Style.STROKE; strokeWidth = 3.4f * dp; strokeJoin = Paint.Join.ROUND }
    private val facePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    // Made for a ball of radius 1 and moved into place, so a new size needs no new gradient.
    private fun ball(x: Float, y: Float, r: Float, stops: FloatArray, shades: List<Color>) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply { shader = RadialGradient(x, y, r, shades.map { it.toArgb() }.toIntArray(), stops, Shader.TileMode.CLAMP) }
    private val glowPaint = ball(0f, 0f, GLOW, floatArrayOf(0f, 0.94f / GLOW, 1f / GLOW, 1.05f / GLOW, 1.12f / GLOW, 1f),
        listOf(0f, 0f, 0.62f, 0.26f, 0.09f, 0f).map { colors.glow.copy(alpha = it) })
    private val seaPaint = ball(-0.34f, -0.42f, 1.5f, floatArrayOf(0f, 0.45f, 1f), listOf(colors.sea, lerp(colors.sea, colors.deep, 0.45f), colors.deep))
    private val lightPaint = ball(-0.36f, -0.46f, 1.55f, floatArrayOf(0f, 0.30f, 0.62f, 1f),
        listOf(Color.White.copy(alpha = 0.20f), Color.White.copy(alpha = 0.03f), colors.night.copy(alpha = 0.05f), colors.night.copy(alpha = 0.46f)))
    private val rimPaint = ball(0f, 0f, 1f, floatArrayOf(0f, 0.80f, 0.94f, 1f), listOf(0f, 0f, 0.13f, 0.42f).map { colors.rim.copy(alpha = it) })
    private val shaded = arrayOf(glowPaint, seaPaint, lightPaint, rimPaint)
    private val place = Matrix()

    private val longest = maxOf(globe?.longest ?: 73, fine?.longest ?: 73)
    private val px = FloatArray(longest)
    private val py = FloatArray(longest)
    private val pz = FloatArray(longest)
    private val lines = FloatArray(8000)
    private var count = 0
    private val shape = Path()
    private val curve = Path()
    private val trail = Path()
    private val plane = planeShape()

    /** The journeys above the ground, and when each one begins while they play one after another. */
    private val ways = arcs.map(::way)
    private val starts = FloatArray(arcs.size + 1)
    // Night has soft edges: the sun just down, and then lower and lower.
    private val dark: List<FloatArray>
    private val sunAt = FloatArray(3)

    private var cx = 0f; private var cy = 0f; private var r = 0f
    private var sinLat = 0f; private var cosLat = 1f; private var sinLon = 0f; private var cosLon = 1f
    private var midLat = 0f; private var midLon = 0f
    private var x = 0f; private var y = 0f; private var z = 0f

    init {
        for (i in arcs.indices) starts[i + 1] = starts[i] + 1.6f + arcs[i].let { angle(it.fromLat, it.fromLon, it.toLat, it.toLon) } * 2.2f
        dark = if (sun == null) emptyList() else {
            val (lat, lon) = sunOver(sun)
            Spheres.put(sunAt, 0, lat, lon)
            NIGHT.map { below -> circleAround(lat, lon, 90f - below) }
        }
        pins.forEachIndexed { i, pin -> faces[i] = pin.photo?.let(::face) }
        pinWide = FloatArray(pins.size) { textPaint.measureText(pins[it].label) }
    }

    /** The whole globe at once. [clock] is how many seconds the journeys have played, or -1 for a picture that stands still. */
    fun draw(canvas: android.graphics.Canvas, width: Float, height: Float, lat: Float, lon: Float, zoom: Float = 1f, clock: Float = -1f) {
        drawBall(canvas, width, height, lat, lon, zoom, detail = true); drawTop(canvas, width, height, lat, lon, zoom, clock)
    }

    private fun aim(width: Float, height: Float, lat: Float, lon: Float, zoom: Float): Boolean {
        val across = radius(width, height, zoom)
        if (across <= 0) return false
        if (across != r || width / 2 != cx || height / 2 != cy) {
            cx = width / 2; cy = height / 2; r = across
            place.setScale(r, r); place.postTranslate(cx, cy)
            for (paint in shaded) paint.shader.setLocalMatrix(place)
        }
        midLat = lat; midLon = lon
        val a = lat * DEGREE; val b = lon * DEGREE
        sinLat = sin(a); cosLat = cos(a); sinLon = sin(b); cosLon = cos(b)
        return true
    }

    /** Turns to a view without drawing it, so that a touch is judged by what is on screen now. */
    fun look(width: Float, height: Float, lat: Float, lon: Float, zoom: Float) { if (aim(width, height, lat, lon, zoom)) placePins() }
    private fun placePins() { for (i in pins.indices) { turn(pinXyz, i, 1f); pinAt[i * 3] = x; pinAt[i * 3 + 1] = y; pinAt[i * 3 + 2] = z } }

    fun drawBall(canvas: android.graphics.Canvas, width: Float, height: Float, lat: Float, lon: Float, zoom: Float, detail: Boolean) {
        if (!aim(width, height, lat, lon, zoom)) return
        canvas.drawCircle(cx, cy, r * GLOW, glowPaint)
        canvas.drawCircle(cx, cy, r, seaPaint)
        val close = detail && zoom > FINE && fine != null
        val globe = if (close) fine else globe
        if (globe != null) {
            val filled = if (close) filledFine else filled
            val outline = if (close) outlineFine else outline
            lines(canvas, globe.grid, gridPaint, closed = false)
            shape.rewind(); shape.fillType = Path.FillType.EVEN_ODD
            for (i in globe.land.indices) trace(globe.land[i])
            canvas.drawPath(shape, landPaint)
            lines(canvas, globe.borders, borderPaint, closed = false)
            if (filled.isNotEmpty()) {
                shape.rewind()
                for (i in filled.indices) trace(filled[i])
                canvas.drawPath(shape, visitedPaint)
                lines(canvas, filled, visitedLine, closed = true)
            }
            if (outline.isNotEmpty()) lines(canvas, outline, chosenLine, closed = true)
        }
        for (i in dark.indices) {
            shape.rewind(); shape.fillType = Path.FillType.EVEN_ODD
            ring(dark[i], sunBehind(i))
            canvas.drawPath(shape, nightPaint)
        }
        canvas.drawCircle(cx, cy, r, lightPaint)
        canvas.drawCircle(cx, cy, r, rimPaint)
        for (i in dots.indices) { turn(dotXyz, i, 1f); if (z > 0.02f) { canvas.drawCircle(x, y, 4.6f * dp, pinRing); canvas.drawCircle(x, y, 3.4f * dp, visitedPaint) } }
    }

    fun drawTop(canvas: android.graphics.Canvas, width: Float, height: Float, lat: Float, lon: Float, zoom: Float, clock: Float) {
        if (!aim(width, height, lat, lon, zoom)) return
        journeys(canvas, clock)
        boxed = 0
        pins(canvas)
    }

    /** [i]th point of [from], lifted to [height] radii from the middle, in screen terms. */
    private fun turn(from: FloatArray, i: Int, height: Float) {
        val ax = from[i * 3]; val ay = from[i * 3 + 1]; val az = from[i * 3 + 2]
        val deep = az * cosLon + ax * sinLon
        x = cx + r * height * (ax * cosLon - az * sinLon)
        y = cy - r * height * (ay * cosLat - deep * sinLat)
        z = height * (ay * sinLat + deep * cosLat)
    }

    private fun trace(round: Spheres.Round) {
        // The far side of a shape that goes all the way round behind has to be told apart from one that doesn't.
        val back = if (midLon > 0) midLon - 180f else midLon + 180f
        ring(round.xyz, round.ring?.holds(back, -midLat) == true)
    }

    /**
     * Adds a closed line to [shape]. Points behind the horizon move out to the edge of the ball, which keeps the shape
     * closed without cutting it. [behind] says that the point exactly opposite is inside: then inside and outside swap.
     */
    private fun ring(xyz: FloatArray, behind: Boolean) {
        val n = xyz.size / 3
        var front = 0
        for (i in 0 until n) { turn(xyz, i, 1f); px[i] = x; py[i] = y; pz[i] = z; if (z > 0) front++ }
        if (front == 0) return
        if (front == n) {
            shape.moveTo(px[0], py[0])
            for (i in 1 until n) shape.lineTo(px[i], py[i])
            shape.close(); return
        }
        for (i in 0 until n) if (pz[i] <= 0) {
            val dx = px[i] - cx; val dy = py[i] - cy; val out = r / hypot(dx, dy).coerceAtLeast(1e-3f)
            px[i] = cx + dx * out; py[i] = cy + dy * out
        }
        shape.moveTo(px[0], py[0])
        for (i in 1..n) {
            val now = if (i == n) 0 else i
            if (pz[now] <= 0 && pz[i - 1] <= 0) edge(px[i - 1], py[i - 1], px[now], py[now])
            shape.lineTo(px[now], py[now])
        }
        shape.close()
        if (behind) shape.addCircle(cx, cy, r, Path.Direction.CW)
    }

    /** Follows the edge of the ball between two points on it, the short way. */
    private fun edge(ax: Float, ay: Float, bx: Float, by: Float) {
        val dx = bx - ax; val dy = by - ay
        if (dx * dx + dy * dy < r * r * 0.01f) return
        val from = atan2(ay - cy, ax - cx)
        var swing = atan2(by - cy, bx - cx) - from
        if (swing > PI) swing -= 2 * PI.toFloat() else if (swing < -PI) swing += 2 * PI.toFloat()
        val steps = ceil(abs(swing) / 0.07f).toInt()
        for (s in 1 until steps) { val at = from + swing * s / steps; shape.lineTo(cx + r * cos(at), cy + r * sin(at)) }
    }

    /** Open or closed lines, only where they face us. */
    private fun lines(canvas: android.graphics.Canvas, rounds: List<Spheres.Round>, paint: Paint, closed: Boolean) {
        count = 0
        for (k in rounds.indices) {
            val xyz = rounds[k].xyz; val n = rounds[k].size; val cut = rounds[k].cut
            turn(xyz, if (closed) n - 1 else 0, 1f)
            var ax = x; var ay = y; var az = z
            for (i in (if (closed) 0 else 1) until n) {
                turn(xyz, i, 1f)
                if (az > 0 && z > 0 && (cut == null || !cut[i])) {
                    if (count + 4 > lines.size) { canvas.drawLines(lines, 0, count, paint); count = 0 }
                    lines[count++] = ax; lines[count++] = ay; lines[count++] = x; lines[count++] = y
                }
                ax = x; ay = y; az = z
            }
        }
        if (count > 0) canvas.drawLines(lines, 0, count, paint)
    }

    private fun way(arc: GlobeArc): FloatArray {
        val ends = FloatArray(6)
        Spheres.put(ends, 0, arc.fromLat.toFloat(), arc.fromLon.toFloat()); Spheres.put(ends, 1, arc.toLat.toFloat(), arc.toLon.toFloat())
        val angle = angle(arc.fromLat, arc.fromLon, arc.toLat, arc.toLon)
        val rise = if (arc.flight) (angle * 0.28f).coerceIn(0.015f, 0.36f) else 0f
        return FloatArray((STEPS + 1) * 3).also { out ->
            for (i in 0..STEPS) {
                val t = i / STEPS.toFloat()
                // Opposite points have no shortest way. Close together, a straight line is the same thing.
                val far = angle > 1e-3f && angle < 3.14f
                val a = if (far) sin((1 - t) * angle) / sin(angle) else 1 - t
                val b = if (far) sin(t * angle) / sin(angle) else t
                val high = 1 + rise * sin(PI.toFloat() * t)
                for (k in 0..2) out[i * 3 + k] = (ends[k] * a + ends[3 + k] * b) * high
            }
        }
    }

    private fun journeys(canvas: android.graphics.Canvas, clock: Float) {
        if (ways.isEmpty()) return
        val whole = starts[ways.size] + 1f
        val now = if (clock < 0) -1f else clock % whole
        for (i in ways.indices) {
            val way = ways[i]
            val part = if (now < 0) if (i == ways.lastIndex) 0.5f else -1f else ((now - starts[i]) / (starts[i + 1] - starts[i])).let { if (it in 0f..1f) it * it * (3 - 2 * it) else -1f }
            curve.rewind(); trail.rewind()
            var drawn = false; var lit = false
            for (s in 0..STEPS) {
                turn(way, s, 1f)
                val shown = z > 0 || (x - cx) * (x - cx) + (y - cy) * (y - cy) > r * r
                if (!shown) { drawn = false; lit = false; continue }
                if (drawn) curve.lineTo(x, y) else { curve.moveTo(x, y); drawn = true }
                val t = s / STEPS.toFloat()
                if (part >= 0 && t <= part && t > part - 0.45f) { if (lit) trail.lineTo(x, y) else { trail.moveTo(x, y); lit = true } } else lit = false
            }
            canvas.drawPath(curve, arcEdge)
            canvas.drawPath(curve, arcPaint)
            if (part >= 0) { if (now >= 0) canvas.drawPath(trail, trailPaint); rider(canvas, way, part, arcs[i].flight) }
        }
    }

    private fun rider(canvas: android.graphics.Canvas, way: FloatArray, part: Float, flight: Boolean) {
        val at = (part * STEPS).coerceIn(0f, STEPS - 0.001f); val i = at.toInt(); val rest = at - i
        turn(way, i, 1f); val ax = x; val ay = y; val az = z
        turn(way, i + 1, 1f)
        val mx = ax + (x - ax) * rest; val my = ay + (y - ay) * rest; val mz = az + (z - az) * rest
        if (mz < 0 && (mx - cx) * (mx - cx) + (my - cy) * (my - cy) < r * r) return
        // It grows out of the ground at the start and shrinks into it at the end.
        val size = dp * 0.95f * min(1f, 6f * min(part, 1 - part) + 0.25f)
        if (!flight) { canvas.drawCircle(mx, my, 5f * size, pinRing); canvas.drawCircle(mx, my, 3.4f * size, pinPaint); return }
        canvas.save()
        canvas.translate(mx, my); canvas.rotate(atan2(y - ay, x - ax) / DEGREE + 90f); canvas.scale(size, size)
        planeEdge.strokeWidth = 2.4f
        canvas.drawPath(plane, planeEdge); canvas.drawPath(plane, planePaint)
        canvas.restore()
    }

    private fun pins(canvas: android.graphics.Canvas) {
        placePins()
        for (i in pins.indices) {
            val face = faces[i]; val z = pinAt[i * 3 + 2]
            if (z < 0.03f) continue
            // Towards the edge a pin is seen from the side, so it is smaller.
            val size = dp * (0.6f + 0.4f * min(1f, z * 2.2f)); val x = pinAt[i * 3]; val y = pinAt[i * 3 + 1]
            if (face == null) {
                canvas.drawCircle(x, y + 0.8f * dp, 6.6f * size, pinShade); canvas.drawCircle(x, y, 5.8f * size, pinRing); canvas.drawCircle(x, y, 4f * size, pinPaint)
            } else {
                val radius = FACE * size
                canvas.drawCircle(x, y + 1.6f * dp, radius + 2.8f * size, pinShade); canvas.drawCircle(x, y, radius + 2.2f * size, pinRing)
                canvas.save(); canvas.translate(x, y); canvas.scale(radius * 2 / face.width, radius * 2 / face.width); canvas.drawBitmap(face, -face.width / 2f, -face.height / 2f, facePaint); canvas.restore()
            }
            box(x - 8 * dp, y - 8 * dp, x + 8 * dp, y + 8 * dp)
        }
        for (i in pins.indices) if (pinAt[i * 3 + 2] > 0.3f && pinWide[i] > 0) label(canvas, i)
    }

    private fun label(canvas: android.graphics.Canvas, i: Int) {
        val gap = (if (faces[i] == null) 9f else FACE + 7f) * dp
        val wide = pinWide[i]; val high = textPaint.textSize
        // Right of the pin, or left of it when something is in the way there. Without room for either it stays off.
        for (side in 0..1) {
            val left = if (side == 0) pinAt[i * 3] + gap else pinAt[i * 3] - gap - wide
            val base = pinAt[i * 3 + 1] + high * 0.35f
            if (left < 2 * dp || left + wide > cx * 2 - 2 * dp || !free(left, base - high, left + wide, base + high * 0.25f)) continue
            canvas.drawText(pins[i].label, left, base, textEdge); canvas.drawText(pins[i].label, left, base, textPaint)
            box(left, base - high, left + wide, base + high * 0.25f)
            return
        }
    }
    private fun box(l: Float, t: Float, r: Float, b: Float) { if (boxed + 4 <= boxes.size) { boxes[boxed++] = l; boxes[boxed++] = t; boxes[boxed++] = r; boxes[boxed++] = b } }
    private fun free(l: Float, t: Float, r: Float, b: Float): Boolean { for (i in 0 until boxed step 4) if (l < boxes[i + 2] && r > boxes[i] && t < boxes[i + 3] && b > boxes[i + 1]) return false; return true }

    fun pinAt(x: Float, y: Float): GlobePin? {
        var best = -1; var near = 26 * dp
        for (i in pins.indices) if (pinAt[i * 3 + 2] > 0.03f) hypot(pinAt[i * 3] - x, pinAt[i * 3 + 1] - y).let { if (it < near) { near = it; best = i } }
        return pins.getOrNull(best)
    }

    /** Latitude and longitude under a point of the screen, or null beside the globe. */
    fun placeAt(x: Float, y: Float): Pair<Double, Double>? {
        if (r <= 0) return null
        val a = (x - cx) / r; val b = (cy - y) / r; val flat = a * a + b * b
        if (flat > 1) return null
        val c = sqrt(1 - flat)
        return Math.toDegrees(asin((b * cosLat + c * sinLat).coerceIn(-1f, 1f)).toDouble()) to
            GlobeState.wrap(midLon + Math.toDegrees(atan2(a, c * cosLat - b * sinLat).toDouble()).toFloat()).toDouble()
    }

    /** Small countries win when the finger is almost on them. */
    fun countryAt(x: Float, y: Float): String? {
        val (lat, lon) = placeAt(x, y) ?: return null
        val world = globe?.world ?: return null
        val degrees = 57.2958f * dp / r
        world.lands.filter { it.rings.isEmpty() }.map { it to angle(lat, lon, it.lat.toDouble(), it.lon.toDouble()) / DEGREE }.minByOrNull { it.second }?.let { if (it.second < (if (it.first in dots) 14 else 7) * degrees) return it.first.iso }
        return world.countryAt(lat, lon, slack = 8 * degrees)
    }

    private fun face(photo: ImageBitmap): Bitmap? = photo.asAndroidBitmap().let { if (it.config == Bitmap.Config.HARDWARE) it.copy(Bitmap.Config.ARGB_8888, false) else it }?.let { picture ->
        val side = (FACE * 2 * dp).roundToInt().coerceAtLeast(8); val scale = side / min(picture.width, picture.height).toFloat()
        Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { out ->
            android.graphics.Canvas(out).drawCircle(side / 2f, side / 2f, side / 2f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                shader = BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(scale, scale); postTranslate((side - picture.width * scale) / 2, (side - picture.height * scale) / 2) }) }
            })
        }
    }

    /** Whether the point behind the globe lies in the [i]th step of the night. */
    private fun sunBehind(i: Int): Boolean { turn(sunAt, 0, 1f); return -z < -sin(NIGHT[i] * DEGREE) }

    companion object {
        /** How far the glow reaches, in radii. */
        const val GLOW = 1.17f
        private const val DEGREE = 0.017453292f
        private const val STEPS = 72
        private const val FACE = 17f
        private val NIGHT = FloatArray(9) { it * 1.75f }

        /** How large the ball is drawn. */
        fun radius(width: Float, height: Float, zoom: Float) = min(width, height) / 2 / GLOW * zoom

        private fun angle(latA: Double, lonA: Double, latB: Double, lonB: Double) = (Place("", "", latA, lonA).distance(Place("", "", latB, lonB)) / 6371).toFloat()

        /** Where the sun stands straight above, to about a degree. */
        fun sunOver(moment: Instant): Pair<Float, Float> {
            val time = moment.atOffset(ZoneOffset.UTC)
            val turn = 2 * PI * (time.dayOfYear - 1 + time.hour / 24.0) / 365.25
            val minutes = 229.18 * (0.000075 + 0.001868 * cos(turn) - 0.032077 * sin(turn) - 0.014615 * cos(2 * turn) - 0.040849 * sin(2 * turn))
            val lat = Math.toDegrees(0.006918 - 0.399912 * cos(turn) + 0.070257 * sin(turn) - 0.006758 * cos(2 * turn) + 0.000907 * sin(2 * turn))
            return lat.toFloat() to GlobeState.wrap((-15 * (time.hour + (time.minute + minutes) / 60 - 12)).toFloat())
        }

        private fun circleAround(lat: Float, lon: Float, degrees: Float): FloatArray = FloatArray(72 * 3).also { out ->
            // The circle lies around the point opposite the sun.
            val a = -lat * DEGREE; val b = (lon + 180f) * DEGREE; val far = degrees * DEGREE
            for (i in 0 until 72) {
                val way = i * 5f * DEGREE
                val north = asin((sin(a) * cos(far) + cos(a) * sin(far) * cos(way)).coerceIn(-1f, 1f))
                val east = b + atan2(sin(way) * sin(far) * cos(a), cos(far) - sin(a) * sin(north))
                Spheres.put(out, i, north / DEGREE, east / DEGREE)
            }
        }
    }
}
