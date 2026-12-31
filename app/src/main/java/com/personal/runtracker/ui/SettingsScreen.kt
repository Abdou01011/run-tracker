package com.personal.runtracker.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.runtracker.BuildConfig
import com.personal.runtracker.model.GoalType
import com.personal.runtracker.settings.AppSettings
import com.personal.runtracker.settings.MapStyleOption
import com.personal.runtracker.ui.theme.LocalWoodyEdition
import com.personal.runtracker.ui.theme.WoodyEdition

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalWoodyEdition.current
    val switchColors = SwitchDefaults.colors(
        checkedThumbColor = palette.onAccent,
        checkedTrackColor = palette.accent,
        uncheckedThumbColor = palette.muted,
        uncheckedTrackColor = palette.surfaceAlt,
        uncheckedBorderColor = palette.border
    )

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(palette.bg)
            .statusBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "SETTINGS",
                style = MaterialTheme.typography.titleLarge,
                color = palette.accent,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold
            )
        }

        // Woody Cat theme editions
        item {
            SectionCard(title = "WOODY CAT THEME", palette = palette) {
                Text(
                    text = "Matches the ctOS Woody Cat palette switcher on your desktop.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.muted
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    WoodyEdition.entries.forEach { edition ->
                        val selected = settings.themeEdition == edition
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = edition.bg,
                            border = BorderStroke(
                                width = if (selected) 2.dp else 1.dp,
                                color = if (selected) edition.accent else edition.border
                            ),
                            modifier = Modifier
                                .width(112.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { onUpdateSettings(settings.copy(themeEdition = edition)) }
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clip(CircleShape)
                                            .background(edition.accent)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clip(CircleShape)
                                            .background(edition.accent2)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clip(CircleShape)
                                            .background(edition.mint)
                                    )
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = edition.label,
                                    color = edition.text,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2
                                )
                                if (selected) {
                                    Text(
                                        text = "ACTIVE",
                                        color = edition.accent,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontSize = 9.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Map style
        item {
            SectionCard(title = "MAP STYLE", palette = palette) {
                Text(
                    text = "Free OpenFreeMap vector tiles — no API key needed. Full-colour buildings, parks, water and labels.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.muted
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MapStyleOption.entries.forEach { option ->
                        SettingsPill(
                            text = option.label.uppercase(),
                            selected = settings.mapStyle == option,
                            onClick = { onUpdateSettings(settings.copy(mapStyle = option)) }
                        )
                    }
                }
            }
        }

        // Running defaults
        item {
            SectionCard(title = "RUNNING DEFAULTS", palette = palette) {
                SettingsToggleRow(
                    title = "Laps enabled",
                    subtitle = "Show lap controls and splits",
                    checked = settings.lapsEnabled,
                    colors = switchColors
                ) { onUpdateSettings(settings.copy(lapsEnabled = it)) }
                SettingsToggleRow(
                    title = "Auto-pause",
                    subtitle = "Pause automatically when stationary for 8 s",
                    checked = settings.autoPauseEnabled,
                    colors = switchColors
                ) { onUpdateSettings(settings.copy(autoPauseEnabled = it)) }
                SettingsToggleRow(
                    title = "Audio cues",
                    subtitle = "Spoken lap splits, goal and finish",
                    checked = settings.audioCuesEnabled,
                    colors = switchColors
                ) { onUpdateSettings(settings.copy(audioCuesEnabled = it)) }
                SettingsToggleRow(
                    title = "Start countdown",
                    subtitle = "3-2-1-GO before every run",
                    checked = settings.countdownEnabled,
                    colors = switchColors
                ) { onUpdateSettings(settings.copy(countdownEnabled = it)) }
                SettingsToggleRow(
                    title = "Keep screen on",
                    subtitle = "Prevent display sleep while the app is open",
                    checked = settings.keepScreenOn,
                    colors = switchColors
                ) { onUpdateSettings(settings.copy(keepScreenOn = it)) }

                Spacer(modifier = Modifier.height(8.dp))
                Text("AUTO-LAP", style = MaterialTheme.typography.labelMedium, color = palette.muted)
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf<Pair<String, Double?>>(
                        "OFF" to null, "1 KM" to 1000.0, "2 KM" to 2000.0, "5 KM" to 5000.0
                    ).forEach { (label, meters) ->
                        SettingsPill(
                            text = label,
                            selected = settings.autoLapMeters == meters,
                            onClick = { onUpdateSettings(settings.copy(autoLapMeters = meters)) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text("DEFAULT GOAL", style = MaterialTheme.typography.labelMedium, color = palette.muted)
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SettingsPill(
                        text = "NONE",
                        selected = settings.goalType == GoalType.NONE,
                        onClick = { onUpdateSettings(settings.copy(goalType = GoalType.NONE)) }
                    )
                    SettingsPill(
                        text = "5 KM",
                        selected = settings.goalType == GoalType.DISTANCE && settings.goalDistanceKm == 5.0,
                        onClick = { onUpdateSettings(settings.copy(goalType = GoalType.DISTANCE, goalDistanceKm = 5.0)) }
                    )
                    SettingsPill(
                        text = "10 KM",
                        selected = settings.goalType == GoalType.DISTANCE && settings.goalDistanceKm == 10.0,
                        onClick = { onUpdateSettings(settings.copy(goalType = GoalType.DISTANCE, goalDistanceKm = 10.0)) }
                    )
                    SettingsPill(
                        text = "30 MIN",
                        selected = settings.goalType == GoalType.DURATION && settings.goalDurationMinutes == 30,
                        onClick = { onUpdateSettings(settings.copy(goalType = GoalType.DURATION, goalDurationMinutes = 30)) }
                    )
                    SettingsPill(
                        text = "60 MIN",
                        selected = settings.goalType == GoalType.DURATION && settings.goalDurationMinutes == 60,
                        onClick = { onUpdateSettings(settings.copy(goalType = GoalType.DURATION, goalDurationMinutes = 60)) }
                    )
                }
            }
        }

        // Athlete weight
        item {
            SectionCard(title = "ATHLETE", palette = palette) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Weight",
                            style = MaterialTheme.typography.bodyLarge,
                            color = palette.text,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Used for calorie estimates",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.muted
                        )
                    }
                    IconButton(
                        onClick = {
                            onUpdateSettings(settings.copy(weightKg = (settings.weightKg - 1).coerceAtLeast(40)))
                        }
                    ) {
                        Icon(Icons.Rounded.Remove, contentDescription = "Decrease weight", tint = palette.accent)
                    }
                    Text(
                        text = "${settings.weightKg} kg",
                        color = palette.text,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(
                        onClick = {
                            onUpdateSettings(settings.copy(weightKg = (settings.weightKg + 1).coerceAtMost(200)))
                        }
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Increase weight", tint = palette.accent)
                    }
                }
            }
        }

        // About
        item {
            SectionCard(title = "ABOUT", palette = palette) {
                Text(
                    text = "StravaAlternative ${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.text,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Inspired by Strava, Nike Run Club and Garmin. Map data © OpenStreetMap contributors, vector tiles by OpenFreeMap (OpenMapTiles).",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.muted
                )
            }
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    palette: WoodyEdition,
    content: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = palette.surface),
        border = BorderStroke(1.dp, palette.border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = palette.accent,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun SettingsPill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalWoodyEdition.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) palette.accent.copy(alpha = 0.16f) else palette.bg.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, if (selected) palette.accent else palette.border),
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = text,
            color = if (selected) palette.accent else palette.text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            maxLines = 1
        )
    }
}
