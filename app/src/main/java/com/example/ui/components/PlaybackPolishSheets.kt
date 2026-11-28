package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.audio.AudioOutputType
import com.example.audio.BuiltInPresetDef
import com.example.audio.DetectedAudioOutput
import com.example.audio.ReplayGainMode
import com.example.audio.formatGainDb
import com.example.data.EqPresetEntity
import com.example.data.PersistedAudioSettings
import com.example.ui.theme.DangerRose
import com.example.ui.theme.ElevatedGlassSurface
import com.example.ui.theme.LocalStudioLighting
import com.example.ui.theme.LuminousWhite
import com.example.ui.theme.MidnightSlate
import com.example.ui.theme.MutedInk
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.SecondaryInk
import com.example.ui.theme.StudioMonoReadoutStyle
import kotlin.math.roundToInt

fun audioOutputIcon(type: AudioOutputType): ImageVector = when (type) {
    AudioOutputType.SPEAKER -> Icons.Rounded.Speaker
    AudioOutputType.WIRED -> Icons.Rounded.Headphones
    AudioOutputType.BLUETOOTH -> Icons.Rounded.BluetoothAudio
    AudioOutputType.USB_DAC -> Icons.Rounded.Usb
}

fun formatCountdownMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hours > 0L) "%d:%02d:%02d".format(hours, mins, secs) else "%02d:%02d".format(mins, secs)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaybackOptionsBottomSheet(
    settings: PersistedAudioSettings,
    activeReplayGainDb: Float,
    onDismiss: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetPitch: (Float) -> Unit,
    onResetSpeedPitch: () -> Unit,
    onSetSkipSilence: (Boolean) -> Unit,
    onSetCrossfadeSec: (Int) -> Unit,
    onSetCrossfadeAutoOnly: (Boolean) -> Unit,
    onSetReplayGainMode: (ReplayGainMode) -> Unit
) {
    val lighting = LocalStudioLighting.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MidnightSlate,
        contentColor = LuminousWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp)
                .testTag("playback_options_sheet"),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Speed,
                        contentDescription = null,
                        tint = lighting.specularHighlight,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = "Playback Options",
                        style = MaterialTheme.typography.headlineSmall,
                        color = LuminousWhite
                    )
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(lighting.primaryGlow.copy(alpha = 0.20f))
                        .border(1.dp, lighting.specularHighlight.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .clickable(onClick = onResetSpeedPitch)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("playback_reset_speed_pitch"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = "Reset speed and pitch",
                        tint = lighting.specularHighlight,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Reset",
                        style = StudioMonoReadoutStyle,
                        color = LuminousWhite
                    )
                }
            }

            // Speed Slider (0.5x .. 2.0x)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Playback Speed", style = MaterialTheme.typography.titleSmall, color = LuminousWhite)
                    Text(
                        text = "%.2fx".format(settings.playbackSpeed),
                        style = StudioMonoReadoutStyle,
                        color = lighting.specularHighlight
                    )
                }
                Slider(
                    value = settings.playbackSpeed,
                    onValueChange = { raw ->
                        val snapped = (raw * 20f).roundToInt() / 20f
                        onSetSpeed(snapped.coerceIn(0.5f, 2.0f))
                    },
                    valueRange = 0.5f..2.0f,
                    colors = SliderDefaults.colors(
                        thumbColor = LuminousWhite,
                        activeTrackColor = lighting.specularHighlight,
                        inactiveTrackColor = Color(0x33FFFFFF)
                    ),
                    modifier = Modifier.testTag("playback_speed_slider")
                )
            }

            // Pitch Slider (0.5x .. 2.0x)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Pitch Shift", style = MaterialTheme.typography.titleSmall, color = LuminousWhite)
                    Text(
                        text = "%.2fx".format(settings.playbackPitch),
                        style = StudioMonoReadoutStyle,
                        color = lighting.specularHighlight
                    )
                }
                Slider(
                    value = settings.playbackPitch,
                    onValueChange = { raw ->
                        val snapped = (raw * 20f).roundToInt() / 20f
                        onSetPitch(snapped.coerceIn(0.5f, 2.0f))
                    },
                    valueRange = 0.5f..2.0f,
                    colors = SliderDefaults.colors(
                        thumbColor = LuminousWhite,
                        activeTrackColor = lighting.specularHighlight,
                        inactiveTrackColor = Color(0x33FFFFFF)
                    ),
                    modifier = Modifier.testTag("playback_pitch_slider")
                )
            }

            // Skip Silence Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Skip Silence", style = MaterialTheme.typography.titleSmall, color = LuminousWhite)
                    Text(
                        text = "Automatically bypass silent passages via ExoPlayer DSP chain.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SecondaryInk
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = settings.skipSilenceEnabled,
                    onCheckedChange = onSetSkipSilence,
                    modifier = Modifier.testTag("playback_skip_silence_toggle"),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = ObsidianCanvas,
                        checkedTrackColor = lighting.specularHighlight,
                        uncheckedThumbColor = SecondaryInk,
                        uncheckedTrackColor = ElevatedGlassSurface
                    )
                )
            }

            HorizontalDivider(color = Color(0x22FFFFFF))

            // Crossfade quick control
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Crossfade", style = MaterialTheme.typography.titleSmall, color = LuminousWhite)
                    Text(
                        text = if (settings.crossfadeDurationSec == 0) "OFF (GAPLESS)" else "${settings.crossfadeDurationSec}s",
                        style = StudioMonoReadoutStyle,
                        color = lighting.specularHighlight
                    )
                }
                Slider(
                    value = settings.crossfadeDurationSec.toFloat(),
                    onValueChange = { onSetCrossfadeSec(it.roundToInt().coerceIn(0, 12)) },
                    valueRange = 0f..12f,
                    steps = 11,
                    colors = SliderDefaults.colors(
                        thumbColor = LuminousWhite,
                        activeTrackColor = lighting.specularHighlight,
                        inactiveTrackColor = Color(0x33FFFFFF)
                    ),
                    modifier = Modifier.testTag("playback_crossfade_slider")
                )
                if (settings.crossfadeDurationSec > 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Fade only on auto-advance",
                            style = MaterialTheme.typography.bodySmall,
                            color = SecondaryInk
                        )
                        Switch(
                            checked = settings.crossfadeAutoAdvanceOnly,
                            onCheckedChange = onSetCrossfadeAutoOnly,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = ObsidianCanvas,
                                checkedTrackColor = lighting.specularHighlight,
                                uncheckedThumbColor = SecondaryInk,
                                uncheckedTrackColor = ElevatedGlassSurface
                            )
                        )
                    }
                }
            }

            HorizontalDivider(color = Color(0x22FFFFFF))

            // ReplayGain Mode
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("ReplayGain", style = MaterialTheme.typography.titleSmall, color = LuminousWhite)
                    Text(
                        text = if (settings.replayGainMode == ReplayGainMode.OFF) {
                            "BYPASSED"
                        } else {
                            "ACTIVE ${formatGainDb(activeReplayGainDb)} dB"
                        },
                        style = StudioMonoReadoutStyle,
                        color = lighting.specularHighlight
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReplayGainMode.entries.forEach { mode ->
                        CompactStudioPill(
                            text = mode.name.lowercase().replaceFirstChar { it.uppercase() },
                            active = settings.replayGainMode == mode,
                            onClick = { onSetReplayGainMode(mode) },
                            testTag = "playback_rg_${mode.name.lowercase()}"
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepTimerBottomSheet(
    remainingMs: Long?,
    endOfTrackActive: Boolean,
    onDismiss: () -> Unit,
    onStartMinutes: (Int) -> Unit,
    onStartEndOfTrack: () -> Unit,
    onExtendTenMin: () -> Unit,
    onCancel: () -> Unit
) {
    val lighting = LocalStudioLighting.current
    var customMinInput by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MidnightSlate,
        contentColor = LuminousWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp)
                .testTag("sleep_timer_sheet"),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Bedtime,
                    contentDescription = null,
                    tint = lighting.specularHighlight,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = "Sleep Timer",
                    style = MaterialTheme.typography.headlineSmall,
                    color = LuminousWhite
                )
            }

            if (remainingMs != null || endOfTrackActive) {
                GlassmorphicCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 18.dp,
                    bloomCorner = GlassBloomCorner.TOP_RIGHT,
                    bloomIntensity = 0.85f
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = if (endOfTrackActive) "END OF TRACK" else "PAUSING IN",
                                style = StudioMonoReadoutStyle,
                                color = SecondaryInk
                            )
                            Text(
                                text = if (endOfTrackActive) "After current track" else formatCountdownMs(remainingMs ?: 0L),
                                style = MaterialTheme.typography.headlineSmall,
                                color = lighting.specularHighlight
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CompactStudioPill(
                                text = "+10m",
                                active = true,
                                onClick = onExtendTenMin,
                                testTag = "sleep_timer_extend"
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(DangerRose.copy(alpha = 0.18f))
                                    .border(1.dp, DangerRose.copy(alpha = 0.50f), RoundedCornerShape(12.dp))
                                    .clickable {
                                        onCancel()
                                        onDismiss()
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                    .testTag("sleep_timer_cancel")
                            ) {
                                Text("Cancel", style = StudioMonoReadoutStyle, color = DangerRose)
                            }
                        }
                    }
                }
            }

            Text(
                text = "Fades volume out smoothly over the final 10 seconds, then pauses playback.",
                style = MaterialTheme.typography.bodySmall,
                color = SecondaryInk
            )

            // Quick duration pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(15, 30, 45, 60).forEach { mins ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(ElevatedGlassSurface.copy(alpha = 0.85f))
                            .border(1.dp, lighting.specularHighlight.copy(alpha = 0.30f), RoundedCornerShape(14.dp))
                            .clickable {
                                onStartMinutes(mins)
                                onDismiss()
                            }
                            .testTag("sleep_timer_${mins}m"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("${mins}m", style = MaterialTheme.typography.titleSmall, color = LuminousWhite)
                    }
                }
            }

            // End of current track option
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(lighting.primaryGlow.copy(alpha = 0.20f))
                    .border(1.dp, lighting.specularHighlight.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                    .clickable {
                        onStartEndOfTrack()
                        onDismiss()
                    }
                    .padding(horizontal = 16.dp)
                    .testTag("sleep_timer_end_of_track"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Timer,
                    contentDescription = null,
                    tint = lighting.specularHighlight,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "End of Current Track",
                    style = MaterialTheme.typography.titleSmall,
                    color = LuminousWhite
                )
            }

            // Custom minutes row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = customMinInput,
                    onValueChange = { txt -> customMinInput = txt.filter { it.isDigit() }.take(3) },
                    singleLine = true,
                    label = { Text("Custom minutes (1–180)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("sleep_timer_custom_input")
                )
                val parsedCustom = customMinInput.toIntOrNull()?.takeIf { it in 1..180 }
                Box(
                    modifier = Modifier
                        .height(52.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (parsedCustom != null) lighting.primaryGlow.copy(alpha = 0.28f)
                            else Color(0x18FFFFFF)
                        )
                        .border(
                            1.dp,
                            if (parsedCustom != null) lighting.specularHighlight.copy(alpha = 0.55f)
                            else Color(0x22FFFFFF),
                            RoundedCornerShape(14.dp)
                        )
                        .clickable(enabled = parsedCustom != null) {
                            parsedCustom?.let {
                                onStartMinutes(it)
                                onDismiss()
                            }
                        }
                        .padding(horizontal = 18.dp)
                        .testTag("sleep_timer_custom_start"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Start",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (parsedCustom != null) LuminousWhite else MutedInk
                    )
                }
            }
        }
    }
}

