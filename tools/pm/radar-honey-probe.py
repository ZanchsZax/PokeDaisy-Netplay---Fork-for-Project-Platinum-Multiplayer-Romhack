#!/usr/bin/env python
"""radar-honey-probe.py — proves the two WILD-panel leftovers against the ROMs and captures.

Established by this probe (full write-up in radar-notes.md):

1. POKÉ RADAR: the entry's w31..w34 carry the 4 radar species only; the LEVELS and
   WEIGHTS are derived: the species are planted onto the runtime grass slots
   4/5/10/11, inheriting those slots' single levels and the slot-draw weights
   10/10/1/1 -> 22% total. Route 205 (N): slots 4,5 = lv 14, slots 10,11 = lv 15
   => "Yanma 14-15 at 22%", exactly what the sheet (and the game's own display) shows.

2. HONEY TREES: they are NOT in the map's wild entry. They live in NARC
   arc/encdata_ex.narc (narc index 106; NitroFS file 141 clean / 148 PM), members
   2/3/4 = group A/B/C tables of 6 species each, drawn with slot rates 40/20/20/10/5/5
   (species locked at slather time; level 5..15 rolled at encounter). The map->tree
   mapping is the compiled 21-entry sHoneyTreeMapHeaderIDs array in overlay 5.

3. Gotcha that hides both: NARC FAT (start,end) pairs are relative to the GMIF
   *data* (= GMIF magic + 8). An 8-byte-early parse makes every member start with
   2 "garbage" words that actually belong to the previous member's shifted data.

usage: python radar-honey-probe.py
expects the two ROMs and the captures at the paths in ROMS/CAPTURES below.
"""
import struct, sys, os
from ndsfile import Nds, Narc

PM_ROM    = r"the Project PM 0.4.8 ROM"
CLEAN_ROM = r"the clean retail Platinum (USA rev 1) ROM"
CAPTURES  = r"the capture folder"   # ss6 = Eterna Forest (N), ss7 = Route 205 (N)

# --- helpers ---------------------------------------------------------------

def mainram(state_path):
    """a melonDS/PokeDaisy save state's MainRAM: bytes 52 .. 52+16MiB are 0x02000000-based"""
    d = open(state_path, "rb").read()
    return d[52:52 + 16 * 1024 * 1024]

def u32(buf, a): return struct.unpack_from("<I", buf, a)[0]

def live_wild_table(ram):
    """ProjectPM.readWildTable's chain: sFieldSystem 0x021CE4A8 -> *(fs+0x14) -> +0x920, 424 bytes."""
    fs = u32(ram, 0x1CE4A8)
    assert 0x02000000 <= fs < 0x02400000, "no live FieldSystem"
    mhd = u32(ram, fs - 0x02000000 + 0x14)
    loc = mhd - 0x02000000
    return ram[loc + 0x920: loc + 0x920 + 424], loc

def fnt_paths(nds):
    """file id -> nitro path, by walking this ROM's FNT.

    Layout (DPPt): main table of {u32 listOffset, u16 firstFileId, u16 parentDirId}
    entries, then the dir entry lists. Dir ids are 0xF000 + main-table index (the root
    is entry 0 / id 0xF000). A dir's list = {kindLen u8 (kind = >>5, dir if != 0),
    name, [u16 childDirId if dir]}, and its k-th file gets id firstFileId + k."""
    fnt = struct.unpack_from("<I", nds.data, 0x40)[0]
    fsz = struct.unpack_from("<I", nds.data, 0x44)[0]
    d = nds.data[fnt:fnt + fsz]
    n_dirs = struct.unpack_from("<I", d, 0)[0] // 8
    ents = [struct.unpack_from("<IHH", d, i * 8) for i in range(n_dirs)]
    paths = {}
    def parse_list(off):
        out, pos = [], off
        while pos < fsz:
            kl = d[pos]; pos += 1
            kind, nl = kl >> 5, kl & 0x1F
            if kind == 0 and nl == 0: break
            name = d[pos:pos + nl]; pos += nl
            did = struct.unpack_from("<H", d, pos)[0] if kind else None
            if kind: pos += 2
            out.append((kind, name, did))
        return out
    def walk(idx, prefix):
        off, ff, _parent = ents[idx]
        files = 0
        for kind, name, did in parse_list(off):
            nm = prefix + name.decode("latin1")
            if kind:
                files += walk(did - 0xF000, nm + "/")
            else:
                paths[ff + files] = nm
                files += 1
        return files
    walk(0, "")
    return paths

def find_by_path(nds, path):
    for fid, p in fnt_paths(nds).items():
        if p == path:
            return fid, Narc(nds.file(fid))
    raise SystemExit("%s not found" % path)

