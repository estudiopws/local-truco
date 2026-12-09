package com.localtruco.session.protocol

import com.localtruco.engine.GameOptions
import com.localtruco.engine.PlayerId
import com.localtruco.session.PlayerInfo
import com.localtruco.session.transport.RoomAdvert
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Wire protocol of the session layer. Every message travels as one JSON [Envelope]; the message
 * itself is in [Envelope.payload] and its kind in [Envelope.type]. Game-specific data (state,
 * actions, events) is embedded as JSON produced by the game's own serializers, so the session layer
 * stays game-agnostic.
 */
const val PROTOCOL_VERSION: Int = 1

@Serializable
data class Envelope(
    val protocolVersion: Int,
    val matchId: String,
    val senderId: String,
    /** Per-sender, monotonically increasing. */
    val seq: Long,
    /** Sender's current authoritative state version (the host's, or the last one a client saw). */
    val stateVersion: Long,
    val type: String,
    val payload: JsonElement = JsonObject(emptyMap()),
)

enum class Stage { LOBBY, PLAYING, FINISHED, ABANDONED }

@Serializable
data class DisconnectedEntry(val playerId: PlayerId, val deadlineMs: Long)

/**
 * Replicated match metadata, sent with every state update. Together with the game snapshot it is
 * everything a successor needs to take over as host.
 */
@Serializable
data class MatchMeta(
    val matchId: String,
    val roomName: String,
    val gameId: String,
    val hostId: PlayerId,
    /** 0 for the original host, n+1 for a host promoted from successor index n. Claim tie-break. */
    val hostRank: Int = 0,
    val formatId: String,
    val options: GameOptions = GameOptions(),
    val sharing: Boolean = false,
    val stage: Stage = Stage.LOBBY,
    val endReason: String? = null,
    /** Non-spectator participants (seated or not), in join order. */
    val members: List<PlayerInfo>,
    /** One entry per seat of the current format; seat i is on team format.teamOfSeat(i). */
    val seats: List<PlayerId?>,
    val spectators: List<PlayerInfo> = emptyList(),
    /** Host successor order: seat order after the host, live players only, spectators excluded. */
    val successors: List<PlayerId> = emptyList(),
    val disconnected: List<DisconnectedEntry> = emptyList(),
    /** playerId -> rejoin token. Replicated so any successor can validate rejoins (trust model). */
    val tokens: Map<String, String> = emptyMap(),
)

@Serializable
sealed interface Message

/** First message on every connection, from the joining side. */
@Serializable
@SerialName("hello")
data class Hello(
    val playerId: PlayerId,
    val name: String,
    val gameId: String,
    val rejoinToken: String? = null,
    val asSpectator: Boolean = false,
) : Message

@Serializable
@SerialName("welcome")
data class Welcome(
    val hostId: PlayerId,
    val rejoinToken: String? = null,
    /** The joiner has a newer snapshot than the host: send it with [SyncSnapshot]. */
    val syncRequested: Boolean = false,
) : Message

@Serializable
@SerialName("refused")
data class Refused(val reason: String) : Message

/** Authoritative update: lobby (game == null) or in-match (game = full snapshot). */
@Serializable
@SerialName("state")
data class StateUpdate(
    val meta: MatchMeta,
    val game: JsonElement? = null,
    val events: List<JsonElement> = emptyList(),
) : Message

/** Client -> new host after a migration when the client holds a newer snapshot. */
@Serializable
@SerialName("sync")
data class SyncSnapshot(val meta: MatchMeta, val game: JsonElement? = null) : Message

@Serializable
@SerialName("seat")
data class TakeSeat(val seat: Int) : Message

@Serializable
@SerialName("unseat")
data object LeaveSeat : Message

@Serializable
@SerialName("action")
data class ActionIntent(val action: JsonElement) : Message

@Serializable
@SerialName("rejected")
data class Rejected(val reason: String) : Message

@Serializable
@SerialName("hb")
data object Heartbeat : Message

@Serializable
@SerialName("leave")
data object Leave : Message

/** Host -> peer: you are being disconnected (e.g. sharing turned off). */
@Serializable
@SerialName("kick")
data class Kicked(val reason: String) : Message

object ProtocolCodec {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        explicitNulls = false
        classDiscriminator = "type"
    }

    fun envelope(message: Message, matchId: String, senderId: String, seq: Long, stateVersion: Long): Envelope {
        val obj = json.encodeToJsonElement(Message.serializer(), message).jsonObject
        val type = obj.getValue("type").jsonPrimitive.content
        return Envelope(PROTOCOL_VERSION, matchId, senderId, seq, stateVersion, type, JsonObject(obj - "type"))
    }

    fun encode(envelope: Envelope): ByteArray =
        json.encodeToString(Envelope.serializer(), envelope).encodeToByteArray()

    fun decode(bytes: ByteArray): Envelope? = try {
        json.decodeFromString(Envelope.serializer(), bytes.decodeToString())
    } catch (_: Exception) {
        null
    }

    fun message(envelope: Envelope): Message? = try {
        val payload = envelope.payload as? JsonObject ?: JsonObject(emptyMap())
        json.decodeFromJsonElement(Message.serializer(), JsonObject(payload + ("type" to JsonPrimitive(envelope.type))))
    } catch (_: Exception) {
        null
    }
}

/** Claim order between hosts advertising the same match: best first. */
val HostClaimOrder: Comparator<RoomAdvert> =
    compareByDescending<RoomAdvert> { it.stateVersion }
        .thenBy { it.hostRank }
        .thenBy { it.hostPlayerId }
