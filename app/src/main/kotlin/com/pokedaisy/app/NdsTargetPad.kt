package com.pokedaisy.app

import com.pokedaisy.app.companion.data.BATTLE_INPUT_TARGET_SELECT
import com.pokedaisy.app.companion.data.GEN4_TARGET_GRID

/**
 * The target panel's D-pad drive (a DS game's co-op doubles; tools/pm/movetarget-notes.md §2/§5): a card
 * pick pressed with the buttons, like a player — the synthetic D-pad walks the game's own square cursor
 * to the card's square, then A confirms. No stylus, no ROM patch: presses a real player could press.
 *
 * The walk is the game's own, modeled exactly: a directional press steps one cell, then **skips over
 * removed (dimmed) cells on the same axis until a lit one** — a removed row is crossed in one press —
 * and if the axis runs past its edge with nothing lit, the game restores the old square: the press was
 * rejected. The drive routes with a BFS over that graph ([GEN4_TARGET_GRID], lit = the fast poll's
 * [valid] mask), re-reading between presses; **the read card must move as directed or the press was
 * rejected** — the drive stops, and never presses A on a square it didn't reach.
 *
 * [NdsBattleTaps] (the stylus at the game's own hit regions) stays the primary path — this is the drive
 * for the panel geometries without measured tap regions ([NdsBattleTaps.Layout.targets] empty).
 *
 * Thread model: [selectTarget] / [cancel] from the UI thread; [tick] (once per frame) and [onState] (the
 * fast poll's cadence) from the emu thread. All state behind a lock.
 */
class NdsTargetPad(private val input: GbaInput) {

    /** Where the drive is. */
    private var phase = Phase.IDLE
    private enum class Phase {
        /** Nothing running: no bits, not exclusive. */
        IDLE,
        /** A press is being held for [frames] more frames, then the verdict waits. */
        PRESS,
        /** The press is out; waiting for the fast poll to report its effect ([settle] polls to go). */
        VERIFY,
    }

    /** The wanted card (the panel's reading order 0-4) and the steps taken (logging only). */
    private var want = -1
    private var steps = 0

    /** The card and validity mask the last poll reported, the card the current press started from, and
     * the press itself. */
    private var lastCard = -1
    private var lastValid = 0
    private var cardAtPress = -1
    private var bits = 0
    private var frames = 0
    private var settle = 0
    private var stall = 0
    /** Every frame the drive isn't idle, summed: the backstop that releases the keys when a drive can't
     * finish (a panel that never settles) — the same guard BattleInputController's exclusivity has. */
    private var total = 0

    private val lock = Any()

    /** A pick is steering: the buttons wait. */
    val isBusy: Boolean get() = synchronized(lock) { phase != Phase.IDLE }

    /** A card tap (0-3 the squares, 4 the cancel): steers the game's cursor there, then A. UI thread. */
    fun selectTarget(card: Int) {
        if (card !in 0..4) return
        synchronized(lock) {
            if (phase != Phase.IDLE) return   // one pick at a time, as the stylus path does
            want = card
            stall = 0
            total = 0
            lastCard = -1
            lastValid = 0
            cardAtPress = -1
            bits = 0
            frames = 0
            settle = 0
            phase = Phase.PRESS
        }
    }

    /** Cancels any in-flight drive and releases the keys. */
    fun cancel() {
        synchronized(lock) {
            phase = Phase.IDLE
            bits = 0
            input.setScript(0, false)
        }
    }

    /** The fast poll's card + validity read (emu thread): the verify half of every press. */
    fun onState(state: Int, card: Int, valid: Int) {
        synchronized(lock) {
            if (phase == Phase.IDLE) return
            if (state != BATTLE_INPUT_TARGET_SELECT) {
                // The prompt went away (the pick resolved, a B took it back): done either way.
                phase = Phase.IDLE
                bits = 0
                return
            }
            lastCard = card
            lastValid = valid
        }
    }

    /** Once per real frame, before the key write (emu thread). */
    fun tick() {
        val (bits, exclusive) = synchronized(lock) {
            when (phase) {
                Phase.IDLE -> 0 to false
                Phase.PRESS -> {
                    if (++total > TOTAL_FRAMES) {
                        phase = Phase.IDLE
                        bits = 0
                        input.setScript(0, false)
                        0 to false
                    } else {
                        if (frames == 0) {
                            // Choose the next press now (the state is settled here): the BFS's first step,
                            // A when the cursor already sits on the wanted square.
                            bits = nextBitsLocked()
                            cardAtPress = lastCard
                        }
                        frames++
                        if (frames >= PRESS_FRAMES) {
                            frames = 0
                            settle = VERIFY_SETTLE
                            phase = Phase.VERIFY
                        }
                        bits to true
                    }
                }
                Phase.VERIFY -> {
                    // The verdict comes from the fast poll's card read, [VERIFY_SETTLE] polls after the
                    // press: the card moved (anywhere — the BFS re-routes from where it landed), or a
                    // stall (the walk restored the old square — rejected).
                    if (++total > TOTAL_FRAMES) {
                        phase = Phase.IDLE
                        bits = 0
                        input.setScript(0, false)
                        0 to false
                    } else if (settle > 0) {
                        settle--
                        0 to true
                    } else {
                        val card = lastCard
                        when {
                            card == want -> {
                                // The cursor is on the wanted square: A confirms it (the walk returns 1 on
                                // the A bit and the confirm branch hands the square's value to the battle
                                // controller).
                                phase = Phase.PRESS
                                frames = 0
                                bits = com.pokedaisy.app.companion.data.CoreKey.A
                                cardAtPress = card
                                bits to true
                            }
                            card in 0..4 && card != cardAtPress -> {
                                // A step landed (possibly past the modeled next cell — the skip walk can
                                // cross a removed row in one press): re-route from where it is.
                                stall = 0
                                steps++
                                phase = Phase.PRESS
                                frames = 0
                                0 to true
                            }
                            bits != com.pokedaisy.app.companion.data.CoreKey.A && ++stall > MAX_STALLS -> {
                                phase = Phase.IDLE
                                bits = 0
                                input.setScript(0, false)
                                0 to false
                            }
                            else -> {
                                phase = Phase.PRESS
                                frames = 0
                                0 to true
                            }
                        }
                    }
                }
            }
        }
        input.setScript(bits, exclusive)
    }

