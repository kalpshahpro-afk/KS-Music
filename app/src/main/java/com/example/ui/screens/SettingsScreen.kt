package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.audio.AudioOutputType
import com.example.audio.BuiltInPresetDef
import com.example.audio.DetectedAudioOutput
import com.example.audio.ReplayGainMode
import com.example.audio.StudioDspBridge
import com.example.audio.formatGainDb
import com.example.backup.RestoreMode
import com.example.data.DEFAULT_ARTIST_SEPARATORS
import com.example.data.EqPresetEntity
import com.example.data.OutputProfileEntity
import com.example.data.PersistedAudioSettings
import com.example.ui.components.CompactStudioPill
import com.example.ui.components.GlassBloomCorner
import com.example.ui.components.GlassmorphicCard
import com.example.ui.components.LinkOutputPresetDialog
import com.example.ui.components.OpenSourceLicensesDialog
import com.example.ui.components.audioOutputIcon
import com.example.update.AppUpdateConfig
import com.example.viewmodel.AppUpdateUiState
import com.example.viewmodel.BackupUiState
import com.example.ui.theme.DangerRose
import com.example.ui.theme.ElevatedGlassSurface
import com.example.ui.theme.LocalStudioLighting
import com.example.ui.theme.LuminousWhite
import com.example.ui.theme.MutedInk
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.SecondaryInk
import com.example.ui.theme.StudioMonoReadoutStyle
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    settings: PersistedAudioSettings,
    activeReplayGainDb: Float,
    activeOutput: DetectedAudioOutput,
    outputProfiles: List<OutputProfileEntity>,
    builtInPresets: List<BuiltInPresetDef>,
    customPresets: List<EqPresetEntity>,
    onBack: () -> Unit,
    onSetCrossfadeDurationSec: (Int) -> Unit,
    onSetCrossfadeAutoAdvanceOnly: (Boolean) -> Unit,
    onSetReplayGainMode: (ReplayGainMode) -> Unit,
    onLinkOutputPreset: (DetectedAudioOutput, String, String) -> Unit,
    onUnlinkOutputProfile: (String, String) -> Unit,
    onSetOnlineLyricsEnabled: (Boolean) -> Unit,
    onSetLyricsOverlayEnabled: (Boolean) -> Unit,
    onSetMinTrackDurationSec: (Int) -> Unit,
    onSetArtistSeparators: (String) -> Unit,
    onSetYoutubeMusicEnabled: (Boolean) -> Unit = {},
    onAcceptYoutubeMusicDisclaimerAndEnable: () -> Unit = {},
    onSetReduceEffects: (Boolean) -> Unit = {},
    backupUiState: BackupUiState = BackupUiState(),
    onExportBackupClick: () -> Unit = {},
    onImportBackupClick: () -> Unit = {},
    onConfirmRestoreBackup: (RestoreMode) -> Unit = {},
    onDismissPendingBackupImport: () -> Unit = {},
    onDismissBackupSummary: () -> Unit = {},
    appUpdateUiState: AppUpdateUiState = AppUpdateUiState(),
    onSetAutoCheckUpdates: (Boolean) -> Unit = {},
    onCheckForUpdatesClick: () -> Unit = {},
    onOpenUrlInBrowser: (String) -> Unit = {},
    bottomContentPadding: Dp,
    modifier: Modifier = Modifier
) {
    val lighting = LocalStudioLighting.current
    var separatorsInput by remember(settings.artistSeparatorsRaw) {
        mutableStateOf(settings.artistSeparatorsRaw)
    }
    var showLinkDialog by remember { mutableStateOf(false) }
    var showYtDisclaimerDialog by remember { mutableStateOf(false) }
    var showLicensesDialog by remember { mutableStateOf(false) }
    val activeLinkedProfile = remember(activeOutput, outputProfiles) {
        outputProfiles.find { it.outputKey == activeOutput.outputKey }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(top = 10.dp, bottom = bottomContentPadding)
            .testTag("settings_screen")
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("settings_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = LuminousWhite
                )
            }
            Column {
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.headlineSmall,
                    color = LuminousWhite
                )
                Text(
                    text = "PLAYBACK · OUTPUT PROFILES · LYRICS · ENGINE",
                    style = StudioMonoReadoutStyle,
                    color = SecondaryInk
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // PLAYBACK POLISH SECTION (Crossfade + ReplayGain)
        SettingsSectionLabel(text = "PLAYBACK POLISH")
        GlassmorphicCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            cornerRadius = 20.dp,
            bloomCorner = GlassBloomCorner.TOP_LEFT,
            bloomIntensity = 0.65f
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Crossfade Slider (Off / 1-12s)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Waves,
                                contentDescription = null,
                                tint = lighting.specularHighlight,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Gapless & Crossfade",
                                style = MaterialTheme.typography.titleSmall,
                                color = LuminousWhite
                            )
                        }
                        Text(
                            text = if (settings.crossfadeDurationSec == 0) {
                                "GAPLESS (OFF)"
                            } else {
                                "${settings.crossfadeDurationSec}s FADE"
                            },
                            style = StudioMonoReadoutStyle,
                            color = lighting.specularHighlight
                        )
                    }
                    Text(
                        text = "Native ExoPlayer gapless transitions when Off, or smooth 1–12s volume fade between tracks. Pause/resume always fades over 150ms.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SecondaryInk
                    )
                    Slider(
                        value = settings.crossfadeDurationSec.toFloat(),
                        onValueChange = { onSetCrossfadeDurationSec(it.roundToInt().coerceIn(0, 12)) },
                        valueRange = 0f..12f,
                        steps = 11,
                        colors = SliderDefaults.colors(
                            thumbColor = LuminousWhite,
                            activeTrackColor = lighting.specularHighlight,
                            inactiveTrackColor = Color(0x33FFFFFF)
                        ),
                        modifier = Modifier.testTag("settings_crossfade_slider")
                    )

                    if (settings.crossfadeDurationSec > 0) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Fade only on auto-advance",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = LuminousWhite
                                )
                                Text(
                                    text = "Skip crossfade when pressing Next/Previous manually.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SecondaryInk
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Switch(
                                checked = settings.crossfadeAutoAdvanceOnly,
                                onCheckedChange = onSetCrossfadeAutoAdvanceOnly,
                                modifier = Modifier.testTag("settings_crossfade_auto_only_toggle"),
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

                HorizontalDivider(color = Color(0x20FFFFFF))

                // ReplayGain Mode
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Equalizer,
                                contentDescription = null,
                                tint = lighting.specularHighlight,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "ReplayGain Normalization",
                                style = MaterialTheme.typography.titleSmall,
                                color = LuminousWhite
                            )
                        }
                        Text(
                            text = if (settings.replayGainMode == ReplayGainMode.OFF) {
                                "OFF"
                            } else {
                                "${formatGainDb(activeReplayGainDb)} dB"
                            },
                            style = StudioMonoReadoutStyle,
                            color = lighting.specularHighlight
                        )
                    }
                    Text(
                        text = "Reads ID3 TXXX, Vorbis, and MP4 ReplayGain tags. Applied inside the DSP pre-amp stage before the soft-clip limiter.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SecondaryInk
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ReplayGainMode.entries.forEach { mode ->
                            CompactStudioPill(
                                text = mode.name.lowercase().replaceFirstChar { it.uppercase() },
                                active = settings.replayGainMode == mode,
                                onClick = { onSetReplayGainMode(mode) },
                                testTag = "settings_replaygain_${mode.name.lowercase()}"
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // OUTPUT PROFILES SECTION (Per-Output Auto-Switch EQ)
        SettingsSectionLabel(text = "OUTPUT PROFILES")
        GlassmorphicCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            cornerRadius = 20.dp,
            bloomCorner = GlassBloomCorner.TOP_RIGHT,
            bloomIntensity = 0.6f
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Automatically apply a linked EQ preset whenever a specific audio output connects (speaker, wired, Bluetooth, or USB DAC), and revert on disconnect.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondaryInk
                )

                // Active Detected Output Card
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(lighting.primaryGlow.copy(alpha = 0.16f))
                        .border(1.dp, lighting.specularHighlight.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = audioOutputIcon(activeOutput.type),
                        contentDescription = activeOutput.displayName,
                        tint = lighting.specularHighlight,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "ACTIVE OUTPUT",
                            style = StudioMonoReadoutStyle,
                            color = SecondaryInk
                        )
                        Text(
                            text = activeOutput.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            color = LuminousWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = activeLinkedProfile?.let { "Linked → ${it.presetName}" } ?: "No preset linked",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (activeLinkedProfile != null) lighting.specularHighlight else MutedInk
                        )
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(ElevatedGlassSurface.copy(alpha = 0.9f))
                            .border(1.dp, lighting.specularHighlight.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                            .clickable { showLinkDialog = true }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                            .testTag("settings_link_active_output_btn"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Link,
                            contentDescription = "Link preset to active output",
                            tint = lighting.specularHighlight,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = if (activeLinkedProfile != null) "Change" else "Link",
                            style = StudioMonoReadoutStyle,
                            color = LuminousWhite
                        )
                    }
                }

                // Saved Output Profiles list
                if (outputProfiles.isNotEmpty()) {
                    HorizontalDivider(color = Color(0x20FFFFFF))
                    Text(
                        text = "SAVED OUTPUT LINKS (${outputProfiles.size})",
                        style = StudioMonoReadoutStyle,
                        color = SecondaryInk
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        outputProfiles.forEach { profile ->
                            val parsedType = runCatching { AudioOutputType.valueOf(profile.outputType) }
                                .getOrDefault(AudioOutputType.SPEAKER)
                            val isActive = profile.outputKey == activeOutput.outputKey
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(ElevatedGlassSurface.copy(alpha = 0.72f))
                                    .border(
                                        1.dp,
                                        if (isActive) lighting.specularHighlight.copy(alpha = 0.45f)
                                        else Color(0x1EFFFFFF),
                                        RoundedCornerShape(12.dp)
                                    )
                                    .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
                                    .testTag("settings_output_profile_${profile.outputKey}"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = audioOutputIcon(parsedType),
                                    contentDescription = null,
                                    tint = if (isActive) lighting.specularHighlight else SecondaryInk,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = profile.displayName,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = LuminousWhite,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Preset: ${profile.presetName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = lighting.specularHighlight,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { onUnlinkOutputProfile(profile.outputKey, profile.displayName) },
                                    modifier = Modifier
                                        .size(40.dp)
                                        .testTag("settings_unlink_${profile.outputKey}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Remove output profile",
                                        tint = DangerRose,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // LYRICS SECTION
        SettingsSectionLabel(text = "LYRICS")
        GlassmorphicCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            cornerRadius = 20.dp,
            bloomCorner = GlassBloomCorner.TOP_RIGHT,
            bloomIntensity = 0.55f
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                SettingsToggleRow(
                    icon = Icons.Rounded.Language,
                    title = "Online Lyrics Lookup (LRCLIB)",
                    subtitle = "Opt-in only (off by default). Queries lrclib.net when no embedded tag or local .lrc sidecar exists.",
                    checked = settings.onlineLyricsEnabled,
                    onCheckedChange = onSetOnlineLyricsEnabled,
                    testTag = "settings_online_lyrics_toggle"
                )
                SettingsToggleRow(
                    icon = Icons.Rounded.Subtitles,
                    title = "Now Playing Lyrics Overlay",
                    subtitle = "Display the active synced lyric line over the album artwork in Now Playing.",
                    checked = settings.lyricsOverlayEnabled,
                    onCheckedChange = onSetLyricsOverlayEnabled,
                    testTag = "settings_lyrics_overlay_toggle"
                )
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // LIBRARY SECTION
        SettingsSectionLabel(text = "LIBRARY")
        GlassmorphicCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            cornerRadius = 20.dp,
            bloomCorner = GlassBloomCorner.TOP_LEFT,
            bloomIntensity = 0.55f
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Minimum Track Duration Filter
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Timer,
                            contentDescription = null,
                            tint = lighting.specularHighlight,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Minimum Track Duration",
                            style = MaterialTheme.typography.titleSmall,
                            color = LuminousWhite
                        )
                    }
                    Text(
                        text = "Hide short imported clips (e.g. voice notes or SFX) below this duration.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SecondaryInk
                    )
                    val durationOptions = listOf(0 to "Off", 15 to "15s", 30 to "30s", 60 to "60s", 120 to "2m")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        durationOptions.forEach { (sec, label) ->
                            CompactStudioPill(
                                text = label,
                                active = settings.minTrackDurationSec == sec,
                                onClick = { onSetMinTrackDurationSec(sec) },
                                testTag = "settings_min_dur_$sec"
                            )
                        }
                    }
                }

                // Artist Separator Parsing
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.People,
                                contentDescription = null,
                                tint = lighting.specularHighlight,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Artist Separators",
                                style = MaterialTheme.typography.titleSmall,
                                color = LuminousWhite
                            )
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    separatorsInput = DEFAULT_ARTIST_SEPARATORS
                                    onSetArtistSeparators(DEFAULT_ARTIST_SEPARATORS)
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("settings_reset_separators"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RestartAlt,
                                contentDescription = "Reset separators",
                                tint = lighting.specularHighlight,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "Reset",
                                style = StudioMonoReadoutStyle,
                                color = lighting.specularHighlight
                            )
                        }
                    }
                    Text(
                        text = "Comma-separated delimiters used to split multi-artist tracks in the Artists tab.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SecondaryInk
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(ElevatedGlassSurface.copy(alpha = 0.85f))
                            .border(1.dp, lighting.specularHighlight.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        BasicTextField(
                            value = separatorsInput,
                            onValueChange = { updated ->
                                separatorsInput = updated
                                onSetArtistSeparators(updated)
                            },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = LuminousWhite),
                            cursorBrush = SolidColor(lighting.specularHighlight),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_artist_separators_input")
                        )
                    }

                    // Active delimiter pills preview
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        settings.parsedArtistSeparators.forEach { token ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(lighting.primaryGlow.copy(alpha = 0.16f))
                                    .border(1.dp, lighting.specularHighlight.copy(alpha = 0.30f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = token,
                                    style = StudioMonoReadoutStyle,
                                    color = lighting.specularHighlight
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // EXPERIMENTAL STREAMING SECTION (YouTube Music Opt-In)
        SettingsSectionLabel(text = "EXPERIMENTAL")
        GlassmorphicCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            cornerRadius = 20.dp,
            bloomCorner = GlassBloomCorner.TOP_RIGHT,
            bloomIntensity = 0.55f
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SettingsToggleRow(
                    icon = Icons.Rounded.CloudQueue,
                    title = "Enable YouTube Music (experimental)",
                    subtitle = "Opt-in only (off by default). Adds a YT Music tab in Library using NewPipeExtractor (GPLv3) for personal sideloaded use.",
                    checked = settings.youtubeMusicEnabled,
                    onCheckedChange = { enable ->
                        if (enable && !settings.youtubeMusicDisclaimerAccepted) {
                            showYtDisclaimerDialog = true
                        } else {
                            onSetYoutubeMusicEnabled(enable)
                        }
                    },
                    testTag = "settings_youtube_music_toggle"
                )
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // PERFORMANCE & VISUALS SECTION
        SettingsSectionLabel(text = "PERFORMANCE")
        GlassmorphicCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            cornerRadius = 20.dp,
            bloomCorner = GlassBloomCorner.TOP_LEFT,
            bloomIntensity = 0.50f,
            lightweight = true
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SettingsToggleRow(
                    icon = Icons.Rounded.Speed,
                    title = "Reduce effects",
                    subtitle = "Uses flat glass surfaces, disables radial blooms, and turns off live waveform animation for smoother performance on lower-RAM devices.",
                    checked = settings.reduceEffects,
                    onCheckedChange = onSetReduceEffects,
                    testTag = "settings_reduce_effects_toggle"
                )
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // BACKUP & RESTORE SECTION
        SettingsSectionLabel(text = "BACKUP & RESTORE")
        GlassmorphicCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            cornerRadius = 20.dp,
            bloomCorner = GlassBloomCorner.TOP_RIGHT,
            bloomIntensity = 0.55f,
            lightweight = true
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Backup,
                        contentDescription = null,
                        tint = lighting.specularHighlight,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Backup & restore",
                            style = MaterialTheme.typography.titleSmall,
                            color = LuminousWhite
                        )
                        Text(
                            text = "Export or restore playlists, favorites, custom EQ presets, output profiles, lyrics offsets, play stats, and app settings to one JSON file. Audio, album art, lyrics cache, and queue are excluded.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SecondaryInk
                        )
                    }
                    if (backupUiState.isBusy) {
                        Spacer(modifier = Modifier.width(8.dp))
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = lighting.specularHighlight
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(lighting.primaryGlow.copy(alpha = 0.22f))
                            .border(1.dp, lighting.specularHighlight.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                            .clickable(enabled = !backupUiState.isBusy, onClick = onExportBackupClick)
                            .padding(horizontal = 12.dp, vertical = 12.dp)
                            .testTag("settings_export_backup_btn"),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Upload,
                            contentDescription = "Export backup",
                            tint = lighting.specularHighlight,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Export JSON",
                            style = MaterialTheme.typography.labelLarge,
                            color = LuminousWhite
                        )
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(ElevatedGlassSurface.copy(alpha = 0.85f))
                            .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(14.dp))
                            .clickable(enabled = !backupUiState.isBusy, onClick = onImportBackupClick)
                            .padding(horizontal = 12.dp, vertical = 12.dp)
                            .testTag("settings_import_backup_btn"),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = "Import backup",
                            tint = lighting.specularHighlight,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Import JSON",
                            style = MaterialTheme.typography.labelLarge,
                            color = LuminousWhite
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // ENGINE STATUS SECTION
        SettingsSectionLabel(text = "STUDIO DSP ENGINE")
        GlassmorphicCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            cornerRadius = 20.dp,
            bloomCorner = GlassBloomCorner.BOTTOM_RIGHT,
            bloomIntensity = 0.45f,
            lightweight = true
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = lighting.specularHighlight,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "12-Band TDF-II Real-Time Processor",
                        style = MaterialTheme.typography.titleSmall,
                        color = LuminousWhite
                    )
                    Text(
                        text = "Sample Rate: ${StudioDspBridge.currentSampleRateHz() / 1000f} kHz · Offline Room v6 · Zero-Permission SAF",
                        style = MaterialTheme.typography.bodySmall,
                        color = MutedInk
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // ABOUT & UPDATES SECTION
        SettingsSectionLabel(text = "ABOUT")
        GlassmorphicCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            cornerRadius = 20.dp,
            bloomCorner = GlassBloomCorner.TOP_RIGHT,
            bloomIntensity = 0.50f,
            lightweight = true
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = lighting.specularHighlight,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "KS Music v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.titleSmall,
                            color = LuminousWhite
                        )
                        Text(
                            text = appUpdateUiState.statusMessage
                                ?: if (AppUpdateConfig.IN_APP_UPDATES_ENABLED) {
                                    "Self-hosted GitHub Releases updates"
                                } else {
                                    "Updates are delivered through Google Play"
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (appUpdateUiState.hasAvailableUpdate) {
                                lighting.specularHighlight
                            } else {
                                SecondaryInk
                            }
                        )
                    }
                    if (appUpdateUiState.isChecking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = lighting.specularHighlight
                        )
                    }
                }

                // Hidden in the Google Play build: Play delivers updates, the app must not update itself.
                if (AppUpdateConfig.IN_APP_UPDATES_ENABLED) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(lighting.primaryGlow.copy(alpha = 0.22f))
                                .border(1.dp, lighting.specularHighlight.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                                .clickable(
                                    enabled = !appUpdateUiState.isChecking,
                                    onClick = onCheckForUpdatesClick
                                )
                                .padding(horizontal = 12.dp, vertical = 12.dp)
                                .testTag("settings_check_updates_btn"),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SystemUpdate,
                                contentDescription = "Check for updates",
                                tint = lighting.specularHighlight,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (appUpdateUiState.hasAvailableUpdate) "Update Ready" else "Check for updates",
                                style = MaterialTheme.typography.labelLarge,
                                color = LuminousWhite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(ElevatedGlassSurface.copy(alpha = 0.85f))
                                .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(14.dp))
                                .clickable {
                                    onOpenUrlInBrowser(AppUpdateConfig.DIRECT_DOWNLOAD_URL)
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp)
                                .testTag("settings_download_latest_btn"),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.OpenInBrowser,
                                contentDescription = "Download latest APK in browser",
                                tint = lighting.specularHighlight,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Download latest",
                                style = MaterialTheme.typography.labelLarge,
                                color = LuminousWhite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    HorizontalDivider(color = Color(0x20FFFFFF))

                    SettingsToggleRow(
                        icon = Icons.Rounded.SystemUpdate,
                        title = "Auto-check on launch",
                        subtitle = "Checks GitHub at most once every 12 hours while the app is open. Never runs in the background.",
                        checked = settings.autoCheckUpdates,
                        onCheckedChange = onSetAutoCheckUpdates,
                        testTag = "settings_auto_check_updates_toggle"
                    )
                }

                HorizontalDivider(color = Color(0x20FFFFFF))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { showLicensesDialog = true }
                        .padding(vertical = 8.dp, horizontal = 4.dp)
                        .testTag("settings_open_source_licenses_btn"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Description,
                        contentDescription = null,
                        tint = lighting.specularHighlight,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Open-source licenses",
                            style = MaterialTheme.typography.titleSmall,
                            color = LuminousWhite
                        )
                        Text(
                            text = "Includes NewPipeExtractor v0.27.1 (GPLv3), Media3, Jetpack, OkHttp, and Coil",
                            style = MaterialTheme.typography.bodySmall,
                            color = SecondaryInk
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onOpenUrlInBrowser(AppUpdateConfig.REPO_URL) }
                        .padding(vertical = 8.dp, horizontal = 4.dp)
                        .testTag("settings_github_repo_btn"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Code,
                        contentDescription = null,
                        tint = lighting.specularHighlight,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "GitHub repository",
                            style = MaterialTheme.typography.titleSmall,
                            color = LuminousWhite
                        )
                        Text(
                            text = AppUpdateConfig.REPO_URL,
                            style = MaterialTheme.typography.bodySmall,
                            color = lighting.specularHighlight,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    if (showLinkDialog) {
        LinkOutputPresetDialog(
            output = activeOutput,
            linkedPresetId = activeLinkedProfile?.presetId,
            builtInPresets = builtInPresets,
            customPresets = customPresets,
            onDismiss = { showLinkDialog = false },
            onSelectPreset = { presetId, presetName ->
                onLinkOutputPreset(activeOutput, presetId, presetName)
            },
            onUnlink = {
                onUnlinkOutputProfile(activeOutput.outputKey, activeOutput.displayName)
            }
        )
    }

    if (showYtDisclaimerDialog) {
        AlertDialog(
            onDismissRequest = { showYtDisclaimerDialog = false },
            containerColor = com.example.ui.theme.MidnightSlate,
            titleContentColor = LuminousWhite,
            textContentColor = SecondaryInk,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = lighting.specularHighlight,
                    modifier = Modifier.size(28.dp)
                )
            },
            title = {
                Text(
                    text = "Experimental YouTube Music",
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Text(
                    text = "This is an unofficial, experimental integration powered by NewPipeExtractor (GPLv3). " +
                        "It is intended strictly for personal sideloaded use and may stop working whenever YouTube changes its APIs. " +
                        "When disabled, KS Music stays completely offline.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SecondaryInk
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showYtDisclaimerDialog = false
                        onAcceptYoutubeMusicDisclaimerAndEnable()
                    },
                    modifier = Modifier.testTag("yt_disclaimer_accept")
                ) {
                    Text("I Understand, Enable", color = lighting.specularHighlight)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showYtDisclaimerDialog = false },
                    modifier = Modifier.testTag("yt_disclaimer_cancel")
                ) {
                    Text("Cancel", color = SecondaryInk)
                }
            }
        )
    }

    backupUiState.pendingPayload?.let { payload ->
        AlertDialog(
            onDismissRequest = onDismissPendingBackupImport,
            containerColor = com.example.ui.theme.MidnightSlate,
            titleContentColor = LuminousWhite,
            textContentColor = SecondaryInk,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Restore,
                    contentDescription = null,
                    tint = lighting.specularHighlight,
                    modifier = Modifier.size(28.dp)
                )
            },
            title = {
                Text(
                    text = "Restore Backup?",
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Backup v${payload.schemaVersion} (KS Music ${payload.appVersion}): " +
                            "${payload.playlists.size} playlists, ${payload.favorites.size} favorites, " +
                            "${payload.customEqPresets.size} custom EQ presets, ${payload.outputProfiles.size} output profiles.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = LuminousWhite
                    )
                    Text(
                        text = "Merge keeps your existing playlists, presets, and stats while adding backup data. Replace clears existing playlists, presets, favorites, and play stats before restoring. Unmatched tracks stay queued to auto-resolve when imported later.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SecondaryInk
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = { onConfirmRestoreBackup(RestoreMode.REPLACE) },
                        modifier = Modifier.testTag("backup_restore_replace_btn")
                    ) {
                        Text("Replace", color = DangerRose)
                    }
                    TextButton(
                        onClick = { onConfirmRestoreBackup(RestoreMode.MERGE) },
                        modifier = Modifier.testTag("backup_restore_merge_btn")
                    ) {
                        Text("Merge", color = lighting.specularHighlight)
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onDismissPendingBackupImport,
                    modifier = Modifier.testTag("backup_restore_cancel_btn")
                ) {
                    Text("Cancel", color = SecondaryInk)
                }
            }
        )
    }

    backupUiState.lastSummary?.let { summary ->
        AlertDialog(
            onDismissRequest = onDismissBackupSummary,
            containerColor = com.example.ui.theme.MidnightSlate,
            titleContentColor = LuminousWhite,
            textContentColor = SecondaryInk,
            title = {
                Text(
                    text = "Restore Complete",
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = summary.formatSummaryMessage(),
                        style = MaterialTheme.typography.titleSmall,
                        color = lighting.specularHighlight
                    )
                    if (summary.tracksUnmatched > 0) {
                        Text(
                            text = "Unmatched entries were saved and will resolve automatically when those tracks are imported later.",
                            style = MaterialTheme.typography.bodySmall,
                            color = SecondaryInk
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = onDismissBackupSummary,
                    modifier = Modifier.testTag("backup_summary_ok_btn")
                ) {
                    Text("Done", color = lighting.specularHighlight)
                }
            }
        )
    }

    if (showLicensesDialog) {
        OpenSourceLicensesDialog(onDismiss = { showLicensesDialog = false })
    }
}

@Composable
private fun SettingsSectionLabel(text: String) {
    Text(
        text = text,
        style = StudioMonoReadoutStyle,
        color = SecondaryInk,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp)
    )
}

@Composable
private fun SettingsToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    val lighting = LocalStudioLighting.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = lighting.specularHighlight,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = LuminousWhite
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = SecondaryInk
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
            colors = SwitchDefaults.colors(
                checkedThumbColor = ObsidianCanvas,
                checkedTrackColor = lighting.specularHighlight,
                uncheckedThumbColor = SecondaryInk,
                uncheckedTrackColor = ElevatedGlassSurface
            )
        )
    }
}
