# Re-enabling PC / FLY / item-use via calls on Project PM 0.4.8

Static re-verification of `pk_nds_call.cpp`'s PLATINUM_PM call set, done entirely from the two ROMs
(`Pokemon - Platinum Version (USA) (Rev 1).nds` clean vs `ProjectPM_0.4.8.nds`), no device needed.
Tool: `tools/pm/calls.py` (byte-pattern diff, ARM9 + overlays, built on `ndsfile.py`).

**Verdict up front:**

- The crash was almost certainly **not** a script-id/bytecode mismatch. `PLATINUM_PM` shipped with
  `scriptContextCreateAndStart = 0`, but `scriptJob` (the PC path) calls it unconditionally — the
  op interpreter (`pk_nds_hook.c`) does `r = ((Fn) kind)(a, b, c, d)`, so a 0 function address is a
  call to address 0 → hard crash the first time a PC job posts. The FLY path has the same hole:
  `saveDataGetParty = 0` and `fieldMovesFlyTask = 0` are used unchecked (only `flyContextNew` is
  guarded), and `fieldSystemCreateTask(fs, f->fieldMovesFlyTask, …)` would create a task whose
  function is 0. FLY_CHECK is the only action that safely bails (`if (!f->fieldMovesCheckFly) return 0;`).
- The script-engine side is **intact**: PM's script-id resolver is constant-identical to retail's,
  script id 2018 still resolves to scr_seq member 211 / local index 18 / text bank 213, and the
  command-id space is unchanged (840 → 863, PM *appended* 23 commands — proven by 1026 scr_seq
  members being byte-identical).
- `fieldMapMain = 0x021DED6D` is **confirmed** by PM's own ov5 Application template
  `{init 0x021DEAE5 = ov5+0x25, main 0x021DED6D = ov5+0x2AD, sub 0x021DEDF9, -1}` (retail's copy is
  `{0x021D0DA5, 0x021D0F69, 0x021D0FB5, -1}`). Its 24-byte code pattern does NOT match PM because
  PM's co-op insert changed the prologue — the template, not the bytes, is the proof.
- Safe to flip back: **PC and FLY_CHECK**, with `scriptContextCreateAndStart` filled in and FLY
  left guarded. The FLY *action* still needs 3 functions mapped (live-tracing work, see below).

---

## 1. Retail → PM function table (all 17 CallFns + the hook point)

`PATTERN` = the longest leading run of retail bytes that appears in PM at the mapped address
(match length out of a 96-byte window). `CALLERS` = BL-callers in the ARM9 (retail → PM); every
mapping's caller count tracks retail, which is the second confirmation.

| function | retail | PM | pattern | callers | note |
|---|---|---|---|---|---|
| scriptManagerSet | 0x0203E881 | **0x020412A4** | 36/96 | 4 → 5 | unique 24-byte match; matches shipped |
| fieldTaskGetEnv | 0x02050A65 | **0x02054EF0** | 52/96 | 184 → 185 | unique 24-byte |
| scriptContextCreateAndStart | 0x0203EAB9 | **0x020414DC** | 10/96 | 4 → 4 | **NEW** — see §2; shipped as 0 |
| scriptContextJump | 0x0203E819 | **0x0204123C** | 96/96 | 6 → 6 | unique 24-byte |
| stringTemplateNew | 0x0200B369 | **0x0200B7F4** | 14/96 | 6 → 6 | unique 12-byte |
| stringInit | 0x02023791 | **0x02024410** | 12/96 | 92 → 95 | unique 12-byte |
| scriptManagerGetMemberPtr | 0x0203EF61 | **0x02041984** | 96/96 | 5 → 5 | unique 24-byte |
| fieldMovesSetUsableMoves | 0x02070729 | **0x02076D4C** | 24/96 | 1 → 1 | unique 24-byte |
| fieldMovesCheckFly | 0x02070951 | **0 (unmapped)** | — | 0 → 0 | 5 candidates at 20/48 bytes, evenly spaced (0x0207704C/118/1C0/308/3B0), no callers — static, likely inlined/duplicated in PM; leave 0 |
| checkFlyLocationUnlocked | 0x0203A921 | **0x0203D2E8** | 14/96 | 1 → 1 | unique 12-byte; matches shipped |
| saveDataGetParty | 0x0207A269 | **0 (unmapped)** | — | — | best window match only 8/48 bytes at 0x0208180C (anchor-shifted) — code changed; needs live trace |
| partyGetPokemonBySlotIndex | 0x0207A0FD | **0x020816A0** | 8/96 | 163 → 168 | unique 8-byte pattern (weak bytes, but the caller count seals it) |
| flyContextNew | 0x0207064D | **0x02076C70** | 10/96 | 1 → 1 | unique 10-byte |
| fieldMovesFlyTask | 0x02070681 | **0 (unmapped)** | — | — | no match at all down to 8 bytes; code changed; needs live trace |
| fieldSystemCreateTask | 0x02050905 | **0x02054D80** | 12/96 | 28 → 37 | unique 12-byte |
| journalCreateEventUsedMove | 0x0202BE01 | **0x0202DD28** | 60/96 | 5 → 5 | unique 24-byte |
| journalSaveData | 0x0202B759 | **0x0202D680** | 64/96 | 21 → 21 | unique 24-byte |
| fieldMapMain (ov5) | 0x021D0F69 | **0x021DED6D** | — | — | proven by the ov5 template triple (§verdict), not by bytes |

