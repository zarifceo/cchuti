package app.chhuti.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import app.chhuti.R
import java.time.LocalTime
import kotlin.math.*

// The pieces that give every screen the same face. Screens put these together and don't draw their own versions.

/** Free room at the foot of a tab, so its last line can scroll clear of the floating bar. */
internal val LocalRoom = compositionLocalOf { 28.dp }

/** A soft shadow by day. At night shadows can't be seen, so a thin edge does the same job. */
@Composable internal fun Modifier.lift(shape: Shape, height: Dp = 14.dp): Modifier =
    if (LocalDark.current) border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
    else shadow(height, shape, clip = false, ambientColor = Color(0x1F0E3A4A), spotColor = Color(0x2E0E3A4A))

// Light

/** The colours of the sky outside at [hour], from top to bottom. The last one is always the screen's own ground. */
@Composable internal fun skyColors(hour: Int = remember { LocalTime.now().hour }): List<Color> {
    val ground = MaterialTheme.colorScheme.background
    // Dark stays grey at every hour, with a breath of warmth when the sun is low.
    return if (LocalDark.current) when (hour) {
        in 5..8 -> listOf(Color(0xFF322E2C), ground, ground)
        in 9..16 -> listOf(Color(0xFF2A2C2E), ground, ground)
        in 17..19 -> listOf(Color(0xFF332E2D), ground, ground)
        else -> listOf(Color(0xFF242527), ground, ground)
    } else when (hour) {
        in 5..8 -> listOf(Color(0xFFFFD3B5), Color(0xFFFFE9D9), ground)
        in 9..16 -> listOf(Color(0xFFA9DDF2), Color(0xFFDDF2F7), ground)
        in 17..19 -> listOf(Color(0xFFFFB38F), Color(0xFFFFDDC4), ground)
        else -> listOf(Color(0xFFB9C8F0), Color(0xFFE3E8F8), ground)
    }
}

/** A sky that fades into the page. Sits behind the top of a tab. */
@Composable internal fun Sky(modifier: Modifier = Modifier, height: Dp = 340.dp) {
    val colors = skyColors()
    val glow = if (LocalDark.current) Color(0x10FFFFFF) else Color(0x8CFFFFFF)
    Canvas(modifier.fillMaxWidth().height(height)) {
        drawRect(Brush.verticalGradient(colors))
        drawCircle(Brush.radialGradient(listOf(glow, Color.Transparent), Offset(size.width * 0.86f, size.height * 0.16f), size.width * 0.5f), size.width * 0.5f, Offset(size.width * 0.86f, size.height * 0.16f))
    }
}

/** Astra's own colours. They appear nowhere else, so anything in them is her work. */
internal val aurora = listOf(Color(0xFFFF7A59), Color(0xFFFFB648), Color(0xFF2EC4B0), Color(0xFF4C8DFF), Color(0xFFFF7A59))
internal val auroraLine: Brush get() = Brush.linearGradient(aurora.take(4))

