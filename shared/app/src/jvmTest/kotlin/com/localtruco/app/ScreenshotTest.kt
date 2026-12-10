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

    /** An opponent (Ana) sang Truco with cards on the table: the call must not hide under the cards. */
    private fun pendingCall(name: String, landscape: Boolean) = shot(name, landscape = landscape) {
        val app = remember { AppState() }
        val full = com.localtruco.app.preview.PreviewData.view(4).copy(
            pendingCanto = com.localtruco.games.truco.PendingCanto(
                com.localtruco.games.truco.Canto.RETRUCO, com.localtruco.app.preview.PreviewData.pid(1), 1, 0,
            ),
            turn = null,
        )
        val pd = com.localtruco.app.preview.PreviewData
        AppTheme(app) {
            com.localtruco.app.table.TrucoTable(
                input = com.localtruco.app.table.TableInput(
                    view = pd.project(full, 0),
                    perspective = pd.pid(0),
                    legalActions = pd.legalFor(full, 0),
                    players = (0 until 4).associate { pd.pid(it) to com.localtruco.app.table.TablePlayer(pd.pid(it), pd.names[it]) },
                ),
                events = kotlinx.coroutines.flow.emptyFlow(),
                callbacks = com.localtruco.app.table.TableCallbacks(onAction = {}, onExit = {}),
            )
        }
    }

    @Test fun pendingCallPortrait() = pendingCall("call-pending", landscape = false)
    @Test fun pendingCallLandscape() = pendingCall("land-call-pending", landscape = true)
}