    /** The next press, per the game's walk over the current validity: the panel up but the cursor
     * unplaced → any one direction places the game's default square (the first press after the panel
     * opens places, not moves); then the BFS's first step over the skip-walk graph. 0 = nothing to press
     * (the stall guard ends the drive). */
    private fun nextBitsLocked(): Int {
        val k = com.pokedaisy.app.companion.data.CoreKey
        if (lastCard < 0 || lastCard > 4) return k.DOWN   // place the cursor: any one direction
        if (lastCard == want) return 0                     // tick() presses A on the next PRESS phase
        val path = routeLocked(lastCard, want, lastValid)
        return path.firstOrNull()?.let { KEY_OF[it] } ?: 0
    }

    /** The BFS route from card [from] to card [to] over the panel's walk graph: nodes = the lit cells of
     * the 3×2 grid ([GEN4_TARGET_GRID]; a cell is lit when its value is 4 — the cancel bar — or its grid
     * value's bit in [valid] is set; an unread mask (0) lights everything), edges = the game's walk: one
     * cell in the direction, then skipping further removed cells on the same axis until a lit one, a
     * rejected press when the axis runs out. Returns the directions to press in order. */
    private fun routeLocked(from: Int, to: Int, valid: Int): List<Int> {
        fun lit(r: Int, c: Int): Boolean {
            val v = GEN4_TARGET_GRID[2 * r + c].toInt()
            // Bit 4 = the cancel bar (the game's out-of-bounds coarse entry — Gen4Reader's validity doc).
            return valid == 0 || (valid and (1 shl v)) != 0
        }
        // Neighbours per the skip walk: the first lit cell along the axis after the adjacent one.
        fun neighbours(r: Int, c: Int): List<Triple<Int, Int, Int>> {
            val out = ArrayList<Triple<Int, Int, Int>>(4)
            var rr = r - 1
            while (rr >= 0 && !lit(rr, c)) rr--
            if (rr >= 0) out.add(Triple(0, rr, c))
            rr = r + 1
            while (rr <= 2 && !lit(rr, c)) rr++
            if (rr <= 2) out.add(Triple(1, rr, c))
            var cc = c - 1
            while (cc >= 0 && !lit(r, cc)) cc--
            if (cc >= 0) out.add(Triple(2, r, cc))
            cc = c + 1
            while (cc <= 1 && !lit(r, cc)) cc++
            if (cc <= 1) out.add(Triple(3, r, cc))
            return out
        }
        val start = from
        val goal = to
        if (start == goal) return emptyList()
        // BFS over (row, col) cells; the cancel bar's two cells are one node (row 2, either col).
        val prev = HashMap<Int, Int>()          // cell code -> previous cell code
        val dirTo = HashMap<Int, Int>()         // cell code -> the direction pressed into it
        val queue = ArrayDeque<Int>()
        val startRow = start / 2                // cards 0/1 = row 0, 2/3 = row 1, cancel = row 2
        val startCol = if (start == 4) 0 else start % 2
        val goalRow = goal / 2
        val goalCol = if (goal == 4) 0 else goal % 2
        val code = { r: Int, c: Int -> if (r == 2) 4 else 2 * r + c }
        val seen = HashSet<Int>()
        queue.addLast(code(startRow, startCol))
        seen.add(code(startRow, startCol))
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            val r = if (cur == 4) 2 else cur / 2
            val c = if (cur == 4) 0 else cur % 2
            for ((d, nr, ncol) in neighbours(r, c)) {
                val nc = code(nr, ncol)
                if (nc in seen) continue
                seen.add(nc)
                prev[nc] = cur
                dirTo[nc] = d
                if (nc == code(goalRow, goalCol)) {
                    // Walk back to the start, collecting the directions in press order.
                    val dirs = ArrayList<Int>()
                    var at = nc
                    while (at != code(startRow, startCol)) {
                        dirs.add(dirTo[at]!!)
                        at = prev[at]!!
                    }
                    dirs.reverse()
                    return dirs
                }
                queue.addLast(nc)
            }
        }
        return emptyList()
    }

    companion object {
        /** UP/DOWN/LEFT/RIGHT, indexed as [routeLocked]'s directions. */
        private val KEY_OF = intArrayOf(
            com.pokedaisy.app.companion.data.CoreKey.UP, com.pokedaisy.app.companion.data.CoreKey.DOWN, com.pokedaisy.app.companion.data.CoreKey.LEFT, com.pokedaisy.app.companion.data.CoreKey.RIGHT,
        )
        /** Frames a press is held: the walk consumes the just-pressed transition; the hold is harmless. */
        private const val PRESS_FRAMES = 2
        /** Polls (~15 Hz) to wait after a press before its verdict. */
        private const val VERIFY_SETTLE = 2
        /** Stalls a step tolerates before the drive gives up (the game rejected the press: a removed square). */
        private const val MAX_STALLS = 2
        /** The whole drive's frame budget (a walk is a few presses; 300 = 5 s). */
        private const val TOTAL_FRAMES = 300
    }
}
