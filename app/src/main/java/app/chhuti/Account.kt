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

import android.app.Application
import android.app.KeyguardManager
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Context
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

internal class Account(app: Application) : AndroidViewModel(app) {
    private val config = app.getSharedPreferences("project",Context.MODE_PRIVATE)
    private val bundled = Project(BuildConfig.PROJECT_URL, BuildConfig.PUBLIC_KEY)
    var project by mutableStateOf(if (bundled.valid) bundled else
        Project(config.getString("url","").orEmpty(),config.getString("public","").orEmpty()))
        private set
    @Suppress("DEPRECATION")
    private val vault by lazy {
        val master = MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(app,"login",master,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
    }
    private val sessionKey get() = "refresh-${project.url}"
    var user by mutableStateOf<Session?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf("")
    var backups by mutableStateOf<List<Snapshot>>(emptyList())
        private set
    var mode by mutableStateOf("Sign in")
    val api get() = Supabase(project)

    init {
        if (project.valid) run {
            val refresh = withContext(Dispatchers.IO) { vault.getString(sessionKey,null) }
            if (refresh != null) accept(api.renew(refresh))
        }
    }

    val canConfigure get() = !bundled.valid
    fun clearConfiguration() {
        if (!canConfigure || busy || user != null) return
        config.edit().clear().apply()
        project = Project("","")
        mode = "Sign in"
        message = ""
    }

    fun configure(url: String, key: String) {
        val next = Project(url.trim().trimEnd('/'),key.trim())
        if (!next.valid) {
            message = "Use the project URL and sb_publishable_ client key."
            return
        }
        config.edit().putString("url",next.url).putString("public",next.key).apply()
        project = next
        message = ""
    }

    fun run(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = ""
        viewModelScope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (e: ServiceError) {
                message = when (e.status) {
                    429 -> "Too many attempts. Wait before trying again."
                    404 -> "Service unavailable. Check the project and database setup."
                    401,403 -> "Access denied. Check the project or sign in again."
                    else -> if (user == null) "Check your sign-in details and email confirmation."
                        else "Cloud action failed. Your local trip is unchanged."
                }
            } catch (_: Exception) {
                message = "Couldn’t complete that action. Check your connection and try again."
            } finally { busy = false }
        }
    }

    private suspend fun accept(session: Session) {
        withContext(Dispatchers.IO) {
            check(vault.edit().putString(sessionKey,session.refresh).commit())
        }
        user = session
    }

    fun submit(email: String, password: String, code: String) = run {
        when (mode) {
            "Forgot password" -> {
                api.recover(email)
                mode = "Reset password"
                message = "Check your email for a recovery code."
            }
            "Reset password" -> accept(api.reset(email,code,password))
            else -> {
                val login = api.password(email,password,mode == "Create account")
                if (login == null) {
                    mode = "Sign in"
                    message = "Confirm your email, then sign in."
                } else accept(login)
            }
        }
    }

    fun renew(session: Session) = run {
        try { accept(api.renew(session.refresh)) }
        finally {
            if (user === session && session.expires <= System.currentTimeMillis()+60000) {
                user = null
                backups = emptyList()
                mode = "Sign in"
            }
        }
    }

    fun signOut() {
        val access = user?.access ?: return
        run {
            withContext(Dispatchers.IO) { check(vault.edit().remove(sessionKey).commit()) }
            user = null
            mode = "Sign in"
            backups = emptyList()
            try { api.logout(access) } catch (_: java.io.IOException) {
                message = "Signed out locally. Couldn’t reach the server."
            }
        }
    }

    fun refreshList() = run { backups = api.list(requireNotNull(user).access) }
    fun upload(trip: Trip) = run {
        val token = requireNotNull(user).access
        api.upload(token,trip)
        message = "Backup saved."
        backups = api.list(token)
    }
    fun restore(item: Snapshot, add: (Trip) -> Unit) = run {
        add(api.restore(requireNotNull(user).access,item.id))
        message = "Restored a copy to My trips."
    }
    fun delete(item: Snapshot) = run {
        api.remove(requireNotNull(user).access,item.id)
        backups = backups - item
    }
}

@Composable
internal fun AuthGate(account: Account, app: ChhutiApp) {
    val session = account.user
    if (session == null) {
        Login(account)
        return
    }
    LaunchedEffect(session, account.busy) {
        if (!account.busy) {
            delay((session.expires - System.currentTimeMillis() - 55000).coerceAtLeast(0))
            account.renew(session)
        }
    }
    val owner = account.project.url.substringAfter("https://") + "-" + session.user
    key(owner) {
        val store = remember { TripStore(File(app.noBackupFilesDir, "trips-$owner.json")) }
        ChhutiRoot(store,app.catalog,account)
    }
}

