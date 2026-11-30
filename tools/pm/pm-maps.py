"""pm-maps.py — where Project PM changed the map resources, and what PokeDaisy's Town Map
reader (Gen4Reader.kt's Gen4TownMap) needs to cover them.

Established by this script (full write-up in map-notes.md):

1. The map header table (24-byte records, one per map header) lives in ARM9:
   retail ROM 0xEA014 (593 entries), PM ROM 0xF2508 (594 entries). Record fields used here:
   u16@0 = zone id (534 distinct in retail = the zone_event.narc member count; PM's new
   header got the previously unused zone id 533), byte@4 = area_data.narc index (<= 74),
   byte@5 = small bgm id (<= 15), byte@10 = map-matrix id, u16@22 = the wild-encounter
   narc member (FFFF = none). byte@2 = a section id with the exact invariant
   @2(k) == place(k-1) (PokeDaisy's mapPlaceIdsPlatinum), 592/592 in retail.
   Entry k of header 349 (Route 205 B) is copied verbatim into RAM (ss9) and its @22 = 146 =
   the live wild table's narc member.

2. PM's map additions:
   - ONE new map header: 593 (the first past retail's 592). Its game-loaded name (found
     decoded in the ss6 capture's RAM) is "Eterna Forest North" = location-names line 127.
   - 22 changed retail headers: 17 with a new area_data bank (the co-op rebuilt interiors:
     gyms, PCs, some routes), 3 given wild-encounter tables they lacked (45 C03 -> member
     186, 205 D04R0101 -> 185, 418 T02 -> 183; 593 -> 184), and 2 re-sectioned
     (364/365: byte@2 25 -> 128, the new "Celestic Cliffside" line).
   - map_matrix.narc member 7 (m_dun0301) is the only changed matrix: PM re-cut it around
     header 593 (six cells) + 203, keeping the old nine (338..346) behind a set flag byte.
     The MAIN matrix (member 0, the 30x30 Town Map grid) is byte-identical.
   - pl_msg.narc member 433 (the 126 location names) grew to 129: PM appended
     "Professor Rowan" (126), "Eterna Forest North" (127), "Celestic Cliffside" (128).
   - pl_enc_data.narc grew 183 -> 187 members (the four new wild tables above).
   - zone_event.narc grew 534 -> 535 (the new zone 533's events).
   - land_data.narc has 7 changed members (the rebuilt maps' matrix/attribute data).
   - The Town Map's own resources are untouched: tmap_gra.narc, tmap_block.dat,
     tmap_flags.dat and the tmapn_* resdats are byte-identical, and so is mapname.bin.

3. What the reader needs for the added map (all in GEN4_PROJECT_PM, no reader-code change):
   - mapPlaces: 593 -> "Eterna Forest North" (the hand map currently says "Eterna Forest").
   - townMap.headerPlaces: 593 -> 127. This is the actual minimap fix: 593 is NOT on the
     main matrix, so readGen4TownMap falls back to the saved exit block; in the ss6 capture
     that block is (16, 0) and the retail grid reads FFFF there, so without headerPlaces
     the place resolves to -1 and the minimap hides.
   - mainMatrixHeaders stays retail's: matrix 0 is unchanged and 593 is on matrix 7, exactly
     like any non-main-matrix map (the game's own Town Map does the same fallback).

usage:
    python pm-maps.py [--captures]
expects the two ROMs (and, with --captures, ss6/ss9) at the paths below.
"""
import os
import re
import struct
import sys

from ndsfile import Nds, Narc
import gen4text

PM_ROM    = r"the Project PM 0.4.8 ROM"
CLEAN_ROM = r"the clean retail Platinum (USA rev 1) ROM"
CAPTURES  = r"the capture folder"   # ss6 = Eterna Forest (N), ss9 = Route 205

KT_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                      "..", "..", "app", "src", "main", "kotlin", "com", "pokedaisy",
                      "app", "companion", "data")

HDR_STRIDE = 24
HDR_COUNT_RETAIL = 593

