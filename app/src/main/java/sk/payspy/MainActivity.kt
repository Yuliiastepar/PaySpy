package sk.payspy

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import sk.payspy.ui.PaySpyNavHost
import sk.payspy.ui.theme.PaySpyTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            PaySpyTheme { PaySpyNavHost() }
        }
    }
}
