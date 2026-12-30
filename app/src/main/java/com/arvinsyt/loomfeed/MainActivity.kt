package com.arvinsyt.loomfeed

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedTheme
import com.arvinsyt.loomfeed.core.model.ThemeMode
import com.arvinsyt.loomfeed.core.model.UserPreferences
import com.arvinsyt.loomfeed.di.LoomfeedApplication
import com.arvinsyt.loomfeed.navigation.LoomfeedApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val userPreferencesRepository = (application as LoomfeedApplication)
            .appContainer
            .userPreferencesRepository
        setContent {
            val preferences by userPreferencesRepository.preferences
                .collectAsStateWithLifecycle(initialValue = UserPreferences())
            val isSystemDark = isSystemInDarkTheme()
            val effectiveDark = when (preferences.themeMode) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                ThemeMode.SYSTEM -> isSystemDark
            }
            LaunchedEffect(effectiveDark) {
                val barStyle = if (effectiveDark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle,
                )
            }
            LoomfeedTheme(
                themeMode = preferences.themeMode,
                useAmoledBlack = preferences.useAmoledBlack,
                useDynamicColor = preferences.useDynamicColor,
            ) {
                LoomfeedApp()
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun LoomfeedAppPreview() {
    LoomfeedTheme(useDynamicColor = false) {
        LoomfeedApp()
    }
}
