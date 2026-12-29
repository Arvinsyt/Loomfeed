package com.arvinsyt.loomfeed

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.arvinsyt.loomfeed.core.designsystem.LoomfeedTheme
import com.arvinsyt.loomfeed.navigation.LoomfeedApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LoomfeedTheme {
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