So: every address the shipped PLATINUM_PM table had is confirmed, and one missing function
(`scriptContextCreateAndStart`) is now mapped. The doc's "one 12-byte match may be a false
positive" worry is addressed by the caller-count column — none of the 12-byte matches has a
caller count that contradicts retail.

## 2. How `scriptContextCreateAndStart = 0x020414DC` was found (byte pattern alone fails)

Its first 10 bytes match somewhere unrelated (0x020409DC, a false positive), so it was found
structurally:

1. PM's script-id resolver (retail 0x0203EB20) matches retail's first 24 bytes **uniquely** at
   **0x02041544** — the resolver's body/constants are unchanged (see §3).
2. Its BL caller (retail 0x203EAF4, the static helper `bl 0x203eb20`) is **0x02041518**
   (push/`adds r4,r1`/`adds r3,r4`/`str r5,[r3]` identical to retail's).
3. 0x02041518's BL caller is **0x020414DC** — which is byte-for-byte retail's
   `scriptContextCreateAndStart` shape: `alloc(0xb, 0x84)` (`bl 0x2018804`, PM's alloc), assert
   (`bl 0x20234F4`), `InitScriptContext` (`bl 0x02041148` = retail 0x203E724) with the same
   static pools (`0x020F30D8` → deref = **0x35F** = PM's command count, `0x020F31D8` = PM's
   handler table), then the helper, then returns the context. Thumb entry = **0x020414DD**.

For the record, the cluster (retail → PM): resolver 0x203EB20 → 0x02041544; static-context helper
0x203EAF4 → 0x02041518; file+bank setup 0x203EF14 → 0x02041938; fs-path file getter 0x203F0FC →
0x02041B20; map-header table 0x020E601C/0x020E6020 → 0x020EE530/0x020EE534 (same 24-byte entries,
map 0 → file 401 in both); narc loader 0x2006AC0 → 0x2006CBC; msg-bank loader 0x200B144 → 0x200B5D0.

## 3. The script side (the "script id 2018" question)

**How a script id resolves** (retail; PM identical): `scriptContextCreateAndStart(fs, scriptID)`
→ the resolver cascade (0x203EB20 / PM 0x02041544) maps the global id → (scr_seq *member*,
text-bank id, *local index*), by descending range checks against hard-coded cumulative bases:

- id ≥ 2000 (the cascade's last numeric branch, `[2000, 2500)`): **scr_seq member 211, bank 213,
  local = id − 2000** — the std/common scripts. **Id 2018 → member 211, local 18.** This is
  CommonScript_PC's file and text bank, exactly what `pk_nds_call`'s `commonScriptBase` needs.
- id 0: member 402, bank 355. id `[1, 2000)`: the *current map's* own script file (via
  `FieldSystem+0x1C → Location.mapHeaderID` → the static map-header table → +4 file / +8 bank),
  local = id − 1 — the map scripts.
- The handler side: `ctx+0x5C` = the script-command count (**retail 0x348 = 840, PM 0x35F = 863**),
  `ctx+0x60` = the command-handler table indexed by command id. PM's 23 new commands are
  **appended** (ids 840–862): the 1026 scr_seq members that are byte-identical between the ROMs
  could not survive a mid-table insertion. So every command id a retail-compiled script uses —
  including `PK_NDS_PLATINUM_PC`'s (`LockAll`, `PlaySE`, `Message`, `InitGlobalTextListMenu`,
  `AddListMenuEntry`, `ShowListMenu`, `OpenPokemonStorage`, …) — is still valid in PM.
- The script-file format (verified from 0x203F0E4 + 0x203E850): at `member + localId*4` sits a
  u32; the bytecode starts at `that u32's own address + 4 + value`.

**What changed in PM's script data (scr_seq.narc: clean file id 337 → PM 344):**

- 98 of 1124 members changed; 1026 byte-identical.
- **Member 211 (the std scripts) grew 5912 → 7616 bytes.** The std *indices* did not move:
  comparing locals 0–30 and 40, PM's entry targets are retail's shifted by the table/block growth
  (+35…+40 before local 19, +1328 after) and the **bytecode content at each local is identical**
  (64/64 lead matches), with one exception: **local 18 — the PC script — itself grew ~+1293 bytes**
  (its first 64 bytes are identical; diffs start at byte 67; PM filled it with co-op logic, e.g.
  byte 67: 0x46 → 0x51).
- Consequence for the PC job: none. `scriptJob` opens 2018 only for its file + text bank and
  immediately `scriptContextJump`s to our own bytes (`PK_NDS_PLATINUM_PC`); PM's modified PC
  script never executes. The one byte PM's context-creation reads from the member (the entry-18
  u32) is in place in both ROMs.
