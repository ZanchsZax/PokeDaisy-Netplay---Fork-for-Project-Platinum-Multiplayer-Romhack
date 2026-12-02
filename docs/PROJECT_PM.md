# Project PM on PokeDaisy — the port's technical record

This document is the accumulated knowledge of merging **melonDS-android's pm-online-v2 netplay fork**
(Nekodow/melonDS-android, itself a port of ComicartOlie's melonDS-Project-PM) into **PokeDaisy**
(lidor30/pokedaisy), and then adapting PokeDaisy's companion/features to **Project PM 0.4.8**
(the Platinum co-op romhack). Everything here was established against live evidence: MainRAM
captures exported from PokeDaisy's own save states, the clean retail Platinum ROM for ARM9
diffing, and on-device logcat.

Branches: `project-pm` (the 1.0–1.4.4 line) and `project-pm-170` (the 1.7.0-pm line, this
branch's parent record continues there). Upstream: `lidor30/pokedaisy` — one day we should split
the generic pieces into commits they can take. A scrubbed mirror of this record lives in the
public GitHub repo (`docs/PROJECT_PM.md`), which also publishes the fork's releases.

---

## 1. Netplay (the PMRELAY1 bridge) — DONE, working cross-app

Project PM's online play does **not** touch the emulated DS radio. The romhack publishes
"mailboxes" in emulated Main RAM; the bridge copies them to the other players over a TCP relay
once per frame. Wire-compatible with the Windows melonDS-Project-PM / DeSmuME / BizHawk forks.

What was ported from the melonDS-android fork (the DS tree lives in `shared/src/commonMain/cpp/nds/` in this re-port):

| File | Origin | Notes |
|---|---|---|
| `nds/pm/pm_bridge.cpp/.h` | the fork's PMBridge, verbatim | pure POSIX sockets; the only NDS API it touches is `NDS::MainRAM`/`MainRAMMask`, which exist verbatim in PokeDaisy's pinned melonDS 1.1 |
| `nds/pm/pm_bridge_jni.cpp` | rewritten | symbols moved to `com.pokedaisy.app.PmOnline` |
| `PmOnline.kt` | adapted | the Kotlin facade: `host/join/stop/getStatus` |
| `PmOnlineService.kt` | adapted | the foreground service (`dataSync`); without it Android freezes the app in the background and the relay link drops, and on reconnect the host hands out a new player role |
| `PmOnlineUi.kt` | rewritten in Compose | the entry pill, host/join/session dialogs, status banner |
| `EmulatorEngine` hooks | new | `PMBridge::Pump(nds)` before every `nds->RunFrame()` (skipped/fast-forwarded frames still pump — the keepalive depends on it); `ResetRomState()` on ROM load; `Stop()+ResetRomState()` on save-state load; `Shutdown()` in `pk_nds_deinit()` |
| `AndroidManifest.xml` | | `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_DATA_SYNC`, the `<service>` entry |

**Verified working:** Android↔Android and Android↔Windows-PM rooms through the community relay
(`193.122.236.144:7833`), co-op double battles, the connection surviving pauses. The community
relay can be replaced by a self-hosted one (the settings field is editable).

Package note: this fork builds as `com.pokedaisy.netplay` (applicationId only — the
`namespace` stays `com.pokedaisy.app` so the JNI symbols keep resolving), installing next to the
official PokeDaisy. The APK is signed with `app/pokedaisy-netplay.keystore` (from the untracked
`keystore.properties` — the key and the properties file are not in the repo; keep backups of
both or the next build won't update over the installed one).

---

## 2. PM identity — how PokeDaisy recognizes the hack

("PM" = **Platinum Multiplayer**, ComicartOlie's Platinum fork — the co-op romhack this whole
record is about.)

`companion/data/ProjectPM.kt` + `GameTitles.kt` + the Poller:

- The header is **retail Platinum (USA rev 1) unchanged**: code `CPUE`, revision 1, title
  `POKEMON PL` — the hack is retail edited in place, so the header can't tell it apart.
- **The discriminator: the multiplayer mailboxes' discovery block** in the cart's code at fixed
  offsets — `CAFE1234` (LE) at cart **0x442FDC**, `5678CAFE` at **0x442FE8** (12 bytes apart, with
  pointers between). Retail never matches. (Watch the hex: these are the *decimal-verified*
  offsets; an early constant had a 400-byte typo and silently disabled all detection.)
- The mapped build's SHA-1: `dc31b39349b5863af4bc860bffee54f3c5102337` (the V0.4.8 "Revision"
  November 2 fix; the library title reads "Project PM (Platinum co-op)").
- Runtime detection (`Poller.detectDs`) matches the signature through the cart window
  (`pkReadBytes(0x08000000 + off)`) — cheap, 2×4 bytes. A later PM build fails the check and
  reads as plain Platinum (graceful: the save-side reads still work if the save sections
  haven't moved; only the bridge and the label miss).

---

## 3. The companion's PM memory map (GEN4_PROJECT_PM)

PM is built from the **pokeplatinum decomp** with substantial co-op additions: its ARM9 and
battle/field overlays were re-linked, so retail's fixed addresses moved. All of the following
was mapped from live MainRAM captures (PokeDaisy save states: MainRAM verbatim at file offset
0x34, byte *i* = address 0x02000000+*i*).

### 3.1 Save data (Kotlin, `Gen4Reader.kt`'s `GEN4_PROJECT_PM`)

| What | Retail | PM | Proof |
|---|---|---|---|
| `sSaveDataPtr` (the global holding the SaveData pointer) | 0x021C0794 | **0x021CE43C** | the slot holds the SaveData pointer in every capture |
| SaveData header size | 5 words (body at +0x14) | **8 words (body at +0x1C)** | the party/bag/money land 8 bytes into the retail-relative offsets |
| player entry (`trainerOff`) | body+0x68 | **body+0x60** | money 12340 at entry+0x14 (retail's 0x68 entry read 8204 — a different word); the 4-char name (0x013D 0x0159 0x0149 0x0154 + 0xFFFF), TID 0x9581 / SID 0x50D2 |
| party (`partyOff`) | body+0x98 | **body+0x90** | cap 6, count 6, six mons decoding clean (retail's 0x98 read mon0's PID as the count → the empty party) |
| VarsFlags (`varsFlagsOff`) | body+0xDAC | **body+0xDA4** | VAR_PLAYER_STARTER reads 387 (Turtwig) there — the party's Grotle line; retail's offset read 0. The Town Map's first-arrival city flags shifted with it (the "buggy map") |
| Pokédex (`pokedexOff`) | body+0x1328 | **body+0x1320** | the BEEFCAFE magic sits there |
| Repel steps (`repelStepsOff`) | body+0x8073 | **body+0x806B** | 43 → 22 between two captures an outdoor route apart = the steps walked |
| bag (`bagOff`) | body+0x630 | **unchanged** | proven working |
| Location (`locationOff`) | body+0x1280 | **unchanged** | proven working |
| party mon size | 0xEC | **unchanged** | all six decode at the retail stride |

**PM's save sections moved individually** (the save table re-points them) — the config carries
each section's own offset; there is no single body shift. `gen4ConfigFor` and `REPEL_KINDS`
route PM to `GEN4_PROJECT_PM` via `ActiveTables.projectPM` (set by the Poller next to
`renegadePlatinum` — the item-use path has no Poller state of its own, which was the "repel
FAILED" bug).

### 3.2 Field read (native, `pk_nds_field.cpp`'s `PLATINUM_PM`)

| What | Retail | PM | Proof |
|---|---|---|---|
| `sFieldSystem` (the overworld FieldSystem static) | 0x021C07DC | **0x021CE4A8** | it holds the field's FieldSystem through battles too; the process manager / avatar / map-object / mapHeaderData chain answers at retail's offsets (grass rate 30 live in Eterna Forest, surf 23/270 on Route 205) |
| `gBattleApplicationTemplate` | 0x020EA358 | **0x020F2884** | found by the battle Application's copied `{init, +4, +8}` triple (init 0x0203FBC9); the chain fs → pm → child answers |
| BattleContext.battleMons | ctx+0x2D40 | **ctx+0x2D80** | the BattleContext grew 0x40 before the mons; inside a mon, retail's offsets hold (species/level/PP/types/ability/PID verified on a battle at the move selection: command 5, Grotle, PP 10/9/7/25, Overgrow) |
| `BattleSystem.battleInput` | bs+0x19C | **bs+0x1BC** | its target's panel pointer was live in the move-selection capture; the battle buttons drive PM's panels with it |
| `BattleInput`'s target cursor | — | **bs+0x1BC + 0x6DC..0x6DE** | the byte at +0x697 is the target ARROWS' BLINK animation (it sweeps 1,3,5,7,9,11,13,15 on its own — it masqueraded as the cursor for a night of confusion). The real cursor is a ROW/COL pair in the panel's fixed 3×2 grid (+0x6DC active, +0x6DD row, +0x6DE col) — NOT a 1-D ring (the "wrap" was the walk skipping a removed row); the reader returns the CARD index the cursor sits on (`offTargetActive` = 0x6DC, `offTargetCursor` = 0x6DD, `offTargetCol` = 0x6DE), read live at the fast poll; the strip's cards mirror it 1:1 (tools/pm/movetarget-notes.md §2) |
| The target panel's layout (photos 2026-11-13) | — | **positions, not players** | the panel's five hits: squares [TL = battler 3, TR = battler 1 / BL = battler 0, BR = battler 2] + the CANCEL bar; a square the move can't reach is DIMMED (nameless). Strip tap coordinates (NdsBattleTaps.Layout.targets): TL (64,36), TR (190,36), BL (64,100), BR (190,100), cancel (128,152) |
| The valid set is per move (and per target) | — | **computed by the game — the coarse mode table** | the kind-12 panel handler remaps each square against the coarse table (ov16 ROM: retail 0x022705B0 = PM 0x02282A90, 12 rows × 4 entries) indexed by the mode byte (BattleInput+0x68C) and the square's grid value (the square's client's battle-side byte − 2): a 0 entry REMOVES the square for that move (mode 9 = [1,1,0,1] drops the self square for single-foe picks — the 2026-11-15 live states). NOT the fine cells at +0x1C+8·b+1 (constant per battler across moves; they flip only on faint — the 0.4 dimming bug). The app embeds the table (`GEN4_TARGET_MODE_VALIDITY`, Gen4Reader.kt). The per-move data does NOT live in PM's move-data NARC for the panel (tools/pm/movetarget-notes.md §3/§8) |
| The double battle's target-wait steps | — | **unchanged, the steps decide** | state ss1 at the target pick: command 5, the choosing battler's step 6, the panel pointer NULL, the doubles bit (battleType 0x2C & 2) set — the panel bit is down while the game waits, so the reader maps steps 5 / 6 → TARGET_SELECT in doubles (a single's 5 / 6 is the turn firing, panel down too) |
| The co-op's LOCAL player's battler | — | **0 or 2 by PmOnline's myRole** | the roles are handed out by the host and RE-HANDED on a reconnect (2026-11-13: the local mon moved from battler 0 to battler 2 mid-session — the reader, reading battler 0's steps, then showed the partner's picks and hid the player's). `gen4LocalBattler` (Gen4Reader.kt) is fed from PmOnline.getStatus().myRole every sample; the strip's move cards, message name and green/blue pill colors follow it |
| BattleSystem ctx / parties / type | +0x30 / +0x68 / +0x2C | **unchanged** | verified |
| `gFieldMapTemplate.main` (fieldMapMain) | 0x021D0F69 | **0x021DED6D** (= ov5+0x2AD) | the field Application carries the template copy `{init ov5+0x25, main, sub}`; PM inserted co-op code between the functions. Its +4 is exactly what `pk_nds_call`'s hook check reads, and it vanishes during battles/menus as it should |
| `sSoundSystem` / `sSeqPlayer` (currentBgm / seqPlayers) | 0x021BEB04 / 0x021CAF64 | **currentBgm 0x021CC774, seqPlayers 0x021D8CA4** | mapped and live-verified in tools/pm/ff-music-notes.md (2026-11-15): currentBgm is the 55-case Sound field accessor's case 10 (the switch is byte-identical to retail's 0x02003D5C; PM's base 0x0210AA68, every PM SoundSystem field offset = retail's +0x5000 → case 10 = +0xC1D0C) — it follows the song into battles (0x043D PC, 0x0427 Eterna Forest, 0x045C wild battles); seqPlayers mapped through three uniquely-matching libnnssnd literals, live-verified as the sane 16×0x44 array. The older 0x021D9088 read a constant 0x0100 (the "forest 0x100" evidence was a read-offset artifact) and retail's seqPlayer address read a fake volume fade every frame |

**CallSet 11 (`pk_nds_call.cpp`'s `PLATINUM_PM`) is LIVE and PC-anywhere WORKS (2026-11-14,
user-confirmed)**: `fieldMapMain` = 0x021DED6D, and the storage menu opens from anywhere (the
correct entries and text; the text-bank drift didn't bite our ids). The mapped functions:
scriptManagerSet 0x020412A4, fieldTaskGetEnv 0x02054EF0, scriptContextCreateAndStart
0x020414DC (**mapped 2026-11-14, structurally** — the shipped 0 was itself a crash: `scriptJob`
calls it unconditionally, so the PC job called address 0), scriptContextJump 0x0204123C,
stringTemplateNew 0x0200B7F4, stringInit 0x02024410, scriptManagerGetMemberPtr 0x02041984,
fieldMovesSetUsableMoves 0x02076D4C, checkFlyLocationUnlocked 0x0203D2E8,
partyGetPokemonBySlotIndex 0x020816A0, flyContextNew 0x02076C70, fieldSystemCreateTask
0x02054D80, journalCreateEventUsedMove 0x0202DD28, journalSaveData 0x0202D680 — all verified
twice (byte patterns + matching BL-caller counts against PM's re-linked ARM9; tools/pm/calls.py,
tools/pm/call-notes.md). Every address carries the Thumb bit (bit 0) — the earlier diff stored
even addresses, which switched the ARM9 into ARM mode mid-Thumb. The party / FLY / field-move
functions changed in the hack and are unmapped (0); the FLY action bails safely on them (the
item-use path must be re-checked once it runs with the right call set).

**The 2026-11-14 crash story (three masks, one cause)**: the PC crash was NEVER a script-id or
bytecode mismatch — PM's script-id resolver is constant-identical to retail's (id 2018 → scr_seq
member 211, local 18, bank 213, in both ROMs) and PM appended its 23 script commands after
retail's 840 (1026 scr_seq members byte-identical). The real cause: `PLATINUM_PM`'s initializer
was missing two values after `fieldMapMain` (lost in the music revert), shifting `callSet` to
**0x08 = PLATINUM_FR** — every job ran French Platinum addresses inside PM's re-linked ROM
(op[0] = CALL 0x0203E925, mid-function garbage → the NULL set-flag data abort → the ARM-mode
fault at 0x0201CCA2). Masked while `fieldMapMain` was 0; the re-enable unmasked it. Full chain in
tools/pm/call-notes.md §7. Lesson: the game-config initializers are position-sensitive — the
fix kept them explicit, and a struct like this wants designated initializers.

### 3.3 The bag / items

- **The save-array's item slots sit 8 bytes earlier than retail — `bagOff = 0x628`** (2026-11-13,
  byte-verified against a live capture + the cart save): the array's own header grew by 8 (a
  checksum + pad in front of slot 0), so the retail-offset read began 2 slots in, skipping the
  bag's first items — which read as "the green Repel and the Soothe Bell missing from the HUD".
- **The repels are NOT renumbered**: the green Repel = retail **79** (the old note's "PM's Repel =
  218" mistook the **Soothe Bell**, retail id 218, sitting one slot next to it). Repel 100 steps /
  Super 76 / Max 77 as retail; `repelKinds` stays `GEN4_REPEL_KINDS`.
- **The Key Items pocket grew by 2 and leads the array's second zone** (Pal Pad 437 and the added
  489 "Poké Helper" up front, then retail's 12) and the zones after reshaped; the config reads
  `pocketSizes = [167, 52, 103, 14, 42, 66, 16, 30]` to cover every zone. Items' own pockets
  still resolve per id from retail's table (no renumbering), including an explicit 489 → KEY.

### 3.4 The app-side behaviors this fork changes

- **The DsTransitionHold (the transition skip) is DISABLED**: the user wants every transition to
  play as the game made it. `EmulatorEngine.stepDsHold()` releases the hold immediately; the
  hold's engage logic is kept in `DsTransitionHold.kt` (with the `menuSeen` gate added for the
  battle-entry lesson: PM's co-op battle entry leaves the bottom screen lit while the top
  fades, which reads as the touch flow with no battle bit yet — the hold then ran the battle's
  intro flat out, the "battle skip" bug).
- `applicationId` = `com.pokedaisy.netplay`; everything else (namespace, JNI package) is
  PokeDaisy's.

---

## 4. Analysis tooling (`tools/pm/`)

Single-file Java tools (JDK 21 runs them without a build step: `java FindParty.java dump.bin`).
All of them read MainRAM dumps (a save state's bytes from offset 0x34, 16 MB) or the ROMs.

| Tool | What it does |
|---|---|
| `FindParty.java` | finds the save block / party by decoding party mons with PokeDaisy's own checksum rules |
| `FindFieldSystem.java` | finds PM's `sFieldSystem`: slots whose value differs between an overworld and a battle capture |
| `FindFsAndParty.java` | pointers to the overworld FieldSystem + the full party-field sanity per mon |
| `HarvestNative.java` | walks all 8 captures and harvests the native profile's addresses (the tables in §3.2 came from its output) |
| `FindBattleInput.java` | finds `BattleSystem.battleInput` (the target's panel pointer live while panels are drawn) |
| `MapRom.java` | maps PM's ARM9 functions against clean Platinum by byte-pattern diff (the clean ROM is required) |
| `calls.py` (python, needs ndsfile.py) | the 2026-11-14 re-verification: retail → PM function mapping (byte patterns + BL-caller counts + lead-byte strengths, ARM9 + overlays, LZ77-aware) against the two ROMs — wrote the tables in §3.2; reusable for future PM builds |
| `pm-maps.py` / `map-notes.md` | PM's map header table (ROM 0xF2528, 594 entries — retail's 593 + the appended Eterna Forest (N)) decoded for the minimap work (§5.5) |
| `waza.py` / `waza-notes.md` | the move-data table (PM at file 0x3ABBCF6, retail in file 445's member 0 at 0xEEE) and the target bitmask (u16 at entry+6) for the strip's per-card targets |
| `radar-honey-probe.py` / `radar-notes.md` | the Poké Radar's derivation (species on grass slots 4/5/10/11, 22% — implemented in ProjectPM.kt) and the honey trees' NARC (encdata_ex.narc) |
| `ff-music-notes.md` | the FF/STEADY music mapping (PM's SoundSystem base, currentBGM, sSeqPlayer — static derivation + 11 live captures; §3.2's music row and §5.2's fix come from it) |
| `movetarget-notes.md` | the battle target panel's D-pad cursor reversed from the ov16 disassembly (row/col in a 3×2 grid, no wrap, per-frame dimming; the press-sequence algorithm and the app-side design for the strip's cards). §20 = the double-battle HUD fix; §21 = the PvP doubles fix (the mirrored-battle capture decode, the LINK-bit discriminator, the choosing-battler follow) + the effectiveness-on-the-strip work |
| `ndsfile.py` | the NitroFS + NARC reader (the FNT walk for PM's shifted ids; the GMIF+8 fix) — the python tools import it |
| `ScanBag3.java` / `ScanPockets2.java` / `Find218.java` | the bag pockets' decode; the Repel id hunt (note PM's pocket-size shifts, §3.3) |
| `DecodeEnc.java` | the first pass at PM's wild-encounter NARC (incomplete — see §5) |

**The capture workflow** (how every finding above was made):
1. In the app: save a state (the quick menu's SAVE STATE).
2. The states live at `Android/data/com.pokedaisy.netplay/files/states/<romCrc>/ss<N>` — copy
   them out (adb or the device's file manager).
3. MainRAM = the state's bytes 52..52+16 MiB (`dd if=ssN of=ram.bin bs=1 skip=52 count=16777216`).
   A DS state's PKDS header: magic "PKDS", version, the save-file CRC, the save length.

**The adb workflow** (the Odin was debugged this way):
```
adb logcat -s pokedaisy            # the app's own logs (fps, DS holds, FF music, item outcomes)
adb shell cat <file> > local       # pulling files when adb pull chokes on Git-Bash paths
adb shell am start -n com.pokedaisy.netplay/com.pokedaisy.app.LibraryActivity
```
The `pokedaisy` tag carries: the fps line (`paced`, `ffPerTick`, `underruns`, `catchup`,
`dsMusic=`), the telemetry line (`game=… connected=… party=… loc=…`), the DS hold on/off lines,
the dsTouchWanted flow flips, and the item-use outcomes.

---

## 5. Open issues / next work

0. **Doubles on ONE SCREEN — WORKING (2026-11-13 night, user-confirmed).** The strip runs PM's co-op
   doubles end to end: the FIGHT / move / target picks as big pills (the panel's own square order),
   TAP-TO-PICK on the cards (the game's own hit regions pressed with the stylus — NdsBattleTaps'
   targets), the cancel bar on the right, the co-op role tracked so the strip always drives the local
   player's battler, and the window held back while the strip owns the moment
   (EmulatorEngine.dsTouchSuppressed). **The D-pad highlight's per-card mapping — DONE (2026-11-15, in 0.4,
   tools/pm/movetarget-notes.md §5-6 implemented):** the 1-D ring model is out — the reader returns the CARD
   the panel cursor sits on (the row/col pair in the fixed 3×2 grid, read live at the fast poll), the cards
   mirror it 1:1 and dim exactly like the game's (the per-move coarse mode-table read — see the 0.5 fix
   below; a dimmed card is refused before its tap reaches the game), and the "Target k of N" counter is gone — a "selected" move
   (0x0000) brackets the one card the cursor is on, which is the honest pick. The strip owns every target
   pick whose validity mask reads; the game's own panel floats in only when it doesn't. The D-pad drive
   (NdsTargetPad) steers a card pick with the guarded press-sequence for the panel geometries without
   measured tap regions; the stylus stays the primary path.
   **0.4's card dimming was WRONG on device (user report, 2026-11-15): "all moves are greying out bibarel
   … still showing trapinch which should be greyout".** Root cause (tools/pm/movetarget-notes.md §3/§8,
   fixed in 0.5): the app read the fine cells (+0x1C+8·b+1 bit 0) as per-move validity — they're constant
   per battler across moves (ss0/ss1: identical for Bug Bite and Dig) and flip only on faint, so the
   valid foe stayed dimmed and the player's own square stayed lit. The real dimming is the game's coarse
   mode table (ov16 ROM, retail 0x022705B0 = PM 0x02282A90, 12 rows × 4 entries) indexed by the panel's
   mode byte (BattleInput+0x68C) and the square's grid value (the square's client's battle-side byte − 2,
   client list at bs+0x34, side byte at client+0x195): row 9 = [1,1,0,1] removes the self square only for
   single-foe picks, which is exactly what the game's touch panel showed. readGen4TargetValidity now
   embeds that table (offPanelFlags → offTargetMode = 0x68C); the drive (NdsTargetPad) got the validity
   mask too and routes with a BFS over the game's own walk semantics (skip over removed cells on the
   same axis, restore = rejected press) — the "dpad isn't consistent" report is the same root cause
   (the old validity fought the walk). Device re-test pending.
   **0.6 (same day): the D-pad walk report decoded** — the remaining symptoms were (a) the cursor bytes
   carry over from the moves panel (stale col 2 / 0xFF pairs) and the read returned −1 instead of the
   walk's own clamp → no brackets until a press clamped them ("press DOWN many times before the red
   brackets show") — readGen4TargetCursor now clamps like the walk; (b) the cancel bar's coarse entry
   is the game's OUT-OF-BOUNDS read into the fine buffer (coarseOut[4] = fineOut[0], the value-0
   square's fine cell bit 0 ∧ coarse[mode][0]) — in some battles the game itself rejects the cancel
   ("can't even move the brackets"); the app now reads it as validity bit 4 and dims the strip's
   cancel pill accordingly; (c) added the pokedaisy-targetread logcat trail (raw cursor + mode → card,
   on change) for the next live test.
   **0.7 (same day, commit 5127d7b4): the co-op two-handler fight** — the 0.6 live log's `active`
   toggling 1↔2 and the device screenshots (game bracket on ILLUMISE while the read said ALAKAZAM)
   decoded: PM's co-op target panel has TWO key handlers over ONE shared walk slot (the user's from
   record slots 0..1, the partner's 0x0227E1C8 — PM-only, not in retail ov16 — from slots 2..3), so
   the two players' placements evict each other's cursor mid-walk (notes §9); the drawn arrow comes
   from the per-player record, not the shared bytes; and for both-foes moves (mode 1/6) DOWN is
   always rejected in that battle (the ally square removed + the cancel bar dead = the game's own
   9-second dead zone). readGen4TargetCursor now also logs choosing (+0x68A) and the choosing
   client's record (client+0x80) so the next live test pins the arrow's source.
   **0.8 (same day, commit 82b1b539): the placement model decoded (notes §10)** — the kind-12 key
   handler (0x0227E398) + the validity reader (0x0227D1DC) disassembled in full correct §9: the
   second handler is kind 11's (the grouped both-foes panel), the record is per-panel-kind cursor
   memory, the fine gate is BIT 7 of the fine cell (the 0.5 "bit 0" was the wrong bit), the walk
   gates on the coarse out only (our BFS stands), and the first-press placement = the remembered
   rec[4..6] if its mode matches else the first fine-lit square (value order 3,1,0,2) else BR.
   readGen4TargetCursor now predicts the placement while active==0 so the strip's bracket matches
   the game's arrow before any press.
   **0.9 (same day, commit 5d9ac2c3): the strip owns the target cursor** — the user's report + ss4
   proved the game's D-pad walk never fires for the target panel in a co-op session at all (every
   cursor movement in the logs was a move choice's default placement). The strip now runs its OWN
   cursor exactly like the moves pills: the D-pad moves it (dimmed cards skipped, the cancel
   reachable), A sends the pick as a touch, B backs out; the bracket mirrors the strip's cursor
   (notes §11). The walk-cursor read stays for logging and the seed only.
   **0.10 (same day, commit 81b6ba3c): B leaves the target pick** — mode-3 B was dead because the
   taps' back() is state-gated to the move panel; it now presses the game's cancel bar as a touch
   (the same path as the strip's blue arrow, which the tester confirmed working), with the strip's
   leaving flag self-correcting if the game rejects the bar (notes §12).
   **0.11 (same day, commit 38981362): the self-only-move fixes** — the bracket is exactly the
   strip cursor's card (Protect's "user's side" grouping is gone), the cancel pill is never greyed
   (the bit-4 entry is the walk table's out-of-bounds read, which the touch path ignores), and a
   pick's prepare step zeroes the game's stale walk-cursor group before the touch — the "A does
   nothing" retries were the game's touch acceptance fighting leftover bytes (notes §13).
   **1.0 (2026-11-15, versionCode 26 / versionName 1.0.0): the target-pick chapter closed, the
   debug tooling out** — device-verified by the owner ("yes it's working nicely now"). The strip
   owns the target pick end to end: its own cursor (the moves architecture), the pick as a touch,
   the stale cursor cleared before every pick, B and the cancel arrow both leaving to the moves.
   The targetread/fast-poll debug logging and NdsTargetPad's drive diagnostics are out; the
   prediction runs only while the cursor is unplaced. The grouped both-foes bracket (Razor Leaf)
   is one bracket now — the strip walks card by card and either foe pill works; accepted by the
   owner. The APK ships no personal data (no secrets are baked at build time; the co-op relay is
   the player's own in-app setting). Release: DaisyPM-Netplay-1.0.0.apk, tagged v1.0.0.
   **1.0.1 (2026-11-16, versionCode 27 / versionName 1.0.1, commit 502a64a7): the test-session
   fixes** — (a) the online entry pill is now a small see-through circle with a white globe,
   GREEN while hosting/connected; a tap expands it to the session line with a size/fade
   transition and it retracts itself after 4 s; a tap on the expanded pill opens the dialog
   (PillButton is gone); (b) the grouped-target brackets are back for the true groups only:
   0x0004 = both foes (Razor Leaf), 0x0008 = all around (Discharge, Earthquake — the foes + the
   ally, the ally's card following the co-op role); Curse/Protect/Helping Hand stay single-card
   brackets (the 0.11 "one bracket" rule holds for single-target picks — notes §15); (c) a pill
   now also dims when its battler is FAINTED (the coarse mask never flips on faint; the card's
   MonView hp does), dimmed pills refused as before; (d) the in-app updater is OFF in this fork
   (UPDATER_OFF in build.gradle.kts + the guard in AppUpdateFlow.check): it pointed at UPSTREAM
   PokeDaisy's releases and "offered" 1.5.0.1 over this fork's own versions at every launch —
   when the fork ships its own releases, point AppUpdater.REPO at the fork and flip the flag;
   (e) the telemetry label reads PROJECT PM (gameLabel in ActiveTables.kt — see 5a). Release:
   DaisyPM-Netplay-1.0.1.apk.
   **1.0.2 (2026-11-16, versionCode 28 / versionName 1.0.2): the target-pick crash fixed** — the
   owner's Powder Snow session crashed the app: pressing RIGHT with the cursor already on the
   back arrow walked the D-pad at cell 5 and read off the end of the game's 4-entry grid
   (ArrayIndexOutOfBoundsException — a bug shipped with the strip's cursor in 0.9, exposed by
   the grouped moves). Also the walk's enabled-gate had gone stale after a battle's first pick
   (a later pick could refuse A on a lit card — the same session's "it wasn't selecting the
   target"). Both fixed by one reach rule (ptTargetReach): the cancel always on; a card needs
   its battler alive, its mask bit, and its group; the walk skips outside-the-group cards and
   the paint uses the same rule (notes §16). Releases: DaisyPM-Netplay-1.0.2.apk.
   **1.0.3 (versionCode 29, notes §17): the walk never strands on a dead cell** (LEFT on the
   cancel of a grouped move used to park the cursor on the excluded BL card, where A rightly
   refused), **the cursor on the cancel brackets the cancel ALONE** (the group bracket beside
   it read as a third selection), and **the dropped tap is retried** — ss0/ss2 read clean at
   the failed-A moment (right panel kind/mode, the dead foe's fine cell 0x00, the live one
   0xa4, the record on the live square): the game's touch acceptance drops the tap itself, so
   every pick now enters a retry watch (up to 2 re-presses 650 ms apart, only while the target
   panel is still up). The tap-drop's exact cause stays UNPINNED (the records (+0x80) and the
   choosing byte (+0x68A) are not cleared by prepare — the next hunt's lead).
   **1.0.4 (versionCode 30, notes §18): the walk is a direction graph** — UP from the cancel
   used to slide BR→TR only, so with the TR foe dead and BL group-excluded there was no way
   back to the live TL foe (B-and-retry was the only exit; ss2 confirmed the game side was
   clean). Each press now tries the cells that way in order and takes the first lit one; the
   no-strand rule survives as "nowhere to go = stay put". Releases: DaisyPM-Netplay-1.0.3.apk
   / -1.0.4.apk. **Device-verified by the owner ("good now it works").**
   **1.0.5 (versionCode 31, notes §19): the action bracket opens on FIGHT** — the stale RUN
   bracket (the last one from the previous battle) ran by accident when a battle started with
   the mode byte still set; the panel now brackets the FIGHT card on entry (mode == 1 →
   actionCursor = 0) and the bag close no longer resets it (mode stays 1).
   **1.0.6 (versionCode 32): the companion bag on the DS games — the game's own screens.**
   Every item flow that touches Pokémon now kicks off the game's own bag app (the owner's
   architecture call, like PC-anywhere): a USE / GIVE / TRASH tap from the companion bag or
   the HUD's item panel starts PM's bag child (overlay 84's ApplicationTemplate via the
   ApplicationManager param-list API 0x2084E80, param type 4, heap 55 — the game's own
   bag-runner's recipe, tools/pm/bag-notes.md §3–§5) and the companion window steps aside.
   Only the Repel stays an automatic write. TM / HMs print the move they teach
   ("TM89 GRASS KNOT" — the ROM's own machine table read from the cart's ARM9, PM's
   renumbering included) and USE the same way. Retail Platinum gets the same bag recipe
   (also overlay 84). **1.0.7 (versionCode 33): the first device test's crash fixed + the
   one-button shape** — the log caught the crash exactly (undefined ARM9 instruction at
   StartChild's entry: the job called 0x2084E80 even, running it as ARM; now 0x2084E81 with
   the Thumb bit — the reason every CallFns pointer is odd); the TM/HM names were missing
   because readTmMoves read the DS header's FNT/FAT fields instead of the ARM9's (0x20/0x2C);
   and the owner trimmed the taps to one button, USE (the game's own item menu offers USE /
   GIVE / trash / teach once the bag is open — the companion's GIVE / TRASH were
   duplicates). tools/pm/bag-notes.md §6 has the whole test log.
   **1.0.8 (versionCode 34): the bag opened the game's own way.** 1.0.7's StartChild param
   list was the wrong mechanism — the Thumb fix turned the crash into a PC-in-a-non-executable
   -region spin (the device log again). This round decoded the game's own chain from its START
   menu: the bag is a FIELD TASK (not an ApplicationManager child); the ARM9's menu glue
   (0x20A1840(fs, itemId, heap) on PM, 0x2099674 on retail) builds the wrapper's param block
   from the FieldSystem (mgr [fs+0xC], helper [fs+0x9C], Q = mgr+0x88 — all byte-verified
   against the healthy ss4 bag work) and starts the wrapper task from the ARM9's static
   template (0x020FFA14 PM / 0x020F6E00 retail) through the ARM9's task starter 0x203F758 /
   0x203CD84. The companion now fires ONE call — the game's whole chain, nothing hand-built
   (tools/pm/bag-notes.md §7). Device test pending.
   **1.0.9 (versionCode 35): the two real args, both bare-field crashes explained.** The
   third test's abort (prefetch abort, r0 = 0x37 = the heap id, r1 = a heap's name field,
   abort inside the allocator) decoded the game's own X-menu bag handler (PM 0x2044E04) end
   to end: it calls the glue as `0x20A1840([fs+0x80], pocket, 0xB)` — arg0 is the FIELD
   MENU'S context (0 while the field is free; a bare-field call fed the getters a context
   that doesn't exist = 1.0.8's garbage), arg1 is the pocket the bag opens at (a byte, not
   an item id), arg2 is heap 0xB (the 0x37 was a heap that doesn't exist = the allocator
   abort). The small USE / GIVE / TRASH / CANCEL menu is its own app that draws on top of the
   open bag (CANCEL returns into it), so it stays the game's two-step: the bag opens at the
   tapped item's pocket, one tap on the item gives the game's own menu. 1.0.9: the action is
   `LOAD32 [fs+0x80]` + the glue with the right args; on a refusal the companion presses X
   (the game creates the context itself) and retries (tools/pm/bag-notes.md §8). Device test:
   still crashed — the bag chapter is PARKED and moved to its own research chat
   ([bag research](t3-thread://v1/mcp%3A791e74a8-dfd8-4013-9f99-d015121b9c31)); §§1–8 of
   tools/pm/bag-notes.md hold the whole record.
   **1.0.10 (versionCode 36): the app tree REVERTED to 1.0.5 (the last build the owner ran
   without the bag crashes, RUN bracket fix included — 0de1a4e7) + both side-research
   chats implemented.** The bag work (1.0.6–1.0.9) is out of the build; the research notes
   stay. The double-battle HUD fix (tools/pm/movetarget-notes.md §20): the pad's
   `isDoubleBattle` exclusion now passes DS games through (the reader was proven correct on
   a live double battle; the GBA path keeps its singles-only steering), and the pad's mon
   card reads the local player's mon (`battlePlayer[gen4LocalBattler / 2]`). The companion
   hotkey + dual-screen work: one shared `toggleCompanion()` (hotkey, QUICK MENU wheel's
   COMPANION tile, FIELD HUD's COMPANION button), `SidePanel.toggle()` so the hotkey and the
   wheel close what's open on one-screen layouts, a non-DS two-screen toggle via
   `companionClosed` + `syncPresentation()`, and BACK on a two-screen DS game returns the
   companion to the bottom screen instead of opening the window over the top one (the
   closed-while-swapped reopen also goes back to its own screen).
   **1.0.10.1 (db367729): the companion's target grid** (the owner's request, a screenshot of a
   live pick): the BATTLE tab intercepts the target pick before the strip's dispatch and shows
   four cards in the panel's reading order (partner's foe TL, player's foe TR, player BL, ally
   BR) with species icons, names, genders, levels and HP bars, dimmed from the live mask and
   focused from the game's square cursor; taps press the game's squares as touch. The strip's
   target pills got their species icons too (c7a199a4).
   **1.0.11 (versionCode 37): PvP doubles get the pad back + move effectiveness everywhere.**
   The PvP-HUD bug (the two devices' captures: the strip missed the first pick on the Thor,
   dropped the pills on the second on the Odin) was the role pinning: PvP runs a REAL wireless
   battle — each device has its own game and the four battlers are MIRRORED across the two
   captures — so the local player picks for BOTH of their side's mons, the game asking in
   battler order (captures: steps [1,14,0,14] then [14,14,1,14]). The discriminator: every
   co-op capture has the battle's LINK bit (type 0x4A); PvP and offline doubles don't (0x3).
   Co-op keeps the role pinning; PvP/offline follows whichever of battlers 0/2 is choosing
   ([gen4ChoosingBattler]; the pad's and strip's mon cards follow it, the target reach's ally
   card and the strip's green/blue split respect the link flag). Effectiveness (the owner's
   ask): the strip's move cards show every foe's multiplier (the pane's move grid always
   did), and the strip latches the move being targeted so its target pills AND the target
   grid show the pending attack's multiplier on each card (coloured as battle INFO's verdicts;
   matched by species name — a same-species pair shares the verdict anyway). Order fix after the
   device test: the vs list is the game's own battler order — the opponent's LEFT first, which is
   OUR right (the mirror; BATTLE_POS_OPPONENT_LEFT = battler 1 pairs across the field) — so the
   move cards (strip and pane) and the Info/Stats panes show our LEFT foe's verdict first. The
   pane's move-card taps latch the pending move too (onMovePicked → pickedMove), so the target
   screens get the chips whichever HUD picked the move.
   **Follow-up fixes (same day, device-driven):** the GEN 5 battle style draws its own move
   cards (BattleControlsGen5) — they got the left-first order too. The INFO moves list's fixed
   row height (56 game pixels) cut the doubles' per-foe pills in half — 68 now (the foe
   details' 64 matched). The INFO pane's per-foe pills keep the mirrored order for the
   player's moves (a foe's own threat pills were already in visual order). And the target
   chips never showed at all: the latch was cleared on ANY non-target state, and the reader's
   state dips out of 3 for a beat (BUSY) between the pick and the panel opening — the latch
   died before the chips could render. It now retires when a new turn's action menu opens.
   Known limit: a move picked on the GAME's own touch menu never latches (no game-side
   "chosen move" field found in the battle input/ctx — a reverse-engineering hunt would be
   needed); the strip, the pane and the D-pad paths all latch.
   **1.1 (versionCode 38): the stable base.** All of the above, device-confirmed working on
   both handhelds (the Thor dual-screen and the Odin one-screen): co-op doubles, PvP doubles,
   the target grid + pills with per-target verdicts, the effectiveness chips everywhere, the
   battle HUD, the field HUD, the hotkey/wheel companion toggles. The bag chapter stays
   parked in its research chat.
   **1.1.1 (versionCode 39): the PC and the Pokémon summary show the top screen alone** on a
   one-screen DS LAYOUT (the owner's ask — their second screens are inert backdrops). The
   owner's ss8/ss9 (the Odin): the summary is its OWN app (init 0x2093AE1) and so is the
   PC's storage (0x21DEAC1) — neither runs through the map/Pokédex/bag container at
   0x2249401, so both are followed unambiguously in PM's topOnly touch rules (the array
   widened 2→4 slots). TOP_ONLY takes the dsMenuScreen side-by-side override off and the
   chosen (floating) layout stays. Device test: the PC and the summary went top-only as
   asked, AND the Pokédex came along — its page evidently shares the summary's app init.
   The owner LIKED it, so it stays: the PC, the summary and the Pokédex = the top screen
   alone; the bag, the party, the trainer card keep side by side. Retail Platinum's own
   addresses stay unfollowed (no captures of them).
   **1.1.2 (versionCode 40): the bag opens.** The research thread's recipe (bag-notes.md §9)
   implemented, one-button shape: USE on a PM / retail-Platinum item (companion ITEMS tab and
   the HUD's item panel; Repels keep their RAM-write use) starts a field task
   (stub/pk_nds_bag_task.c, run from the game's FieldTask_Run) that does the start menu's
   chain — ItemUseContext_Init on a heap-0xB block kept across opens, the bagCursor pocket
   set to the tapped item's pocket, FieldSystem_OpenBag — then waits for the bag's whole app
   chain to exit and restarts the field map itself with FieldSystem_StartFieldMap. The
   1.0.9-era crash (the bogus [fs+0x80] argument) is gone because nothing reads that word:
   the route needs no glue/wrapper/X-press at all. Bails safe: a child app up (battle,
   menu), no field map or no context = the task ends silently (NOT NOW / the bag never
   opens). The companion window steps aside on USED. French Platinum and the ports'
   bags aren't mapped (no button there); HeartGold's bag is its own app, unmapped.
   **1.1.3 (versionCode 41): the bag's close now replays the game's own fade-out.** The
   first on-device run (Eterna City, 2026-11-16) showed the game alive but the app cover
   stuck after closing the bag: the field logic ran (telemetry 60 fps, items used, the
   player walked blind) while the DS's screens went dark � the app's dark-detection
   (FIELD_DARK bits, the cover overlay in DsTouchWindow) read them correctly. The initial
   hypothesis (later disproven) was based on the game's own bag-open fading the field OUT
   (StartMenu_SelectBag: FieldMap_FadeScreen(FADE_TYPE_BRIGHTNESS_OUT), wait, then
   FieldSystem_OpenBag; the PC script's route fades out too). Our task opened over the
   lit field, so a missing pre-fade was blamed for the reload's black screens.
   **That root-cause claim was disproven by the owner's test;
   see bag-notes.md §10 and issue 8 below for the actual fade ABI bug.** The attempted dance: fade out, wait 14
   frames, open the bag, wait for the chain to exit, restart the field map, wait for it
   to run, fade in (the start menu's own REINIT order), wait 14 frames, end. Also on
   board: the field-bits telemetry (bits=0x� in the telemetry log line) and the "bag
   open:" mapping log for the item preselect check.
   **1.1.4 (versionCode 42): the fade ABI bug fixed.** PM's `FieldMap_FadeScreen(u8 direction)`
   takes ONLY the direction in r0 — the task now calls it with r0 = 0 (OUT) / 1 (IN), no fs
   argument, so the fade-out/fade-in dance (the game's own shape) actually runs; the other
   phases are unchanged. **Device-confirmed (2026-11-17, Odin): three bag opens+closes in
   a row, both screens return and the cover clears every time — the dark-after-close is
   FIXED.** Thor stays on 1.1.1 until the preselect is fixed, then both get the final
   build. The item preselect is HALF working: treasure-pocket items (Rare Bone, Helix
   Fossil, Yellow Shard) land right; ITEMS-pocket (Hard Stone) and TM-pocket taps land
   ONE SLOT ABOVE the tapped item and the item's USE/GIVE/TRASH menu doesn't open — a
   per-pocket index/semantics hunt (bag research thread).
   **1.1.5 (versionCode 43): the preselect off-by-one FIXED + TM names.** The bag research
   chat (before its Theos ran out) found it in the decompiled bag app (bag_main.c): the
   bag's item list opens with a PHANTOM EMPTY FIRST ROW ("the first line of the items list
   is partially hidden behind the UI, so we begin with an empty entry") and
   RestoreCursorPosition forces a saved position of 0 to 1 — the game's cursor position is
   1-based over that list. Our app wrote the 0-based index among filled items, landing one
   row above (the treasure items that looked right were at index 0, forced to 1 = right).
   openDsBag now writes position = index + 1 (and the task zeroes the pocket's scroll so
   the row is visible; the bag re-clamps the pair itself). Also: TMs/HMs in the companion
   ITEMS tab and the HUD item list now read "TM01 Focus Punch" / "HM05 Defog" — retail
   Platinum's machine moves appended to itemNamesPlatinum (PM 0.4.8's TM moves assumed
   unchanged). Test build on Odin only; Thor still on 1.1.1.
   **1.1.6 (versionCode 44): the bag's A tap automated + the TM names actually visible.**
   Device (Odin): the preselect lands right every time now; the bag's USE/GIVE/TRASH menu
   was still manual (the player's own A). openDsBag now schedules it: after the bag job's
   ops run, a poll on the emu thread waits for the bag child up over an exited field map
   (pm = {parent, child}: parent==0 && child!=0) AND the app's dark-detect hold over
   (dsHolding false — the hold suppresses keys), settles 10 frames, then taps A for 3
   frames through a new engine.tapKeys (OR-ed into the loop's pkSetKeys like the co-op's
   remote keys). Skips the tap whenever the game moved elsewhere, so no stray A reaches
   the field; a tap on an already-open menu just picks USE. The TM labels never showed
   because for DS games activeItemNames prefers NdsArt's cart-read names (the cart's text
   bank says "TM01" bare) — itemsPt now keeps the static "TM01 Focus Punch" labels for
   ids 328-427 unless the cart renamed its TMs or it's a Renegade cart (its machines may
   differ); Gen 5's branches untouched.
1. **The move-select bottom-screen flash** — FIXED by the strip work (2026-11-13): the strip owns
   the picks and `dsTouchSuppressed` holds the window; the user's sessions show no flash. (Keep this
   note until one more session confirms.)
2. **The STEADY FF music's song changes — FIXED (2026-11-15, device-confirmed: "working flawlessly").**
   The old mapping was the whole bug: the pre-revert currentBgm address
   (0x021D9088) read a constant 0x0100, so `pkNdsBgm()` returned −1 every frame, the copy never
   re-keyed, and `spedUp` stayed true. The real addresses (§3.2, tools/pm/ff-music-notes.md §4)
   are set in `pk_nds_field.cpp`'s `PLATINUM_PM` — no app-side change needed; retail's STEADY
   logic works on PM unmodified. 0.3 carries it.
   **The FF ramp-up residuals (accepted by the owner, 2026-11-15):** MUSIC OFF ramps in ~1 s
   (the SPU-mixing stop, aa6b94b5, did the 3 s → ~1 s); SPED-UP still sounds slowed a few
   seconds before the fit ramps (its SPU work stays by design — the music is the point — so the
   trial cadence, not a bug, sets the ramp; the persisted warm average 45ba6cae already took the
   session-cold start out). Both sit in the frame-fit's self-protecting probe design; left as is.
3. **The green Repel's HUD visibility — CLOSED (2026-11-13).** The real cause was `bagOff`
   (0x628, §3.3): the save-array read began 2 slots in, skipping the bag's first items. There
   is NO renumbering — the repels keep retail's ids (79/76/77; the old "green Repel = 218" mistook
   the Soothe Bell, retail id 218, one slot next to it), `repelKinds` stays `GEN4_REPEL_KINDS`.
4. **The wild encounter tables — SOLVED (2026-11-13), implemented as a live RAM read.** PM's
   WildEncounters entry is 0x1A8 = 424 bytes = 106 u32 words, and the game copies it **verbatim**
   from its NARC into MapHeaderData+0x920 on entering a map (byte-identical, checked on Eterna
   Forest (N) = map 593 and Route 205 = map 349). Structurally it is retail's decomp struct; what
   the prior session read as a "different slot layout" was the encodings: grass slots are
   `(min level, species)` 2-word pairs (no max; single level, like retail's own tables), and the
   surf/rod slots pack levels as `(min << 8 | max)` (Route 205 surf: 5150 = Marill 20-30,
   5160 = Azumarill 20-40; rods likewise, with w73/w84/w95 = the old/good/super rod bite rates,
   retail's 25/50/75, 0 = no fishing - Eterna Forest (N)). Full map:
   w0 grass rate | w1-24 grass 12×(min,species) | w25-26 swarm species ×2 (Eterna: Slakoth×2 =
   retail's swarm; 205: Bidoof+Budew) | w27-28 day pair | w29-30 night pair (each replaces grass
   slots 2,3 in its time; 205: day Lotad×2, night Volbeat+Illumise — the game Pokétch's own 20%s
   and the sheet's M/D/N weights agree; MORNING shows the base list) | w31-34 Poké Radar species ×4
   (Nincada×4 / Yanma×4) | w35-39 encounterRatesForms[5] (form-specific rates) | w40 unown table id
   | w41-50 dual-slot GBA pairs — ruby/sapphire/emerald/fr/lg, 2 species ints each (→ slots 2,3 with
   a GBA cart inserted; the "levels" the old note saw were the next species' low bytes; the honey
   species are NOT here — the honey table lives in its own NARC, see below)
   | w51 surf rate | w52-61 surf 5×((min<<8|max),species) | w62-72 zeros | w73+5×2 old rod
   | w84+5×2 good rod | w95+5×2 super rod.
   The retail NARC's entry carries the same structure (the generated retail table
   GuideGen4PlatinumGen.kt set 146, retail header 349 = Route 205: Bidoof/Budew/Wurmple/Kricketot/
   Silcoon/Cascoon/Beautifly/Dustox, surf Psyduck/Golduck, rods Magikarp/Barboach/Gyarados/Whiscash,
   bite rates 25/50/75 — the same word positions). PM changed the CONTENT, not the layout; the old
   "PM's grass region is longer / surf-rate offset 0x98C" note was the encodings unread — retail surf
   at 0x9EC never actually differed.
   **Implementation (this branch):** `ProjectPM.readWildTable` (reads fs 0x021CE4A8 → mhd → +0x920 via
   the MemoryReader, in `readGen4Telemetry`, gated on `cfg === GEN4_PROJECT_PM`) → `Telemetry.wildTable`
   → `SnapshotView.wildTable` → the WILD panel parses it with `ProjectPM.parseWildTable` (grass with
   the day/night pair swap, surf, 3 rods). **The two leftovers are SOLVED (2026-11-14,
   tools/pm/radar-notes.md):** the Poké Radar's species ride the grass slots' levels and the
   slot-draw weights (10/10/1/1 = 22% together) — the WILD panel draws the radar's rows
   (FieldHud.kt's POKÉ RADAR section, previously parsed and dropped); the honey trees live in
   their own NARC (`arc/encdata_ex.narc`, 21 trees mapped by the compiled `sHoneyTreeMapHeaderIDs`
   in overlay 5, the group tables + roll math verified in the compiled ov5; Munchlax leads at
   50% forces 15) — the WILD panel adds this map header's HONEY TREE rows with the player's own
   Munchlax trees (FieldHud.kt, ProjectPM.honeyTree/honeyPool/munchlaxTrees).
   **Still open:** the swarm pair (parsed and dropped; swarms only show when one is active —
   see 5b below).
5b. **The daily swarm — SCRATCHED (2026-11-16, the owner's call).** The capture couldn't happen:
   the sister's swarm dialog needs the National Dex, which the owner doesn't have yet, so ss3
   (saved at her dialog) has no swarm announcement to verify against. What the probe DID pin,
   for whenever this comes back: encdata_ex member 1 (the "daily swarm table" per the decomp
   names) is NOT (species,map) pairs — it is a 12-byte header {2, 228, 300} + 528 u16 ids in
   runs with a stride of 32 (0x249..0x25a, 0x269..0x27a, …) — matrix-cell-style ids, plausibly
   the swarmed cells per day; byte-identical between retail and PM (PM didn't touch it). The
   day formula lives in pokeplatinum's special_encounter/swarm code (ARM9, not the mapped
   overlays) — a fresh RE chapter, not a quick win. The per-route swarm species in the wild
   entries (w25,26) remain correct and documented (item 4 above). The capture protocol when
   the owner HAS the dex: talk to the sister, note her line, save a state; search RAM/save for
   the (species, map) pair.
5. **The minimap / PM's added maps — CLOSED (2026-11-14, tools/pm/map-notes.md).** PM added
   exactly ONE map header (594 entries = retail's 593 + the appended Eterna Forest (N), header
   593): it lives on map matrix 7, not the main 30×30, so the fix is config-only —
   `GEN4_PROJECT_PM.mapPlaces[593] = "Eterna Forest North"` (the game's own name, pl_msg member
   433 line 127) and `townMap.headerPlaces[593] = 127` (the new place id, which stops the minimap
   hiding; the saved exit-block fallback is the game's own behavior for non-main-matrix maps —
   do NOT add 593 to mainMatrixHeaders). The HUD's crop follows the trainer through the
   telemetry's regionMapTile, and Platinum's towns + the player's head draw (see the minimap
   commits).
6. **PC-anywhere / item-use-via-calls — WORKING (2026-11-14, user-confirmed).** The storage menu
   opens from anywhere (a route, a Pokémon Center); the crash saga's real cause was the shifted
   `PLATINUM_PM` initializer handing the jobs the French call set (see §3.2), not the script
   engine — id 2018 resolves identically in both ROMs, PM's 23 script commands are appended, and
   the hook point is proven by PM's own ov5 Application template. The re-verification lives in
   tools/pm/call-notes.md (§1–§4 static, §7 resolution) with the reusable tool tools/pm/calls.py.
   **FLY stays disabled** — three of its functions changed in the hack
   (`saveDataGetParty`, `fieldMovesFlyTask`, `fieldMovesCheckFly`) and need one live post-FLY
   save-state trace (the melonDS fault diagnostics — register/PC-ring dumps — are in place for it);
   FLY_CHECK bails safely, PC is unaffected.
7. **Repel when the counter reaches 0 — CLOSED.** The game's own "use another?" prompt when a
   Repel wears off is covered: the game's Task_UseRepel keeps the just-used kind in a config'd
   variable (`lastRepelVar`, FieldItems.kt) and the repel action falls back through the family
   (`repelKinds`), so the shortcut uses whatever the player has; the item-use outcomes
   (STILL_ACTIVE / NONE_LEFT / NOT_NOW) already drive the companion's messages.

---

### 5a. Known cosmetic

- ~~**The Poller's `game=` label says PLATINUM on PM**~~ — FIXED in 1.0.1: `gameLabel` in
  ActiveTables.kt returns "PROJECT PM" while `projectPM` is set (the kind stays PLATINUM; the
  telemetry line shows the hack's own name).

### 5c. To-do list (2026-11-16, refreshed — the target-strip chapter is DONE and verified)

Done this session (all shipped in 1.0.1–1.0.4 and device-verified): the online pill's globe
(green while live, tap-to-expand, auto-retract), the grouped brackets back + fainted pills
dimming, the updater off, the PROJECT PM label, and the whole target-strip fix series (the
crash, the stranded walk, the triple bracket, the dropped-tap retry, the walk graph). The
owner confirmed the strip: "good now it works".

1. **The in-app ROM patcher** — the next REAL project, large, unstarted: patch a retail
   Platinum in-app instead of the external setup tool. Start with a design pass (what the
   setup tool applies, where the patch data comes from, storage/input handling).
2. **The swarm** — SCRATCHED for now (5b has the findings + the dex capture protocol to
   reopen it later).
3. **FLY enable** — deliberately LAST: needs the owner to have a Fly mon, then one post-FLY
   save-state capture; nothing traced so far (the decomp names in calls.py FN_ADDRS —
   fieldMovesCheckFly / checkFlyLocationUnlocked — are the entry points when it opens).
4. **Publish v1.0.x to GitHub** — on hold (the owner's call; the updater stays off until the
   fork has its own releases — see the 1.0.1 entry). Current release = 1.0.4, tag v1.0.0 is
   the only tag.
5. **The dropped-tap root cause** — OPEN, low priority (the retry works around it): pin why
   the game's touch acceptance drops a target tap (§17's lead: the record/choosing bytes
   prepare doesn't clear).
6. **Public netplay rooms** — SCRATCHED by the owner (unnecessary).
7. **Showing the co-op partner's pick on the target strip** — SCRATCHED by the owner
   (unnecessary / likely impossible across devices).
8. **The bag chapter (1.0.6–1.0.9) — PARKED, then IMPLEMENTED (1.1.2) from the research
   thread's report** ([bag
   research](t3-thread://v1/mcp%3A791e74a8-dfd8-4013-9f99-d015121b9c31); §§1–8 of
   tools/pm/bag-notes.md = the record, §9 = its findings). All three 1.0.x-era crash
   signatures are explained by §9 ([fs+0x80] was never a menu context) and the working route
   (the start-menu one, no glue/wrapper/X-press) is what the build now runs — see the 1.1.2
   chronicle above. **The dark-after-close failure is now root-caused (2026-11-17,
   tools/pm/bag-notes.md §10):** `FieldMap_FadeScreen` takes ONLY `u8 direction` in r0,
   not `(fs, direction)`. Both calls passed fs in r0 and hit PM's returning assertion;
   the reload completed but master brightness remained **0x8010 on BOTH screens**.
   Correct parsing of the saved states (16-byte melonDS section headers, not 12) proves
   the brightness state; ss1b/resume also retain PM's invalid-fade marker 1000. The
   parent and VBlank callback are live, contrary to earlier forensic summaries.
   Source and bag blob corrected with the one-argument ABI; static instruction/size/
   relocation checks pass. **CLOSED (2026-11-17, 1.2.0): the fade ABI fix device-confirmed
   (three closes, both screens back), the preselect right (the 1-based cursor over the
   phantom-empty-first-row list), the auto-A working (state-gated), the TM names in, and
   the bag page top-only. The chapter's leftovers (trash, giving, teaching) stay
   unverified — future work if the owner asks.**
   **1.2.0.1 (versionCode 55, `da462231`, 2026-11-17): the layout work stays, the PC
   and the bag-blob line reset.** The owner's call after the 1.2.3/1.2.4 device test
   (the WHICH-PC script still ended after the login sound, see tools/pm/pc-notes.md):
   the tree is **1.2.0 + only 1.2.2's layout fix**. Kept (1.2.2's hunks verbatim):
   DS LAYOUT's menus follow the chosen layout (tools/pm/layout-notes.md), the bag
   top-only C-side by init+main (`0x02249401` + `0x022495CD`, both the companion's and
   the X-menu's routes; the whole `dsBagTopOnly` / `scheduleBagPageWatch` machinery
   deleted), OPTIONS + TRAINER CARD side-by-side via `FIELD_WIDE_MENU` (262144,
   `pk_nds_field.h` + `MgbaCore.kt`), battle code untouched. Back at 1.2.0's bytes:
   the PC tile's storage-only synthetic (`PK_NDS_PLATINUM_PC`; the PM WHICH-PC script
   path, 1.2.1's item-flow stack gate, and the 1.2.2/1.2.3 args move are out —
   `PK_NDS_BAG_ADDR` back to `0x01FFCC00`, the bag blob back to its 1008-byte build);
   the 1.2.1–1.2.4 commits stay in branch history for a re-land. Cost of the
   composition: bag-notes §11.5's bug 2 (a bag item flow that continues past the bag,
   e.g. a TM teaching, races the field restart) is live again in 1.2.0.1; §11.5's
   bug 1 is gone by construction (the session machinery it lived in was deleted).
   Verified by tree diff against 1.2.0 and 1.2.2 (delta = the layout fix + the version
   bump only), clean `:app:compileDebugKotlin` + `:app:externalNativeBuildDebug`,
   exported as `DaisyPM-Netplay-1.2.0.1.apk` and installed on Odin (device read back
   versionCode 55; its USB link flapped during the install — the streamed install
   reported a failure the first try but the package landed, re-run `install -r`
   if in doubt).
9. **Target verdict chips on a game-menu pick** — OPEN, minor: when the move is picked on
   the GAME's own touch menu (not the strip, the pane or the D-pad), the target pills/grid
   show no chips (the latch never fires). Pinning the game-side "chosen move" field needs a
   capture at a target pick with a KNOWN picked move + a memory hunt; the chip-less pick
   still works normally otherwise.

---

## 6. Building

**Releases of this fork** (the artifact goes to the Desktop as `DaisyPM-Netplay-<ver>.apk`, signed
with the untracked release key so it sideloads over the installed one):

**A compiled version-by-version record lives outside the repo at
`~/Desktop/Pokedaisy-PM/Pokedaisy-PM-docs/`** (2026-11-17): every version 0 → 1.2.0.1 with
its commits, findings, exports and device tests, plus copies of the research notes — built
for the jump to upstream 1.6.0. This file and the notes stay the durable in-repo record.

- **0.3 (2026-11-15, git tag `0.3`)** — the current state: the netplay bridge + the full PM
  adaptation as of this record, PC-anywhere working, the WILD panel (live tables, radar, honey
  trees), the minimap fixes, and the FF work closed (STEADY on PM working flawlessly on device;
  MUSIC OFF ramps ~1 s; SPED-UP's warm-average persistence). The last known-good build.
- 0.1 / 0.2 (2026-11-13/14) — the build-up history; 0.2 = `8a88f658`.
- **0.4 (2026-11-15, `89011581`)** — the move-target D-pad cards (tools/pm/movetarget-notes.md): the
  card-index cursor read, per-card dimming + tap refusal, the NdsTargetPad drive. ON-DEVICE the card
  dimming proved wrong (see §5.0's 0.5 note) — treat 0.4 as superseded.
- 0.5 → 1.2.4 (2026-11-15…17) — the target-strip chapter's landing, the bag chapter
  (1.0.6 → 1.2.0: §5c item 8 + tools/pm/bag-notes.md), the one-screen DS LAYOUT work and
  the WHICH-PC script attempt (1.2.2–1.2.4, superseded); the per-build details are in
  git log and the §5c chronicle.
- **1.2.0.1 (2026-11-17, `da462231`, versionCode 55)** — the owner's composition:
  1.2.0 (the working storage-only PC) + only 1.2.2's layout fix (menus follow the chosen
  DS LAYOUT, the bag top-only C-side, OPTIONS / trainer card `FIELD_WIDE_MENU`); the
  1.2.1–1.2.4 PC / bag-blob line out of the tree, kept in branch history. §5c's 1.2.0.1
  note has the exact pieces and the one known regression (bag-notes §11.5 bug 2 back).
- **1.3.0 (2026-11-17, versionCode 56, the upstream 1.6.0 merge, merge commit `7a4207ac` +
  the fixes commit `71e765d5`)** — upstream PokeDaisy 1.6.0 (`69f5b1ea`, 372 commits since the
  1.5.0.1 fork point) merged into `project-pm`; **every PM change kept** (the owner's rule).
  What the merge did, where it touched PM:
  - The fork's side wins where the battle work collides: a double's target pick (steps 5/6)
    still holds the battle menu up for the companion's target cards — upstream's new
    "float the touch screen in for a double's target pick" (its GitHub #663) is overridden
    for the strip-owning pick; upstream's per-battler step aliasing (the second battler's
    choosing step read from the byte at +16) folded in on top (it helps the strip: the same
    battle-type word, bs + offBattleContext - 4, both sides already used).
  - Every DS transition still plays through as the game made it: `stepDsHold` releases the
    hold, upstream's dsHold.fast never engages. The frame-fit back-off ceiling stays 600 (5 s).
  - DS LAYOUT: menus follow the chosen layout; OPTIONS / TRAINER CARD stay side by side via
    `FIELD_WIDE_MENU` — moved to bit 524288 (upstream introduced its GBA `FIELD_WINDOW` at the
    same 262144 in MgbaCore.kt's shared constant list; the C side's DS bits run beside it).
  - The netplay bridge re-landed on upstream's renamed cores (`pk_ndsm_*` behind
    `pk_nds_core.cpp`, plus a new DSperate core): Pump before every frame in
    `pk_ndsm_run_frame` (skipped/FF frames still pump — upstream's DS frame skip is a
    `SetDraw` flag, the core still runs), ResetRomState on ROM/state load, Shutdown in the
    deinit's early-return path too, so a core switch while online can't leave sockets.
  - The companion data moved under upstream's KMP `shared` module (companion/data + i18n
    compile for iOS too): `WazaTable` and `Gen4Reader.clearGen4TargetCursor` now read and
    write through `EmulatorCore` (new `writeBytes` on the interface, no-op default;
    `MgbaEmulatorCore` maps it to `MgbaCore.pkWriteBytes`). Translations added for the
    fork's strings the shared translation test now covers (POKÉ RADAR / HONEY TREE / the
    updater-off line).
  - The fork's own `org.gradle.configuration-cache=true` turned off: upstream 1.6.0's
    KotlinCompile exclude lambda doesn't store under it; upstream doesn't enable it either.
  - Submodules: melonDS stays at the fork's commits (SPU::SetMasterEnabled + the fault
    diagnostics, both ahead of upstream's `b86390e` pointer) with upstream's updated
    melonds-pokedaisy.patch applying at configure time (the dirty patch working tree was
    reset so the new patch applies fresh); DSperate moved to upstream's v3.4.1 (`ecb27c96`);
    the new upstream submodules (armgba / azahar / gpsp / zlib) added, uninitialized — they
    only matter for 3DS and libretro builds.
  - Version 56 / 1.3.0; UPDATER_OFF, the `com.pokedaisy.netplay` applicationId, the
    committed keystore and keystore.properties kept.
  Verified: `:app:compileDebugKotlin`, `:shared:testDebugUnitTest` (the shared data tests,
  green), `:app:externalNativeBuildDebug`, `assembleDebug`, and `assembleRelease` all clean;
  signed with the committed key, exported as `DaisyPM-Netplay-1.3.0.apk` and
  installed on both devices (`adb -s e4baccd install -r` on Odin, `-s 4b266668` on the
  Thor; both read back versionCode 56), then force-stopped — the owner's symptomatic
  device test is next.
- **1.4.0 (2026-11-17, versionCode 57, the upstream 1.6.1 hotfix merge, merge commit
  `db345eb5`)** — upstream PokeDaisy v1.6.1 (`8b7d4b0f`) merged into `project-pm`;
  **every PM change kept**. The hotfix's headline fix is the one our 1.3.0 device
  testing ran into: upstream's GitHub #638 change (a frame drawn a refresh later goes up
  on the refresh that starts the next one — `EmulatorView` held `vsyncNow < readyShowAt`)
  was reverted; on a DS at 120 Hz it held every frame forever (our `pokedaisy/pmframe`
  diagnostic captured exactly that branch — the throwaway instrumentation and its
  `app/build.gradle.kts` release-key debug hack are in the stash
  "TEMP pm-frame diagnosis on 1.3.0"). Also upstream's: the library emptied after
  updating from 1.5 (RomFolder's scan cache thrown away whole — now only blocked-sized
  files are rechecked and a long scan saves every 3 s), `EmulatorEngine.loop` split into
  a private inner `GameRun` with a method per frame stage (ART's 10,000 dex limit;
  `scripts/check_dex_methods.py`), a game's first 10 s of underruns don't count toward
  the audio fallback, an archive with no game says so instead of closing, DS on one
  screen: the battle strip takes SHADERS like the game around it, Unbound FLY without a
  knowing Pokémon as its party menu allows. Merge notes, where it touched PM:
  - The fork's per-frame loop body was re-applied onto the new `GameRun` stages:
    `ndsTargetPad.tick()` after `ndsTaps.tick()` and `keys or tapNow()` in
    `beforeFrame()`; Project PM's fade-gated touch rules (`dsTouchSuppressed`,
    `pkNdsFade() == 0`, the battle's FADES bit) in `watchScreens()`; `FIELD_WIDE_MENU`'s
    `dsWideMenu` settle + its reset; `fieldStateLive` in `fieldStep()`; the SPU-mix-off
    (`pkNdsSetSpuEnabled`) in `musicStep()`; `ffFit.flushWarm()` into `loop()`'s finally
    (as `run.ffFit.flushWarm()` — the fit moved into `GameRun` with the refactor).
    The 1.6.1 side won every conflict (its refactor is the base structure), the fork's
    edits landed inside its methods. `frameCoop?.afterFrame()` (upstream's `frameCoop`
    field) replaces the fork's `coop?.afterFrame()`.
  - `stepDsHold`'s PM revert (transitions play as the game made them, no fast hold) is
    untouched by 1.6.1's split; the frame-fit's back-off ceiling stays 600.
  - `EmulatorView` auto-merged clean (the fork had no changes there; the #638 revert
    also removed its `showAtSource` / `vsyncNow` wiring from `PokeDaisyActivity`).
  - `PokeDaisyActivity` auto-merged with no conflicts; the PM bag-item / target-strip /
    PC-anywhere work is intact (checked by diff against v1.6.1).
  - Version 57 / 1.4.0; UPDATER_OFF, the `com.pokedaisy.netplay` applicationId, the
    committed keystore and keystore.properties kept. Upstream's 1.6.1 app changes are
    all in (WHATS_NEW's FLY lines, the map / quick-menu / Fly data changes).
  Verified: `:app:compileDebugKotlin`, `:shared:compileDebugKotlinAndroid`,
  `:shared:testDebugUnitTest -Pquick` (green), `:app:externalNativeBuildDebug`,
  `assembleRelease` clean; exported as `DaisyPM-Netplay-1.4.0.apk` and installed on
  Odin (`e4baccd`, read back versionCode 57), then force-stopped. The Thor (`4b266668`)
  wasn't connected at the time — install it there when it is.
- **1.4.1 (2026-11-17, versionCode 58, `819cd203`)** — DS FRAME SKIP: upstream's 1.5.1
  DS frame skip (first in this fork with the 1.6.0 merge) decided from a fixed
  85%-of-a-60-Hz-frame budget, so on the Odin's 120 Hz screen — where vsync pacing gives
  every 1x frame two refreshes (~33 ms) — a device on battery (~19 ms frames, the
  governor clocking down until the charger's in) read as too slow and skipped anyway:
  the on-screen fps at 30 until plugging in brought the frames under 14.2 ms again. The
  engine now sets the skip budget from the pacing (`pacedPerFrame` x refresh period
  x 0.85; the fixed default on the timer's fallback), and the new
  SETTINGS > DS FRAME SKIP row (both screens, NEW tag `ds_frame_skip`) turns the skip
  off entirely — every frame drawn, a device that can't finish them then runs the game
  slower instead (the pre-1.5.1 behaviour). Manual's Screen page + the settings
  reference, the eight translations, keywords. `PerformanceGuardsTest`'s `read()`
  normalizes CRLF (autocrlf checkouts made the guards fail on this machine). Verified
  `:app:compileDebugKotlin`, DsFrameSkip / Translations / PerformanceGuards / Prefs tests,
  `:shared:testDebugUnitTest -Pquick`, `assembleRelease`; exported
  `DaisyPM-Netplay-1.4.1.apk` (Desktop and Desktop/Pokedaisy-PM) and installed on Odin
  (read back versionCode 58), then force-stopped. The Thor still to install.
- **1.4.2 (2026-11-18, versionCode 59, `7bd26976`)** — DS FRAME SKIP defaults OFF for
  the fork (the owner's call after playing 1.4.1 with the skip off): every frame drawn,
  a device that can't finish the frames then runs the game slower instead; ON brings
  upstream's 1.5.1 skip back. Manual's defaults and the switch section retitled
  ("The frame skip switch", links updated). Verified compile + DsFrameSkip tests +
  `assembleRelease`; exported `DaisyPM-Netplay-1.4.2.apk` (Desktop and
  Desktop/Pokedaisy-PM). Odin wasn't connected at export time — install when it is
  (the Thor too).
- **1.4.3 (2026-11-19, versionCode 60, `6a9df208`)** — the 60 Hz `Surface.setFrameRate`
  vote dropped (upstream 1.5.x's, over the game's surface on every start): on the
  Odin 3 Portal (sun, dual-mode 60/120 panel, SF's `frameRateOverrideConfig` enabled)
  it made the display flap between the modes — the FPS panel's refresh reading followed
  (the owner's "isn't recognizing my 120hz, switching back and forth"), and every mode
  switch fed both periods into the engine's vsync EWMA, so `vsyncsPerFrame()` failed its
  1.5% check mid-transition and pacing fell to the timer until it settled. Without the
  vote the display keeps its own default (120), and pacing handles whatever it reports
  (`paced=2` at 120 Hz — the old Odin's 1.3.0 ran exactly that, `refresh=120.26Hz`
  stable). 1.4.2 was also installed on the Thor and the Portal on 2026-11-19 (both read
  back 59); 1.4.3 installed on the Portal (read back 60) — the Thor still at 1.4.2
  until it's connected again.
- **1.4.4 (2026-11-20, versionCode 61)** — the Odin 3 Portal's swap timing was ragged
  (its GL thread returned frames in 10-12 ms gaps among the 8.3 ms ones at a 120 Hz
  rate): vsync pacing ran the game at ticks ÷ 2 (~60.5 fps) while its audio made
  59.8 fps worth of samples, and the 1%-range audio DRC couldn't close that 1.3% gap
  — the buffer drifted to the HOLD line (5-20 held frames a minute: the owner's
  "slowdowns from time to time"), the refresh EWMA sagged to ~113 Hz (the strict
  1.5% check flipped pacing to the timer mid-play, the owner's "VSYNC in a battle,
  TIMER outside"), and every song change the track's stall burst the game to 68-85 fps
  with 450-610 audio frames cut off (the crackle when changing songs). Three parts,
  all measured from the Portal's fps logs: (1) `VsyncCheck` gained a late-tick share
  check — when the window's ticks run at the screen's own mode, a tick over 1.15× the
  mode's period is a late one; ≥8% of the window (and ≥6 ticks) for 2 of 4 windows and
  the ticks are `unreliable (ragged spacing)` → the game paces on the timer. The
  Portal measured 13-46% late ticks and struck at once; the Thor's model in
  `VsyncCheckTest` (±2 ms jitter, 1-in-50 skipped refresh = ~2% late) never comes
  close. (2) `vsyncsPerFrame()` picks its multiple from the display's own mode when
  the windowed tick rate matches it (±10%), instead of the per-delta EWMA — a wobbly
  average could no longer flip `paced` mid-play on an even screen. (3) `onVsync`
  feeds its timing averages only deltas within 25% of the mode's period while the
  ticks run at the mode (a late tick isn't the display changing); a display really
  running below its fastest mode ticks at that other rate and measures as before.
  The TEMP instrumentation that drove this (release-key debug signing, the fps line
  into `files/debug/fps.txt` on the Portal) is out again. Installed on the Portal
  (a debug copy first, then this one); the reading may still wander 115-122 Hz there
  (cosmetic — nothing keys off it).
- **1.7.0-pm.1 (2026-11-30, versionCode 62, branch `project-pm-170`, commits `cf720479` +
  the fix `92dfb364`)** — re-ported onto upstream v1.7.0-beta.1. No common ancestor, so
  not a merge: each changed file was 3-way merged against the v1.6.1 base on the new branch,
  fork bits re-added on top of upstream's architecture. Upstream pieces adopted as-is:
  the shared tree split (`shared/` data + `shared-ui/` UI, companion data/i18n compile for
  iOS too), the native core split (`pk_nds_core.cpp` dispatching `pk_ndsm_*` / DSperate /
  BananaDS; the PM bridge Pump / ResetRomState / Shutdown hooks re-landed behind
  `PK_PM_BRIDGE`), upstream's action-ID scheme in the battle controls, DS CPU BOOST and
  the DS layout work. PM additions carried over whole: the PMRELAY1 bridge (core, JNI,
  `PmOnline*` UI/service), the target strip / NdsTargetPad / WILD panel / bag preselect /
  PC-anywhere companion work, DS FRAME SKIP (default OFF), the 1.4.3 frame-rate-vote
  removal and 1.4.4 pacing fixes, `UPDATER_OFF`, `com.pokedaisy.netplay`. Where the fork
  deliberately diverges, the fork condition is inlined rather than reusing an upstream
  helper (e.g. `battleButtonsWanted`'s doubles exclusion — PM co-op battles are all doubles).
  - **The fix (`92dfb364`)** — on-device testing found the double-battle target pick dead
    after the merge, from two independent regressions: (1) the engine's fast battle sample
    (`onBattleInputSample`) had been nested inside `onShinyFound`'s `runOnUiThread` closure
    during the port, so the target reads (validity mask, square cursor) never fired — moved
    back to the `with(engine)` top level; (2) the merged `NdsBattleTaps.queue()` gate dropped
    the fork's `TARGET_SELECT` case, so every target pick was silently discarded — the gate
    now also accepts `BATTLE_INPUT_TARGET_SELECT` (state 6). Regression tests added to
    `NdsBattleTapsTest` (`aTargetPickPressesTheSquareWhileThePanelIsUp`,
    `aTargetPickOutsideThePanelIsDropped`); the fork's second-screen target feed re-wired
    through `DualScreenPresentation.companionView`'s new params. Engine note: upstream's
    tick gate is now `if (nds && !dsHeld)` — a transition hold (`NdsBattleTaps.setHeld`)
    discards picks mid-transition, verified intended.
  Verified: `:shared:testDebugUnitTest --tests '*NdsBattleTapsTest*'`, `:app:assembleRelease`
  clean; exported `DaisyPM-Netplay-1.7.0-pm.1.apk` and installed on both devices. On-device
  checks after the fix: the Odin picked KRABBY in the target grid (Razor Leaf confirmed, the
  battle resolved to the field), the Thor picked KRABBY on the companion's second screen —
  the pick landed and the turn advanced.
- **1.7.0-pm.2 (2026-12-01, versionCode 63, branch `project-pm-170b2`, merge `71ffb8c6` + the
  gate `540fd18b`)** — upstream PokeDaisy **v1.7.0-beta.2** merged. A true three-way merge this
  time: the branch sits directly on upstream's v1.7.0-beta.1, so git carried their 348 changed
  files itself and only 8 files conflicted (gradle versions, the engine's D-pad step counting
  beside the fork's tap bits, the side panel's hotkey toggle — upstream's `togglePanel` replaced
  by the fork's book-mode-respecting `toggle()`, the NEW tags' BACKUPS WHILE PLAYING / AUTO
  STATE / OTHER VERSION / BUILT-IN CHEATS rows beside DS FRAME SKIP, the strip's `openMoves`
  (upstream's last-picked fix) beside the target retry loop and picked-move latch, the managed
  battles' `linked` read over upstream's type-derived doubles, the HUD's radar rows beside
  DIVE, upstream's compat/tools bits).
  - **The gate** — the fork's co-op battle UI now runs on Project PM alone: the Gen 4 reader's
    target steps (5/6 in a double) map to TARGET_SELECT only when `projectPM`, the
    `BattleControlsScreen`'s TargetGrid intercept requires it, and the doubles clause of
    `buttonsWanted` is `pmDoubles`. Every other game runs upstream's own battle flow (their
    strip, their floating target panel, doubles' buttons excluded) — upstream's beta testers
    exercise those paths, so the fork's untested behavioral branches can't break them. Kept
    global on purpose: the pacing fixes, the DS FRAME SKIP switch (off by default) and the
    updater-off.
  - Upstream's beta.2 features all in: BACKUPS WHILE PLAYING, AUTO STATE, BUILT-IN CHEATS +
    DS cheat databases, Gen 5 battle buttons on B2W2 / Boundless, B2W2 switching from the
    companion, the DS microphone, FOUND IN / ALL BOSSES, OTHER VERSION, DS BAGS tabs, .dsv /
    .duc saves, IPS / UPS patching, 3DS games upright, the Christmas theme.
  Verified: `:shared:testDebugUnitTest` / `:shared-ui` quick suites and `:app:compileReleaseKotlin`
  clean; the app's quick suite fails only where it failed identically on the pre-merge branch
  (Windows-only environment issues: symlink privileges in RomFolderTest, `File.renameTo` in
  RzipSaveTest, a Windows path assertion in N3dsSavesTest — upstream's own beta.2 change,
  timing in FfPacingTest). `assembleRelease` exported as
  `DaisyPM-Netplay-1.7.0-pm.2.apk`.
  - **The device matrix, round one (2026-12-01, Thor `4b266668`)**: co-op battles between the
    Thor and the Odin 3 Portal work — host, join, the target picks from the companion's target
    grid, the co-op battle UI. Two merge regressions found and fixed (`5d5edbe6`):
    the battle strip's visibility gate and the online pill.
    - **The pills on the top screen** (the co-op battle strip showing over every DS game's
      battle on a two-screen device): the gate had rewritten the strip's `(dsFloats && !dsPip)`
      tail to apply to PM doubles alone — pre-merge it applies to *every* DS battle, and it is
      what keeps the strip off two-screen devices (the touch screen lives on the second display
      there, so nothing floats). Restored the tail for all DS battles, keeping the doubles
      exception for PM; the Thor shows no pills in any game again, PM included, and one-screen
      layouts keep PM's strip.
    - **The online pill** (the globe icon over the game): `PmOnlineLayer` was mounted on every
      DS game — that predates the merge (the fork's own wiring) but stood out in the side-by-side
      test. Now mounted on the PM cart alone (`romIsNds && projectPM`; the flag is set by the
      Poller's detect a beat after the game loads, so the pill appears with detection).
    Fix build re-installed on the Thor. Still to do: the matrix on the Odin, retail Platinum
    single + doubles, a B2W2 battle, a GBA sanity check, and a two-device online session over
    the relay.

```
git clone <this repo> pokedaisy
cd pokedaisy
git submodule update --init --recursive        # mgba, rcheevos, melonds (1.1 pin), dsperate
cp local.mk.example local.mk                   # not needed for a plain build
# Android SDK 34, NDK 28.2.13676358, CMake 3.22.1, JDK 21; local.properties → sdk.dir
./gradlew assembleRelease                      # signed with keystore.properties's key
# the APK: app/build/outputs/apk/release/
```

The toolchain that worked on Windows: Temurin JDK 21 + cmdline-tools' sdkmanager for
`platforms;android-34 build-tools;34.0.0 ndk;28.2.13676358 cmake;3.22.1`, `local.properties`
with forward slashes (`sdk.dir=C:/Users/...`).

Device debugging: USB debugging on, `adb devices`, the app logs under the `pokedaisy` tag.

---

## 7. License / provenance

- The netplay bridge is GPL (melonDS / the pm-online fork's terms) — kept in its files' headers.
- Project PM — the "PM" stands for **Platinum Multiplayer** — is ComicartOlie's Platinum fork (the
  patch, the setup tool); the melonDS-Project-PM emulator fork is the online-play reference.
- The clean Platinum ROM is only ever touched locally for diffs (never in the repo, never in a
  build).
