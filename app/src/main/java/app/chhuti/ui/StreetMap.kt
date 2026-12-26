package app.chhuti.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.chhuti.*
import app.chhuti.R
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.style.expressions.Expression.*
import org.maplibre.android.style.layers.*
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Point
import kotlin.math.roundToInt

/** The map library starts once per process, and says who is asking like every other request of this app. */
private var started = false
private fun start(context: Context) {
    if (started) return
    started = true
    MapLibre.getInstance(context.applicationContext)
    HttpRequestUtil.setOkHttpClient(OkHttpClient.Builder().addInterceptor { chain -> chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build()) }.build())
}

/** Shown under the stops when the streets can't be loaded. */
private fun blank(color: Int) = """{"version":8,"sources":{},"layers":[{"id":"ground","type":"background","paint":{"background-color":"${"#%06x".format(color and 0xffffff)}"}}]}"""

private const val PINS = "chhuti-pins"
private const val WAYS = "chhuti-ways"
private const val SIGHTS = "chhuti-sights"

/** Streets from OpenFreeMap, drawn by MapLibre. Areas somebody has looked at stay on the phone for a while. */
@Composable internal fun StreetMap(picture: Picture, picked: String?, fit: Int, events: MapEvents, modifier: Modifier) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val dark = LocalDark.current
    val scheme = MaterialTheme.colorScheme
    val life = LocalLifecycleOwner.current.lifecycle
    val held = remember {
        start(context)
        // A texture moves and fades with the page around it, which the faster surface can't.
        MapView(context, MapLibreMapOptions.createFromAttributes(context).textureMode(true).logoEnabled(false).attributionEnabled(false).rotateGesturesEnabled(false).tiltGesturesEnabled(false)).apply { onCreate(null) }
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var missing by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val now by rememberUpdatedState(events)
    val ground = scheme.surfaceContainerHigh.toArgb()
    /** Where the traveller last left the map, for as long as the same stops are on it. */
    var camera by rememberSaveable(picture.pins.map { it.id }) { mutableStateOf<List<Double>?>(null) }
    var fitted by remember(picture.pins.map { it.id }) { mutableStateOf(false) }

    DisposableEffect(held, life) {
        val follow = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> held.onStart(); Lifecycle.Event.ON_RESUME -> held.onResume()
                Lifecycle.Event.ON_PAUSE -> held.onPause(); Lifecycle.Event.ON_STOP -> held.onStop()
                else -> Unit
            }
        }
        life.addObserver(follow)
        held.getMapAsync { ready ->
            ready.uiSettings.isCompassEnabled = false
            ready.setMaxZoomPreference(19.0)
            fun near(at: LatLng, reach: Float) = ready.projection.toScreenLocation(at).let { RectF(it.x - reach, it.y - reach, it.x + reach, it.y + reach) }
            ready.addOnMapClickListener { at ->
                val pin = ready.queryRenderedFeatures(near(at, 10 * density), PINS).firstOrNull()?.getStringProperty("id")
                if (pin != null) now.pin(pin) else {
                    val names = listOf("name_en", "name:en", "name:latin", "name")
                    ready.queryRenderedFeatures(near(at, 14 * density)).firstOrNull { found -> found.geometry() is Point && names.any(found::hasProperty) }?.let { found ->
                        val point = found.geometry() as Point
                        now.spot(Place(names.first(found::hasProperty).let(found::getStringProperty), "", point.latitude(), point.longitude()))
                    }
                }
                true
            }
            ready.addOnMapLongClickListener { at -> now.spot(Place("", "", at.latitude, at.longitude)); true }
            map = ready
        }
        onDispose {
            life.removeObserver(follow)
            if (life.currentState.isAtLeast(Lifecycle.State.RESUMED)) held.onPause()
            if (life.currentState.isAtLeast(Lifecycle.State.STARTED)) held.onStop()
            held.onDestroy()
        }
    }
    DisposableEffect(held, map) {
        val failed = MapView.OnDidFailLoadingMapListener { if (style == null && !missing) { missing = true; map?.setStyle(Style.Builder().fromJson(blank(ground))) { style = it } } }
        held.addOnDidFailLoadingMapListener(failed)
        onDispose { held.removeOnDidFailLoadingMapListener(failed) }
    }
    LaunchedEffect(map, dark, attempt) {
        val ready = map ?: return@LaunchedEffect
        style = null
        missing = false
        ready.setStyle(Style.Builder().fromUri(if (dark) BuildConfig.MAP_DARK else BuildConfig.MAP_LIGHT)) { style = it }
    }
    LaunchedEffect(style, picture, picked, scheme, dark) {
        val on = style ?: return@LaunchedEffect
        val ready = map ?: return@LaunchedEffect
        if (on.getSource(PINS) == null) on.addLayers(dark, scheme.primary.toArgb(), scheme.onSurface.toArgb(), scheme.surface.toArgb())
        val font = ResourcesCompat.getFont(context, R.font.anek_bangla_bold)
        val pins = picture.pins.sortedBy { it.id == picked }.map { pin ->
            val chosen = pin.id == picked
            val icon = "pin-${pin.label}-$chosen"
            val (back, front) = if (chosen) scheme.secondary to scheme.onSecondary else if (pin.label.isEmpty()) scheme.outline to scheme.surface else scheme.primary to scheme.onPrimary
            if (on.getImage(icon) == null) on.addImage(icon, drawPin(pin.label, back.toArgb(), front.toArgb(), scheme.surface.toArgb(), density, chosen, font))
            feature("Point", JsonArray(listOf(JsonPrimitive(pin.place.lon), JsonPrimitive(pin.place.lat))), mapOf("id" to JsonPrimitive(pin.id), "icon" to JsonPrimitive(icon)))
        }
        on.getSourceAs<GeoJsonSource>(PINS)?.setGeoJson(collection(pins))
        on.getSourceAs<GeoJsonSource>(WAYS)?.setGeoJson(collection(picture.ways.map { way ->
            feature("LineString", JsonArray(way.points.map { (lat, lon) -> JsonArray(listOf(JsonPrimitive(lon), JsonPrimitive(lat))) }), mapOf("streets" to JsonPrimitive(way.streets)))
        }))
        if (!fitted) { fitted = true; camera?.let { (lat, lon, zoom) -> ready.cameraPosition = CameraPosition.Builder().target(LatLng(lat, lon)).zoom(zoom).build() } ?: ready.show(picture, density, moving = false) }
    }
    LaunchedEffect(fit) { if (fitted) map?.show(picture, density, moving = true) }
    LaunchedEffect(picked, map) {
        val pin = picture.pins.find { it.id == picked } ?: return@LaunchedEffect
        map?.easeCamera(CameraUpdateFactory.newLatLngZoom(LatLng(pin.place.lat, pin.place.lon), maxOf(map!!.cameraPosition.zoom, 13.0)), 450)
    }
    DisposableEffect(map, picture.pins.map { it.id }) {
        val ready = map ?: return@DisposableEffect onDispose { }
        val rest = MapLibreMap.OnCameraIdleListener { if (fitted) ready.cameraPosition.let { at -> at.target?.let { camera = listOf(it.latitude, it.longitude, at.zoom) } } }
        ready.addOnCameraIdleListener(rest)
        onDispose { ready.removeOnCameraIdleListener(rest) }
    }
    Box(modifier) {
        AndroidView({ held }, Modifier.fillMaxSize())
        NoStreets(missing) { attempt++ }
    }
}

