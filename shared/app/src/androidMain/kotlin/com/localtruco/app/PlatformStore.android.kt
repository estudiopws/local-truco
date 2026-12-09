package com.localtruco.app

import android.content.Context
import android.content.SharedPreferences
import com.localtruco.transport.lan.LanTransportAndroid

actual object PlatformStore {
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences("localtruco", Context.MODE_PRIVATE)
    }

    private fun requirePrefs() = checkNotNull(prefs) { "Call initAndroid(context) at startup" }
    actual fun get(key: String): String? = requirePrefs().getString(key, null)
    actual fun put(key: String, value: String) { requirePrefs().edit().putString(key, value).apply() }
}

/** Call once from MainActivity.onCreate before App(). */
fun initAndroid(context: Context) {
    PlatformStore.init(context)
    LanTransportAndroid.init(context.applicationContext)
}
