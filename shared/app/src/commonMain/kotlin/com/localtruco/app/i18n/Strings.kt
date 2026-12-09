package com.localtruco.app.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import com.localtruco.games.truco.Canto

/** Supported UI languages. es-AR is the default. */
enum class Lang(val tag: String) { ES_AR("es-AR"), EN("en") }

/**
 * Every user-visible UI string goes through this interface.
 * Truco terms (envido, truco, quiero, mano, parda, mazo...) stay in Spanish in both languages:
 * they are the names of the moves.
 */
interface Strings {
    val appTitle: String
    val back: String
    val settings: String
    val yourName: String
    val defaultPlayerName: String
    val language: String
    val reducedMotion: String
    val reducedMotionHint: String

    // Home
    val practiceTable: String
    val practiceTableHint: String
    val hostMatch: String
    val hostMatchHint: String
    val joinMatch: String
    val joinMatchHint: String
    val layoutPreview: String
    val networkUnavailable: String

    // Practice setup
    val practiceSetupTitle: String
    val format: String
    val options: String
    val start: String
    val engineNotReady: String
    fun seatName(seat: Int): String

    // UX additions (menus, setup, join, lobby)
    fun greeting(name: String): String
    val askName: String
    val nameHint: String
    fun playersCount(n: Int): String
    fun formatHint(playerCount: Int): String
    val florHint: String
    fun targetHint(points: Int): String
    fun startFormat(formatName: String): String
    fun seatedProgress(seated: Int, total: Int): String
    fun missingPlayers(n: Int): String
    val hostOnly: String
    val tipSameWifi: String
    val tipHostFirst: String
    val pickSeat: String
    fun seatNumber(seat: Int): String
    val youAreWatching: String
    val tableFull: String

    // Practice table
    val followAction: String
    val seeAllCards: String
    val viewAs: String
    val playAs: String
    val bots: String
    val playAgain: String
    val backToMenu: String

    // Lobby
    val lobby: String
    val host: String
    val you: String
    val freeSeat: String
    val tapToSit: String
    val leaveSeat: String
    fun team(index: Int): String
    val spectators: String
    val noSpectators: String
    val shareMatch: String
    val shareMatchHint: String
    val waitingForHost: String
    val waitingForSeats: String
    val leave: String
    val connecting: String
    val matchAbandoned: String
    val matchClosed: String
    fun optionName(key: String, fallback: String): String
    fun roomNameFor(playerName: String): String

    // Join
    val searchingRooms: String
    val noRoomsYet: String
    val join: String
    val watch: String
    fun openSeats(n: Int): String
    val inProgress: String
    fun hostedBy(name: String): String

    // Table
    val us: String
    val them: String
    val mano: String
    val dealer: String
    val yourTurn: String
    fun waitingFor(name: String): String
    fun handNumber(n: Int): String
    fun handValue(points: Int): String
    val redonda: String
    val picaPica: String
    val parda: String
    fun trickLabel(index: Int): String
    val malas: String
    val buenas: String
    fun calledBy(name: String, canto: String): String
    fun answerPending(teamName: String): String
    val tapToSkip: String
    val dragOrTapToPlay: String
    fun handWonSummary(teamName: String, points: Int, reason: String): String
    fun reasonLabel(reason: String): String
    fun gameOverTitle(won: Boolean?): String
    fun teamWins(teamName: String): String
    val envidoShowdown: String
    val florShowdown: String
    val noQuieroLabel: String
    fun points(n: Int): String
    val spectatorBadge: String
    val actionRejected: String

    // Session notices
    fun disconnected(name: String): String
    fun rejoined(name: String): String
    fun hostChanged(name: String): String
    fun pausedWaiting(names: String): String
    val migratingHost: String
    fun extendWindow(name: String): String
    fun secondsLeft(s: Long): String

    // Actions
    val quiero: String
    val noQuiero: String
    val conFlorMeAchico: String
    val irseAlMazo: String
    fun canto(canto: Canto): String
    /** Text of the dramatic banner when [canto] is sung. */
    fun cantoShout(canto: Canto): String
}

private fun cantoName(c: Canto): String = when (c) {
    Canto.ENVIDO -> "Envido"
    Canto.REAL_ENVIDO -> "Real envido"
    Canto.FALTA_ENVIDO -> "Falta envido"
    Canto.FLOR -> "Flor"
    Canto.CONTRAFLOR -> "Contraflor"
    Canto.CONTRAFLOR_AL_RESTO -> "Contraflor al resto"
    Canto.TRUCO -> "Truco"
    Canto.RETRUCO -> "Retruco"
    Canto.VALE_CUATRO -> "Vale cuatro"
}

