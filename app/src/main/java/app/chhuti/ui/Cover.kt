package app.chhuti.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.min
import java.io.File

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.chhuti.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** Decoded pictures, by asset path or web address. A twelfth of the app's memory at most. */
private object Pictures {
    private val held = object : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 12).toInt()) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    private val missing = mutableSetOf<String>()

    fun held(key: String): ImageBitmap? = held.get(key)
    fun isMissing(key: String) = synchronized(missing) { key in missing }

    suspend fun cover(context: Context, id: String): ImageBitmap? = withContext(Dispatchers.IO) {
        val path = "destinations/covers/$id.webp"
        held.get(path) ?: try {
            context.assets.open(path).use(BitmapFactory::decodeStream)?.asImageBitmap()?.also { held.put(path, it) }
        } catch (_: FileNotFoundException) { synchronized(missing) { missing += path }; null }
    }

    suspend fun web(context: Context, url: String): ImageBitmap? = held.get(url) ?: (cache ?: PictureCache(File(context.cacheDir, "pictures")).also { cache = it }).bytes(url, ::photoBytes).let { bytes ->
        withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()?.also { held.put(url, it) } }
    }
    private var cache: PictureCache? = null
}

/**
 * The picture for a guide or route [id]: the one that travels with the app, then the credited one from Wikimedia. Places
 * without either get a drawn landscape that fits their [themes], so a trip to any city in the world has a face, also offline.
 */
@Composable internal fun Cover(id: String?, seed: String, themes: List<String>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val path = "destinations/covers/$id.webp"
    var picture by remember(path) { mutableStateOf(Pictures.held(path)) }
    var missing by remember(path) { mutableStateOf(id == null || Pictures.isMissing(path)) }
    LaunchedEffect(path) { if (picture == null && !missing) { picture = Pictures.cover(context, id!!); missing = picture == null } }
    Box(modifier.clipToBounds()) {
        picture?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: if (missing) Photo(LocalStage.current.content.gallery.guide(id), null, Modifier.fillMaxSize()) { Scenery(seed, themes, Modifier.fillMaxSize()) }
            else Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh))
    }
}

/** A credited photo that fades in over [instead], which also stays when there is no photo or no connection. */
@Composable internal fun Photo(shot: Shot?, label: String?, modifier: Modifier = Modifier, width: Int = 960, instead: @Composable () -> Unit) {
    val url = shot?.url(width).orEmpty()
    if (url.isEmpty()) Box(modifier) { instead() } else UrlPhoto(url, label, modifier, instead)
}

@Composable internal fun UrlPhoto(url: String, label: String?, modifier: Modifier = Modifier, instead: @Composable () -> Unit = {}) {
    val context = LocalContext.current
    val start = remember(url) { Pictures.held(url) }
    val picture by produceState(start, url) { if (value == null) value = try { Pictures.web(context, url) } catch (_: java.io.IOException) { null } }
    val shown by animateFloatAsState(if (picture != null) 1f else 0f, tween(if (start != null) 0 else 320), label = "photo")
    Box(modifier.clipToBounds().background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        if (shown < 1f) instead()
        picture?.let { Image(it, label, Modifier.fillMaxSize().graphicsLayer { alpha = shown }, contentScale = ContentScale.Crop) }
    }
}

/** The face of any place: its own photo, its city's cover, or a coloured tile with the sign for what it is. */
@Composable internal fun PlacePhoto(place: Place, modifier: Modifier = Modifier, width: Int = 500) {
    val atlas = LocalStage.current.atlas
    val point = remember(place) { atlas.pointFor(place) }
    val guide = remember(place) { if (point == null) atlas.guideFor(place)?.takeIf { it.id == place.guide || it.place.sameAs(place) } else null }
    if (guide != null) { Cover(guide, modifier); return }
    val id = remember(place) { place.guide?.takeIf { '/' in it } ?: point?.let { p -> atlas.guides.find { g -> g.places.any { it === p } }?.let { "${it.id}/${p.id}" } } }
    Photo(LocalStage.current.content.gallery.place(id), null, modifier, width) { KindTile(point?.kind ?: "sight", place.name) }
}

private val tiles = listOf(Color(0xFF0B7A75) to Color(0xFF5CC8B8), Color(0xFFD8573A) to Color(0xFFFFB27A), Color(0xFF3E5C9A) to Color(0xFF8FB4E8), Color(0xFF9A5B13) to Color(0xFFF2C063), Color(0xFF6A3D7C) to Color(0xFFD295B9))

@Composable internal fun KindTile(kind: String, seed: String, modifier: Modifier = Modifier.fillMaxSize()) {
    val (deep, soft) = tiles[Math.floorMod(seed.hashCode(), tiles.size)]
    BoxWithConstraints(modifier.background(Brush.linearGradient(listOf(soft, deep)))) {
        // On a large tile words often stand below, so the sign moves up.
        Icon(kindIcon(kind), null, Modifier.align(if (maxHeight > 130.dp) BiasAlignment(0f, -0.4f) else Alignment.Center).size(min(maxWidth, maxHeight) * 0.42f), tint = Color.White.copy(alpha = 0.92f))
    }
}

@Composable internal fun Cover(guide: Guide, modifier: Modifier = Modifier) = Cover(guide.id, guide.id, guide.themes, modifier)

/** The base city's cover, or a drawn one. */
@Composable internal fun Cover(trip: Trip, atlas: Atlas, modifier: Modifier = Modifier) {
    val guide = atlas.guideFor(trip.basePlace())
    Cover(guide?.id, trip.basePlace()?.name ?: trip.name, guide?.themes ?: listOf("city"), modifier)
}