GRASS_SLOT_WEIGHTS = [20, 20, 10, 10, 10, 10, 5, 5, 4, 4, 1, 1]   # GetGroundEncounterSlot
RADAR_SLOTS        = [4, 5, 10, 11]                               # TryGenerateGrassEncounter_WithRadar
HONEY_SLOT_RATES   = [40, 20, 20, 10, 5, 5]                       # GetTreeEncounterSlot
HONEY_TREE_MAPS    = [347, 349, 350, 353, 354, 356, 362, 363, 366, 367, 371, 373,
                      380, 382, 388, 392, 395, 200, 202, 204, 256]  # sHoneyTreeMapHeaderIDs (ov5)
HONEY_TREE_NAMES   = ["R205 South", "R205 North", "R206", "R207", "R208", "R209", "R210 S", "R210 N",
                      "R211 East", "R212 North", "R212 South", "R213", "R214", "R215", "R218", "R221",
                      "R222", "Valley Windworks", "Eterna Forest out", "Fuego Ironworks", "Floaroma Meadow"]
SPECIES = {193: "YANMA", 412: "BURMY", 415: "COMBEE", 167: "SPINARAK", 420: "CHERUBI",
           216: "TEDDIURSA", 190: "AIPOM", 446: "MUNCHLAX", 127: "PINSIR", 214: "HERACROSS",
           265: "WURMPLE", 290: "NINCADA", 400: "BIBAREL", 79: "SLOWPOKE", 183: "MARILL",
           37: "VULPIX", 453: "CROAGUNK", 313: "PLUSLE", 314: "MINUN", 270: "LOTAD",
           399: "BIDOOF", 406: "BUDEW", 287: "SLAKOTH"}

