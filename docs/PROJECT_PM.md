# Project PM for PokeDaisy — the fork's technical record

**Project PM** ("PM" = Platinum Multiplayer) is this fork of [PokeDaisy](https://gitlab.com/pokedaisy/pokedaisy)
(upstream, GPL-3.0) that adds **online co-op for ComicartOlie's Pokemon Platinum Multiplayer romhack (v0.4.8)**
and the companion adaptations the hack needs, on top of upstream's dual-screen DS/GBA emulator app.

The branch is upstream's tree with everything here added on top. **Android only, for now** (Android
8.0+, arm64) — upstream's 3DS and Linux ports are not built in this fork. The PM patch itself comes
from Project PM's community: [the PM Discord](https://discord.com/invite/bTZfjHqbVd). Every finding
below was established against live evidence: MainRAM captures exported from PokeDaisy save states,
the clean retail Platinum ROM for ARM9 diffing, and on-device logs.

---

## 1. Netplay (the PMRELAY1 bridge) — working cross-app

Project PM's online play does **not** touch the emulated DS radio. The romhack publishes "mailboxes"
in emulated Main RAM; the bridge copies them to the other players over a TCP relay once per frame.
Wire-compatible with the Windows melonDS-Project-PM / DeSmuME / BizHawk forks.

What was ported from the melonDS-android pm-online fork (`app/src/main/cpp/`):

| File | Origin | Notes |
|---|---|---|
| `nds/pm/pm_bridge.cpp/.h` | the fork's PMBridge, verbatim | pure POSIX sockets; the only NDS API it touches is `NDS::MainRAM`/`MainRAMMask`, which exist verbatim in PokeDaisy's pinned melonDS 1.1 |
| `nds/pm/pm_bridge_jni.cpp` | rewritten | symbols moved to `com.pokedaisy.app.PmOnline` |
| `PmOnline.kt` | adapted | the Kotlin facade: `host/join/stop/getStatus` |
| `PmOnlineService.kt` | adapted | the foreground service (`dataSync`); without it Android freezes the app in the background and the relay link drops, and on reconnect the host hands out a new player role |
| `PmOnlineUi.kt` | rewritten in Compose | the entry pill, host/join/session dialogs, status banner |
| `EmulatorEngine` hooks | new | `PMBridge::Pump(nds)` before every `nds->RunFrame()` (skipped/fast-forwarded frames still pump — the keepalive depends on it); `ResetRomState()` on ROM load; `Stop()+ResetRomState()` on save-state load; `Shutdown()` in `pk_nds_deinit()` |
| `AndroidManifest.xml` | | `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_DATA_SYNC`, the `<service>` entry |

Verified working: Android↔Android and Android↔Windows-PM rooms through the community relay
(193.122.236.144:7833), co-op double battles, the connection surviving pauses. The community relay
can be replaced by a self-hosted one (the settings field is editable).

Package note: this fork builds as `com.pokedaisy.netplay` (applicationId only — the `namespace` stays
`com.pokedaisy.app` so the JNI symbols keep resolving), installing next to the official PokeDaisy.
Release APKs are signed with the maintainer's key; a from-source build signs with the debug key
(put your own `keystore.properties` + `*.keystore` beside the gradle files to keep your own
signature stable across updates).

## 2. PM identity — how the fork recognizes the hack

`companion/data/ProjectPM.kt` + `GameTitles.kt` + the Poller:

- The header is **retail Platinum (USA rev 1) unchanged**: code `CPUE`, revision 1, title
  `POKEMON PL` — the hack is retail edited in place, so the header can't tell it apart.
- **The discriminator: the multiplayer mailboxes' discovery block** in the cart's code at fixed
  offsets — `CAFE1234` (LE) at cart **0x442FDC**, `5678CAFE` at **0x442FE8** (12 bytes apart, with
  pointers between). Retail never matches.
- The mapped build's SHA-1: `dc31b39349b5863af4bc860bffee54f3c5102337` (the V0.4.8 "Revision"
  November 2 fix; the library title reads "Project PM (Platinum co-op)").
- Runtime detection (`Poller.detectDs`) matches the signature through the cart window
  (`pkReadBytes(0x08000000 + off)`) — cheap, 2×4 bytes. A later PM build fails the check and reads
  as plain Platinum (graceful: the save-side reads still work if the save sections haven't moved;
  only the bridge and the label miss).

## 3. The companion's PM memory map (GEN4_PROJECT_PM)

PM is built from the **pokeplatinum decomp** with substantial co-op additions: its ARM9 and
battle/field overlays were re-linked, so retail's fixed addresses moved. All of the following was
mapped from live MainRAM captures (PokeDaisy save states: MainRAM verbatim at file offset 0x34,
byte *i* = address 0x02000000+*i*).

