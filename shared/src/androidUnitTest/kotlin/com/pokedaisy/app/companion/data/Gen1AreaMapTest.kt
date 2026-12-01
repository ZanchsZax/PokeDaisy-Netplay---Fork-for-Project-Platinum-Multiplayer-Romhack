package com.pokedaisy.app.companion.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Red / Blue / Yellow's AREA maps from the player's own carts (skipped without them): the floors of the places players
 * get lost in, the pictures (written to build/gen1-area to look at) and the same answers from every language's cart.
 */
class Gen1AreaMapTest {
    private val dir = File(RETAIL_ROM_DIR).parentFile!!.let { File(it, "gbc") }

    private fun tables(name: String, kind: GameKind): Gen1AreaMap.Tables {
        val f = File(dir, name)
        assumeTrue("$name not on this machine", f.isFile)
        return assertNotNullAndGet(Gen1AreaMap.tablesFor(f.readBytes(), kind))
    }

    private val red get() = tables("Pokemon - Red Version (USA, Europe) (SGB Enhanced).gb", GameKind.RED)
    private val yellow get() = tables("Pokemon - Yellow Version - Special Pikachu Edition (USA, Europe) (CGB+SGB Enhanced).gb", GameKind.YELLOW)

    private fun id(n: Int) = AreaMap.MapId(0, n)
    private fun <T> assertNotNullAndGet(v: T?): T { assertNotNull(v); return v!! }
    private fun labels(t: Gen1AreaMap.Tables, here: Int) = assertNotNullAndGet(Gen1AreaMap.area(t, id(here))).floors.map { it.label }

    @Test
    fun `the places players get lost in, with their floors`() {
        for (t in listOf(red, yellow)) {
            assertEquals(listOf("B2F", "B1F", "1F"), labels(t, 0x3B))                              // Mt. Moon
            assertEquals(listOf("B1F", "1F"), labels(t, 0x52))                                     // Rock Tunnel
            assertEquals((1..7).map { "${it}F" }, labels(t, 0x90))                                 // Pokémon Tower
            assertEquals((1..11).map { "${it}F" }, labels(t, 0xB5))                                // Silph Co.
            assertEquals(listOf("B4F", "B3F", "B2F", "B1F", "1F"), labels(t, 0xC0))                // Seafoam Islands
            assertEquals(listOf("1F", "2F", "3F"), labels(t, 0x6C))                                // Victory Road
            assertEquals(listOf("B4F", "B3F", "B2F", "B1F"), labels(t, 0xC7))                      // Rocket Hideout
            assertEquals(listOf("B1F", "1F", "2F", "3F"), labels(t, 0xA5))                         // Pokémon Mansion
            assertEquals(listOf("B1F", "1F", "2F"), labels(t, 0xE4))                               // Cerulean Cave
            assertTrue(Gen1AreaMap.area(t, id(0x3B))!!.worthShowing)
        }
    }

    @Test
    fun `no area outdoors`() {
        assertNull(Gen1AreaMap.area(red, id(0x00)))   // Pallet Town
        assertNull(Gen1AreaMap.area(red, id(0x0C)))   // Route 1
        assertNull(Gen1AreaMap.area(red, id(0x7A)))   // Celadon Mart: a shop
    }

    @Test
    fun `every area and its floors, drawn`() {
        val out = File("build/gen1-area").apply { mkdirs() }
        for ((name, t) in listOf("red" to red, "yellow" to yellow)) {
            val seen = HashSet<Int>()
            val report = StringBuilder()
            for (m in 0x25 until 0xF8) {
                if (m in seen) continue
                val a = Gen1AreaMap.area(t, id(m)) ?: continue
                a.floors.forEach { seen += it.id.num }
                report.appendLine("%02X %s worth=%s %s".format(m, if (a.worthShowing) "*" else " ", a.worthShowing,
                    a.floors.joinToString { "%02X:%s %dx%d".format(it.id.num, it.label, it.width, it.height) }))
                if (a.worthShowing) for (f in a.floors) {
                    val img = assertNotNullAndGet(Gen1AreaMap.render(t, f.id))
                    assertEquals(f.width * 16 to f.height * 16, img.width to img.height)
                    File(out, "${name}_%02X_${f.label}.png".format(f.id.num)).writeBytes(img.png())
                }
            }
            File(out, "$name.txt").writeText(report.toString())
        }
    }

    @Test
    fun `green`() {
        val t = tables("Pocket Monsters - Green Version (Japan) (En) (v1.0) (LandaR).gb", GameKind.GREEN_JP)
        assertEquals(listOf("B2F", "B1F", "1F"), labels(t, 0x3B))
        assertNotNull(Gen1AreaMap.render(t, id(0x3B)))
    }

    @Test
    fun `every language gives the same areas and pictures`() {
        val en = red
        val others = listOf(
            "Pokemon - Blue Version (USA, Europe) (SGB Enhanced).gb" to GameKind.BLUE,
            "Pokemon - Rote Edition (Germany) (SGB Enhanced).gb" to GameKind.RED,
            "Pokemon - Blaue Edition (Germany) (SGB Enhanced).gb" to GameKind.BLUE,
            "Pokemon - Version Rouge (France) (SGB Enhanced).gb" to GameKind.RED,
            "Pokemon - Version Bleue (France) (SGB Enhanced).gb" to GameKind.BLUE,
            "Pokemon - Versione Rossa (Italy) (SGB Enhanced).gb" to GameKind.RED,
            "Pokemon - Versione Blu (Italy) (SGB Enhanced).gb" to GameKind.BLUE,
            "Pokemon - Edicion Roja (Spain) (SGB Enhanced).gb" to GameKind.RED,
            "Pokemon - Edicion Azul (Spain) (SGB Enhanced).gb" to GameKind.BLUE,
            "Pokemon - Gelbe Edition - Special Pikachu Edition (Germany) (CGB+SGB Enhanced).gb" to GameKind.YELLOW,
        ).map { File(dir, it.first) to it.second }.filter { it.first.isFile }
        assumeTrue("no other Gen 1 cart on this machine", others.isNotEmpty())
        val yen = yellow
        for ((f, kind) in others) {
            val t = assertNotNullAndGet(Gen1AreaMap.tablesFor(f.readBytes(), kind))
            val base = if (kind == GameKind.YELLOW) yen else en
            for (here in listOf(0x3B, 0x52, 0x90, 0xB5, 0xC0, 0x6C)) {
                assertEquals(f.name, Gen1AreaMap.area(base, id(here))?.floors, Gen1AreaMap.area(t, id(here))?.floors)
                assertTrue(f.name, Gen1AreaMap.render(base, id(here))!!.argb.contentEquals(Gen1AreaMap.render(t, id(here))!!.argb))
            }
        }
    }
}
