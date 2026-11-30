package com.pokedaisy.app.companion.data

import java.io.File
import java.io.RandomAccessFile

/**
 * Project PM (Platinum Multiplayer, "ProjectPMSetup" builds, mapped here: 0.4.8): the co-op Platinum
 * romhack whose online play PokeDaisy bridges (app.PmOnline, nds/pm/pm_bridge.cpp). Like Renegade
 * Platinum it's retail Platinum (USA rev 1) edited in place - its header is the retail cart's (CPUE
 * rev 1, the same "POKEMON PL" title), its save, party, bag, field and town-map structs read as
 * Platinum's ([GEN4_PLATINUM_US]'s addresses) - so it runs as [GameKind.PLATINUM] on Platinum's
 * reader unchanged. It's told apart from retail and from Renegade by its multiplayer mailboxes: the
 * discovery block the bridge syncs (the CAFE1234 5678CAFE magic) sits in the cart's code at fixed
 * offsets ([SIG_1_OFFSET] / [SIG_2_OFFSET]), which neither retail nor any other Platinum build has.
 * Another PM build (an update, an unpatched save tool re-ordered code) fails the check and reads as
 * plain Platinum - the companion's reads all still work; only the online bridge and this label miss.
 */
object ProjectPM {
    const val CODE = "CPUE"
    const val REV = 1
    /** The build mapped: 0.4.8 (the November 2 fix, "Revision" re-pack). */
    const val V0_4_8_SHA1 = "dc31b39349b5863af4bc860bffee54f3c5102337"

    /** The multiplayer mailboxes' discovery block, in the cart's code: two magic words 12 bytes apart
     * (the block reads "CAFE1234 ... 5678CAFE", with pointers between them). A 4-byte read at either
     * offset, little-endian. Retail Platinum's bytes there are its own code - it never matches. */
    const val SIG_1_OFFSET = 0x442FDCL
    const val SIG_1 = 0xCAFE1234L
    const val SIG_2_OFFSET = 0x442FE8L
    const val SIG_2 = 0x5678CAFEL

    /** Whether [read] (cart offset, length) is this build's cart. */
    fun matches(read: (Long, Int) -> ByteArray?): Boolean {
        val code = read(0x0C, 4)?.takeIf { it.size == 4 } ?: return false
        if (String(code, Charsets.US_ASCII) != CODE) return false
        if (read(0x1E, 1)?.firstOrNull()?.toInt() != REV) return false
        val a = read(SIG_1_OFFSET, 4)?.takeIf { it.size == 4 } ?: return false
        if (u32le(a, 0) != SIG_1) return false
        val b = read(SIG_2_OFFSET, 4)?.takeIf { it.size == 4 } ?: return false
        return u32le(b, 0) == SIG_2
    }

    /** [matches] on a plain ROM file. */
    fun matches(rom: File): Boolean = runCatching {
        RandomAccessFile(rom, "r").use { f ->
            matches { off, len -> if (off + len > f.length()) null else ByteArray(len).also { f.seek(off); f.readFully(it) } }
        }
    }.getOrDefault(false)

    private fun u32le(b: ByteArray, at: Int): Long =
        (b[at].toLong() and 0xFF) or ((b[at + 1].toLong() and 0xFF) shl 8) or
            ((b[at + 2].toLong() and 0xFF) shl 16) or ((b[at + 3].toLong() and 0xFF) shl 24)

    // --- The wild-encounter table, read live from RAM ---

    /** The overworld FieldSystem's static (pk_nds_field.cpp's PLATINUM_PM; retail's sits elsewhere,
     *  so only this build's cart reads there). It holds through battles and menus. */
    const val FIELD_SYSTEM = 0x021CE4A8L
    /** FieldSystem.mapHeaderData (the map's events + its WildEncounters, loaded on entering the map). */
    const val MAP_HEADER_DATA_OFF = 0x14
    /** MapHeaderData.wildEncounters: the whole 424-byte WildEncounters the game copied verbatim from its
     *  NARC on entering the map (byte-identical to the cart's entry, checked on Eterna Forest (N) and
     *  Route 205's 0.4.8 captures). Reading it live means every map works, PM's added headers (593+)
     *  included - the GUIDE's static retail tables (GuideGen4) show retail's species on this hack. */
    const val WILD_TABLE_OFF = 0x920
    const val WILD_TABLE_SIZE = 0x1A8

    private const val MAIN_RAM = 0x02000000L
    private const val MAIN_RAM_END = 0x02400000L

    /** The wild table the running map has loaded right now: [WILD_TABLE_SIZE] bytes from
     *  MapHeaderData+0x920 (read through [read], a MemoryReader), or null outside the overworld
     *  (boot, title) or with the pointers not live. */
    fun readWildTable(read: (Long, Int) -> ByteArray): ByteArray? {
        val fs = u32le(read(FIELD_SYSTEM, 4), 0)
        if (fs !in MAIN_RAM until MAIN_RAM_END - 0x10000) return null
        val mhd = u32le(read(fs + MAP_HEADER_DATA_OFF, 4), 0)
        if (mhd !in MAIN_RAM until MAIN_RAM_END - WILD_TABLE_SIZE) return null
        val raw = read(mhd + WILD_TABLE_OFF, WILD_TABLE_SIZE)
        return raw.takeIf { it.size == WILD_TABLE_SIZE }
    }

