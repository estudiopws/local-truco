package com.localtruco.app

/** Tiny persistent key-value store for app settings (player id, name...). */
expect object PlatformStore {
    fun get(key: String): String?
    fun put(key: String, value: String)
}
