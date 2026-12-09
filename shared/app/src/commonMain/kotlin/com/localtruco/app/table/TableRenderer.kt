package com.localtruco.app.table

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.localtruco.engine.PlayerId
import kotlinx.coroutines.flow.Flow

/** Who sits at the table, as far as the renderer cares. */
data class TablePlayer(val id: PlayerId, val name: String, val connected: Boolean = true)

/** Everything a table renderer needs to draw one frame of a game. */
data class TableInput<A, V>(
    val view: V,
    /** The seat drawn at the bottom of the screen; null = spectator (renderer picks a default). */
    val perspective: PlayerId?,
    /** Actions the local participant may take now. The action bar is built only from these. */
    val legalActions: List<A>,
    val players: Map<PlayerId, TablePlayer>,
    /** True when input should be accepted (false for spectators or while the session is paused). */
    val interactive: Boolean = true,
)

/** Hooks from the table back to the screen that hosts it. */
data class TableCallbacks<A>(
    val onAction: (A) -> Unit,
    /** Offered on the game-over screen when non-null. */
    val onPlayAgain: (() -> Unit)? = null,
    val onExit: () -> Unit,
)

/**
 * The boundary between game/session code and the table graphics. A renderer gets the game view,
 * the legal actions and the stream of game events (which drive animations), and reports intents
 * through [TableCallbacks.onAction]. It never mutates state itself, so the current 2.5D Compose
 * renderer can be swapped for another one without touching game or session code.
 */
interface TableRenderer<A, V, E> {
    @Composable
    fun Table(
        input: TableInput<A, V>,
        events: Flow<E>,
        callbacks: TableCallbacks<A>,
        modifier: Modifier,
    )
}
