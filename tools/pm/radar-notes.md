# The WILD panel's two leftovers — the Poké Radar's levels/weights, and the honey trees

Established 2026-11-14 against the clean Platinum ROM, PM 0.4.8 (SHA-1 `dc31b393…`, the mapped
build) and the ss6/ss7 MainRAM captures (`59ac4412/`), with the pret/pokeplatinum decomp
(`src/overlay006/wild_encounters.c`, `src/overlay005/honey_tree.c`, `src/pokeradar.c`,
`src/narc.c`) as the map — every claim below was also checked in the **binary**
(capstone disassembly of retail ov5 / ARM9) so the decomp's C can't lie to us.

Proof script: `python radar-honey-probe.py` (run from `tools/pm/`; needs the two ROMs +
`59ac4412/ss6`, `ss7`). It asserts everything in §1–§4 live. `ndsfile.py` carries the NDS/NARC
reader (with the §5 gotcha fixed).

TL;DR:
1. **The radar's levels/weights are not stored anywhere — they are DERIVED.** The 4 radar
   species (w31..34) are planted onto the runtime grass **slots 4, 5, 10, 11**, inheriting
   those slots' single levels and the slot-draw weights **10% / 10% / 1% / 1% = 22%**.
   Route 205 (N): slots 4,5 = lv 14, slots 10,11 = lv 15 → *Yanma 14-15, 22%*, exactly what
   the sheet's ENCOUNTERS tab shows. The panel can compute the radar list from the entry it
   already reads.
2. **The honey trees live in their own NARC**: `arc/encdata_ex.narc` (narc index 106,
   `NARC_INDEX_ARC__ENCDATA_EX`) — NitroFS **file 141** (clean) / **file 148** (PM). Members
   2/3/4 = group **A/B/C** tables, 6 species each, drawn with slot rates **40/20/20/10/5/5**.
   The map→tree mapping is the compiled 21-entry `sHoneyTreeMapHeaderIDs` array in overlay 5.

---

## 1. The Poké Radar (leftover 1)

The entry's `radarEncounters[4]` (w31..34) hold **species ints only** — the game's own
displayed levels and percentages come from the encounter slot mechanics:

`TryGenerateGrassEncounter_WithRadar` (`wild_encounters.c`, verified against the binary's
ov6 code): when the walked-into patch's shake is the **hard** shake (`shakeType == 1`), the
four radar species are written over the species of the runtime 12-slot grass table:

```
encounterTable[4]  = radarEncounters[0]
encounterTable[5]  = radarEncounters[1]
encounterTable[10] = radarEncounters[2]
encounterTable[11] = radarEncounters[3]
```

The slots' **levels stay the grass slots' own single levels** (each grass slot is one
level — the entry packs `(min level, species)` 2-word pairs, no max). The mon is then drawn
with `GetGroundEncounterSlot()` — a roll mod 100 that walks the 12 slots with the classic
weights:

| slot  | 0  | 1  | 2  | 3  | 4  | 5  | 6 | 7 | 8 | 9 | 10 | 11 |
|-------|----|----|----|----|----|----|---|---|---|---|----|----|
| %     | 20 | 20 | 10 | 10 | 10 | 10 | 5 | 5 | 4 | 4 | 1  | 1  |

so the four radar slots together are **10 + 10 + 1 + 1 = 22%**, and each radar species shows
the level of the grass slot it rides.

**Route 205 (N) check (PM wild narc member 146, byte-identical to ss7's
MapHeaderData+0x920):** radar = Yanma ×4; grass slots 4,5 = lv 14 (Croagunk 453, Exeggcute
102), slots 10,11 = lv 15 (Plusle/Minun) → **"Yanma 14-15 at 22%"** — the exact example from
PROJECT_PM §5.4's TODO. Eterna Forest (N) (member 184 = ss6): Nincada ×4 over slots 4,5 (lv
11,12) and 10,11 (lv 14) → "Nincada 11-14 at 22%".

Chain mechanics (why the *display* is still the static list): the first patch of a chain
draws from the (radar-planted) table like a normal grass encounter and stores
species+level in the runtime `RadarChain` (`SetRadarMon`, in FieldSystem); chain
continuations reuse the chain's species/level regardless of the table. The list shown by the
game / the sheet is therefore exactly: radar species × the levels/weights of grass slots
4/5/10/11. The sheet's **11%** rows are the same slots carrying **2** radar species (each
rides 10% + 1% = 11%); **22%** rows = one species on all four.

**Panel recipe:** for i in 0..3 → `{slot: [4,5,10,11][i], species: w31+i, level:
grassSlot[slot].level, weight: [10,10,1,1][i]}` (total 22%). The runtime chain state
(`FieldSystem.chain`, `RadarChain {shakeType, count, species, level, …}`) could later drive a
live "chain" display — not needed for the static list.

