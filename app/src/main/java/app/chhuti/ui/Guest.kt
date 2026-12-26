package app.chhuti.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.chhuti.R

/**
 * The way to the sign-in screens for somebody who uses the app without an account, or null when there is none:
 * they are signed in, or this build knows no server. The code of an invitation is kept until they are back.
 */
internal val LocalAccountDoor = staticCompositionLocalOf<((invite: String?) -> Unit)?> { null }

/** Says that something needs an account. Where one can be had, the way there stands next to it. [none] is for builds without accounts. */
@Composable internal fun AccountNote(none: Int, invite: String? = null) {
    val door = LocalAccountDoor.current
    if (door == null) Banner(t(none)) else Banner(t(R.string.guest_needs_text), title = t(R.string.guest_needs_title), action = t(R.string.guest_door)) { door(invite) }
}

/** What an account adds, for the profile and the Community tab. */
@Composable internal fun AccountOffer(modifier: Modifier = Modifier) {
    val door = LocalAccountDoor.current ?: return
    Card(modifier, color = MaterialTheme.colorScheme.secondaryContainer, padding = 20.dp) {
        Text(t(R.string.guest_offer_title), style = MaterialTheme.typography.titleLarge)
        Text(t(R.string.guest_offer_text))
        BigButton(t(R.string.guest_door)) { door(null) }
    }
}
