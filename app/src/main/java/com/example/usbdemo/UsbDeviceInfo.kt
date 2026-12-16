package com.example.usbdemo

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager

/** VID/PID of the demo device; must match res/xml/usb_device_filter.xml. */
const val DEMO_VENDOR_ID = 0x0CF2
const val DEMO_PRODUCT_ID = 0x6225

/** UI model for one connected USB device. */
data class UsbDeviceInfo(
    val deviceName: String,
    val vendorId: Int,
    val productId: Int,
    val manufacturer: String?,
    val product: String?,
    val hasPermission: Boolean,
    val matchesFilter: Boolean, // vid == 0x0CF2 && pid == 0x6225
)

fun UsbDevice.toInfo(usbManager: UsbManager): UsbDeviceInfo = UsbDeviceInfo(
    deviceName = deviceName,
    vendorId = vendorId,
    productId = productId,
    // On API 29+ these throw SecurityException when the app has no permission for the device.
    manufacturer = runCatching { manufacturerName }.getOrNull(),
    product = runCatching { productName }.getOrNull(),
    hasPermission = usbManager.hasPermission(this),
    matchesFilter = vendorId == DEMO_VENDOR_ID && productId == DEMO_PRODUCT_ID,
)
