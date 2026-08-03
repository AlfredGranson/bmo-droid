package com.bmodroid.frontscreen

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager

/**
 * What the current device can do, for graying out features it does not support.
 *
 * The cover display itself is hidden from apps by `DisplayManager` (until Motorola CLI
 * access is granted), so its presence cannot be read directly. Instead we use the
 * hinge-angle sensor as a portable proxy: flip and book foldables — the devices that have
 * a second (cover) display — expose it, while slab phones do not.
 */
object DeviceCapabilities {

    fun hasCoverDisplay(context: Context): Boolean {
        val sensors = context.getSystemService(SensorManager::class.java) ?: return false
        return sensors.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE) != null
    }
}
