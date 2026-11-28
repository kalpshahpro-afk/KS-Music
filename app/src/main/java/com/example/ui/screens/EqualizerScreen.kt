package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.audio.BuiltInPresetDef
import com.example.audio.DetectedAudioOutput
import com.example.audio.EqMode
import com.example.audio.PREAMP_MAX_DB
import com.example.audio.PREAMP_MIN_DB
import com.example.audio.StudioDspBridge
import com.example.audio.formatGainDb
import com.example.data.EqPresetEntity
import com.example.data.OutputProfileEntity
import com.example.ui.components.GlassBloomCorner
import com.example.ui.components.GlassmorphicCard
import com.example.ui.components.GraphicEqualizerCard
import com.example.ui.components.LinkOutputPresetDialog
import com.example.ui.components.ParametricEqualizerCard
import com.example.ui.components.StudioRotaryKnob
import com.example.ui.components.audioOutputIcon
import com.example.ui.theme.DangerRose
import com.example.ui.theme.ElevatedGlassSurface
import com.example.ui.theme.LocalStudioLighting
import com.example.ui.theme.LuminousWhite
import com.example.ui.theme.MidnightSlate
import com.example.ui.theme.MutedInk
import com.example.ui.theme.SecondaryInk
import com.example.ui.theme.StudioMonoReadoutStyle
import com.example.viewmodel.EqualizerUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerScreen(
    uiState: EqualizerUiState,
    builtInPresets: List<BuiltInPresetDef>,
    customPresets: List<EqPresetEntity>,
    activeOutput: DetectedAudioOutput,
    outputProfiles: List<OutputProfileEntity>,
    onToggleEqEnabled: (Boolean) -> Unit,
    onModeChange: (EqMode) -> Unit,
    onToggleDrawCurveMode: (Boolean) -> Unit,
    onSelectBand: (Int) -> Unit,
    onBandGainChange: (Int, Float) -> Unit,
    onBandResetGain: (Int) -> Unit,
    onUpdateBandParametric: (Int, Float?, Float?, Float?) -> Unit,
    onResetCenters: () -> Unit,
    onFlatten: () -> Unit,
    onBassBoostChange: (Float) -> Unit,
    onTrebleChange: (Float) -> Unit,
    onPreAmpDbChange: (Float) -> Unit,
    onStereoWidthChange: (Float) -> Unit,
    onApplyBuiltInPreset: (BuiltInPresetDef) -> Unit,
    onApplyCustomPreset: (EqPresetEntity) -> Unit,
    onSaveCustomPreset: (String) -> Unit,
    onRenameCustomPreset: (EqPresetEntity, String) -> Unit,
    onDeleteCustomPreset: (EqPresetEntity) -> Unit,
    onImportAutoEqClick: () -> Unit,
    onLinkOutputPreset: (DetectedAudioOutput, String, String) -> Unit,
    onUnlinkOutputProfile: (String, String) -> Unit,
    bottomContentPadding: Dp,
    modifier: Modifier = Modifier
) {
    val lighting = LocalStudioLighting.current
    val snapshot = uiState.snapshot
    val sampleRateKhz = remember { StudioDspBridge.currentSampleRateHz() / 1000f }
    val linkedProfile = remember(activeOutput, outputProfiles) {
        outputProfiles.find { it.outputKey == activeOutput.outputKey }
    }

    var showPresetsSheet by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var showLinkOutputDialog by remember { mutableStateOf(false) }
    var presetToRename by remember { mutableStateOf<EqPresetEntity?>(null) }
    var presetToDelete by remember { mutableStateOf<EqPresetEntity?>(null) }

    val openPresets = remember { { showPresetsSheet = true } }
    val openLinkOutput = remember { { showLinkOutputDialog = true } }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(top = 14.dp, bottom = bottomContentPadding)
            .testTag("equalizer_screen"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        EqualizerHeaderSection(
            eqEnabled = snapshot.eqEnabled,
            sampleRateKhz = sampleRateKhz,
            onToggleEqEnabled = onToggleEqEnabled
        )

        ActiveOutputProfileChip(
            activeOutput = activeOutput,
            linkedPresetName = linkedProfile?.presetName,
            onClick = openLinkOutput
        )

        PresetAndModeRow(
            activePresetName = uiState.activePresetName,
            mode = uiState.mode,
            onOpenPresets = openPresets,
            onModeChange = onModeChange
        )

        // Graphic <-> Parametric Main Equalizer Deck
        AnimatedContent(
            targetState = uiState.mode,
            transitionSpec = {
                fadeIn(animationSpec = spring(stiffness = 380f)) togetherWith
                    fadeOut(animationSpec = spring(stiffness = 380f))
            },
            label = "eqModeTransition"
        ) { mode ->
            when (mode) {
                EqMode.GRAPHIC -> {
                    GraphicEqualizerCard(
                        bands = snapshot.bands,
                        eqEnabled = snapshot.eqEnabled,
                        drawCurveMode = uiState.drawCurveMode,
                        hasShiftedCenters = uiState.hasShiftedCenters,
                        onBandGainChange = onBandGainChange,
                        onBandResetGain = onBandResetGain,
                        onToggleDrawCurveMode = onToggleDrawCurveMode,
                        onResetCenters = onResetCenters,
                        onFlatten = onFlatten
                    )
                }
                EqMode.PARAMETRIC -> {
                    ParametricEqualizerCard(
                        bands = snapshot.bands,
                        selectedBandIndex = uiState.selectedBandIndex,
                        eqEnabled = snapshot.eqEnabled,
                        onSelectBand = onSelectBand,
                        onUpdateBandParametric = onUpdateBandParametric
                    )
                }
            }
        }

        StudioKnobsPanel(
            eqEnabled = snapshot.eqEnabled,
            bassBoost = snapshot.bassBoost,
            treble = snapshot.treble,
            preAmpDb = snapshot.preAmpDb,
            stereoWidth = snapshot.stereoWidth,
            onBassBoostChange = onBassBoostChange,
            onTrebleChange = onTrebleChange,
            onPreAmpDbChange = onPreAmpDbChange,
            onStereoWidthChange = onStereoWidthChange
        )
    }

    // Sound Profiles Bottom Sheet (9 Built-In Studio Presets + Custom Presets CRUD)
    if (showPresetsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showPresetsSheet = false },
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
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.eq_presets_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = LuminousWhite
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(ElevatedGlassSurface.copy(alpha = 0.85f))
                                .border(1.dp, lighting.specularHighlight.copy(alpha = 0.42f), RoundedCornerShape(14.dp))
                                .clickable {
                                    showPresetsSheet = false
                                    onImportAutoEqClick()
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                .testTag("import_autoeq_button"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FileUpload,
                                contentDescription = "Import AutoEq ParametricEQ.txt",
                                tint = lighting.specularHighlight,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "AutoEq",
                                style = MaterialTheme.typography.labelLarge,
                                color = LuminousWhite
                            )
                        }

                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(lighting.primaryGlow.copy(alpha = 0.25f))
                                .border(1.dp, lighting.specularHighlight.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                                .clickable {
                                    showSaveDialog = true
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("save_custom_preset_button"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = stringResource(R.string.eq_save_preset),
                                tint = LuminousWhite,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.eq_save_preset),
                                style = MaterialTheme.typography.labelLarge,
                                color = LuminousWhite
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                if (customPresets.isNotEmpty()) {
                    Text(
                        text = "CUSTOM PROFILES",
                        style = StudioMonoReadoutStyle,
                        color = lighting.specularHighlight
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    customPresets.forEach { preset ->
                        val isSelected = uiState.activePresetId == "custom_${preset.id}"
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (isSelected) lighting.primaryGlow.copy(alpha = 0.20f)
                                    else Color.Transparent
                                )
                                .clickable {
                                    onApplyCustomPreset(preset)
                                    showPresetsSheet = false
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("custom_preset_${preset.id}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = preset.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = LuminousWhite,
                                modifier = Modifier.weight(1f)
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Active",
                                    tint = lighting.specularHighlight,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = { presetToRename = preset },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = stringResource(R.string.eq_rename_preset),
                                    tint = SecondaryInk,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = { presetToDelete = preset },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = stringResource(R.string.eq_delete_preset),
                                    tint = DangerRose,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = Color(0x22FFFFFF)
                    )
                }

                Text(
                    text = "BUILT-IN STUDIO PROFILES",
                    style = StudioMonoReadoutStyle,
                    color = SecondaryInk
                )
                Spacer(modifier = Modifier.height(8.dp))

                builtInPresets.forEach { preset ->
                    val isSelected = uiState.activePresetId == preset.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (isSelected) lighting.primaryGlow.copy(alpha = 0.20f)
                                else Color.Transparent
                            )
                            .clickable {
                                onApplyBuiltInPreset(preset)
                                showPresetsSheet = false
                            }
                            .padding(horizontal = 12.dp, vertical = 12.dp)
                            .testTag("builtin_preset_${preset.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = preset.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (isSelected) lighting.specularHighlight else LuminousWhite
                        )
                        if (isSelected) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(lighting.primaryGlow.copy(alpha = 0.3f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Selected",
                                    tint = LuminousWhite,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Save Custom Preset Dialog
    if (showSaveDialog) {
        var nameInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = MidnightSlate,
            title = { Text(stringResource(R.string.eq_save_preset), color = LuminousWhite) },
            text = {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    singleLine = true,
                    label = { Text("Preset Name") },
                    placeholder = { Text("e.g., Late Night Headphones") },
                    modifier = Modifier.testTag("preset_name_input")
                )
            },
            confirmButton = {
                TextButton(
                    enabled = nameInput.trim().isNotEmpty(),
                    onClick = {
                        onSaveCustomPreset(nameInput.trim())
                        showSaveDialog = false
                        showPresetsSheet = false
                    },
                    modifier = Modifier.testTag("confirm_save_preset_button")
                ) {
                    Text("Save", color = lighting.specularHighlight)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text("Cancel", color = SecondaryInk)
                }
            }
        )
    }

    // Rename Custom Preset Dialog
    presetToRename?.let { target ->
        var renameInput by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { presetToRename = null },
            containerColor = MidnightSlate,
            title = { Text(stringResource(R.string.eq_rename_preset), color = LuminousWhite) },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    singleLine = true,
                    label = { Text("New Preset Name") }
                )
            },
            confirmButton = {
                TextButton(
                    enabled = renameInput.trim().isNotEmpty(),
                    onClick = {
                        onRenameCustomPreset(target, renameInput.trim())
                        presetToRename = null
                    }
                ) {
                    Text("Rename", color = lighting.specularHighlight)
                }
            },
            dismissButton = {
                TextButton(onClick = { presetToRename = null }) {
                    Text("Cancel", color = SecondaryInk)
                }
            }
        )
    }

    // Delete Custom Preset Confirmation Dialog
    presetToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { presetToDelete = null },
            containerColor = MidnightSlate,
            title = { Text(stringResource(R.string.eq_delete_preset), color = LuminousWhite) },
            text = {
                Text(
                    text = "Delete \"${target.name}\"? This action cannot be undone.",
                    color = SecondaryInk
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteCustomPreset(target)
                        presetToDelete = null
                    }
                ) {
                    Text("Delete", color = DangerRose)
                }
            },
            dismissButton = {
                TextButton(onClick = { presetToDelete = null }) {
                    Text("Cancel", color = SecondaryInk)
                }
            }
        )
    }

    if (showLinkOutputDialog) {
        LinkOutputPresetDialog(
            output = activeOutput,
            linkedPresetId = linkedProfile?.presetId,
            builtInPresets = builtInPresets,
            customPresets = customPresets,
            onDismiss = { showLinkOutputDialog = false },
            onSelectPreset = { pid, pname ->
                onLinkOutputPreset(activeOutput, pid, pname)
            },
            onUnlink = {
                onUnlinkOutputProfile(activeOutput.outputKey, activeOutput.displayName)
            }
        )
    }
}

