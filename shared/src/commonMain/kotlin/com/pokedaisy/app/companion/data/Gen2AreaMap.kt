package com.pokedaisy.app.companion.data

import kotlin.concurrent.Volatile

/**
 * AREA maps (AreaMap.kt) on Gold, Silver and Crystal, in every language: a cave or building drawn whole from the cart, with
 * its other floors. Read from the ROM itself ([Gen1Dex.rom]), the colours from the game's own BG palettes (wBGPals1, WRAM
 * bank 5), so nothing is bundled.
 *
 * The games keep a map the same way (pret's pokecrystal / pokegold): MapGroupPointers (bank 0x25) -> a 9-byte map header
 * (+0 attributes bank, +1 tileset, +2 environment, +3 attributes, +5 landmark), the attributes (+1 height, +2 width in
 * 32 x 32 blocks, +3 blocks bank and pointer, +6 scripts bank, +9 events), the events (2 filler bytes, the warp count,
 * warps of {y, x, warp, group, number}), and a tileset of 15 bytes (graphics LZ bank + pointer, metatiles bank + pointer
 * of 16 tile ids a block, collision, animation, NULL, palette map: a palette a tile, two to a byte). A tile id under 0x60
 * is the graphics' tile, 0x80 and up its second half (the VRAM bank 1 copy), 0x60-0x7F the font (left see-through).
 *
 * An area is the maps joined by warps that share the landmark and aren't a town or route. Gen 2 has no floor numbers:
 * the floors are numbered in the maps' order (the game's own: Sprout Tower 1F, 2F, 3F). A floor's size and the screen
 * are in steps (16 pixels; a block is 2 x 2), so the picture is 16 pixels a step like Gen 3's metatiles and the player's
 * head goes where the GBA's does.
 */
object Gen2AreaMap {
    /** Where a cart keeps its maps: MapGroupPointers (a ROM offset) and how many groups, the Tilesets table (found in
     * its bank), the palette maps' bank. */
    class Tables internal constructor(
        val rom: ByteArray, val mapGroups: Int, val groups: Int, val tilesets: Int, val tilesetCount: Int, val palBank: Int,
    )

    private class Layout(val mapGroups: Int, val tilesetBank: Int, val palBank: Int)

    /** Crystal (every language) and Gold / Silver: pk_wide_gb.c's GB_ROMS rows. */
    private fun layoutFor(kind: GameKind): Layout? = when (kind) {
        GameKind.CRYSTAL -> Layout(off(0x25, 0x4000), 0x13, 0x13)
        GameKind.GOLD, GameKind.SILVER -> Layout(off(0x25, 0x40ED), 0x05, 0x02)
        else -> null
    }

    @Volatile private var cachedFor: ByteArray? = null
    @Volatile private var cachedKind: GameKind? = null
    @Volatile private var cached: Tables? = null

    /** The running cart's tables, or null (another game, no ROM, or ones that don't read). */
    fun tables(): Tables? {
        val rom = Gen1Dex.rom ?: return null
        val kind = activeGame
        if (cachedFor === rom && cachedKind == kind) return cached
        val t = layoutFor(kind)?.let { tablesOf(rom, it) }
        cached = t
        cachedKind = kind
        cachedFor = rom
        return t
    }

    fun romChanged() {
        cachedFor = null
        cached = null
    }

    /** [rom]'s tables for a Crystal ([crystal]) or Gold / Silver cart; tests. */
    fun tablesFor(rom: ByteArray, crystal: Boolean): Tables? =
        tablesOf(rom, layoutFor(if (crystal) GameKind.CRYSTAL else GameKind.GOLD)!!)

    private fun tablesOf(rom: ByteArray, l: Layout): Tables? = runCatching {
        val first = u16(rom, l.mapGroups)
        val groups = (first - (0x4000 + l.mapGroups % 0x4000)) / 2
        if (groups !in 10..40) return null
        val (at, n) = findTilesets(rom, l.tilesetBank) ?: return null
        Tables(rom, l.mapGroups, groups, at, n, l.palBank)
    }.getOrNull()

