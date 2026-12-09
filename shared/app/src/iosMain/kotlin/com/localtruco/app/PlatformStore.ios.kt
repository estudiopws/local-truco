package com.localtruco.app

import platform.Foundation.NSUserDefaults

actual object PlatformStore {
    private val defaults get() = NSUserDefaults.standardUserDefaults
    actual fun get(key: String): String? = defaults.stringForKey("localtruco.$key")
    actual fun put(key: String, value: String) = defaults.setObject(value, forKey = "localtruco.$key")
}