@Composable
private fun EqualizerHeaderSection(
    eqEnabled: Boolean,
    sampleRateKhz: Float,
    onToggleEqEnabled: (Boolean) -> Unit
) {
    val lighting = LocalStudioLighting.current
    val onToggleClick = remember(eqEnabled, onToggleEqEnabled) {
        { onToggleEqEnabled(!eqEnabled) }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            Text(
                text = stringResource(R.string.eq_title),
                style = MaterialTheme.typography.headlineSmall,
                color = LuminousWhite
            )
            Text(
                text = "31Hz–20kHz · %.1f kHz TDF-II DSP".format(sampleRateKhz),
                style = StudioMonoReadoutStyle,
                color = SecondaryInk
            )
        }

        Row(
            modifier = Modifier
                .height(44.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(
                    if (eqEnabled) lighting.primaryGlow.copy(alpha = 0.28f)
                    else Color(0x1EFFFFFF)
                )
                .border(
                    width = 1.2.dp,
                    color = if (eqEnabled) lighting.specularHighlight.copy(alpha = 0.72f)
                    else Color(0x30FFFFFF),
                    shape = RoundedCornerShape(22.dp)
                )
                .clickable(onClick = onToggleClick)
                .padding(horizontal = 14.dp)
                .testTag("eq_master_toggle"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.PowerSettingsNew,
                contentDescription = "Toggle Master Equalizer",
                tint = if (eqEnabled) LuminousWhite else MutedInk,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = stringResource(if (eqEnabled) R.string.eq_master_on else R.string.eq_master_off),
                style = StudioMonoReadoutStyle,
                color = if (eqEnabled) LuminousWhite else MutedInk
            )
        }
    }
}