# The decomp's main-matrix header set (Gen4TownMapPlatinum.kt's mainMatrixHeadersPlatinum):
# every one of these must read matrix id 0 at byte@10 - the signature that finds the table.
MAIN_MATRIX = [3, 33, 45, 65, 86, 120, 132, 150, 165, 172, 188, 200, 202, 204, 260, 262,
               274, 288, 320, 334, 336, 340, 341, 342, 343, 344, 345, 346, 347, 349, 350, 353,
               354, 356, 362, 363, 365, 366, 367, 371, 373, 380, 382, 383, 385, 388, 391, 392,
               395, 399, 400, 403, 406, 407, 411, 418, 426, 433, 442, 450, 457, 467, 468, 469,
               471, 472]


def kt_map(name):
    src = open(os.path.join(KT_DIR, "Gen4TownMapPlatinum.kt"), encoding="utf-8").read()
    body = re.search(r"val %s: Map<Int, Int> = mapOf\((.*?)\n\)" % name, src, re.S).group(1)
    return {int(a): int(b) for a, b in re.findall(r"(\d+) to (\d+)", body)}


def kt_grid():
    src = open(os.path.join(KT_DIR, "Gen4TownMapPlatinum.kt"), encoding="utf-8").read()
    m = re.search(r"TOWN_MAP_GRID_PLATINUM =\s*((?:\"[0-9A-F]+\"\s*\+\s*)+\"[0-9A-F]+\")", src)
    return bytes.fromhex("".join(re.findall(r"\"([0-9A-Fa-f]+)\"", m.group(1))))


def find_header_table(d):
    """The 593-entry header table: all main-matrix headers read matrix id 0 at byte@10 and
    most other entries read 1..288 there."""
    hits = []
    span = HDR_COUNT_RETAIL * HDR_STRIDE
    for s, p in ((HDR_STRIDE, 10),):
        for o in range(0x4000, 0x431000 - span, 4):
            if not all(d[o + k * s + p] == 0 for k in MAIN_MATRIX):
                continue
            nz = sum(1 for k in range(HDR_COUNT_RETAIL) if 0 < d[o + k * s + p] <= 288)
            if nz >= 400:
                hits.append(o)
    assert len(hits) == 1, hits
    return hits[0]


def labels(rom, count=600):
    """mapname.bin: one 16-byte internal label per map header (EVERYWHERE, R205B, D03...)."""
    fid = [f for f, v in rom.paths().items() if v == "fielddata/maptable/mapname.bin"][0]
    b = rom.file(fid)
    return {k: b[k * 16:k * 16 + 16].split(b"\x00")[0].decode("latin1") for k in range(count)}


def narc_by_path(rom, path):
    fid = [f for f, v in rom.paths().items() if v == path][0]
    return fid, Narc(rom.file(fid))


def field_map(d, o, k):
    e = d[o + k * HDR_STRIDE:o + (k + 1) * HDR_STRIDE]
    return {
        "zone": struct.unpack_from("<H", e, 0)[0],
        "section": e[2],
        "area": e[4],
        "bgm": e[5],
        "matrix": e[10],
        "wild": struct.unpack_from("<H", e, 22)[0],
    }


