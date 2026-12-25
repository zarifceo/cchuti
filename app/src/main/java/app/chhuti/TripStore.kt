package app.chhuti

import android.content.Context
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class TripStore(context: Context) {
    private val file = File(context.filesDir, "chhuti-state.json")
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    fun load(): AppState {
        if (!file.exists()) return AppState()
        return runCatching {
            json.decodeFromString(AppState.serializer(), file.readText())
        }.getOrElse { AppState() }
    }

    fun save(state: AppState) {
        val tmp = File(file.parentFile, "chhuti-state.json.tmp")
        tmp.writeText(json.encodeToString(AppState.serializer(), state))
        try {
            Files.move(
                tmp.toPath(),
                file.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: Exception) {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}

class CountryCatalog(context: Context) {
    private val json = Json { ignoreUnknownKeys = true }

    val countries: List<CountryFile> = context.assets.list("countries")
        ?.filter { it.endsWith(".json") }
        ?.sorted()
        ?.map { name ->
            context.assets.open("countries/$name").bufferedReader().use { reader ->
                json.decodeFromString(CountryFile.serializer(), reader.readText())
            }
        }
        .orEmpty()

    fun get(id: String): CountryFile? = countries.find { it.id == id }
}
