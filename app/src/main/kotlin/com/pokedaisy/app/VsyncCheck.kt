package com.pokedaisy.app

/**
 * Whether the GL thread's ticks ([EmulatorEngine.onVsync]) really follow the screen's refresh (GitHub #350). They come
 * once per draw, and a draw waits on the swap, which waits on the refresh - on most devices. The Anbernic RG DS
 * (GammaOS, Android 14) swaps without waiting: ~400 ticks a second on a 60 Hz screen, its measured "refresh" anywhere
 * from 70 to 205 Hz, vsync pacing switched on and off on a made-up rate (180 / 3 = 60) and 1x ran at 25-60 fps.
 *
 * Counted in windows of [WINDOW_NANOS]: a window strikes when its ticks per second
 * - outrun the screen: over [FAST] x the fastest mode the display reports (or [UNKNOWN_MAX_HZ] when it reports none)
 *   and not steady (within [STEADY] of the last window's), or over [FAR] x that mode whatever it does - a screen that
 *   runs steadily faster than the modes it reports still ticks with its refresh, which vsync pacing measures; or
 * - jump more than [JUMP] from the last window's while one of the two is past [OVER] x that mode (unknown: both over
 *   [STARVED_HZ]), a rate that never settles. A screen going 60 -> 120 Hz isn't over its own fastest mode, and a GL
 *   thread too busy to keep up only ticks slower, so neither strikes; or
 * - a late-tick share: when the window's rate is the screen's own mode (within [STEADY]), a tick later than
 *   [ODD_FACTOR] x the mode's period missed the refresh it belonged to (the swap handed its frame back late - the
 *   Odin 3 Portal does this constantly outside battles: 10-12 ms gaps among the 8.3 ms ones). [ODD_SHARE] of the
 *   window's ticks late (at least [ODD_MIN] of them - a small window's noise mustn't strike) and the spacing is too
 *   ragged for pacing: at 1x the game runs at ticks / 2 while its audio
 *   makes 59.8 fps worth of samples, and a ragged swap leaves the two fighting (the DRC equilibrium pinned the
 *   game at ~58 fps with periodic holds, and a song change's track stall burst the game to 85 fps with a crack).
 *   Even screens keep well under it (a busy frame now and then is not a pattern).
 * [STRIKES] of the last [RECENT] windows and it's [unreliable]. It isn't for good (1.5.0 kept it for the process, and a
 * false strike left a smooth device on the timer, choppy at 60 fps): [recoverWindows] clean windows in a row and it's
 * reliable again, the next stretch twice as long ([RECOVER_WINDOWS] doubling up to [MAX_RECOVER_WINDOWS]), so a device
 * that strikes now and then doesn't flip every few seconds. A gap of over [GAP_NANOS] (the view paused, the screen off)
 * starts the window over and isn't counted.
 *
 * GL threads (the engine reads [unreliable] from elsewhere through its own volatile copy). One per process (the
 * engine's companion), so a game started again keeps the finding - and two GL threads can tick it at once (the game
 * view attached again starts a new one before the old has stopped): [tick] is synchronized, else [recent] tore
 * (Crashlytics, 1.7.0 beta 1: a ConcurrentModificationException and a null in it, Retroid Pocket Nova).
 */
internal class VsyncCheck {
    var unreliable = false
        private set
    /** Why, for the log; null while it's reliable. */
    var reason: String? = null
        private set
    /** The last whole window's ticks per second (0 = none yet), for the fps line. */
    @Volatile var lastRate = 0.0
        private set
    /** Clean windows in a row it takes to be reliable again after a finding. */
    var recoverWindows = RECOVER_WINDOWS
        private set

    /** The last whole window's late ticks per tick (-1 = not measured: unknown mode, or the rate off the mode),
     * for the fps line. */
    @Volatile var lastLateShare = -1.0
        private set

