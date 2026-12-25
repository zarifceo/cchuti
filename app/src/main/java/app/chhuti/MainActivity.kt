package app.chhuti

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as ChhutiApp
        val account = androidx.lifecycle.ViewModelProvider(this)[Account::class.java]
        setContent {
            ChhutiTheme {
                AuthGate(account, app)
            }
        }
    }
}
