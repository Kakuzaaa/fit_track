package com.example.fitnesstracker

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.fitnesstracker.ui.LocalAppContainer
import com.example.fitnesstracker.ui.MainViewModel
import com.example.fitnesstracker.ui.navigation.FitTrackerAppRoot
import com.example.fitnesstracker.ui.theme.FitnessTrackerTheme
import com.example.fitnesstracker.ui.theme.isDarkThemeEnabled

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as FitTrackerApp).container
        setContent {
            val mainViewModel: MainViewModel = viewModel {
                MainViewModel(container.settingsRepository)
            }
            val themeMode by mainViewModel.themeMode.collectAsStateWithLifecycle()
            val darkTheme = isDarkThemeEnabled(themeMode)
            val view = LocalView.current
            val window = this@MainActivity.window
            // Иконки системных баров должны соответствовать теме приложения, а не только системной.
            SideEffect {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
            CompositionLocalProvider(LocalAppContainer provides container) {
                FitnessTrackerTheme(themeMode = themeMode) {
                    FitTrackerAppRoot()
                }
            }
        }
    }
}
