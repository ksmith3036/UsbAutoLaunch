package com.example.usbdemo

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat

/**
 * Invisible trampoline started by the system when a device in usb_device_filter.xml is attached.
 *
 * If the app may not post notifications yet (API 33+), it first asks for POST_NOTIFICATIONS
 * and waits for the answer. Then it always starts [UsbService], optionally opens
 * [MainActivity], and finishes.
 */
class UsbAttachActivity : ComponentActivity() {

    private var device: UsbDevice? = null

    // Must be registered before the activity is started, so it is a property initializer.
    private val requestNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            Log.d(TAG, "POST_NOTIFICATIONS granted=$granted")
            // Start the service either way: without the permission it runs, but its
            // notification is hidden.
            device?.let { startServiceAndUi(it) }
            finish()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.d(TAG, "onCreate action=${intent?.action}")

        val attached = attachedDevice(intent)
        if (attached == null) {
            finish()
            return
        }
        device = attached

        if (needsNotificationPermission()) {
            // On re-creation (e.g. rotation while the dialog is shown) the pending request
            // is still active and its result is delivered to the callback above.
            if (savedInstanceState == null) {
                Log.d(TAG, "Requesting POST_NOTIFICATIONS")
                requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            return
        }

        startServiceAndUi(attached)
        finish()
    }

    private fun attachedDevice(intent: Intent?): UsbDevice? {
        if (intent?.action != UsbManager.ACTION_USB_DEVICE_ATTACHED) return null
        val device = IntentCompat.getParcelableExtra(
            intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java
        )
        if (device == null) {
            Log.w(TAG, "No UsbDevice in intent")
        } else {
            Log.d(
                TAG,
                "Attached ${device.deviceName} VID=0x%04X PID=0x%04X"
                    .format(device.vendorId, device.productId)
            )
        }
        return device
    }

    private fun needsNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED

    private fun startServiceAndUi(device: UsbDevice) {
        // 1. Always start the foreground service. This activity is resumed right now, so
        //    starting a foreground service is allowed on Android 12+.
        val svc = Intent(this, UsbService::class.java)
            .setAction(UsbService.ACTION_DEVICE_ATTACHED)
            .putExtra(UsbManager.EXTRA_DEVICE, device)
        ContextCompat.startForegroundService(this, svc)

        // 2. Optionally start the main UI. NEW_TASK is needed because this activity runs in its
        //    own task (taskAffinity="").
        val launchMain = AppSettings(this).launchMainOnAttach
        Log.d(TAG, "launchMainOnAttach=$launchMain")
        if (launchMain) {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
                    .putExtra(UsbManager.EXTRA_DEVICE, device)
            )
        }
    }

    private companion object {
        const val TAG = "UsbAttachActivity"
    }
}