- Cross-check that the local-18 head is really the PC script: `PK_NDS_PLATINUM_PC` starts
  `60 00 49 00 0D 06 …` — retail's member-211/local-18 script starts `60 00 49 00 0C 06 …`
  (same `LockAll` + `PlaySE(PC-login SE)` opening, ours swaps the SE id).

**What changed in the text bank (pl_msg.narc: clean 404 → PM 411):**

- The text bank (arg `213` in the resolver branch) is a *global message-id space over pl_msg.narc*
  (the bank loader opens the whole narc; `msgdata/msg.narc` is byte-identical in PM, pl_msg is not).
- PM's pl_msg: **+3 members appended at the end (724 → 727), +1108 strings total (46053 → 47161)**,
  72 members changed. The drift at the CommonStrings region (member 213: 132 → 156 strings, global
  start clean 5760 → PM 5882) is **+122 message ids**, growing further in later members.
- So PM's own scripts are internally consistent (they were rebuilt with the new ids), but
  `PK_NDS_PLATINUM_PC`'s hard-coded retail message ids (`CommonStrings_Text_AccessedPokemonStorage`,
  the `MenuEntries_Text_PC_*` entries) may render **shifted text** in PM. All ids stay in range
  (46053 < 47161), so this is wrong-text-at-worst, not a crash. Pinning the exact operands needs
  the scrcmd arg layout (the decomp's `scrcmd.inc`) — or just eyeball it on device/emulator.

## 4. What to change in `pk_nds_call.cpp` (the owning session's call)

- `PLATINUM_PM.scriptContextCreateAndStart`: 0 → **0x020414DC** (Thumb entry 0x020414DD).
- `fieldMapMain`: 0 → **0x021DED6D** (keep; now template-verified).
- Everything else stays as shipped.
- Optionally (defense in depth): make `scriptJob` skip (or the ops interpreter reject) ops whose
  function address is 0 — the PC/FLY crash class disappears permanently. Not required for this
  flip since all PC-path functions are now nonzero.
- Expected result on device: **PC works** (file/bank intact, command ids intact, our script never
  reads PM's PC-script bytes). **FLY_CHECK works** (it bails cleanly today; with
  `fieldMovesCheckFly` unmapped it returns "no result" — same as retail-disabled). **FLY stays
  dead** until the three missing functions exist — flipping them on as 0 will crash again.

## 5. What still needs a live capture (and exactly what to save)

Static analysis is done; the rest is confirmation, not discovery:

1. **The five short-pattern mappings** (`stringTemplateNew`, `stringInit`,
   `partyGetPokemonBySlotIndex`, `flyContextNew`, `fieldSystemCreateTask`,
   `checkFlyLocationUnlocked`) — unique patterns + matching caller counts, but 8–14 byte leads.
   Suggested live check before device: run the PC action on the desktop/headless emulator build
   (melonDS / linux/dsperate) once; a wrong address in the PC path would fault immediately, so one
   clean PC session on PM confirms the whole PC chain including these.
2. **FLY's three missing functions** (`saveDataGetParty`, `fieldMovesFlyTask`,
   `fieldMovesCheckFly`) — code changed in PM, patterns dead. They need the established capture
   workflow (MainRAM dumps at offset 0x34 from save states): a state **in the overworld right
   after using FLY from the party menu** (or mid the FLY confirmation), so the running FLY task's
   frames sit in RAM; then trace which PM addresses the field task runs. Until then keep the FLY
   action returning 0.