@Composable
fun LinkOutputPresetDialog(
    output: DetectedAudioOutput,
    linkedPresetId: String?,
    builtInPresets: List<BuiltInPresetDef>,
    customPresets: List<EqPresetEntity>,
    onDismiss: () -> Unit,
    onSelectPreset: (presetId: String, presetName: String) -> Unit,
    onUnlink: () -> Unit
) {
    val lighting = LocalStudioLighting.current

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MidnightSlate,
        titleContentColor = LuminousWhite,
        textContentColor = SecondaryInk,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = audioOutputIcon(output.type),
                    contentDescription = null,
                    tint = lighting.specularHighlight,
                    modifier = Modifier.size(22.dp)
                )
                Column {
                    Text(output.displayName, style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "AUTO-APPLY EQ PRESET ON CONNECT",
                        style = StudioMonoReadoutStyle,
                        color = SecondaryInk
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (customPresets.isNotEmpty()) {
                    Text(
                        text = "CUSTOM & AUTOEQ PROFILES",
                        style = StudioMonoReadoutStyle,
                        color = lighting.specularHighlight
                    )
                    customPresets.forEach { preset ->
                        val pid = "custom_${preset.id}"
                        PresetChoiceRow(
                            name = preset.name,
                            selected = linkedPresetId == pid,
                            onClick = {
                                onSelectPreset(pid, preset.name)
                                onDismiss()
                            }
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }
                Text(
                    text = "BUILT-IN PROFILES",
                    style = StudioMonoReadoutStyle,
                    color = SecondaryInk
                )
                builtInPresets.forEach { preset ->
                    PresetChoiceRow(
                        name = preset.name,
                        selected = linkedPresetId == preset.id,
                        onClick = {
                            onSelectPreset(preset.id, preset.name)
                            onDismiss()
                        }
                    )
                }
            }
        },
        confirmButton = {
            if (linkedPresetId != null) {
                TextButton(
                    onClick = {
                        onUnlink()
                        onDismiss()
                    }
                ) {
                    Text("Unlink", color = DangerRose)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = SecondaryInk)
            }
        }
    )
}

@Composable
private fun PresetChoiceRow(
    name: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val lighting = LocalStudioLighting.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) lighting.primaryGlow.copy(alpha = 0.24f) else Color(0x14FFFFFF))
            .border(
                1.dp,
                if (selected) lighting.specularHighlight.copy(alpha = 0.55f) else Color.Transparent,
                RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Tune,
            contentDescription = null,
            tint = if (selected) lighting.specularHighlight else SecondaryInk,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = name,
            style = MaterialTheme.typography.titleSmall,
            color = if (selected) LuminousWhite else SecondaryInk
        )
    }
}
