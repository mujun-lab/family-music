package org.oxycblt.auxio.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import org.oxycblt.auxio.R

/** Observe system media routing only while the relevant view is started. */
class AudioOutputMonitor(context: Context, private val onChanged: (String) -> Unit) :
    DefaultLifecycleObserver {
    private val context = context.applicationContext
    private val manager = this.context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var started = false
    private var registered = false
    private var last: String? = null
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = update()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = update()
    }

    // Route changes between already-connected devices do not always trigger device callbacks.
    private val poll = object : Runnable {
        override fun run() {
            if (!started) return
            update()
            handler.postDelayed(this, 1500L)
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        if (started) return
        started = true
        last = null
        registered = runCatching {
            requireNotNull(manager).registerAudioDeviceCallback(callback, handler)
        }.isSuccess
        poll.run()
    }

    override fun onStop(owner: LifecycleOwner) = stop()
    override fun onDestroy(owner: LifecycleOwner) = stop()

    private fun stop() {
        started = false
        handler.removeCallbacks(poll)
        if (registered) runCatching { manager?.unregisterAudioDeviceCallback(callback) }
        registered = false
    }

    private fun isBluetooth(device: AudioDeviceInfo): Boolean =
        when (device.type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_HEARING_AID,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_BLE_BROADCAST -> true
            else -> false
        }

    private fun name(device: AudioDeviceInfo): String =
        device.productName.toString().trim().ifBlank {
            context.getString(R.string.family_output_unknown_device)
        }

    private fun update() {
        if (!started) return
        val label = runCatching { describe() }.getOrElse {
            context.getString(R.string.family_output_unknown)
        }
        if (label != last) {
            last = label
            onChanged(label)
        }
    }

    private fun describe(): String {
        val manager = manager ?: return context.getString(R.string.family_output_unknown)
        val connected = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter { isBluetooth(it) }
        val bluetoothNames = connected.map(::name).distinct().joinToString(" / ")
        val routes = if (Build.VERSION.SDK_INT >= 33) {
            runCatching { manager.getAudioDevicesForAttributes(attributes) }.getOrNull()
        } else null
        if (routes.isNullOrEmpty()) {
            return if (bluetoothNames.isNotEmpty())
                context.getString(R.string.family_output_connected_unknown, bluetoothNames)
            else context.getString(R.string.family_output_unknown)
        }
        val names = routes.map { device ->
            when (device.type) {
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
                AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> context.getString(R.string.family_output_phone)
                else -> name(device)
            }
        }.distinct().joinToString(" / ")
        val routeLabel = if (routes.any(::isBluetooth))
            context.getString(R.string.family_output_bluetooth, names)
        else context.getString(R.string.family_output_route, names)
        val routedIds = routes.map { it.id }.toSet()
        val otherNames = connected.filter { it.id !in routedIds }
            .map(::name).distinct().filter { it !in routes.map(::name) }.joinToString(" / ")
        return if (otherNames.isNotEmpty())
            routeLabel + "\n" + context.getString(R.string.family_output_other_connected, otherNames)
        else routeLabel
    }
}
