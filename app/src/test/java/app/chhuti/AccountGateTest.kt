package app.chhuti

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccountGateTest {
    @get:Rule val ui = createComposeRule()

    @Test fun signedOutUsersCannotOpenThePlanner() {
        val app = ApplicationProvider.getApplicationContext<ChhutiApp>()
        val account = Account(app)
        ui.setContent { ChhutiTheme { AuthGate(account,app) } }
        if (!account.project.valid) {
            ui.onNodeWithText("Connect cloud account").performScrollTo().performClick()
            ui.onNodeWithText("Continue").performScrollTo().performClick()
            ui.onNodeWithText("Use the project URL and sb_publishable_ client key.").assertExists()
        } else {
            ui.onNodeWithText("Sign in").assertIsNotEnabled()
        }
        ui.onNodeWithText("My trips").assertDoesNotExist()
        ui.onNodeWithText("Plan a trip").assertDoesNotExist()
    }
}
