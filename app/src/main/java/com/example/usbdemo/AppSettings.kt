package com.example.usbdemo

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/** Small wrapper around the app's SharedPreferences. */
class AppSettings(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Whether the trampoline should also open [MainActivity] when the demo device is attached. */
    var launchMainOnAttach: Boolean
        get() = prefs.getBoolean(KEY_LAUNCH_MAIN_ON_ATTACH, false)
        set(value) = prefs.edit { putBoolean(KEY_LAUNCH_MAIN_ON_ATTACH, value) }

    /** Emits the current value of [launchMainOnAttach] and every later change. */
    fun launchMainOnAttachFlow(): Flow<Boolean> = callbackFlow {
        // SharedPreferences only keeps a weak reference to its listeners. This local val is
        // captured by awaitClose below, so it stays strongly reachable while the flow is collected.
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            // key == null means the preferences were cleared (API 30+).
            if (key == null || key == KEY_LAUNCH_MAIN_ON_ATTACH) {
                trySend(launchMainOnAttach)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        send(launchMainOnAttach)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    private companion object {
        const val PREFS_NAME = "usb_demo_settings"
        const val KEY_LAUNCH_MAIN_ON_ATTACH = "launch_main_on_attach"
    }
}
