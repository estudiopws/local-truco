package com.localtruco.transport.lan

import com.localtruco.session.transport.RoomAdvert

/**
 * Encodes a [RoomAdvert] as DNS-SD TXT key/value pairs (and back).
 *
 * Keys are short to keep the record small. Each `key=value` entry must stay under 255 UTF-8 bytes
 * (a DNS TXT string limit; Android's NsdServiceInfo enforces the same). Free-text fields
 * (room and host name) are truncated on a code point boundary; identifiers that do not fit are
 * rejected because truncating them would break matching.
 */
object AdvertTxt {
    const val FORMAT_VERSION = "1"

    /** Maximum UTF-8 size of one `key=value` entry. */
    const val MAX_ENTRY_BYTES = 254

    const val KEY_FORMAT = "v"
    const val KEY_MATCH_ID = "m"
    const val KEY_ROOM_NAME = "n"
    const val KEY_GAME_ID = "g"
    const val KEY_HOST_PLAYER_ID = "h"
    const val KEY_HOST_NAME = "hn"
    const val KEY_PROTOCOL_VERSION = "pv"
    const val KEY_OPEN_SEATS = "os"
    const val KEY_IN_PROGRESS = "ip"
    const val KEY_SPECTATORS = "sp"
    const val KEY_STATE_VERSION = "sv"
    const val KEY_HOST_RANK = "hr"

    fun encode(advert: RoomAdvert): Map<String, String> = linkedMapOf(
        KEY_FORMAT to FORMAT_VERSION,
        KEY_MATCH_ID to requireFits(KEY_MATCH_ID, advert.matchId),
        KEY_GAME_ID to requireFits(KEY_GAME_ID, advert.gameId),
        KEY_HOST_PLAYER_ID to requireFits(KEY_HOST_PLAYER_ID, advert.hostPlayerId),
        KEY_PROTOCOL_VERSION to advert.protocolVersion.toString(),
        KEY_OPEN_SEATS to advert.openSeats.toString(),
        KEY_IN_PROGRESS to bool(advert.inProgress),
        KEY_SPECTATORS to bool(advert.spectatorsAllowed),
        KEY_STATE_VERSION to advert.stateVersion.toString(),
        KEY_HOST_RANK to advert.hostRank.toString(),
        KEY_ROOM_NAME to truncateUtf8(advert.roomName, MAX_ENTRY_BYTES - KEY_ROOM_NAME.length - 1),
        KEY_HOST_NAME to truncateUtf8(advert.hostName, MAX_ENTRY_BYTES - KEY_HOST_NAME.length - 1),
    )

    /** Returns null if the record is not one of ours or is missing required fields. */
    fun decode(txt: Map<String, String>): RoomAdvert? {
        // Keys in DNS-SD TXT records are case-insensitive; some platforms lower-case them.
        val t = txt.mapKeys { it.key.lowercase() }
        val matchId = t[KEY_MATCH_ID]?.takeIf { it.isNotEmpty() } ?: return null
        val gameId = t[KEY_GAME_ID] ?: return null
        val hostPlayerId = t[KEY_HOST_PLAYER_ID] ?: return null
        val protocolVersion = t[KEY_PROTOCOL_VERSION]?.toIntOrNull() ?: return null
        return RoomAdvert(
            matchId = matchId,
            roomName = t[KEY_ROOM_NAME].orEmpty(),
            gameId = gameId,
            hostPlayerId = hostPlayerId,
            hostName = t[KEY_HOST_NAME].orEmpty(),
            protocolVersion = protocolVersion,
            openSeats = t[KEY_OPEN_SEATS]?.toIntOrNull() ?: 0,
            inProgress = t[KEY_IN_PROGRESS] == "1",
            spectatorsAllowed = t[KEY_SPECTATORS] == "1",
            stateVersion = t[KEY_STATE_VERSION]?.toLongOrNull() ?: 0L,
            hostRank = t[KEY_HOST_RANK]?.toIntOrNull() ?: 0,
        )
    }

    /** Decodes attributes as delivered by Android NSD (values are raw bytes, possibly null). */
    fun decodeBytes(txt: Map<String, ByteArray?>): RoomAdvert? =
        decode(txt.mapValues { (_, v) -> v?.decodeToString().orEmpty() })

    /**
     * Bonjour instance name for a room: `<matchId>@<hostPlayerId>`, truncated to the 63-byte DNS
     * label limit. Including the host keeps a migrated match (same matchId, new host) distinct
     * from a stale record of the previous host.
     */
    fun instanceName(advert: RoomAdvert): String =
        truncateUtf8("${advert.matchId}@${advert.hostPlayerId}", LanConstants.MAX_INSTANCE_NAME_BYTES)

    private fun bool(b: Boolean) = if (b) "1" else "0"

    private fun requireFits(key: String, value: String): String {
        val size = key.length + 1 + value.encodeToByteArray().size
        require(size <= MAX_ENTRY_BYTES) { "TXT entry '$key' is $size bytes; the limit is $MAX_ENTRY_BYTES" }
        return value
    }

    /** Truncates [s] so its UTF-8 encoding fits in [maxBytes], never splitting a code point. */
    fun truncateUtf8(s: String, maxBytes: Int): String {
        if (s.encodeToByteArray().size <= maxBytes) return s
        var bytes = 0
        var i = 0
        while (i < s.length) {
            val c = s[i]
            val (cpBytes, cpChars) = when {
                c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate() -> 4 to 2
                c.code < 0x80 -> 1 to 1
                c.code < 0x800 -> 2 to 1
                else -> 3 to 1
            }
            if (bytes + cpBytes > maxBytes) break
            bytes += cpBytes
            i += cpChars
        }
        return s.substring(0, i)
    }
}

/**
 * DNS TXT RDATA wire format: a sequence of length-prefixed strings, each `key=value`.
 * Used for Network.framework TXT objects and for the JVM beacon payload.
 */
object TxtRecord {
    fun toBytes(entries: Map<String, String>): ByteArray {
        val parts = entries.map { (k, v) ->
            val entry = "$k=$v".encodeToByteArray()
            require(entry.size <= 255) { "TXT entry '$k' is ${entry.size} bytes; the limit is 255" }
            entry
        }
        if (parts.isEmpty()) return byteArrayOf(0) // An empty TXT record is a single empty string.
        val out = ByteArray(parts.sumOf { it.size + 1 })
        var pos = 0
        for (p in parts) {
            out[pos++] = p.size.toByte()
            p.copyInto(out, pos)
            pos += p.size
        }
        return out
    }

    /** Parses TXT RDATA. Malformed trailing data is ignored; the first occurrence of a key wins. */
    fun parse(bytes: ByteArray, offset: Int = 0, count: Int = bytes.size - offset): Map<String, String> {
        val out = linkedMapOf<String, String>()
        var pos = offset
        val end = offset + count
        while (pos < end) {
            val len = bytes[pos].toInt() and 0xFF
            pos++
            if (pos + len > end) break
            if (len > 0) {
                val entry = bytes.decodeToString(pos, pos + len)
                val eq = entry.indexOf('=')
                val key = if (eq < 0) entry else entry.substring(0, eq)
                val value = if (eq < 0) "" else entry.substring(eq + 1)
                if (key.isNotEmpty() && key !in out) out[key] = value
            }
            pos += len
        }
        return out
    }
}