## 2. The honey trees (leftover 2)

The honey mons are **not in the map's wild entry** — the map entry only matters for grass/
surf/rods. The honey pool is global (3 tables), in a different NARC:

**Location:** `arc/encdata_ex.narc` = narc index **106** (`ARC__ENCDATA_EX`) = NitroFS
**file 141** (clean) / **file 148** (PM; everything data-side shifts as PM inserted files).
Structure (12 members, sizes `[4, 1068, 24×6, 64, 128, 128, 144]`):

| member | content |
|---|---|
| 0 | one u32 (349 on this cart — a Route 205 N id; role unmapped, not read by the code we traced) |
| 1 | 1068 bytes — the daily **swarm** table (267 words; `SpecialEncounter_GetDailyMon(…, DAILY_SWARM)` / `Swarm_GetMapId`) |
| **2** | **group A** — 6 u32 species |
| **3** | **group B** — 6 u32 species |
| **4** | **group C** — 6 u32 species |
| 5,6,7 | duplicates of 2/3/4 (the "Pearl" set, `sEncounterTableIndexes_P_Unused` — unused on Platinum, byte-identical) |
| 8 | Trophy Garden dailies (16 species: Eevee, Bonsly, Happiny, Meowth, Pichu, Clefairy, Igglybuff, Plusle, Jigglypuff, Ditto, Castform, Minun, Mime Jr., Marill, Munchlax ×2) |
| 9, 10 | Great Marsh daily tables (32 species each, two versions) |
| 11 | 36 words (swarm-adjacent; unmapped) |

The tables (slots 0..5, drawn at rates **40/20/20/10/5/5** by `GetTreeEncounterSlot`:
roll mod 100 → `<5`→slot 5, `<10`→4, `<20`→3, `<40`→2, `<60`→1, else 0):

```
            slot:    0(40%)     1(20%)     2(20%)     3(10%)     4(5%)      5(5%)
clean A:            COMBEE     WURMPLE    BURMY      CHERUBI    AIPOM      AIPOM
clean B:            BURMY      CHERUBI    COMBEE     AIPOM      AIPOM      HERACROSS
clean C:            MUNCHLAX ×6  (group C = Munchlax on every slot -> the famous 1%)
PM    A:            BURMY      COMBEE     SPINARAK   CHERUBI    TEDDIURSA  AIPOM
PM    B:            BURMY      CHERUBI    AIPOM      MUNCHLAX   PINSIR     HERACROSS
PM    C:            MUNCHLAX ×6 (PM left group C alone)
```

PM's edit is exactly the observed Route 205 list: A ∪ B ∪ C =
{Burmy, Combee, Spinarak, Cherubi, Teddiursa, Aipom, Munchlax, Pinsir, Heracross} ✓.
(The probe prints the resulting per-species odds; e.g. on PM a *normal* tree gives
Munchlax 20% × 10% = 2% via group B, Burmy 40+20·… etc.)

**Mechanics** (overlay 005 `honey_tree.c`; every branch verified in the compiled ov5, whose
literal pool carries `{2,3,4}` right next to the 21 map ids):

- At slather time the tree rolls **group** (`GetTreeEncounterGroup`, roll mod 100):
  normal tree → `<10` none, `<30` B, else A (**10 / 20 / 70**); Munchlax tree → `<1` C,
  `<10` none, `<30` A, else B (**1 / 9 / 20 / 70**). Then **slot** (rates above). Species =
  `groupTable[group-1][slot]` — the code reads member `{2,3,4}[tableIndex]` of encdata_ex
  (`HoneyTree_GetSpecies`, `movs r0, #0x6a` for narc 106 in the binary) and indexes
  `narcData[slot]`. The roll is **locked in the save** at slather time (resetting doesn't
  reroll the mon), together with `numShakes` (the "many shakes = rare" tell).
- **Level** is rolled at encounter time: `5 + rand(0..10)` = **5..15**; with Hustle / Vital
  Spirit / Pressure lead mons, 50% forces 15 (`CreateWildMon_HoneyTree`).
- Tree state lives in the save's `SpecialEncounter` section:
  `PlayerHoneyTreeStates { u8 lastSlatheredTree; HoneyTree[21] }` with
  `HoneyTree { u32 minutesRemaining; u8 slot; u8 tableIndex; u8 group; u8 numShakes }` —
  8 bytes per tree. Available after **6 real hours** (`minutesRemaining <= 18*60`), gone
  after 24 h. Re-slathering the same tree consecutively keeps the same group 90% of the time.
  *PokeDaisy already reads PM's save — once the SpecialEncounter offset is mapped, the panel
  could show what is actually waiting on a tree, not just the pool.*
