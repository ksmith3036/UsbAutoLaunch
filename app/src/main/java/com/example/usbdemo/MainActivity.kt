package com.example.usbdemo

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.usbdemo.ui.theme.UsbDemoTheme

class MainActivity : ComponentActivity() {

    private lateinit var usbManager: UsbManager
    private lateinit var settings: AppSettings

    private var devices by mutableStateOf<List<UsbDeviceInfo>>(emptyList())

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Log.d(TAG, "Broadcast ${intent.action}")
            refreshDevices()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        usbManager = getSystemService(UsbManager::class.java)
        settings = AppSettings(this)
        Log.d(TAG, "onCreate action=${intent?.action}")

        setContent {
            UsbDemoTheme {
                RequestNotificationPermissionOnce()

                val launchFlow = remember { settings.launchMainOnAttachFlow() }
                val launchOnAttach by launchFlow.collectAsStateWithLifecycle(
                    initialValue = settings.launchMainOnAttach
                )
                val serviceRunning by UsbService.running.collectAsStateWithLifecycle()

                MainScreen(
                    devices = devices,
                    launchOnAttach = launchOnAttach,
                    onLaunchOnAttachChange = { settings.launchMainOnAttach = it },
                    serviceRunning = serviceRunning,
                    onStopService = ::stopUsbService,
                    onRefresh = ::refreshDevices,
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        // Both actions are protected system broadcasts, so a non-exported receiver still gets them.
        ContextCompat.registerReceiver(this, usbReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onResume() {
        super.onResume()
        refreshDevices()
    }

    override fun onStop() {
        unregisterReceiver(usbReceiver)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        Log.d(TAG, "onNewIntent action=${intent.action}")
        refreshDevices()
    }

    private fun refreshDevices() {
        devices = usbManager.deviceList.values
            .map { it.toInfo(usbManager) }
            .sortedWith(compareByDescending<UsbDeviceInfo> { it.matchesFilter }.thenBy { it.deviceName })
        Log.d(TAG, "Devices: ${devices.size}")
    }

    private fun stopUsbService() {
        startService(Intent(this, UsbService::class.java).setAction(UsbService.ACTION_STOP))
    }

    private companion object {
        const val TAG = "MainActivity"
    }
}

/** Asks for POST_NOTIFICATIONS once per screen (API 33+); without it the service notification is hidden. */
@Composable
private fun RequestNotificationPermissionOnce() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted && !asked) {
            asked = true
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    devices: List<UsbDeviceInfo>,
    launchOnAttach: Boolean,
    onLaunchOnAttachChange: (Boolean) -> Unit,
    serviceRunning: Boolean,
    onStopService: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.title_usb_demo)) },
                actions = {
                    IconButton(onClick = onRefresh) {
                        Icon(
                            painter = painterResource(R.drawable.ic_refresh),
                            contentDescription = stringResource(R.string.action_refresh),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { SettingsCard(launchOnAttach, onLaunchOnAttachChange) }
            item { ServiceStatusRow(serviceRunning, onStopService) }
            item {
                Text(
                    text = stringResource(R.string.devices_header, devices.size),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            if (devices.isEmpty()) {
                item { EmptyState() }
            } else {
                items(devices, key = { it.deviceName }) { DeviceCard(it) }
            }
        }
    }
}

@Composable
private fun SettingsCard(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.setting_launch_on_attach),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                Switch(checked = checked, onCheckedChange = onCheckedChange)
            }
            Text(
                text = stringResource(R.string.setting_launch_on_attach_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun ServiceStatusRow(running: Boolean, onStop: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(
                R.string.service_status,
                stringResource(if (running) R.string.service_running else R.string.service_stopped),
            ),
            style = MaterialTheme.typography.bodyLarge,
            color = if (running) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        if (running) {
            OutlinedButton(onClick = onStop) { Text(stringResource(R.string.action_stop_service)) }
        }
    }
}

@Composable
private fun DeviceCard(info: UsbDeviceInfo) {
    val colors = if (info.matchesFilter) {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    } else {
        CardDefaults.cardColors()
    }
    Card(modifier = Modifier.fillMaxWidth(), colors = colors) {
        Row(Modifier.padding(16.dp)) {
            Icon(
                painter = painterResource(R.drawable.ic_usb),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = info.product ?: stringResource(R.string.device_unknown),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (info.matchesFilter) {
                        Spacer(Modifier.width(8.dp))
                        DemoChip()
                    }
                }
                Text(
                    text = info.manufacturer ?: stringResource(R.string.device_unknown_manufacturer),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = stringResource(R.string.device_ids, info.vendorId, info.productId),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = info.deviceName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(
                        if (info.hasPermission) R.string.device_permission_granted
                        else R.string.device_permission_missing
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (info.hasPermission) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun DemoChip() {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
    ) {
        Text(
            text = stringResource(R.string.chip_demo_device),
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun EmptyState() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.empty_title),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = stringResource(R.string.empty_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

private val previewDevices = listOf(
    UsbDeviceInfo(
        deviceName = "/dev/bus/usb/001/002",
        vendorId = DEMO_VENDOR_ID,
        productId = DEMO_PRODUCT_ID,
        manufacturer = "Example Corp",
        product = "Demo Gadget",
        hasPermission = true,
        matchesFilter = true,
    ),
    UsbDeviceInfo(
        deviceName = "/dev/bus/usb/001/003",
        vendorId = 0x0781,
        productId = 0x5581,
        manufacturer = null,
        product = null,
        hasPermission = false,
        matchesFilter = false,
    ),
)

@Preview(showBackground = true)
@Composable
private fun MainScreenPreview() {
    UsbDemoTheme(dynamicColor = false) {
        MainScreen(
            devices = previewDevices,
            launchOnAttach = true,
            onLaunchOnAttachChange = {},
            serviceRunning = true,
            onStopService = {},
            onRefresh = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun MainScreenEmptyPreview() {
    UsbDemoTheme(dynamicColor = false) {
        MainScreen(
            devices = emptyList(),
            launchOnAttach = false,
            onLaunchOnAttachChange = {},
            serviceRunning = false,
            onStopService = {},
            onRefresh = {},
        )
    }
}
