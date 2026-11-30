# The PC shortcut → "Which PC should be accessed?" (2026-11-17)

## What the shortcut does today

`pk_nds_call.cpp`'s `PK_NDS_ACTION_PC` posts a job that creates the game's own script task
(`scriptJob`: `ScriptManager_Set(fs, 2018, 0)`, the context, the string template/buffers), then
**jumps the context to our own ITCM bytes** (`PK_NDS_PLATINUM_PC`, a synthetic menu:
DEPOSIT / WITHDRAW / MOVE POKéMON / MOVE ITEMS / [COMPARE] / SEE YA, each `OpenPokemonStorage
<mode>`). The value `2018` in `CallFns.commonScriptBase` is **CommonScript_PC's global script id**
(2000 = `SCRIPT_ID_OFFSET_COMMON_SCRIPTS` + 18 = its index in scripts_common) — borrowed only for
its file + text bank, "our script replaces it at once".

## The game's own flow (decoded from PM 0.4.8's ROM, tools/pm/decode_pc_common.py)

`CommonScript_PC` = scripts_common (scr_seq.narc member 211) script 18, global id **2018**.
Retail Platinum: 981 bytes; PM: 2274 bytes (PM appended to it). Decoded flow (PM):

1. `LockAll; PlaySE 0x060C` + CALL the PC boot animation (`LoadPCAnimation 0x5A /
   PlayPCBootUpAnimation / WaitForAnimation`)
2. MSG 0x20 ("{PLAYER} booted up the PC."), MSG 0x21 ("Which PC should be accessed?")
3. Menu (`InitGlobalTextMenu`, result var 0x8006), entries by ADD order, indices = the result values:
   - flag **0x097E** unset → "SOMEONE'S PC" (menu_entries 58, index 0) / set → "BEBE'S PC" (59, 0)
   - "{PLAYER}'s PC" (60, index 1) — the screenshot's "Zen's PC"
   - national dex off → "ROWAN'S PC" (63, index 2) / on → "OAK'S PC" (62, 2)
   - flag **0x09F7** (PM-added) set → `AddMenuEntry(346, 5)` = PM's **"POKÉMON LAB"** (menu_entries
     346 in PM's bank; retail's menu_entries has 280)
   - flag **0x0964** (game completed) set → "HALL OF FAME" (61, index 3) + "SWITCH OFF" (64, 4)
     / unset → "SWITCH OFF" (64, index 3)
   - The owner's screenshot (SOMEONE'S / Zen's / ROWAN'S / POKÉMON LAB / SWITCH OFF) = 0x097E unset,
     0x0964 unset, 0x09F7 set, menu drawn in ADD order.
