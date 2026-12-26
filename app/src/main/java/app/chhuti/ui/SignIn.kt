package app.chhuti.ui

import android.app.Activity
import android.app.KeyguardManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MarkEmailUnread
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException

/** What went wrong, in words that say what to do next. */
@StringRes internal fun problem(e: Throwable): Int = when (e) {
    is SignedOut -> R.string.error_signed_out
    is ServiceError -> when (e.code) {
        "invalid_credentials" -> R.string.error_credentials
        "user_already_exists", "email_exists" -> R.string.error_email_taken
        "weak_password" -> R.string.error_weak_password
        "same_password" -> R.string.error_same_password
        "otp_expired", "otp_disabled" -> R.string.error_code
        "over_email_send_rate_limit" -> R.string.error_email_limit
        "over_request_rate_limit", "too_many_attempts" -> R.string.error_too_many
        "email_address_invalid", "validation_failed", "email_address_not_authorized" -> R.string.error_email
        "signup_disabled", "email_provider_disabled" -> R.string.error_signup_closed
        "PGRST202", "PGRST205" -> R.string.error_not_set_up
        "not_allowed" -> R.string.error_not_allowed
        "invite_not_found" -> R.string.error_invite
        "backup_limit" -> R.string.error_backup_limit
        "trip_taken" -> R.string.error_trip_taken
        "trip_invalid" -> R.string.error_trip_too_big
        "name_needed" -> R.string.error_name_needed
        "trip_full" -> R.string.error_trip_full
        "trip_limit" -> R.string.error_trip_limit
        "invite_limit" -> R.string.error_invite_limit
        "owner_must_hand_over" -> R.string.error_hand_over
        "trip_not_found", "member_not_found" -> R.string.error_gone
        "stale" -> R.string.error_busy
        "signed_out" -> R.string.error_signed_out
        else -> when (e.status) { 429 -> R.string.error_too_many; 404 -> R.string.error_not_set_up; 401, 403 -> R.string.error_refused; else -> R.string.error_server }
    }
    is IOException -> R.string.error_offline
    else -> R.string.error_server
}

internal enum class Step { WELCOME, SIGN_IN, CREATE, CONFIRM, FORGOT, RESET }

/** The step and the address outlive the process, because the code has to be fetched from another app. The password doesn't. */
internal class SignInModel(private val backend: Backend, private val kept: SavedStateHandle = SavedStateHandle()) : ViewModel() {
    private val at = mutableStateOf(Step.entries.find { it.name == kept.get<String>("step") } ?: Step.WELCOME)
    var step: Step get() = at.value; private set(value) { at.value = value; kept["step"] = value.name }
    private val address = mutableStateOf(kept.get<String>("email").orEmpty())
    var email: String get() = address.value; set(value) { address.value = value; kept["email"] = value }
    var password by mutableStateOf("")
    var code by mutableStateOf("")
    var busy by mutableStateOf(false); private set
    var problem by mutableStateOf<Int?>(null); private set
    /** Seconds until another email can be asked for. */
    var wait by mutableIntStateOf(0); private set
    /** The recovery code works once. If saving the new password fails after that, this session finishes the job. */
    private var recovered: Session? = null
    private var counting: Job? = null

    val ready get() = email.contains('@') && when (step) {
        Step.SIGN_IN -> password.isNotEmpty()
        Step.CREATE -> password.length >= SHORTEST
        Step.CONFIRM -> code.count { it.isLetterOrDigit() } >= 6
        Step.RESET -> password.length >= SHORTEST && (recovered != null || code.count { it.isLetterOrDigit() } >= 6)
        else -> true
    }

    fun go(to: Step) {
        step = to
        problem = null
        code = ""
        recovered = null
        // A password typed for one purpose shouldn't be sent for another. Confirming is part of creating.
        if (to != Step.CONFIRM) password = ""
    }