    /** The Tilesets table: the longest run of 15-byte records in [bank] that read as tilesets (three bank + pointer
     * pairs into ROM, the NULL word, a palette map pointer). Crystal: 37 at 0x13:5596 (0x13:55A5 in German). */
    private fun findTilesets(rom: ByteArray, bank: Int): Pair<Int, Int>? {
        fun ok(o: Int): Boolean {
            if (o + 15 > rom.size) return false
            for (k in intArrayOf(0, 3, 6)) {
                val b = u8(rom, o + k)
                val p = u16(rom, o + k + 1)
                if (b !in 1 until 0x80 || p !in 0x4000 until 0x8000) return false
            }
            return u16(rom, o + 11) == 0 && u16(rom, o + 13) in 0x4000 until 0x8000
        }
        var best = -1
        var bestN = 0
        val start = bank * 0x4000
        var o = start
        while (o < start + 0x4000) {
            var n = 0
            while (ok(o + 15 * n)) n++
            if (n > bestN) { best = o; bestN = n }
            o += if (n > 0) 15 * n else 1
        }
        return if (bestN >= 20) best to bestN else null
    }

    private class Info(
        val id: AreaMap.MapId, val tileset: Int, val env: Int, val landmark: Int,
        val width: Int, val height: Int, val blocks: Int, val warps: List<AreaMap.MapId>,
    )

    private fun header(t: Tables, id: AreaMap.MapId): Int? {
        if (id.group !in 1..t.groups || id.num < 1) return null
        val list = off(0x25, u16(t.rom, t.mapGroups + 2 * (id.group - 1)))
        // A group ends where the next one starts (the groups' maps sit in order after the pointers).
        val end = (1..t.groups).map { off(0x25, u16(t.rom, t.mapGroups + 2 * (it - 1))) }.filter { it > list }.minOrNull()
        val h = list + 9 * (id.num - 1)
        if (end != null && h + 9 > end) return null
        return h
    }

    private fun info(t: Tables, id: AreaMap.MapId): Info? = runCatching {
        val h = header(t, id) ?: return null
        val rom = t.rom
        val attrBank = u8(rom, h)
        val attrPtr = u16(rom, h + 3)
        val ts = u8(rom, h + 1)
        if (attrBank !in 1 until 0x80 || attrPtr !in 0x4000 until 0x8000 || ts >= t.tilesetCount) return null
        val a = off(attrBank, attrPtr)
        val height = u8(rom, a + 1)
        val width = u8(rom, a + 2)
        if (width !in 1..MAX_SIDE || height !in 1..MAX_SIDE) return null
        val blocks = off(u8(rom, a + 3), u16(rom, a + 4))
        if (blocks + width * height > rom.size) return null
        val ev = off(u8(rom, a + 6), u16(rom, a + 9)) + 2
        val n = u8(rom, ev)
        val warps = if (n > MAX_WARPS) emptyList() else (0 until n).map {
            AreaMap.MapId(u8(rom, ev + 1 + 5 * it + 3), u8(rom, ev + 1 + 5 * it + 4))
        }
        Info(id, ts, u8(rom, h + 2), u8(rom, h + 5), width, height, blocks, warps)
    }.getOrNull()

    /** The area around [here]; null in a town or on a route, or where the map can't be read. */
    fun area(t: Tables, here: AreaMap.MapId): AreaMap.Area? {
        val start = info(t, here) ?: return null
        if (start.env in OUTDOOR) return null
        val found = LinkedHashMap<AreaMap.MapId, Info>()
        val queue = ArrayDeque<AreaMap.MapId>().apply { add(here) }
        while (queue.isNotEmpty() && found.size < MAX_MAPS) {
            val id = queue.removeFirst()
            if (id in found) continue
            val m = if (id == here) start else info(t, id) ?: continue
            if (m.env in OUTDOOR || m.landmark != start.landmark) continue
            found[id] = m
            for (w in m.warps) if (w !in found) queue += w
        }
        val maps = found.values.map {
            AreaMap.MapInfo(it.id, 0, 0, it.width * 2, it.height * 2, it.landmark, it.env, null, it.warps)
        }
        return AreaMap.Area(here, start.landmark, AreaMap.floors(maps, here, SCREEN_W, SCREEN_H))
    }