@Composable
private fun ActiveOutputProfileChip(
    activeOutput: DetectedAudioOutput,
    linkedPresetName: String?,
    onClick: () -> Unit
) {
    val lighting = LocalStudioLighting.current
    val isLinked = linkedPresetName != null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (isLinked) lighting.primaryGlow.copy(alpha = 0.16f)
                else ElevatedGlassSurface.copy(alpha = 0.65f)
            )
            .border(
                1.dp,
                if (isLinked) lighting.specularHighlight.copy(alpha = 0.45f)
                else Color(0x22FFFFFF),
                RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("eq_active_output_chip"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = audioOutputIcon(activeOutput.type),
                contentDescription = activeOutput.displayName,
                tint = lighting.specularHighlight,
                modifier = Modifier.size(17.dp)
            )
            Text(
                text = activeOutput.displayName,
                style = MaterialTheme.typography.labelLarge,
                color = LuminousWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Link,
                contentDescription = null,
                tint = if (isLinked) lighting.specularHighlight else MutedInk,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = linkedPresetName?.uppercase() ?: "LINK PRESET",
                style = StudioMonoReadoutStyle,
                color = if (isLinked) lighting.specularHighlight else SecondaryInk
            )
        }
    }
}

@Composable
private fun PresetAndModeRow(
    activePresetName: String,
    mode: EqMode,
    onOpenPresets: () -> Unit,
    onModeChange: (EqMode) -> Unit
) {
    val lighting = LocalStudioLighting.current
    val selectGraphic = remember(onModeChange) { { onModeChange(EqMode.GRAPHIC) } }
    val selectParametric = remember(onModeChange) { { onModeChange(EqMode.PARAMETRIC) } }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .height(46.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(ElevatedGlassSurface.copy(alpha = 0.78f))
                .border(1.dp, lighting.specularHighlight.copy(alpha = 0.28f), RoundedCornerShape(16.dp))
                .clickable(onClick = onOpenPresets)
                .padding(horizontal = 12.dp)
                .testTag("eq_preset_selector"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = null,
                    tint = lighting.specularHighlight,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = activePresetName,
                    style = MaterialTheme.typography.titleSmall,
                    color = LuminousWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = stringResource(R.string.eq_presets_title),
                tint = SecondaryInk,
                modifier = Modifier.size(20.dp)
            )
        }

        Row(
            modifier = Modifier
                .height(46.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(ElevatedGlassSurface.copy(alpha = 0.78f))
                .border(1.dp, Color(0x28FFFFFF), RoundedCornerShape(16.dp))
                .padding(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ModeSegmentButton(
                label = stringResource(R.string.eq_mode_graphic),
                selected = mode == EqMode.GRAPHIC,
                onClick = selectGraphic,
                testTag = "eq_mode_graphic"
            )
            ModeSegmentButton(
                label = stringResource(R.string.eq_mode_parametric),
                selected = mode == EqMode.PARAMETRIC,
                onClick = selectParametric,
                testTag = "eq_mode_parametric"
            )
        }
    }
}

@Composable
private fun StudioKnobsPanel(
    eqEnabled: Boolean,
    bassBoost: Float,
    treble: Float,
    preAmpDb: Float,
    stereoWidth: Float,
    onBassBoostChange: (Float) -> Unit,
    onTrebleChange: (Float) -> Unit,
    onPreAmpDbChange: (Float) -> Unit,
    onStereoWidthChange: (Float) -> Unit
) {
    val onPreAmpNormChange = remember(onPreAmpDbChange) {
        { norm: Float ->
            val db = PREAMP_MIN_DB + norm * (PREAMP_MAX_DB - PREAMP_MIN_DB)
            onPreAmpDbChange(db)
        }
    }
    val onStereoNormChange = remember(onStereoWidthChange) {
        { norm: Float -> onStereoWidthChange(norm * 2f) }
    }

    GlassmorphicCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 24.dp,
        bloomCorner = GlassBloomCorner.CENTER_BOTTOM,
        bloomIntensity = if (eqEnabled) 0.90f else 0.30f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val bassDb = bassBoost * 12f
                StudioRotaryKnob(
                    label = stringResource(R.string.eq_knob_bass),
                    valueText = "${formatGainDb(bassDb)} dB",
                    normalizedValue = bassBoost,
                    defaultNormalized = 0f,
                    enabled = eqEnabled,
                    knobSize = 72.dp,
                    onValueChange = onBassBoostChange,
                    testTag = "knob_bass"
                )

                val trebleDb = treble * 18f - 6f
                StudioRotaryKnob(
                    label = stringResource(R.string.eq_knob_treble),
                    valueText = "${formatGainDb(trebleDb)} dB",
                    normalizedValue = treble,
                    defaultNormalized = 0.3333f,
                    enabled = eqEnabled,
                    knobSize = 72.dp,
                    onValueChange = onTrebleChange,
                    testTag = "knob_treble"
                )

                val preAmpNorm = ((preAmpDb - PREAMP_MIN_DB) / (PREAMP_MAX_DB - PREAMP_MIN_DB))
                    .coerceIn(0f, 1f)
                StudioRotaryKnob(
                    label = stringResource(R.string.eq_knob_preamp),
                    valueText = "${formatGainDb(preAmpDb)} dB",
                    normalizedValue = preAmpNorm,
                    defaultNormalized = 0.5f,
                    enabled = eqEnabled,
                    knobSize = 72.dp,
                    onValueChange = onPreAmpNormChange,
                    testTag = "knob_preamp"
                )

                val stereoNorm = (stereoWidth / 2f).coerceIn(0f, 1f)
                StudioRotaryKnob(
                    label = stringResource(R.string.eq_knob_stereo),
                    valueText = "${(stereoWidth * 100).toInt()}%",
                    normalizedValue = stereoNorm,
                    defaultNormalized = 0.5f,
                    enabled = eqEnabled,
                    knobSize = 72.dp,
                    onValueChange = onStereoNormChange,
                    testTag = "knob_stereo"
                )
            }
        }
    }
}

@Composable
private fun ModeSegmentButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val lighting = LocalStudioLighting.current
    Box(
        modifier = Modifier
            .height(40.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(
                if (selected) lighting.primaryGlow.copy(alpha = 0.30f)
                else Color.Transparent
            )
            .border(
                width = if (selected) 1.dp else 0.dp,
                color = if (selected) lighting.specularHighlight.copy(alpha = 0.55f) else Color.Transparent,
                shape = RoundedCornerShape(13.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) LuminousWhite else SecondaryInk
        )
    }
}