    /** The time of day the grass list is read for ([GEN4_VAR_HOUR]'s hour): 0 morning, 1 day, 2 night,
     *  the DS games' own (gf_rtc.c: 4:00-9:59, 10:00-19:59, 20:00-3:59). */
    fun timeOfDay(hour: Int): Int = when (hour) {
        in 4..9 -> 0
        in 10..19 -> 1
        else -> 2
    }

    /** [raw] (a [WILD_TABLE_SIZE] byte WildEncounters) as the HUD reads a map's encounters, with the
     *  grass list for [timeOfDay] (0 morning, 1 day, 2 night; [ProjectPM.timeOfDay]).
     *
     *  The entry (106 u32 words, mapped from live captures and byte-checked against the cart's NARC;
     *  structurally retail's decomp struct with PM's own data): w0 the grass rate; w1..24 the 12 grass
     *  slots (min level, species) - the base list, what morning shows; w25..26 the swarm's 2 species;
     *  w27..28 and w29..30 the day and night pairs that replace the grass's slots 2 and 3 in their
     *  time of day (WildEncounters_ReplaceTimedEncounters' slots, 10% each - Route 205: day Lotad×2,
     *  night Volbeat + Illumise, the sheet's and the Pokétch's own 20%s); w31..34 the Poké Radar's 4
     *  species; w51 the surf rate; w52..61 the 5 surf slots ((min << 8 | max), species); w73 / w84 /
     *  w95 the old / good / super rod's bite rates (retail's 25 / 50 / 75; 0 = no fishing, Eterna
     *  Forest); each followed by 5 rod slots in the surf slots' packing. The Poké Radar's species ride the
     *  grass slots 4, 5, 10, 11 on hard shakes — their levels are those slots', their weights 10/10/1/1
     *  (22% together; the radar/honey notes, tools/pm). The honey trees read their own NARC (also in the
     *  notes): the panel shows a map's tree pool from the compiled table + PM's groups. */
    fun parseWildTable(raw: ByteArray, timeOfDay: Int): MapEncounters? {
        if (raw.size < WILD_TABLE_SIZE) return null
        fun w(i: Int) = u32le(raw, i * 4).toInt()
        fun slot(i: Int): Pair<Int, Int>? = w(i).let { lv -> w(i + 1).takeIf { it in 1..493 }?.let { lv to it } }
        val grassSlots: List<Pair<Int, Int>?> = (0 until 12).map { slot(1 + it * 2) }
        val pair = when (timeOfDay) {
            1 -> 27
            2 -> 29
            else -> -1
        }
        val grass = grassSlots.mapIndexed { i, s ->
            // The time's pair replaces slots 2 and 3 where it has a species. (Morning has no pair:
            // the base list shows as is — a -1 here read w(-1) and crashed on every morning hour.)
            val (min, species) = s ?: return@mapIndexed null
            val sp = if (i in 2..3 && pair >= 0) w(pair + (i - 2)).takeIf { it in 1..493 } ?: species else species
            EncounterSlot(sp, min, min, LAND_ODDS.getOrElse(i) { 0 })
        }.filterNotNull().filter { it.percent > 0 }
        fun packedSlots(at: Int, count: Int, odds: List<Int>): List<EncounterSlot> =
            (0 until count).mapNotNull { i ->
                val levels = w(at + i * 2)
                val sp = w(at + i * 2 + 1)
                if (sp !in 1..493 || levels == 0) return@mapNotNull null
                val min = levels ushr 8
                val max = (levels and 0xFF).takeIf { it >= min } ?: min
                EncounterSlot(sp, min, max, odds.getOrElse(i) { 0 })
            }
        val surfRate = w(51)
        val surf = packedSlots(52, 5, WATER_ODDS)
        val rods = listOf(
            w(73) to packedSlots(74, 5, OLD_ROD_ODDS),
            w(84) to packedSlots(85, 5, ROD_ODDS),
            w(95) to packedSlots(96, 5, ROD_ODDS),
        )
        // The Poké Radar: its 4 species are planted onto the runtime grass slots 4, 5, 10, 11 on hard
        // shakes, inheriting those slots' single levels; the slot-draw weights make the four together
        // 10 + 10 + 1 + 1 = 22% (the game's own Pokétch numbers — the radar/honey notes, tools/pm).
        val radarSlots = intArrayOf(4, 5, 10, 11)
        val radarOdds = listOf(10, 10, 1, 1)
        val radar = (0 until 4).mapNotNull { i ->
            w(31 + i).takeIf { it in 1..493 }?.let { sp ->
                val (lv, _) = grassSlots.getOrNull(radarSlots[i]) ?: return@let null
                EncounterSlot(sp, lv, lv, radarOdds[i])
            }
        }
        return MapEncounters(
            grass = if (w(0) == 0) emptyList() else grass,
            water = if (surfRate == 0) emptyList() else surf,
            rockSmash = emptyList(),
            oldRod = if (rods[0].first == 0) emptyList() else rods[0].second,
            goodRod = if (rods[1].first == 0) emptyList() else rods[1].second,
            superRod = if (rods[2].first == 0) emptyList() else rods[2].second,
            radar = radar,
        )
    }

