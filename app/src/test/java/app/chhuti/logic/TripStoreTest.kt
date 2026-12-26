package app.chhuti.logic

import app.chhuti.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TripStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private val file by lazy { File(folder.root, "trips-example.supabase.co-1.json") }
    private fun beside(suffix: String) = File(file.path + suffix)
    private fun trip(name: String) = Trip("a", name, "2027-02-08", "2027-02-10", 9000, listOf(Traveller("1", "A", "Adult"))).repaired()
    private fun state(name: String) = AppState(listOf(trip(name)))
    private fun TripStore.name() = load().trips.single().name

    @Test fun keepsThePreviousVersionBesideTheCurrentOne() {
        val store = TripStore(file)
        assertTrue(store.load().trips.isEmpty())
        store.save(state("one"))
        store.save(state("two"))
        assertEquals("two", TripStore(file).name())
        assertTrue("\"one\"" in beside(".bak").readText())
        assertFalse(beside(".tmp").exists())
    }

    @Test fun damagedFileFallsBackToThePreviousVersionAndIsKept() {
        for (damage in listOf("", "{", "\u0000\u0000\u0000", "[]")) {
            folder.root.listFiles()!!.forEach { it.delete() }
            TripStore(file).run { save(state("one")); save(state("two")) }
            file.writeText(damage)
            val store = TripStore(file)
            val opened = store.open()
            assertTrue(opened.recovered)
            assertEquals("one", opened.state.trips.single().name)
            assertEquals(damage, beside(".damaged").readText())
            // Saving after a recovery must not replace the good backup with the damaged file.
            store.save(state("three"))
            assertEquals("three", TripStore(file).name())
            file.writeText(damage)
            assertEquals("one", TripStore(file).name())
        }
    }

    @Test fun interruptedSavesNeverLoseTheTrip() {
        TripStore(file).run { save(state("one")); save(state("two")) }
        // Stopped while writing the new file.
        beside(".tmp").writeText("{\"trips\":[{\"id\":")
        assertEquals("two", TripStore(file).name())
        // Stopped after the old file moved to .bak and before the new one took its place.
        beside(".tmp").writeText(file.readText().replace("\"two\"", "\"three\""))
        file.renameTo(beside(".bak"))
        assertEquals("three", TripStore(file).name())
        // The same moment, but the new file never reached the disk completely.
        beside(".tmp").writeText("")
        val opened = TripStore(file).open()
        assertEquals("two", opened.state.trips.single().name)
    }

    @Test fun twoUnreadableCopiesAreReportedAndLeftAlone() {
        file.writeText("{")
        beside(".bak").writeText("[")
        val store = TripStore(file)
        assertThrows(IllegalArgumentException::class.java) { store.load() }
        assertEquals("{", file.readText())
        assertEquals("[", beside(".bak").readText())
        assertEquals(listOf(file, beside(".bak")), store.unreadable())
        store.setAside()
        assertTrue(TripStore(file).load().trips.isEmpty())
        assertEquals(2, folder.root.listFiles()!!.count { ".unreadable-" in it.name })
    }

    @Test fun firstUpgradeKeepsTheOldFileExactlyOnce() {
        val old = """{"trips":[{"id":"a","name":"Old","startDate":"2027-02-08","endDate":"2027-02-08","budgetBdt":5,"travellers":[{"id":"1","name":"A","kind":"Adult"}]}]}"""
        file.writeText(old)
        val store = TripStore(file)
        assertEquals("Old", store.name())
        store.save(state("new"))
        store.save(state("newer"))
        assertEquals(old, beside(".v3").readText())
        TripStore(file).run { load(); save(state("newest")) }
        assertEquals(old, beside(".v3").readText())
        assertEquals("newest", TripStore(file).name())
    }

    @Test fun erasingRemovesEveryCopyOfOneAccountOnly() {
        val other = File(folder.root, "trips-example.supabase.co-12.json").apply { writeText("other") }
        TripStore(file).run { save(state("one")); save(state("two")) }
        beside(".v3").writeText("old")
        assertTrue(TripStore(file).erase())
        assertEquals(listOf(other), folder.root.listFiles()!!.toList())
    }

    @Test fun accountsDoNotShareATemporaryFile() {
        val other = File(folder.root, "device.json")
        TripStore(file).save(state("cloud"))
        beside(".tmp").writeText("half")
        TripStore(other).save(state("device"))
        assertEquals("half", beside(".tmp").readText())
        assertEquals("cloud", TripStore(file).name())
    }

    @Test fun bookWritesEditsInOrderAndReportsWhenItCannot() = runBlocking<Unit> {
        withTimeout(20_000) {
            val home = folder.newFolder("home")
            val target = File(home, "trips.json")
            val book = TripBook(TripStore(target), { it.upgraded() })
            book.opened()
            book.put(trip("start"))
            repeat(200) { i -> book.editTrip("a") { it.copy(name = "edit $i") } }
            assertTrue(book.flush())
            assertEquals("edit 199", TripStore(target).name())

            // Nowhere to write: the edit stays visible, the screen can say so, and a retry succeeds later.
            home.deleteRecursively()
            book.editTrip("a") { it.copy(name = "not saved") }
            assertFalse(book.flush())
            val view = book.view.first { it is Shelf.Open && it.unsaved } as Shelf.Open
            assertEquals("not saved", view.state.trips.single().name)
            home.mkdirs()
            assertTrue(book.flush())
            assertEquals("not saved", TripStore(target).name())
            assertFalse((book.view.value as Shelf.Open).unsaved)
            book.close()
        }
    }

    @Test fun deletedTripsComeBackWithinThirtyDays() = runBlocking<Unit> {
        val book = TripBook(TripStore(file), { it.upgraded() }, Dispatchers.Unconfined)
        book.opened()
        book.put(trip("keep me"))
        book.delete("a")
        assertNull(book.trip("a"))
        book.undelete("a")
        assertEquals("keep me", book.trip("a")?.name)
        assertTrue(book.state!!.deleted.isEmpty())
        book.delete("a")
        val now = System.currentTimeMillis()
        assertEquals(1, book.state!!.upgraded(now + 29L * 86_400_000).deleted.size)
        assertEquals(0, book.state!!.upgraded(now + 31L * 86_400_000).deleted.size)
        book.close()
    }

    @Test fun damagedShelfCanStartFresh() = runBlocking<Unit> {
        withTimeout(10_000) {
            file.writeText("nonsense")
            val book = TripBook(TripStore(file), { it.upgraded() })
            assertTrue(book.view.first { it !is Shelf.Opening } is Shelf.Damaged)
            book.put(trip("ignored while damaged"))
            assertNull(book.state)
            book.startFresh()
            assertTrue(book.opened().trips.isEmpty())
            assertTrue(folder.root.listFiles()!!.any { it.readText() == "nonsense" })
            book.close()
        }
    }

    @Test fun editsFromSeveralThreadsAllReachTheDisk() = runBlocking<Unit> {
        withTimeout(30_000) {
            repeat(20) { round ->
                val target = File(folder.root, "busy-$round.json")
                val book = TripBook(TripStore(target), { it.upgraded() })
                book.opened()
                book.put(trip("busy"))
                (0 until 8).map { worker ->
                    launch(Dispatchers.Default) { repeat(25) { i -> book.editTrip("a") { it.copy(ideas = it.ideas + "$worker-$i") } } }
                }.joinAll()
                // No flush: the background writer alone has to end on the newest state.
                while (TripStore(target).load().trips.singleOrNull()?.ideas?.size != 200) delay(5)
                assertTrue(book.flush())
                book.close()
            }
        }
    }

    @Test fun readingDuringASaveNeverLooksLikeDamage() {
        val target = File(folder.root, "shared.json")
        TripStore(target).save(AppState(listOf(trip("start"))))
        val writer = Thread { val store = TripStore(target); repeat(1500) { store.save(AppState(listOf(trip("$it")))) } }.apply { start() }
        while (writer.isAlive) assertFalse(TripStore(target).open().recovered)
        assertEquals("1499", TripStore(target).load().trips.single().name)
        assertFalse(File(target.path + ".damaged").exists())
    }

    @Test fun erasingWhileEditsAreBeingWrittenLeavesNothingBehind() = runBlocking<Unit> {
        withTimeout(30_000) {
            repeat(40) { round ->
                val target = File(folder.newFolder("erase-$round"), "trips.json")
                val book = TripBook(TripStore(target), { it.upgraded() })
                book.opened()
                book.put(trip("private"))
                val busy = launch(Dispatchers.Default) { while (isActive) book.editTrip("a") { it.copy(memo = it.memo + ".") } }
                delay(round % 7L)
                assertTrue(book.erase())
                busy.cancelAndJoin()
                assertTrue(book.flush())
                assertEquals(emptyList<File>(), target.parentFile!!.listFiles()!!.toList())
                book.close()
            }
        }
    }

    @Test fun aRestoredTripNeverSharesAnId() = runBlocking<Unit> {
        val book = TripBook(TripStore(file), { it.upgraded() }, Dispatchers.Unconfined)
        book.opened()
        book.put(trip("old"))
        book.delete("a")
        book.put(trip("downloaded again"))
        book.undelete("a")
        assertEquals(setOf("old", "downloaded again"), book.state!!.trips.map { it.name }.toSet())
        assertEquals(2, book.state!!.trips.map { it.id }.toSet().size)
        assertEquals("downloaded again", book.trip("a")?.name)
        book.close()
    }
}
