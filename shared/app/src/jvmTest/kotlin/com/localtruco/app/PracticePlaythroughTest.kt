package com.localtruco.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.localtruco.app.i18n.EsStrings
import com.localtruco.app.i18n.LocalStrings
import com.localtruco.app.practice.PracticeMatch
import com.localtruco.app.theme.TrucoTheme
import com.localtruco.app.ui.PracticeScreen
import com.localtruco.engine.GameOptions
import com.localtruco.games.truco.TrucoAction
import com.localtruco.games.truco.TrucoGame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Plays whole practice games with random legal moves through [PracticeMatch] while the real table
 * renders offscreen, so engine/UI integration problems (exceptions, stuck turns) show up.
 * Saves a few PNGs to build/screenshots/play-*.png.
 */
@OptIn(DelicateCoroutinesApi::class, ExperimentalCoroutinesApi::class)
class PracticePlaythroughTest {
    private fun play(players: Int, seed: Long) {
        val dir = File("build/screenshots").apply { mkdirs() }
        val ctx = newSingleThreadContext("play")
        try {
            runBlocking(ctx) {
                val scope = CoroutineScope(SupervisorJob() + ctx)
                val format = TrucoGame.formats.first { it.playerCount == players }
                val options = GameOptions().with("target", "15")
                val match = PracticeMatch.create(format, options, (1..players).map { "J$it" }, scope, seed)
                val app = AppState()
                val scene = ImageComposeScene(430 * 2, 932 * 2, Density(2f), coroutineContext = ctx) {
                    CompositionLocalProvider(LocalStrings provides EsStrings) {
                        TrucoTheme { PracticeScreen(app, match) }
                    }
                }
                var t = 0L
                suspend fun frames(n: Int) = repeat(n) { scene.render(t); t += 16_666_667L; yield() }
                fun save(name: String) {
                    File(dir, "play-$players-$name.png").writeBytes(scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes)
                }
                frames(60)
                save("start")
                val rnd = Random(seed)
                var steps = 0
                var savedCall = false
                while (match.state.value.view?.finished != true && steps < 3000) {
                    val awaiting = match.awaitingSeats
                    assertTrue(awaiting.isNotEmpty(), "game not finished but nobody is awaited (step $steps)")
                    match.setViewerSeat(awaiting.first())
                    val legal = match.state.value.legalActions
                    assertTrue(legal.isNotEmpty(), "awaited seat has no legal actions (step $steps)")
                    val cards = legal.filterIsInstance<TrucoAction.PlayCard>()
                    val others = legal.filter { it !is TrucoAction.PlayCard && it != TrucoAction.IrseAlMazo }
                    val action = when {
                        cards.isNotEmpty() && (others.isEmpty() || rnd.nextInt(100) < 75) -> cards.random(rnd)
                        others.isNotEmpty() -> others.random(rnd)
                        else -> legal.random(rnd)
                    }
                    match.sendAction(action)
                    steps++
                    frames(if (steps < 30) 20 else 3)
                    if (!savedCall && action is TrucoAction.Cantar) {
                        frames(10)
                        save("call")
                        savedCall = true
                    }
                    if (steps == 5) save("midhand")
                }
                assertTrue(match.state.value.view?.finished == true, "game did not finish in $steps steps")
                frames(4000)
                save("gameover")
                scene.close()
                scope.cancel()
                println("[$players players] finished in $steps actions, scores=${match.state.value.view?.teamScores}")
            }
        } finally {
            ctx.close()
        }
    }

    @Test fun play1v1() = play(2, 11L)
    @Test fun play2v2() = play(4, 22L)
    @Test fun play3v3() = play(6, 33L)
}