    /** The slot roll odds, Platinum's own (wild_encounters.c's ChooseWildMonIndex_*, the code's
     *  constants, not the table's): the same GuideGen4 lists, whose display the Pokétch matches. */
    private val LAND_ODDS = listOf(20, 20, 10, 10, 10, 10, 5, 5, 4, 4, 1, 1)
    private val WATER_ODDS = listOf(60, 30, 5, 4, 1)
    private val ROD_ODDS = listOf(40, 40, 15, 4, 1)
    private val OLD_ROD_ODDS = listOf(60, 30, 5, 4, 1)

    /** The honey trees: tree id = the index in the game's compiled sHoneyTreeMapHeaderIDs (overlay 5,
     *  byte-identical in PM) — the map header each tree stands on. A map header not in the list has no
     *  tree (PM's added headers 593+ never do). Species: PM 0.4.8's groups A/B/C (encdata_ex's members
     *  2/3/4, read and verified in tools/pm/radar-notes.md), drawn at 40/20/20/10/5/5 per slot; the
     *  group roll: a normal tree 70% A / 20% B / 10% none, a Munchlax tree 70% B / 20% A / 9% none /
     *  1% C (the Munchlax trees are the four bytes of tid | sid<<16 mod 21, de-duplicated). */
    val HONEY_TREE_MAP_HEADERS = intArrayOf(
        347, 349, 350, 353, 354, 356, 362, 363, 366, 367, 371, 373, 380, 382, 388, 392, 395, 200, 202, 204, 256,
    )
    private val HONEY_GROUP_A = intArrayOf(415, 265, 412, 438, 190, 190)      // Burmy, Wurmple->PM: Burmy, Combee, Spinarak, Cherubi, Teddiursa, Aipom
    private val HONEY_GROUP_B = intArrayOf(412, 438, 190, 446, 469, 214)      // Burmy, Combee, Aipom, Munchlax, Pinsir, Heracross
    private val HONEY_GROUP_C = intArrayOf(446, 446, 446, 446, 446, 446)      // Munchlax x6
    private val HONEY_SLOT_ODDS = listOf(40, 20, 20, 10, 5, 5)

    /** The current map's honey tree: its id in [HONEY_TREE_MAP_HEADERS], or -1. */
    fun honeyTree(mapHeader: Int) = HONEY_TREE_MAP_HEADERS.indexOf(mapHeader)

    /** The tree's pool as EncounterSlots: every species of every reachable group with its combined
     *  percent (the group roll x the slot roll, summed over the groups), levels 5..15 (rolled at the
     *  encounter; the rare-lead mons force 15). [munchlaxTrees]: this save's four, from its TID/SID. */
    fun honeyPool(tree: Int, munchlaxTrees: Set<Int>): List<EncounterSlot> {
        if (tree !in HONEY_TREE_MAP_HEADERS.indices) return emptyList()
        val isMunchlax = tree in munchlaxTrees
        // (group, percent): a normal tree 70/20/10-none; a Munchlax tree 20/70/1/9-none.
        val groups: List<Pair<Int, Int>> = if (isMunchlax) listOf(0 to 20, 1 to 70, 2 to 1) else listOf(0 to 70, 1 to 20)
        val perSpecies = LinkedHashMap<Int, Int>()
        for ((g, pct) in groups) {
            val table = when (g) { 0 -> HONEY_GROUP_A; 1 -> HONEY_GROUP_B; else -> HONEY_GROUP_C }
            for ((slot, sp) in table.withIndex()) {
                perSpecies[sp] = (perSpecies[sp] ?: 0) + pct * HONEY_SLOT_ODDS[slot] / 100
            }
        }
        return perSpecies.map { (sp, pct) -> EncounterSlot(sp, 5, 15, pct) }.sortedByDescending { it.percent }
    }

    /** This save's four Munchlax trees: the bytes of tid | sid<<16, each mod 21, de-duplicated by
     *  incrementing with wraparound (honey_tree.c's IsMunchlaxTree). */
    fun munchlaxTrees(tid: Int, sid: Int): Set<Int> {
        val v = tid or (sid shl 16)
        val trees = LinkedHashSet<Int>()
        for (shift in 0 until 32 step 8) {
            var t = ((v ushr shift) and 0xFF) % HONEY_TREE_MAP_HEADERS.size
            while (!trees.add(t)) t = (t + 1) % HONEY_TREE_MAP_HEADERS.size
        }
        return trees
    }
}
