package com.pokedaisy.app

import com.pokedaisy.app.companion.data.GameField
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.concurrent.Volatile

/**
 * Multiplatform DS field-state flow and transition-hold tracker matching Android `EmulatorEngine.watchScreens()` and
 * `stepDsHold()` bit-for-bit.
 *
 * Fed on the emulator thread once per frame:
 * - [stepHold] runs immediately after `runFrame()` (before staging/publishing the frame) so the first faded frame is
 *   never shown.
 * - [observeField] updates the debounced DS UI flows ([dsTouchWanted], [dsMenuScreen], [dsMenuApp], [dsWideScene],
 *   [dsDark], [dsTouchBlank]) from `pk_nds_field_bits()`.
 */
class DsFieldStateTracker(
    val hold: DsTransitionHold = DsTransitionHold(),
) {
    val dsTouchWanted = MutableStateFlow(false)
    val dsMenuScreen = MutableStateFlow(false)
    val dsMenuApp = MutableStateFlow(false)
    val dsWideScene = MutableStateFlow(true)
    val dsDark = MutableStateFlow(false)
    val dsTouchBlank = MutableStateFlow(false)
    val dsHolding = MutableStateFlow(false)

    @Volatile var dsHeld: Boolean = false
        private set
    @Volatile var dsHeldFast: Boolean = false
        private set

    private var darkBefore = false
    private var fadeSeen = false
    private var fadeFrames = 0
    private var litFrames = 0
    private var touchFrames = 0
    private var menuFrames = 0
    private var appFrames = 0
    private var wideFrames = 0

    /** Runs right after `runFrame()`, before staging/publishing the frame. Returns true if the hold changed state. */
    fun stepHold(fade: Int, fieldState: Int, quickLoads: Boolean): Boolean {
        val held = hold.step(
            fade = fade,
            state = fieldState,
            inFlow = dsTouchWanted.value || dsMenuScreen.value || dsMenuApp.value,
            on = quickLoads,
        )
        dsHeldFast = held && hold.fast
        if (held == dsHeld) return false
        dsHeld = held
        dsHolding.value = held
        return true
    }

    /** Updates all DS field-state flows from [fieldState] (`pk_nds_field_bits()`). [fade] is the game's fade
     * strength (0 = none, the platform reader's value), [suppressed] the battle strip owning the touch screen
     * (the Project PM fork's touch suppression: the floating window waits). */
    fun observeField(fieldState: Int, battleMenuFloats: Boolean, fade: Int = 0, suppressed: Boolean = false) {
        val dark = fieldState and GameField.DARK_TOP != 0 && fieldState and GameField.DARK_BOTTOM != 0
        val bottomDark = fieldState and GameField.DARK_BOTTOM != 0
        val covered = dark || dsMenuScreen.value && fieldState and GameField.DARK_TOP != 0
        if (dsDark.value != covered) dsDark.value = covered
        if (dsTouchBlank.value != bottomDark) dsTouchBlank.value = bottomDark
        val afterDark = darkBefore && !dark
        darkBefore = dark
        if (dark) return

        // Project PM fork: a running fade isn't "the game wants its touch screen": it's a transition. (Project PM's
        // co-op battle entry leaves the bottom lit while the top fades — which read as the touch flow for ~7 frames
        // at every battle entry, with no battle bit yet to veto it.) Its co-op battle also flashed the bottom square
        // ~7 frames at move selection — the plain TOUCH bit up with no fade involved while the battle buttons already
        // drive the panels: in a battle the plain bit is trusted only with the FADES bit (the battle's own screens,
        // the bag and the party, come as TOUCH | TOUCH_FADES, and those keep showing).
        var want = !suppressed && (
            fieldState and GameField.TOUCH != 0 && fade == 0 &&
                (fieldState and GameField.BATTLE == 0 || fieldState and GameField.TOUCH_FADES != 0) ||
                battleMenuFloats && fieldState and GameField.TOUCH_BATTLE_MENU != 0)
        val fades = fieldState and GameField.TOUCH_FADES != 0
        if (fades && dsTouchWanted.value && bottomDark) {
            dsTouchWanted.value = false
            touchFrames = 0
            fadeSeen = true
            fadeFrames = 0
            litFrames = 0
        }
        if (want && !dsTouchWanted.value && fades) {
            if (bottomDark) {
                fadeSeen = true
                litFrames = 0
            } else {
                litFrames++
            }
            fadeFrames++
            if (!(fadeSeen && litFrames >= FADE_LIT_FRAMES) && fadeFrames < FADE_WAIT_FRAMES) {
                want = false
            }
        } else if (!want) {
            fadeSeen = false
            fadeFrames = 0
            litFrames = 0
        }

        val menu = fieldState and GameField.MENU != 0 &&
            fieldState and (GameField.BATTLE or GameField.TOUCH_ONLY or GameField.TOP_ONLY) == 0
        val app = fieldState and GameField.MENU != 0 && fieldState and GameField.BATTLE == 0
        val wide = fieldState and (GameField.SCREEN or GameField.BATTLE) != 0

        fun settle(flow: MutableStateFlow<Boolean>, v: Boolean, frames: Int): Int {
            if (v == flow.value) return 0
            val n = frames + 1
            if (afterDark || n >= (if (v) TOUCH_ON_FRAMES else TOUCH_OFF_FRAMES)) {
                flow.value = v
                return 0
            }
            return n
        }

        touchFrames = settle(dsTouchWanted, want, touchFrames)
        if (dsTouchWanted.value) {
            fadeSeen = false
            fadeFrames = 0
            litFrames = 0
        }
        menuFrames = settle(dsMenuScreen, menu, menuFrames)
        appFrames = settle(dsMenuApp, app, appFrames)
        wideFrames = settle(dsWideScene, wide, wideFrames)
    }

    /** Ends any active transition hold (core start/stop, state load, or stage change). */
    fun endHold() {
        hold.release()
        dsHeld = false
        dsHeldFast = false
        dsHolding.value = false
    }

    /** Resets all flows and counters to initial defaults (new game / teardown). */
    fun reset() {
        endHold()
        dsTouchWanted.value = false
        dsMenuScreen.value = false
        dsMenuApp.value = false
        dsWideScene.value = true
        dsDark.value = false
        dsTouchBlank.value = false
        darkBefore = false
        fadeSeen = false
        fadeFrames = 0
        litFrames = 0
        touchFrames = 0
        menuFrames = 0
        appFrames = 0
        wideFrames = 0
    }

    companion object {
        /** Frames the game wants its touch screen before it floats in, and frames without before it goes. */
        const val TOUCH_ON_FRAMES = 2
        const val TOUCH_OFF_FRAMES = 6

        /** [GameField.TOUCH_FADES]: frames to wait for the new touch screen's fade before floating it in anyway. */
        const val FADE_WAIT_FRAMES = 90

        /** ...and frames it must stay lit first: the battle's own redraw between the bag and its commands lasts 5. */
        const val FADE_LIT_FRAMES = 12
    }
}
