package com.localtruco.app

import java.util.prefs.Preferences

actual object PlatformStore {
    // TRUCO_PROFILE lets several desktop windows run as different players on one machine.
    private val prefs: Preferences = Preferences.userRoot()
        .node("com/localtruco/" + (System.getenv("TRUCO_PROFILE") ?: "default"))
    actual fun get(key: String): String? = prefs.get(key, null)
    actual fun put(key: String, value: String) { prefs.put(key, value); prefs.flush() }
}
