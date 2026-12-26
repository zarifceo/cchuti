package app.chhuti

import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric

/** Android keeps what the open screens remembered while the app is updated, and hands it to the new version. */
@RunWith(AndroidJUnit4::class)
class UpdateTest {
    @Test fun theAppOpensWithWhatVersion40Remembered() {
        // 4.0 only knew an invitation and a trip.
        val old = Bundle().apply { putStringArray("opened", arrayOf("ABCDEFGHJK", null)) }
        val screen = Robolectric.buildActivity(MainActivity::class.java).create(old)
        assertEquals("ABCDEFGHJK", Bundle().also { screen.saveInstanceState(it) }.getStringArray("opened")!![0])
        screen.destroy()
    }

    @Test fun screensOnlyRememberWithinOneVersion() {
        val first = Robolectric.buildActivity(MainActivity::class.java).create()
        first.get().savedStateRegistry.registerSavedStateProvider("test") { Bundle().apply { putString("page", "trip") } }
        val state = Bundle().also { first.saveInstanceState(it) }
        first.destroy()
        fun after(state: Bundle) = Robolectric.buildActivity(MainActivity::class.java).create(state).run { get().savedStateRegistry.consumeRestoredStateForKey("test")?.getString("page").also { destroy() } }
        assertEquals("trip", after(Bundle(state)))
        assertNull(after(Bundle(state).apply { putLong("installed", 1) }))
    }
}
