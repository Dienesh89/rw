package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.example.ui.BoardTextDialog
import com.example.ui.theme.StudyGlowTheme
import com.example.wallpaper.WallpaperPreferences

/**
 * Lightweight transparent dialog activity launched when tapping the chalkboard
 * directly on the Rainy Cafe Desk live wallpaper.
 */
class BoardEditActivity : ComponentActivity() {
    private lateinit var preferences: WallpaperPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preferences = WallpaperPreferences(this)
        val initial = preferences.readConfig().cafeBoardText

        setContent {
            StudyGlowTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { finish() },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                    ) {
                        BoardTextDialog(
                            initialText = initial,
                            onSave = { updated ->
                                preferences.setCafeBoardText(updated)
                                finish()
                            },
                            onDismiss = { finish() },
                            wrapInDialog = false,
                        )
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        preferences.release()
        super.onDestroy()
    }
}
