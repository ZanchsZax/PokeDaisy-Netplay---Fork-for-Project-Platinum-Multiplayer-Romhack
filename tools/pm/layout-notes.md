# DS LAYOUT: menus follow the chosen layout; only OPTIONS + TRAINER CARD stay side by side

Research note (2026-11-18, layout thread). The owner's ask: with DS LAYOUT = ONE SCREEN, a DS menu
screen must simply open in one screen (the game fills the screen; the touch screen floats in only when
the game actually wants it) — the early "every menu renders side by side on a floating layout" rule goes.
The ONLY pages that keep side by side are the OPTIONS screen and the TRAINER ID CARD. Read-only research;
the parent thread implements. The owner's rule (clarified 2026-11-17): the battle system
works flawlessly and none of it may be dropped or overwritten — preservation, not a
freeze: upstream battle additions may land where they don't collide with it, and on
collision the fork's side wins. Every edit below leaves the battle flows byte-identical.

---

## §1. Every code path that forces menu screens side by side (the map)

**The one rule to delete — app side:**

- `PokeDaisyActivity.kt` `syncDsStage` (~line 3805):
  `val layout = if (dsMenuUp && chosen.floats) DsLayout.SIDE_BY_SIDE else chosen`
  `dsMenuUp` is copied from `EmulatorEngine.dsMenuScreen` in `buildDsStageViews`' window compose
  (`LaunchedEffect(menu, wideScene)` at ~line 3977). This is the whole "all menus side-by-side on
  floating layouts" behaviour. It fires for EVERY `FIELD_MENU` child that is not battle / TOUCH_ONLY /
  TOP_ONLY — i.e. it overrides ONE SCREEN and PICTURE IN PICTURE for the bag, the options, the trainer
  card, and every other menu app on every followed DS cart.
- Feeding it: `EmulatorEngine.kt` ~line 1354:
  `val menu = !dsBagTopOnly && fieldState and FIELD_MENU != 0 && fieldState and (FIELD_BATTLE or FIELD_TOUCH_ONLY or FIELD_TOP_ONLY) == 0`
  → settled into `dsMenuScreen` (`menuFrames`, same settle as `dsTouchWanted`).

**Consumers of `dsMenuScreen` that must be re-keyed, not deleted** (they keep working for the two
side-by-side pages and for the window/backdrop generally):

