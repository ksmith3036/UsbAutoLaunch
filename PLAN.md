# Plan: USB auto-launch demo app (trampoline activity + foreground service + Compose UI)

## Goal

Build a small Android demo app that shows how to handle a USB device being attached:

1. A `device_filter` matches one specific USB device (VID `0x1234`, PID `0x5678`).
2. When the device is connected, Android launches an **invisible trampoline activity** (not the launcher activity).
3. The trampoline:
   - always starts a **foreground service** that owns the USB device, and
   - starts the **main activity** too, but only if the user turned that on in the app (stored in SharedPreferences),
   - then finishes right away without showing any UI.
4. The **main activity** (Jetpack Compose) lists the connected USB devices and has a switch for "Open app when the USB device is connected".

## Project setup

- New Android Studio-style project, Gradle Kotlin DSL (`build.gradle.kts`) with a version catalog (`gradle/libs.versions.toml`).
- Use current stable AGP, Kotlin, the Compose BOM and the Kotlin Compose compiler plugin (`org.jetbrains.kotlin.plugin.compose`).
- `applicationId` / namespace: `com.example.usbdemo`
- `minSdk = 26`, `compileSdk` / `targetSdk` = latest stable.
- Dependencies: `androidx.core:core-ktx`, `androidx.activity:activity-compose`, Compose BOM (`ui`, `material3`, `ui-tooling-preview`, debug `ui-tooling`), `androidx.lifecycle:lifecycle-runtime-compose`.
- Single module `app`. Make sure `./gradlew assembleDebug` works.

## Files to create

```
app/src/main/
├── AndroidManifest.xml
├── java/com/example/usbdemo/
│   ├── MainActivity.kt          // Compose UI
│   ├── UsbAttachActivity.kt     // invisible trampoline
│   ├── UsbService.kt            // foreground service
│   ├── AppSettings.kt           // SharedPreferences wrapper
│   ├── UsbDeviceInfo.kt         // UI model + mapping from UsbDevice
│   └── ui/theme/…               // standard Material3 theme
└── res/
    ├── xml/usb_device_filter.xml
    ├── values/strings.xml
    └── drawable/ic_usb.xml      // simple vector icon for the notification
```

## 1. `res/xml/usb_device_filter.xml`

The attributes must be in **decimal** (0x1234 = 4660, 0x5678 = 22136):

```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <!-- VID 0x1234, PID 0x5678 -->
    <usb-device vendor-id="4660" product-id="22136" />
</resources>
```

## 2. `AndroidManifest.xml`

```xml
<uses-feature android:name="android.hardware.usb.host" android:required="false" />

<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />

<application ...>

    <!-- Launcher / main UI -->
    <activity
        android:name=".MainActivity"
        android:exported="true"
        android:launchMode="singleTop">
        <intent-filter>
            <action android:name="android.intent.action.MAIN" />
            <category android:name="android.intent.category.LAUNCHER" />
        </intent-filter>
    </activity>

    <!-- Invisible USB trampoline -->
    <activity
        android:name=".UsbAttachActivity"
        android:exported="true"
        android:theme="@android:style/Theme.Translucent.NoTitleBar"
        android:excludeFromRecents="true"
        android:noHistory="true"
        android:taskAffinity=""
        android:launchMode="singleInstance">
        <intent-filter>
            <action android:name="android.hardware.usb.action.USB_DEVICE_ATTACHED" />
        </intent-filter>
        <meta-data
            android:name="android.hardware.usb.action.USB_DEVICE_ATTACHED"
            android:resource="@xml/usb_device_filter" />
    </activity>

    <service
        android:name=".UsbService"
        android:exported="false"
        android:foregroundServiceType="connectedDevice" />
</application>
```

## 3. `AppSettings.kt`

- A small wrapper around `context.getSharedPreferences("usb_demo_settings", MODE_PRIVATE)`.
- Key `launch_main_on_attach` (Boolean, default `false`).
- API:
  - `var launchMainOnAttach: Boolean` (get/set with `edit { putBoolean(...) }` from core-ktx)
  - `fun launchMainOnAttachFlow(): Flow<Boolean>` built with `callbackFlow` and an `OnSharedPreferenceChangeListener`, so the Compose UI stays in sync. Keep a strong reference to the listener while the flow is collected.

## 4. `UsbAttachActivity.kt` (trampoline)

```kotlin
class UsbAttachActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handle(intent)
        finish()
    }

    private fun handle(intent: Intent?) {
        if (intent?.action != UsbManager.ACTION_USB_DEVICE_ATTACHED) return
        val device = IntentCompat.getParcelableExtra(
            intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java
        ) ?: return

        // 1. Always start the foreground service
        val svc = Intent(this, UsbService::class.java)
            .setAction(UsbService.ACTION_DEVICE_ATTACHED)
            .putExtra(UsbManager.EXTRA_DEVICE, device)
        ContextCompat.startForegroundService(this, svc)

        // 2. Optionally start the main UI
        if (AppSettings(this).launchMainOnAttach) {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(UsbManager.EXTRA_DEVICE, device)
            )
        }
    }
}
```

Notes:
- Start the service from `onCreate()`. The activity is in the foreground at that point, so starting a foreground service is allowed on Android 12+.
- `FLAG_ACTIVITY_NEW_TASK` is needed because the trampoline runs in its own task (`taskAffinity=""`).
- Add log lines (`Log.d(TAG, ...)`) for the action, the device, and the preference value.

## 5. `UsbService.kt` (foreground service)