4. Branches:
   - **0 → the Pokémon Storage** (`PlaySE 0x060D`, the full DEPOSIT/WITHDRAW/... menu, fades,
     `OpenPokemonStorage <mode>`, `ReturnToField`) — what our shortcut opens today, mode 0.
   - **1 → the player's own PC** (`PlaySE 0x060D`, MSG 0x23 "Accessed {PLAYER}'s PC.", a list menu:
     MAILBOX → `CountMailInMailbox` + `ScrCmd_1B3` (open the mailbox app); BALL CAPSULES →
     `CountUniqueSealsInSealCase` + `OpenSealCapsuleEditor`; LOG OUT → back to the WHICH PC menu)
   - **2 → the professor's PC** = `CallCommonScript 0x26DF` = global id 9951 = `9950
     (SCRIPT_ID_OFFSET_POKEDEX_RATINGS) + 1` = the Pokédex-rating script ("{MON} is quite
     impressive!"-type rating).
   - **3 → Hall of Fame** (`CheckIsHallOfFameCorrupted`, then `OpenPCHallOfFameScreen` +
     `ReturnToField`) — PM's menu_entries 61 text still points at it; hidden unless the game is done.
   - **5 → PM's POKÉMON LAB PC** (`PlaySE 0x060D`, MSG 0x8A, a LOCAL-text list menu — the common
     script file's own text bank — with: **MOVE REMINDER** (re-learner), **MOVE DELETER**
     (`ClearPartyMonMoveSlot`), a **7-choice move-tutor service** (`SelectMoveTutorPokemon`,
     `CheckItem` 0x5D, `SelectPartyMonMove`), gated by flags 0x09F7/0x09F8). All commands = retail
     engine opcodes, PM runs them.
   - **SWITCH OFF** → `PlaySE 0x060E` + the shutdown animation + `ReleaseAll; End`.

## The script-id resolver (script_manager.c — why 2018 works anywhere)

`ScriptContext_LoadAndOffsetID`: the global id goes through `SCRIPT_RANGE_TABLE`
(include/constants/field/script_ranges.h): 2000+ → loads **scripts_common (scr_seq member 211)**
with the common's own text bank and jumps to `id - 2000`. So the game's own mechanism already
positions a context created with id 2018 **at CommonScript_PC's first byte**.

## Why the shortcut can run the real script with ~zero script bytes

Our `scriptJob` creates the context with **exactly id 2018** (the right file + text bank) and then
overwrites the context's position with `scriptContextJump(ctx, PK_NDS_SCRIPT_ADDR)`. **Skipping
that one op leaves the context at the game's own CommonScript_PC** — the real "Which PC" menu with
every PM branch, its local text bank loaded (the LAB menu needs it), and the same
`OpenPokemonStorage`/`ReturnToField` close path our working script already proved (bag-notes §9's
shape). The only difference from a real Pokémon Center PC: the PC boot/shutdown prop animations
(`LoadPCAnimation/PlayPCBootUpAnimation/UnloadPCAnimation 0x5A`) have no PC object on the map;
expected to GF_ASSERT-and-continue (PM's returning assert handler — the same behavior class the
fade-ABI research hit) = the animation silently skipped. To be confirmed on device.

## Implementation plan (when the bag-crash work lands)

1. C (`pk_nds_call.cpp`): give `PK_NDS_ACTION_PC` an arg0 mode — 0 = today's synthetic storage
   menu (unchanged), 1 = native: the same `scriptJob` ops **without** the `scriptContextJump` op
   and with `script = nullptr` in the `post` (no ITCM write).
2. Host (`PokeDaisyActivity` line ~834): the PC tile posts mode 1 (the full menu).
3. HeartGold's `hgScriptJob` path: keep the synthetic menu for now (its context mechanism differs;
   same idea applies later with its host script's file/bank).
4. Fallback if the animations misbehave on device: copy PM's decoded script into a new
   `platinum_pc_center.s` (the same flow minus the three animation commands), assembled by
   `scripts/gen_nds_stub.py` like `platinum_pc.s`.

## Evidence

- tools/pm/decode_pc_common.py + macro_enc.json = the opcode/encoding table (from
  pret/pokeplatinum's asm/macros/scrcmd.inc + the generated SCRCMD numbering); the full decoded
  PM CommonScript_PC is reproducible with `python decode_pc_common.py PM 18`.
- scr_seq.narc = NitroFS file 337 (retail) / 344 (PM); member 211 = scripts_common (58 retail /
  67 PM scripts; PM's 9 additions = the LAB PC and friends).
- Map headers: PM table at ARM9 file offset 0xF2528 (map-notes.md §1), +12 = scriptsArchiveID —
  header 40 (Eterna's Poké Center 1F, zone 38) → member 44 (checked; the PC object's script is
  the common one, not per-map).
- CommonStrings ids: 32 "booted up the PC", 33 "Which PC should be accessed?", 34 "Accessed the
  Pokémon Storage System", 35 "Accessed {PLAYER}'s PC". Menu entries: 58 SOMEONE'S, 59 BEBE'S,
  60 {PLAYER}'s, 61 HALL OF FAME (PM: POKÉMON LAB), 62 OAK'S, 63 ROWAN'S, 64 SWITCH OFF.
