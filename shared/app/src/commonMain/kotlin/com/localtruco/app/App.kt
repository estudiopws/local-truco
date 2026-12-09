package com.localtruco.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.localtruco.app.i18n.Lang
import com.localtruco.app.i18n.LocalStrings
import com.localtruco.app.i18n.stringsFor
import com.localtruco.app.practice.PracticeMatch
import com.localtruco.app.theme.LocalVisualSettings
import com.localtruco.app.theme.TrucoTheme
import com.localtruco.app.theme.VisualSettings
import com.localtruco.app.ui.HomeScreen
import com.localtruco.app.ui.JoinScreen
import com.localtruco.app.ui.MatchScreen
import com.localtruco.app.ui.PracticeScreen
import com.localtruco.app.ui.PracticeSetupScreen
import com.localtruco.app.ui.PreviewTableScreen
import com.localtruco.app.ui.SettingsScreen
import com.localtruco.engine.PlayerId
import com.localtruco.games.truco.TrucoAction
import com.localtruco.games.truco.TrucoEvent
import com.localtruco.games.truco.TrucoView
import com.localtruco.session.MatchHandle
import com.localtruco.session.PlayerInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import com.localtruco.app.practice.EngineNotReadyException
import com.localtruco.engine.GameOptions
import com.localtruco.games.truco.TrucoGame

typealias TrucoMatchHandle = MatchHandle<TrucoAction, TrucoView, TrucoEvent>

/** Simple state-based navigation. */
sealed interface Screen {
    data object Home : Screen
    data object Settings : Screen
    data object PracticeSetup : Screen
    data class Practice(val match: PracticeMatch, val scope: CoroutineScope) : Screen
    data class PreviewTable(val playerCount: Int) : Screen
    data object Join : Screen
    data class Match(val handle: TrucoMatchHandle, val scope: CoroutineScope) : Screen
}

/** App-wide UI state. Settings are in-memory for now. */
class AppState {
    var screen: Screen by mutableStateOf(Screen.Home)
    var playerName: String by mutableStateOf("")
    var lang: Lang by mutableStateOf(Lang.ES_AR)
    var reducedMotion: Boolean by mutableStateOf(false)

    val playerId: PlayerId get() = AppServices.localPlayerId

    fun me(defaultName: String) = PlayerInfo(playerId, playerName.trim().ifEmpty { defaultName })

    fun applyDevStart(spec: String?) {
        val parts = spec?.split(":") ?: return
        val n = parts.getOrNull(1)?.toIntOrNull() ?: 4
        when (parts[0]) {
            "preview" -> screen = Screen.PreviewTable(n)
            "practice" -> {
                val format = TrucoGame.formats.firstOrNull { it.playerCount == n } ?: TrucoGame.FORMAT_2V2
                val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
                screen = try {
                    Screen.Practice(PracticeMatch.create(format, GameOptions(), (1..n).map { "J$it" }, scope), scope)
                } catch (e: EngineNotReadyException) {
                    Screen.PreviewTable(n)
                }
            }
            "settings" -> screen = Screen.Settings
            "setup" -> screen = Screen.PracticeSetup
        }
    }

    fun navigate(to: Screen) {
        when (val from = screen) {
            is Screen.Practice -> if (to !is Screen.Practice) from.scope.cancel()
            is Screen.Match -> if (to !is Screen.Match) from.scope.cancel()
            else -> Unit
        }
        screen = to
    }
}

/**
 * App entry point (iOS MainViewController, Android MainActivity, desktop main).
 * [devStart] is a development shortcut used by the desktop runner: "preview:4", "practice:2", ...
 */
@Composable
fun App(devStart: String? = null) {
    val app = remember { AppState().also { it.applyDevStart(devStart) } }
    AppTheme(app) {
        when (val s = app.screen) {
            Screen.Home -> HomeScreen(app)
            Screen.Settings -> SettingsScreen(app)
            Screen.PracticeSetup -> PracticeSetupScreen(app)
            is Screen.Practice -> PracticeScreen(app, s.match)
            is Screen.PreviewTable -> PreviewTableScreen(app, s.playerCount)
            Screen.Join -> JoinScreen(app)
            is Screen.Match -> MatchScreen(app, s.handle)
        }
    }
}

/** Strings, visual settings and theme for [app]; also used by screenshot tests to render single screens. */
@Composable
fun AppTheme(app: AppState, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalStrings provides stringsFor(app.lang),
        LocalVisualSettings provides VisualSettings(reducedMotion = app.reducedMotion),
    ) {
        TrucoTheme(content)
    }
}