    private var windowStart = 0L
    private var lastTick = 0L
    private var ticks = 0
    private val deltas = ArrayList<Long>(400)
    private var prevRate = 0.0
    private val recent = ArrayDeque<Boolean>()
    private var clean = 0

    /** One tick at [now] (System.nanoTime); [displayMaxHz] = the display's fastest mode (0 = unknown), asked once a
     * window. Returns [unreliable]. */
    @Synchronized
    fun tick(now: Long, displayMaxHz: () -> Float): Boolean {
        if (lastTick == 0L || now - lastTick > GAP_NANOS) {
            lastTick = now
            windowStart = now
            ticks = 0
            deltas.clear()
            prevRate = 0.0   // a rate from before a pause isn't this one's neighbour
            return unreliable
        }
        val delta = now - lastTick
        lastTick = now
        deltas.add(delta)
        ticks++
        val elapsed = now - windowStart
        if (elapsed < WINDOW_NANOS) return unreliable
        val rate = ticks * 1e9 / elapsed
        windowStart = now
        ticks = 0
        lastRate = rate
        val max = displayMaxHz().toDouble()
        val steady = prevRate > 0 && kotlin.math.abs(rate / prevRate - 1.0) <= STEADY
        val fast = if (max > 0) rate > max * FAR || (rate > max * FAST && !steady) else rate > UNKNOWN_MAX_HZ
        val jumpy = prevRate > 0 && kotlin.math.abs(rate / prevRate - 1.0) > JUMP &&
            (if (max > 0) maxOf(rate, prevRate) > max * OVER else minOf(rate, prevRate) > STARVED_HZ)
        prevRate = rate
        // Late ticks: a gap over a period and a bit of the screen's own mode, as a share of the window. Only when
        // the ticks run at that mode (a screen really below its fastest mode measures its own period, and a
        // dropped tick there is a gap, not a late one).
        val period = if (max > 0) 1e9 / max else 0.0
        val atMode = period > 0 && kotlin.math.abs(rate / max - 1.0) <= STEADY && deltas.isNotEmpty()
        val counted = deltas.size
        val late = if (atMode) deltas.count { it > period * ODD_FACTOR } else 0
        val uneven = late >= counted * ODD_SHARE && late >= ODD_MIN
        lastLateShare = if (atMode) late.toDouble() / counted else -1.0
        deltas.clear()
        val strike = fast || jumpy || uneven
        if (unreliable) {
            clean = if (strike) 0 else clean + 1
            if (clean >= recoverWindows) {
                unreliable = false
                reason = null
                recent.clear()
                clean = 0
                recoverWindows = (recoverWindows * 2).coerceAtMost(MAX_RECOVER_WINDOWS)
            }
            return unreliable
        }
        recent.addLast(strike)
        if (recent.size > RECENT) recent.removeFirst()
        if (recent.count { it } >= STRIKES) {
            unreliable = true
            clean = 0
            val screen = if (max > 0) "%.0f Hz screen".format(java.util.Locale.ROOT, max) else "screen of unknown rate"
            reason = "%d late ticks of %d, %.0f ticks/s %s on a %s".format(
                java.util.Locale.ROOT, late, counted, rate,
                if (fast) "(faster than it)" else if (uneven) "(ragged spacing)" else "(never settling)", screen)
        }
        return unreliable
    }

    companion object {
        const val WINDOW_NANOS = 1_000_000_000L
        const val GAP_NANOS = 100_000_000L
        const val FAST = 1.25
        const val FAR = 2.1
        const val STEADY = 0.05
        const val OVER = 1.1
        const val JUMP = 0.25
        const val UNKNOWN_MAX_HZ = 250.0
        const val STARVED_HZ = 50.0
        const val ODD_FACTOR = 1.15
        const val ODD_SHARE = 0.08
        const val ODD_MIN = 6
        const val STRIKES = 2
        const val RECENT = 4
        const val RECOVER_WINDOWS = 10
        const val MAX_RECOVER_WINDOWS = 160
    }
}