- `buildDsStageViews`' backdrop compose (~line 3919): `val modal = if (menuScreen) DsLayouts.arrange(
  SIDE_BY_SIDE, w, h, false)` — the modal frame rect behind a menu. After the change it must key on the
  NEW wide-menu flow (see §5), or a top-only page (the bag) gets a side-by-side frame under a one-screen
  layout.
- The floating window compose (~line 4004): `val wantedNow = floats && (wanted || manual) && !menu` —
  correct as is: for the two side-by-side pages `menu` stays true (window off, the bottom screen is
  already visible); for top-only pages `menu` is false (TOP_ONLY excludes it) and `want` is false too
  (the C sets no TOUCH there), so nothing floats.
- `EmulatorEngine.kt` ~line 1319 `covered = dark || dsMenuScreen.value && FIELD_DARK_TOP != 0` —
  unchanged semantics (the two pages keep `menu` true; the bag loses it exactly as it does today when
  `dsBagTopOnly` works).
- `menuOpen` telemetry (~line 1311) uses raw FIELD_MENU — unrelated to layout, untouched.

**The bag's current exception (to delete entirely):**

- `EmulatorEngine.kt` ~line 479: `@Volatile var dsBagTopOnly` — the 1.2.0/1.2.1 session flag.
- `PokeDaisyActivity.kt` `openDsBag` (~line 603): `engine.dsBagTopOnly = true`.
- `PokeDaisyActivity.kt` `scheduleBagPageWatch` (~lines 678–700): the two-stage watch that clears it
  (§11.5 item 1 of bag-notes.md documents its first-poll clear bug; 1.2.1 "fixed" it and crashed the app —
  that crash is the OTHER thread's: root cause C-side only, blob size vs the PK_NDS_BAG_ADDR gap,
  bag-notes.md §11.6; the Kotlin side was never involved).
- `EmulatorEngine.kt` per-frame reads: `!dsBagTopOnly` in `want` (~line 1334) and in `menu` (~line 1354).
  Removing ONLY these two bag terms leaves every battle term in those expressions byte-identical
  (`dsTouchSuppressed`, `FIELD_TOUCH_BATTLE_MENU`, `dsBattleMenuFloats`, the FADES logic — untouched).

**Cosmetic / adjacent (no behaviour change needed, listed for completeness):**

- `DsTouchWindow.kt` doc comment references the flows — comment only.
- `syncDsStage`'s other consumers (`dsFloats`, `dsPip`, `dsCornerTaken`, `dsKeepStartMenu`, `dsQuickLoads`)
  all key off `chosen` / the computed `layout` and follow automatically once `layout` is right.
  `dsKeepStartMenu = on && chosen.floats` intentionally stays `chosen`-based (the X menu still floats in
  on ONE SCREEN however a menu was left — that is the layout's own design and must not change).

**C side (per-page rules, unchanged by this work except where §5 says):**

- `app/src/main/cpp/nds/pk_nds_field.cpp` `pk_nds_field_state` (gen 4 branch, ~line 1030): a non-battle
  child process sets `FIELD_MENU`, then `topOnlyPage(...) ? PK_NDS_FIELD_TOP_ONLY : FIELD_TOUCH (+TOUCH_ONLY)`.
- `PK_NDS_FIELD_MENU` / `_TOP_ONLY` / `_TOUCH_ONLY` defined in `pk_nds_field.h` (512 / 131072 / 8192),
  mirrored in `MgbaCore.kt` (512 / 131072 / 8192).

---

## §2. What the C already knows per page, and what it can't say today

`PkNdsTouchRules.topOnly[4]` for `PLATINUM_PM` (pk_nds_field.cpp ~lines 503–513): the party
`0x02085715`, the summary `0x02093AE1` (device: the owner's ss8), the PC storage `0x021DEAC1`
(device: ss9) — **one free slot left**. `touchOnly` is empty for PM; HeartGold/SS and the ports have
their own tables (untouched).

Matching is `pageIn` (~line 528): read `[child+0]` (the app man's first word = the copied template's
**init**) and, if the row has a state mask, `[child+0x14]` (procState). **Init-only matching is
ambiguous by construction**, which is exactly why the bag was never taken C-side:

### §2.1 The ROM truth about init collisions (new, this session)

Each menu app's template is a 4-word row `{init, main, exit, overlayId}`; the game copies it verbatim
into the child's ApplicationManager (`ApplicationManager_New`, bag-notes §9 — device-verified for the
bag). Two structural facts fall out of diffing the two ROMs
(the Project PM 0.4.8 ROM vs clean Platinum USA rev 1):

1. **The menu-app template table lives in the ARM9.** Retail at `0x020EA188`, 31 rows of 16 bytes;
   PM at `0x020F26F4`, 26 rows. The row's 4th word = the app's **overlay id** (bag row 4th word 0x54 =
   84 ✓). PM dropped exactly retail rows 0–3 (ov102 diploma, ov91 move reminder, ov99 end credits,
   ov87 PC hall of fame — the co-op hack's cuts) and moved the ov16 row to the end; every other row
   maps 1:1 in order.
2. **Apps share init ADDRESSES because their overlays share load slots.** The row's init is a code
   address; several mutually-exclusive overlays load at the same address (PM: 37 overlays at
   `0x021DEAC0`, 9 at `0x02248FA0`, exactly 2 — ov83 and ov84 — at `0x02249400`). So `[child+0]` alone
   cannot tell which app is up. The **main** word (`[child+4]`) disambiguates: different apps at the
   same slot have different mains.

Which overlay is which app (prett/pokeplatinum's `platinum.us/main.lsf.in`, fetched 2026-11-18 — the
overlay ids line up: ov5 fieldmap ✓, ov84 bag ✓ per bag-notes):

| overlay id | pokeplatinum name | PM row | PM template {init, main, exit, ov} | identity |
|---|---|---|---|---|
| 84 (0x54) | `applications/bag/` | PM row23 | `0x02249401, 0x022495CD, 0x02249761` | the BAG ✓ (device-verified init) |
| 74 (0x4A) | `applications/options_menu.c` | PM row12 | `0x021DEBC1, 0x021DF0E9, 0x021DEE61` | the OPTIONS |
| 71 (0x47) | `applications/trainer_case/` (main.c, card_text.c, badge_chimes.c) | PM row06 | `0x02248FA1, 0x022491E9, 0x02249419` | the TRAINER CARD |
| 19 (0x13) | `pc_boxes` | PM row16 | `0x021DEAC1, 0x021DEB2D, 0x021DEB99` | the PC ✓ (device-verified init) |
| 21 (0x15) | `pokedex` | PM row05 | `0x021DEAC1, 0x021DEB7D, 0x021DEC09` | the Pokédex — shares the PC's init ADDRESS (explains 1.1.1's "the Pokédex came along": it matched the PC's topOnly entry, not the summary's) |
| 80 (0x50) | `town_map` | PM row21 | `0x021DEAC1, 0x021DEB19, 0x021DEB91` | the town map — also rides the PC entry today |
| 86 (0x56) | `hall_of_fame` | PM row00 | `0x02248FA1, 0x022491F5, 0x02249145` | shares the TRAINER CARD's init address — main differs (0x022491F5 vs 0x022491E9) |
| 83 (0x53) | (unnamed `overlay083/*`, loads after poffin case, before bag) | — | — | its first function sits at `0x02249400` → its init address = `0x02249401` = the BAG's. An init-only topOnly entry for the bag would catch this app too; the main word excludes it |

Retail cross-check that nails the options row: the C's own headless comment says retail Platinum's
options child init = `0x021D0D81` — which is exactly retail row16's init, and retail row16's overlay id
is 0x4A = 74 = `options_menu`. Triple-confirmed (C observation + overlay id + LSF name). Same for the
trainer card: retail row10 (ov71) init `0x0223B141`.

So the 1.2.0 commit's reason for the session flag ("its container init is shared with the trainer card
and the map") was half right: the *addresses* collide across slot-sharers, but the trainer card
(`0x02248FA1`) is not the bag's init address (`0x02249401`); the real bag-sharer is the unnamed ov83
app, and the main word separates them cleanly.

---

## §5. The concrete, minimal implementation plan

**(A) C — `app/src/main/cpp/nds/pk_nds_field.cpp` + `pk_nds_field.h`:**

1. `PkNdsTouchApp` gains a `main` word: `{ uint32_t init; uint32_t main; uint32_t states; }`, where
   `main == 0` = match any. `pageIn` additionally requires `a.main == 0 || a.main == read32(child + 4)`.
   Existing rows keep working with `main = 0` (party / summary / PC stay byte-compatible with today's
   matches — no re-verification needed). Update the ~20 initializer sites in `TOUCH_RULES` +
   `ports()` mechanically (all get `0` except the new PM rows).
2. **The bag goes C-side, filling PM's one free topOnly slot:**
   `{ 0x02249401, 0x022495CD, 0 }  // the bag (ov84; init+main = positive; ov83's app at the same
   // slot address has a different main). Covers the companion's route AND the game's own X-menu
   // bag (both put the ov84 app in the child slot: bag-notes §9/§11.3).`
3. **The two side-by-side pages get a new bit.** Add to `PkNdsTouchRules`: `PkNdsTouchApp wideMenu[2]`
   (empty for every other game). For `PLATINUM_PM`:
   - `{ 0x021DEBC1, 0x021DF0E9, 0 }` — the options (ov74)
   - `{ 0x02248FA1, 0x022491E9, 0 }` — the trainer card (ov71; the main word keeps the hall of fame
     (same init address) out)
   In the gen 4 child branch of `pk_nds_field_state` (~line 1035), before the existing ternary:
   `wideMenuPage(...) ? (PK_NDS_FIELD_TOUCH | PK_NDS_FIELD_WIDE_MENU) : ...` — keep TOUCH (it is what
   the page gets today and what the side-by-side layout's tap surface expects), add the marker.
4. `pk_nds_field.h`: `#define PK_NDS_FIELD_WIDE_MENU 262144` (first free bit after TOP_ONLY) with a
   one-line doc: "a menu screen whose controls live on the touch screen beside the game (the options,
   the trainer card): DS LAYOUT shows it side by side even on a floating layout."
5. **Nothing else in the C changes.** `battleTouch` / `gen5BattleTouch` / `battleTouch`-adjacent bits,
   `dsBattleMenuFloats`, `FIELD_TOUCH_BATTLE_MENU`, the wild-hold logic — all untouched. Battles never
   reach `pageIn` (the battle branch is a separate ternary arm).

**(B) Kotlin — glue the bit through:**

6. `MgbaCore.kt`: `const val FIELD_WIDE_MENU = 262144`.
7. `EmulatorEngine.kt`: a new flow next to `dsMenuScreen`:
   `val dsWideMenu = MutableStateFlow(false)` + `wideMenuFrames`, settled in the same block
   (`wideMenu = fieldState and FIELD_WIDE_MENU != 0` — no battle terms involved; add the settle line
   after `menuFrames = settle(dsMenuScreen, ...)`; add the clear in the non-nds branch).
8. `PokeDaisyActivity.kt` `syncDsStage`: replace
   `val layout = if (dsMenuUp && chosen.floats) SIDE_BY_SIDE else chosen`
   with `val layout = if (dsWideMenuUp && chosen.floats) SIDE_BY_SIDE else chosen`.
   `dsWideMenuUp` is collected in the window compose's existing `LaunchedEffect(menu, wideScene)`
   (extend the latch array there; that whole block is menu-layout code, not battle code).
9. Backdrop modal (~line 3919): key the `modal` rect on `dsWideMenu` instead of `menuScreen` so the
   frame matches the actual arrangement for top-only pages.
10. **Delete the bag session machinery:** `EmulatorEngine.dsBagTopOnly` (+ doc), the
    `!dsBagTopOnly` terms in `want` and `menu` (only those two words — every battle term stays),
    `openDsBag`'s flag set, and `scheduleBagPageWatch` + its call. The C row makes the bag top-only
    for ANY route (companion, the game's own X menu) and any future state of the bag task.

**(C) Resulting behaviour table (ONE SCREEN chosen):**

| page | today (1.2.1 intent) | after |
|---|---|---|
| PC / summary / Pokédex | top-only ✓ | unchanged (same C rows) |
| bag | side-by-side unless the buggy flag holds | top-only, C-side, route-independent |
| town map (rides the PC entry) | top-only | unchanged |
| options | side-by-side via the deleted coercion | side-by-side via `FIELD_WIDE_MENU` |
| trainer card | side-by-side via the deleted coercion | side-by-side via `FIELD_WIDE_MENU` |
| every other menu (HG/SS + ports' own rules) | side-by-side via the deleted coercion | follows the chosen layout + that game's own touch/top rules |
| battles | untouched | untouched (the coercion never fired in a battle: `menu` excludes `FIELD_BATTLE`) |

For carts whose touch moments aren't followed (`DsLayout.forGame(false)` → PICTURE IN PICTURE) the
deleted coercion also dies: their menus now show as the chosen layout (PIP) instead of side by side.
That is the owner's stated rule ("everything else should follow the chosen layout"); PM itself is
followed (its code is CPUE, in `FOLLOWED`).

---

## §6. Interplay with the bag-crash thread (no collisions)

- Their fix is C-side only (`pk_nds_call_abi.h` / `pk_nds_call.cpp` / `pk_nds_stub_gen.h`:
  PK_NDS_BAG_ADDR → 0x01FFCD00 + size asserts; bag-notes.md §11.6). Files touched here:
  `pk_nds_field.cpp` / `pk_nds_field.h` / `MgbaCore.kt` / `EmulatorEngine.kt` /
  `PokeDaisyActivity.kt` — disjoint.
- Deleting `scheduleBagPageWatch` / `dsBagTopOnly` removes code their root cause never touched
  (verified: no Android crash record; the kill was inside the emulated DS).
- The C-side bag topOnly row is a passive memory read in the field read — it works whatever the bag
  task's state, so it does not depend on the (currently not working) companion bag flow, and it keeps
  working after their PK_NDS_BAG_ADDR fix lands. Ship order doesn't matter.
- Verification hygiene (their §11.6 note): savestates taken while a 1.2.1 crash was on screen
  (ss0–ss2) hold a derailed CPU + corrupted ITCM and will hang again on load — verify this change
  from a fresh power-cycle / clean save, not a state load.

## §7. One cheap device verification before shipping the two new rows

The options and trainer card rows are ROM-derived (template table + pokeplatinum's LSF names); the
bag's mechanism (template words copied verbatim into the child app man) is device-proven, but the two
new rows deserve the same one-log-line proof the summary/PC got from ss8/ss9. With each page open,
read `fs = [0x021CE4A8]`, `pm = [fs]`, `child = pm[+4]`, then `[child+0]` (expect 0x021DEBC1 options /
0x02248FA1 trainer card) and `[child+4]` (expect 0x021DF0E9 / 0x022491E9). The existing
`bagProcessManager()` read in PokeDaisyActivity.kt is exactly this read — reuse it in a one-off log.
If a device capture disagrees, the row constants change, not the design.
