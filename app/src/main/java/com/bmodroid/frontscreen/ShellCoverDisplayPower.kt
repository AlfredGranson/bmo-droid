package com.bmodroid.frontscreen

import android.os.IBinder
import android.os.Parcel

/**
 * Drives the cover display's power by talking to the power service directly.
 *
 * Only works from a process running as shell (uid 2000): both calls enforce
 * `android.permission.DEVICE_POWER`, which shell holds and apps cannot. From the app's
 * own uid every call here fails, which is why this runs inside
 * [com.bmodroid.shell.WakeServer].
 *
 * Raw binder transactions rather than a generated stub: `wakeUpPowerGroup` is a
 * Motorola addition absent from AOSP, so a bundled `IPowerManager.aidl` would encode a
 * method ordering valid on this firmware alone. Both codes were read off this device's
 * decompiled `IPowerManager$Stub`.
 */
object ShellCoverDisplayPower : CoverDisplayPower {

    override fun wake(uptimeMillis: Long): PowerOutcome = transact(
        code = TRANSACTION_WAKE_UP_POWER_GROUP,
    ) { data ->
        data.writeInt(PowerConstants.COVER_GROUP_ID)
        data.writeLong(uptimeMillis)
        data.writeInt(PowerConstants.WAKE_REASON_APPLICATION)
        data.writeString(DETAILS)
        // Must be a package owned by the calling uid or appops rejects the call.
        data.writeString(SHELL_PACKAGE)
    }

    override fun sleep(uptimeMillis: Long): PowerOutcome = transact(
        code = TRANSACTION_GO_TO_SLEEP_WITH_DISPLAY_ID,
    ) { data ->
        // Takes a display id, not a group id - do not confuse the two, or this powers
        // down the main screen.
        data.writeInt(PowerConstants.COVER_DISPLAY_ID)
        data.writeLong(uptimeMillis)
        data.writeInt(PowerConstants.SLEEP_REASON_APPLICATION)
        data.writeInt(0)
    }

    private inline fun transact(code: Int, writeArgs: (Parcel) -> Unit): PowerOutcome {
        val service = powerService() ?: return PowerOutcome.ServiceUnavailable

        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(POWER_DESCRIPTOR)
            writeArgs(data)
            service.transact(code, data, reply, 0)
            reply.readException()
            PowerOutcome.Success
        } catch (t: Throwable) {
            PowerOutcome.Failed(t.message ?: t.javaClass.simpleName)
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    /** `ServiceManager` is hidden API, but this process is not a regular app so it is reachable. */
    private fun powerService(): IBinder? = try {
        Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java)
            .invoke(null, POWER_SERVICE) as? IBinder
    } catch (t: Throwable) {
        null
    }

    private const val POWER_SERVICE = "power"
    private const val POWER_DESCRIPTOR = "android.os.IPowerManager"
    private const val SHELL_PACKAGE = "com.android.shell"
    private const val DETAILS = "bmodroid"

    private const val TRANSACTION_WAKE_UP_POWER_GROUP = 13
    private const val TRANSACTION_GO_TO_SLEEP_WITH_DISPLAY_ID = 15
}