def dec_words(member): return struct.unpack_from("<%dI" % (len(member)//4), member)

# --- the probe -------------------------------------------------------------

def main():
    pm, clean = Nds(PM_ROM), Nds(CLEAN_ROM)
    pm_wild_fid, pm_wild = find_by_path(pm, "fielddata/encountdata/pl_enc_data.narc")
    cl_wild_fid, cl_wild = find_by_path(clean, "fielddata/encountdata/pl_enc_data.narc")
    print("wild narc  : clean file %d (%d members), PM file %d (%d members)" %
          (cl_wild_fid, cl_wild.count, pm_wild_fid, pm_wild.count))
    pm_ex_fid, pm_ex = find_by_path(pm, "arc/encdata_ex.narc")
    cl_ex_fid, cl_ex = find_by_path(clean, "arc/encdata_ex.narc")
    print("encdata_ex : clean file %d, PM file %d (12 members)\n" % (cl_ex_fid, pm_ex_fid))

    # ---- 1. the radar: verify against the live captures -------------------
    print("== 1. POKÉ RADAR (levels/weights are DERIVED, not stored)")
    for ss, label in (("ss6", "Eterna Forest (N)"), ("ss7", "Route 205 (N)")):
        ram = mainram(os.path.join(CAPTURES, ss))
        table, loc = live_wild_table(ram)
        hits = [i for i in range(pm_wild.count) if pm_wild.member(i) == table]
        assert len(hits) == 1, "live table not byte-identical to a narc member"
        w = dec_words(table)
        mid = hits[0]
        print("  %s: MapHeaderData+0x920 (%#x) == PM wild narc member %d, verbatim" % (ss, loc + 0x920, mid))
        grass = [(w[1 + i*2] & 0xFF, w[2 + i*2]) for i in range(12)]
        radar = w[31:35]
        print("    grass rate %d | radar species %s" % (w[0], [SPECIES.get(s, s) for s in radar]))
        for k, slot in enumerate(RADAR_SLOTS):
            print("      radar[%d] %s rides grass slot %d: level %d, weight %d%%" %
                  (k, SPECIES.get(radar[k], radar[k]), slot, grass[slot][0], GRASS_SLOT_WEIGHTS[slot]))
        tot = sum(GRASS_SLOT_WEIGHTS[s] for s in RADAR_SLOTS)
        lv = sorted({grass[s][0] for s in RADAR_SLOTS})
        names = [SPECIES.get(s, str(s)) for s in radar]
        shown = names[0] if len(set(names)) == 1 else "+".join(sorted(set(names)))
        print("    => the radar list: %s %s at %d%%" % (shown, "-".join(map(str, (lv[0], lv[-1]))), tot))
    print("  (Route 205 (N): slots 4,5 = lv14, slots 10,11 = lv15 -> 'Yanma 14-15 at 22%';\n"
          "   the sheet's 11%% rows are the same slots with 2 radar species, 10+1 each)\n")

    # ---- 2. honey trees ---------------------------------------------------
    print("== 2. HONEY TREES (arc/encdata_ex.narc, members 2/3/4 = groups A/B/C)")
    for label, narc in (("clean", cl_ex), ("pm", pm_ex)):
        for t in (2, 3, 4):
            v = dec_words(narc.member(t))
            print("  %-5s group %s: %s" % (label, "ABC"[t-2], [SPECIES.get(s, s) for s in v]))
    pm_groups = [dec_words(pm_ex.member(t)) for t in (2, 3, 4)]
    observed = {"BURMY", "COMBEE", "CHERUBI", "SPINARAK", "TEDDIURSA", "AIPOM", "MUNCHLAX", "PINSIR", "HERACROSS"}
    pool = set()
    for g in pm_groups:
        pool |= {SPECIES.get(s, s) for s in g}
    assert pool == observed, "PM honey pool != the observed Route 205 list"
    print("  PM pool union == the 9 species observed on Route 205's trees\n")

    # per-tree per-species odds (groupChance x slotRate, summed over slots)
    def odds(groups, munchlax_tree):
        # group rolls: normal tree: 10% none / 20% B / 70% A ; munchlax tree: 1% C / 9% none / 20% A / 70% B
        chances = [0.70, 0.20, 0.0] if not munchlax_tree else [0.20, 0.70, 0.01]
        out = {}
        for gi, ch in enumerate(chances):
            for si, sp in enumerate(groups[gi]):
                out[sp] = out.get(sp, 0.0) + ch * HONEY_SLOT_RATES[si]   # slot rates are already %
        return {SPECIES.get(s, s): round(p, 2) for s, p in sorted(out.items(), key=lambda kv: -kv[1])}
    print("  per-species odds on a PM tree (normal tree | Munchlax tree):")
    a, b = odds(pm_groups, False), odds(pm_groups, True)
    for sp in sorted(set(a) | set(b)):
        print("    %-10s %6.2f%% | %6.2f%%" % (sp, a.get(sp, 0), b.get(sp, 0)))
    print("  (a normal tree's Munchlax = group B slot 3: 20% x 10% = 2% on this hack)")

    # ---- 3. map -> tree mapping (compiled sHoneyTreeMapHeaderIDs in ov5) ---
    print("\n== 3. map header -> honey tree id (21 trees, compiled array in overlay 5 = file 5 in both ROMs)")
    pat = b"".join(struct.pack("<I", w) for w in HONEY_TREE_MAPS)
    for label, nds in (("clean", clean), ("pm", pm)):
        ov5 = nds.file(5)
        i = ov5.find(pat)
        print("  %s: ov5+0x%X" % (label, i))
    print("  tree id = index in [", ", ".join(map(str, HONEY_TREE_MAPS)), "]")
    for t, (h, nm) in enumerate(zip(HONEY_TREE_MAPS, HONEY_TREE_NAMES)):
        print("    tree %2d = header %3d  %s" % (t, h, nm))
    # the clean narc's member 0 also literally carries header 349:
    print("  (encdata_ex member 0 = a lone u32: %d)" % dec_words(cl_ex.member(0))[0])

    # ---- 4. Munchlax trees for this save (TID/SID from PROJECT_PM.md §3.1) --
    print("\n== 4. this save's Munchlax trees (IsMunchlaxTree: the trainer id u32's 4 bytes %% 21, de-duplicated by +1 wrap)")
    tid, sid = 0x9581, 0x50D2
    ident = (tid | (sid << 16)) & 0xFFFFFFFF
    b = [(ident >> 24) & 0xFF, (ident >> 16) & 0xFF, (ident >> 8) & 0xFF, ident & 0xFF]
    b = [x % 21 for x in b]
    for i in range(1, 4):
        for j in range(i):
            if b[j] == b[i]:
                b[i] = (b[i] + 1) % 21
    print("  TID %04X / SID %04X -> trees %s = %s" %
          (tid, sid, b, [HONEY_TREE_NAMES[t] for t in b]))

    # ---- 5. the full word map of a wild entry, for the record -------------
    print("\n== 5. the 106-word wild entry (member %d = Route 205 (N)) fully decoded" % 146)
    w = dec_words(pm_wild.member(146))
    print("  w0 grass rate %d" % w[0])
    for i in range(12):
        print("  grass slot %2d: level %2d, species %3d (%s), %d%%" %
              (i, w[1+i*2] & 0xFF, w[2+i*2], SPECIES.get(w[2+i*2], "?"), GRASS_SLOT_WEIGHTS[i]))
    print("  w25/26 swarm %s | w27/28 day %s | w29/30 night %s (species ints -> slots 2,3)" %
          (w[25:27], w[27:29], w[29:31]))
    print("  w31..34 radar %s (species ints -> slots 4,5,10,11)" % (w[31:35],))
    print("  w35..39 form encounter rates %s | w40 unown table id %d" % (w[35:40], w[40]))
    print("  w41..50 dual-slot GBA pairs (species ints, ruby/saph/em/fr/lg -> slots 2,3):", w[41:51])
    print("  w51 surf rate %d | w52..61 surf (min<<8|max, species):" % w[51],
          [((w[52+i*2] >> 8) & 0xFF, w[52+i*2] & 0xFF, w[53+i*2]) for i in range(5)])
    print("  w62..72 unused | w73/84/95 old/good/super rod bite rates %d/%d/%d" % (w[73], w[84], w[95]))
    for name, base in (("old", 74), ("good", 85), ("super", 96)):
        print("    %-5s rod:" % name, [((w[base+i*2] >> 8) & 0xFF, w[base+i*2] & 0xFF, w[base+1+i*2]) for i in range(5)])

if __name__ == "__main__":
    main()
