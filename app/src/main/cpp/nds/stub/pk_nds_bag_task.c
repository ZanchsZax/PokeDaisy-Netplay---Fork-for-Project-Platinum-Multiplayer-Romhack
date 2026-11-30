// The DS bag, the game's own START-MENU way (tools/pm/bag-notes.md §9), for pk_nds_call.cpp: one field task
// created by a BAG job's ops and run every frame from FieldTask_Run (the game runs the field's tasks unconditionally,
// in menus and battles too, so ours needs no per-state glue). First call: init the ItemUseContext - a 28-byte block
// on HEAP_ID_FIELD2 the game never frees, kept in the env across opens - point the bagCursor at the pocket AND the
// item (FieldBagCursor: scroll[8], index[8], pocket u16 +0x10) and open the bag the way the start menu's BAG item
// does: FieldSystem_OpenBag as a child of the field map. Then wait for the bag's whole app chain to be gone and
// restart the field map with FieldSystem_StartFieldMap, as the game's own menu task does. Last step, the start
// menu's own REINIT dance: once the field map runs again (parent != 0 and runningFieldMap set), fade the screens
// back in with FieldMap_FadeScreen(FADE_TYPE_BRIGHTNESS_IN) - the bag's backdrop dim would hold forever otherwise
// (device-verified: the field ran under a stuck dim). ExecScreenFade runs in the DS main loop every frame, so the
// fade completes by itself; the task then returns TRUE and the game's task machinery frees it.
//
// Guarded against the game moving under it in the frame between the job and the run: it bails (silently, the task
// ends) with no ItemUseContext, a child app already up (a battle, another menu - OpenBag's assert would fault) or no
// field map running.
//
// Built by scripts/gen_nds_stub.py like the hook (clang, armv5te, ARM mode, nothing to relocate): copied into the
// spare ITCM at PK_NDS_BAG_CODE_ADDR, its arguments in a PkNdsBag the host writes at PK_NDS_BAG_ADDR.

typedef unsigned int u32;
typedef unsigned short u16;
typedef unsigned char u8;

#include "../pk_nds_call_abi.h"

typedef u32 (*Fn)(u32, u32);
// FieldMap_FadeScreen is NOT a FieldSystem method: its only argument is a u8 direction in r0.
// Passing (fs, direction) hits PM's returning assertion and leaves master brightness at 0x8010.
typedef void (*FadeScreenFn)(u8);

// FieldSystem 0x021CE4A8: [fs] = the process manager { parent, child, pause, kill } - the field map is up while the
// first word reads and the bag chain gone when both are 0; +0x68 = runningFieldMap. 0x98 = bagCursor: +0..7 scroll,
// +8..15 index (one byte per pocket), +0x10 pocket (u16). All verified against retail Platinum's field_system.h and
// the healthy PM captures.
#define FS_PTR 0x021CE4A8u
#define FADE_TYPE_BRIGHTNESS_OUT 0u
#define FADE_TYPE_BRIGHTNESS_IN  1u
#define FADE_FRAMES 14u  // StartScreenFade = 6 steps at speed 1 + margin

__attribute__((section(".text.entry"))) u32 pk_nds_bag_task(u32 task)
{
    volatile PkNdsBag* b = (volatile PkNdsBag*) PK_NDS_BAG_ADDR;
    u32 fs = *(volatile u32*) FS_PTR;
    volatile u32* pm = (volatile u32*) *(volatile u32*) fs;

    if (b->phase == 0) {
        if (!b->ctx || pm[1] != 0 || pm[0] == 0) {
            b->phase = 5;
            return 1;
        }
        ((Fn) b->itemUseContextInit)(fs, b->ctx);
        u32 cursor = *(volatile u32*)(fs + 0x98);
        if (cursor) {
            *(volatile u16*)(cursor + 0x10) = b->pocket;
            // The host's item = the 1-based cursor position over the bag's own list (a phantom empty first row);
            // zero the pocket's scroll so that row is visible (the bag re-clamps the pair itself).
            if (b->pocket < 8) {
                *(volatile u8*)(cursor + b->pocket) = 0;
                *(volatile u8*)(cursor + 8 + b->pocket) = b->item;
            }
        }
        // Match StartMenu_SelectBag's fade-out, then wait before starting the bag child.
        ((FadeScreenFn) b->fadeScreen)(FADE_TYPE_BRIGHTNESS_OUT);
        b->seq = FADE_FRAMES;
        b->phase = 1;
        return 0;
    }

    // Phase 1: the fade-out finishes, then open the bag. Phase 2: the bag up (field map exited, bag's chain running)
    // until the whole chain is gone, then restart the field map. If the field map is already running again (the bag
    // never actually opened, or something else restarted it), skip straight to the fade-in. Phase 3: wait for the
    // field map to run (60-frame bail), then the start menu's own REINIT fade-in. Phases 4+ end the task.
    if (b->phase == 1) {
        if (b->seq && --b->seq) return 0;
        b->bagCtx = ((Fn) b->openBag)(fs, b->ctx);
        b->seq = 60;
        b->phase = 2;
        return 0;
    }
    if (b->phase == 2) {
        if (pm[0] == 0 && pm[1] == 0) {
            ((Fn) b->startFieldMap)(fs, 0);
            b->phase = 3;
            return 0;
        }
        if (pm[0] != 0 && *(volatile u8*)(fs + 0x68) != 0) {
            b->phase = 3;
            return 0;
        }
        return 0;
    }
    if (b->phase == 3) {
        if (pm[0] != 0 && *(volatile u8*)(fs + 0x68) != 0) {
            ((FadeScreenFn) b->fadeScreen)(FADE_TYPE_BRIGHTNESS_IN);
            b->seq = FADE_FRAMES;
            b->phase = 4;
            return 0;
        }
        if (b->seq && !--b->seq) b->phase = 5;  // the field map never came back
        return 0;
    }
    if (b->phase == 4) {
        if (b->seq && --b->seq) return 0;
        b->phase = 5;
        return 1;
    }
    return 1;
}