- **Munchlax trees**: 4 of the 21, from the trainer-id u32 (`tid | sid<<16`): its four bytes
  mod 21, de-duplicated by incrementing with wraparound (`IsMunchlaxTree`). This save
  (TID `0x9581`, SID `0x50D2` — PROJECT_PM §3.1) → trees **17, 0, 2, 3** = Valley Windworks,
  Route 205 South, Route 206, Route 207.

**Map → tree mapping:** tree id = the index in `sHoneyTreeMapHeaderIDs` (21 u32s, compiled
in **overlay 5 = file 5 in both ROMs**; clean `ov5+0x2E834`, PM `ov5+0x48114`):

```
tree  0 = header 347  Route 205 South        tree 11 = header 373  Route 213
tree  1 = header 349  Route 205 North        tree 12 = header 380  Route 214
tree  2 = header 350  Route 206              tree 13 = header 382  Route 215
tree  3 = header 353  Route 207              tree 14 = header 388  Route 218
tree  4 = header 354  Route 208              tree 15 = header 392  Route 221
tree  5 = header 356  Route 209              tree 16 = header 395  Route 222
tree  6 = header 362  Route 210 South        tree 17 = header 200  Valley Windworks
tree  7 = header 363  Route 210 North        tree 18 = header 202  Eterna Forest outside
tree  8 = header 366  Route 211 East         tree 19 = header 204  Fuego Ironworks
tree  9 = header 367  Route 212 North        tree 20 = header 256  Floaroma Meadow
tree 10 = header 371  Route 212 South
```

A map header id not in the list has no tree (the ids are retail's — PM kept the array
byte-identical, so PM's added headers 593+ never have one). **Panel recipe:** given the
current map header id → tree id → static pool with percentages (§ above); optionally the
save's tree state for "slathered / ready / bare".

## 5. The NARC-parsing gotcha that started all of this (worth recording)

`ndsfile.py`'s first cut computed the NARC data start as "end of FNTB" — but the members'
`(start,end)` pairs in BTAF are relative to the **GMIF data**, i.e. **GMIF magic + 8**
(the game's own reader in `src/narc.c` seeks to `gmifStart + 8 + fileStart`). 8 bytes early,
every member begins with the *previous member's shifted tail*: the honey tables appeared to
"span member boundaries" with garbage u16 pairs (`0x677,0x678,…`) in words 0–1, and the wild
narc looked like it had 2 leading zero words per member. With the fix, **every member decodes
verbatim at its FAT offset** — and the live MapHeaderData+0x920 copy is byte-identical to a
whole member (PM file 337 member 146 = Route 205 (N) from ss7; member 184 = Eterna Forest (N)
from ss6).

Wild narc identification: `fielddata/encountdata/pl_enc_data.narc` = **file 330** (clean,
183 members) / **file 337** (PM, **187** members — PM appended 4 entries for its added maps;
its `d_enc_data`/`p_enc_data` twins, files 328/329 → 335/336, are untouched D/P tables).
The member index is **not** the map header id — the map header carries the encounter-table
index itself (not mapped this session; the live RAM read doesn't need it).

## 6. The 106-word word map — completed

PROJECT_PM §5.4's map is confirmed and extended:

| words | content |
|---|---|
| w0 | grass rate |
| w1..24 | 12 grass slots × `(level u8, species u32)` |
| w25,26 | swarm species ints (→ slots 2,3 when the day's swarm hits this map) |
| w27,28 / w29,30 | day / night species ints (→ slots 2,3 in their time) |
| w31..34 | **Poké Radar** species ints (→ slots 4,5,10,11 on hard shakes; levels/weights = those grass slots', 10+10+1+1 = 22%) |
| w35..39 | `encounterRatesForms[5]` (form-specific rates; 0 on the sampled maps) |
| w40 | unown table id |
| w41..50 | dual-slot GBA pairs — ruby/sapphire/emerald/fr/lg, **2 species ints each** (→ slots 2,3 when a GBA cart is inserted; the "levels" the old note saw are the next species' low bytes) |
| w51 | surf rate |
| w52..61 | surf 5 × `((min<<8|max), species)` |
| w62..72 | unused WaterEncounters (zeros) |
| w73..83 / w84..94 / w95..105 | old / good / super rod: bite rate at w73/84/95 + 5 slots in the surf packing |

## 7. Files

- `radar-notes.md` — this document.
- `radar-honey-probe.py` — the proof: locates both narcs **by FNT path** (its `fnt_paths()`
  walks this ROM family's FNT: main table of `{u32 listOff, u16 firstFileId, u16 parent}`,
  dir ids `0xF000 + index`, lists `{kindLen u8, name, [u16 childId]}`), matches the live
  capture tables to narc members, decodes the radar/honey math, prints the tree table and
  this save's Munchlax trees.
- `ndsfile.py` — the NDS + NARC reader (GMIF+8 fix).