    private fun run(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        problem = null
        viewModelScope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (e: ServiceError) {
                if (e.code == "email_not_confirmed") go(Step.CONFIRM) else problem = problem(e)
            } catch (e: Exception) { problem = problem(e) }
            finally { busy = false }
        }
    }

    fun submit() = run {
        when (step) {
            Step.WELCOME -> {}
            Step.SIGN_IN -> enter(requireNotNull(backend.api.password(email, password, create = false)))
            Step.CREATE -> {
                val session = backend.api.password(email, password, create = true)
                if (session == null) { go(Step.CONFIRM); countDown() } else enter(session)
            }
            Step.CONFIRM -> enter(backend.api.verify("signup", email, code))
            Step.FORGOT -> { backend.api.recover(email); go(Step.RESET); countDown() }
            Step.RESET -> {
                val session = recovered ?: backend.api.verify("recovery", email, code).also { recovered = it }
                backend.api.setPassword(session.access, password)
                enter(session)
            }
        }
    }

    fun resend() = run {
        if (step == Step.RESET) backend.api.recover(email) else backend.api.resend(email)
        countDown()
    }

    /** Some email settings send a link. After opening it the account is confirmed and the password works. */
    fun openedLink() = if (step == Step.CONFIRM && password.isNotEmpty()) run { enter(requireNotNull(backend.api.password(email, password, create = false))) } else go(Step.SIGN_IN)

    private suspend fun enter(session: Session) {
        backend.keeper.accept(session)
        go(Step.WELCOME)
    }

    private fun countDown() {
        wait = 60
        counting?.cancel()
        counting = viewModelScope.launch { while (wait > 0) { delay(1000); wait-- } }
    }

    companion object { const val SHORTEST = 8 }
}

@Composable internal fun Splash() {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), Alignment.Center) {
        Text("ছুটি", style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.primary)
    }
}

/** The photos behind the first screens, each with one thing the app does. Only covers that travel with the app and are real photos. */
private val slides = listOf("pokhara" to R.string.home_promise_passport, "kyoto" to R.string.home_promise_plan, "kuala-lumpur" to R.string.home_promise_together, "siem-reap" to R.string.home_promise_halal, "nepal-valley-and-lakes" to R.string.home_promise_money)

/** The first thing anybody sees: photos that fill the screen, one short promise at a time, and what to do below. */
@Composable private fun Front(home: Home, actions: @Composable ColumnScope.() -> Unit) {
    val context = LocalContext.current
    val still = remember { android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    var at by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(still, at) { if (!still) { delay(6000); at = (at + 1) % slides.size } }
    Box(Modifier.fillMaxSize().background(Color(0xFF121314))) {
        Crossfade(at, animationSpec = tween(1400), label = "photo") { Cover(slides[it].first, slides[it].first, emptyList(), Modifier.fillMaxSize()) }
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.45f), 0.22f to Color.Transparent)))
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val tall = maxHeight
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = tall), Arrangement.SpaceBetween) {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 24.dp, end = 16.dp, top = 14.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("ছুটি", color = Color.White, style = MaterialTheme.typography.displayMedium)
                    LanguageButton(home)
                }
                Column(Modifier.caption(96.dp).navigationBarsPadding().padding(start = 24.dp, end = 24.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // Every promise takes the room of the longest one, so the buttons never move.
                    Box(Modifier.semantics(mergeDescendants = true) { heading() }, Alignment.BottomStart) {
                        slides.forEachIndexed { i, (_, words) ->
                            val shown by animateFloatAsState(if (i == at) 1f else 0f, tween(700), label = "words")
                            Text(t(words), Modifier.graphicsLayer { alpha = shown }.then(if (i == at) Modifier else Modifier.clearAndSetSemantics { }), color = Color.White, style = MaterialTheme.typography.displaySmall)
                        }
                    }
                    val next = t(R.string.home_next_photo)
                    Row(Modifier.clip(CircleShape).clickable(onClickLabel = next, role = Role.Button) { at = (at + 1) % slides.size }.semantics { contentDescription = next }.heightIn(min = 44.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                        slides.indices.forEach { i -> val wide by animateDpAsState(if (i == at) 26.dp else 8.dp, label = "dot"); Box(Modifier.size(wide, 8.dp).background(Color.White.copy(alpha = if (i == at) 1f else 0.5f), CircleShape)) }
                    }
                    actions()
                }
            }
        }
    }
}

@Composable private fun ClearButton(text: String, onClick: () -> Unit) =
    OutlinedButton(onClick, Modifier.fillMaxWidth().heightIn(min = 54.dp), shape = MaterialTheme.shapes.medium, border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.8f)), colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) { Text(text, style = MaterialTheme.typography.titleSmall) }

