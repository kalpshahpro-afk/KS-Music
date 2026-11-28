package com.example.viewmodel

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AudioOutputMonitor
import com.example.audio.AutoEqParser
import com.example.audio.BuiltInPresetDef
import com.example.audio.BuiltInPresets
import com.example.audio.DEFAULT_EQ_FREQUENCIES
import com.example.audio.DetectedAudioOutput
import com.example.audio.DspParameterSnapshot
import com.example.audio.EQ_DEFAULT_Q
import com.example.audio.EQ_MAX_GAIN_DB
import com.example.audio.EQ_MAX_Q
import com.example.audio.EQ_MIN_GAIN_DB
import com.example.audio.EQ_MIN_Q
import com.example.audio.EqMode
import com.example.audio.PREAMP_MAX_DB
import com.example.audio.PREAMP_MIN_DB
import com.example.audio.StudioDspBridge
import com.example.audio.bandsFromGains
import com.example.audio.decodeBandsPayload
import com.example.audio.defaultFlatBands
import com.example.data.EqPresetEntity
import com.example.data.MusicRepository
import com.example.data.OutputProfileEntity
import androidx.compose.runtime.Immutable
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class EqualizerUiState(
    val snapshot: DspParameterSnapshot = DspParameterSnapshot(),
    val mode: EqMode = EqMode.GRAPHIC,
    val drawCurveMode: Boolean = false,
    val selectedBandIndex: Int = 5,
    val activePresetId: String? = BuiltInPresets.AUDIOPHILE_ID,
    val activePresetName: String = "Audiophile"
) {
    val hasShiftedCenters: Boolean
        get() = snapshot.bands.any { it.isFrequencyShifted }
}

/**
 * Manages the unified 12-band Graphic/Parametric equalizer state, 4 tactile rotary studio knobs,
 * AutoEq ParametricEQ.txt import, per-output EQ profiles via AudioDeviceCallback, and built-in/custom
 * Room presets. Pushes immutable DspParameterSnapshots directly into StudioDspBridge (zero IPC).
 */
class EqualizerViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = MusicRepository(application)
    private val outputMonitor = AudioOutputMonitor.getInstance(application)

    private val _uiState = MutableStateFlow(EqualizerUiState())
    val uiState: StateFlow<EqualizerUiState> = _uiState.asStateFlow()

    val customPresets: StateFlow<List<EqPresetEntity>> = repository.customPresets
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val outputProfiles: StateFlow<List<OutputProfileEntity>> = repository.outputProfiles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeOutput: StateFlow<DetectedAudioOutput> = outputMonitor.activeOutput

    val builtInPresets: List<BuiltInPresetDef> = BuiltInPresets.ALL

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private var persistJob: Job? = null
    private var revisionCounter = 1L

    // Baseline EQ saved prior to auto-applying a linked per-output preset so we can revert cleanly on disconnect
    private data class SavedBaseline(
        val snapshot: DspParameterSnapshot,
        val presetId: String?,
        val presetName: String
    )
    private var preOutputProfileBaseline: SavedBaseline? = null
    private var activeAutoAppliedOutputKey: String? = null
    private val initializedAfterFirstFrame = AtomicBoolean(false)

    /**
     * Deferred until after the first Compose frame draws so DataStore/Room reads
     * and AudioDeviceCallback registration never contend with cold-start rendering.
     */
    fun onFirstFrameDrawn() {
        if (!initializedAfterFirstFrame.compareAndSet(false, true)) return

        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                outputMonitor.refreshActiveOutput()
            }
            val saved = withContext(Dispatchers.IO) {
                repository.settingsStore.settingsFlow.first()
            }
            val customs = withContext(Dispatchers.IO) {
                repository.customPresets.first()
            }
            val resolvedName = resolvePresetDisplayName(saved.activePresetId, customs)
            val initialSnapshot = saved.snapshot.copy(revision = ++revisionCounter)

            StudioDspBridge.publishSnapshot(initialSnapshot)
            _uiState.value = _uiState.value.copy(
                snapshot = initialSnapshot,
                activePresetId = saved.activePresetId,
                activePresetName = resolvedName
            )

            // Apply linked profile immediately if currently connected output has one
            handleOutputRouteChanged(outputMonitor.activeOutput.value, customs, silentIfUnlinked = true)

            // Observe subsequent audio output connect/disconnect changes
            outputMonitor.activeOutput.drop(1).collect { newOutput ->
                val latestCustoms = repository.customPresets.first()
                handleOutputRouteChanged(newOutput, latestCustoms, silentIfUnlinked = false)
            }
        }
    }

    /**
     * Re-hydrates EQ snapshot, active preset label, and linked output profile from DataStore/Room
     * after a backup restore completes.
     */
    fun reloadFromStore() {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                repository.settingsStore.settingsFlow.first()
            }
            val customs = withContext(Dispatchers.IO) {
                repository.customPresets.first()
            }
            val resolvedName = resolvePresetDisplayName(saved.activePresetId, customs)
            val restoredSnapshot = saved.snapshot.copy(revision = ++revisionCounter)

            activeAutoAppliedOutputKey = null
            preOutputProfileBaseline = null
            StudioDspBridge.publishSnapshot(restoredSnapshot)
            _uiState.value = _uiState.value.copy(
                snapshot = restoredSnapshot,
                activePresetId = saved.activePresetId,
                activePresetName = resolvedName
            )
            handleOutputRouteChanged(outputMonitor.activeOutput.value, customs, silentIfUnlinked = true)
        }
    }

    private suspend fun handleOutputRouteChanged(
        output: DetectedAudioOutput,
        customs: List<EqPresetEntity>,
        silentIfUnlinked: Boolean
    ) {
        val linkedProfile = repository.getOutputProfile(output.outputKey)
        if (linkedProfile != null) {
            if (activeAutoAppliedOutputKey == null) {
                val cur = _uiState.value
                preOutputProfileBaseline = SavedBaseline(
                    snapshot = cur.snapshot,
                    presetId = cur.activePresetId,
                    presetName = cur.activePresetName
                )
            }
            val applied = applyPresetByIdInternal(linkedProfile.presetId, customs, persist = false)
            if (applied) {
                activeAutoAppliedOutputKey = output.outputKey
                if (!silentIfUnlinked) {
                    _snackbarEvents.tryEmit("Applied \"${linkedProfile.presetName}\" for ${output.displayName}")
                }
            }
        } else if (activeAutoAppliedOutputKey != null) {
            // Reverted on disconnect from a linked output
            val baseline = preOutputProfileBaseline
            activeAutoAppliedOutputKey = null
            preOutputProfileBaseline = null
            if (baseline != null) {
                val restoredSnap = baseline.snapshot.copy(revision = ++revisionCounter)
                StudioDspBridge.publishSnapshot(restoredSnap)
                _uiState.value = _uiState.value.copy(
                    snapshot = restoredSnap,
                    activePresetId = baseline.presetId,
                    activePresetName = baseline.presetName
                )
                if (!silentIfUnlinked) {
                    _snackbarEvents.tryEmit("Reverted EQ to \"${baseline.presetName}\" (${output.displayName})")
                }
            }
        }
    }

    fun setEqEnabled(enabled: Boolean) {
        updateSnapshot(preservePreset = true) { it.copy(eqEnabled = enabled) }
    }

    fun setMode(mode: EqMode) {
        _uiState.value = _uiState.value.copy(mode = mode)
    }

    fun setDrawCurveMode(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(drawCurveMode = enabled)
    }

    fun selectBand(index: Int) {
        _uiState.value = _uiState.value.copy(selectedBandIndex = index.coerceIn(0, 11))
    }

    fun updateBandGain(index: Int, gainDb: Float) {
        if (index !in 0..11) return
        val clamped = gainDb.coerceIn(EQ_MIN_GAIN_DB, EQ_MAX_GAIN_DB)
        updateSnapshot(preservePreset = false) { snap ->
            val updated = snap.bands.mapIndexed { i, b ->
                if (i == index) b.copy(gainDb = clamped) else b
            }
            snap.copy(bands = updated)
        }
    }

    fun updateBandParametric(
        index: Int,
        frequencyHz: Float? = null,
        gainDb: Float? = null,
        qFactor: Float? = null
    ) {
        if (index !in 0..11) return
        val maxSafeFreq = StudioDspBridge.maxSafeParametricFrequencyHz()
        updateSnapshot(preservePreset = false) { snap ->
            val updated = snap.bands.mapIndexed { i, b ->
                if (i == index) {
                    b.copy(
                        frequencyHz = (frequencyHz ?: b.frequencyHz).coerceIn(20f, maxSafeFreq),
                        gainDb = (gainDb ?: b.gainDb).coerceIn(EQ_MIN_GAIN_DB, EQ_MAX_GAIN_DB),
                        qFactor = (qFactor ?: b.qFactor).coerceIn(EQ_MIN_Q, EQ_MAX_Q)
                    )
                } else {
                    b
                }
            }
            snap.copy(bands = updated)
        }
    }

    fun resetBandGain(index: Int) {
        updateBandGain(index, 0f)
    }

    fun resetBandCentersToIso() {
        updateSnapshot(preservePreset = false) { snap ->
            val updated = snap.bands.mapIndexed { i, b ->
                b.copy(
                    frequencyHz = DEFAULT_EQ_FREQUENCIES[i],
                    qFactor = EQ_DEFAULT_Q
                )
            }
            snap.copy(bands = updated)
        }
        _snackbarEvents.tryEmit("Restored standard 12-band ISO centers")
    }

    fun flattenBands() {
        updateSnapshot(preservePreset = false) { snap ->
            snap.copy(bands = defaultFlatBands())
        }
    }

    fun updateBassBoost(value: Float) {
        updateSnapshot(preservePreset = false) { it.copy(bassBoost = value.coerceIn(0f, 1f)) }
    }

    fun updateTreble(value: Float) {
        updateSnapshot(preservePreset = false) { it.copy(treble = value.coerceIn(0f, 1f)) }
    }

    fun updatePreAmpDb(db: Float) {
        updateSnapshot(preservePreset = false) {
            it.copy(preAmpDb = db.coerceIn(PREAMP_MIN_DB, PREAMP_MAX_DB))
        }
    }

    fun updateStereoWidth(width: Float) {
        updateSnapshot(preservePreset = false) { it.copy(stereoWidth = width.coerceIn(0f, 2f)) }
    }

    fun applyBuiltInPreset(preset: BuiltInPresetDef) {
        val next = _uiState.value.snapshot.copy(
            bands = bandsFromGains(preset.gainsDb),
            bassBoost = preset.bassBoost,
            treble = preset.treble,
            preAmpDb = preset.preAmpDb,
            stereoWidth = preset.stereoWidth,
            revision = ++revisionCounter
        )
        commitSnapshot(next, presetId = preset.id, presetName = preset.name)
    }

    fun applyCustomPreset(preset: EqPresetEntity) {
        val next = _uiState.value.snapshot.copy(
            bands = decodeBandsPayload(preset.bandsPayload),
            bassBoost = preset.bassBoost,
            treble = preset.treble,
            preAmpDb = preset.preAmpDb,
            stereoWidth = preset.stereoWidth,
            revision = ++revisionCounter
        )
        commitSnapshot(next, presetId = "custom_${preset.id}", presetName = preset.name)
    }

    fun saveCustomPreset(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val currentSnap = _uiState.value.snapshot
        viewModelScope.launch {
            val newId = repository.saveCustomPreset(trimmed, currentSnap)
            val presetKey = "custom_$newId"
            _uiState.value = _uiState.value.copy(
                activePresetId = presetKey,
                activePresetName = trimmed
            )
            repository.settingsStore.saveEqualizerState(currentSnap, presetKey)
            _snackbarEvents.tryEmit("Saved preset \"$trimmed\"")
        }
    }

    fun renameCustomPreset(preset: EqPresetEntity, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            repository.renameCustomPreset(preset.id, trimmed)
            if (_uiState.value.activePresetId == "custom_${preset.id}") {
                _uiState.value = _uiState.value.copy(activePresetName = trimmed)
            }
            _snackbarEvents.tryEmit("Renamed preset to \"$trimmed\"")
        }
    }

    fun deleteCustomPreset(preset: EqPresetEntity) {
        viewModelScope.launch {
            repository.deleteCustomPreset(preset.id)
            if (_uiState.value.activePresetId == "custom_${preset.id}") {
                _uiState.value = _uiState.value.copy(
                    activePresetId = null,
                    activePresetName = "Custom"
                )
                repository.settingsStore.saveEqualizerState(_uiState.value.snapshot, null)
            }
            _snackbarEvents.tryEmit("Deleted preset \"${preset.name}\"")
        }
    }

    /**
     * Imports an AutoEq "ParametricEQ.txt" file via SAF, maps PK/LSC/HSC filters & Preamp
     * onto the unified 12-band EQ model, saves as a custom preset named after the file,
     * applies it immediately, and switches to Parametric mode to inspect the curve.
     */
    fun importAutoEqFile(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            val app = getApplication<Application>()
            val (fileName, content) = withContext(Dispatchers.IO) {
                val displayName = resolveDocumentName(app, uri) ?: "AutoEq Profile"
                val text = runCatching {
                    app.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull()
                displayName to text
            }

            if (content.isNullOrBlank()) {
                _snackbarEvents.tryEmit("Unable to read AutoEq file")
                return@launch
            }

            val parsed = withContext(Dispatchers.Default) {
                AutoEqParser.parse(content, fileName)
            }
            if (parsed == null) {
                _snackbarEvents.tryEmit("Unrecognized AutoEq format — select a ParametricEQ.txt file")
                return@launch
            }

            val importedSnapshot = _uiState.value.snapshot.copy(
                eqEnabled = true,
                bands = parsed.bands,
                bassBoost = parsed.bassBoost,
                treble = parsed.treble,
                preAmpDb = parsed.preAmpDb,
                revision = ++revisionCounter
            )

            val newId = repository.saveCustomPreset(parsed.presetName, importedSnapshot)
            val presetKey = "custom_$newId"

            StudioDspBridge.publishSnapshot(importedSnapshot)
            _uiState.value = _uiState.value.copy(
                snapshot = importedSnapshot,
                mode = EqMode.PARAMETRIC,
                activePresetId = presetKey,
                activePresetName = parsed.presetName
            )
            repository.settingsStore.saveEqualizerState(importedSnapshot, presetKey)
            _snackbarEvents.tryEmit("Imported AutoEq \"${parsed.presetName}\" (${parsed.activeFilterCount} filters)")
        }
    }

    // --- Per-Output EQ Profile Links ---

    fun linkPresetToOutput(output: DetectedAudioOutput, presetId: String, presetName: String) {
        viewModelScope.launch {
            repository.linkOutputProfile(
                outputKey = output.outputKey,
                outputType = output.type.name,
                displayName = output.displayName,
                presetId = presetId,
                presetName = presetName
            )
            if (activeOutput.value.outputKey == output.outputKey) {
                val customs = repository.customPresets.first()
                applyPresetByIdInternal(presetId, customs, persist = false)
                activeAutoAppliedOutputKey = output.outputKey
            }
            _snackbarEvents.tryEmit("Linked \"${output.displayName}\" → \"$presetName\"")
        }
    }

    fun unlinkOutputProfile(outputKey: String, displayName: String) {
        viewModelScope.launch {
            repository.unlinkOutputProfile(outputKey)
            if (activeAutoAppliedOutputKey == outputKey) {
                activeAutoAppliedOutputKey = null
                preOutputProfileBaseline?.let { base ->
                    val snap = base.snapshot.copy(revision = ++revisionCounter)
                    StudioDspBridge.publishSnapshot(snap)
                    _uiState.value = _uiState.value.copy(
                        snapshot = snap,
                        activePresetId = base.presetId,
                        activePresetName = base.presetName
                    )
                }
                preOutputProfileBaseline = null
            }
            _snackbarEvents.tryEmit("Removed preset link for \"$displayName\"")
        }
    }

    private fun applyPresetByIdInternal(
        presetId: String,
        customs: List<EqPresetEntity>,
        persist: Boolean
    ): Boolean {
        BuiltInPresets.ALL.find { it.id == presetId }?.let { builtIn ->
            val next = _uiState.value.snapshot.copy(
                bands = bandsFromGains(builtIn.gainsDb),
                bassBoost = builtIn.bassBoost,
                treble = builtIn.treble,
                preAmpDb = builtIn.preAmpDb,
                stereoWidth = builtIn.stereoWidth,
                revision = ++revisionCounter
            )
            if (persist) {
                commitSnapshot(next, builtIn.id, builtIn.name)
            } else {
                StudioDspBridge.publishSnapshot(next)
                _uiState.value = _uiState.value.copy(
                    snapshot = next,
                    activePresetId = builtIn.id,
                    activePresetName = builtIn.name
                )
            }
            return true
        }
        if (presetId.startsWith("custom_")) {
            val id = presetId.removePrefix("custom_").toLongOrNull() ?: return false
            val custom = customs.find { it.id == id } ?: return false
            val next = _uiState.value.snapshot.copy(
                bands = decodeBandsPayload(custom.bandsPayload),
                bassBoost = custom.bassBoost,
                treble = custom.treble,
                preAmpDb = custom.preAmpDb,
                stereoWidth = custom.stereoWidth,
                revision = ++revisionCounter
            )
            if (persist) {
                commitSnapshot(next, presetId, custom.name)
            } else {
                StudioDspBridge.publishSnapshot(next)
                _uiState.value = _uiState.value.copy(
                    snapshot = next,
                    activePresetId = presetId,
                    activePresetName = custom.name
                )
            }
            return true
        }
        return false
    }

    private fun resolveDocumentName(app: Application, uri: Uri): String? {
        return runCatching {
            app.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment
    }

    private fun updateSnapshot(
        preservePreset: Boolean,
        transform: (DspParameterSnapshot) -> DspParameterSnapshot
    ) {
        val current = _uiState.value
        val next = transform(current.snapshot).copy(revision = ++revisionCounter)
        val presetId = if (preservePreset) current.activePresetId else null
        val presetName = if (preservePreset) current.activePresetName else "Custom"
        commitSnapshot(next, presetId, presetName)
    }

    private fun commitSnapshot(
        snapshot: DspParameterSnapshot,
        presetId: String?,
        presetName: String
    ) {
        // Immediate in-process atomic handoff to DSP thread (zero IPC)
        StudioDspBridge.publishSnapshot(snapshot)
        _uiState.value = _uiState.value.copy(
            snapshot = snapshot,
            activePresetId = presetId,
            activePresetName = presetName
        )

        persistJob?.cancel()
        persistJob = viewModelScope.launch {
            delay(350L) // >= 300ms debounce prevents disk writes during active fader/knob drags
            repository.settingsStore.saveEqualizerState(snapshot, presetId)
        }
    }

    private fun resolvePresetDisplayName(
        presetId: String?,
        customPresets: List<EqPresetEntity>
    ): String {
        if (presetId == null) return "Custom"
        BuiltInPresets.ALL.find { it.id == presetId }?.let { return it.name }
        if (presetId.startsWith("custom_")) {
            val id = presetId.removePrefix("custom_").toLongOrNull()
            customPresets.find { it.id == id }?.let { return it.name }
        }
        return "Custom"
    }

    override fun onCleared() {
        persistJob?.cancel()
        super.onCleared()
    }
}