private fun cantoShoutText(c: Canto): String = when (c) {
    Canto.RETRUCO -> "¡Quiero retruco!"
    Canto.VALE_CUATRO -> "¡Quiero vale cuatro!"
    else -> "¡${cantoName(c)}!"
}

object EsStrings : Strings {
    override val appTitle = "Truco"
    override val back = "Volver"
    override val settings = "Ajustes"
    override val yourName = "Tu nombre"
    override val defaultPlayerName = "Jugador"
    override val language = "Idioma"
    override val reducedMotion = "Reducir movimiento"
    override val reducedMotionHint = "Animaciones mínimas y sin sacudidas"

    override val practiceTable = "Mesa de práctica"
    override val practiceTableHint = "Jugá contra bots en este teléfono"
    override val hostMatch = "Crear partida"
    override val hostMatchHint = "Tu teléfono arma la mesa en la red local"
    override val joinMatch = "Unirse a una partida"
    override val joinMatchHint = "Buscá mesas cercanas"
    override val layoutPreview = "Vista previa de la mesa (datos de prueba)"
    override val networkUnavailable = "El juego en red todavía no está disponible en esta versión."

    override val practiceSetupTitle = "Mesa de práctica"
    override val format = "Formato"
    override val options = "Opciones"
    override val start = "Empezar"
    override val engineNotReady = "El motor de Truco todavía no está listo. Mostrando una mesa de prueba."
    override fun seatName(seat: Int) = "Jugador ${seat + 1}"

    override fun greeting(name: String) = "¡Hola, $name!"
    override val askName = "¿Cómo te llamás?"
    override val nameHint = "Así te ven en la mesa"
    override fun playersCount(n: Int) = "$n jugadores"
    override fun formatHint(playerCount: Int) = when (playerCount) {
        2 -> "Mano a mano"
        4 -> "En parejas"
        else -> "Redonda y pica‑pica"
    }
    override val florHint = "Tres cartas del mismo palo"
    override fun targetHint(points: Int) = if (points >= 30) "15 malas + 15 buenas" else "Partida corta"
    override fun startFormat(formatName: String) = "Empezar · $formatName"
    override fun seatedProgress(seated: Int, total: Int) = "$seated de $total sentados"
    override fun missingPlayers(n: Int) = if (n == 1) "Falta 1 jugador" else "Faltan $n jugadores"
    override val hostOnly = "Solo el anfitrión puede cambiar esto"
    override val tipSameWifi = "Conectate a la misma red Wi‑Fi que el anfitrión"
    override val tipHostFirst = "Pedile al anfitrión que toque «Crear partida»"
    override val pickSeat = "Elegí tu lugar: tu equipo y tus compañeros dependen del asiento"
    override fun seatNumber(seat: Int) = "Lugar ${seat + 1}"
    override val youAreWatching = "Estás mirando esta partida"
    override val tableFull = "Mesa completa"

    override val followAction = "Seguir la acción"
    override val seeAllCards = "Ver todas las cartas"
    override val viewAs = "Ver como"
    override val playAs = "Jugás como"
    override val bots = "Bots"
    override val playAgain = "Jugar de nuevo"
    override val backToMenu = "Volver al menú"

    override val lobby = "Sala"
    override val host = "Anfitrión"
    override val you = "vos"
    override val freeSeat = "Libre"
    override val tapToSit = "Tocá para sentarte"
    override val leaveSeat = "Dejar asiento"
    override fun team(index: Int) = "Equipo ${index + 1}"
    override val spectators = "Espectadores"
    override val noSpectators = "Nadie mirando"
    override val shareMatch = "Compartir partida"
    override val shareMatchHint = "Permite que otros miren con todas las cartas a la vista"
    override val waitingForHost = "Esperando que el anfitrión empiece…"
    override val waitingForSeats = "Faltan jugadores para empezar"
    override val leave = "Salir"
    override val connecting = "Conectando…"
    override val matchAbandoned = "La partida fue abandonada"
    override val matchClosed = "Saliste de la partida"
    override fun optionName(key: String, fallback: String) = when (key) {
        "flor" -> "Flor"
        "target" -> "Puntos"
        else -> fallback
    }
    override fun roomNameFor(playerName: String) = "Mesa de $playerName"

    override val searchingRooms = "Buscando mesas cercanas…"
    override val noRoomsYet = "Todavía no hay mesas cerca"
    override val join = "Jugar"
    override val watch = "Mirar"
    override fun openSeats(n: Int) = if (n == 1) "1 lugar libre" else "$n lugares libres"
    override val inProgress = "En juego"
    override fun hostedBy(name: String) = "Anfitrión: $name"

