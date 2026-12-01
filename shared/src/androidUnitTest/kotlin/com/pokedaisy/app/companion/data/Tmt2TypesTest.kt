package com.pokedaisy.app.companion.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Too Many Types 2's ROM-extracted type system (see TypeChartTmt2.kt). */
class Tmt2TypesTest {
    @Test
    fun `renumbered and custom types resolve`() {
        activeGame = GameKind.TMT2
        assertEquals("Fire", typeName(11))
        assertEquals("Steel", typeName(9))
        // The user's Chimchar and its moves, as extracted from the ROM.
        assertEquals(SpeciesTypes(11, 61), speciesTypeDataTmt2[390])
        assertEquals("Monke", typeName(61))
        assertEquals("Sharp", typeName(moveDataTmt2.getValue(10).type)) // Scratch
        assertEquals(40, moveDataTmt2.getValue(10).power)
        assertEquals(11, activeTypeIdByName()["Fire"])
    }

    @Test
    fun `chart matches known pairs`() {
        activeGame = GameKind.TMT2
        assertEquals(200, typeMultiplierPct(11, 13, TYPE_NONE)) // Fire > Grass
        assertEquals(50, typeMultiplierPct(11, 12, TYPE_NONE))  // Fire > Water
        assertEquals(0, typeMultiplierPct(14, 5, TYPE_NONE))    // Electric > Ground
        assertEquals(0, typeMultiplierPct(1, 8, TYPE_NONE))     // Normal > Ghost
    }

    @Test
    fun `species keep their third type`() {
        activeGame = GameKind.TMT2
        // gSpeciesInfo.types[3]: Bulbasaur Grass / Anime / Frog, Charizard Fire / Flying / Anime.
        assertEquals(SpeciesTypes(13, 23, 43), speciesTypeDataTmt2[1])
        assertEquals("Frog", typeName(43))
        assertEquals(SpeciesTypes(11, 3, 23), speciesTypeDataTmt2[6])
        // An unused third (the first repeated in the ROM) isn't stored.
        assertEquals(SpeciesTypes(11, 61), speciesTypeDataTmt2[390])
        assertEquals(listOf("Grass", "Anime", "Frog"), monTypes(13, 23, 43))
        assertEquals(listOf("Fire", "Monke"), monTypes(11, 61, 11))
    }

    @Test
    fun `the third type counts in every matchup`() {
        activeGame = GameKind.TMT2
        // Each attacker against Bulbasaur is the product of its three single-type hits.
        for (atk in typeNamesTmt2.keys) {
            val expected = singleTypeMultiplierPct(atk, 13) * singleTypeMultiplierPct(atk, 23) / 100 *
                singleTypeMultiplierPct(atk, 43) / 100
            assertEquals("${typeName(atk)} vs Bulbasaur", expected, typeMultiplierPct(atk, 13, 23, 43))
            assertEquals(expected, moveMultiplierPct("TACKLE", atk, 13, 23, 43))
        }
        // Some attacker must change once Frog is counted, or this test proves nothing.
        assertTrue(typeNamesTmt2.keys.any { typeMultiplierPct(it, 13, 23, 43) != typeMultiplierPct(it, 13, 23) })
        val m = typeMatchups(13, 23, 43)
        for (x in m.weaknesses + m.resistances + m.immunities)
            assertEquals(typeMultiplierPct(typeIdOf(x.type), 13, 23, 43), x.pct)
        // A repeated third type isn't counted twice.
        assertEquals(typeMultiplierPct(11, 13, 4), typeMultiplierPct(11, 13, 4, 13))
    }

    @Test
    fun `revelation dance hits with the user's first type`() {
        activeGame = GameKind.TMT2
        // TMT2 lists it as DANCE (32), which hits Water / Vibes (12 / 78) for 4x - but a Fire user's hits as Fire.
        assertEquals(400, typeMultiplierPct(32, 12, 78))
        assertEquals(11, moveTypeFor("Revelation Dance", 32, listOf(11, 61)))
        assertEquals(typeMultiplierPct(11, 12, 78), moveMultiplierPct("Revelation Dance", moveTypeFor("Revelation Dance", 32, listOf(11)), 12, 78))
        // An unset first type gives way to the next; no types at all keeps the listed one.
        assertEquals(61, moveTypeFor("REVELATION DANCE", 32, listOf(TYPE_NONE, 61)))
        assertEquals(32, moveTypeFor("Revelation Dance", 32, emptyList()))
        // Other games' spellings, and every other move keeps its own type.
        assertEquals(11, moveTypeFor("Danza Desp.", 1, listOf(11)))
        assertEquals(11, moveTypeFor("Danse Éveil", 1, listOf(11)))
        assertEquals(32, moveTypeFor("Teeter Dance", 32, listOf(11)))
    }

    @Test
    fun `steel is not skipped as mystery`() {
        // Vanilla's id 9 is "???" and typeMatchups skipped it by id; here 9 is
        // Steel, and Fairy is weak to Steel - so it must be listed.
        activeGame = GameKind.TMT2
        val m = typeMatchups(19, 19) // Fairy
        assertTrue(m.weaknesses.any { it.type == "Steel" })
        assertTrue(m.weaknesses.none { it.type == "???" })
    }
}
