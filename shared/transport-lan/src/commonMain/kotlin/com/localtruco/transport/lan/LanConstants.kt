package com.localtruco.transport.lan

import com.localtruco.session.transport.Transport

object LanConstants {
    /** DNS-SD service type. Must match `NSBonjourServices` in the iOS Info.plist. */
    const val SERVICE_TYPE = "_localtruco._tcp"

    /** Default mDNS domain. */
    const val SERVICE_DOMAIN = "local."

    /** Largest message (payload, without the 4-byte header) accepted or sent over a connection. */
    const val MAX_MESSAGE_SIZE: Int = 1 shl 20

    /** Bonjour instance names are limited to 63 UTF-8 bytes. */
    const val MAX_INSTANCE_NAME_BYTES = 63

    /** How long a client waits for a TCP connection to be established. */
    const val CONNECT_TIMEOUT_MILLIS = 8_000L
}

/**
 * Creates the platform's Wi-Fi LAN transport (DNS-SD discovery + TCP).
 *
 * On Android, call `LanTransportAndroid.init(context)` once at startup before using it.
 */
expect fun createLanTransport(): Transport