/** A form under a strip of photo. Everything scrolls together, so the keyboard never hides what is being typed. */
@Composable private fun Entry(title: String, photo: String, back: () -> Unit, body: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding().verticalScroll(rememberScrollState())) {
        Box(Modifier.fillMaxWidth().heightIn(min = 236.dp)) {
            Cover(photo, photo, emptyList(), Modifier.matchParentSize())
            Box(Modifier.matchParentSize().background(shade))
            RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, t(R.string.back), Modifier.statusBarsPadding().padding(16.dp), onClick = back)
            Text(title, Modifier.align(Alignment.BottomStart).caption(96.dp).padding(start = 24.dp, end = 24.dp, bottom = 44.dp).semantics { heading() }, color = Color.White, style = MaterialTheme.typography.displaySmall)
        }
        Column(Modifier.offset(y = (-26).dp).fillMaxWidth().background(MaterialTheme.colorScheme.background, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).navigationBarsPadding().padding(start = 24.dp, end = 24.dp, top = 26.dp).widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = body)
    }
}

@Composable internal fun SignInFlow(home: Home, backend: Backend, model: SignInModel = viewModel(key = backend.project.url + "|" + backend.project.key) { SignInModel(backend, createSavedStateHandle()) }) {
    var reading by rememberSaveable { mutableStateOf(false) }
    if (reading) { BackHandler { reading = false }; PrivacyPage { reading = false }; return }
    if (model.step == Step.WELCOME) { Welcome(home, model) { reading = true }; return }
    BackHandler { model.go(if (model.step == Step.RESET) Step.FORGOT else if (model.step == Step.FORGOT) Step.SIGN_IN else Step.WELCOME) }
    Entry(when (model.step) {
        Step.CREATE -> t(R.string.create_account)
        Step.CONFIRM -> t(R.string.confirm_email)
        Step.FORGOT -> t(R.string.forgot_title)
        Step.RESET -> t(R.string.reset_title)
        else -> t(R.string.sign_in)
    }, when (model.step) { Step.CREATE -> "kyoto"; Step.CONFIRM -> "siem-reap"; Step.FORGOT, Step.RESET -> "kuala-lumpur"; else -> "pokhara" }, { model.go(if (model.step == Step.RESET) Step.FORGOT else if (model.step == Step.FORGOT) Step.SIGN_IN else Step.WELCOME) }) {
        val step = model.step
        if (step == Step.CONFIRM || step == Step.RESET) Banner(t(if (step == Step.CONFIRM) R.string.confirm_sent else R.string.reset_sent, model.email), title = t(R.string.check_email))
        else Hint(t(when (step) { Step.CREATE -> R.string.create_intro; Step.FORGOT -> R.string.forgot_intro; else -> R.string.sign_in_intro }))
        if (step != Step.CONFIRM && step != Step.RESET) Input(t(R.string.email), model.email, typing = Typing.EMAIL, limit = 200, done = if (step == Step.FORGOT) ({ if (model.ready) model.submit() }) else null) { model.email = it.trim() }
        if (step == Step.CONFIRM || step == Step.RESET) Input(t(R.string.email_code), model.code, typing = Typing.CODE, limit = 12, done = if (step == Step.CONFIRM) ({ if (model.ready) model.submit() }) else null) { model.code = it }
        if (step == Step.SIGN_IN || step == Step.CREATE || step == Step.RESET) Input(t(if (step == Step.RESET) R.string.new_password else R.string.password), model.password,
            typing = if (step == Step.SIGN_IN) Typing.PASSWORD else Typing.NEW_PASSWORD, limit = 72, help = if (step == Step.SIGN_IN) null else t(R.string.password_rule, SignInModel.SHORTEST),
            done = { if (model.ready) model.submit() }) { model.password = it }
        model.problem?.let { Banner(t(it), tone = Tone.ERROR) }
        BigButton(t(when (step) { Step.CREATE -> R.string.create_account; Step.CONFIRM -> R.string.confirm; Step.FORGOT -> R.string.send_code; Step.RESET -> R.string.save_password; else -> R.string.sign_in }),
            enabled = model.ready, busy = model.busy, onClick = model::submit)
        when (step) {
            Step.SIGN_IN -> {
                TextButton({ model.go(Step.FORGOT) }, enabled = !model.busy) { Text(t(R.string.forgot)) }
                TextButton({ model.go(Step.CREATE) }, enabled = !model.busy) { Text(t(R.string.no_account)) }
            }
            Step.CREATE -> {
                TextButton({ model.go(Step.SIGN_IN) }, enabled = !model.busy) { Text(t(R.string.have_account)) }
                TextButton({ reading = true }) { Text(t(R.string.read_privacy)) }
            }
            Step.CONFIRM, Step.RESET -> {
                TextButton(model::resend, enabled = !model.busy && model.wait == 0) { Text(if (model.wait > 0) t(R.string.resend_wait, model.wait) else t(R.string.resend)) }
                Card(color = MaterialTheme.colorScheme.surfaceContainer) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Rounded.MarkEmailUnread, null, tint = MaterialTheme.colorScheme.secondary)
                        Hint(t(R.string.no_email_help))
                    }
                    if (step == Step.CONFIRM) TextButton(model::openedLink, enabled = !model.busy) { Text(t(R.string.opened_link)) }
                }
            }
            else -> {}
        }
    }
}

