package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.wallpaper.WallpaperConfig

/**
 * Transparent frosted chalkboard dialog for editing the Rainy Cafe Desk wall board text.
 * Supports up to 40 characters (default "Good Vibes Only") and previews the smiley below.
 */
@Composable
fun BoardTextDialog(
    initialText: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
    wrapInDialog: Boolean = true,
) {
    var draft by remember(initialText) {
        mutableStateOf(initialText.take(WallpaperConfig.MAX_CAFE_BOARD_CHARS))
    }

    val content: @Composable () -> Unit = {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Color(0xCC12141E),
            border = BorderStroke(1.2.dp, Color(0x66FFD9A0)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.board_dialog_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = Color(0xFFFFE6C2),
                )

                // Live mini chalkboard preview with smiley below
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF1A1B22),
                    border = BorderStroke(2.dp, Color(0xFF9C6D46)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val displayText = draft.trim().ifBlank { WallpaperConfig.DEFAULT_CAFE_BOARD_TEXT }
                        Text(
                            text = displayText,
                            style = MaterialTheme.typography.titleLarge,
                            color = Color(0xFFF5D8BA),
                            textAlign = TextAlign.Center,
                        )
                        Canvas(
                            modifier = Modifier
                                .width(34.dp)
                                .height(22.dp),
                        ) {
                            val cx = size.width * 0.5f
                            val eyeY = size.height * 0.28f
                            val ink = Color(0xFFF5D8BA)
                            drawCircle(ink, radius = 2.4f.dp.toPx(), center = Offset(cx - 7.dp.toPx(), eyeY))
                            drawCircle(ink, radius = 2.4f.dp.toPx(), center = Offset(cx + 7.dp.toPx(), eyeY))
                            drawArc(
                                color = ink,
                                startAngle = 20f,
                                sweepAngle = 140f,
                                useCenter = false,
                                topLeft = Offset(cx - 11.dp.toPx(), size.height * 0.14f),
                                size = Size(22.dp.toPx(), 16.dp.toPx()),
                                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = draft,
                    onValueChange = { incoming ->
                        draft = incoming.replace("\n", " ").take(WallpaperConfig.MAX_CAFE_BOARD_CHARS)
                    },
                    singleLine = true,
                    placeholder = {
                        Text(
                            text = WallpaperConfig.DEFAULT_CAFE_BOARD_TEXT,
                            color = Color(0x88F5D8BA),
                        )
                    },
                    supportingText = {
                        Text(
                            text = "${draft.length}/${WallpaperConfig.MAX_CAFE_BOARD_CHARS}",
                            color = Color(0xAAFFE6C2),
                        )
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            onSave(draft.trim().ifBlank { WallpaperConfig.DEFAULT_CAFE_BOARD_TEXT })
                        },
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color(0xFFFFC978),
                        unfocusedBorderColor = Color(0x66FFE6C2),
                        focusedTextColor = Color(0xFFFFF4E3),
                        unfocusedTextColor = Color(0xFFFFF4E3),
                        cursorColor = Color(0xFFFFC978),
                        focusedContainerColor = Color(0x44000000),
                        unfocusedContainerColor = Color(0x33000000),
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("board_text_input"),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = { draft = WallpaperConfig.DEFAULT_CAFE_BOARD_TEXT },
                        modifier = Modifier.testTag("board_reset_button"),
                    ) {
                        Text(
                            text = stringResource(R.string.action_reset),
                            color = Color(0xCCFFE6C2),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("board_cancel_button"),
                        ) {
                            Text(
                                text = stringResource(R.string.action_cancel),
                                color = Color(0xCCFFFFFF),
                            )
                        }
                        Button(
                            onClick = {
                                onSave(draft.trim().ifBlank { WallpaperConfig.DEFAULT_CAFE_BOARD_TEXT })
                            },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFFFC14D),
                                contentColor = Color(0xFF1D1508),
                            ),
                            modifier = Modifier.testTag("board_save_button"),
                        ) {
                            Text(text = stringResource(R.string.action_save))
                        }
                    }
                }
            }
        }
    }

    if (wrapInDialog) {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Spacer(modifier = Modifier.height(1.dp))
            content()
        }
    } else {
        content()
    }
}