3. **Text-bank drift, if you care about exact text**: a state with the PC-anywhere script having
   just run (the "Accessed the Pokémon Storage" list menu on screen) shows whether our retail ids
   land on the right strings in PM; if not, re-map the few msg ids our script uses (they're at
   clean global ids + the §3 drift).
4. **Optional belt-and-braces on the script id**: a state with the PC's storage script actually
   running and the ScriptManager's running script id readable (fs+0x10 task → env →
   ScriptManager) would confirm id 2018 live; statically it is already pinned (the resolver's
   2000-base branch is byte-identical between the ROMs), so this is optional.

## 6. Reproducing

```
python tools/pm/calls.py "Pokemon - Platinum Version (USA) (Rev 1).nds" ProjectPM_0.4.8.nds
```
Prints the whole table above (24-byte patterns; the 12/10/8-byte confirmations need the shorter
loop in the notes' source or a `--length` tweak). `Rom.read/find/region_of` are reusable for
future PM builds; the structural BL-caller walk lives in this session's scratch, worth folding
into calls.py when a function's pattern goes dead again.

---

## 7. RESOLUTION (2026-11-14 late): the PC crash was never the script — it was a shifted initializer

The device crashes (three masks: the address-0 call, the ITCM sled, the ARM-mode fault at
0x0201CCA2) all came from **one line**: `PLATINUM_PM`'s initializer in `pk_nds_field.cpp` was
missing two values after `fieldMapMain` (`currentBgm` and `seqPlayers` — lost when the FF/STEADY
music fields were reverted), so everything after `fieldMapMain` shifted two slots:
`callSet` received **0x08 = PLATINUM_FR's callSet**, `rateBytes` got 0x30, `offBattleContext` 0x08.
Masked while `fieldMapMain` was 0 (`fnsFor` returns null before consulting `callSet`); **the
re-enable unmasked it** — every PC/item-use job ran the *French Platinum* addresses inside PM's
re-linked ROM: op[0] = `CALL 0x0203E925(fs, 2018, 0)` (FR's `scriptManagerSet` — mid-function
garbage in PM), which ran junk Thumb → the set-flag helper at 0x0201CC38 with `r0 = NULL`
(data abort) → the ABT path wandered into ARM mode → the undefined instruction at 0x0201CCA2.
Every oddity fits: `r7 = 0x0203E925` (the op's kind, never in any ROM/RAM — it *is* the kind),
`r6 = 0x01FFC410` (the ops loop's result cursor), `done = 0` (the hook died mid-loop),
deterministic (FR's addresses are deterministic garbage in PM), and the item-use round
crashing identically (`pk_nds_call_ops` → the same `fnsFor`).

**Fix:** re-add the two values (or use designated initializers). **PC-anywhere is WORKING on
device** (user-confirmed 2026-11-14: the storage menu opens from a route, correct entries and
text — the text-bank drift concern (§3) did not bite our ids).

The live-capture questions in §5 are answered operationally: the results chain in a saved
hang-free state reads `res = {task, task, sm, ctx, ctx, tmpl, msg, tmp}` — all sane — and the
ScriptManager goes idle-clean (`state=1, numActiveContexts=0`) with the menu living as the game's
own list-menu child process, exactly like the real PC.

**Instrumentation added (kept):** `third_party/melonds` (untracked submodule edits — commit
inside the submodule): `A_UNK`/`T_UNK` print the full register file + SP words + CPSR mode/T bit;
`PrefetchAbort`/`DataAbort` print the same via `ARM_FaultDump`; a 16-entry PC/mode ring
(`ARM_PcTrace`, globals so the JIT's pinned `ARM` offsets stay untouched) fed from the ARMv5
interpreter loop and the JIT block dispatch. `sp` words are only read when SP points into MainRAM.

FLY remains as §5 says (three functions unmapped, FLY_CHECK bails safely) — one post-FLY save
state + this fault instrumentation is the cheap path to mapping them.
