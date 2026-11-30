package com.pokedaisy.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Project PM online play: room-code sessions through a PMRELAY1 relay server, compatible with the
 * "Host/Join Online Game" options of the Windows melonDS Project PM fork (ComicartOlie's
 * platinum-mp) and its DeSmuME / BizHawk siblings. The native side (cpp/nds/pm/pm_bridge.cpp) syncs
 * the romhack's multiplayer mailboxes in emulated Main RAM once per frame; the emulated DS radio is
 * never touched.
 *
 * The bridge is only meaningful for Project-PM-compatible mailbox romhacks (Platinum co-op hacks
 * that publish the CAFE1234 5678CAFE discovery block in Main RAM). PokeDaisy's GBA/GB titles are
 * untouched, as is the co-op link system (companion.coop), which is a separate transport.
 */
object PmOnline {
    data class Player(val role: Int, val name: String, val pingMs: Int)

    data class Status(
        /** 0 off, 1 hosting, 2 joined */
        val mode: Int,
        val connectedLinks: Int,
        val pending: Boolean,
        val roomCode: String,
        val server: String,
        val message: String,
        val myRole: Int,
        val players: List<Player>,
        /** Bridge counters, for troubleshooting */
        val debug: String,
    ) {
        val isActive get() = mode != 0 || pending
        val isHost get() = mode == 1
    }

    val defaultRelay: String by lazy { getDefaultRelayInternal() }

    /** Resolves the relay (blocking DNS). Call off the main thread. Returns false if the relay can't be resolved. */
    suspend fun host(relay: String, name: String): Boolean =
        withContext(Dispatchers.IO) { hostInternal(relay, sanitizeName(name)) }

    /** Resolves the relay (blocking DNS). Call off the main thread. Returns false if the relay can't be resolved. */
    suspend fun join(relay: String, code: String, name: String): Boolean =
        withContext(Dispatchers.IO) { joinInternal(relay, code.trim().uppercase(), sanitizeName(name)) }

    external fun stop()

    fun getStatus(): Status {
        val raw = try {
            getStatusInternal()
        } catch (_: UnsatisfiedLinkError) {
            return Status(0, 0, false, "", "", "native bridge unavailable", 0, emptyList(), "")
        }
        val players = (1..8).mapNotNull { role ->
            val name = raw[5 + role * 2]
            if (name.isEmpty()) null else Player(role, name, raw[6 + role * 2].toIntOrNull() ?: 0)
        }
        return Status(
            mode = raw[0].toIntOrNull() ?: 0,
            connectedLinks = raw[1].toIntOrNull() ?: 0,
            pending = raw[2] == "1",
            roomCode = raw[3],
            server = raw[4],
            message = raw[5],
            myRole = raw[6].toIntOrNull() ?: 0,
            players = players,
            debug = raw.getOrElse(23) { "" },
        )
    }

    // The relay handshake is a single text line: no line breaks, and the bridge keeps 23 bytes of a name
    private fun sanitizeName(name: String): String {
        return name.replace(Regex("[\\r\\n\\t]"), " ").trim().take(20).ifEmpty { "Android" }
    }

    private external fun hostInternal(relay: String, name: String): Boolean
    private external fun joinInternal(relay: String, code: String, name: String): Boolean
    private external fun getDefaultRelayInternal(): String
    private external fun getStatusInternal(): Array<String>
}
