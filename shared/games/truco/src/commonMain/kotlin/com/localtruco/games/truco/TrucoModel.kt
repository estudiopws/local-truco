package com.localtruco.games.truco

import com.localtruco.engine.PlayerId
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Public Truco types shared by the engine and the UI. Changing a field here is a contract change:
// the UI module codes against these types.

@Serializable
enum class Suit { OROS, COPAS, ESPADAS, BASTOS }

/** A Spanish 40-card deck card. [rank] is one of 1..7, 10, 11, 12. */
@Serializable
data class Card(val rank: Int, val suit: Suit) {
    override fun toString(): String = "$rank-${suit.name.lowercase()}"
}

/** Every call a player can sing ("cantar"). */
@Serializable
enum class Canto {
    ENVIDO, REAL_ENVIDO, FALTA_ENVIDO,
    FLOR, CONTRAFLOR, CONTRAFLOR_AL_RESTO,
    TRUCO, RETRUCO, VALE_CUATRO,
}

@Serializable
sealed interface TrucoAction {
    @Serializable @SerialName("play")
    data class PlayCard(val card: Card) : TrucoAction

    /** Sing a call. Also used to raise as a response ("quiero retruco", "envido envido", contraflor...). */
    @Serializable @SerialName("cantar")
    data class Cantar(val canto: Canto) : TrucoAction

    @Serializable @SerialName("quiero")
    data object Quiero : TrucoAction

    @Serializable @SerialName("noQuiero")
    data object NoQuiero : TrucoAction

    /** Concede a pending flor/contraflor. */
    @Serializable @SerialName("conFlorMeAchico")
    data object ConFlorMeAchico : TrucoAction

    @Serializable @SerialName("irseAlMazo")
    data object IrseAlMazo : TrucoAction
}

@Serializable
enum class HandMode { REDONDA, PICA_PICA }

@Serializable
data class EnvidoDeclaration(val player: PlayerId, val points: Int)

@Serializable
sealed interface TrucoEvent {
    /** A new hand starts. [participants] in play order starting with the mano. */
    @Serializable @SerialName("handDealt")
    data class HandDealt(
        val handNumber: Int,
        val mode: HandMode,
        val dealer: PlayerId,
        val mano: PlayerId,
        val participants: List<PlayerId>,
    ) : TrucoEvent

    @Serializable @SerialName("cardPlayed")
    data class CardPlayed(val player: PlayerId, val card: Card, val trickIndex: Int) : TrucoEvent

    /** [winner] null and [parda] true when the trick is tied across teams. */
    @Serializable @SerialName("trickWon")
    data class TrickWon(val trickIndex: Int, val winner: PlayerId?, val winnerTeam: Int?, val parda: Boolean) : TrucoEvent

    @Serializable @SerialName("cantoCalled")
    data class CantoCalled(val player: PlayerId, val canto: Canto) : TrucoEvent

    @Serializable @SerialName("cantoAnswered")
    data class CantoAnswered(val player: PlayerId, val canto: Canto, val quiero: Boolean) : TrucoEvent

    @Serializable @SerialName("envidoResolved")
    data class EnvidoResolved(
        val declarations: List<EnvidoDeclaration>,
        val winnerTeam: Int,
        val points: Int,
        val accepted: Boolean,
    ) : TrucoEvent

    @Serializable @SerialName("florResolved")
    data class FlorResolved(
        val declarations: List<EnvidoDeclaration>,
        val winnerTeam: Int,
        val points: Int,
    ) : TrucoEvent

    @Serializable @SerialName("wentToMazo")
    data class WentToMazo(val player: PlayerId) : TrucoEvent

    /** End of a hand (or a pica-pica sub-hand). [reason] e.g. "tricks", "noQuiero", "mazo". */
    @Serializable @SerialName("handWon")
    data class HandWon(val winnerTeam: Int, val points: Int, val reason: String) : TrucoEvent

    @Serializable @SerialName("scoreChanged")
    data class ScoreChanged(val teamScores: List<Int>) : TrucoEvent

    @Serializable @SerialName("gameWon")
    data class GameWon(val winnerTeam: Int, val teamScores: List<Int>) : TrucoEvent
}

@Serializable
data class SeatView(
    val seat: Int,
    val player: PlayerId,
    val team: Int,
    /** Cards still in hand (count is always public). */
    val cardsInHand: Int,
    /** Visible cards: the viewer's own hand, or everyone's for spectators; otherwise null. */
    val hand: List<Card>?,
    /** True if this seat takes part in the current hand (false for idle seats during pica-pica). */
    val inHand: Boolean,
)

@Serializable
data class PlayView(val player: PlayerId, val card: Card)

@Serializable
data class TrickView(
    val index: Int,
    val plays: List<PlayView>,
    /** null while in progress. */
    val winner: PlayerId? = null,
    val winnerTeam: Int? = null,
    val parda: Boolean = false,
    val complete: Boolean = false,
)

/** A call awaiting an answer. */
@Serializable
data class PendingCanto(
    val canto: Canto,
    val calledBy: PlayerId,
    val callingTeam: Int,
    /** Team that must answer; any of its players in the current hand may answer. */
    val respondingTeam: Int,
)

/** What one player (or a spectator) sees. */
@Serializable
data class TrucoView(
    /** null for a spectator. */
    val viewer: PlayerId?,
    val seats: List<SeatView>,
    val teamCount: Int,
    val teamScores: List<Int>,
    val targetScore: Int,
    val florEnabled: Boolean,

    val handNumber: Int,
    val mode: HandMode,
    /** In pica-pica: which 1v1 pair is playing (0..2) and the pairs as seat indexes. */
    val picaPicaPair: Int? = null,
    val picaPicaPairs: List<Pair<Int, Int>> = emptyList(),

    val dealer: PlayerId,
    val mano: PlayerId,
    /** Whose turn it is to play a card; null while a canto is pending or the game is over. */
    val turn: PlayerId?,

    /** Completed and in-progress tricks of the current hand, in order. */
    val tricks: List<TrickView>,

    /** Current truco level: null (1 point), TRUCO, RETRUCO or VALE_CUATRO, once accepted. */
    val trucoLevel: Canto?,
    /** Points the hand is worth right now. */
    val handValue: Int,
    val pendingCanto: PendingCanto?,
    /** True once envido/flor has been resolved or can no longer be called this hand. */
    val envidoClosed: Boolean,

    /** Legal actions for the viewer (empty for spectators). */
    val legalActions: List<TrucoAction>,

    val finished: Boolean,
    val winnerTeam: Int?,
)
