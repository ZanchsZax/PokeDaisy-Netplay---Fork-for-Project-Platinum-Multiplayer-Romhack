# The companion bag on the DS games (Project PM) — use / give / trash / TM teach via the game's own screens

> **Read §10 first for the black-after-close bug**: the fade wrapper takes ONLY the direction
> in r0, not `(fs, direction)`. The stuck captures have master brightness **0x8010 on both
> screens**, not clean brightness registers. Source/blob corrected; device verification pending.
>
> **Read §9 for the opener**: the shipped 1.0.6–1.0.9 recipes are dead. §7/§8's chain story contains
> misidentifications that §9 corrects (the "field menu context" at `[fs+0x80]` is decomp's
> `unk_80` and is always 0; the bag IS an ApplicationManager child, not a "field task";
> 0x203F758 is FieldSystem_StartChildProcess, not a task starter). The working recipe is
> ItemUseContext_Init + FieldSystem_OpenBag, with a second job to restart the field map.

The owner's ask (2026-11-16): USE / GIVE (and TRASH, "just a menu option") on every item from
both companion bag UIs, and TM/HMs showing the MOVE's name + being usable — **all of them kick
off the game's own screens** (the game does the Pokémon-touching work itself; only the Repel
stays automatic — it touches no Pokémon). "Kinda similar to opening the PC triggers the in-game
menu itself. The more functional the better, it don't need to be fancy and risk crashing the
game."

## §1 — What already exists

- **Gen 3** (FieldItems.kt + TmTeach.kt): the full machinery — the repels, medicine on a picked
  mon, GIVE/TAKE, and TMs via the game's own party screen (the companion starts it, the game
  runs it). Not applicable to the DS games (it calls GBA code).
- **Gen 4 / PM**: ONLY the Repel (`useGen4Repel`, Gen4Reader.kt:1176) — plain RAM writes to the
  save's bag slot + the steps byte. Everything else was missing.
- The owner already uses the Repel from both UIs; the item-use plumbing (ItemUseOutcome, the
  dsAction job mechanism) is wired end to end on DS.

## §2 — The item-use captures (owner's ss4–ss9, 2026-11-16)

The owner walked the game's own bag: ss4–ss7 the TM teach (TM 413 → "Teach GRASS KNOT to a
POKéMON?" → the USE/GIVE/CANCEL dialog → "Teach which Pokémon?"), ss8–ss9 a medicine pick
("Use on which Pokémon?"). Diffed against the save structures (bagdiff.py in the temp dir):
**all six states are byte-identical in party and bag** — every capture sits mid-flow, before
the effect lands; the flows themselves are the game's standard ones. Ground truths taken:
- The owner's TMs sit at **99× each** in the TMs/HMs pocket (PM's counts), the taught TM =
  **item 413** (the owner's bag labels it TM 89; the pocket reads retail numbering — the ids
  aren't renumbered, the display may be PM's own).
- The party/bag structs are exactly what the reader already parses (partyOff 0x90 / bagOff
  0x628, GEN4_MON_SIZE 0xEC, block B = the moves).

## §3 — The bag app, mapped (ss4 = the bag open on the TMs pocket)

- FieldSystem = u32(0x021CE4A8); its +0 = the FieldProcessManager {parent, child, pause, kill}.
  With a child app up (the bag): **parent = 0, child = the child application**; field free:
  parent = the field map's ApplicationManager, child = 0 (pk_nds_call.cpp's freeFieldParent).
- ss4's child @ 0x22db488 = the Application: **{init 0x02249401, main 0x022495CD, exit
  0x02249761, 0x54}** inline, then the app's state {2, 4, ptr 0x22db3f0, saveDataPtr 0x22f45fc
  (the bag's context holds the save pointer)}.
- The functions live in **overlay 84** (byte-verified against the state's RAM: the only
  candidate whose file bytes match at the load address). ov84: RAM 0x2249400, 0x5F40 bytes.
- The template is also static in **ov82** (RAM 0x2248FA0, 0x460 bytes, right below the bag) at
  0x022493C8, and inside ov84 itself at 0x0224F038.
- **ov82 = the bag-run wrapper**: a state machine (states 0..5 at 0x02249038) that starts the
  bag child and waits it out: `0x022491F4` copies the template (4 words) and calls
  **0x2084E80(parent, templatePtr, id)** = ApplicationManager_StartChild — r0 = the parent
  ApplicationManager ([wrapper+0x10] → +0x14), r1 = the template on the stack, r2 = [r5] (an
  id/param, unverified which values matter). The wrapper is NOT referenced anywhere in the ROM
  (no static template) — it is started dynamically; we do NOT need it: the PC-anywhere
  precedent starts child apps directly.
- Nothing references the bag's or wrapper's code pointers elsewhere — the START menu path is
  dynamic; the direct child start is the way.
- Overlays load at their FIXED table addresses (RAM fields); small overlays share slots
  (ov16/17/71/76/82/83/86/88/94/96 all claim 0x2248FA0 — mutually exclusive) and the next
  overlay follows (ov82 ends exactly where ov84 begins). Byte-match against a live state is
  the way to tell which is resident.

## §4 — TM item → move

`pl_item_data.narc` (NitroFS file 409, 442 members, 34-byte entries, byte-identical retail↔PM):
**the u32 at +0x10 = the param — for a TM/HM it's the move id** (member 413 → 0x1BF = 447 =
GRASS KNOT ✓). Price = u16 at +0 (Repel 350 ✓), other fields unmapped. The companion's
pocket-per-item map already comes from retail's table (itemPocketsPlatinum), so the
TM/HM-name read = item id in 328..427 → narc member 413.. → param → the app's own move names.

## §5 — Shipped in 1.0.6 (2026-11-16)

- `PK_NDS_ACTION_BAG` (pk_nds_call.h/.cpp): the recipe above as a job — the param list written
  into the ITCM scratch ({type 4, the template {init, main, exit, 0x54}}), then
  0x2084E80(parent, SCRATCH, 0x37). callSet 11 (PM: 0x02249401/0x022495CD/0x02249761) and
  callSet 1 (retail US Platinum: 0x0223B5A1/0x0223B76D/0x0223B901, also overlay 84) — other
  callSets return 0. Results[5] = the child app's pointer.
