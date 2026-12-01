# The target panel's D-pad cursor — the disassembly record (Project PM 0.4.8 vs clean Platinum USA rev 1)

DEEP RESEARCH ONLY — no code was changed. Everything below is from the two ROMs'
battle overlay (ov16, extracted with tools/pm/calls.py's `Rom` — decompresses overlays,
see `work/ov60_*.bin` / the same for ov16) plus one live state check (ss0 in
`<your home folder>\Desktop\Pokedaisy-PM\59ac4412`, a single battle at the move select).

## TL;DR — the panel cursor is 2-D, not a 1-D ring

The team's 1-D model ("the ring index at BattleInput+0x6DD counts the VALID squares in
the panel's reading order and walks them as the D-pad moves") is an over-interpretation.
The game's cursor is a **row/column pair** in a fixed 3×2 square grid:

| BattleInput offset | what it is (identical in retail and PM) |
|---|---|
| `+0x6DC` | the panel's **press-registered / active** byte (1 while the panel owns the cursor) |
| `+0x6DD` | the cursor's **ROW** (0..2), moved by UP / DOWN |
| `+0x6DE` | the cursor's **COL** (0..1), moved by LEFT / RIGHT |
| `+0x6DF` | unused here |
| `+0x6E0` | "the open/press sound was already played" byte |
| `+0x6E1` | a drawing mirror (the panel's own selected-square copy, from `+0x24`) |

The D-pad never wraps. LEFT/RIGHT step the column within the row and refuse at the
grid's edge; UP/DOWN step the row, and **skip over dimmed (invalid) rows** by continuing
to step in the same direction — which is exactly the behaviour the reader's
`trackGen4Ring` saw as "wrapping a 1-D ring" (the 0 → 2 jump over the dimmed row). This
is why the D-pad path never worked reliably: the strip steered a ring that isn't there.

## 1. Where the code lives

The battle overlay is **ov16** in both carts (PM's grew from retail's 0x35A80 to
0x3A100 — the co-op rework re-linked the whole overlay, but the panel code is a
byte-for-byte re-location: same instructions, moved pointers):

| what | retail (clean Platinum USA r1) | PM 0.4.8 |
|---|---|---|
| ov16 load base | 0x0223B140 | 0x02248FA0 |
| the panel-descriptor table (19 kinds × 0x30) | 0x02270670 | 0x02282B50 |
| the per-frame panel handler (descriptor +0x20) | 0x0226BE48 | 0x0227DE90 |
| the "which square is this battler?" mapper (descriptor +0x24) | 0x0226C0A0 | 0x0227E070 |
| **the D-pad cursor walk** | **0x0226CB10** | **0x0227EAE0** |
| the target panel's key handler (kind 12) | 0x0226C3C8 | 0x0227E398 |
| kind 12's second handler (descriptor +0x24) | 0x0226C9B8 | 0x0227E988 |
| the move-select panel's key handler (kind 11) | 0x0226C1F8 | 0x0227E1C8 |
| the 2-position panel's key handler (kinds 9/10) | 0x0226C100 | 0x0227E0D0 |
| the per-battler validity reader | 0x0226B20C | 0x0227D1DC |
| the client→battler getter | 0x02263AE4 | (twin, same shape) |
| PlaySE | 0x02005748 | 0x0200585C |
| the keys static ("just pressed this frame" at +0x48) | 0x021BF67C | 0x021CD2F0 |
| the coarse target-mode table (ROM) | 0x022705B0 | 0x02282A90 (bytes identical) |
| kind 12's base square-value table (ROM) | 0x022701DC | 0x02282688 (**03 01 00 02 04 04**, identical) |
| kind 12's cursor-arrow layout (ROM) | 0x022703BC | 0x02282868 (identical) |

The descriptor table is indexed by the **panel kind** byte at `BattleInput+0x68B`
(signed). Live check, ss0 (a single battle at the move select): kind = 0x0B — the
move-select panel, whose handler walks a 2×3 grid exactly as the move menu behaves.
The **doubles target panel is kind 0x0C** (its base table and geometry match the
app's 2026-11-13 photos exactly — see §3). Kind 0x0B at the move select confirms the
kind byte reads the panel actually up; kind 0x0C at the target pick still wants one
live confirmation (§7).

## 2. The D-pad walk (retail 0x0226CB10 = PM 0x0227EAE0, instruction-identical)

Signature: `walk(cursorPtr, strideArg, colLimitArg, validityTable)` where
`cursorPtr = BattleInput+0x6DC`. Inside: `[ptr+1]` = the row byte (`+0x6DD`), `[ptr+2]`
= the col byte (`+0x6DE`), `r4 = strideArg` (2 at the target panel), `r6 = colLimitArg`
(3), `r2 = validityTable` (NULL = no validity check).

Per frame it reads the just-pressed key mask `*(u32*)(keysStatic+0x48)` and:

- `0x40` (UP): `[0x6DD] -= 1`, clamp ≥ 0
- `0x80` (DOWN): `[0x6DD] += 1`, clamp < colLimitArg (= 3 → rows 0..2)
- `0x20` (LEFT): `[0x6DE] -= 1`, clamp ≥ 0
- `0x10` (RIGHT): `[0x6DE] += 1`, clamp < strideArg (= 2 → cols 0..1)
- `0x01` (A): return 1 (confirm the square under the cursor)
- `0x02` (B): return 2 (back / cancel)
- none: return 0

**The validity skip-loop** (after every directional move): index the table as
`table[2*[0x6DD] + [0x6DE]]`; while that byte is `0xFF` (dimmed), keep stepping the
same axis one more cell; if the axis runs past its clamp, **restore the original
(row, col) and stop** — the press is rejected. Consequences, exactly as observed on
device:

- LEFT/RIGHT **within a row never crosses rows** — moving between the two foes keeps
  `[0x6DD]` at 0 (the "both foes as ONE position" the Razor Leaf session saw: the two
  foe squares share row 0, so the row byte cannot tell them apart).
- UP/DOWN **jumps the whole dimmed row** (Curse: the cursor sat at rows 1/2 and row 0
  "was skipped entirely" — row 1 is the players' squares, row 2 the cancel).
- A rejected press returns 0 **and the walk itself plays no sound**. The step sound
  `PlaySE(0x6D8)` fires only when the cursor actually moved (retail 0x0226CCE8); the
  panel-open sound `PlaySE(0xCF3)` fires on the first press that activates the panel
  (retail 0x0226BE86). If the team's "rejecting a RIGHT press with the sound" memory
  is exact, that sound came from somewhere else (the panel-open SE of that frame, or
  an SE outside this function) — §7 has the capture that settles it.
- There is **no wrap anywhere** — the "wrap" the reader learned (`ringLen`) was the
  dimmed-row skip.

## 3. The target panel (kind 0x0C) — grid, squares and validity

Key handler retail 0x0226C3C8 / PM 0x0227E398. Per frame it rebuilds the validity grid
on the stack:

1. Copies the base square-value table — 6 bytes `03 01 00 02 04 04` — and indexes it as
   `value = table[2*row + col]`:

   | | col 0 | col 1 |
   |---|---|---|
   | **row 0** | 3 | 1 |
   | **row 1** | 0 | 2 |
   | **row 2** | 4 | 4 |

   i.e. **TL = battler 3, TR = battler 1, BL = battler 0, BR = battler 2, and the wide
   CANCEL bar occupies both cells of row 2 (value 4)** — byte-for-byte the app's
   `NdsBattleTaps.Layout.targets` mapping (TL(64,36) TR(190,36) BL(64,100) BR(190,100)
   cancel(128,152)) and the 2026-11-13 photos. Identical bytes in PM (0x02282688).

2. The four battler cells are then **remapped against the coarse per-move check**; a cell that
   fails becomes `0xFF` (the REMOVED square — not drawn, not walkable):
   - `validityReader(BattleInput, out4, side=0)` — retail 0x0226B20C / PM 0x0227D1DC — reads the
     mode byte at `BattleInput+0x68C` **directly** (the reader's literal is 0x68C in both ROMs,
     verified 2026-11-15 from the correctly-decoded overlay bank — an earlier "mirrored from +0x3D"
     note was an artifact of reading the wrong banked overlay, see §8) and looks up the mode table
     (16 bytes = 4 u32 flags per mode, retail 0x022705B0 = PM 0x02282A90, identical bytes), indexed
     by the square's grid VALUE (not the battler index — see §8's client indirection):

     | mode | 0 | 1 | 2 | 3 | 4 | 5 | 6 | 7 | 8 | 9 | 10 | 11 |
     |---|---|---|---|---|---|---|---|---|---|---|---|---|
     | valid values | all | 1,3 | 1,2,3 | all | 0 | 0,2 | 2 | 0,1,3 | 1,2,3 | **0,1,3** | 0,2 | 1,3 |

     (verified 2026-11-15 by dumping all 12 rows from the PM ROM; value 2 = the player's own
     square, value 0 = the ally's, 1/3 = the foes'.)
   - The handler ALSO calls the reader with side=1 (the fine cells at `+0x1C + 8*b + 1`, bit 0) —
     but its output buffer (`sp+0x5A`) is **not read by the remap loop**, which indexes the coarse
     buffer (`sp+0x56`) only. The fine cells are NOT the panel's dimming: the 2026-11-15 live
     states read **identical cells for Bug Bite and Dig** ([5,5,0x45,0xA4]) — a per-move check
     cannot be constant across two different moves — and the +0x3D cell (battler 3) only flips
     (0xA4 → 0xA1) when that battler FAINTS. The app's 0.4 read them as validity and dimmed the
     valid foe while lighting the player's own square (the regression fixed in 0.5).
   The **cancel cells are never remapped** — row 2 is always valid.

3. It then calls the shared walk (`bl 0x226cb10` retail / `0x227eae0` PM) with
   `cursorPtr = BattleInput+0x6DC`, `strideArg = 2`, `colLimitArg = 3`, and either the
   rebuilt grid or NULL (a mode where every step is free).

4. First-press activation (the per-frame handler, retail 0x0226BE48): while
   `[0x6DC] == 0`, the first press of any panel button (mask 0x0CF3) plays SE 0xCF3,
   sets `[0x6DC] = 1`, and calls the handler with arg 1 — which asks the battle
   controller for the **default target** (retail 0x0223E1C4 → 0x0223DF14 → 0x02263B0C)
   and writes its (col, row) into `[0x6DE]` / `[0x6DD]` (retail 0x0226BEFC / 0x0226BF02).
   So the first press after the panel opens **places** the cursor on the game's default
   square; it does not move it. From the next frame on, presses walk.

## 4. How the historical observations map onto this

| recorded in PROJECT_PM.md §3.2 / waza-notes.md | what the disassembly says |
|---|---|
| "Curse (174) = [self, cancel] at positions 1/2, position 0 skipped" | row 1 (the player's square) and row 2 (cancel); row 0 (the foes) never valid for Curse. Exact. |
| "Razor Leaf (75) = [both-foes, cancel] — 2 positions, both foes as ONE" | the two foe squares share row 0, so `[0x6DD]` reads 0 on both — the strip's counter saw one position. Exact, and the reason the both-foes bracketing looked right. |
| "Leech Seed (73) = [Slowpoke, Breloom, cancel]" | row 0 (a foe), row 0 (the other foe — **the row byte does not change between them**), row 2 (cancel). The recorded 0/1/2 walk was the app-side "valid position" model, not the byte. |
| "the +0x697 byte … masqueraded as the cursor (it sweeps 1,3,5,7…)" | the arrows' blink animation counter, untouched by this work. |
| "a Poison-blocked foe is DIMMED and rejects a press with the sound but no move" | the dimming = the `0xFF` remap; the rejection = the walk's restore (§2). The sound attribution needs the §7 capture. |
| "0 = the first square any first press lands on, wraps at the ring's end" | 0 = row 0; the first press places the cursor on the game's default square (usually row 0); the "wrap" = the dimmed-row skip. |

## 5. The press-sequence algorithm for the strip

Preconditions: `BATTLE_INPUT_TARGET_SELECT` (doubles, steps 5/6), panel kind
`[0x68B] == 0x0C`, `[0x6DC] != 0` once a press has registered. Read the cursor at the
fast poll (Gen4Reader is already there — §6):

```
row = input[0x6DD]; col = input[0x6DE]; active = input[0x6DC] != 0
```

Wanted square from the tapped/pressed card (same indices the strip already uses):

```
card 0 TL → (row 0, col 0)   # battler 3
card 1 TR → (row 0, col 1)   # battler 1
card 2 BL → (row 1, col 0)   # battler 0
card 3 BR → (row 1, col 1)   # battler 2
card 4    → (row 2, any col) # the cancel bar
```

Drive (each press = one frame down + release, exactly the pacing NdsBattleTaps
already uses for taps; re-read (row, col) between presses — the fast poll's ~15 Hz is
plenty, the walk consumes one "just pressed" mask per frame):

1. **If not active** (`[0x6DC] == 0`): press any one direction once. The game places
   the cursor on its default square and sets `[0x6DC] = 1`. Re-read — the cursor is now
   somewhere real.
2. **Row first**: while `row != rowT`, press UP if `rowT < row` else DOWN. After each
   press re-read: the row must have moved **toward** `rowT` (it may skip by more than 1
   over a dimmed row — accept any change in the right direction). **No change = the
   press was rejected → stop, do not press A, surface the failure.**
3. **Then col** (skip for cancel): while `col != colT`, press LEFT/RIGHT the same way.
   A rejected press here (a dimmed square on the same row) restores the old col → the
   guard catches it.
4. **Pre-check (the app implements this)**: before driving, verify the wanted square is valid so a
   doomed drive aborts immediately: the coarse entry — `GEN4_TARGET_MODE_VALIDITY[mode][value]`
   (the app embeds the table; mode = `input[0x68C]`, value = the square's grid value 3/1/0/2);
   cancel (row 2) is always valid.
5. **Press A** once `(row, col)` is the wanted square (cancel: `row == 2`). The walk
   returns 1 on the A bit; the confirm branch (retail 0x0226C956) then returns the
   square's **value** to the battle controller — the grid value (battler 3/1/0/2, or 4
   for the cancel row) — after re-checking the coarse validity for that square (an A
   press on a dimmed square returns −1 and nothing happens; the cancel row always
   returns 4).

The rejected-press guard is the same idea the team already had ("detect the ring index
not advancing") — but on the right bytes: **both** `[0x6DD]` and `[0x6DE]` must move as
directed; a stall on either is a rejection.

## 6. What would change in the app

**IMPLEMENTED 2026-11-15 (commit 89011581), device test pending.** What landed, per this section:

- `Gen4Reader.kt`: `Gen4Battle` carries `offTargetActive = 0x6DC`, `offTargetCursor = 0x6DD` (the ROW),
  `offTargetCol = 0x6DE`, `offPanelFlags = 0x1C` (PM's config only; other games default 0). The ring
  learning (`trackGen4Ring` / `gen4RingIdx` / `gen4RingLen`) is deleted. `readGen4TargetCursor` returns
  the CARD index the cursor sits on (the panel's reading order 0-4 — the grid value mapped through
  `03 01 00 02 04 04`: 3→TL, 1→TR, 0→BL, 2→BR, 4→cancel; −1 = unplaced `(+0x6DC)==0` / unreadable).
  `readGen4TargetValidity` returns the per-battler mask (bit b = `input[0x1C + 8·b + 1]` bit 0).
- `Poller.kt` / `TelemetryStore.kt` / `PokeDaisyActivity.kt`: `battleTargetSquare` (the card) and
  `battleTargetValid` replace `battleTargetCursor` / `battleTargetRingLen`; the fast poll feeds both to
  the strip and to the drive.
- `DsBattleMenu.kt`: `targetSquare` / `targetValid` replace `targetCursor` / `targetRingLen`; the cards
  mirror the cursor 1:1, dim by the mask (a dimmed card's tap is refused), the grouped-target brackets
  require the cursor inside the group, a "selected" move (0x0000) brackets the cursor's own card, and
  the cancel bracket is `cursor == 4`. The strip owns every pick whose mask reads.
- `NdsTargetPad.kt` (new): the §5 press-sequence drive — row first, then col, re-read between presses at
  the fast poll, the rejected-press guard (the card must move as directed; a stall = stop, never an A on
  a square not reached), a 300-frame runaway budget that releases the keys. Wired through
  `EmulatorEngine.battleSelectTarget`: the stylus where `Layout.targets` knows the panel's regions,
  the drive where it doesn't.

The original design note (what would change, kept for the record):

All paths below are read-only today; the code changes are for the follow-up session.

- **`app/src/main/kotlin/com/pokedaisy/app/companion/data/Gen4Reader.kt`**
  - `Gen4Battle`: keep `offTargetCursor = 0x6DD` (it is the ROW) and add
    `offTargetCol = 0x6DE`, `offTargetActive = 0x6DC`, and optionally
    `offPanelFlags = 0x1C` (the per-battler cells, stride 8, flag byte at +1).
  - `readGen4TargetCursor` → return the **square id** `grid[2*row + col]`
    (0..3 = battlers, 4 = cancel, −1 = unplaced / panel down), not the raw row. The
    grid constant `[3,1,0,2,4,4]` is ROM-identical in PM (0x02282688) — hardcode it
    with a comment, or read it from the ROM window like waza.py's recipe.
  - `trackGen4Ring` / `gen4RingIdx` / `gen4RingLen` — delete the 1-D ring learning
    entirely; the square id + the `[0x6DC]` active byte replace it. The "Target k of N"
    counter goes away.
- **`app/src/main/kotlin/com/pokedaisy/app/companion/ui/DsBattleMenu.kt`**
  - `DsBattleMenuState.targetCursor` / `targetRingLen` → a single `targetSquare` (the
    card index 0-4, −1 unplaced). The existing `cellOn` bracketing by the move's
    bitmask stays — it brackets by card, and the square→card mapping is 1:1 (TL/TR/BL/
    BR + cancel).
  - The cards' dimming can now be honest: a card whose battler's flag byte
    (`input[0x1C + 8*b + 1] bit0`) reads 0 is dimmed exactly like the game's.
- **A new D-pad drive** (the piece that doesn't exist yet). Shape it like
  `BattleInputController`'s scripted walks (synthetic key presses injected through the
  same input the activity already feeds the game, one press per frame, UI thread queues
  / emu thread ticks) with the §5 algorithm; the verify-reads come from the same
  fast-poll snapshot the strip already consumes. `NdsBattleTaps.selectTarget` (the
  touch path) stays as-is — it works and should remain the primary path; the D-pad
  drive is for the "press the buttons like a player" mode.
- **`NdsBattleTaps.Layout.targets`** — unchanged; the grid mapping above proves it
  was already correct.

## 7. What a capture would still confirm (requests for the user)

The disassembly is complete for the walk/grid/validity mechanics; these are the live
checks that close the remaining unknowns:

1. **A state saved at the target pick in a co-op double** (any move picked, the
   "who to attack" prompt up, cursor untouched): I read `BattleInput` (bs+0x1BC) at
   +0x68A/+0x68B/+0x68C/+0x68F and +0x6D8..+0x6E2. Confirms: kind == 0x0C, the mode
   byte's value for that move, and the unplaced cursor's (row, col).
2. **The same state after one D-pad press** (e.g. one RIGHT): confirms (row, col)
   moved as the walk dictates and `[0x6DC] == 1`.
3. **A state with a dimmed square** (the Poison-blocked foe again): the fine flag
   bytes `input[0x1D / 0x25 / 0x2D / 0x35]` — bit0 should be 0 exactly on the dimmed
   battler's square.
4. **The rejected-press sound**: press RIGHT into the dimmed square and save — if an SE
   played, it is outside the walk (the walk's own code plays nothing on rejection).
5. **BattleSystem+0x34/+0x44 on PM** (the client list the panel order array is built
   from, retail `0x0223F858`): PM's BattleSystem grew 0x20 before `battleInput`
   (+0x19C → +0x1BC) but ctx/parties/type stayed at retail's offsets — whether the
   client array moved too decides nothing for the strip, but it completes the record.
6. (Hunt note, no capture needed): the **setter** of the fine flags
   (`BattleInput+0x1C+8b+1 bit0`) — the per-move per-battler targetability computation
   (the Poison-block rule) — is not in ov16; it is called when the move is chosen.
   Path: find the writers of those bytes across the ARM9 and ov62 (the battle
   controller's selection code), then map that function's per-move checks if the strip
   ever wants to model the dimming instead of reading it.

## 8. The 2026-11-15 live verification (ss0/ss1/ss2) — and the overlay-banking pitfall

Three co-op-double states pulled from the device (`/sdcard/Android/data/com.pokedaisy.netplay/
files/states/59ac4412/`, pulled with `adb exec-out cat` — plain `adb shell cat` CRLF-mangles the
binaries, which is why the first analysis pass of them failed): ss0 = Bug Bite highlighted, ss1 =
Dig highlighted, ss2 = after the user's Bibarel (battler 3) fainted. All three read:

- `fs 0x22d45dc → child 0x22db188 → bs 0x22f45fc → battleInput 0x2308c98` (PM chain, template OK).
- kind (`+0x68B`) = 0x0C (the target panel), mode (`+0x68C`) = **9 for BOTH moves** — row 9 =
  [1,1,0,1] removes value 2 (the player's own square) only. The user confirmed the game's own
  touch panel: the self target "doesn't even exist" for these moves, and everything else is
  offered. The app's 0.4 instead dimmed battler 3's card (the user's report: "all moves are
  greying out bibarel … still showing trapinch which should be greyout") because it read the
  fine cells as validity — see §3.
- fine cells (`+0x1C + 8*b + 1`): [5, 5, 0x45, 0xA4] in ss0 AND ss1 (constant across moves), and
  0xA4 → 0xA1 in ss2 (the +0x3D cell, battler 3, flipped only when it fainted).
- The client indirection: the reader maps grid value v to the client whose battle-side byte is
  v+2 (`client+0x195`; the fill at retail 0x0223F858 / PM 0x0224D888 stores `out[side] = i` over
  the client list at `bs+0x34`, count at `bs+0x44`). This battle's sides = [2,3,4,5] → value v ↔
  client v ↔ battler v (identity), but the value-space is the side byte − 2, not the battler
  index, in general.
- The remap loop (kind-12 handler, PM 0x0227E3F0) indexes the **coarse** out only (the side=0
  buffer at `sp+0x56`; the side=1 fine out at `sp+0x5A` is not read by the remap).
- **The cancel cells read PAST the coarse buffer**: the remap indexes `coarseOut[4]` for grid
  value 4, and the coarse out is 4 bytes — index 4 = `sp+0x5A` = the FINE out's first byte
  (`fineOut[0]` = the value-0 square's fine cell bit 0 gated by `coarse[mode][0]`). In the ss3
  battle that bit read 0 and the game itself rejected every walk/A at the cancel (the tester's
  "can't even move the brackets once they appear"); in ss0/ss1 it read 1 and the cancel worked.
  The app models this as validity bit 4 (Gen4Reader) and dims the strip's cancel pill with it.
- **The cursor bytes carry over across panel switches**: kind 11's move panel walks a 2×3 grid
  (its column runs to 2), so the target panel can open with a stale column 2 (or 0xFF pairs from
  the placement record — the choosing CLIENT's +0x80: choosing = the SIDE value 2..5, the record
  feeds both the per-frame handler's placement (`record[0]/[1]`) and the key handler's arg-1
  placement (`record[4..6]`, gated by `record[6] == mode`)). The game's walk clamps the column to
  < 2 and the row to < 3 in its prelude on every call; `readGen4TargetCursor` now clamps the same
  way instead of returning −1 (the stale pair used to hide the strip's brackets until a press
  finally clamped it — the tester's "press DOWN many times before the red brackets show").
- **Card taps go through the stylus, not the drive**: NdsBattleTaps.Layout.GEN4 defines all five
  target regions, so `EmulatorEngine.battleSelectTarget` stylus-presses the game's own hit region
  for every card; `NdsTargetPad` only serves layouts without measured regions. The 0.5 tester's
  D-pad report was about MANUAL key presses, and the live tap test (SLOWPOKE, 2026-11-15)
  resolved cleanly with no drive log.
- `pokedaisy-targetread` (logcat): the fast poll logs every cursor change (active/row/col/mode →
  card) for the live drawn-arrow-vs-read mismatch hunt.

**Tooling pitfall**: NDS overlays bank — several overlays share one load address (ov16 at
0x02248FA0, but ov9 also covers 0x02273BC0..0x0227E160, which contains 0x0227D1DC). A
"first region covering the address" read returns the WRONG bank's bytes (ov9's table data
at that address decoded as literals 0x10042/0x2000B — garbage). Reads of a specific overlay's
code must go through that overlay's own region data (`Rom`'s per-overlay slice), and any
disassembly record built the other way is suspect. The 2026-11-15 re-check of every literal in
§1–§3 from the correct banks confirmed the recorded addresses EXCEPT the two artifacts this
document now corrects (the "+0x3D mirror" and the fine-flag dimming claim).

## Appendix — the key facts in one place

- BattleSystem.battleInput: retail bs+0x19C, **PM bs+0x1BC** (unchanged conclusion).
- BattleInput cursor group: `+0x6DC` active, `+0x6DD` row (UP/DOWN), `+0x6DE` col
  (LEFT/RIGHT), `+0x6E0` sound-played, `+0x6E1` draw mirror. Same offsets in PM (the
  PM overlay's own literals say 0x6DC/0x6E0 — verified at PM 0x0227E67C and
  0x0227ECD8).
- Panel kind byte: `+0x68B`; choosing battler: `+0x68A`; coarse mode: `+0x68C`
  (read directly, NOT a mirror of `+0x3D` — §3/§8); per-battler cells: `+0x1C + 8*b`
  (+1 = fine flag byte, NOT the panel's dimming — §3).
- The grid: `value = table[2*row + col]`, table = `03 01 00 02 04 04`
  (TL=3, TR=1, BL=0, BR=2, cancel row = 4).
- The walk: no wrap; skip-dimmed by continuing; restore + return 0 on the edge;
  step SE 0x6D8 on movement; A = confirm, B = back.
- Keys static: retail 0x021BF67C, PM 0x021CD2F0; the just-pressed mask at +0x48;
  DS key bits: A=1, B=2, RIGHT=0x10, LEFT=0x20, UP=0x40, DOWN=0x80.

## §9 — 2026-11-15 17:33 live log (0.6): the co-op two-handler fight + the record

The 0.6 device test's `pokedaisy-targetread` log + device screenshots pin the remaining
symptoms ("presses do nothing", "the brackets sit on the wrong card than the game's panel
shows"):

**A. PM co-op has TWO key handlers over ONE shared walk slot.** The kind-12 panel's per-frame
dispatcher (ov16 0x0227DE18) resolves the desc table 0x02282B50 (32-byte rows, +0x20 = key
handler, +0x24 = confirm relay, +0x2C = picker) from the kind byte and:

- `[BattleInput+0x6DC] == 0` (no cursor placed) and any panel button in the just-pressed mask
  (keysStatic+0x48, mask 0x0CF3): plays SE 0x0CF3, writes **active = 1** at +0x6DC, and calls
  the key handler with arg1 = 1 — the placement (copies the player's record slot into the
  shared walk bytes).
- active != 0: calls it with arg1 = 0 — the walk/A/B path on the shared bytes +0x6DD/+0x6DE.
- A successful pick zeroes the whole 4-byte cursor group (memset via 0x20CD0F4) after the
  confirm relay returns non-(-1), and resets the sound flag at +0x6E0.

The fight: the **partner handler** (ov16 0x0227E1C8 — PM-only, not in retail ov16) places
from the record's **slots 2..3** (the choosing client's client+0x80) while the user's handler
(0x0227E398) places from **slots 0..1** (and its arg1==1 confirm uses slots 4..6 =
{col,row,mode} gated by slot 6 == mode). Both handlers walk the SAME shared +0x6DD/+0x6DE
bytes; the log's `active` toggling 1↔2 within ~1 s is the two players' placements evicting
each other. This is why D-pad presses sometimes "do nothing": the shared slot gets swapped
under the user mid-walk, and the walk's clamped/restore behaviour lands the cursor back where
the other player's slot put it.

**B. The drawn arrow is NOT the shared walk slot.** The 17:33 screenshots show the game's red
corner brackets on ILLUMISE (grid value 3 → card 0) while the shared bytes read (row1,col0) →
card 2 (ALAKAZAM). The game draws the bracket from the per-player record — i.e. the app must
read the arrow from the record, not from +0x6DD/+0x6DE, to mirror the screen. 0.7 (commit
5127d7b4) logs the choosing side (+0x68A) and the choosing client's record (client+0x80, 4
bytes) alongside the shared slot in `pokedaisy-targetread` so the next live test pins which
slot the arrow follows.

**C. The ~9-second dead zone = DOWN is always rejected for both-foes moves in this battle.**
For a mode-1 move (Powder Snow, both foes: coarse [0,1,0,1] — the player's own square
removed), DOWN from the default (0,0) walks: (1,0) = value 0 = removed → skip DOWN; (2,0) =
the cancel bar = fineOut[0] = (fine cell bit 0) ∧ coarse[1][0] = 0 → dead → skip; next = out
of bounds → restore → the walk returns 0 and eats the press. Same for mode 6 (Rest). This is
the game's own behaviour in that battle state, not an app bug — the co-op partner's
interference (A) is what makes even valid walks (mode 9, single foe) unreliable.

**D. One more PM-only handler** at 0x0227E9E4 (its own walk, stride 1, col-limit 2 — a 2-row
× 1-col panel) and the moves-panel mapper 0x0227E070 (searches the moves grid 0x2282690 for
the battler's value, special-cases 3 = back). Not yet traced to their descriptors.

## §10 — 0.7's live log + the kind-12 handler decoded in full: the placement model (corrects §9's A/B)

The 0.7 test log (17:49:35–17:50:24, 15 lines) + the full disassembly of the kind-12 key handler
(0x0227E398) and the validity reader (0x0227D1DC) settle the model — **§9's "two handlers fighting"
was wrong**: the second handler (0x0227E1C8) is desc row **kind 11** (the grouped both-foes panel —
its arrow layout 0x02282838 has 3 entries: 2 positions + cancel), NOT a per-player twin. The record
(client+0x80) is **per-panel-kind cursor memory**: rec[0..1] = kind 12's cursor, rec[2..3] = kind
11's, rec[4..6] = {col,row,mode} of the last CONFIRMED square (written by the A branch). The 0.7
log's rec[2..3] changes happened exactly at move re-selections (the moves/kind-11 write-back), and
the active 1↔2 flips never moved (row,col) — a state byte, not an eviction.

**The reader (0x0227D1DC), exact:** for value v: fineFlag==1 → gate on **bit 7** of
`BattleInput+0x1C+8·b(v)+1` (b(v) = the fill's value→battler map; **bit 7, not bit 0 — the 0.5
"bit 0" read was the wrong bit**, and bit 7 is the 0xA4→0xA1 faint flip we saw); then
`out[v] = COARSE_TABLE[mode][v]` (0x02282A90). So fineOut[v] = bit7(cell) ∧ coarse[mode][v].

**The kind-12 handler (0x0227E398), exact:**
- Copies the grid (0x02282688) and patches it: `gridcopy[2·row+col] = 0xFF` where
  `coarseOut[value] == 0` (coarseOut = the reader's fineFlag=0 output = the coarse table alone) —
  **the WALK gates on the coarse out only**; our BFS is correct as-is.
- Runs the coarse→fine validity pair, then a per-mode jump table (the walk stride 1 or 2, the
  state flag [sp+0x44], the [sp+0x4C] column limit), then the arrow-coordinate selection for the
  grouped/single classes.
- **First-press placement (arg1==1):** rec[6] == mode → `[0x6DE]=rec[4]`, `[0x6DD]=rec[5]` (the
  remembered col,row); else the first fine-lit of **value order 3, 1, 0, 2** → TL, TR, BL, BR;
  none → BR. Draws the arrow there.
- **Walk (arg1==0):** 0x0227EAE0 with (stride, colLimit) from the mode's jump table; the result
  IS the pressed key code (1=A → 0x0227E926, 2=B, 0x10/0x20/0x40/0x80 directions); the direction
  branch draws the arrow at the walked shared (row,col). No record write-back on walk.
- A = 0x0227E926: row>0 → 4 (the cancel); else scan fineOut for the first lit value → it, else −1.

**App fix (0.8, commit 82b1b539):** readGen4TargetCursor now PREDICTS the placement while
active==0 (the same rec[6]/fine-lit chain), so the strip's bracket sits where the game's arrow
will appear before any press; logs `fine=` + `PREDICT` in pokedaisy-targetread. The dimming
stays coarse-only (matches the panel's lit/dim in the screenshots).

## §11 — ss4 + the user's report: the walk cursor never fires in co-op; the strip takes over (0.9)

The user's decisive report: "im not tapping, im using the dpad … the red bracks all fell in a spot
but i wasnt able to move the selection … not even to the cancel button" — and every cursor/bracket
change in the 0.7/0.8 logs was a MOVE CHOICE's default placement (Rest → self, Water Pulse → the
others, Powder Snow → the top two), not a walk. ss4 (saved mid-battle): choosing=4, kind=12,
mode=9, cursor active=1 (0,1) — the bytes moved via the attack switches' carry-overs and
placements only; rec[0..1] = (0,0) never walked. **The D-pad presses never reach the game's panel
walk in a co-op session at all** (the keys reach the engine — `CoopBattles.beforeFrame` passes the
player's keys through untouched — but the panel's just-pressed mask never sees them; the exact
game-side break is untraced). The moves pills never had this problem because the strip OWNS their
cursor and only the pick goes out as a touch.

**0.9 (commit 5d9ac2c3) applies the moves architecture to the targets** (the user's own idea):
`DsBattleMenuState.targetCursor` is the strip's cursor — the D-pad moves it over the five pills
(no wrap; a dimmed card skipped along the direction, the cancel under the bottom row and right of
BR), seeded from the placement prediction (§10) when the panel opens; A presses the cursor's
square as a touch (`selectTarget` — the GEN4 measured regions), B backs out. The bracket mirrors
the strip's cursor. An unmapped move (the mask unreadable) hands the keys back to the game's own
floating panel (targetOwned=false), its arrows the UI. The game's walk cursor read stays live for
logging and the seed only.

## §12 — 0.9 live verdict + 0.10's B fix

The 0.9 live test: "it works" — the strip's own target cursor moves with the D-pad and the pick
goes out as a touch. Two follow-ups from the next battle: (a) the blue cancel arrow worked in that
battle but had NOT in the previous one (ss4's battle) — the game's cancel-bar touch is not strictly
validity-gated (fine=0001 both times, opposite results), so the earlier failure was that battle's
cursor state (the stale walk bytes sat on a removed square); (b) B still did nothing — plain app
bug: NdsBattleTaps.back() is state-gated to MOVE_SELECT and does nothing from the target pick.

**0.10 (commit 81b6ba3c):** mode-3 B now presses the game's cancel bar as a touch (the same path
as the blue arrow). The strip's leaving flag self-corrects if the game rejects the bar: the prompt
stays up and the strip comes back to the target pick.

## §13 — ss0/ss1 (self-only moves): the bracket grouping, the greyed cancel, the stale-cursor fights

The 0.10 test's follow-ups, all in the self-only panel (Curse/Protect, mode 6 = [0,0,1,0] — only
the user's own square, value 2 = BR, lit):

- **Protect's bracket covered the user AND the ally.** The old cellOn grouped by the picked move's
  WazaTable target (Protect's = "the user's side" = 0x0010 → both bottom cards) — a mirror of the
  game's group-cursor that is wrong for the app-owned cursor. The bracket is exactly the cursor's
  card now; the dimming ([targetValid], the coarse mask) is the honest pickability.
- **The cancel pill was greyed for self-only moves.** The bit-4 grey = the walk table's
  out-of-bounds coarse entry (§8) = fineOut[0] ∧ coarse[mode][0] = 0 for mode 6 — but the touch
  path provably ignores that entry (the same fine=0001 signature, the cancel working in one battle
  and not the other). The cancel is the strip's own exit: never greyed, always tappable.
- **A did nothing on Protect/Curse retries** (the log: a mode-6 confirm at 18:25:55 wrote rec
  [4..6]={1,1,6}, then repeated opens at 18:26–18:27 confirmed nothing). The game's touch
  acceptance fights the stale walk bytes left over from other panels/states. The pick's prepare
  step (emu thread, before the tap) now zeroes the shared cursor group
  (BattleInput+0x6DC..0x6DF) — the fresh state the first successful pick ran in.

**0.11 (commit 38981362):** all three. NdsBattleTaps grew a per-pick `prepare` hook (emu thread,
before the first touch) and EmulatorEngine wires it to [Gen4Reader.clearGen4TargetCursor]
(gen4ConfigFor(activeGame).battle → the chain → a 4-byte zero write at BattleInput+offTargetActive).

## §14 — 1.0: the cleanup

The targetread debug logging (the cursor/record/fine dump on the fast poll) is out, and the
placement prediction now only runs while the cursor is unplaced (the strip's seed) — the walked
reads are one branch and a table lookup. NdsTargetPad's drive diagnostics are out (the drive is the
fallback for layouts without measured regions; GEN4's layout has all five, so it never drives).
The pm_bridge's file-gated facilities (pm_record / pm_trace / pm_wireless_on) stay: they're off
unless a marker file exists, cost nothing otherwise, and are the debugging kit for the next hunt.

Accepted regression, the owner's call: the grouped both-foes bracket (Razor Leaf) is one bracket
now — the strip walks card by card and A on either foe pill works (the move hits both).

**1.0 (2026-11-15): versionCode 26, versionName 1.0.0. The target-pick chapter is closed.**

## §15 — 1.0.1: the grouped brackets return (for the true groups), fainted pills dim

§14's "one bracket" was right for single-target picks and wrong for the grouped ones — the
owner's 1.0 test list asked for the groups back (Razor Leaf's both-foes bracket), still under
the app-owned cursor. DsBattleMenu's cellOn now groups exactly the moves whose GAME mask is
grouped (pickedTarget = the mode byte's coarse row key):

- **0x0004 = both foes** (Razor Leaf, Bubble Beam-type doubles picks) → cards 0 and 1 bracketed.
- **0x0008 = all around** (Discharge, Earthquake — everything but the user: the foes + the
  ally) → cards 0, 1 and the ally's bottom card. The ally's card follows the co-op role
  (battler 0 left / 2 right — gen4LocalBattler 0 → ally card 3, 2 → ally card 2; a reconnect
  re-hands the roles).
- Everything else (0x0001 user, 0x0010 the user's side i.e. Protect, 0x0100 the ally i.e.
  Helping Hand) stays the single-card bracket: the game lights only one square for those, so
  §13's rule holds for them.

A pick on any lit card in a grouped bracket is still the strip's own touch at that card's
square — the game maps the touched square to the move's hit set, as verified in the 0.9-1.0
sessions.

**Fainted pills dim (new, the owner's ask):** the coarse validity mask never flips when a
battler faints mid-battle (the mask is per-move, not per-alive), so the strip kept dead
foes/ally lit after a KO. cardLit now also gates on the card's MonView hp > 0
(snapshot.battleOpponent[1]/[0] for cards 0/1, battlePlayer[0]/[1] for cards 2/3 — the battler
order, not the role order); a null/unreadable mon stays lit (no over-dimming). Dimmed pills are
refused for the tap and A as before. The bracket itself still draws over the group's cards —
the dimming shows the state inside it.

**1.0.1 (2026-11-16): versionCode 27, versionName 1.0.1, commit 502a64a7.** Also in this
release (not target-related): the globe entry pill, UPDATER_OFF, the PROJECT PM telemetry
label — see docs/PROJECT_PM.md 1.0.1.

## §16 — 1.0.2: the both-foes pick crash (RIGHT on the back arrow), the stale walk gate

**The crash** (the owner, first Powder Snow session on 1.0.1): "moving the brackets from the two
targets to the back arrow … then the app crashed" — the crash buffer: `ArrayIndexOutOfBounds
Exception: length=4; index=5` at DsBattleMenu.kt, the seed lambda `lit(i)` reached from
DsBattleMenuState.key's step(). The walk's RIGHT branch computed its entry cell as `c + 1`
ALWAYS — with the cursor already on the cancel (4) that is cell 5, and the seed's lit() read
grid[5] (the array is 4 long). The guard loop inside step() can never produce 5 (every
direction folds back into 0..4), only that one entry expression could. Fix: RIGHT with the
cursor on the cancel stays put, and step() coerces its entry into 0..4. This bug shipped with
the strip's own cursor (0.9); it just needed the right sequence (a grouped move made the walk
across the whole panel natural, and RIGHT on the arrow is the common last stop).

**The stale walk gate** (the same session's "it wasn't selecting the target"): targetEnabled —
the lambda key() consults for every step and every A — was written ONLY when the seed consumed
the mask, so after the first target pick of a battle it kept that move's rule forever (and
across battles). A later pick could refuse A on a lit card (the gate said no) or walk where the
current move no longer allows. Fix: the SideEffect now writes targetEnabled EVERY recomposition
(ptTargetReach reads targetValid/pickedTarget live), and the seed consumes the fresh one.

**One reach rule for paint and walk (ptTargetReach, DsBattleMenu.kt):** the cancel (4) always
on; a card needs its battler alive (the coarse mask never flips on faint — the mon's hp does),
its coarse-validity bit when the mask reads, and its GROUP for the grouped moves (0x0004 = both
foes, 0x0008 = all around; the ally's card follows the co-op role). The D-pad walk now skips
cards outside the move's group (DOWN from a foe lands on the cancel directly), the paint uses
the same rule, and cells outside 0..4 are unreachable by construction.

**1.0.2 (2026-11-16): versionCode 28, versionName 1.0.2.** The rest of 1.0.1 stands unchanged.

## §17 — 1.0.3: the walk strands the cursor, the triple bracket, the dropped tap

The owner's Razor Leaf session (one foe fainted — the dimming verified working, ss0/ss1 saved):

- **The walk strands the cursor on a dead cell.** The slide loop walks from the pressed
  direction's first cell TOWARD the cursor and stops at the first enabled cell — but a
  fold-back direction (LEFT on the cancel enters at BL; a both-foes group excludes BL and
  LEFT from BL is BL again) capped out of its guard and parked the cursor on the DISABLED
  cell. From there A rightly refuses (the "not pressing A at a certain point"), the bracket
  shows the group but not the cursor, and only another direction escapes. Fix: the slide
  returns the cursor unchanged when it would land on a disabled cell — stay put, another
  direction moves (UP from the cancel slides to the live foe through the dead square).
- **The triple bracket.** The group bracket showed for the whole panel life, so walking to
  the cancel added a THIRD bracket (group + cancel + the felt "everything selected").
  Fix: the cursor on the cancel brackets the cancel ALONE; inside the group the bracket is
  the group itself (the game's panel does the same) — the cursor's own card needs no separate
  highlight there.
- **The game drops taps; the strip now re-presses.** ss0 (the A-refusal moment) reads clean:
  panel kind 12 / mode 1 (the both-foes row), the dead foe = battler 1 (fine cell 0x00), the
  live one = TL/battler 3 (0xa4), the kind-12 record remembering (0,0) = the live square — the
  strip's seed, the A gate, and the tap coordinates are all correct; the game's own touch
  acceptance just drops the tap (the same family as §13's stale-byte finding, cause not yet
  pinned — the records (+0x80) and the choosing byte (+0x68A = 4 here) are NOT cleared by
  prepare, only the walk slot is). The strip now retries: every pick enters a watch (up to 2
  re-presses, 650 ms apart) that fires only while the reader still shows the target panel; a
  landed pick takes the panel down and the state gate drops any further retry. This is the
  owner's manual "walk back and forth and press A until it works", automatic. If the root
  ever needs pinning, the next step is the touch handler in ov16 and the record/choosing
  bytes it validates against.

**1.0.3 (2026-11-16): versionCode 29, versionName 1.0.3.**

## §18 — 1.0.4: the walk becomes a direction graph (the no-way-back fix)

The owner (Powder Snow, one foe dead): DOWN from the foes to the cancel worked, but UP could
not return to the live foe — B and retry was the only way out. The old slide loop emulated the
game's fold semantics (UP from the cancel → BR → TR, one column), so with the TR foe dead and
BL excluded by the group, no press reached the TL card: every path from the cancel dead-ended
and the cursor stayed (the 1.0.3 no-strand rule working as designed, on an unreachable graph).
ss2 reads the same clean panel state as ss0 — this was app-side only.

Fix: the app-owned cursor doesn't need the game's fold emulation. The walk is now a plain
direction graph — each press tries the cells THAT WAY in order and takes the first lit one:
UP from the cancel scans BR, BL, TR, TL (so a dead TR falls through to TL); LEFT from the
cancel scans BR then BL; DOWN folds into the cancel as before. Nowhere to go = stay put (the
no-strand rule survives as `?: c`). Simpler than the loop it replaces, and every reachable
combination has a return path.

**1.0.4 (2026-11-16): versionCode 30, versionName 1.0.4.**

## §19 — 1.0.5: the action bracket on FIGHT at a battle's start

The owner: on entering a battle the strip's bracket sat over RUN, and A-spamming while the
battle came in ran by accident. The strip's action cursor is its own (the game's cursor isn't
read on DS), and nothing reset it when the action panel opened — a stale place (RUN from the
last turn, or a panel the strip never showed for) survived into the next battle. The moves
already reset on open; the actions do now too: every action-select entry lays the cursor on
FIGHT (mode 1 → actionCursor = 0), which is also what the game's own panel does. Closing the
bag over the strip does NOT reset (mode stays 1) — the cursor keeps its place there, as the
game's does.

**1.0.5 (2026-11-16): versionCode 31, versionName 1.0.5.**

## §20 — 1.0.10: double battles get the pad back (the side research, implemented)

The side research chat (double battle HUD, 2026-11-16) found the failing gate and the
reader was proven fine on ground truth: a live double battle's fast poll reported
`state 2` (ACTION_SELECT) the whole time the game sat at its command panel — the pad just
never showed, because CompanionScreen's `canUseControls` (and the pane picker, and
`controlsPane`, and `holdControls`) hard-excluded `isDoubleBattle` with a v1-era GBA
assumption. The game's own touch buttons + target panel work in doubles; the GBA steering
(stays excluded) doesn't.

- The gates now read `(!isDoubleBattle || activeGame.isDsGame)`: DS games get the pad in
  doubles, GBA games keep the old single-battle-only rule.
- The pad's mon card: a co-op double's local player is battler `gen4LocalBattler`, whose mon
  is `battlePlayer[gen4LocalBattler / 2]` — slot 0 was the partner's mon when joining.
  (Same rule DsBattleMenu already had.)
- Caveat recorded by the research: the pad's gate is `battleInputState` (the SSI step of the
  local battler), NOT the kind/mode bytes at BattleInput+0x68B/0x68C — those are the target
  panel's handler state (§3). At the command panel they read kind=2/mode=0.
- Hardening left out on purpose: seeding gen4LocalBattler from a persisted role would close
  the ~16 s reconnect window where a joiner reads battler 0's step; noted, not done.

## §21 — 1.0.11: PvP doubles break the role pinning (the choosing-battler follow)

### 1. The bug
The 2026-11-10 session's PvP doubles: on the Thor (dual screen) the strip/HUD did not
activate against the other player (fine against a trainer/wild); on the Odin (one-screen DS
LAYOUT) it worked, but the pills showed for the first Pokémon's pick and vanished for the
second. Both symptoms, same cause.

### 2. The captures (the owner's save states, decoded 2026-11-16)
`ss2` (Thor, dual) and `ss3` (Odin, one-screen) = the SAME battle moment (second Pokémon's
turn selection on both sides), and the two devices' battler tables are **mirrored**: each
device's battlers 0/2 hold ITS player's mons (the four mons swap between the captures). PvP
is a real wireless battle — every device runs its own game instance; there is no shared
battle process like the co-op session's. Decoded (recipe: state base offset 52, addr A →
52 + A − 0x02000000; `w(0x021CE4A8)` → fs → `w(fs)` → pm → `w(pm+4)` → child →
`w(child+0x1C)` = bs):

| capture | battleType | command | steps [0..3] |
|---|---|---|---|
| ss1 (PvP, first pick) | 0x3 | 5 SELECTING | [1, 14, 0, 14] |
| ss2/ss3 (PvP, second pick) | 0x3 | 5 | [14, 14, 1, 14] |
| ss0/ss1 (co-op 2026-11-13) | 0x4A | 5 | [14, 14, 6, 14] |
| COOP3 ss0 | 0x4A | 5 | [14, 14, 1, 14] |

Step 14 = the battler isn't being asked; 1 = its move choice, 0 = its action choice.

### 3. The discriminator
Every co-op capture carries the battle's LINK bit (`battleType & 0x8`, the 0x4A =
trainer|double|link|coop); the PvP and offline doubles don't (0x3 = trainer|double). That is
the co-op-vs-PvP switch — no personality-matching needed.

### 4. The fix
`readGen4BattleInput` (Gen4Reader.kt):
- **link bit set (co-op):** unchanged — the role pinning ([gen4LocalBattler], §19). The
  partner's picks never show on your device.
- **link bit clear (PvP / offline double):** the local player picks for BOTH of the side's
  mons, the game asking one at a time in battler order (0, 1, 2, 3) — follow whichever of
  battlers 0/2 has steps in 1..10 (the other stays 14); neither asked → BUSY.
- The chosen battler is published as `gen4ChoosingBattler` (Gen4Reader.kt) and the pad's and
  strip's mon cards read `battlePlayer[gen4ChoosingBattler / 2]` (CompanionScreen,
  DsBattleMenu) — the picking mon's moveset shows on both.
- `snapshot.battleLinked` (Gen4BattleRead.linked, fed through Telemetry/SnapshotView) carries
  the discriminator to the UI: the target reach's ally card and the strip's green/blue card
  split treat both bottom cards as the local player's own in a PvP/offline double; the
  managed (HeartGold) reader keeps the old pinned read.

### 5. Effectiveness on the strip (same release)
The pane's move grid always showed every foe's multiplier; the strip's cards showed only the
first (`move.vs.firstOrNull()`). MoveCardText now renders all of them. And
`DsBattleMenuState.pickedMove` (set at pickMove, cleared leaving the target pick) carries the
move being targeted: the target pills and the companion's target grid show its multiplier
against each card's mon, matched by species name (a same-species pair shares the verdict
anyway), coloured as battle INFO's verdicts. Owner-confirmed working on both devices
(2026-11-16: "great it's working lovely on both").

### 6. 1.0.11 → 1.1 follow-ups (device-driven, 2026-11-16)
- The vs list order is the game's own (the opponent's LEFT first = our RIGHT — the mirror:
  BATTLE_POS_OPPONENT_LEFT = battler 1 pairs across the field). Every visual layout that read
  it in order showed the chips swapped (the Flaaffy-left/Breloom-right DIG test); the move
  cards (Gen4 strip + pane, Gen5's own BattleControlsGen5 cards) and the Info/Stats panes now
  show our LEFT foe's verdict first. A FOE's move's threat pills are over the player's
  battlers (battler 0 = our left) — already visual order, untouched.
- The INFO moves list's fixed row height (56 game pixels) cut the doubles' per-foe verdict
  pills in half; 68 now (the foe details' move rows matched at 68). Both columns scroll.
- The target pills'/grid's verdict chips never rendered: the pickedMove latch was cleared on
  ANY non-target state, and the reader's state dips out of 3 (BUSY) for a beat between the
  pick and the panel opening. The latch now retires when a new turn's action menu opens
  (mode == 1). The strip's, the pane's (onMovePicked) and the D-pad paths all latch.
- The one gap: a move picked on the GAME's own touch menu never latches — no game-side
  "chosen move" field was found in BattleInput (0x0–0x900), the battle ctx (0x0–0x9000, the
  battlers at ctx+0x2D80 + 0xC0·i in these captures) or the BattleSystem head (0x0–0x300)
  by diffing the two co-op captures (their mode byte 0x68C differs 1↔6, so their chosen
  moves differ, yet no other input/ctx byte does — the field lives elsewhere, likely the
  ov16 client work). A capture at a target pick with a KNOWN picked move is the next step.
- Owner verdict: "lovely they are both working nicely" (the target chips + the INFO order,
  2026-11-16). 1.1 (versionCode 38) = the stable base.