/** Astra, the guide: a small living light. It turns slowly, and faster while she is [thinking]. [still] is for places that are always on the screen, where moving would only cost battery. */
@Composable internal fun Orb(size: Dp, modifier: Modifier = Modifier, thinking: Boolean = false, still: Boolean = false) {
    if (still) { OrbPicture(size, modifier, { 0f }, { 1f }); return }
    val time = rememberInfiniteTransition(label = "orb")
    val turn = time.animateFloat(0f, 360f, infiniteRepeatable(tween(if (thinking) 2600 else 14_000, easing = LinearEasing)), label = "turn")
    val breath = time.animateFloat(0.94f, 1f, infiniteRepeatable(tween(if (thinking) 620 else 2600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breath")
    OrbPicture(size, modifier, { turn.value }, { breath.value })
}

@Composable private fun OrbPicture(size: Dp, modifier: Modifier, turn: () -> Float, breath: () -> Float) {
    Canvas(modifier.size(size)) {
        val r = this.size.minDimension / 2 * breath()
        rotate(turn()) {
            drawCircle(Brush.sweepGradient(aurora), r)
            drawCircle(Brush.radialGradient(listOf(Color(0xE6FFFFFF), Color.Transparent), Offset(center.x - r * 0.34f, center.y - r * 0.38f), r * 0.95f), r)
            drawCircle(Brush.radialGradient(listOf(Color(0x99FF5E7A), Color.Transparent), Offset(center.x + r * 0.45f, center.y + r * 0.4f), r * 0.8f), r)
        }
        drawCircle(Brush.radialGradient(0.62f to Color.Transparent, 1f to Color(0x40FFFFFF)), r)
        val star = Path().apply {
            val s = r * 0.42f
            moveTo(center.x, center.y - s); quadraticTo(center.x, center.y, center.x + s, center.y); quadraticTo(center.x, center.y, center.x, center.y + s)
            quadraticTo(center.x, center.y, center.x - s, center.y); quadraticTo(center.x, center.y, center.x, center.y - s); close()
        }
        drawPath(star, Color.White)
    }
}

/** A thin ring in Astra's colours around something she made or offers. */
@Composable internal fun Modifier.auroraEdge(shape: Shape = MaterialTheme.shapes.medium, width: Dp = 1.5.dp) = border(width, auroraLine, shape)

/**
 * The way to Astra from any screen: one line that already says something useful here. [prompts] are real next steps and
 * each opens with that request, so nobody has to think of what to type.
 */
@Composable internal fun AstraBar(hint: String, modifier: Modifier = Modifier, prompts: List<String> = emptyList(), onPrompt: (String) -> Unit = {}, onClick: () -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(onClick, Modifier.fillMaxWidth().lift(CircleShape).auroraEdge(CircleShape), shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
            Row(Modifier.heightIn(min = 58.dp).padding(start = 9.dp, end = 16.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Orb(40.dp)
                Text(hint, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Rounded.ArrowUpward, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (prompts.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { prompts.forEach { text -> Pill(text) { onPrompt(text) } } }
    }
}

// Small things

@Composable internal fun Pill(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, on: Boolean = false, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(onClick, modifier.semantics { if (on) selected = true }, shape = CircleShape, color = if (on) scheme.onSurface else scheme.surfaceContainerLowest, contentColor = if (on) scheme.surface else scheme.onSurface,
        border = if (on) null else BorderStroke(1.dp, scheme.outlineVariant)) {
        Row(Modifier.heightIn(min = 44.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            if (icon != null) Icon(icon, null, Modifier.size(18.dp))
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** A round picture-like tile with a word below, for the ways into something. */
@Composable internal fun Door(icon: ImageVector, label: String, modifier: Modifier = Modifier, back: Color = MaterialTheme.colorScheme.secondaryContainer, front: Color = MaterialTheme.colorScheme.onSecondaryContainer, onClick: () -> Unit) {
    Column(modifier.widthIn(min = 72.dp).clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp, horizontal = 2.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(Modifier.size(56.dp).background(back, MaterialTheme.shapes.medium), Alignment.Center) { Icon(icon, null, Modifier.size(27.dp), tint = front) }
        Text(label, style = MaterialTheme.typography.labelMedium.fitted(1.5f), textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

/** One number that matters, with what it counts. */
@Composable internal fun Stat(value: String, label: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface) =
    Column(modifier) { Text(value, color = color, style = MaterialTheme.typography.headlineMedium, maxLines = 1); Hint(label) }

/** A big heading with an optional line below it, for the top of a tab. */
@Composable internal fun Title(text: String, modifier: Modifier = Modifier, line: String? = null, end: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall)
            if (line != null) Text(line, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        end()
    }
}

/** A heading with cards that slide sideways. */
@Composable internal fun Rail(title: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}, gap: Dp = 12.dp, items: LazyListScope.() -> Unit) {
    Column(modifier) {
        Section(title, Modifier.padding(start = 20.dp, end = 10.dp), action, onAction)
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(gap), content = items)
    }
}

/** A picture card with white words at its foot. [top] sits over the picture's upper edge. */
@Composable internal fun PhotoCard(title: String, modifier: Modifier = Modifier, line: String? = null, shape: Shape = MaterialTheme.shapes.medium, big: Boolean = false,
                                   picture: @Composable (Modifier) -> Unit, top: @Composable BoxScope.() -> Unit = {}, onClick: () -> Unit) {
    Box(modifier.lift(shape).clip(shape).clickable(role = Role.Button, onClick = onClick)) {
        picture(Modifier.matchParentSize())
        Box(Modifier.matchParentSize().background(shade))
        top()
        Column(Modifier.align(Alignment.BottomStart).caption(fade = 64.dp).padding(start = 12.dp, end = 10.dp, bottom = 13.dp)) {
            Text(title, color = Color.White, style = if (big) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleMedium.fitted(1.6f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (line != null) Text(line, color = Color.White.copy(alpha = 0.94f), style = if (big) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.labelMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A few pictures lying on each other like prints on a table. */
@Composable internal fun Prints(count: Int, modifier: Modifier = Modifier, picture: @Composable (Int, Modifier) -> Unit) {
    val shown = count.coerceAtMost(3)
    Box(modifier) {
        for (i in shown - 1 downTo 0) Box(Modifier.fillMaxSize().padding(14.dp).offset(listOf(0, 9, -9)[i].dp, listOf(2, -5, -7)[i].dp).rotate(listOf(-2f, 8f, -10f)[i]).lift(MaterialTheme.shapes.small, 8.dp).background(Color.White, MaterialTheme.shapes.small).padding(4.dp)) {
            picture(i, Modifier.fillMaxSize().clip(MaterialTheme.shapes.extraSmall))
        }
    }
}

/** A ticket's outline: two notches where the stub tears off, [at] a share of its height. */
internal fun ticketShape(at: Float, corner: Dp = 24.dp, notch: Dp = 11.dp, density: Density) = GenericShape { size, _ ->
    val c = with(density) { corner.toPx() }; val n = with(density) { notch.toPx() }; val y = size.height * at
    addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(c)))
    val holes = Path().apply { addOval(Rect(Offset(0f, y), n)); addOval(Rect(Offset(size.width, y), n)) }
    op(this, holes, PathOperation.Difference)
}

/** A booking or journey as a ticket: [head] above the tear line, [foot] below it. */
@Composable internal fun Ticket(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, color: Color = MaterialTheme.colorScheme.surfaceContainerLowest, foot: @Composable ColumnScope.() -> Unit, head: @Composable ColumnScope.() -> Unit) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    var top by remember { mutableIntStateOf(1) }
    var all by remember { mutableIntStateOf(2) }
    val shape = remember(top, all, density) { ticketShape(top / all.toFloat().coerceAtLeast(1f), density = density) }
    val line = MaterialTheme.colorScheme.outlineVariant
    Column(modifier.fillMaxWidth().lift(shape).clip(shape).background(color).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).onSizeChanged { all = it.height }) {
        Column(Modifier.fillMaxWidth().onSizeChanged { top = it.height }.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = head)
        Canvas(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(1.dp)) { drawLine(line, Offset.Zero, Offset(size.width, 0f), 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 9f))) }
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = foot)
    }
}

/** How far along something is, drawn as one thick rounded line. */
@Composable internal fun Progress(part: Float, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.secondary, back: Color = MaterialTheme.colorScheme.surfaceContainerHigh) {
    val shown by animateFloatAsState(part.coerceIn(0f, 1f), tween(700), label = "progress")
    Canvas(modifier.fillMaxWidth().height(9.dp).semantics { progressBarRangeInfo = ProgressBarRangeInfo(part.coerceIn(0f, 1f), 0f..1f) }) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(back, cornerRadius = r)
        if (shown > 0f) drawRoundRect(color, size = Size(max(size.height, size.width * shown), size.height), cornerRadius = r)
    }
}

/** A grey shape that breathes while something loads. */
@Composable internal fun Loading(modifier: Modifier = Modifier, shape: Shape = MaterialTheme.shapes.medium) {
    val shown = rememberInfiniteTransition(label = "loading").animateFloat(0.45f, 1f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "alpha")
    Box(modifier.graphicsLayer { alpha = shown.value }.background(MaterialTheme.colorScheme.surfaceContainerHigh, shape))
}

/** Astra at work, saying what she is doing. [lines] follow each other so a wait of some seconds stays alive. */
@Composable internal fun Thinking(lines: List<String>, modifier: Modifier = Modifier) {
    var at by remember { mutableIntStateOf(0) }
    LaunchedEffect(lines) { while (at < lines.lastIndex) { kotlinx.coroutines.delay(2600); at++ } }
    Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Orb(112.dp, thinking = true)
        androidx.compose.animation.Crossfade(lines.getOrElse(at) { "" }, label = "doing") { Text(it, Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center) }
    }
}

// The bar at the foot

internal class BarItem(val icon: ImageVector, val iconOn: ImageVector, val label: String)

/** Floats over the page. The orb in the middle is Astra. */
@Composable internal fun FloatingBar(items: List<BarItem>, selected: Int, modifier: Modifier = Modifier, onPick: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val back = if (LocalDark.current) scheme.surfaceContainer else Color.White
    // Five labels share one line, so they only grow as far as they fit.
    val grow = LocalConfiguration.current.run { (1.1f * (screenWidthDp / 360f).coerceIn(0.9f, 1.2f) / fontScale).coerceAtMost(1f) }
    // The page fades out behind it, so no half line of text looks out below the bar.
    Box(modifier.fillMaxWidth().background(Brush.verticalGradient(0f to scheme.background.copy(alpha = 0f), 0.6f to scheme.background.copy(alpha = 0.86f), 1f to scheme.background)).navigationBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp), Alignment.BottomCenter) {
        Row(Modifier.widthIn(max = 520.dp).fillMaxWidth().lift(CircleShape, 22.dp).background(back, CircleShape).clip(CircleShape).padding(horizontal = 6.dp).selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
            items.forEachIndexed { i, item ->
                val on = i == selected
                val tint by androidx.compose.animation.animateColorAsState(if (on) scheme.primary else scheme.onSurfaceVariant, label = "tint")
                Column(Modifier.weight(1f).clip(MaterialTheme.shapes.medium).selectable(on, role = Role.Tab) { onPick(i) }.heightIn(min = 66.dp).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    if (i == items.size / 2) Orb(34.dp, still = !on) else Icon(if (on) item.iconOn else item.icon, null, Modifier.size(25.dp), tint = tint)
                    Text(item.label, color = tint, fontSize = 11.5.sp * grow, lineHeight = 14.sp * grow, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
