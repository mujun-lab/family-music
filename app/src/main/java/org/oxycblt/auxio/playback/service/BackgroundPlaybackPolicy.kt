package org.oxycblt.auxio.playback.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.preference.PreferenceManager

/** Restrict background playback without changing the user's queue or playback position. */
internal class BackgroundPlaybackPolicy(
    context: Context,
    private val isPlaying: () -> Boolean,
    private val pause: () -> Unit,
) : DefaultLifecycleObserver {
    private val context = context.applicationContext
    private val prefs = PreferenceManager.getDefaultSharedPreferences(this.context)
    private val audio = this.context.getSystemService(AudioManager::class.java)
    private val power = this.context.getSystemService(PowerManager::class.java)
    private val lifecycle = ProcessLifecycleOwner.get().lifecycle
    private val handler = Handler(Looper.getMainLooper())
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()
    private var attached = false
    private var callbackRegistered = false
    private val preferencesListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == KEY) reevaluate()
    }
    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = reevaluate()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = reevaluate()
    }
    private val poll = Runnable { reevaluate() }

    fun attach() {
        if (attached) return
        attached = true
        prefs.registerOnSharedPreferenceChangeListener(preferencesListener)
        callbackRegistered = runCatching {
            requireNotNull(audio).registerAudioDeviceCallback(devices, handler)
        }.isSuccess
        lifecycle.addObserver(this)
    }

    fun release() {
        attached = false
        handler.removeCallbacks(poll)
        lifecycle.removeObserver(this)
        prefs.unregisterOnSharedPreferenceChangeListener(preferencesListener)
        if (callbackRegistered) runCatching { audio?.unregisterAudioDeviceCallback(devices) }
        callbackRegistered = false
    }

    override fun onStart(owner: LifecycleOwner) = reevaluate()
    override fun onStop(owner: LifecycleOwner) = reevaluate()

    private fun mode() = prefs.getString(KEY, "always") ?: "always"

    fun canPlay(): Boolean {
        val mode = mode()
        if (mode == "always") return true
        val foreground = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
            power?.isInteractive != false
        if (foreground) return true
        return mode == "bluetooth" && bluetoothMediaOutput()
    }

    private fun bluetoothMediaOutput(): Boolean {
        val manager = audio ?: return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                val routes = manager.getAudioDevicesForAttributes(attributes)
                routes.isNotEmpty() && routes.all(::isBluetoothMedia)
            } else {
                // Older Android versions expose connected output devices, not the active media route.
                manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any(::isBluetoothMedia)
            }
        }.getOrDefault(false)
    }

    private fun isBluetoothMedia(device: AudioDeviceInfo) = when (device.type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_HEARING_AID,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER,
        AudioDeviceInfo.TYPE_BLE_BROADCAST -> true
        else -> false
    }

    fun reevaluate() {
        if (!attached) return
        handler.removeCallbacks(poll)
        if (!isPlaying()) return
        if (!canPlay()) {
            pause()
            return
        }
        // Route changes without a device disconnect and screen-off transitions can occur
        // without a device callback. Only poll while playback is requested in a restricted mode.
        if (mode() != "always") handler.postDelayed(poll, 500L)
    }

    companion object {
        const val KEY = "family_background_playback"
    }
}
