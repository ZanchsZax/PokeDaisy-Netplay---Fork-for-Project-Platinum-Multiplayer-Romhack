# Project PM's map resources — the Town Map / minimap gap (§5.5 of PROJECT_PM.md)

Everything below was established by `tools/pm/pm-maps.py` against the two ROMs
(`Pokemon - Platinum Version (USA) (Rev 1).nds`, clean retail, sha1 `0862ec35…`, and
`ProjectPM_0.4.8.nds`, sha1 `dc31b393…`) and the live captures in `59ac4412/`
(ss6 = Eterna Forest North, ss9 = Route 205). File ids cited are NitroFS ids from
`ndsfile.py`'s FNT walk (PM's ids shifted with the rebuild — always go by path, not id:
wild narc 330→337, honey narc 141→148, pl_msg 404→411, map matrix 333→340, mapname.bin
334→341, land_data 332→339, zone_event 331→338, tmap_gra 386→393).

## 1. The map header table (where it lives in both ROMs)

One 24-byte record per map header, a plain array in **ARM9** (the decomp keeps it as
`include/data/map_headers.h` static data — that's why the re-linked ARM9 moved it):

| | retail | PM 0.4.8 |
|---|---|---|
| ROM file offset | **0xEA014** | **0xF2528** |
| entries | 593 (ids 0..592) | **594** (retail's 593 + one appended) |

Record layout (validated: entry 349's 24 bytes are copied **verbatim** into RAM by the
game — found at 0x20F05E0 in ss9 while the live header id is 349):

| off | field | evidence |
|---|---|---|
| +0 u16 | **zone id** | 534 distinct values across retail's 593 headers = exactly `zone_event.narc`'s 534 members; max 584 with 59 gaps. PM's new header took the previously-unused **533**. |
| +2 u8 | a section id | exact invariant `@2(k) == mapPlaceIdsPlatinum[k-1]`, **592/592** in retail (and PM's new entry continues it: 125 = place of header 592). Not a msec→place key (its values repeat across different places), so PokeDaisy's per-header place tables are the right shape. |
| +4 u8 | **area_data.narc index** | all values ≤ 74 = area_data.narc's 75 members |
| +5 u8 | a small bgm id | all values ≤ 15 |
| +10 u8 | **map-matrix id** | 0 for all 68 of `mainMatrixHeadersPlatinum` (85 headers read 0 total) |
| +22 u16 | **wild-encounter narc member** (FFFF = none) | 154 valid (<183), 439 FFFF, none ≥183; header 349 → 146 and PM's 593 → 184, both proven against the live `MapHeaderData+0x920` copies |

Also in the filesystem: `fielddata/maptable/mapname.bin` = 593 × 16 ASCII internal labels
("EVERYWHERE", "NOTHING", "C01", "R205B", "D03"…) — one per header, **byte-identical in
PM** (the new header 593 has no label there). The display names live in
`msgdata/pl_msg.narc` member 433 (see §4).

One open question, recorded for honesty: what byte@2 *means* at runtime is not pinned
down. Its retail values sit in the place-id space (0..124) with the exact
`@2(k) == place(k-1)` invariant, but the same value is reused by maps with different
places, so it is not a place key, and no msec→place or zone→place table was found in
either ROM. It does not matter for the reader: PokeDaisy's per-header place tables
(already correct for retail, extended for 593 in §3) are the right shape, and the Town
Map grid is baked data PM did not touch.

## 2. What PM actually changed (answer to "did it add more than Eterna Forest North?")

**One new map header, 22 changed retail headers, no new places on the main matrix.**

### 2a. The one added header: 593 — "Eterna Forest North"

```
zone 533 (new), section 125, area_data 0, bgm 12, matrix 7, wild member 184
```

- Its name is **"Eterna Forest North"** — PM appended it to the location names as line 127,
  and the game loads that exact string as the current map's name in the ss6 capture
  (decoded at RAM 0x23610D0; ss9 shows "Route 205" the same way for retail header 349).
  It is a **new place id (127)**, not retail's 48 "Eterna Forest".
- It hangs off **matrix 7**, not the main matrix (see 2c).
- Its wild table = PM's new narc member 184 (grass rate 30, Slakoth swarm, Nincada radar —
  the Eterna-Forest-style table the WILD panel already reads live from MapHeaderData+0x920).

### 2b. The 22 changed retail headers (byte diff of entries 0..592)

| change | headers |
|---|---|
| **new wild table** (FFFF → member) | 45 C03 → 186, 205 D04R0101 → 185, 418 T02 → 183 — these are the other three new wild narc members |
| **new area_data bank** (the co-op rebuilt interiors) | 90/91 C05GYM0103/0104 → 21, 155/156/157 C08GYM0102/0103 + C08R0101 → 22, 123 C06PC0101 → 2, 168 C09PC0101 → 5, 178 C10R0104 → 2, 180 C10R0106 → 10, 182 C10R0108 → 24, 184 C10R0110 → 27, 312/313 D27R0102/0103 → 14, 354/355 R208 + R208R0101 → 24, 396 R222R0101 → 24, 412 T01R0101 → 5 |
| **new section id** (byte@2: 25 → 128) | 364 R210BR0101, 365 R211A — the Route 210 B / 211 A approach to Celestic Town now carries section 128 = "Celestic Cliffside" (one of PM's three new location-name lines). This affects the entry banner only: the Town Map's baked grid (the unchanged tmap resources) still shows Route 210/211 for those blocks, so the minimap needs nothing here. |

So PM has **three new named sections** (126 "Professor Rowan", 127 "Eterna Forest
North", 128 "Celestic Cliffside") but only **one new header** — and only 127 is provably
attached to a map (the live ss6 name buffer). 128 goes with the re-sectioned Route 210
B / 211 A headers; 126 is referenced by no map header (probably the co-op intro, wired up
outside the header table). If a later PM build adds more headers past 593, the same
recipe applies: a new zone id from the gap pool, a wild member appended to pl_enc_data,
a location line appended to pl_msg member 433.

### 2c. map_matrix.narc — only member 7 changed

289 members in both; member 0 — **the main 30×30 matrix that the Town Map grid draws — is
byte-identical**. Member 7 (`m_dun0301`, retail a 3×3 of headers 338..346: the Grand
Lake / Acuity Lakefront / Spring Path / Route 201-204 cluster) is where PM hung the new
map: its header grid now reads `[593 ×6, 203 ×3, 338..346]` (18 u16s vs 9, its flag byte
00 → 01). So Eterna Forest North is a matrix-7 map: the player's own block is never on the
main grid, exactly like any indoor map — the game's (and PokeDaisy's) Town Map shows the
exit-location block instead.

### 2d. Everything else

- **Town Map resources untouched**: `graphic/tmap_gra.narc`, `data/tmap_block.dat`,
  `data/tmap_flags.dat` and the `tmapn_*` resdats are byte-identical — no new minimap
  graphics, no new grid.
- `pl_enc_data.narc` 183 → **187** members (183/184/185/186; only 184 is referenced by the
  new header, 183/185/186 by the three changed retail headers in 2b).
- `zone_event.narc` 534 → **535** (the new zone 533's event data).
- `land_data.narc` 666 members both, **7 changed**: 0, 7, 8, 24, 342, 347, 348 (the rebuilt
  co-op maps' matrix/attribute data).
- `area_data.narc` (75), `mapname.bin`, the honey `arc/encdata_ex.narc` and ov5's
  `sHoneyTreeMapHeaderIDs` are unchanged — PM's added headers get no honey trees.

## 3. What PokeDaisy's reader needs (the fix — config only, no reader-code change)

`GEN4_PROJECT_PM` (Gen4Reader.kt) inherits retail's tables; the added map needs two
entries, replacing the current hand map:

```kotlin
// GEN4_PROJECT_PM:
mapPlaces = mapPlacesPlatinum + (593 to "Eterna Forest North"),   // was "Eterna Forest"
...
townMap = GEN4_PLATINUM_US.townMap!!.copy(
    fieldSystemPtr = 0x021CE4A8, varsOff = 0xDA4,
    headerPlaces = mapPlaceIdsPlatinum + (593 to 127),            // the actual fix
)
```

- **`headerPlaces[593] = 127` is what stops the minimap hiding.** 593 is not in
  `mainMatrixHeaders`, so `readGen4TownMap` falls back to the saved exit location; in ss6
  that exit block computes out of the 30×30 grid (the reader's `block` is null), so the
  place falls through to `headerPlaces[header]` — which is retail's table and lacks 593,
  giving −1 ("unknown place", map hidden).
- **Do NOT add 593 to `mainMatrixHeaders`.** Matrix 0 is unchanged and 593 lives on matrix
  7 — using the live x/z as main-matrix blocks would put the cursor in the wrong place.
  The exit-block fallback is exactly what the game's own Town Map does for non-main-matrix
  maps.
- **`mapPlaces[593]` should be "Eterna Forest North"** (line 127), the game's own name —
  the current hand value "Eterna Forest" (place 48) is close but not what the game shows.
- The wild panel needs nothing: `ProjectPM.readWildTable` reads the entry live from
  MapHeaderData+0x920 and member 184 checks out byte-identical (see §2a).
- `placeNamesPlatinum` (0..125) doesn't need 127 — the reader resolves the name through
  `mapPlaces`, and `GuideAreas.kt`'s `mapPlaceIdsPlatinum[mapNum] ?: regionSec` falls back
  gracefully for the region readout.

## 4. How the names were read (the text archive)

DPPt message files are pret's `msgenc` format (count, key, XORed (offset,length) pairs,
per-line XOR keystream, charmap codes). `tools/pm/gen4text.py` is a Python port of the
app's own `Gen4Text.kt` (charmap from `Gen4Charmap.kt`). `msgdata/pl_msg.narc` member 433
is the location-names archive: exactly 126 lines in retail (line = place id: 0 "Mystery
Zone" … 125 "Rock Peak Ruins"), 129 in PM with the three new sections appended.
