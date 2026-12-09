package com.localtruco.app

import com.localtruco.engine.PlayerId
import com.localtruco.session.DefaultMatchSessions
import com.localtruco.session.MatchSessions
import com.localtruco.session.transport.Transport
import com.localtruco.transport.lan.createLanTransport
import kotlin.random.Random

/**
 * The ONE place where the UI is wired to concrete session/transport implementations.
 * Everything else in the app codes against the interfaces in shared/session.
 *
 */
object AppServices {

    val sessions: MatchSessions? = DefaultMatchSessions

    /**
     * Wi-Fi LAN transport (Bonjour/NSD + TCP), shared by every host/join attempt.
     * On Android, MainActivity initializes LanTransportAndroid (via initAndroid) before first use.
     */
    private val lanTransport: Transport by lazy { createLanTransport() }

    fun createTransport(): Transport? = lanTransport

    /** True when network play is wired. */
    val networkAvailable: Boolean get() = sessions != null

    /** Stable per-install player id, persisted so rejoin works across app restarts. */
    val localPlayerId: PlayerId by lazy {
        val stored = PlatformStore.get(KEY_PLAYER_ID)
        PlayerId(stored ?: randomId().also { PlatformStore.put(KEY_PLAYER_ID, it) })
    }

    private const val KEY_PLAYER_ID = "playerId"

    fun randomId(): String {
        val chars = "abcdefghijklmnopqrstuvwxyz0123456789"
        return (1..12).map { chars[Random.nextInt(chars.length)] }.joinToString("")
    }
}
