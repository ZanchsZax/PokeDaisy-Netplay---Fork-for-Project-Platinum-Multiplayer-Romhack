package com.pokedaisy.app.ios

import com.pokedaisy.app.NdsBattleTaps
import com.pokedaisy.app.companion.BattleInput
import com.pokedaisy.app.companion.data.GameKind
import com.pokedaisy.app.companion.data.Gen4Battle
import com.pokedaisy.app.companion.data.InProcessReader
import com.pokedaisy.app.companion.data.MemoryReader
import com.pokedaisy.app.companion.data.SnapshotView
import com.pokedaisy.app.companion.data.gen4ConfigFor
import com.pokedaisy.app.companion.data.gen4SwitchSlot
import com.pokedaisy.app.companion.data.isHgss
import com.pokedaisy.app.companion.data.originHeartGold

/** Gen 4 DS battle config supporting stylus party switches (HeartGold/SoulSilver, matching Android PokeDaisyActivity). */
internal fun iosDsSwitchBattle(game: GameKind?): Gen4Battle? {
    if (!game.isHgss) return null
    return gen4ConfigFor(game)?.battle?.takeIf { it.offBattleInput != 0 && !originHeartGold }
}

/**
 * iOS [BattleInput] backed by shared [NdsBattleTaps] for Gen 4 and Gen 5 DS battles, matching Android's
 * `PokeDaisyActivity.battleInput` (closes floating companion window on action != FIGHT, moves, and switches).
 */
internal fun createIosDsBattleInput(
    taps: NdsBattleTaps,
    audioSilent: () -> Boolean,
    snapshot: () -> SnapshotView,
    closeCompanionWindow: () -> Unit,
    reader: MemoryReader = InProcessReader,
): BattleInput = object : BattleInput {
    override val menuCursor: Int get() = -1
    override val busy: Boolean get() = taps.busy
    override val gameSilent: Boolean get() = audioSilent()
    override val canSwitch: Boolean get() = taps.layout.partySlots != null && iosDsSwitchBattle(snapshot().game) != null

    override fun selectAction(actionIndex: Int) {
        if (actionIndex != 0) closeCompanionWindow()
        taps.selectAction(actionIndex)
    }

    override fun selectMove(moveIndex: Int) {
        closeCompanionWindow()
        taps.selectMove(moveIndex)
    }

    override fun back() {
        taps.back()
    }

    override fun switchTo(personality: Long) {
        closeCompanionWindow()
        val battle = iosDsSwitchBattle(snapshot().game) ?: return
        val place = runCatching { gen4SwitchSlot(reader, battle, personality) }.getOrNull() ?: return
        taps.switchTo(place)
    }
}