    override val us = "Nosotros"
    override val them = "Ellos"
    override val mano = "Mano"
    override val dealer = "Reparte"
    override val yourTurn = "¡Te toca!"
    override fun waitingFor(name: String) = "Esperando a $name…"
    override fun handNumber(n: Int) = "Mano $n"
    override fun handValue(points: Int) = if (points == 1) "Vale 1 punto" else "Vale $points puntos"
    override val redonda = "Redonda"
    override val picaPica = "Pica‑pica"
    override val parda = "Parda"
    override fun trickLabel(index: Int) = "${index + 1}ª"
    override val malas = "malas"
    override val buenas = "buenas"
    override fun calledBy(name: String, canto: String) = "$name cantó $canto"
    override fun answerPending(teamName: String) = "Responde: $teamName"
    override val tapToSkip = "Tocá para seguir"
    override val dragOrTapToPlay = "Tocá dos veces o arrastrá hacia arriba para jugar"
    override fun handWonSummary(teamName: String, points: Int, reason: String) =
        "$teamName +$points · $reason"
    override fun reasonLabel(reason: String) = when (reason) {
        "tricks" -> "ganó las bazas"
        "noQuiero" -> "no quiero"
        "mazo" -> "se fueron al mazo"
        else -> reason
    }
    override fun gameOverTitle(won: Boolean?) = when (won) {
        true -> "¡Ganaron!"
        false -> "Perdieron"
        null -> "Fin de la partida"
    }
    override fun teamWins(teamName: String) = "Gana $teamName"
    override val envidoShowdown = "Envido"
    override val florShowdown = "Flor"
    override val noQuieroLabel = "No quiero"
    override fun points(n: Int) = if (n == 1) "1 punto" else "$n puntos"
    override val spectatorBadge = "Espectador"
    override val actionRejected = "Jugada no válida"

    override fun disconnected(name: String) = "$name se desconectó, esperando…"
    override fun rejoined(name: String) = "$name volvió"
    override fun hostChanged(name: String) = "Ahora el anfitrión es $name"
    override fun pausedWaiting(names: String) = "Pausa: esperando a $names"
    override val migratingHost = "Se perdió el anfitrión. Reconectando…"
    override fun extendWindow(name: String) = "+3 min para $name"
    override fun secondsLeft(s: Long) = "${s / 60}:${(s % 60).toString().padStart(2, '0')}"

    override val quiero = "Quiero"
    override val noQuiero = "No quiero"
    override val conFlorMeAchico = "Con flor me achico"
    override val irseAlMazo = "Irse al mazo"
    override fun canto(canto: Canto) = cantoName(canto)
    override fun cantoShout(canto: Canto) = cantoShoutText(canto)
}

object EnStrings : Strings {
    override val appTitle = "Truco"
    override val back = "Back"
    override val settings = "Settings"
    override val yourName = "Your name"
    override val defaultPlayerName = "Player"
    override val language = "Language"
    override val reducedMotion = "Reduce motion"
    override val reducedMotionHint = "Minimal animations, no shaking"

    override val practiceTable = "Practice table"
    override val practiceTableHint = "Play against bots on this phone"
    override val hostMatch = "Host a match"
    override val hostMatchHint = "Your phone sets up a table on the local network"
    override val joinMatch = "Join a match"
    override val joinMatchHint = "Find nearby tables"
    override val layoutPreview = "Table preview (sample data)"
    override val networkUnavailable = "Network play is not available in this build yet."

    override val practiceSetupTitle = "Practice table"
    override val format = "Format"
    override val options = "Options"
    override val start = "Start"
    override val engineNotReady = "The Truco engine is not ready yet. Showing a sample table."
    override fun seatName(seat: Int) = "Player ${seat + 1}"

    override fun greeting(name: String) = "Hi, $name!"
    override val askName = "What's your name?"
    override val nameHint = "This is how others see you"
    override fun playersCount(n: Int) = "$n players"
    override fun formatHint(playerCount: Int) = when (playerCount) {
        2 -> "Head to head"
        4 -> "Partners"
        else -> "Redonda & pica‑pica"
    }
    override val florHint = "Three cards of the same suit"
    override fun targetHint(points: Int) = if (points >= 30) "15 malas + 15 buenas" else "Short game"
    override fun startFormat(formatName: String) = "Start · $formatName"
    override fun seatedProgress(seated: Int, total: Int) = "$seated of $total seated"
    override fun missingPlayers(n: Int) = if (n == 1) "1 more player needed" else "$n more players needed"
    override val hostOnly = "Only the host can change this"
    override val tipSameWifi = "Join the same Wi‑Fi network as the host"
    override val tipHostFirst = "Ask the host to tap “Host a match”"
    override val pickSeat = "Pick your seat: it decides your team and partners"
    override fun seatNumber(seat: Int) = "Seat ${seat + 1}"
    override val youAreWatching = "You're watching this match"
    override val tableFull = "Table full"