@Composable
private fun Login(account: Account) {
    var url by remember { mutableStateOf(account.project.url) }
    var publicKey by remember { mutableStateOf(account.project.key) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember(account.mode, account.project) { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    val mode = account.mode
    fun switch(to: String) { account.mode = to; account.message = ""; code = "" }
    Column(Modifier.fillMaxSize().background(Color.White).systemBarsPadding().imePadding()
        .verticalScroll(rememberScrollState()).padding(22.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
        Box(Modifier.fillMaxWidth().height(206.dp).clip(rounded)) {
            Poster(0, Modifier.matchParentSize())
            Row(Modifier.align(Alignment.BottomStart).padding(16.dp).background(Color.White, CircleShape).padding(14.dp,7.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.FlightTakeoff,null,tint = ChhutiRed)
                Text("  Chhuti",fontWeight = FontWeight.ExtraBold,fontSize = 20.sp)
            }
        }
        if (!account.project.valid) {
            Heading("Connect your Supabase project")
            Caption("One-time setup for this build. Use only the public client settings for your own project.")
            Field("Project URL",url) { url = it }
            Field("Publishable key",publicKey) { publicKey = it }
            PrimaryButton("Continue") { account.configure(url,publicKey) }
        } else {
            Heading(if (mode == "Sign in") "Welcome back" else mode)
            Caption("Your itinerary, reservations and shared expenses in one place.")
            Field("Email address",email) { email = it }
            if (mode == "Reset password") Field("Email recovery code",code) { code = it }
            if (mode != "Forgot password") OutlinedTextField(password, { password = it },
                label = { Text(if (mode == "Reset password") "New password" else "Password") },
                singleLine = true, visualTransformation = PasswordVisualTransformation(),
                shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
            if (mode == "Create account" || mode == "Reset password") Caption("Use at least 8 characters.")
            val allowed = !account.busy && email.contains('@') && when(mode) {
                "Forgot password" -> true
                "Reset password" -> code.isNotBlank() && password.length >= 8
                "Create account" -> password.length >= 8
                else -> password.isNotBlank()
            }
            Button(onClick = { account.submit(email,password,code) }, enabled = allowed,
                modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(if (account.busy) "Connecting…" else if (mode == "Forgot password") "Send recovery code" else mode)
            }
            if (mode == "Sign in") {
                TextButton({ switch("Forgot password") }, enabled = !account.busy) { Text("Forgot password?") }
                OutlinedButton({ switch("Create account") }, enabled = !account.busy, modifier = Modifier.fillMaxWidth()) { Text("Create account") }
            } else TextButton({ switch("Sign in") }, enabled = !account.busy) { Text("Back to sign in") }
            if (account.canConfigure) TextButton(account::clearConfiguration,enabled = !account.busy) {
                Text("Change project")
            }
        }
        if (account.message.isNotBlank()) Caption(account.message,ChhutiRedDark)
    }
}

@Composable
internal fun AccountSheet(account: Account, trips: List<Trip>, add: (Trip) -> Unit,
                          importLegacy: (List<Trip>) -> Boolean, close: () -> Unit) {
    var removing by remember { mutableStateOf<Snapshot?>(null) }
    Sheet("Your account",close) {
        Text(account.user?.email.orEmpty(),fontWeight = FontWeight.Bold)
        OutlinedButton(account::signOut,enabled = !account.busy) { Text("Sign out") }
        if (account.busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        if (account.message.isNotBlank()) Caption(account.message,pine)
        LegacyImport(account,importLegacy)
        Heading("Private backups")
        Caption("Upload a copy including names, notes, bookings and costs to your account. Local edits stay on this device until you back up again.")
        trips.forEach { trip ->
            OutlinedButton({ account.upload(trip) }, enabled = !account.busy) { Text("Back up ${trip.name}") }
        }
        Button(account::refreshList,enabled = !account.busy) { Text("Load cloud backups") }
        account.backups.forEach { row ->
            Panel {
                Text(row.name,fontWeight = FontWeight.Bold)
                Caption(row.date.take(16).replace('T',' ') + " UTC")
                Row {
                    TextButton({ account.restore(row,add) },enabled = !account.busy) { Text("Restore copy") }
                    TextButton({ removing = row },enabled = !account.busy) { Text("Delete") }
                }
            }
        }
    }
    removing?.let { row ->
        AlertDialog(onDismissRequest = { removing = null },title = { Text("Delete this backup?") },
            text = { Text("Only this cloud copy of ${row.name} will be removed.") },
            confirmButton = { TextButton({ account.delete(row); removing = null }) { Text("Delete") } },
            dismissButton = { TextButton({ removing = null }) { Text("Cancel") } })
    }
}

@Suppress("DEPRECATION")
@Composable
private fun LegacyImport(account: Account, merge: (List<Trip>) -> Boolean) {
    val context = LocalContext.current
    val old = File(context.filesDir,"chhuti-state.json")
    var pending by remember { mutableStateOf(old.exists()) }
    if (!pending) return
    val owner = account.user?.user ?: return
    val confirm = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && account.user?.user == owner) {
            try {
                val previous = TripStore(old).load().trips
                if (merge(previous)) {
                    pending = !old.delete()
                    account.message = if (pending) "Imported. Could not clear the old file." else "Imported to My trips."
                } else account.message = "Import failed. The original file is unchanged."
            } catch (_: Exception) {
                account.message = "Couldn’t read the old trips. Original file preserved."
            }
        }
    }
    Panel {
        Text("Trips from the previous version", fontWeight = FontWeight.Bold)
        Caption("Unlock this phone to move these local trips to your signed-in profile. This won’t upload them.")
        Button({
            val lock = context.getSystemService(KeyguardManager::class.java)
            val intent = lock.createConfirmDeviceCredentialIntent("Import trips",account.user?.email)
            if (intent == null) account.message = "Set a device screen lock before importing."
            else confirm.launch(intent)
        },enabled = !account.busy) { Text("Import local trips") }
    }
}