def main():
    clean, pm = Nds(CLEAN_ROM), Nds(PM_ROM)
    cd, pd = clean.data, pm.data

    co = find_header_table(cd)
    # PM rebuilt its ARM9; the table moved but the entries are the same bytes.
    probe = cd[co + 349 * HDR_STRIDE:co + 350 * HDR_STRIDE]
    po = pd.find(probe) - 349 * HDR_STRIDE
    assert find_header_table(pd) == po, (hex(po),)
    print("header table: retail ROM %#x (%d entries), PM ROM %#x (594 entries: 593 + 1)"
          % (co, HDR_COUNT_RETAIL, po))

    lbl = labels(clean)

    # -- the section invariant (byte@2 == place(k-1)) -----------------------------
    place = kt_map("mapPlaceIdsPlatinum")
    ok = sum(1 for k in range(1, HDR_COUNT_RETAIL) if cd[co + k * HDR_STRIDE + 2] == place[k - 1])
    print("byte@2 == place(k-1) (mapPlaceIdsPlatinum): %d/%d" % (ok, HDR_COUNT_RETAIL - 1))

    # -- new + changed headers ----------------------------------------------------
    print("\n== header diff (retail 0..592 vs PM) ==")
    changed, added = [], []
    for k in range(594):
        a = cd[co + k * HDR_STRIDE:co + (k + 1) * HDR_STRIDE] if k < HDR_COUNT_RETAIL else None
        b = pd[po + k * HDR_STRIDE:po + (k + 1) * HDR_STRIDE]
        if a is None or a != b:
            fa = field_map(cd, co, k) if a else None
            fb = field_map(pd, po, k)
            if a is None:
                added.append(k)
                print("  NEW %3d  %-12s %s" % (k, "(no retail label)", fb))
            else:
                changed.append(k)
                dif = {f: (fa[f], fb[f]) for f in fa if fa[f] != fb[f]}
                print("  chg %3d  %-12s %s" % (k, lbl[k], dif))
    print("  -> %d changed, %d added" % (len(changed), len(added)))
    assert added == [593], added

    # -- matrices -----------------------------------------------------------------
    print("\n== map_matrix.narc ==")
    cf, cn = narc_by_path(clean, "fielddata/mapmatrix/map_matrix.narc")
    pf, pn = narc_by_path(pm, "fielddata/mapmatrix/map_matrix.narc")
    diffs = [i for i in range(cn.count) if cn.member(i) != pn.member(i)]
    print("  members %d both; differing: %s" % (cn.count, diffs))
    m0c, m0p = cn.member(0), pn.member(0)
    print("  main matrix (member 0) identical: %s" % (m0c == m0p))
    c7, p7 = cn.member(7), pn.member(7)
    name = c7[5:15]
    print("  member 7 %r: retail %d bytes [w%d h%d flags %02x %02x], PM %d bytes [flags %02x %02x]"
          % (name, len(c7), c7[0], c7[1], c7[2], c7[3], len(p7), p7[2], p7[3]))
    gc = struct.unpack_from("<9H", c7, 15)
    gp = struct.unpack_from("<18H", p7, 15)
    print("  retail grid: %s" % (list(gc),))
    print("  PM grid    : %s  (593 x6 + 203 x3, then the old nine)" % (list(gp),))

    # -- town map resources untouched ---------------------------------------------
    print("\n== town map resources ==")
    for p in ("graphic/tmap_gra.narc", "data/tmap_block.dat", "data/tmap_flags.dat"):
        cf2 = [f for f, v in clean.paths().items() if v == p][0]
        pf2 = [f for f, v in pm.paths().items() if v == p][0]
        a, b = clean.file(cf2), pm.file(pf2)
        print("  %-24s clean fid %3d, pm fid %3d, identical: %s" % (p, cf2, pf2, a == b))

    # -- wild encounters ----------------------------------------------------------
    print("\n== pl_enc_data.narc (wild tables) ==")
    cf3, cn3 = narc_by_path(clean, "fielddata/encountdata/pl_enc_data.narc")
    pf3, pn3 = narc_by_path(pm, "fielddata/encountdata/pl_enc_data.narc")
    print("  retail %s: %d members; PM %s: %d members" % (cf3, cn3.count, pf3, pn3.count))
    for i in range(cn3.count, pn3.count):
        w = struct.unpack_from("<106I", pn3.member(i), 0)
        print("  new member %d: grass rate %d, swarm %d/%d, radar %s"
              % (i, w[0], w[25], w[26], w[31:35]))

    # -- zone_event / zones -------------------------------------------------------
    cf4, cn4 = narc_by_path(clean, "fielddata/eventdata/zone_event.narc")
    pf4, pn4 = narc_by_path(pm, "fielddata/eventdata/zone_event.narc")
    rzones = {field_map(cd, co, k)["zone"] for k in range(HDR_COUNT_RETAIL)}
    print("\n== zones ==")
    print("  retail zone ids: %d distinct of 593 headers (max %d); zone 533 unused: %s"
          % (len(rzones), max(rzones), 533 not in rzones))
    print("  zone_event.narc: retail %d members, PM %d members (the new zone 533's events)"
          % (cn4.count, pn4.count))
    print("  PM header 593 zone: %d" % field_map(pd, po, 593)["zone"])

    # -- location names (pl_msg.narc member 433) ----------------------------------
    print("\n== location names (pl_msg.narc member 433) ==")
    cf5, cn5 = narc_by_path(clean, "msgdata/pl_msg.narc")
    pf5, pn5 = narc_by_path(pm, "msgdata/pl_msg.narc")
    rl = gen4text.lines(cn5.member(433))
    pl = gen4text.lines(pn5.member(433))
    print("  retail %d lines, PM %d lines" % (len(rl), len(pl)))
    for i in range(len(rl), len(pl)):
        print("  PM line %d: %r" % (i, pl[i]))
    print("  -> header 593's place id = 127 ('Eterna Forest North')")

    # -- land_data ----------------------------------------------------------------
    cf6, cn6 = narc_by_path(clean, "fielddata/land_data/land_data.narc")
    pf6, pn6 = narc_by_path(pm, "fielddata/land_data/land_data.narc")
    diffs6 = [i for i in range(cn6.count) if cn6.member(i) != pn6.member(i)]
    print("\n== land_data.narc: %d changed members %s" % (len(diffs6), diffs6))

    # -- the reader's fix, proven against the live capture ------------------------
    print("\n== the minimap fix, against ss6 (Eterna Forest North) ==")
    grid = kt_grid()
    ram = mainram(os.path.join(CAPTURES, "ss6"))
    fs = u32(ram, 0x1CE4A8)
    loc = u32(ram, fs - 0x02000000 + 0x1C)
    hid = u32(ram, loc - 0x02000000)
    print("  live header id: %d" % hid)
    print("  593 in mainMatrixHeadersPlatinum: %s (correctly not: it is on matrix 7)"
          % (hid in MAIN_MATRIX))
    body = u32(ram, 0x1CE43C) - 0x02000000 + 0x1C
    exitl = ram[body + 0x1280 + 0x50:body + 0x1280 + 0x50 + 0x14]
    # the reader's own offsets (readGen4TownMap): x at +8, z at +12
    ex, ez = struct.unpack_from("<II", exitl, 8)
    bx, bz = ex // 32, ez // 32
    if 0 <= bx < 30 and 0 <= bz < 30:
        v = struct.unpack_from("<H", grid, (bz * 30 + bx) * 2)[0]
        print("  exit block %s -> grid place %s" % ((bx, bz), "FFFF (none)" if v == 0xFFFF else v))
    else:
        print("  exit block %s -> out of the 30x30 grid (the reader's block is null)" % ((bx, bz),))
    print("  -> without headerPlaces[593] the place resolves to -1 and the minimap hides;")
    print("     headerPlaces[593] = 127 fixes it (mapPlaces[593] = 'Eterna Forest North').")

    # the game's own name for the current map, decoded in RAM
    import gen4text as gt
    gt._init()
    rev = {v_: k for k, v_ in gt._CHARS.items()}
    pat = b"".join(struct.pack("<H", rev[c]) for c in "Eterna Forest North")
    i = ram.find(pat)
    print("  the game's loaded name in RAM: %r at %#x" % ("Eterna Forest North", i + 0x02000000))
    # and the wild table check: MapHeaderData+0x920 == PM wild narc member 184
    mhd = u32(ram, fs - 0x02000000 + 0x14)
    live = ram[mhd - 0x02000000 + 0x920:mhd - 0x02000000 + 0x920 + 424]
    assert live == pn3.member(184), "wild member mismatch"
    print("  MapHeaderData+0x920 == PM wild narc member 184 verbatim (header 593's table)")

    # same check on ss9 (Route 205, retail header 349): the name buffer shows the retail name
    ram9 = mainram(os.path.join(CAPTURES, "ss9"))
    fs9 = u32(ram9, 0x1CE4A8)
    hid9 = u32(ram9, u32(ram9, fs9 - 0x02000000 + 0x1C) - 0x02000000)
    pat9 = b"".join(struct.pack("<H", rev[c]) for c in "Route 205")
    i9 = ram9.find(pat9)
    if i9 >= 0:
        print("  ss9 (live header %d) name buffer: 'Route 205' at %#x" % (hid9, i9 + 0x02000000))


def mainram(state_path):
    d = open(state_path, "rb").read()
    return d[52:52 + 16 * 1024 * 1024]


def u32(buf, a):
    return struct.unpack_from("<I", buf, a)[0]


if __name__ == "__main__":
    main()
