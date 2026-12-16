# USB Demo – auto-launch on USB attach

A small Android demo app (`com.example.usbdemo`) that shows how to react when a specific USB
device (VID `0x0CF2`, PID `0x6225`) is plugged into a USB host (OTG) capable phone:

- a **foreground service** always takes ownership of the device, and
- the **main UI** opens too, but only if the user turned that on.

## Architecture

```
 USB device plugged in
        │
        ▼
 res/xml/usb_device_filter.xml        (vendor-id="0x0CF2" product-id="0x6225")
        │  system shows "Open USB Demo …?" and grants USB permission on accept
        ▼
 UsbAttachActivity  (invisible trampoline)
        │  ├─ always:   ContextCompat.startForegroundService(UsbService, ACTION_DEVICE_ATTACHED)
        │  ├─ optional: startActivity(MainActivity)   if AppSettings.launchMainOnAttach
        │  └─ finish()
        ▼
 UsbService  (foreground service, type connectedDevice)
        ├─ startForeground() first thing, with notification + "Stop" action
        ├─ opens the UsbDeviceConnection   (// TODO: talk to the device here)
        └─ stops itself on ACTION_USB_DEVICE_DETACHED for the same device or on "Stop"
```

| File | Role |
|---|---|
| `UsbAttachActivity.kt` | Target of the `USB_DEVICE_ATTACHED` intent filter. Translucent theme, `excludeFromRecents`, `noHistory`, `taskAffinity=""`, `singleTask`: it never shows its own UI and never appears in Recents. If the app may not post notifications yet (Android 13+), it first asks for that permission and waits for the answer before starting the service. Starting the foreground service from `onCreate()` is allowed on Android 12+ because the activity is in the foreground at that moment. |
| `UsbService.kt` | Foreground service of type `connectedDevice`. Creates a low-importance notification channel, calls `ServiceCompat.startForeground` right away (catching `SecurityException` / `ForegroundServiceStartNotAllowedException` and stopping cleanly), holds the device connection, and listens for detach. Exposes `UsbService.running: StateFlow<Boolean>` for the UI. |
| `AppSettings.kt` | SharedPreferences (`usb_demo_settings`) wrapper for `launch_main_on_attach`, plus a `callbackFlow` so Compose updates live. |
| `UsbDeviceInfo.kt` | UI model and `UsbDevice.toInfo()` mapping. `manufacturerName` / `productName` are wrapped in `runCatching`, because they throw without permission on API 29+. |
| `MainActivity.kt` | Compose UI: the "Open app when USB device is connected" switch, the service status with a Stop button, and the live list of connected USB devices (the demo device gets a "Demo device" chip). Refreshes in `onResume`, from an attach/detach receiver, and in `onNewIntent`. Asks for `POST_NOTIFICATIONS` on API 33+. |

Opening the app from the launcher only shows `MainActivity`. It never starts the service.

**Android 14+:** a `connectedDevice` foreground service needs a runtime prerequisite. Here it is the
USB permission for the device, which the system grants when the user accepts the device-filter prompt.

## Build

```
./gradlew assembleDebug
```

The APK ends up in `app/build/outputs/apk/debug/app-debug.apk`. The build uses AGP 9 (built-in
Kotlin), the Kotlin Compose compiler plugin, and compileSdk/targetSdk 37.

## Testing tips

- **Use wireless ADB.** The phone's USB port is busy with the device, so pair and connect over Wi-Fi
  (`adb pair <ip>:<port>`, then `adb connect <ip>:<port>`) and follow the logs:

  ```
  adb logcat -s UsbAttachActivity UsbService MainActivity
  ```

- **No VID 0x0CF2 / PID 0x6225 hardware?** Temporarily add a second `<usb-device>` entry to
  `app/src/main/res/xml/usb_device_filter.xml` for a device you own (a USB flash drive or keyboard, for example).
  Its VID/PID are shown in hex in the app's device list. Use them as-is in the filter (Android accepts
  `0x`-prefixed hex as well as decimal), for example `<usb-device vendor-id="0x0781" product-id="0x5581" />`. Remove it afterwards.
  Note that the "Demo device" chip only marks the real 0x0CF2/0x6225 device.

- **Reset "Always open this app":** Settings → Apps → USB Demo → Open by default → Clear defaults.

## What to check

- Switch **off**: plugging in the device shows no UI. The "USB device connected" notification
  appears, and the service holds the connection.
- Switch **on**: the same, and `MainActivity` also opens and lists the device.
- The switch state survives app restarts.
- Unplugging stops the service, removes the notification, and updates the list live.
- The trampoline never shows up in Recents.
