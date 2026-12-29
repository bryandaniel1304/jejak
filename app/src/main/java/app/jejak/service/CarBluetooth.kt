package app.jejak.service

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat

/**
 * The user's cars as Bluetooth devices: the paired list to link a car in Profil, and the devices
 * connected right now so Jejak can select the car being driven.
 */
object CarBluetooth {
    data class Device(val name: String, val address: String)

    /** Runtime permission needed on Android 12+ ("Perangkat terdekat"); null below that. */
    val permission: String? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Manifest.permission.BLUETOOTH_CONNECT else null

    fun hasPermission(context: Context): Boolean =
        permission == null || ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun adapter(context: Context): BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    /** Devices paired with this phone, by name. Empty without permission or Bluetooth. */
    @SuppressLint("MissingPermission")
    fun pairedDevices(context: Context): List<Device> {
        if (!hasPermission(context)) return emptyList()
        val a = adapter(context) ?: return emptyList()
        return runCatching {
            a.bondedDevices.orEmpty().map { d -> Device(d.name?.takeIf { it.isNotBlank() } ?: d.address, d.address) }
        }.getOrDefault(emptyList()).sortedBy { it.name.lowercase() }
    }

    /**
     * Addresses connected for calls or media audio, which a car head unit uses. Calls [onResult]
     * once, on the main thread, or never if Bluetooth does not answer.
     */
    @SuppressLint("MissingPermission")
    fun connectedDevices(context: Context, onResult: (Set<String>) -> Unit) {
        val a = adapter(context)
        if (!hasPermission(context) || a == null || !runCatching { a.isEnabled }.getOrDefault(false)) {
            onResult(emptySet())
            return
        }
        val which = intArrayOf(BluetoothProfile.HEADSET, BluetoothProfile.A2DP)
        val found = mutableSetOf<String>()
        var pending = which.size
        val done = {
            pending -= 1
            if (pending == 0) onResult(found)
        }
        which.forEach { profileId ->
            val asked = runCatching {
                a.getProfileProxy(context.applicationContext, object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                        runCatching { proxy.connectedDevices.forEach { found += it.address } }
                        runCatching { a.closeProfileProxy(profile, proxy) }
                        done()
                    }

                    override fun onServiceDisconnected(profile: Int) = Unit
                }, profileId)
            }.getOrDefault(false)
            if (!asked) done()
        }
    }

    /** Address of the device in an ACTION_ACL_CONNECTED broadcast. */
    fun deviceAddress(intent: Intent): String? =
        IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)?.address
}
