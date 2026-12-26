package app.chhuti

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.chhuti.ui.*
import kotlinx.serialization.json.JsonObject
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.UUID

/** The real screens with real drawing. With CHHUTI_SCREENS=1 every [shot] is kept in build/screens for a look. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class ScreenTest {
    @get:Rule val ui = createComposeRule()
    /** Robolectric's native drawing looks up its classes once, and ends the process when a background thread is the first to need them. */
    @Before fun drawOnThisThreadFirst() { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).copyPixelsToBuffer(ByteBuffer.allocateDirect(4)) }
    protected val app = ApplicationProvider.getApplicationContext<ChhutiApp>()
    protected val file = File(app.cacheDir, "test-${UUID.randomUUID()}.json")
    /** Dark screens in true black instead of grey. */
    protected open val pure = false
    protected var answer: (String) -> JsonObject = { throw IOException("offline") }
    internal val content by lazy { app.assets.content(app.resources.configuration.locales[0].language == "bn") }

    internal fun open(desk: Desk) {
        val home = Home(app) { url -> answer(url) }
        ui.setContent { ChhutiTheme(pure = pure) { Planner(home, desk, content) } }
        await { ui.onAllNodesWithText(word(R.string.base_home)).fetchSemanticsNodes().isNotEmpty() }
    }
    internal fun open(trips: List<Trip>) { TripStore(file).save(AppState(trips)); open(Desk(TripBook(TripStore(file), { it.upgraded() }))) }

    /** One page or piece alone, with everything it can reach. */
    internal fun show(trips: List<Trip> = emptyList(), desk: Desk? = null, home: Home = Home(app) { url -> answer(url) }, black: Boolean = pure, body: @Composable (Stage) -> Unit) {
        if (desk == null) TripStore(file).save(AppState(trips))
        val used = desk ?: Desk(TripBook(TripStore(file), { it.upgraded() }))
        ui.setContent {
            val shelf by used.book.view.collectAsState()
            val nav = rememberNav()
            val scope = rememberCoroutineScope()
            val stage = remember { Stage(home, used, content, nav, SnackbarHostState(), scope, "Undo") }
            ChhutiTheme(pure = black) { if (shelf is Shelf.Open) CompositionLocalProvider(LocalStage provides stage) { body(stage) } }
        }
        await { used.book.view.value is Shelf.Open }
    }

    protected fun word(id: Int, vararg values: Any) = app.getString(id, *values)
    protected fun await(check: () -> Boolean) { ui.waitForIdle(); ui.waitUntil(20_000, check) }
    protected fun shows(text: String, part: Boolean = false) = ui.onAllNodes(hasText(text, substring = part) or hasContentDescription(text, substring = part)).fetchSemanticsNodes().isNotEmpty()
    protected fun sees(text: String, part: Boolean = false) = await { shows(text, part) }
    protected fun press(text: String) {
        ui.waitForIdle()
        // Long lists only hold what is near the screen.
        val lists = ui.onAllNodes(hasScrollToNodeAction())
        for (i in lists.fetchSemanticsNodes().indices) if (!shows(text)) runCatching { lists[i].performScrollToNode(hasAnyDescendant(hasText(text) or hasContentDescription(text)) or hasText(text) or hasContentDescription(text)) }
        sees(text)
        val target = ui.onAllNodes((hasText(text) or hasContentDescription(text)) and hasClickAction())
        // The action below would reach a greyed-out button too, which no finger can.
        await { target.fetchSemanticsNodes().lastOrNull()?.config?.contains(SemanticsProperties.Disabled) == false }
        target.onLast().run { runCatching { performScrollTo() }; performSemanticsAction(SemanticsActions.OnClick) }
        ui.waitForIdle()
    }
    protected fun press(id: Int, vararg values: Any) = press(word(id, *values))
    protected fun enter(id: Int, text: String) = ui.onAllNodes(hasSetTextAction() and hasText(word(id))).onLast().run { runCatching { performScrollTo() }; performTextReplacement(text) }

    protected fun shot(name: String) {
        if (System.getenv("CHHUTI_SCREENS") != "1") return
        ui.waitForIdle()
        // A sheet or a dialog is a window of its own, on top of the page.
        val views = ui.onAllNodes(isRoot()).fetchSemanticsNodes().map { (it.root as ViewRootForTest).view.rootView }
        val image = Bitmap.createBitmap(views.first().width, views.first().height, Bitmap.Config.ARGB_8888)
        ui.runOnIdle { views.forEach { it.draw(Canvas(image)) } }
        File("build/screens").apply { mkdirs() }.resolve("$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