### 3.1 Save data (Kotlin, `Gen4Reader.kt`'s `GEN4_PROJECT_PM`)

| What | Retail | PM |
|---|---|---|
| `sSaveDataPtr` (the global holding the SaveData pointer) | 0x021C0794 | **0x021CE43C** |
| SaveData header size | 5 words (body at +0x14) | **8 words (body at +0x1C)** |
| player entry (`trainerOff`) | body+0x68 | **body+0x60** |
| party (`partyOff`) | body+0x98 | **body+0x90** |
| VarsFlags (`varsFlagsOff`) | body+0xDAC | **body+0xDA4** |
| Pokédex (`pokedexOff`) | body+0x1328 | **body+0x1320** |
| Repel steps (`repelStepsOff`) | body+0x8073 | **body+0x806B** |
| bag (`bagOff`) | body+0x630 | **unchanged** (but the bag *array's* slots sit 8 bytes earlier — §3.3) |
| Location (`locationOff`) | body+0x1280 | **unchanged** |
| party mon size | 0xEC | **unchanged** |

**PM's save sections moved individually** (the save table re-points them) — the config carries each
section's own offset; there is no single body shift. `gen4ConfigFor` and `REPEL_KINDS` route PM to
`GEN4_PROJECT_PM` via `ActiveTables.projectPM`.

### 3.2 Field read and battles (native, `pk_nds_field.cpp`'s `PLATINUM_PM`)

| What | Retail | PM |
|---|---|---|
| `sFieldSystem` (the overworld FieldSystem static) | 0x021C07DC | **0x021CE4A8** |
| `gBattleApplicationTemplate` | 0x020EA358 | **0x020F2884** |
| BattleContext.battleMons | ctx+0x2D40 | **ctx+0x2D80** (the BattleContext grew 0x40 before the mons; inside a mon, retail's offsets hold) |
| `BattleSystem.battleInput` | bs+0x19C | **bs+0x1BC** |
| `BattleInput`'s target cursor | — | a ROW/COL pair in the panel's fixed 3×2 grid (+0x6DC active, +0x6DD row, +0x6DE col), read live; the strip's cards mirror it 1:1 |
| The target panel's layout | — | **positions, not players**: squares [TL = battler 3, TR = battler 1 / BL = battler 0, BR = battler 2] + the CANCEL bar; a square the move can't reach is DIMMED (per-move coarse mode table, ov16 ROM: retail 0x022705B0 = PM 0x02282A90, 12 rows × 4 entries, indexed by the mode byte BattleInput+0x68C) — the app embeds the table (`GEN4_TARGET_MODE_VALIDITY`) |
| The co-op's LOCAL player's battler | — | 0 or 2 by PmOnline's myRole; the roles are handed out by the host and RE-HANDED on a reconnect — `gen4LocalBattler` (Gen4Reader.kt) is fed from PmOnline every sample |
| `gFieldMapTemplate.main` (fieldMapMain) | 0x021D0F69 | **0x021DED6D** (= ov5+0x2AD) |
| `sSoundSystem` / `sSeqPlayer` | 0x021BEB04 / 0x021CAF64 | **currentBgm 0x021CC774, seqPlayers 0x021D8CA4** (every PM SoundSystem field offset = retail's +0x5000) |

**CallSet 11 (`pk_nds_call.cpp`'s `PLATINUM_PM`) is live and PC-anywhere works**: the storage menu
opens from anywhere. The mapped functions (scriptManagerSet 0x020412A4, fieldTaskGetEnv 0x02054EF0,
scriptContextCreateAndStart 0x020414DC, scriptContextJump 0x0204123C, stringTemplateNew 0x0200B7F4,
stringInit 0x02024410, scriptManagerGetMemberPtr 0x02041984, fieldMovesSetUsableMoves 0x02076D4C,
checkFlyLocationUnlocked 0x0203D2E8, partyGetPokemonBySlotIndex 0x020816A0, flyContextNew 0x02076C70,
fieldSystemCreateTask 0x02054D80, journalCreateEventUsedMove 0x0202DD28, journalSaveData 0x0202D680)
were all byte-pattern-verified against PM's re-linked ARM9 (`tools/pm/calls.py`). Every address
carries the Thumb bit (bit 0). The party / FLY / field-move functions changed in the hack and are
unmapped (0); the FLY action bails safely on them.

Hard-won lessons baked into the code:

- The game-config initializers are **position-sensitive** — a missing value shifts every following
  field and hands the jobs another game's call set (this once ran French Platinum addresses inside
  PM's ROM). They are explicit now.
- Every CallFns pointer must carry the Thumb bit; an even address runs the ARM9 in ARM mode
  mid-Thumb (a crash that took a device log to name).
- The battle's LINK bit (battleType 0x4A) discriminates co-op from PvP/offline doubles: co-op pins
  the reader to the local player's role; PvP follows whichever of battlers 0/2 is choosing.

### 3.3 The bag / items

- The save-array's item slots sit **8 bytes earlier than retail** (`bagOff = 0x628`): the array's
  header grew by 8 (a checksum + pad in front of slot 0), so the retail-offset read began 2 slots in.
- The repels are NOT renumbered: green Repel = retail 79 / Super 76 / Max 77.
- The Key Items pocket grew by 2 (Pal Pad 437 and the added 489 "Poke Helper" up front); the config
  reads `pocketSizes = [167, 52, 103, 14, 42, 66, 16, 30]` to cover every zone. Items' own pockets
  still resolve per id from retail's table, including an explicit 489 → KEY.
- The companion's item flows open the game's own bag (a field task replicating the start menu's
  chain, `stub/pk_nds_bag_task.c`), with the fade ABI taken care of: PM's `FieldMap_FadeScreen(u8
  direction)` takes ONLY the direction in r0.

### 3.4 The app-side behaviors this fork changes

- **The DsTransitionHold (upstream's transition skip) is disabled**: every transition plays as the
  game made it. `EmulatorEngine.stepDsHold()` releases the hold immediately; the engage logic stays.
- `applicationId` = `com.pokedaisy.netplay`; everything else is PokeDaisy's.
- The in-app updater is off (`UPDATER_OFF`): it pointed at upstream's releases and "offered" their
  versions over this fork's own. Flip it when this fork ships its own release channel.

## 4. Analysis tooling (`tools/pm/`)

Single-file Java tools (JDK 21 runs them without a build step) and python tools. All of them read
MainRAM dumps (a save state's bytes from offset 0x34, 16 MB) or the ROMs. The python tools take
their paths from the environment: `PM_ROM` (the Project PM ROM), `PM_CLEAN_ROM` (the clean retail
Platinum USA rev 1) and `PM_CAPTURES` (a folder of exported save states).

| Tool | What it does |
|---|---|
| `FindParty.java` | finds the save block / party by decoding party mons with PokeDaisy's own checksum rules |
| `FindFieldSystem.java` / `FindFsAndParty.java` | finds PM's `sFieldSystem` |
| `HarvestNative.java` | walks the captures and harvests the native profile's addresses |
| `FindBattleInput.java` | finds `BattleSystem.battleInput` |
| `MapRom.java` | maps PM's ARM9 functions against clean Platinum by byte-pattern diff |
| `calls.py` (needs `ndsfile.py`) | retail → PM function mapping (byte patterns + BL-caller counts + lead-byte strengths, ARM9 + overlays, LZ77-aware) — wrote the tables in §3.2; reusable for future PM builds |
| `pm-maps.py` | PM's map header table (ROM 0xF2528, 594 entries — retail's 593 + the appended Eterna Forest (N)) |
| `waza.py` | the move-data table and the target bitmask (u16 at entry+6) for the strip's per-card targets |
| `radar-honey-probe.py` | the Poke Radar's derivation and the honey trees' NARC |
| `ff-music-notes.md` | the FF/STEADY music mapping |
| `movetarget-notes.md` | the battle target panel reversed from the ov16 disassembly |
| `ndsfile.py` | the NitroFS + NARC reader — the python tools import it |
| `ScanBag3.java` / `ScanPockets2.java` / `Find218.java` | the bag pockets' decode |
| `DecodeEnc.java` | a first pass at PM's wild-encounter NARC |

**The capture workflow**: save a state in the app; the states live at
`Android/data/com.pokedaisy.netplay/files/states/<romCrc>/ss<N>`; MainRAM = the state's bytes
52..52+16 MiB. A DS state's PKDS header: magic "PKDS", version, the save-file CRC, the save length.

## 5. Open issues / next work

1. **FLY is disabled on PM** — three of its functions changed in the hack
   (`saveDataGetParty`, `fieldMovesFlyTask`, `fieldMovesCheckFly`) and need one live post-FLY
   save-state trace; the FLY action bails safely meanwhile.
2. **The in-app ROM patcher** — large, unstarted: patch a retail Platinum in-app instead of the
   external setup tool.
3. **The dropped-tap root cause** — open, low priority: the game's touch acceptance sometimes
   drops a target tap; the retry (up to 2 re-presses) works around it. The lead: the panel's
   per-player record and choosing bytes that prepare doesn't clear.
4. **Target verdict chips on a game-menu pick** — open, minor: a move picked on the GAME's own
   touch menu never latches (no game-side "chosen move" field found yet); the strip, the pane and
   the D-pad paths all latch.
5. **The bag chapter's leftovers** — trash/give/teach unverified; a bag item flow that continues
   past the bag (a TM teaching) races the field restart; French Platinum and the ports' bags are
   unmapped.
6. **FF ramp residuals** — MUSIC OFF ramps in ~1 s; SPED-UP sounds slowed a few seconds before the
   frame-fit ramps (its SPU work stays by design).
7. **Pacing on dual-mode 120 Hz panels** — shipped in 1.4.1–1.4.4: the frame-skip budget follows
   the pacing, the frame-rate vote is gone (it made a 60/120 dual-mode panel flap), and a screen
   whose swaps come back raggedly (late ticks mixed into the right rate) is detected
   (`VsyncCheck`'s late-tick share check) and paces on the timer instead.
8. **The daily swarm display** — paused: the swarm announcement needs the National Dex to verify
   against. What's known: `encdata_ex` member 1 is a 12-byte header + 528 u16 matrix-cell-style ids
   in runs with a stride of 32, byte-identical between retail and PM; the day formula lives in
   pokeplatinum's swarm code (ARM9). The per-route swarm species in the wild entries (w25,26) are
   already parsed.

## 6. Version history (highlights)

- **0.1–0.5 (2026-11-13/15)** — the netplay bridge, the PM save/field/battle maps, the target-strip
  chapter (the strip owns the target pick end to end: its own cursor, dimming from the game's
  per-move validity table, picks as touches, the grouped brackets), the WILD panel (live tables,
  radar, honey trees), the minimap fixes, PC-anywhere.
- **1.0.x (2026-11-15/16)** — the target-pick chapter closed and device-verified; the crash fixes;
  the online pill's globe; the updater off; PvP doubles get the pad back + move effectiveness
  everywhere.
- **1.1.x (2026-11-16)** — the bag chapter (the game's own bag opens from the companion with the
  preselect right and the fade ABI fixed); the PC / summary / Pokedex go top-alone on a one-screen
  DS layout.
- **1.2.0 (2026-11-17)** — the bag chapter closed (device-confirmed); the composition release
  (1.2.0's working storage-only PC + the DS LAYOUT menu-follow fix).
- **1.3.0 (2026-11-17)** — upstream 1.6.0 merged; every PM change kept (the fork's side wins where
  the battle work collides).
- **1.4.0 (2026-11-17)** — upstream 1.6.1 (the 120 Hz stutter hotfix) merged; the fork's per-frame
  loop edits re-applied onto the new GameRun structure.
- **1.4.1 (2026-11-17)** — DS FRAME SKIP: upstream's skip decided from a fixed budget that misread
  120 Hz screens; the budget now follows the pacing and a setting turns the skip off entirely.
- **1.4.2 (2026-11-18)** — DS FRAME SKIP defaults OFF (every frame drawn).
- **1.4.3 (2026-11-19)** — the 60 Hz `Surface.setFrameRate` vote dropped: on a 60/120 dual-mode
  panel it made the display flap between the modes.
- **1.4.4 (2026-11-20)** — ragged swap timing detected (VsyncCheck's late-tick share check) → the
  timer; the frame multiple comes from the display's own mode; late deltas stop feeding the timing
  averages. Steady 60 fps and clean audio on a panel whose swaps come back unevenly.

## 7. Building

```
git clone <this repo> pokedaisy-pm
cd pokedaisy-pm
git submodule update --init --recursive        # mgba, rcheevos, melonds (pinned + patch), dsperate
cp local.mk.example local.mk                   # not needed for a plain build
# Android SDK 34, NDK 28.2.13676358, CMake 3.22.1, JDK 21; local.properties → sdk.dir
./gradlew assembleRelease                      # signed with keystore.properties's key (see §1)
# the APK: app/build/outputs/apk/release/
```

The toolchain that worked on Windows: Temurin JDK 21 + cmdline-tools' sdkmanager for
`platforms;android-34 build-tools;34.0.0 ndk;28.2.13676358 cmake;3.22.1`, `local.properties`
with forward slashes (`sdk.dir=C:/...`).

Device debugging: USB debugging on, `adb devices`, the app logs under the `pokedaisy` tag.

## 8. License / provenance

- Upstream PokeDaisy: GPL-3.0 — this fork keeps it (LICENSE).
- The netplay bridge is GPL (melonDS / the pm-online fork's terms) — kept in its files' headers.
- Project PM — the "PM" stands for **Platinum Multiplayer** — is ComicartOlie's Platinum fork (the
  patch, the setup tool; its community and releases live on [the PM
  Discord](https://discord.com/invite/bTZfjHqbVd)); the melonDS-Project-PM emulator fork is the
  online-play reference. Neither the PM patch nor any ROM is in this repo; the fork adapts to the
  hack at runtime.
- The clean Platinum ROM is only ever touched locally for diffs (never in the repo, never in a build).
