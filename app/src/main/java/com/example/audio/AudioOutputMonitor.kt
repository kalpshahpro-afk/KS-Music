package com.example.audio

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AudioOutputType(val label: String) {
    SPEAKER("Speaker"),
    WIRED("Wired Headphones"),
    BLUETOOTH("Bluetooth Audio"),
    USB_DAC("USB DAC")
}

@Immutable
data class DetectedAudioOutput(
    val outputKey: String,
    val type: AudioOutputType,
    val displayName: String
)

/**
 * Shared singleton monitoring active audio output routes via AudioManager.AudioDeviceCallback
 * using ONLY AudioDeviceInfo.type and AudioDeviceInfo.productName — zero extra permissions needed.
 *
 * Registered ONCE in [KsMusicPlaybackService.onCreate] and unregistered in [KsMusicPlaybackService.onDestroy]
 * so there are never duplicate callbacks or leaked registrations.
 */
class AudioOutputMonitor private constructor(context: Context) {

    companion object {
        private val DEFAULT_SPEAKER = DetectedAudioOutput(
            outputKey = "SPEAKER",
            type = AudioOutputType.SPEAKER,
            displayName = "Phone Speaker"
        )

        @Volatile
        private var instance: AudioOutputMonitor? = null

        fun getInstance(context: Context): AudioOutputMonitor {
            return instance ?: synchronized(this) {
                instance ?: AudioOutputMonitor(context.applicationContext).also { instance = it }
            }
        }
    }

    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val lock = Any()

    private val _activeOutput = MutableStateFlow(DEFAULT_SPEAKER)
    val activeOutput: StateFlow<DetectedAudioOutput> = _activeOutput.asStateFlow()

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshActiveOutput()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshActiveOutput()
        }
    }

    @Volatile
    private var registered = false

    fun start() {
        synchronized(lock) {
            if (registered) return
            registered = true
            refreshActiveOutput()
            audioManager.registerAudioDeviceCallback(deviceCallback, Handler(Looper.getMainLooper()))
        }
    }

    fun stop() {
        synchronized(lock) {
            if (!registered) return
            registered = false
            runCatching { audioManager.unregisterAudioDeviceCallback(deviceCallback) }
        }
    }

    fun refreshActiveOutput() {
        _activeOutput.value = resolveCurrentOutput()
    }

    private fun resolveCurrentOutput(): DetectedAudioOutput {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)

        // Priority: USB DAC > Wired Headphones > Bluetooth A2DP/BLE > Built-in Speaker
        val usbDevice = outputs.firstOrNull { isUsbOutput(it.type) }
        if (usbDevice != null) {
            return buildOutput(AudioOutputType.USB_DAC, usbDevice)
        }

        val wiredDevice = outputs.firstOrNull { isWiredOutput(it.type) }
        if (wiredDevice != null) {
            return buildOutput(AudioOutputType.WIRED, wiredDevice)
        }

        val btDevice = outputs.firstOrNull { isBluetoothOutput(it.type) }
        if (btDevice != null) {
            return buildOutput(AudioOutputType.BLUETOOTH, btDevice)
        }

        return DEFAULT_SPEAKER
    }

    private fun buildOutput(type: AudioOutputType, info: AudioDeviceInfo): DetectedAudioOutput {
        val rawProduct = info.productName?.toString()?.trim().orEmpty()
        val usableName = if (rawProduct.isNotBlank() && !rawProduct.equals(Build.MODEL, ignoreCase = true)) {
            rawProduct
        } else {
            type.label
        }
        val normalizedKey = "${type.name}:${usableName.lowercase().replace(Regex("[^a-z0-9]+"), "_")}"
        return DetectedAudioOutput(
            outputKey = normalizedKey,
            type = type,
            displayName = usableName
        )
    }

    private fun isUsbOutput(type: Int): Boolean {
        return type == AudioDeviceInfo.TYPE_USB_DEVICE ||
            type == AudioDeviceInfo.TYPE_USB_HEADSET ||
            type == AudioDeviceInfo.TYPE_USB_ACCESSORY
    }

    private fun isWiredOutput(type: Int): Boolean {
        return type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            type == AudioDeviceInfo.TYPE_LINE_ANALOG ||
            type == AudioDeviceInfo.TYPE_LINE_DIGITAL
    }

    private fun isBluetoothOutput(type: Int): Boolean {
        if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                type == AudioDeviceInfo.TYPE_BLE_SPEAKER
            ) {
                return true
            }
        }
        return false
    }
}
