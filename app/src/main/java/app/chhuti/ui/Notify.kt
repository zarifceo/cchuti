package app.chhuti.ui

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS
import android.provider.Settings.EXTRA_APP_PACKAGE
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.chhuti.*
import app.chhuti.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** This context in the language chosen in the app, for the parts of it that run without a screen. */
internal fun Context.speaking(tag: String): Context =
    if (tag.isEmpty()) this else createConfigurationContext(Configuration(resources.configuration).apply { setLocale(java.util.Locale.forLanguageTag(tag)) })

internal object Reminders {
    private const val JOB = 41
    private const val EVERY = 4 * 3_600_000L
    private const val CHANNEL = "trips"

    fun allowed(context: Context) = NotificationManagerCompat.from(context).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    /** Keeps the job in step with the setting. Cheap enough for every start of the app. */
    fun schedule(context: Context) {
        val jobs = context.getSystemService(JobScheduler::class.java)
        if (!context.home.settings.reminders) jobs.cancel(JOB)
        else if (jobs.getPendingJob(JOB) == null) jobs.schedule(JobInfo.Builder(JOB, ComponentName(context, ReminderJob::class.java)).setPeriodic(EVERY).setPersisted(true).build())
    }

    /** Works out what to say, says what hasn't been said yet, and returns it. */
    suspend fun run(context: Context, today: LocalDate = LocalDate.now(), now: LocalTime = LocalTime.now()): List<Reminder> {
        val home = context.home
        if (!home.settings.reminders || !allowed(context)) return emptyList()
        val words = Words(context.speaking(home.settings.language))
        val content = home.content(words.bengali).await()
        val desk = home.currentDesk() ?: return emptyList()
        val state = desk.book.opened()
        val due = remindersFor(state.trips, content.atlas, content.catalog, today, now) + if (now.hour in 8..20) changes(desk) else emptyList()
        val told = home.settings.told
        val fresh = due.filter { it.key !in told }
        fresh.forEach { show(context, words, it) }
        // Old keys only matter while they could come up again.
        home.settings.told = (told.toList().takeLast(400) + fresh.map { it.key }).toSet()
        return fresh
    }

    /** Shared trips somebody else has worked on since this person last looked. */
    private suspend fun changes(desk: Desk): List<Reminder> {
        val cloud = desk.cloud ?: return emptyList()
        desk.refreshAll()
        val state = desk.book.state ?: return emptyList()
        return state.links.filterValues { it.ended.isEmpty() && it.revision > 1 }.mapNotNull { (id, link) ->
            val trip = state.trips.find { it.id == id } ?: return@mapNotNull null
            val last = try { cloud.signed { history(it, id) } } catch (e: CancellationException) { throw e } catch (_: Exception) { return@mapNotNull null }
            val others = last.filter { it.author != cloud.me && runCatching { java.time.OffsetDateTime.parse(it.savedAt).toInstant() > Instant.ofEpochMilli(link.seenAt) }.getOrDefault(false) }
            if (link.seenAt == 0L || others.isEmpty()) return@mapNotNull null
            val names = others.mapNotNull { entry -> link.members.find { it.id == entry.author }?.name }.distinct()
            Reminder("$id/changed/${others.maxOf { it.number }}", trip, Nudge.CHANGED, LocalDate.now(), names.joinToString(", "))
        }
    }

    private fun show(context: Context, words: Words, reminder: Reminder) {
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, words(R.string.reminders), NotificationManager.IMPORTANCE_DEFAULT))
        val country = reminder.country?.let { if (words.bengali) it.nameBn else it.name }.orEmpty()
        val day = words.date(Dates.format(reminder.date))
        val text = when (reminder.kind) {
            Nudge.APPLY -> words(R.string.remind_apply, country, day)
            Nudge.WINDOW_OPEN -> words(R.string.remind_window, country)
            Nudge.ARRIVAL_FORM -> words(R.string.remind_form, reminder.name, country)
            Nudge.LEAVING -> reminder.trip.checklist.let { list -> if (list.any { !it.done }) words(R.string.remind_packing, list.count { !it.done }) else words(R.string.remind_ready) }
            Nudge.BOOKING -> listOfNotNull(words.day(Dates.format(reminder.date)), words.clock(reminder.time)).joinToString(", ") + ": " + reminder.name
            Nudge.CHANGED -> if (reminder.name.isBlank()) words(R.string.remind_changed_quiet) else words(R.string.remind_changed, reminder.name)
        }
        val title = if (reminder.kind == Nudge.LEAVING) words(R.string.remind_leaving, reminder.trip.name) else reminder.trip.name
        val open = Intent(context, MainActivity::class.java).setAction("open/" + reminder.trip.id).putExtra(MainActivity.TRIP, reminder.trip.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        fun note(title: String, text: String?) = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_note).setColor(0xFFC83A25.toInt()).setContentTitle(title).setContentText(text)
        // A locked phone only says that there is something, not where somebody is travelling.
        val note = note(title, text).setStyle(NotificationCompat.BigTextStyle().bigText(text)).setAutoCancel(true).setOnlyAlertOnce(true).setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(note(words(R.string.app_name), words(R.string.remind_locked)).build())
            .setContentIntent(PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build()
        // Newer news about the same thing replaces the older.
        try { manager.notify(reminder.trip.id + reminder.kind + (reminder.country?.id ?: "") + if (reminder.kind == Nudge.BOOKING || reminder.kind == Nudge.ARRIVAL_FORM) reminder.key else "", 1, note) } catch (_: SecurityException) { }
    }
}

class ReminderJob : JobService() {
    private val scope = MainScope()
    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch { try { Reminders.run(applicationContext) } catch (e: CancellationException) { throw e } catch (_: Exception) { } finally { jobFinished(params, false) } }
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean { scope.coroutineContext.cancelChildren(); return true }
}

/** Whether reminders are on, and how to change that. Newer phones ask the person first. */
internal class ReminderChoice(val on: Boolean, val refused: Boolean, val change: (Boolean) -> Unit)

@Composable internal fun rememberReminders(): ReminderChoice {
    val context = LocalContext.current
    val settings = context.home.settings
    var on by remember { mutableStateOf(settings.reminders && Reminders.allowed(context)) }
    var refused by remember { mutableStateOf(false) }
    fun set(value: Boolean) { settings.reminders = value; on = value; refused = false; Reminders.schedule(context) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) set(true) else refused = true }
    return ReminderChoice(on, refused) { value -> if (!value || Reminders.allowed(context)) set(value) else if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else refused = true }
}

@Composable internal fun ReminderSwitch() {
    val context = LocalContext.current
    val choice = rememberReminders()
    Column {
        Switched(t(R.string.reminders), choice.on, t(R.string.reminders_text), onChange = choice.change)
        if (choice.refused) {
            Hint(t(R.string.reminders_refused))
            TextButton({ context.start(Intent(ACTION_APP_NOTIFICATION_SETTINGS).putExtra(EXTRA_APP_PACKAGE, context.packageName)) }) { Text(t(R.string.open_settings)) }
        }
    }
}