/** Puts everything on the map into view, clear of the days and buttons above and the cards and Astra below. */
private fun MapLibreMap.show(picture: Picture, density: Float, moving: Boolean) {
    val points = picture.pins.map { LatLng(it.place.lat, it.place.lon) }.distinct()
    val update = when {
        points.size > 1 -> CameraUpdateFactory.newLatLngBounds(LatLngBounds.Builder().includes(points).build(), (40 * density).roundToInt(), (84 * density).roundToInt(), (76 * density).roundToInt(), (232 * density).roundToInt())
        points.size == 1 -> CameraUpdateFactory.newLatLngZoom(points.first(), 14.0)
        picture.center != null -> CameraUpdateFactory.newLatLngZoom(LatLng(picture.center.lat, picture.center.lon), 11.5)
        else -> CameraUpdateFactory.newLatLngZoom(LatLng(23.81, 90.41), 5.0)
    }
    if (moving) easeCamera(update, 500) else moveCamera(update)
    // Two stops in the same street would otherwise fill the screen with one house.
    if (!moving && cameraPosition.zoom > 16) moveCamera(CameraUpdateFactory.zoomTo(16.0))
}

private fun Style.addLayers(dark: Boolean, line: Int, ink: Int, halo: Int) {
    addSource(GeoJsonSource(WAYS))
    addSource(GeoJsonSource(PINS))
    // The dark style has no shops or sights of its own, and they are what a traveller taps on.
    if (dark && getSource("openmaptiles") != null) addLayer(SymbolLayer(SIGHTS, "openmaptiles").apply {
        sourceLayer = "poi"
        minZoom = 14.5f
        setFilter(all(has("name"), lte(toNumber(coalesce(get("rank"), literal(99))), literal(25))))
        setProperties(textField(coalesce(get("name_en"), get("name:latin"), get("name"))), textFont(arrayOf("Noto Sans Regular")), textSize(11.5f), textColor(ink), textHaloColor(halo), textHaloWidth(1.2f), textMaxWidth(8f), textOptional(true))
    })
    val below = layers.firstOrNull { it is SymbolLayer }?.id
    fun line(id: String, streets: Boolean) = LineLayer(id, WAYS).apply {
        setFilter(eq(get("streets"), literal(streets)))
        setProperties(lineColor(line), lineWidth(if (streets) 4.5f else 2.5f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND), lineOpacity(if (streets) 0.85f else 0.7f))
        if (!streets) setProperties(lineDasharray(arrayOf(0.6f, 2.2f)))
    }
    for (layer in listOf(line("$WAYS-guessed", false), line("$WAYS-streets", true))) if (below == null) addLayer(layer) else addLayerBelow(layer, below)
    addLayer(SymbolLayer(PINS, PINS).withProperties(iconImage(get("icon")), iconAllowOverlap(true), iconIgnorePlacement(true)))
}

private fun feature(kind: String, at: JsonArray, properties: Map<String, JsonElement>) = buildJsonObject {
    put("type", "Feature")
    putJsonObject("geometry") { put("type", kind); put("coordinates", at) }
    put("properties", JsonObject(properties))
}
private fun collection(features: List<JsonObject>) = buildJsonObject { put("type", "FeatureCollection"); put("features", JsonArray(features)) }.toString()

private fun drawPin(label: String, back: Int, front: Int, edge: Int, density: Float, big: Boolean, font: android.graphics.Typeface?): Bitmap {
    val size = ((if (big) 42 else if (label.isEmpty()) 22 else 34) * density).roundToInt()
    val middle = size / 2f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    return createBitmap(size, size).apply {
        this.density = (density * 160).roundToInt()
        val canvas = Canvas(this)
        paint.color = edge
        canvas.drawCircle(middle, middle, middle, paint)
        paint.color = back
        canvas.drawCircle(middle, middle, middle - 2.5f * density, paint)
        if (label.isEmpty()) return@apply
        paint.color = front
        paint.typeface = font
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = middle * if (label.length > 2) 0.8f else 1.05f
        canvas.drawText(label, middle, middle - (paint.ascent() + paint.descent()) / 2, paint)
    }
}
