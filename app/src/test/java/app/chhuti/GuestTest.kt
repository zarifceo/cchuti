package app.chhuti

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import app.chhuti.ui.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.robolectric.annotation.Config
import java.io.File

/** Using the app before having an account, and taking the trips along later. */
@Config(qualifiers = "w411dp-h891dp-420dpi")
class GuestTest : ScreenTest() {
    private val device = File(app.noBackupFilesDir, "device.json")
    private val opened = mutableStateOf<Opened?>(null)
    private fun start(): Home {
        val home = Home(app) { throw java.io.IOException("offline") }
        assertTrue(home.configure("https://abcdefghijklmnopqrst.supabase.co", "sb_publishable_x"))
        ui.setContent { ChhutiTheme(pure = pure) { App(home, opened) } }
        await { ui.onAllNodesWithText(word(R.string.guest_start)).fetchSemanticsNodes().isNotEmpty() || home.settings.guest.value }
        return home
    }
    private fun tap(id: Int) = ui.onAllNodesWithText(word(id)).onFirst().let { runCatching { it.performScrollTo() }; it.performClick() }
    private fun seen(id: Int) = ui.onAllNodesWithText(word(id)).fetchSemanticsNodes().isNotEmpty()

    @Test fun anybodyCanLookAroundAndSignInLater() {
        val home = start()
        tap(R.string.guest_start)
        await { seen(R.string.base_home) }
        if (System.getenv("CHHUTI_SCREENS") == "1") { Thread.sleep(1500); shot("guest-home") }
        ui.onAllNodesWithText(word(R.string.base_community)).onLast().performClick()
        await { seen(R.string.guest_offer_title) }
        if (System.getenv("CHHUTI_SCREENS") == "1") { Thread.sleep(1500); shot("guest-community") }
        tap(R.string.guest_door)
        await { seen(R.string.guest_start) }
        assertFalse(home.settings.guest.value)
    }

    @Test fun anInvitationWaitsUntilTheGuestHasSignedIn() {
        start()
        tap(R.string.guest_start)
        await { seen(R.string.base_home) }
        ui.runOnIdle { opened.value = Opened(invite = "ABCDE23456") }
        await { seen(R.string.guest_needs_title) }
        tap(R.string.guest_door)
        await { seen(R.string.guest_start) }
        assertEquals("ABCDE23456", opened.value?.invite)
    }

    @Test fun olderTripsStayBehindTheLock() {
        TripStore(device).save(AppState(listOf(content.trip("krabi", 40, name = "Old and private"))))
        val home = start()
        assertTrue(home.guestMustUnlock)
        tap(R.string.guest_start)
        await { seen(R.string.no_screen_lock) }
        assertFalse(home.settings.guest.value)
    }

    @Test fun theTripsOfAGuestMoveWithoutALock() {
        val home = Home(app) { throw java.io.IOException("offline") }
        home.startAsGuest()
        runBlocking { home.deviceDesk().book.run { opened(); edit { it.copy(trips = listOf(content.trip("krabi", 40, name = "Made as a guest"))) }; assertTrue(flush()) } }
        assertFalse(home.guestMustUnlock)
        val desk = Desk(TripBook(TripStore(file), { it.upgraded() }), Identity("00000000-0000-0000-0000-000000000000", "nila@example.invalid"))
        show(desk = desk, home = home) { LooseTrips() }
        await { seen(R.string.guest_loose_text) }
        tap(R.string.loose_move)
        await { (desk.book.view.value as? Shelf.Open)?.state?.trips.orEmpty().any { it.name == "Made as a guest" } && !device.exists() }
        assertFalse(home.settings.guestTrips)
    }
}