- `NDS_ACTION_BAG = 4` (MgbaCore) + the itemUse interface's `canOpenBag` / `openBag`
  (ItemUse.kt) and PokeDaisyActivity's implementation: dsAction(BAG), results[5] != 0 → USED,
  USED closes the companion window.
- The taps: the DS `use` override sends every non-repel item to the bag (`canUse` / `canGive`
  true for all DS bag items); the item card's GIVE branch and a new TRASH option, and the
  HUD's item panel gained GIVE / TRASH buttons (all = openBag). Gen 3 keeps its in-app give.
- TM/HM names: `NdsArt.tmMoves` — the ARM9's u16[100] machine table found in the cart
  itself by the run TM01..TM04 = {264, 337, 352, 347} opening it and HM01..HM08 =
  {15, 19, 57, 70, 432, 249, 127, 431} closing it (clean at file 0xF4BFC, PM at 0xFD730; PM
  renumbered slots 21/32/88: Payback, and Thief over Flail). `bagItemName` spells
  "TM89 GRASS KNOT" from it.
- NOT part of the drug: the §4 note stands — the drug is the game's screens from here;
  preselecting the pocket/item inside the bag is a maybe-later.

## §7 — 1.0.8: the real chain, decoded from the game's own menu (2026-11-16)

> **Superseded by §9** — the chain below is wrong: `0x20A1840` is not a StartChild param
> builder, `0x203F758` is FieldSystem_StartChildProcess (not a task starter), the bag is an
> ApplicationManager child (the healthy ss6/ss8 show parent=0, child=the ov84 bag app), and
> "arg0 = `[fs+0x80]` = the field menu context" was a misread of decomp's `unk_80` (always 0).

The owner's second test: **still crashed** — the Thumb fix changed the failure into
`ARMv5 PC in non executable region` (62k log lines): the hand-rolled StartChild param list was
the wrong mechanism altogether. This session decoded what the game actually does, end to end:

- The bag is NOT an ApplicationManager child — it's a **field task** (0x28-byte Task struct:
  `{init 0x02249401, main 0x022495CD, exit 0x02249761, work 0x54}`).