@Composable private fun Welcome(home: Home, model: SignInModel, privacy: () -> Unit) = Front(home) {
    var message by remember { mutableStateOf<Int?>(null) }
    val unlock = rememberScreenLock(t(R.string.unlock_title), t(R.string.unlock_text)) { right -> if (right == true) home.startAsGuest(true) else message = if (right == null) R.string.no_screen_lock else null }
    BigButton(t(R.string.create_account)) { model.go(Step.CREATE) }
    ClearButton(t(R.string.sign_in)) { model.go(Step.SIGN_IN) }
    message?.let { Banner(t(it), tone = Tone.WARN) }
    TextButton({ if (home.guestMustUnlock) unlock() else home.startAsGuest() }, Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp), colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text(t(R.string.guest_start), style = MaterialTheme.typography.titleSmall) }
    FlowRow(Modifier.fillMaxWidth(), Arrangement.Center) {
        TextButton(privacy, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text(t(R.string.privacy)) }
        if (home.canConfigure) TextButton(home::forgetProject, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text(t(R.string.change_project)) }
    }
}

/** Upgrading from version 3 needs one connection, because it never noted whose session it had saved. */
@Composable internal fun ConnectOnce(backend: Backend) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.Center) {
        Empty(Icons.Rounded.Lock, t(R.string.connect_once_title), t(R.string.connect_once_text))
        BigButton(t(R.string.try_again), busy = busy) { busy = true; scope.launch { try { backend.keeper.open() } finally { busy = false } } }
        TextButton({ scope.launch { backend.keeper.clear() } }, Modifier.align(Alignment.CenterHorizontally)) { Text(t(R.string.sign_in_instead)) }
    }
}

/** Asks for the phone's own PIN, pattern or password. [done] is told whether it was right, or null when none is set. */
@Suppress("DEPRECATION")
@Composable internal fun rememberScreenLock(title: String, text: String, done: (Boolean?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val lock = remember { context.getSystemService(KeyguardManager::class.java) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { done(it.resultCode == Activity.RESULT_OK && lock.isDeviceSecure) }
    return {
        val intent = if (lock.isDeviceSecure) lock.createConfirmDeviceCredentialIntent(title, text) else null
        if (intent == null) done(null) else ask.launch(intent)
    }
}

/** Only for builds without a bundled project: trips on this phone behind its screen lock, or the owner's own project. */
@Composable internal fun DeviceGate(home: Home, unlocked: () -> Unit) {
    var connecting by rememberSaveable { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(null) }
    if (connecting) { ProjectSetup(home) { connecting = false }; return }
    val unlock = rememberScreenLock(t(R.string.unlock_title), t(R.string.unlock_text)) { right -> if (right == true) unlocked() else message = if (right == null) R.string.no_screen_lock else null }
    Front(home) {
        Text(t(R.string.device_intro), color = Color.White, style = MaterialTheme.typography.bodySmall)
        message?.let { Banner(t(it), tone = Tone.WARN) }
        BigButton(t(R.string.unlock), icon = Icons.Rounded.Lock, onClick = unlock)
        ClearButton(t(R.string.connect_project)) { connecting = true }
    }
}

@Composable private fun ProjectSetup(home: Home, back: () -> Unit) {
    var url by rememberSaveable { mutableStateOf("") }
    var key by rememberSaveable { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    BackHandler(onBack = back)
    Page(t(R.string.project_title), back) {
        Hint(t(R.string.project_intro))
        Input(t(R.string.project_url), url, typing = Typing.URL) { url = it }
        Input(t(R.string.project_key), key, typing = Typing.URL) { key = it }
        if (wrong) Banner(t(R.string.project_wrong), tone = Tone.ERROR)
        BigButton(t(R.string.continue_)) { wrong = !home.configure(url, key) }
    }
}