/** A photo from the web. [failed] is told once when it can't be shown. */
@Composable internal fun WebPicture(url: String, label: String, modifier: Modifier = Modifier, failed: () -> Unit = {}) {
    val context = LocalContext.current
    val picture by produceState(Pictures.held(url), url) {
        if (value == null) value = try { Pictures.web(context, url).also { if (it == null) failed() } } catch (_: java.io.IOException) { failed(); null }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        picture?.let { Image(it, label, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

/** A little depth over a whole cover. The words on it bring their own darkness, see [caption]. */
internal val shade = Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.16f), 0.4f to Color.Black.copy(alpha = 0.04f), 1f to Color.Black.copy(alpha = 0.24f))

/**
 * For the white words at the foot of a cover. The ground is dark enough before the first line, however tall the words get,
 * so they stay readable on any picture. The fade begins well above the words and gathers slowly, so no edge can be seen.
 * [clear] keeps the words away from what sits at the top of the cover.
 */
internal fun Modifier.caption(clear: Dp = 32.dp, fade: Dp = 88.dp): Modifier = fillMaxWidth().drawBehind {
    val from = (clear - 32.dp - fade).toPx()
    val tall = (size.height - from).coerceAtLeast(1f)
    val solid = (((clear - 4.dp).toPx() - from) / tall).coerceIn(0.01f, 0.9f)
    fun dark(alpha: Float) = Color.Black.copy(alpha = alpha)
    drawRect(Brush.verticalGradient(0f to Color.Transparent, solid * 0.25f to dark(0.05f), solid * 0.5f to dark(0.18f), solid * 0.75f to dark(0.37f), solid to dark(0.53f), 1f to dark(0.72f), startY = from, endY = size.height), Offset(0f, from), Size(size.width, tall))
}.padding(top = clear)

// The drawn landscapes. Everything comes from the place's name, so it always looks the same.

private class Mood(val top: Color, val low: Color, val sun: Color, val far: Color, val near: Color)
private val moods = listOf(
    Mood(Color(0xFF2B7A8C), Color(0xFFFFD9A8), Color(0xFFFFF1CF), Color(0xFF3F8B87), Color(0xFF0C4A49)),
    Mood(Color(0xFFD0553B), Color(0xFFFFD08A), Color(0xFFFFF0C4), Color(0xFF9A4A4B), Color(0xFF3C2A3E)),
    Mood(Color(0xFF38618C), Color(0xFFF7C6B0), Color(0xFFFFE6CF), Color(0xFF55708F), Color(0xFF1D3450)),
    Mood(Color(0xFF1F7A6B), Color(0xFFE5E9B8), Color(0xFFFFFBDD), Color(0xFF4C9B78), Color(0xFF134C3F)),
)

@Composable private fun Scenery(seed: String, themes: List<String>, modifier: Modifier) {
    val random = Random(seed.hashCode())
    val mood = moods[random.nextInt(moods.size)]
    val sun = 0.18f + random.nextFloat() * 0.62f
    val turn = random.nextFloat() * 6f
    val heights = List(16) { 0.10f + random.nextFloat() * 0.24f }
    Canvas(modifier) {
        drawRect(Brush.verticalGradient(listOf(mood.top, mood.low), endY = size.height * 0.75f))
        drawCircle(mood.sun.copy(alpha = 0.25f), size.minDimension * 0.24f, Offset(size.width * sun, size.height * 0.42f))
        drawCircle(mood.sun, size.minDimension * 0.13f, Offset(size.width * sun, size.height * 0.42f))
        val sea = "beach" in themes
        val peaks = "mountains" in themes
        ridge(mood.far.copy(alpha = 0.55f), 0.56f, if (peaks) 0.20f else 0.08f, turn, if (peaks) 2.3f else 1.2f, sharp = peaks)
        if (sea) {
            drawRect(mood.far, Offset(0f, size.height * 0.64f), Size(size.width, size.height * 0.36f))
            repeat(4) { i -> ridge(Color.White.copy(alpha = 0.10f + i * 0.03f), 0.68f + i * 0.08f, 0.008f, turn + i, 5f, thin = true) }
            ridge(mood.near, 0.95f, 0.05f, turn + 2, 0.8f)
        } else {
            ridge(mood.far, 0.68f, if (peaks) 0.13f else 0.07f, turn + 1.7f, if (peaks) 3.1f else 1.7f, sharp = peaks)
            if ("city" in themes || themes.isEmpty()) heights.forEachIndexed { i, height ->
                val wide = size.width / heights.size
                drawRect(mood.near.copy(alpha = 0.86f), Offset(i * wide, size.height * (0.90f - height)), Size(wide * 0.86f, size.height))
            }
            ridge(mood.near, 0.88f, 0.05f, turn + 3, 1.1f)
        }
    }
}

private fun DrawScope.ridge(color: Color, level: Float, swing: Float, turn: Float, waves: Float, sharp: Boolean = false, thin: Boolean = false) {
    val path = Path()
    val steps = 60
    for (i in 0..steps) {
        val x = i / steps.toFloat()
        val angle = x * waves * 2 * PI.toFloat() + turn
        val lift = if (sharp) 1 - 2 * kotlin.math.abs(((angle / PI.toFloat()) % 2 + 2) % 2 - 1) + 0.25f * sin(angle * 3.7f) else sin(angle) * 0.7f + sin(angle * 2.3f) * 0.3f
        val y = size.height * (level - swing * lift)
        if (i == 0) path.moveTo(0f, y) else path.lineTo(x * size.width, y)
    }
    if (thin) { drawPath(path, color, style = androidx.compose.ui.graphics.drawscope.Stroke(size.height * 0.008f)); return }
    path.lineTo(size.width, size.height); path.lineTo(0f, size.height); path.close()
    drawPath(path, color)
}
