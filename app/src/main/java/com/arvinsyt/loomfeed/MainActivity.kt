package com.arvinsyt.loomfeed

import android.graphics.Color
import android.os.Bundle
import android.os.Looper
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
import com.arvinsyt.loomfeed.core.designsystem.isLoomfeedDarkTheme
import com.arvinsyt.loomfeed.core.model.UserPreferences
import com.arvinsyt.loomfeed.di.LoomfeedApplication
import com.arvinsyt.loomfeed.navigation.LoomfeedApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val appContainer = (application as LoomfeedApplication).appContainer
        if (savedInstanceState == null) {
            Looper.myQueue().addIdleHandler {
                appContainer.scheduleStartupIdleMaintenance()
                false
            }
        }
        val userPreferencesRepository = appContainer.userPreferencesRepository
        setContent {
            val preferences by userPreferencesRepository.preferences
                .collectAsStateWithLifecycle(initialValue = UserPreferences())
            val effectiveDark = isLoomfeedDarkTheme(
                themeMode = preferences.themeMode,
                isSystemDark = isSystemInDarkTheme(),
            )
            LaunchedEffect(effectiveDark) {
                val barStyle = if (effectiveDark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(
                        scrim = Color.TRANSPARENT,
                        darkScrim = DEFAULT_DARK_SCRIM_FOR_API_24_25,
                    )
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

    private companion object {
        // Matches AndroidX EdgeToEdge DefaultDarkScrim so API 24-25 white nav buttons remain legible
        const val DEFAULT_DARK_SCRIM_FOR_API_24_25 = 0x801B1B1B.toInt()
    }
}

@Preview(showBackground = true)
@Composable
private fun LoomfeedAppPreview() {
    LoomfeedTheme(useDynamicColor = false) {
        LoomfeedApp()
    }
}
