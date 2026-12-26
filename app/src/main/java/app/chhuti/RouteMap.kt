package app.chhuti

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.draw.clipToBounds
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.*
import java.io.File

private fun Place.point() = GeoPoint(lat.coerceIn(-85.0,85.0),lon)

private fun MapView.numberIcon(index: Int): BitmapDrawable {
    val size = (resources.displayMetrics.density * 36).toInt()
    val b = Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888)
    val c = Canvas(b)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val r = size/2f
    p.color = android.graphics.Color.WHITE
    c.drawCircle(r,r,r,p)
    p.color = pine.toArgb()
    c.drawCircle(r,r,r*0.87f,p)
    p.textSize = r*0.82f
    p.color = android.graphics.Color.WHITE
    p.textAlign = Paint.Align.CENTER
    p.isFakeBoldText = true
    c.drawText(index.toString(),r,r-(p.descent()+p.ascent())/2,p)
    return BitmapDrawable(resources,b)
}

@Composable
fun ColumnScope.RouteMap(route: List<Stop>, base: Place?, edit: (Stop) -> Unit, add: (Place) -> Unit, search: () -> Unit, explore: () -> Unit) {
    val ctx = LocalContext.current
    val onAdd by rememberUpdatedState(add)
    val onEdit by rememberUpdatedState(edit)
    var overview by rememberSaveable { mutableStateOf(false) }
    var reset by remember { mutableIntStateOf(0) }
    val points = route.map { it.place.point() }
    val center = points.firstOrNull() ?: base?.point() ?: GeoPoint(23.81,90.41)
    Box(Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
        key(route, base, reset) {
            AndroidView(modifier = Modifier.fillMaxSize(), factory = { context ->
                Configuration.getInstance().apply {
                    userAgentValue = "Chhuti/3.2 (app.chhuti; https://github.com/zarifceo/cchuti)"
                    osmdroidBasePath = File(context.cacheDir,"map")
                    osmdroidTileCache = File(osmdroidBasePath,"tiles").apply { mkdirs() }
                }
                MapView(context).apply {
                    setTileSource(TileSourceFactory.MAPNIK)
                    setMultiTouchControls(true)
                    zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER)
                    controller.setZoom(13.0)
                    controller.setCenter(center)
                    overlays.add(MapEventsOverlay(object: MapEventsReceiver {
                        override fun singleTapConfirmedHelper(p: GeoPoint) = false
                        override fun longPressHelper(p: GeoPoint): Boolean {
                            onAdd(Place("Dropped pin", "%.4f, %.4f".format(p.latitude,p.longitude),p.latitude,p.longitude))
                            return true
                        }
                    }))
                    if (points.size > 1 && route.first().date.isNotEmpty()) overlays.add(Polyline(this).apply {
                        setPoints(points)
                        outlinePaint.color = ChhutiRed.toArgb()
                        outlinePaint.strokeWidth = resources.displayMetrics.density*3
                    })
                    points.forEachIndexed { i, point ->
                        overlays.add(Marker(this).also { marker ->
                            marker.position = point
                            marker.setAnchor(0.5f,0.5f)
                            marker.icon = numberIcon(i+1)
                            marker.setOnMarkerClickListener { _,_ -> onEdit(route[i]); true }
                        })
                    }
                    if (points.size > 1) post {
                        if (width > 0 && height > 0) zoomToBoundingBox(BoundingBox.fromGeoPoints(points),false,
                            (resources.displayMetrics.density * 84).toInt(),17.0,null)
                    }
                }
            }, onRelease = { it.onDetach() }, update = {})
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            FilledTonalButton({ overview = true }, colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color.White, contentColor = pine)) { Text("${route.size} stops") }
            FilledIconButton({ reset++ }) { Icon(Icons.Outlined.CenterFocusStrong, "Fit route") }
        }
        Text("© OpenStreetMap contributors", fontSize = 11.sp, modifier = Modifier.align(Alignment.BottomEnd)
            .background(Color.White).clickable { ctx.openOfficialPage("https://www.openstreetmap.org/copyright") }.padding(5.dp))
    }
    Column(Modifier.padding(15.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Caption("Long press to drop a pin. Lines show direct distances. Street tiles need internet.")
        DiscoverButton(explore)
        PrimaryButton("Find a place") { search() }
    }
    if (overview) Sheet("Map stops", { overview = false }) {
        if (route.isEmpty()) Caption("No pins yet. Long press on the map to start.")
        route.forEachIndexed { i, stop ->
            Text("${i+1}.  ${stop.place.name}", Modifier.fillMaxWidth().clickable { overview = false; edit(stop) }.padding(10.dp))
        }
    }
}
