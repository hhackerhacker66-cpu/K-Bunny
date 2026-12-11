package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.navigation.GopiPrintAppRoot
import com.example.ui.theme.GopiPrintTheme
import com.example.viewmodel.GopiPrintViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: GopiPrintViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val prefs by viewModel.preferences.collectAsStateWithLifecycle()
            GopiPrintTheme(
                themeMode = prefs.themeMode,
                customAccent = prefs.customAccentColor
            ) {
                GopiPrintAppRoot(viewModel = viewModel)
            }
        }
    }
}