    override val followAction = "Follow the action"
    override val seeAllCards = "See all cards"
    override val viewAs = "View as"
    override val playAs = "Playing as"
    override val bots = "Bots"
    override val playAgain = "Play again"
    override val backToMenu = "Back to menu"

    override val lobby = "Lobby"
    override val host = "Host"
    override val you = "you"
    override val freeSeat = "Free"
    override val tapToSit = "Tap to sit"
    override val leaveSeat = "Leave seat"
    override fun team(index: Int) = "Team ${index + 1}"
    override val spectators = "Spectators"
    override val noSpectators = "Nobody watching"
    override val shareMatch = "Share match"
    override val shareMatchHint = "Lets others watch with every card visible"
    override val waitingForHost = "Waiting for the host to start…"
    override val waitingForSeats = "Waiting for more players"
    override val leave = "Leave"
    override val connecting = "Connecting…"
    override val matchAbandoned = "The match was abandoned"
    override val matchClosed = "You left the match"
    override fun optionName(key: String, fallback: String) = when (key) {
        "flor" -> "Flor"
        "target" -> "Points"
        else -> fallback
    }
    override fun roomNameFor(playerName: String) = "$playerName's table"

    override val searchingRooms = "Looking for nearby tables…"
    override val noRoomsYet = "No tables nearby yet"
    override val join = "Play"
    override val watch = "Watch"
    override fun openSeats(n: Int) = if (n == 1) "1 open seat" else "$n open seats"
    override val inProgress = "In progress"
    override fun hostedBy(name: String) = "Host: $name"

    override val us = "Us"
    override val them = "Them"
    override val mano = "Mano"
    override val dealer = "Dealer"
    override val yourTurn = "Your turn!"
    override fun waitingFor(name: String) = "Waiting for $name…"
    override fun handNumber(n: Int) = "Hand $n"
    override fun handValue(points: Int) = if (points == 1) "Worth 1 point" else "Worth $points points"
    override val redonda = "Redonda"
    override val picaPica = "Pica‑pica"
    override val parda = "Parda"
    override fun trickLabel(index: Int) = when (index) { 0 -> "1st"; 1 -> "2nd"; else -> "3rd" }
    override val malas = "malas"
    override val buenas = "buenas"
    override fun calledBy(name: String, canto: String) = "$name called $canto"
    override fun answerPending(teamName: String) = "To answer: $teamName"
    override val tapToSkip = "Tap to continue"
    override val dragOrTapToPlay = "Tap twice or drag up to play"
    override fun handWonSummary(teamName: String, points: Int, reason: String) =
        "$teamName +$points · $reason"
    override fun reasonLabel(reason: String) = when (reason) {
        "tricks" -> "won the tricks"
        "noQuiero" -> "no quiero"
        "mazo" -> "went to the mazo"
        else -> reason
    }
    override fun gameOverTitle(won: Boolean?) = when (won) {
        true -> "You win!"
        false -> "You lose"
        null -> "Game over"
    }
    override fun teamWins(teamName: String) = "$teamName win"
    override val envidoShowdown = "Envido"
    override val florShowdown = "Flor"
    override val noQuieroLabel = "No quiero"
    override fun points(n: Int) = if (n == 1) "1 point" else "$n points"
    override val spectatorBadge = "Spectator"
    override val actionRejected = "Invalid move"

    override fun disconnected(name: String) = "$name disconnected, waiting…"
    override fun rejoined(name: String) = "$name rejoined"
    override fun hostChanged(name: String) = "$name is now the host"
    override fun pausedWaiting(names: String) = "Paused: waiting for $names"
    override val migratingHost = "Lost the host. Reconnecting…"
    override fun extendWindow(name: String) = "+3 min for $name"
    override fun secondsLeft(s: Long) = "${s / 60}:${(s % 60).toString().padStart(2, '0')}"

    override val quiero = "Quiero"
    override val noQuiero = "No quiero"
    override val conFlorMeAchico = "Con flor me achico"
    override val irseAlMazo = "Irse al mazo"
    override fun canto(canto: Canto) = cantoName(canto)
    override fun cantoShout(canto: Canto) = cantoShoutText(canto)
}

fun stringsFor(lang: Lang): Strings = when (lang) {
    Lang.ES_AR -> EsStrings
    Lang.EN -> EnStrings
}

val LocalStrings = staticCompositionLocalOf<Strings> { EsStrings }

/** Shorthand: `S.start`, `S.team(0)`. */
val S: Strings
    @Composable @ReadOnlyComposable
    get() = LocalStrings.current
