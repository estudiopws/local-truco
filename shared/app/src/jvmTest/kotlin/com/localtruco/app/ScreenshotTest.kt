package com.localtruco.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.localtruco.app.ui.JoinScreen
import com.localtruco.app.ui.MatchScreen
import com.localtruco.engine.PlayerId
import com.localtruco.games.truco.TrucoGame
import com.localtruco.session.DefaultMatchSessions
import com.localtruco.session.MatchPhase
import com.localtruco.session.PlayerInfo
import com.localtruco.session.transport.InMemoryNetwork
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test

/**
 * Dev aid: renders screens offscreen to PNGs in build/screenshots (no assertions).
 * Run with `./gradlew :shared:app:jvmTest --tests '*ScreenshotTest*'`.
 */
@OptIn(DelicateCoroutinesApi::class, ExperimentalCoroutinesApi::class)
class ScreenshotTest {
    /** [realtime] waits ~16ms per frame so real sessions (heartbeats, connects) can progress. */
    private fun shot(
        name: String,
        frames: Int = 120,
        realtime: Boolean = false,
        landscape: Boolean = false,
        content: @Composable () -> Unit,
    ) {
        val (w, h) = if (landscape) 932 to 430 else 430 to 932
        val dir = File("build/screenshots").apply { mkdirs() }
        // Everything (composition, effects, delays, rendering) on ONE thread, to avoid a lock-order
        // deadlock between the scene's flush dispatcher and kotlinx DefaultExecutor.
        val ctx = newSingleThreadContext("shot")
        try {
            runBlocking(ctx) {
                val scene = ImageComposeScene(w * 2, h * 2, Density(2f), coroutineContext = ctx, content = content)
                var t = 0L
                repeat(frames) { scene.render(t); t += 16_666_667L; if (realtime) delay(16) else yield() }
                val img = scene.render(t)
                File(dir, "$name.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
                scene.close()
            }
        } finally {
            ctx.close()
        }
    }

    @Test fun home() = shot("home") { App() }
    @Test fun preview4() = shot("preview4") { App(devStart = "preview:4") }
    @Test fun preview6() = shot("preview6") { App(devStart = "preview:6") }
    @Test fun preview2() = shot("preview2") { App(devStart = "preview:2") }
    @Test fun setup() = shot("setup") { App(devStart = "setup") }
    @Test fun settings() = shot("settings") { App(devStart = "settings") }

    @Test fun joinEmpty() {
        val net = InMemoryNetwork()
        shot("join-empty") {
            val app = remember { AppState() }
            AppTheme(app) { JoinScreen(app, net.transport("guest")) }
        }
    }

    @Test fun joinRooms() {
        val net = InMemoryNetwork()
        shot("join-rooms", frames = 60, realtime = true) {
            val app = remember { AppState() }
            val scope = rememberCoroutineScope()
            remember { DefaultMatchSessions.host(TrucoGame, net.transport("h"), PlayerInfo(PlayerId("ana"), "Ana"), "Mesa de Ana", scope) }
            AppTheme(app) { JoinScreen(app, net.transport("guest")) }
        }
    }

    /** Host + one guest in the lobby; renders the [guestView] side or the host side. */
    private fun lobby(name: String, guestView: Boolean, landscape: Boolean = false) {
        val net = InMemoryNetwork()
        shot(name, frames = 90, realtime = true, landscape = landscape) {
            val app = remember { AppState().apply { playerName = if (guestView) "Beto" else "Ana" } }
            val scope = rememberCoroutineScope()
            val host = remember {
                DefaultMatchSessions.host(TrucoGame, net.transport("h"), PlayerInfo(PlayerId("ana"), "Ana"), "Mesa de Ana", scope)
            }
            var guest by remember { mutableStateOf<TrucoMatchHandle?>(null) }
            LaunchedEffect(Unit) {
                val t = net.transport("g")
                val room = t.discover().first { it.isNotEmpty() }.first()
                val g = DefaultMatchSessions.join(TrucoGame, t, room, PlayerInfo(PlayerId("beto"), "Beto"), false, scope)
                g.state.first { it.phase == MatchPhase.LOBBY }
                runCatching { host.takeSeat(0) }
                runCatching { g.takeSeat(1) }
                guest = g
            }
            AppTheme(app) {
                val shown = if (guestView) guest else host
                if (shown != null) MatchScreen(app, shown)
            }
        }
    }

    @Test fun lobbyHost() = lobby("lobby-host", guestView = false)
    @Test fun lobbyGuest() = lobby("lobby-guest", guestView = true)

    // Landscape (phone on its side): layouts switch to side-by-side / side-panel variants.
    @Test fun homeLandscape() = shot("land-home", landscape = true) { App() }
    @Test fun setupLandscape() = shot("land-setup", landscape = true) { App(devStart = "setup") }
    @Test fun preview4Landscape() = shot("land-preview4", landscape = true) { App(devStart = "preview:4") }
    @Test fun preview6Landscape() = shot("land-preview6", landscape = true) { App(devStart = "preview:6") }
    @Test fun lobbyHostLandscape() = lobby("land-lobby-host", guestView = false, landscape = true)
}
