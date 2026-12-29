package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocationCity
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.wallpaper.CafeWeatherRepository
import com.example.wallpaper.CitySearchResult
import kotlinx.coroutines.launch

/**
 * Frosted dialog prompted when opening the City Sync (Rainy Cafe Desk) scene without a saved city.
 * Uses Open-Meteo geocoding (no location permission required).
 */
@Composable
fun CitySyncDialog(
    initialCityName: String,
    weatherRepo: CafeWeatherRepository,
    onCitySelected: (CitySearchResult) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var query by remember(initialCityName) { mutableStateOf(initialCityName) }
    var searching by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<CitySearchResult>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }

    val noResultsMsg = stringResource(R.string.label_no_city_results)
    val errorMsg = stringResource(R.string.label_city_error)

    val runSearch: () -> Unit = {
        val trimmed = query.trim()
        if (trimmed.length >= 2) {
            searching = true
            message = null
            scope.launch {
                val res = weatherRepo.searchCity(trimmed)
                searching = false
                res.onSuccess { list ->
                    results = list
                    message = if (list.isEmpty()) noResultsMsg else null
                }.onFailure {
                    results = emptyList()
                    message = errorMsg
                }
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Color(0xD912141E),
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
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.LocationOn,
                        contentDescription = null,
                        tint = Color(0xFFFFC978),
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = stringResource(R.string.city_prompt_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = Color(0xFFFFE6C2),
                    )
                }

                Text(
                    text = stringResource(R.string.city_prompt_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xCCFFEED4),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        label = {
                            Text(
                                text = stringResource(R.string.label_city_search),
                                color = Color(0xBBFFE6C2),
                            )
                        },
                        placeholder = {
                            Text(
                                text = stringResource(R.string.hint_city_search),
                                color = Color(0x77FFE6C2),
                            )
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { runSearch() }),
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
                            .weight(1f)
                            .testTag("city_prompt_input"),
                    )

                    Button(
                        onClick = runSearch,
                        enabled = !searching && query.trim().length >= 2,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFFFC14D),
                            contentColor = Color(0xFF1D1508),
                            disabledContainerColor = Color(0x44FFC14D),
                            disabledContentColor = Color(0x99FFF4E3),
                        ),
                        modifier = Modifier.testTag("city_prompt_find_button"),
                    ) {
                        if (searching) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color(0xFF1D1508),
                            )
                        } else {
                            Text(text = stringResource(R.string.action_search))
                        }
                    }
                }

                if (message != null) {
                    Text(
                        text = message ?: "",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFFFB47B),
                    )
                }

                if (results.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0x55000000),
                        border = BorderStroke(1.dp, Color(0x44FFD9A0)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            results.forEachIndexed { idx, result ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onCitySelected(result) }
                                        .padding(horizontal = 12.dp, vertical = 12.dp)
                                        .testTag("city_prompt_result_$idx"),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.LocationCity,
                                        contentDescription = null,
                                        tint = Color(0xFFFFC978),
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = result.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color(0xFFFFF4E3),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("city_prompt_skip_button"),
                    ) {
                        Text(
                            text = stringResource(R.string.action_skip),
                            color = Color(0xCCFFE6C2),
                        )
                    }
                }
            }
        }
    }
}
