package app.chhuti

import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

const val FORMAT = 4

internal val tripJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/**
 * One account's trips in one file. A save writes a complete new file before touching the old one, and the previous
 * version stays beside it as `.bak`, so a full disk, a crash or a damaged file never costs more than the last edit.
 */
class TripStore internal constructor(internal val file: File) {
    internal class Opened(val state: AppState, val recovered: Boolean)

    private fun beside(suffix: String) = File(file.parentFile, file.name + suffix)
    private val temp = beside(".tmp")
    private val backup = beside(".bak")
    /** The file exactly as version 3 left it, kept once in case an upgrade ever has to be undone. */
    internal val untouched = beside(".v3")
    private var openedOldFormat = false

    fun load(): AppState = open().state

    internal fun open(): Opened = synchronized(TURN) {
        val main = runCatching { if (file.exists()) decode(file) else null }
        val current = main.getOrNull()
        if (current != null) {
            openedOldFormat = current.format < FORMAT && current.trips.isNotEmpty()
            return@synchronized Opened(current, recovered = false)
        }
        // The app stopped between the two renames in save(): the temporary file is complete and is the newest.
        if (!file.exists()) runCatching { decode(temp) }.getOrNull()?.let { return@synchronized Opened(it, recovered = false) }
        if (!file.exists() && !backup.exists()) return@synchronized Opened(AppState(), recovered = false)
        val previous = runCatching { decode(backup) }.getOrNull()
            ?: throw main.exceptionOrNull() ?: IOException("No readable copy of ${file.name}")
        // Set the damaged file aside so that the next save can't replace the good backup with it.
        if (file.exists()) move(file, beside(".damaged"))
        Opened(previous, recovered = true)
    }

    fun save(state: AppState): Unit = synchronized(TURN) {
        val bytes = tripJson.encodeToString(AppState.serializer(), state.copy(format = FORMAT)).toByteArray()
        FileOutputStream(temp).use {
            it.write(bytes)
            it.fd.sync()
        }
        if (file.exists()) {
            if (openedOldFormat && !untouched.exists()) file.copyTo(untouched)
            openedOldFormat = false
            move(file, backup)
        }
        move(temp, file)
        // Makes the renames themselves survive a power cut. Not every file system allows it.
        runCatching { FileChannel.open(file.parentFile!!.toPath(), StandardOpenOption.READ).use { it.force(true) } }
        Unit
    }

    /** The files a person could still send to support when nothing opens. */
    internal fun unreadable(): List<File> = listOf(file, backup).filter { it.exists() && it.length() > 0 }

    /** Starts over without deleting anything: whatever could not be read is renamed. */
    internal fun setAside(): Unit = synchronized(TURN) {
        val stamp = System.currentTimeMillis()
        for (old in listOf(file, backup, temp)) if (old.exists()) move(old, File(old.path + ".unreadable-$stamp"))
    }

    /** Removes every copy, for when an account is deleted. */
    internal fun erase(): Boolean = synchronized(TURN) { file.parentFile?.listFiles { it -> it.name == file.name || it.name.startsWith(file.name + ".") }
        .orEmpty().map { it.delete() }.all { it } }

    private fun decode(from: File) = tripJson.decodeFromString(AppState.serializer(), from.readText())

    private fun move(from: File, to: File) {
        try {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private companion object {
        /** One turn for every store in the app: reading between the two renames of a save would look like a damaged file. */
        val TURN = Any()
    }
}
