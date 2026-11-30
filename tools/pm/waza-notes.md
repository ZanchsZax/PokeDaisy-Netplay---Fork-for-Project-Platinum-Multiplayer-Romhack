# The move-data table (PM 0.4.8 + clean Platinum) — the target-panel's valid squares

## Where

- **Clean Platinum (USA rev 1):** file 445 (the bundle NARC, uncompressed), member 0's data at member
  offset **0xEEE**, entries **16 bytes**: `[cat][pow][type][acc][pp][chance][tgt u16][prio][flags...]`.
  Member k = move k. `tools/pm/waza.py` reads it (the FAT entry → the member start).
- **PM 0.4.8:** the NARC ids moved with the rebuild — file 445 is NOT the move table there. The table
  sits at absolute file offset **0x3ABBCF6** (move 0's entry; move k at +16k). Content-verified against
  moves 1/2/73/75/174/270/89 — note PM *edits* entries in place: Karate Chop's power is 55 (retail 50),
  Curse's type byte is 07 (retail 09) — diffs from retail are legitimate, not misreads.

## The target bitmask (u16 at entry+6)

| value | meaning | example (observed on device) |
|---|---|---|
| 0x0000 | **selected** — the panel shows all four squares, the game dims the ones the move can't affect (per-target effect checks: the user's own square for Leech Seed, type-blocked foes) | Leech Seed, Curse, Thunder Wave |
| 0x0004 | **the foes' side as ONE position** — both foes highlighted together, one D-pad step | Razor Leaf (75) |
| 0x0008 | **everything but the user** as one position | Earthquake (89) |
| 0x0010 | **the user's side as one position** (the user + the ally) | Protect (182) |
| 0x0100 | **the ally specifically** | Helping Hand (270) |
| 0x0001 | the user (11 moves: the self-targeting statuses) | Swords Dance-class |
| 0x0002 / 0x0020 / 0x0040 / 0x0080 / 0x0200 / 0x0400 | the rarer field/room targets (4/8/10/3/1/1 moves) | — |

337 of 467 moves are 0x0000 (selected) — the common damaging moves.

## The on-device ring (BattleInput+0x6DD) vs these

The D-pad ring byte walks the VALID squares in the panel's reading order
[TL=battler3, TR=battler1, BL=battler0, BR=battler2], cancel last, and matches every observed move:

- Leech Seed (0x0000): the ring was [Slowpoke(TL), Breloom(BL), cancel] — the game dimmed the
  Poison-blocked foe (Croagunk, TR) and the user's own square; a RIGHT press toward the dimmed
  square played the sound but didn't move.
- Razor Leaf (0x0004): the ring was [both-foes, cancel] — 2 positions, both foes as one.
- Curse (0x0000): the ring was [self(BR), cancel] — the foes skipped entirely (Ghost-Curse targets
  the user only), so the counter never showed a "Target 1".

For the 0x0000 (selected) moves the per-square dimming comes from the game's own effect checks
(type blocks, the self-seed rule) — NOT from the target byte. The strip shows the honest
"Target k of N" counter for those until the dimming rule is modeled; the grouped targets
(0x0004 / 0x0008 / 0x0010 / 0x0100 / 0x0001) map deterministically to the cards and are
bracketed exactly.

## Runtime recipe (the app)

The ROM window reads work (`pk_nds_read` serves the whole ROM file from 0x08000000, bounds-checked
against the cart's length — the table end 0x3ABDA56 is well inside PM's 128 MB). Read the target
byte at `0x08000000 + 0x3ABBCF6 + 16*moveId + 6`, and verify the table once per session by checking
move 1's first five bytes are `00 28 00 64 23` (Pound) before trusting it.