- The game's own opener = the **START menu's glue** in the ARM9: `0x20A1840(fs, itemId, heap)`
  (retail: `0x2099674`) — it builds the wrapper's 0x28 param block from the FieldSystem's own
  fields (`mgr = [fs+0xC]`, `helper = [fs+0x9C]`, getters 0x202CA50/0x2026E90/0x2084FEC(mgr),
  `Q = mgr+0x88` — all verified against the healthy ss4 bag work) and starts the **wrapper
  task** with the ARM9's static template (`0x020FFA14` PM / `0x020F6E00` retail:
  `{init 0x02248FC5, main 0x0224903D, exit 0x022490B5, 0x52}`) through the ARM9's own task
  starter `0x203F758(fs, template, work)` (retail `0x203CD84`, Task_New heap 11, child slot
  = `[pm+4]`). The wrapper's state machine then does the StartChild dance
  (BuildParamBlock 0x2084E80 → 0x20840E4 → Task_New 0x2006978) exactly as the game does, and
  its checker (`ov82`'s fnA 0x02248FA0) cleans up when the bag closes.
- So the companion's kick-off = **one call**: `0x20A1841(fs, 0, 0x37)` — the game's whole
  chain, nothing hand-built. (The menu's caller passes the tapped item's id as arg1 →
  `[paramBlock+4]`; the field has no menu, so 0.)
- The static templates live in the ARM9 (found by searching for the wrapper's function words:
  4 templates starting with fnA = the four menu-child runners; the bag's = the one whose main
  is the StartChild dance).
- 1.0.7's one-button shape stays; the TM name fix from 1.0.7 (DS header 0x20/0x2C) stays.

## §6 — 1.0.7: the first device test found the crash, and the one-button shape (2026-11-16)

The owner's test: **the game crashed** (from both the companion bag and the HUD). The device
log caught it exactly:

    undefined ARM9 instruction 1C05B5F8 @ 02084E80 lr=01FFC03C

0x1C05B5F8 = StartChild's first Thumb instructions read as an **ARM** word — the job called
**0x2084E80 even**, so the branch went to ARM mode. Every function pointer in the CallFns
tables is odd (bit 0 = Thumb) for this reason; the recipe now calls **0x2084E81**.

Same test run: **TM/HM names were missing** — readTmMoves read the wrong DS header fields
(0x40/0x48 are the FNT/FAT; the ARM9 is at 0x20/0x2C), so the table search read the file
system and found nothing. Fixed; the probe now verified against both ROMs (PM: run at
ARM9+0xF9730, clean: +0xF0BFC, tail check passes).

The owner's shape call: **one button, USE** — the game's own item menu already offers USE /
GIVE / trash / TM teach once the bag is open, so the companion's GIVE / TRASH taps were
duplicates. The bag card's GIVE and the HUD's GIVE / TRASH buttons are out; USE is the only
item button on a DS game and it opens the game's bag.

## §8 — 1.0.9: the two real args, and why both bare-field tries crashed (2026-11-16)

Third device test: **crashed again** — `ARM9: prefetch abort (E28CCE22)` with r0 = 0x37 (the
heap id!), r1 = 0x46524D48 (a heap's name field), the abort inside the allocator
(0x020187xx) called from the item-menu glue family (0x020AD8xx). Both mysteries from the
1.0.8 recipe resolved by reading the game's own X-menu bag handler end to end:

- The handler (PM `0x2044E04`) is a **script command handler** (its arg0 is a ScriptContext,
  whose +0x80 is the FieldSystem); it calls the glue as **`0x20A1840(fs, pocket, 0xB)`**:
  - **arg0 = the FieldSystem** — see the correction above and §9: 1.0.9's "`[fs+0x80]` = the
    field menu context" was a misread; `[fs+0x80]` is decomp's `unk_80`, always 0 in these
    saves, and passing it (or the pocket byte) as arg0 is what crashed 1.0.9.
  - **arg1 = the pocket to open the bag at** (a byte: `bl 0x204125c; lsls #0x18; lsrs #0x18`
    = the menu's remembered pocket), not an item id (item ids go past 255, a byte can't hold
    one).
  - **arg2 = heap 0xB**, not 0x37 — the 0x37 came from a misread of the wrapper's init; there
    is no heap 0x37 at that point, and `malloc(0xB→0x37, …)` in the child glue aborted
    walking the dead heap's name field (the "HMRF" in r1).
- The small USE / GIVE / TRASH / CANCEL menu is its own app: the ARM9 starter at 0x2040BD0
  (`{init 0x224B841, main 0x224B9C1, exit 0x224BA25, 0x48}`, started by the caller at
  0x2072266 with the bag's context) — it draws *on top of the open bag* (CANCEL returns into
  it), so starting it bare would put a floating menu over the field with nowhere to return.
  The game's own two-step stays: the bag opens, one tap on the item gives the menu.
- The companion's recipe (1.0.9): `PK_NDS_ACTION_BAG` = `LOAD32 [fs+0x80]` then
  `0x20A1841(ctx, pocket, 0xB)` (retail `0x2099675`). Kotlin: attempt → if the glue returned
  0, **press X** (the game creates its menu context itself), wait ~44 frames, retry (3
  tries); the X never goes in while the field is busy (the job doesn't post → NOT_NOW). The
  pocket = the tapped item's pocket in the bag's own icon-bar order (Items, Medicine, Balls,
  TMs, Berries, Mail, Battle, Key — mapped from the reader's stable pocket ids). So a USE
  tap opens the bag at the item's pocket; the user taps the item and the game's own menu
  takes over. No D-pad macro, no cursor guessing.
- Same session, the field-app starter table: the ARM9 keeps one starter per field app in
  0x203F758–0x2041100 (each = a param build + a template copy + the task starter 0x203F758);
  templates referenced by literals at 0x203FBF0–0x2040C54.

## §9 — 1.0.9 root cause, and the working recipe (2026-11-16, this session)

**The 1.0.9 crash, decoded.** The glue `0x20A1840` starts with `r5 = arg0; ldr [r5+0xC];
ldr [r5+0x9C]` (arg0+0xC = the SaveData container, arg0+0x9C = a helper pointer — both FieldSystem
fields; 1.0.8's "the param build reads `[fs+0xC]` etc." was accidentally right about the offsets).
1.0.9 passed arg0 = `[fs+0x80]`, which is **not a context at all**: per the decomp it is
FieldSystem's `unk_80` (a UnionRoom-related pointer), and in every pulled state it reads 0
(field states) / small garbage (the recipe's own attempt 2 saw 3, because the POCKET byte got
wired into arg0). Consequences, exactly matching the device log:

- attempt 1 (arg0 = 0): `ldr [0+0xC]` → address **0x0000000C is mapped** (the BIOS) and reads
  `0xE51C1008` — the crash dump's r0/r1 are literally that value (the BIOS instruction word at
  0x0C). Then `ldr [0+0x9C]` → address **0x9C is unmapped** → **data abort at 0x020A1856** (the
  load sits at 0x020A1852; melonDS logs the service point one instruction later). Nothing about
  the game or the heap was wrong — the ARG was wrong.
- The garbage the loader handed back then derailed through the param build `0x020A17D0` /
  `Heap_Alloc(garbage, 0x28)` walking a dead heap → the 0x020AD8xx / 0x020187xx undefined-ARM
  abort and the `ARMv5 PC in non executable region E28CCE22` spam (E28CCE22 is an ARM word
  inside the wrapper's template data `0x020FFA14` being executed as code — 1.0.9 also had the
  wrapper template wired as a call target somewhere; data was executed as code, the same class
  of bug as 1.0.6's even-address call).
- attempt 2 (arg0 = 3): the same data abort with r4 = 3.

**What the game actually does — the healthy path (owner's ss6/ss8 + the decomp).**
The X-menu's script route (`0x02044E04` → glue `0x20A1840` → the ov82 wrapper app, whose only job
is to run the bag as a child and clean up after the script resumes) is one way. The START MENU
route — which is what the healthy captures show, and what we want — needs **no wrapper and no
glue**, just two ARM9 calls plus one follow-up:

1. **`ItemUseContext_Init(fs, ctx)`** — PM **0x0206E835**, retail **0x0206842D**. Builds the
   0x1C-byte ItemUseContext at `ctx`: `+0x00` mapHeaderID (via the save container), `+0x04`
   hasPartner flag (`SystemFlag_CheckHasPartner`), `+0x08`/`+0x0C` curr/facing tile behaviors
   (`TerrainCollisionManager_GetTileBehavior`, PM 0x0205A3B8), `+0x10` berry-patch flags
   (`BerryPatches_GetPatchFlags`, PM 0x0205B3EC), `+0x14` playerAvatar = `[fs+0x3C]`, `+0x18`
   fieldSystem = fs. All reads; no allocation; safe between frames.
   (Verified field-by-field against the healthy ItemUseContext at **0x022DB39C** in ss6/ss8:
   mapHeaderID 0x1A7, avatar 0x022DB128, fs 0x022D45DC at +0x18.)
2. **`FieldSystem_OpenBag(fs, ctx)`** — PM **0x0203FC1D**, retail **0x0203D20D**. Decoded:
   - `[fs+0xC]` → container getter **0x02084FED** (retail 0x0207D991) = the save-data manager;
   - **`FieldSystem_CreateBagContext(mgr, template 0x020F2864, HEAP 0xB)`** = **0x02084E81**
     (retail 0x0207D825) — this is the function 1.0.6 called EVEN (0x2084E80) — it allocates the
     0x38 BagContext on **heap 0xB (FIELD2)** and copies the template;
   - **`BagContext_Init(bagCtx, [fs+0xC], mode 0, [fs+0x98])`** = **0x020840E5** (retail
     0x0207CB2D): mode 0 = the normal bag; `[fs+0x98]` = the game's **persistent bagCursor**
     (0x022D63B8 in every state);
   - `SetMapLoadType(bagCtx, [fs+0x70])` (PM 0x02084131, retail 0x0207CB79), the
     distortion-world check (`bl 0x02064BF9; cmp r0,#1` → `BagContext_SetSomething`, retail
     0x0207CB59), and **`BagContext_SetItemUseContext(bagCtx, ctx)`** = **0x02084125** (retail
     0x0207CB6D) — this is what makes the bag's own item menu offer USE with our context — the
     whole point;
   - **`StartBagProcess(fs, bagCtx)`** = PM **0x0203FBF5** = `FieldSystem_StartChildProcess`
     (PM **0x0203F759**, retail **0x0203CD85**): asserts `[[fs]+4] == 0` (**else panic**: PM
     0x020234F5, retail 0x02022975 — the "field not busy" gate is enforced by the game itself),
     then sets `[fs+0x68] = 0` (runningFieldMap = FALSE; the FlagNotRunningFieldMap helper is
     PM 0x0203F719 / retail 0x0203CD45) and `[[fs]+8] = 0` (pause), then
     **`ApplicationManager_New(template, args, heap 0xB)`** (PM **0x02006979**, retail
     **0x020067E9**) — allocates the 0x28 app man **on the given heap**, **copies** the template,
     and keeps the **args pointer** at `[appMan+0x18]` — then writes it to `[[fs]+4]`.
   - The child app template = the **ov84 bag**: `{0x02249401, 0x022495CD, 0x02249761, 0x54}`
     (retail `{0x0223B5A1, 0x0223B76D, 0x0223B901, 0x54}`). The field map ends itself
     (runningFieldMap = FALSE → the ov5 main exits); while a child exists,
     `HandleInputsEventsAndProcesses` stops touching the player's input and runs only the child.
   - **Returns the BagContext pointer** (keep results[5] = bagCtx for verification).
   - Cross-check: this produces *exactly* the healthy ss6/ss8 state — **parent = 0, child = the
     ov84 bag app**, BagContext at 0x022DB4B0 (`+0x00` SaveData, `+0x64` currPocketIdx = 3
     (TMs), `+0x65` mode = 0, `+0x66` selectedItem = 413, `+0x6C` bagCursor, `+0x70`
     itemUseCtx). In the game's own flow the itemUseCtx lived inside the start menu's struct;
     ours will live on heap 0xB instead.
3. **Restarting the field map afterwards.** In the game the START MENU's field task (or a
   script's resume callback) calls **`FieldSystem_StartFieldMap(fs)`** (PM **0x0203F6B9**,
   retail **0x0203CD01**): asserts `[[fs]] == 0` **and** `[[fs]+4] == 0` (both panics — so it
   must be called only after the bag closed), `Overlay_LoadByID(ov5, ASYNC)` (PM 0x02006721 /
   retail 0x02006591), `[fs+0x68] = 0`, `[[fs]+8] = 0`, then
   `ApplicationManager_New(fieldmapTemplate, fs, 0xB)` → `[[fs]]` (the PM fieldmap template
   {0x021DEAE5, 0x021DED6D, 0x021DEDF9} lives at 0x02215ED8 in ov5). **A bare StartChildProcess
   leaves nothing to restart the field map** — when the bag child exits both slots are 0 and
   the screen holds the bag's last frame. **The companion must call StartFieldMap as a second
   job** when the sampler next sees parent == 0 && child == 0.

**The recipe (replaces §5's job; other callSets keep returning 0).**

Job `PK_NDS_ACTION_BAG(pocket)` — only posted while `[[fs]+4] == 0` (the existing field-free
gate; also requires `[[fs]] != 0` so the field map is actually running):

1. If the cached ctx pointer is 0: **`Heap_Alloc(0xB, 0x1C)`** — PM/retail **0x02018805**
   (PM's entry is the co-op hack's hooked trampoline: it stores the return address into
   0x021CD768 and tail-jumps to the real allocator at 0x020187BD; the game itself calls it
   everywhere). Remember the pointer for the session: the bag never frees itemUseCtx and
   `ItemUseContext_Init` rewrites every field, so ONE 28-byte block is reused for every open
   (no per-open leak). If Heap_Alloc returns 0 → report NOT_NOW.
2. **`ItemUseContext_Init(fs, ctx)`** (addresses above).
3. *Optional pocket preselect:* write u16 **pocketType** at **`[fs+0x98] + 0x10`**
   (`bagCursor->field.pocket` — `BagCursor_SetFieldPocket` without a call; FieldBagCursor =
   scroll[8] +0, index[8] +8, pocket u16 +0x10, dummy +0x12). Pocket types are exactly §8's
   icon-bar order: ITEMS 0, MEDICINE 1, BALLS 2, TMHMS 3, BERRIES 4, MAIL 5, BATTLE_ITEMS 6,
   KEY_ITEMS 7. The bag app's init (`RestoreCursorPosition`) opens on this pocket and restores
   that pocket's remembered cursor — identical to pressing R in the bag. No save impact
   (bagCursor is heap data, not save data).
4. **`FieldSystem_OpenBag(fs, ctx)`** → `results[5] = bagCtx`. Debug-verify: `[bagCtx+0x64]`
   should equal the preselected pocket index, `[bagCtx+0x70] == ctx`, `[bagCtx+0x00]` == the
   SaveData (0x022B2E00 in the owner's states).
5. Kotlin marks "bag open pending" (replace the §5/§8 X-press and retry loop — there is
   nothing to wake; the glue route is dead).

Follow-up job (when the sampler sees `[[fs]] == 0 && [[fs]+4] == 0` while the flag is set):
**`FieldSystem_StartFieldMap(fs)`** (addresses above), then clear the flag. Read the pm struct
from main RAM as today: fs = `[0x021CE4A8]`, pm = `[fs]`, parent at +0, child at +4 (pause
+8, runningFieldMap at `[fs+0x68]`). If the bag never opened (results[5] == 0), skip the
restart job.

**Lifetime / wiring rules that killed every earlier attempt:**

- `ApplicationManager_New` keeps the **args pointer** (`[appMan+0x18]`); the child's init reads
  it on a LATER frame. ITCM scratch is reused by later jobs — anything passed to a child or
  retained by the bag (the ItemUseContext is read whenever the player taps USE) must live in
  main RAM the game owns (heap 0xB), not scratch.
- Call only the odd (Thumb) function addresses listed above. Never pass a template/data word
  (0x020FFA14, 0x020F2864, 0x02215ED8...) as a call target — they are data.
- `[fs+0x80]` is dead to us (unk_80, always 0 in these saves). The script glue `0x20A1840`,
  the wrapper (ov82 / template 0x020FFA14), the param build `0x020A17D0` and the X-press /
  retry loop are all superseded — remove them from PK_NDS_ACTION_BAG rather than re-wire them.
- The item menu (USE / GIVE / TRASH / CANCEL, template `{0x0224B841, 0x0224B9C1, 0x0224BA25,
  0x48}`) is started BY the open bag when the player taps an item (it draws on top of the bag,
  CANCEL returns into it) — never start it ourselves; §8's warning stands.

**Addresses at a glance (Thumb, +1 for call tables):**

| thing | PM | retail US Platinum |
|---|---|---|
| fs pointer | `[0x021CE4A8]` | same |
| ItemUseContext_Init | 0x0206E835 | 0x0206842D |
| FieldSystem_OpenBag | 0x0203FC1D | 0x0203D20D |
| StartBagProcess / StartChildProcess | 0x0203F759 | 0x0203CD85 |
| FieldSystem_StartFieldMap | 0x0203F6B9 | 0x0203CD01 |
| FieldSystem_FlagNotRunningFieldMap | 0x0203F719 | 0x0203CD45 |
| Heap_Alloc | 0x02018805 (hooked; real 0x020187BD) | 0x02018805 |
| ApplicationManager_New | 0x02006979 | 0x020067E9 |
| panic (assert) | 0x020234F5 | 0x02022975 |
| CreateBagContext | 0x02084E81 | 0x0207D825 |
| bagCursor | `[fs+0x98]`, pocket u16 @ +0x10 | same |
| bag child template (ov84) | {0x02249401, 0x022495CD, 0x02249761, 0x54} | {0x0223B5A1, 0x0223B76D, 0x0223B901, 0x54} |

Gate summary: StartChildProcess requires `[[fs]+4] == 0` (it panics otherwise); StartFieldMap
requires `[[fs]] == 0 && [[fs]+4] == 0`. The existing field-free gate already covers step 1;
the second job's gate is the empty pair of slots.

## §10 — Dark after close: wrong fade ABI, proven from PM code and the stuck states (2026-11-17)

**Root cause, not a reload hypothesis:** `FieldMap_FadeScreen` is
`void FieldMap_FadeScreen(const u8 fadeInOrOut)`. Unlike the surrounding FieldSystem calls,
there is **no FieldSystem argument**. Both calls in the 1.1.3 task passed `(fs, direction)`
through `u32 (*)(u32, u32)`. The direction went into r1, unused; r0 held `0x022D45DC`, which
matches neither 0 nor 1. Adding a fade-out in 1.1.3 added another invalid call, not a fade.
The earlier fade-in added in 244f212e had the same bug. The original f275ad86 task had no
fade-in at all. This explains why the black-close symptom survived the revisions.

### Actual PM overlay 5, not a retail-only inference

- Entry **0x021DF5F4** (`0x021DF5F5` Thumb pointer): `push {lr}; sub sp,#12; cmp r0,#1`.
- The IN arm calls **StartScreenFade 0x0200F665** with
  `(0,1,1,0,6,1,4)`; the OUT arm compares **r0** with 0 and calls it with
  `(0,0,0,0,6,1,4)`. The wrapper never consumes the caller's r1.
- Invalid argument at **0x021DF636** writes **1000 (0x3E8)** to **0x021CE424**,
  increments its +4 word, and calls **GF_AssertFail 0x020234F5**.
- PM hooks that assertion to **0x02023489**, which can **return** (`pop {r3,pc}` at
  0x020234D8); the invalid fade need not freeze the game. Thus live logic is expected.
- Retail wrapper **0x021D1745** has the same one-argument ABI. Do not change either
  address; fix the call signature and r0.
- `Rom.read` / `region_of` can pick an overlapping overlay (ov4 also covers this address).
  For overlay-specific validation select `next(r for r in rom.regions if r.name == 'ov5')`.
  The fade bytes in all five saved RAM images match PM's **ov5** at this address.

### Re-reading the existing captures corrects two misleading premises

States used: `~/AppData/Local/Temp/tpm5/{ss0,ss8,ss9,ss1b,resume}`. No device change.

melonDS sections have **16-byte headers**: magic, total length, **8 reserved bytes**
(`third_party/melonds/src/Savestate.cpp`, `Savestate::Section`). The earlier 12-byte-header
interpretation shifted the GPU data by four bytes. MAIN RAM still starts at file offset
52 because NDSG's actual data also begins with a four-byte console type.
`GPU2D.cpp::Unit::DoSavestate` puts MasterBrightness at **section start +16+103**.

| Capture | Parent | Child | Running | Main brightness | Sub brightness |
|---|---|---|---|---|---|
| ss0 | 0x022DB188 | 0 | 1 | 0 | 0 |
| ss8 | 0 | 0x022DB2A4 | 0 | 0 | 0 |
| ss9 | 0x022DB188 | 0 | 1 | **0x8010** | **0x8010** |
| ss1b | 0x022DB188 | 0 | 1 | **0x8010** | **0x8010** |
| resume | 0x022DB188 | 0 | 1 | **0x8010** | **0x8010** |

**0x8010 = brightness decrease mode 2, factor 16: both screens forced fully black.**
`ss9` is already after close, not bag-open. `ss1b` and `resume` contain PM's invalid-fade
marker **0x3E8** and count **2** at 0x021CE424/+4. The wrapper increments +4 once and
its returning assertion handler increments it again: **two increments per invalid fade**,
not proof of two invalid calls. Their saved task has the old, pre-1.1.3 phase layout;
its ARM code loads r1=1 at the fade call instead of putting the direction in r0.

The live parent and fresh sub2 pointers are consistent with a completed reload.
The callback/data pair at **0x021CD2F0** is **{0x021DEAC1,0x022D45DC}** in both ss0 and
ss1b: the field VBlank callback was restored. Also `fs+0xC0` is the **direct value 0xF**,
not a pointer whose pointee is 0xF. VRAM comparisons across different maps cannot establish
a failed graphics reload and are unnecessary to explain these fully darkened screens.
The decomp's `POKETCH_EVENT_SLEEP` handler is a no-op (PM modifications would need their
own check); no Poketch or start-menu UI change is justified by this evidence.

The working PC script uses the ARM9 `FieldTransition_FadeIn` path with correctly marshalled
StartScreenFade arguments. It does not use our incorrectly typed wrapper call.

### Narrow fix and verification status

`stub/pk_nds_bag_task.c`: introduce `void (*FadeScreenFn)(u8)`, call OUT with **r0=0**,
IN with **r0=1**, and correct the ABI comment in `pk_nds_call_abi.h`. No reload sequencing,
Poketch, callbacks, overlay handling, item selection, or version changes.
Regenerated **only PK_NDS_BAG_CODE** using `scripts/gen_nds_stub.py::hook` and the existing
NDK clang/objdump/objcopy, with the generator's armv5te-none-eabi/O2 flags. The resulting
552-byte blob fits the 1024-byte code slot, has no relocations, and disassembly confirms
both directions in r0. All other generated arrays (including both PC scripts) unchanged.
**No APK built or installed. Devices remain on 1.1.1. Runtime verification is pending.**

Next test, on ONE device first, after explicitly announcing a test APK build/install:
1. Start from the same known-good field state on the same map. Do not start from a stuck
   capture (old code/tasks and brightness state are serialized there). Keep the source
   state untouched; use an unused slot if capturing.
2. HUD ITEMS -> USE on an ordinary non-Repel item, open the bag, then B to close without
   using anything. Wait one second: **both screens must return and the cover disappear**.
3. Repeat three times, then repeat once from the companion ITEMS tab.
4. Walk a few steps and check the bottom screen updates. Check PC-anywhere still returns.
5. If dark persists, capture immediately after close in an unused slot and report device,
   slot and time. Pull read-only; inspect both brightness registers and the invalid-fade
   marker first. Only if brightness is clear should a same-map own-menu/HUD capture diff
   drive renewed reload investigation. Do not address the wrong item preselect until the
   owner confirms this close test.

## §11. The preselect off-by-one: the bag's list has a phantom empty first row (2026-11-17)

Found in the decompiled bag app (pret/pokeplatinum's bag_main.c, pret/pokeplatinum's
ov84 `RestoreCursorPosition` + `LoadCurrentPocketItemNames`), by the bag research chat right before
its Theos ran out (the fork 3581ef72 died on `theos_insufficient`, refreshes 2026-11-17T16:38 UTC):

- The bag's item list opens with an **empty first entry** ("the first line of the items list is
  partially hidden behind the UI, so we begin with an empty entry") and a second empty entry is
  added at the end. The ListMenu's cursor position indexes THAT list: item i (0-based among the
  pocket's filled items) sits at display position **i + 1**.
- `RestoreCursorPosition` forces a saved position of 0 to 1 ("Prevent accessing the first entry").
- Device evidence agrees: writing the 0-based index landed the cursor **one row above** the tapped
  item (Hard Stone → the row above; TMs likewise), and the treasure items that "worked" were the
  ones at index 0 — forced to 1 = the right row. It also explains the missing USE/GIVE/TRASH menu:
  the action window is user-driven (dsAction sends no A), so it only ever opened when the cursor
  really sat on the tapped item.

Fix (1.1.5): `openDsBag` writes position = index + 1; the task zeroes the pocket's scroll byte too
(the bag's `LimitItemListScroll` re-clamps the pair either way, but the landed row must be visible).

### §11.1. OUR route puts the bag in the PARENT slot (device, 2026-11-17) — RETRACTED, see §11.3

The §9 captures' "parent 0 / child = ov84 bag man" = the GAME'S OWN X-menu route. Our route —
OpenBag called while the field map (the parent) is up — leaves the bag's ApplicationManager in
the **PARENT slot** with the child empty: ~~1.1.7's poll logs read `pm = [0x022CE4D4, 0]` the whole
time the bag was up~~ (that reading was the broken one-level-short read of §11.2, retracted in
§11.3). Anything keying on parent==0/child!=0 (like the auto-A's first try) never
fires. The bag is identified positively by its ApplicationManager's first word = the template
pointer: PM's bag init 0x02249401 (retail 0x0223B5A1); the field map's template is not it. The
close logic (wait both slots 0, then StartFieldMap) is unaffected either way.

### §11.2. The poll's read was one indirection short (device, 2026-11-17)

The 1.1.8 auto-A poll still never fired: its logs read `pm = [0x022CE4D4, 0]` — that is **[fs] and
[fs+4]**, i.e. the `processManager` POINTER plus `unk_04` (0 while the field map is gone), NOT the
{ parent, child } slots. `FieldSystem.processManager` is a pointer at [fs+0]; the struct is one
level deeper — the task's C does `pm = *(u32*)*(u32*)fs` correctly, the Kotlin poll didn't. 1.1.9
adds the level (fs → pmPtr → {parent, child}, then [parent+0] = the template's init for the
positive bag check).

### §11.3. The bag IS in the child slot; §11.1 was an artifact of the broken read (device, 2026-11-17)

1.1.9's poll — the first with the two-level read — logs the bag's true shape while it's up:
`pm = [0, 0x022D6934, 0]` = **{ parent: 0, child: the bag's ApplicationManager }**, exactly the §9
captures' shape. The "parent=bagMan/child=0" of §11.1 was [fs]/[fs+4] = the pm POINTER + unk_04.
So the auto-A condition = **parent == 0 && child != 0 && [child+0] == the bag's template init**
(0x02249401; positively identifies the bag, and the field map's init 0x021DC5A5 shows in the same
slot-check after the bag closes — 1.1.9's logs caught the field map back as the parent ~5 s in).
1.1.10 fixes the condition; the template check now reads whichever slot holds an app man.

### §11.4. The bag app's own state machine gates the A tap (device + decomp, 2026-11-17)

The owner's saved state (ss0, the bag up, the pm read correctly: parent 0 / child 0x022DBC24 =
the bag, template init 0x02249401, execState 2, procState 1) + bag_main.c's state enum:

- 0 = BAG_APP_STATE_WAIT_INITIAL_SCREEN_FADE — the bag's init; presses DROP here (1.1.10's single
  tap at +10 frames fired in this state and was lost)
- 1 = BAG_APP_STATE_WAIT_SELECT_ITEM_GENERAL — the item list is LIVE; A opens the action menu
- 4 = BAG_APP_STATE_WAIT_SELECT_ITEM_ACTION — the USE/GIVE/TRASH menu is open

1.1.11: the poll reads the bag's procState (app man +0x14) and taps A only in state 1, then
verifies (state 4 = the menu opened; still 1 = the press dropped → retry, ≤5; anything else =
stand down). The retry can't double-fire on an open menu because it only taps in state 1.

### §11.5. Two 1.2.0 release bugs (2026-11-17)

1. **The layout flag died on the first poll.** scheduleBagPageWatch's "bag is gone" condition
   (`parent != 0 && child == 0 && template != bag`) matched the OPEN itself: during the open's
   fade-out the field map is still the parent slot, so the first poll (a frame after the flag
   was set) read "the bag is gone" and cleared dsBagTopOnly — the bag always stayed side by
   side. The watch is now two-stage: first wait for the bag's app to BE the child (child != 0 &&
   template == 0x02249401), and only then watch for the chain to exit.
2. **An item's USE/GIVE raced the field restart.** The task restarted the field map the moment
   both process slots were empty — but an item flow that continues past the bag (a TM's teach →
   the party menu) has a frame where the bag's chain has exited and the pushed app-open task
   hasn't started its app yet. FieldTask is a call stack (field_task.c): fs->task = the topmost
   task, FieldTask_InitCall pushes, FieldTask_Run runs only the top, and our task = the base.
   The restart now also requires fs->task (fs+0x10) == our own task pointer, so any pushed task
   (the party menu) is never raced. Blob 1008 → 1032 bytes. Device truth for the exact failure
   (the overworld returned instead of the party menu opening) still wanted: a state saved right
   after a failed USE shows the stack + both app slots.

### §11.6. The 1.2.1 crash: the blob grew past the args gap (byte-proven from ss0–ss2, 2026-11-17)

**Root cause (verified): the regenerated blob is 8 bytes longer than the gap between its code and its
arguments, so the two writes overwrite each other and the task's own code/literals are the PkNdsBag
fields.** `PK_NDS_BAG_CODE_ADDR` = 0x01FFC800, `PK_NDS_BAG_ADDR` = 0x01FFCC00 (pk_nds_call_abi.h) —
the gap is 0x400 = **1024** bytes. 1.2.0's blob was 1008 bytes (16 spare); the §11.5 gate regrew it to
**1032** (pk_nds_stub_gen.h), so the blob now ends at 0x01FFCC08 — 8 bytes INTO the PkNdsBag. Every bag
open does (pk_nds_call.cpp, case PK_NDS_ACTION_BAG):

1. `itcmWrite(PK_NDS_BAG_CODE_ADDR, PK_NDS_BAG_CODE, 1032)` — clobbers the old struct's first 8 bytes;
2. `itcmWrite(PK_NDS_BAG_ADDR, &bag, sizeof(PkNdsBag)=32)` — overwrites the blob's **last 8 bytes** with
   `bag.itemUseContextInit` (0x0206E835) and `bag.openBag` (0x0203FC1D).

The blob's last 8 bytes are its **shared epilogue and its only literal** (disassembly of the shipped
array; objdump on the extracted bytes):

    @0x3FC: mov sp, fp      @0x400: pop {r11, pc}   <- exactly PK_NDS_BAG_ADDR
    @0x404: .word 0x021CE4A8 (FS_PTR)               <- exactly PK_NDS_BAG_ADDR+4
    @0x01C: ldr r0, [pc, #0x3E0] -> literal @0x404  <- the ONLY literal load, every fs read uses it

and the single `pop {r11, pc}` at 0x400 is the only return path (all returns branch to it). So after the
args write, from the task's very first frame:

- every `fs = *(u32*)FS_PTR` loads **0x0203FC1D** (openBag's pointer) instead of the FieldSystem;
- phase 0's gate `pm[1] != 0` is read from FieldSystem_OpenBag's code bytes at 0x0203FC1C — nonzero
  (ROM bytes 70 b5 05 1c … → word 0x1C05B570) → the task **bails to phase 5 and returns 1** without ever
  opening the bag (the states' `bagCtx = 0`);
- `return 1` runs the corrupted epilogue: `pop {r11,pc}` is now the EQ-conditioned data word 0x0206E835,
  then 0x0203FC1D, then the rest of the struct's fields/padding executed as ARM code → PC derails into
  the struct bytes, the padding and beyond → garbage PC.

**Device-side signatures of that derail (both observed):** the Odin's 1.2.1 session (PID 11847,
08:54–08:59) spammed **12775× `ARMv5 PC in non executable region E28CCE22`** in 0.4 s at 08:55:12
(JIT path: PC loaded a data word 0xE28CCE22 — a word of the wrapper-template data at 0x020FFA14, the
same word §8's 1.0.9 crash executed); the saved states instead show the ARM9 hung in the BIOS abort
handler (CPSR mode 0x1B = ABT, PC 0xFFFF0108, LR 0x02000004 — a data abort from an execution run off
into main RAM). **No Android crash record is produced in either case** — the emulated DS hangs, the
Android app keeps running (telemetry kept logging, the player had to be unstuck by restarting the
netplay session at 08:55:13), which is why logcat/dropbox/tombstone all came up empty.

**ss0/ss1/ss2 (the owner's crash states, all three identical in the relevant fields):**

- ITCM at 0x01FFC800 matches PK_NDS_BAG_CODE everywhere EXCEPT the last 8 bytes, which read
  `35 e8 06 02 1d fc 03 02` = {0x0206E835, 0x0203FC1D} — the corruption, live.
- PkNdsBag at 0x01FFCC00: {0x0206E835, 0x0203FC1D, 0x0203F6B9, 0x021DF5F5, ctx=0x022DB1D0, bagCtx=0,
  pocket=0 (ITEMS), phase=**5** (bailed), seq=1, item=8 / 1 / 5}.
- fs = [0x021CE4A8] = 0x022D45DC; pm = {[fs]→0x022D46D4} = {parent=0x022DB188, child=0} (healthy field
  running, [fs+0x68] = 1); screenshots = the plain overworld, frozen.
- **[fs+0x10] = 0x022F4574 and that struct is OUR task, still on the stack**: {prev=0, func=0x01FFC800,
  state=0, env=0x01FFCC00, fieldSys=0x022D45DC} — the derail happened mid-return inside
  FieldTask_Run's `fieldSys->task->func(fieldSys->task)`, so the pop never happened and the game's task
  stack never advanced. The game froze with our task as the topmost (and only) field task.

This also **verifies the §11.5 gate's semantics as correct** (suspect (a) of the brief): decomp
field_task.c — `FieldTask_Run` calls `fieldSys->task->func(fieldSys->task)`, so the task's u32 arg IS the
FieldTask pointer; FieldSystem_CreateTask asserts `fs->task == NULL`, so our task is the base and
"stack exactly us again" ⇔ `fs->task == task` ⇔ `[fs+0x10] == task`. The capture's Task layout matches
field_task.c's {prev, func, state, env, dummy10, dummy14, fieldSys, dummy1C} field for field. The crash
was never about the fs+0x10 read — the code never got to execute it intact.

Suspect (c) (phase machine spinning where it used to end) is also disproved: the phase never got past
the phase-0 bail in any of the three states.

**The fix (code-diff level; keeps §11.5's goal — the gate stays exactly as written):**

1. `app/src/main/cpp/nds/pk_nds_call_abi.h`: move the args struct past the blob's worst-case size:

    -#define PK_NDS_BAG_CODE_ADDR 0x01FFC800u
    -#define PK_NDS_BAG_ADDR 0x01FFCC00u
    +#define PK_NDS_BAG_CODE_ADDR 0x01FFC800u
    +#define PK_NDS_BAG_ADDR 0x01FFCD00u   // 0x500 gap: the 1032-byte blob + margin; the struct's 32 bytes
                                          // end 0x01FFCD20, well before the scripts at 0x01FFD000

   Nothing else references PK_NDS_BAG_ADDR (only pk_nds_call.cpp and the blob's own C), and the stale-ctx
   path is already safe: a nonzero garbage ctx fails the `rd32(ctx+0x18) != fs` freshness check → the
   next open re-allocates on heap 0xB.

2. `app/src/main/cpp/nds/pk_nds_call.cpp` (inside/next to case PK_NDS_ACTION_BAG): a compile-time guard
   so a future regen that outgrows the gap cannot ship:

    static_assert(sizeof(PK_NDS_BAG_CODE) <= PK_NDS_BAG_ADDR - PK_NDS_BAG_CODE_ADDR,
                  "PK_NDS_BAG_CODE grew past the gap before PK_NDS_BAG_ADDR: the args write would "
                  "overwrite the blob's epilogue and its FS_PTR literal (the silent 1.2.1 crash, §11.6)");

3. `scripts/gen_nds_stub.py`: after building the bag array, parse
   `PK_NDS_BAG_CODE_ADDR`/`PK_NDS_BAG_ADDR` out of pk_nds_call_abi.h and
   `assert len(data) <= gap` (same spirit as the scripts' `len(data) <= 0x1000` assert).

4. Optional belt-and-braces (cheap, matches the hook's existing fence pattern at PK_NDS_JOB):
   write a `bx lr` (0x4770) sled over the 248 bytes between the blob's end and PK_NDS_BAG_ADDR so a
   mis-entered branch into the gap lands back in the caller instead of marching into the struct.

**Verified vs inferred:** the 1032-byte size, the gap math, both writes' overlap, the epilogue/literal
identity of the overwritten bytes, the states' corrupted ITCM + phase=5 + stuck task, the ROM bytes at
0x0203FC1C, the E28CCE22 spam and the ABT-mode CPU are all READ from artifacts (repo, states, ROM,
logcat) — verified. The exact instruction-by-instruction walk from 0x01FFCC00 to the two observed
endpoints (non-exec PC 0xE28CCE22 vs the data abort at ~0x02000000) is inferred: the walk executes
struct words and ITCM padding as ARM code and its precise route depends on the live registers/flags,
but both endpoints are on-device facts of that walk. The fix's addresses were checked against the abi
header's own notes (Platinum's ITCM ends at 0x01FF8660; scripts at 0x01FFD000) — no other occupant of
0x01FFCC00–0x01FFD000 found.

**Savestate warning:** states saved while a 1.2.1 crash was on screen (ss0/ss1/ss2 included) contain the
derailed CPU and corrupted ITCM and will hang again if loaded even after the fix; start a test from a
fresh save/power-cycle.

### §11.7. 1.2.0.1 — the layout fix only; the 1.2.1–1.2.4 line out of the tree (2026-11-17)

The owner's composition call: **1.2.0 (the working storage-only PC) + only 1.2.2's layout
fix**, built as `da462231`, versionCode 55, exported as `DaisyPM-Netplay-1.2.0.1.apk`,
installed on Odin. Consequences for this record:

- **IN**: the layout fix (§11.5 bug 1's machinery deleted entirely — `dsBagTopOnly` /
  `scheduleBagPageWatch` are gone; the bag is top-only C-side by init+main,
  tools/pm/layout-notes.md). §11.5 bug 1 is CLOSED by construction.
- **OUT (kept in branch history for a re-land)**: 1.2.1's item-flow stack gate (the blob's
  1032-byte build), 1.2.2/1.2.3's args move (`PK_NDS_BAG_ADDR` back at `0x01FFCC00`, the
  blob back at 1008 bytes), and the whole PM WHICH-PC script path (pc-notes.md's
  CommonScript decode and the 1.2.4 Return-helpers fix; the PC tile is the storage-only
  synthetic `PK_NDS_PLATINUM_PC` again).
- **§11.5 bug 2 is live again in 1.2.0.1 by design**: a bag item flow that continues past
  the bag (a TM teaching → the party menu) can race the field restart — the overworld may
  return instead of the party menu opening. §11.6's hang does NOT apply (the 1008-byte
  blob fits the old 0x400 gap before `0x01FFCC00`).
- The §11.6 savestate warning still holds: states saved mid-1.2.1-crash hang on load.
