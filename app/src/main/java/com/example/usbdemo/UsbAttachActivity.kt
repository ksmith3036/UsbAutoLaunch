package com.example.usbdemo

import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat

/**
 * Invisible trampoline started by the system when the device in usb_device_filter.xml is
 * attached. It always starts [UsbService], optionally opens [MainActivity], and finishes at once.
 */
class UsbAttachActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handle(intent)
        finish()
    }

    private fun handle(intent: Intent?) {
        Log.d(TAG, "onCreate action=${intent?.action}")
        if (intent?.action != UsbManager.ACTION_USB_DEVICE_ATTACHED) return
        val device = IntentCompat.getParcelableExtra(
            intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java
        )
        if (device == null) {
            Log.w(TAG, "No UsbDevice in intent")
            return
        }
        Log.d(
            TAG,
            "Attached ${device.deviceName} VID=0x%04X PID=0x%04X"
                .format(device.vendorId, device.productId)
        )

        // 1. Always start the foreground service. This activity is in the foreground right now,
        //    so starting a foreground service is allowed on Android 12+.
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
