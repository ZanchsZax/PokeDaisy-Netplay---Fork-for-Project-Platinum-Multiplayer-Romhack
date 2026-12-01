package com.pokedaisy.app.companion.data

import kotlin.concurrent.Volatile

/**
 * The move-data table's TARGET field, read straight from the cart's ROM (tools/pm/waza-notes.md):
 * move k's 16-byte entry sits at file offset 0x3ABBCF6 + 16k in Project PM 0.4.8, its target u16 at +6.
 * The target bitmask decides which squares of the doubles' target panel are valid:
 * 0x0000 selected (per-target effect checks — the counter stands in), 0x0004 the foes as one,
 * 0x0008 everything but the user, 0x0010 the user's side, 0x0100 the ally, 0x0001 the user.
 *
 * The table is verified once per session by move 1's (Pound) first bytes — PM's file ids moved with
 * its rebuild, so a hardcoded offset without the check would silently read garbage on another build
 * (and then the counter stands in, like the unverified case).
 */
object WazaTable {
    const val BASE = 0x3ABBCF6          // move 0's entry in PM 0.4.8's ROM file
    private const val STRIDE = 16
    private const val TGT_OFF = 6
    private val POUND = byteArrayOf(0x00, 0x28, 0x00, 0x64, 0x23)

    @Volatile private var verified = false

    /** The move's target bitmask, or -1 (the table didn't verify / the read failed). */
    fun target(moveId: Int): Int {
        if (moveId !in 1..467) return -1
        if (!verified) {
            val head = EmulatorCore.current.readBytes(0x08000000L + BASE + STRIDE, 5)
            verified = head != null && head.size >= 5 && head.copyOfRange(0, 5).contentEquals(POUND)
            if (!verified) return -1
        }
        val e = EmulatorCore.current.readBytes(0x08000000L + BASE + STRIDE * moveId + TGT_OFF, 2) ?: return -1
        return if (e.size >= 2) (e[0].toInt() and 0xFF) or ((e[1].toInt() and 0xFF) shl 8) else -1
    }
}