    /**
     * Map [id] drawn whole, a step 16 x 16 pixels (a block 32 x 32), in the BG palettes [read] finds in wBGPals1 (the
     * map's environment and time of day as the game loaded them; grey shades if they read empty). Null when it can't be read.
     */
    fun render(t: Tables, id: AreaMap.MapId, read: (Long, Int) -> ByteArray): RomArt.Image? = runCatching {
        val m = info(t, id) ?: return null
        val rom = t.rom
        val ts = t.tilesets + 15 * m.tileset
        val gfx = Gen2Lz.decompress(rom, off(u8(rom, ts), u16(rom, ts + 1)), max = 0x2000) ?: return null
        val meta = off(u8(rom, ts + 3), u16(rom, ts + 4))
        val palMap = off(t.palBank, u16(rom, ts + 13))
        val colors = palettes(runCatching { read(wramx(5, 0xD000), 64) }.getOrNull())
        val img = RomArt.Image(m.width * 32, m.height * 32)
        val cache = HashMap<Int, IntArray>()
        fun block(b: Int): IntArray = cache.getOrPut(b) {
            val px = IntArray(32 * 32)
            for (ty in 0 until 4) for (tx in 0 until 4) {
                val tile = u8(rom, meta + b * 16 + ty * 4 + tx)
                val g = when {
                    tile < 0x60 -> tile
                    tile >= 0x80 -> 0x60 + (tile and 0x7F)
                    else -> continue
                }
                if (g * 16 + 16 > gfx.size) continue
                val pb = u8(rom, palMap + (tile shr 1))
                val p = (if (tile and 1 != 0) pb shr 4 else pb) and 7
                for (y in 0 until 8) {
                    val lo = gfx[g * 16 + 2 * y].toInt() and 0xFF
                    val hi = gfx[g * 16 + 2 * y + 1].toInt() and 0xFF
                    for (x in 0 until 8) {
                        val c = ((lo shr (7 - x)) and 1) or (((hi shr (7 - x)) and 1) shl 1)
                        px[(ty * 8 + y) * 32 + tx * 8 + x] = colors[p * 4 + c]
                    }
                }
            }
            px
        }
        for (by in 0 until m.height) for (bx in 0 until m.width) {
            // The games double a block id into 8 bits: one over 127 wraps (pk_wide_gb.c's gbBlock).
            val px = block(u8(rom, m.blocks + by * m.width + bx) and 0x7F)
            for (y in 0 until 32) px.copyInto(img.argb, (by * 32 + y) * img.width + bx * 32, y * 32, y * 32 + 32)
        }
        img
    }.getOrNull()

    /** wBGPals1's 8 palettes of 4 BGR555 colours as ARGB; all zero (not loaded) = four grey shades in each. */
    private fun palettes(b: ByteArray?): IntArray {
        if (b == null || b.size < 64 || b.all { it.toInt() == 0 }) {
            val grey = intArrayOf(0xFFF8F8F8.toInt(), 0xFFA8A8A8.toInt(), 0xFF585858.toInt(), 0xFF101010.toInt())
            return IntArray(32) { grey[it % 4] }
        }
        return IntArray(32) {
            val c = (b[2 * it].toInt() and 0xFF) or ((b[2 * it + 1].toInt() and 0xFF) shl 8)
            fun ch(v: Int) = (v shl 3) or (v shr 2)
            (0xFF shl 24) or (ch(c and 31) shl 16) or (ch((c shr 5) and 31) shl 8) or ch((c shr 10) and 31)
        }
    }

    private fun off(bank: Int, addr: Int) = if (addr < 0x4000) addr else bank * 0x4000 + (addr - 0x4000)
    private fun u8(b: ByteArray, o: Int) = b[o].toInt() and 0xFF
    private fun u16(b: ByteArray, o: Int) = u8(b, o) or (u8(b, o + 1) shl 8)

    /** A map header's environment: TOWN 1, ROUTE 2 (INDOOR 3, CAVE 4, 5, GATE 6, DUNGEON 7 are inside). */
    private val OUTDOOR = setOf(0, 1, 2)
    /** The Game Boy's screen in steps. */
    private const val SCREEN_W = 10
    private const val SCREEN_H = 9
    private const val MAX_SIDE = 64
    private const val MAX_WARPS = 32
    private const val MAX_MAPS = 64
}
