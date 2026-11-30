# Project PM 0.4.8 — the STEADY fast-forward music's addresses (sSoundSystem / sSeqPlayer)

Static re-mapping of the FF/STEADY music fields against Project PM 0.4.8's re-linked ARM9, done
the same way as `tools/pm/call-notes.md` (the two ROMs: `ProjectPM_0.4.8.nds` vs clean
`Pokemon - Platinum Version (USA) (Rev 1).nds`), then verified against 11 live MainRAM captures
pulled from the device. **No code was changed** — this file is the input for the session that
re-applies the config.

**Verdict up front:**

| field | retail | PM | delta |
|---|---|---|---|
| `sSoundSystem` (struct base, the getter's literal) | 0x02101DF8 | **0x0210AA68** | +0x8C70 |
| `currentBGM` (the u16 song id, struct +offset) | +0xBCD0C → 0x021BEB04 | **+0xC1D0C → 0x021CC774** | +0x5000 (offset) / +0xDC70 (absolute) |
| `sSeqPlayer[16]` (NitroSystem libnnssnd, 0x44 each) | 0x021CAF64 | **0x021D8CA4** | +0xD40 |

The config lines to set (pk_nds_field.cpp's `PLATINUM_PM`) and the failure analysis are in §4–§5.
**No app-side (Kotlin/C++) change is needed** — with these two addresses the retail STEADY
logic works on PM as it stands.

---

## 1. What the app needs from these fields (the STEADY logic, traced)

`EmulatorEngine.kt` (the `dsBgm`/`dsMusic*` block, ~line 1459) runs, per game frame while FF is
on and the mode is `FfMusicMode.STEADY`:

1. `dsBgm = MgbaCore.pkNdsBgm()` — **the song the DS is playing right now**. The copy re-keys on
   it: `dsBgm != dsMusicBgm` → a copy becomes due (`dsMusicWait = 0`).
2. `bgmState = MgbaCore.pkNdsBgmState()` — "can we copy now": `pk_nds_bgm_settle`
   (pk_nds_field.cpp) walks the 16 seq players (`seqPlayers + i*0x44`); if any *playing* player
   has its fader still running (`counter < frame` at +0x24 / +0x28, status byte 0 at +0x2C) it
   returns −1 (not settled) — a copy taken mid-volume-fade would freeze at that volume. Constants:
   `DS_MUSIC_SETTLE_FRAMES = 4`, `DS_MUSIC_MAX_WAIT_FRAMES = 300`, `DS_MUSIC_FADE_FRAMES = 30`
   (EmulatorEngine.kt ~2171). The `dsBgm == 0` / `bgmState low16 == 0` paths fade the copy out
   instead of re-keying (the game is fading its own song — §5.2's post-battle silence).
3. When the copy is due and settled: `pkNdsMusicStart()` snapshots the live NDS into a private
   instance (pk_nds_music.cpp), halts its ARM9 and lets only the ARM7 keep playing — the copy
   renders the song at 1× while the game runs at any speed; `dsMusicOn` mutes the sped-up mix.

Native side (`pk_nds.cpp` / `pk_nds_field.cpp`):

```c
int pk_nds_bgm(void) {
    if (!ds || !ds->field || !ds->field->currentBgm) return -1;     // currentBgm == 0 -> -1
    u32 depth = ds->field->bgmDepth ? mainRead32(ds->field->bgmDepth) : 0;   // Gen 4: 0
    return (int) (mainRead32(ds->field->currentBgm + 0x1C * depth) & 0xFFFF);
}
int pk_nds_bgm_settle(const PkNdsFieldGame* g, ...) {
    if (!g || !g->seqPlayers) return 0x7F00;                        // seqPlayers == 0 -> "settled" at once
    for (i in 16) { p = g->seqPlayers + i * 0x44;
        if ((read32(p + 0x2C) & 0xFF) && (int32) read32(p + 0x24) < (int32) read32(p + 0x28)) return -1; }
    if (!g->bgmDepth) return 0x7F00;   // Gen 4: no song's player read, so always full volume
    ...
}
```

## 2. Why it fails on PM with the fields reverted to 0 (and why it failed with the old values)

**Current state (commit 82c910c1 / c08b5951: `currentBgm = 0`, `seqPlayers = 0`):**

- `pkNdsBgm()` hits `!ds->field->currentBgm` → **−1 every frame**. EmulatorEngine's `dsBgm >= 0`
  gate fails → the else branch runs (`pkNdsMusicStop()`, `dsMusicOn = false`) — **the copy never
  engages**. Then `spedUp = speed > 1f && clip == null && mode != OFF && !awaitingClip &&
  !dsMusicOn` is true → the DS's own audio is heard **sped up** through FF. That is exactly the
  reported symptom ("FF-Steady sounds sped up, the copy never engages"). The song-change /
  re-key logic (§1.1–1.2) is never reached at all.
- `pkNdsBgmState()` returns `0x7F00` immediately (`!g->seqPlayers`) — harmless while `dsBgm`
  is −1 (never consulted), but it also means STEADY can't wait out a volume fade once `currentBgm`
  is mapped: copies taken during a fade-in would come out silent. **Both fields are required.**

**The pre-revert values (0x021D9088 / retail's 0x021CAF64) were wrong, in two different ways:**

- **0x021D9088 is not the current BGM.** In all 11 live captures (correct MainRAM extraction,
  offset 52) the u16 there reads **0x0100** in the nine outdoor/menu states and **0x0000** in the
  two Pokémon-Center states — it never tracks the song. (The old session's "forest 0x100 /
  route 0x101" evidence was almost certainly a read-offset artifact — see §6's +52 note.) With it
  mapped, the copy keyed on a constant id: it engaged once with a bogus song and **never re-keyed**
  — the §5.2 "songs lagged or missed in FF" symptom.
- **Retail's 0x021CAF64 in PM's RAM is garbage** for the seq-player array: `pk_nds_bgm_settle`'s
  fade loop read a fake volume fade every frame → `bgmState` = −1 forever → every copy waited out
  `DS_MUSIC_MAX_WAIT_FRAMES` (300 frames) — the un-throttling note in PROJECT_PM §3.2.

**Minimal data the STEADY path needs:** exactly two addresses — the u16 `currentBGM` (song now
playing, for the re-key) and `sSeqPlayer[16]` (for the fade/settle wait). Nothing else.

## 3. The mapping (evidence, retail → PM style)

### 3.1 `sSoundSystem` / `currentBGM` — through PM's own Sound_Impl code

Retail's sound.c keeps the SoundSystem as a static struct and exposes every field through one
55-case accessor: `Sound_Impl_GetCurrentBGM`-family. In retail's ARM9:

- A 6-byte getter at **0x02003D54** (`ldr r0,[pc,#0]; bx lr`) returns the literal **0x02101DF8**
  — the struct base (pk_nds_field.cpp's comment calls it sSoundSystem).
- The accessor at **0x02003D5C**: `push {r4,lr}; r4 = id; bl getter; if (id > 0x36) assert;
  add r1,pc; ldrh r1,[r1,#6]; add pc,r1` — a jump table of 55 halfword offsets at **0x2003D76**
  (110 bytes), each case `ldr r1,[pc,#imm]; add r0,r0,r1; pop {r4,pc}` loading a literal field
  **offset into the struct** from its pool (0x2003F38 + 4k). Case 10's literal is **0xBCD0C** →
  `base + 0xBCD0C = 0x021BEB04` — the address the retail mapping live-verified
  (Twinleaf 0x409 / Route 201 0x41A; pk_nds_field.cpp's comment).
- The **setter/getter pair for case 10** (the game's own currentBGM users): retail
  `movs r0,#0xa; bl accessor; strh r4,[r0]` at **0x020041EE**, and
  `movs r0,#0xa; bl accessor; ldrh r0,[r0]` at **0x02004200**.

In PM's re-linked ARM9 the same code exists verbatim:

- The 110-byte jump table matches **uniquely** at 0x2003E8A → the accessor is at **0x02003E70**
  (retail +0x114), its getter at **0x02003E68** returning the literal **0x0210AA68** — PM's
  SoundSystem base.
- All 55 case literals decoded side by side: **every PM offset = retail's + 0x5000** — PM grew
  the SoundSystem struct by 0x5000 bytes somewhere before these fields (co-op sound data; the
  switch itself, its jump table and its case code are byte-identical, so the field order and
  semantics are unchanged). Case 10: retail +0xBCD0C → PM **+0xC1D0C** → **0x021CC774**.
- The case-10 setter/getter pair is byte-identical in PM: set **0x02004302** (`strh` at
  0x02004306), get **0x02004314** (`ldrh` at 0x02004318). The game writes/reads PM's
  currentBGM exactly where retail's does.

PM's SoundSystem field table, case k → offset (the ones the captures exercised):

| case | retail off | PM off | field (from live values) |
|---|---|---|---|
| 10 | 0xBCD0C | **0xC1D0C** | **currentBGM — the song playing now** |
| 12 | 0xBCD10 | 0xC1D10 | a state flag (1 during a battle capture, 0 outside) |
| 32 | 0xBCD3A | 0xC1D3A | **the field's song** (retained during battles: 0x03FF in the Route-205 wild-battle capture while case 10 held the battle theme) |

### 3.2 Live verification (11 device states, `states/59ac4412/`)

MainRAM extracted at state offset 52 (§6). The u16 at **0x021CC774** in each state vs. what the
state's screenshot/companion shows:

| state | where | u16 at 0x021CC774 |
|---|---|---|
| ss0, undo_load | Pokémon Center interior ("Eterna City") | **0x043D** (a Pokémon-Center theme) |
| ss1 | Route 205, night, PC storage menu open | **0x041C** (Route 205's night track) |
| ss2 / ss3 | Eterna Forest North / South, overworld | **0x0427** |
| ss4 | Eterna Forest | **0x0427** |
| ss5 / ss9 | Route 205, overworld, walking (day) | **0x03FF** |
| ss6 / ss7 / ss8 | wild Bidoof battle on Route 205 | **0x045C** (a battle theme) |

That is the same class of evidence the retail mapping was built on (Twinleaf 0x409 /
Route 201 0x41A): the u16 changes with the music, map by map, and **follows the song into
battles** — which is what the copy's re-key needs (STEADY restarts on the battle theme, not on
the map theme staying constant).

Best-effort song-id names from the SDAT's SYMB seq table (both ROMs' `sound_data.sdat` are
**byte-identical**, and PM's `pl_sound_data.sdat` only **appends** seqs at the end (count
2133 → 2135), so PM did not renumber the original songs): 0x03FF ≈ `SEQ_ROAD_D_D` (Route 205
day), 0x041C ≈ `SEQ_ROAD_D_N` (Route 205 night), 0x0427 ≈ `SEQ_D_03` (Eterna Forest),
0x043D ≈ `SEQ_PC_02` (Pokémon Center), 0x045C ≈ `SEQ_BA_GYM` / one off `SEQ_BA_POKE` (battle
theme). The SYMB name indexing is ambiguous by exactly one entry against the game's ids (the
mapper's ground truths — Twinleaf 0x409, Route 201 0x41A, and the wild battle — read one name
lower when the seq blob's first entry is treated as a header word instead of an entry), so treat
the names as approximate; **the mapping rests on the live values, not the names**.

### 3.3 `sSeqPlayer` — through PM's own libnnssnd code

Retail's ARM9 has the NitroSystem seq-player array (`sSeqPlayer[16]`, NNSSndSeqPlayer, 0x44
bytes each) as ARM-mode lib code at 0x020B7xxx–0x020B8xxx. Three of the four functions that load
its literal match **uniquely** in PM (ARM prologue + first instructions, e.g.
`E92D40F8 E59F5048 E1A07000 E1A06001 E3A04000…`), and **all three agree**:

| retail fn | loads literal | PM fn | PM literal |
|---|---|---|---|
| 0x020B7FD8 | 0x021CAF64 (+0x58) | 0x020C03A0 | **0x021D8CA4** |
| 0x020B8034 | 0x021CAF64 (+0x54) | 0x020C03FC | **0x021D8CA4** |
| 0x020B808C | 0x021CAF64 (+0x3C) | 0x020C0454 | **0x021D8CA4** |

(The fourth retail function, 0x020B82A0, has no clean 24-byte match — its neighbors changed; the
three agreements above settle it.)

Live verification at 0x021D8CA4: a sane 16×0x44 array in every capture — entries' handles point
into 0x021CB7xx, the playing players (`status & 0xFF`) show status `0x0101`, volume target
0x7F00 (full — matches settle's 0x7F00 "settled" value), fader counter == frame in these
captures (no fade running), and **the playing player's index moves with the music** (p1, p7,
p12, p13, p15 across the states). Retail's address reads none of that in PM's RAM.

## 4. The exact config lines to set

**`app/src/main/cpp/nds/pk_nds_field.cpp`, `PLATINUM_PM`** — replace the three bare zeros after
`fieldMapMain` (values are position-sensitive — the call-notes §7 lesson; **note the two
comments on the current zeros sit one slot late**: the first uncommented `0,` is `currentBgm`,
the `// currentBgm` one is `seqPlayers`, the `// seqPlayers` one is `rateBytes`):

```c
    0x021DED6D,   // fieldMapMain: RE-ENABLED. … (keep the existing comment)
    0x021CC774,   // currentBgm: PM's sSoundSystem.currentBGM — the 55-case Sound field accessor's
                  // case 10 (the switch function is byte-identical to retail's 0x02003D5C, found
                  // by its 110-byte jump table at PM 0x2003E8A; PM's getter 0x02003E68 returns the
                  // PM base 0x0210AA68; every PM field offset is retail's +0x5000, so case 10 is
                  // +0xC1D0C). Live-verified: 0x043D PC, 0x041C/0x03FF Route 205, 0x0427 Eterna
                  // Forest, 0x045C battle (tools/pm/ff-music-notes.md §3). The retail address
                  // 0x021BEB04 reads PM garbage, and the old 0x021D9088 reads a constant 0x0100
    0x021D8CA4,   // seqPlayers: PM's sSeqPlayer[16] — mapped through three libnnssnd functions
                  // that match uniquely in PM (0x020C03A0 / 0x020C03FC / 0x020C0454), all loading
                  // this literal. Retail's 0x021CAF64 reads garbage (the fake-fade throttle)
    0,            // rateBytes: Platinum's u32 rates (unchanged)
    11,           // callSet 11 …
```

i.e. `currentBgm = 0x021CC774`, `seqPlayers = 0x021D8CA4`, `rateBytes = 0` — one of the three
zeros becomes `rateBytes`, don't add a fourth slot.

**`app/src/main/kotlin/com/pokedaisy/app/companion/data/Gen4Reader.kt` — nothing to change.**
`GEN4_PROJECT_PM` has no music fields (checked: no song/bgm/sound keys in the config, and
`FfMusicKey` is GBA-only); the whole DS music mapping lives in pk_nds_field.cpp.

## 5. App-side recommendation

**None required.** With the two addresses set, retail's STEADY path (`pkNdsBgm` → re-key on
song change; `pkNdsBgmState` → wait out volume fades; the `dsBgm == 0` fade path; the
`DS_MUSIC_SETTLE_FRAMES`/`MAX_WAIT` machine) works on PM unmodified — every structure it reads
(PM's SoundSystem layout, the 16×0x44 seq players, the fader offsets +0x24/+0x28 and status
+0x2C) is byte-for-byte retail's semantics, just at PM's addresses.

Things to re-test once it's applied (the §5.2 items stand independently of this mapping):
- the battle-intro stale-id window (the game's driver sets the battle song late) — `dsMusicWait`
  / `DS_MUSIC_MAX_WAIT_FRAMES` should absorb it now that the id actually changes;
- the post-battle fade path (`bgmState low16 == 0`) — the seq-player array is real now, so the
  settle reads actual fades instead of garbage.

Optional hardening (not needed for this flip): `pk_nds_bgm_settle` already returns 0x7F00 when
`seqPlayers == 0`; the same guard could cover `currentBgm == 0` inside `pk_nds_bgm` — it does
(`return -1`), so nothing to add.

## 6. Reproducing

The one device-state subtlety that cost this session an afternoon: **MainRAM is the state's
bytes 52..52+16 MiB** — reads against the raw state file must add the 52-byte header offset
(`addr − 0x02000000 + 52`), or everything lands 0x34 early and reads plausible-looking garbage.
Extract first, then read the dump:

```
adb pull //sdcard/Android/data/com.pokedaisy.netplay/files/states/59ac4412 .
dd if=59ac4412/ss2 of=ram.bin bs=1 skip=52 count=16777216
python - <<'EOF'
import struct
d = open("ram.bin","rb").read()
u16 = lambda a: struct.unpack_from("<H", d, a - 0x02000000)[0]
print(hex(u16(0x021CC774)))          # the current song (0x0427 forest, 0x03FF Route 205, ...)
print(hex(struct.unpack_from("<I", d, 0x021D8CA4 - 0x02000000)[0]))  # seq player 0's handle
EOF
```

Static re-derivation for a future PM build (addresses may shift again):

```python
# tools/pm/calls.py's Rom class over both ROMs; find PM's accessor by its 110-byte jump table:
clean = Rom(CLEAN); pm = Rom(PM)
tbl = clean.read(0x02003D76, 110)              # retail's jump table (position-independent)
hits = pm.find(tbl)                            # expect exactly one -> PM accessor = hit - 0x1A
                                               # (retail: table 0x2003D76, accessor 0x2003D5C)
# PM's getter = accessor's first BL target; its literal (accessor-8+4) = the PM struct base.
# Decode the 55 case literals (ldr r1,[pc,#imm]; adds r0,r0,r1; pop {r4,pc} x55 after the jump
# table) and take case 10's literal = the currentBGM offset; add the base.
# For sSeqPlayer: pattern-match retail 0x020B7FD8's first 24 bytes in PM and read the word at
# fn+0x58 (same for 0x020B8034 +0x54, 0x020B808C +0x3C); all three must agree.
```

Captures used: `states/59ac4412/` ss0–ss9 + undo_load + resume.replaced (all pulled 2026-11-14;
locations/screenshots in the `.companion`/`.png` files). **If the §5.2 copy-timing work needs one
more capture: a state saved right at a song change (walk out of a map into the next, or enter a
battle) and one mid volume-fade** — that would let the settle path be checked against a real
fade rather than the settle-at-rest snapshots in §3.2/3.3.
