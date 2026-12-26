package app.chhuti

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.io.IOException

/** Android's encrypted preferences. If the phone lost the key, the old session can't be read by anyone, so it is replaced. */
@Suppress("DEPRECATION")
internal class PhoneVault(private val context: Context) : Vault {
    private var opened: SharedPreferences? = null

    private fun create(): SharedPreferences {
        val master = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        return EncryptedSharedPreferences.create(context, "login", master,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
    }

    @Synchronized
    private fun prefs(): SharedPreferences = opened ?: (try { create() } catch (_: Exception) {
        // The key store is sometimes busy right after an unlock. Only a second failure means the key is gone.
        Thread.sleep(300)
        try { create() } catch (_: Exception) {
            context.deleteSharedPreferences("login")
            create()
        }
    }).also { opened = it }

    override fun read(key: String): String? = try { prefs().getString(key, null) } catch (_: Exception) { null }

    override fun write(values: Map<String, String?>) {
        val editor = prefs().edit()
        for ((key, value) in values) if (value == null) editor.remove(key) else editor.putString(key, value)
        if (!editor.commit()) throw IOException("The session could not be saved")
    }
}
