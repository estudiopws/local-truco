package com.localtruco.app

import androidx.compose.runtime.Composable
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
    private fun shot(name: String, frames: Int = 120, content: @Composable () -> Unit) {
        val dir = File("build/screenshots").apply { mkdirs() }
        // Everything (composition, effects, delays, rendering) on ONE thread, to avoid a lock-order
        // deadlock between the scene's flush dispatcher and kotlinx DefaultExecutor.
        val ctx = newSingleThreadContext("shot")
        try {
            runBlocking(ctx) {
                val scene = ImageComposeScene(430 * 2, 932 * 2, Density(2f), coroutineContext = ctx, content = content)
                var t = 0L
                repeat(frames) { scene.render(t); t += 16_666_667L; yield() }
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
}