- Constants: `ACTION_DEVICE_ATTACHED`, `ACTION_STOP`, `CHANNEL_ID = "usb_service"`, `NOTIFICATION_ID = 1`.
- `onCreate()`: create the notification channel (low importance) and register a receiver for `UsbManager.ACTION_USB_DEVICE_DETACHED` with `ContextCompat.registerReceiver(..., ContextCompat.RECEIVER_NOT_EXPORTED)`.
- `onStartCommand()`:
  - Call `ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)` **right away**, before doing anything else.
  - On `ACTION_STOP`: close the connection, `stopForeground(STOP_FOREGROUND_REMOVE)`, `stopSelf()`.
  - On `ACTION_DEVICE_ATTACHED`: read the `UsbDevice`. If `usbManager.hasPermission(device)`, call `usbManager.openDevice(device)` and keep the `UsbDeviceConnection`. Log the device name, VID/PID in hex, and the interface count. (Demo only: no real I/O. Leave a `// TODO: talk to the device here` marker.)
  - Return `START_NOT_STICKY`.
- When the detach receiver fires for the same device (compare `deviceName`): close the connection and stop the service.
- Notification: title "USB device connected", text `"VID 0x%04X  PID 0x%04X"`, small icon `ic_usb`, `setOngoing(true)`, a content intent that opens `MainActivity`, and a "Stop" action that sends `ACTION_STOP` to the service.
- `onDestroy()`: unregister the receiver and close the connection.
- Expose a simple `StateFlow<Boolean>` in a companion object (e.g. `UsbService.running`) so the UI can show whether the service is running.

Android 14+ caveat: the `connectedDevice` type needs the app to have USB permission for the device (or one of the other prerequisites). When launched through the trampoline, that permission was granted by the device filter. Wrap `startForeground` in `try/catch` for `SecurityException` / `ForegroundServiceStartNotAllowedException`: log it and `stopSelf()` instead of crashing.

## 6. `UsbDeviceInfo.kt`

```kotlin
data class UsbDeviceInfo(
    val deviceName: String,
    val vendorId: Int,
    val productId: Int,
    val manufacturer: String?,
    val product: String?,
    val hasPermission: Boolean,
    val matchesFilter: Boolean, // vid == 0x1234 && pid == 0x5678
)
```

- Map from `UsbDevice`. `manufacturerName` / `productName` can throw `SecurityException` without permission (API 29+), so wrap them in `runCatching { }.getOrNull()`.

## 7. `MainActivity.kt` (Compose)

- `enableEdgeToEdge()`, `setContent { UsbDemoTheme { MainScreen(...) } }`.
- On API 33+, request `POST_NOTIFICATIONS` once with `rememberLauncherForActivityResult(RequestPermission())`. Otherwise the service notification is hidden (the service still runs).
- **Device list state:** `mutableStateOf<List<UsbDeviceInfo>>` loaded from `usbManager.deviceList.values`. Refresh it:
  - in `onResume`,
  - from a receiver for `ACTION_USB_DEVICE_ATTACHED` and `ACTION_USB_DEVICE_DETACHED`, registered in `onStart` and unregistered in `onStop` (or with a `DisposableEffect` in Compose),
  - in `onNewIntent` (called when the trampoline brings the activity forward, since it's `singleTop`).
- **UI layout** (Material3 `Scaffold` + `TopAppBar` "USB Demo"):
  1. A settings card with a `Switch` labeled "Open app when USB device is connected" and a short explanation underneath. It is bound to `AppSettings.launchMainOnAttachFlow()` via `collectAsStateWithLifecycle`, and `onCheckedChange` writes to `AppSettings`.
  2. A status row: "Service: running / stopped" (from `UsbService.running`) plus a "Stop service" button when it's running.
  3. A "Connected USB devices (n)" header plus a `LazyColumn` of cards. Each card shows the product name (or "Unknown device"), the manufacturer, `VID 0x1234 · PID 0x5678` in hex, `deviceName`, a permission indicator, and a highlight chip "Demo device" when `matchesFilter`.
  4. An empty state: "No USB devices connected" with the hint "Needs a USB host (OTG) capable phone".
  5. A "Refresh" icon button in the top bar.
- Add `@Preview`s for the screen with fake data.

## 8. Strings

Put user-facing text in `res/values/strings.xml`.

## Acceptance criteria

- [ ] `./gradlew assembleDebug` succeeds without warnings about a missing foreground service type.
- [ ] The device filter contains exactly VID 4660 (0x1234) / PID 22136 (0x5678).
- [ ] Plugging in a matching device shows Android's "Open USB Demo …?" prompt. On accept:
  - with the switch **off**: no UI appears, the service notification shows, and the service holds the device connection;
  - with the switch **on**: the same, plus `MainActivity` opens and lists the device.
- [ ] The switch state survives app restarts (SharedPreferences).
- [ ] Unplugging stops the service and removes the notification. The main list updates live.
- [ ] The trampoline never appears in Recents and never flashes visible UI.
- [ ] Opening the app from the launcher just shows `MainActivity`; it never starts the service by itself.

## Testing tips (put these in the README)

- The phone's USB port is busy with the device, so use **wireless ADB** (`adb pair` / `adb connect`) for logcat: `adb logcat -s UsbAttachActivity UsbService MainActivity`.
- If you don't have hardware with VID 0x1234 / PID 0x5678, temporarily add a second `<usb-device>` entry for a device you own (e.g. a USB flash drive or keyboard, VID/PID shown in the app's list) to test the flow. Remove it afterwards.
- To reset "Always open this app" defaults: Settings → Apps → USB Demo → Open by default → Clear defaults.

## Deliverables

- The complete buildable project.
- A `README.md` explaining the architecture (filter → trampoline → service and optional main activity) and the testing tips above.
