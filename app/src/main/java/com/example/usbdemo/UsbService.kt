package com.example.usbdemo

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Foreground service (type connectedDevice) that owns the demo USB device while it is attached.
 * Started only by [UsbAttachActivity]; stops itself when the device is detached.
 */
class UsbService : Service() {

    private lateinit var usbManager: UsbManager
    private var device: UsbDevice? = null
    private var connection: UsbDeviceConnection? = null

    private val detachReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != UsbManager.ACTION_USB_DEVICE_DETACHED) return
            val detached = IntentCompat.getParcelableExtra(
                intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java
            )
            Log.d(TAG, "Detached ${detached?.deviceName}")
            if (detached != null && detached.deviceName == device?.deviceName) {
                stopService()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "onCreate")
        usbManager = getSystemService(UsbManager::class.java)
        createNotificationChannel()
        ContextCompat.registerReceiver(
            this,
            detachReceiver,
            IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "onStartCommand action=${intent?.action}")

        if (intent?.action == ACTION_STOP) {
            stopService()
            return START_NOT_STICKY
        }

        val newDevice = intent?.let {
            IntentCompat.getParcelableExtra(it, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        }

        // Go foreground right away: the service was started with startForegroundService().
        if (!goForeground(newDevice)) return START_NOT_STICKY

        if (intent?.action == ACTION_DEVICE_ATTACHED && newDevice != null) {
            openDevice(newDevice)
        } else {
            Log.w(TAG, "Nothing to do for $intent")
            if (connection == null) stopService()
        }
        return START_NOT_STICKY
    }

    // ServiceCompat drops the type below API 29, so the inlined constant is safe on API 26-28.
    @SuppressLint("InlinedApi")
    private fun goForeground(device: UsbDevice?): Boolean {
        return try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildNotification(device),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
            _running.value = true
            true
        } catch (e: SecurityException) {
            // Android 14+: connectedDevice prerequisites not met (e.g. no USB permission).
            Log.e(TAG, "startForeground not permitted", e)
            stopSelf()
            false
        } catch (e: IllegalStateException) {
            // ForegroundServiceStartNotAllowedException (API 31+) extends IllegalStateException.
            Log.e(TAG, "startForeground not allowed", e)
            stopSelf()
            false
        }
    }

    private fun openDevice(newDevice: UsbDevice) {
        if (device?.deviceName != newDevice.deviceName) closeConnection()
        device = newDevice
        Log.d(
            TAG,
            "Device ${newDevice.deviceName} VID=0x%04X PID=0x%04X interfaces=%d"
                .format(newDevice.vendorId, newDevice.productId, newDevice.interfaceCount)
        )
        if (connection != null) return
        if (!usbManager.hasPermission(newDevice)) {
            Log.w(TAG, "No permission for ${newDevice.deviceName}")
            return
        }
        connection = usbManager.openDevice(newDevice)
        Log.d(TAG, "openDevice -> ${if (connection != null) "connected" else "failed"}")
        // TODO: talk to the device here
    }

    private fun closeConnection() {
        connection?.close()
        connection = null
    }

    private fun stopService() {
        closeConnection()
        device = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        Log.d(TAG, "onDestroy")
        unregisterReceiver(detachReceiver)
        closeConnection()
        _running.value = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply { description = getString(R.string.channel_description) }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(device: UsbDevice?): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, UsbService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_usb)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(
                getString(
                    R.string.notification_text,
                    device?.vendorId ?: 0,
                    device?.productId ?: 0,
                )
            )
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp)
            .addAction(0, getString(R.string.notification_action_stop), stop)
            .build()
    }

    companion object {
        private const val TAG = "UsbService"

        const val ACTION_DEVICE_ATTACHED = "com.example.usbdemo.action.DEVICE_ATTACHED"
        const val ACTION_STOP = "com.example.usbdemo.action.STOP"
        const val CHANNEL_ID = "usb_service"
        const val NOTIFICATION_ID = 1

        private val _running = MutableStateFlow(false)

        /** Whether the service is currently running in the foreground. */
        val running: StateFlow<Boolean> = _running.asStateFlow()
    }
}
