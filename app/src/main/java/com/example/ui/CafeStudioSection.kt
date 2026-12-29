package com.example.ui

import android.app.TimePickerDialog
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.LocationCity
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.wallpaper.CachedCafeWeather
import com.example.wallpaper.CafeLampSchedule
import com.example.wallpaper.CafeSunlightMode
import com.example.wallpaper.CafeTimePreview
import com.example.wallpaper.CafeWeatherRepository
import com.example.wallpaper.CitySearchResult
import com.example.wallpaper.WallpaperConfig
import com.example.wallpaper.WeatherPreviewMode
import kotlinx.coroutines.launch

/**
 * Rainy Cafe Desk settings cards inside WallpaperStudioSheet:
 *  - Board text editor trigger & auto lamp schedule (6 PM ON / 6 AM OFF, adjustable)
 *  - Open-Meteo city search (no location permission), live readout, show-text toggle,
 *    and Preview weather selector (Auto, Clear, Rain, Storm, Fog, Dust, Snow)
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CafeStudioSections(
    config: WallpaperConfig,
    cachedWeather: CachedCafeWeather,
    weatherRepo: CafeWeatherRepository,
    onConfigChange: ((WallpaperConfig) -> WallpaperConfig) -> Unit,
    onEditBoardClick: () -> Unit,
    onRefreshWeatherNow: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var cityQuery by remember { mutableStateOf(config.cafeCityName) }
    var searching by remember { mutableStateOf(false) }
    var searchResults by remember { mutableStateOf<List<CitySearchResult>>(emptyList()) }
    var searchMessage by remember { mutableStateOf<String?>(null) }

    val noCityResultsMsg = stringResource(R.string.label_no_city_results)
    val cityErrorMsg = stringResource(R.string.label_city_error)

    val runCitySearch: () -> Unit = {
        val trimmed = cityQuery.trim()
        if (trimmed.length >= 2) {
            searching = true
            searchMessage = null
            scope.launch {
                val res = weatherRepo.searchCity(trimmed)
                searching = false
                res.onSuccess { list ->
                    searchResults = list
                    searchMessage = if (list.isEmpty()) noCityResultsMsg else null
                }.onFailure {
                    searchResults = emptyList()
                    searchMessage = cityErrorMsg
                }
            }
        }
    }

    // Rainy Cafe Desk Board & Lamp Schedule card
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.Schedule,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.section_cafe).uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            // Chalkboard text quick edit row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = stringResource(R.string.label_board_text),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = config.cafeBoardText.ifBlank { WallpaperConfig.DEFAULT_CAFE_BOARD_TEXT },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutlinedButton(
                    onClick = onEditBoardClick,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.testTag("studio_edit_board_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(R.string.action_edit_board))
                }
            }

            // Auto lamp schedule toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = stringResource(R.string.label_auto_schedule),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.hint_auto_schedule),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = config.cafeAutoScheduleEnabled,
                    onCheckedChange = { enabled ->
                        onConfigChange {
                            it.copy(
                                cafeAutoScheduleEnabled = enabled,
                                cafeManualOverrideUntilMs = 0L,
                            )
                        }
                    },
                    modifier = Modifier.testTag("toggle_cafe_auto_schedule"),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = MaterialTheme.colorScheme.primary,
                        uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        uncheckedTrackColor = MaterialTheme.colorScheme.surface,
                    ),
                )
            }

            // Show / hide sleeping desk cat toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = stringResource(R.string.label_show_cat),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.hint_show_cat),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = config.cafeShowCat,
                    onCheckedChange = { enabled ->
                        onConfigChange { it.copy(cafeShowCat = enabled) }
                    },
                    modifier = Modifier.testTag("toggle_cafe_show_cat"),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = MaterialTheme.colorScheme.primary,
                        uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        uncheckedTrackColor = MaterialTheme.colorScheme.surface,
                    ),
                )
            }

            if (config.cafeAutoScheduleEnabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            val h = config.cafeLampOnMinutes / 60
                            val m = config.cafeLampOnMinutes % 60
                            TimePickerDialog(
                                context,
                                { _, hour, minute ->
                                    onConfigChange {
                                        it.copy(
                                            cafeLampOnMinutes = hour * 60 + minute,
                                            cafeManualOverrideUntilMs = 0L,
                                        )
                                    }
                                },
                                h,
                                m,
                                config.use24Hour,
                            ).show()
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("cafe_on_time_button"),
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = stringResource(R.string.label_lamp_on_time),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = CafeLampSchedule.formatMinutes(config.cafeLampOnMinutes, config.use24Hour),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            val h = config.cafeLampOffMinutes / 60
                            val m = config.cafeLampOffMinutes % 60
                            TimePickerDialog(
                                context,
                                { _, hour, minute ->
                                    onConfigChange {
                                        it.copy(
                                            cafeLampOffMinutes = hour * 60 + minute,
                                            cafeManualOverrideUntilMs = 0L,
                                        )
                                    }
                                },
                                h,
                                m,
                                config.use24Hour,
                            ).show()
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("cafe_off_time_button"),
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = stringResource(R.string.label_lamp_off_time),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = CafeLampSchedule.formatMinutes(config.cafeLampOffMinutes, config.use24Hour),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }
    }

    // Real-time Open-Meteo Weather card
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Outlined.Cloud,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.section_weather).uppercase(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (config.hasCafeLocation) {
                    IconButton(
                        onClick = onRefreshWeatherNow,
                        modifier = Modifier.testTag("refresh_weather_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.cd_refresh_weather),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            // Saved city summary
            val statusSummary = if (config.hasCafeLocation) {
                val base = stringResource(R.string.label_saved_city, config.cafeCityName)
                if (cachedWeather.hasData) {
                    "$base · ${cachedWeather.temperatureC.toInt()}°C · ${cachedWeather.conditionLabel}"
                } else {
                    base
                }
            } else {
                stringResource(R.string.label_no_city_saved)
            }
            Text(
                text = statusSummary,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // City search input + Find button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = cityQuery,
                    onValueChange = { cityQuery = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.label_city_search)) },
                    placeholder = { Text(stringResource(R.string.hint_city_search)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { runCitySearch() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("weather_city_input"),
                )
                TextButton(
                    onClick = runCitySearch,
                    enabled = !searching && cityQuery.trim().length >= 2,
                    modifier = Modifier.testTag("weather_city_search_button"),
                ) {
                    if (searching) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Text(text = stringResource(R.string.action_search))
                    }
                }
            }

            if (searchMessage != null) {
                Text(
                    text = searchMessage ?: "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }

            if (searchResults.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        searchResults.forEachIndexed { idx, result ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        searchResults = emptyList()
                                        searchMessage = null
                                        cityQuery = result.name
                                        onConfigChange {
                                            it.copy(
                                                cafeCityName = result.name,
                                                cafeLatitude = result.latitude,
                                                cafeLongitude = result.longitude,
                                            )
                                        }
                                        scope.launch {
                                            weatherRepo.refreshWeatherIfNeeded(
                                                cityName = result.name,
                                                latitude = result.latitude,
                                                longitude = result.longitude,
                                                force = true,
                                            )
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 12.dp)
                                    .testTag("city_result_$idx"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.LocationCity,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = result.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // Show weather near clock switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.label_show_weather_text),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = config.cafeShowWeatherText,
                    onCheckedChange = { checked ->
                        onConfigChange { it.copy(cafeShowWeatherText = checked) }
                    },
                    modifier = Modifier.testTag("toggle_cafe_weather_text"),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = MaterialTheme.colorScheme.primary,
                        uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        uncheckedTrackColor = MaterialTheme.colorScheme.surface,
                    ),
                )
            }

            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.label_preview_weather),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                WeatherPreviewMode.entries.forEach { mode ->
                    val selected = config.cafeWeatherPreviewMode == mode
                    FilterChip(
                        selected = selected,
                        onClick = { onConfigChange { it.copy(cafeWeatherPreviewMode = mode) } },
                        label = {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        },
                        modifier = Modifier.testTag("preview_weather_${mode.id}"),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                            containerColor = MaterialTheme.colorScheme.surface,
                            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = MaterialTheme.colorScheme.outlineVariant,
                            selectedBorderColor = MaterialTheme.colorScheme.primary,
                        ),
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.label_time_preview),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                CafeTimePreview.entries.forEach { mode ->
                    val selected = config.cafeTimePreview == mode
                    FilterChip(
                        selected = selected,
                        onClick = { onConfigChange { it.copy(cafeTimePreview = mode) } },
                        label = {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        },
                        modifier = Modifier.testTag("preview_time_${mode.id}"),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                            containerColor = MaterialTheme.colorScheme.surface,
                            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = MaterialTheme.colorScheme.outlineVariant,
                            selectedBorderColor = MaterialTheme.colorScheme.primary,
                        ),
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.label_sunlight_style),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                CafeSunlightMode.entries.forEach { mode ->
                    val selected = config.cafeSunlightMode == mode
                    FilterChip(
                        selected = selected,
                        onClick = { onConfigChange { it.copy(cafeSunlightMode = mode) } },
                        label = {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        },
                        modifier = Modifier.testTag("sunlight_mode_${mode.id}"),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                            containerColor = MaterialTheme.colorScheme.surface,
                            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = MaterialTheme.colorScheme.outlineVariant,
                            selectedBorderColor = MaterialTheme.colorScheme.primary,
                        ),
                    )
                }
            }
        }
    }
}
