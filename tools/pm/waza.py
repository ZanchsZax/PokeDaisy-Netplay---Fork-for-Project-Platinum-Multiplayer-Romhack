"""Reads a Pokemon DPPt ROM's move-data table: (category, power, type, accuracy, pp, effectChance,
target, priority) per move id.

The table lives in the ROM's file 445 — a plain (uncompressed) NARC whose member 0 starts at
member offset 0xEEE, entries 16 bytes: [cat][pow][type][acc][pp][chance][tgt u16][prio][flags...].
Member 0 = move 0 (the "None" entry), member k = move k. Verified against moves 1-17's known stats
and the on-device target-panel rings (docs/PROJECT_PM.md §3.2).

usage: python waza.py <rom.nds> [moveId ...]   (no ids = the interesting ones)
"""
import struct, sys

FILE_ID = 445        # the bundle NARC holding the move data (the CLEAN rom's id; PM's ids moved)
PM_BASE = 0x3ABBCF6  # PM 0.4.8: move 0's entry at this absolute file offset (content-verified)
MEMBER_BASE = 0xEEE  # member 0's data starts here inside the clean ROM's NARC file
STRIDE = 16
TGT_OFF = 6          # the target u16 within an entry

def moves(path, ids=None, pm=False):
    with open(path, 'rb') as f:
        if pm:
            f.seek(PM_BASE)
            table = f.read(470 * STRIDE)
        else:
            fat_off, fat_size = struct.unpack_from('<II', f.read(0x4000), 0x48)
            f.seek(fat_off)
            s0, e0 = struct.unpack_from('<II', f.read(fat_size), FILE_ID * 8)
            f.seek(s0 + MEMBER_BASE)
            table = f.read((e0 - s0) - MEMBER_BASE)
    n = len(table) // STRIDE
    for k in (ids if ids else range(n)):
        if not 0 <= k < n: continue
        e = table[k*STRIDE:(k+1)*STRIDE]
        yield k, dict(cat=e[0], pow=e[1], type=e[2], acc=e[3], pp=e[4],
                      chance=e[5], tgt=e[6] | (e[7] << 8), prio=e[8])

if __name__ == '__main__':
    rom = sys.argv[1]
    ids = [int(x) for x in sys.argv[2:]] or [73, 75, 174, 182, 270, 86, 89, 1, 2, 3]
    pm = 'ProjectPM' in rom or 'PM' in rom
    for k, m in moves(rom, ids, pm=pm):
        print('%3d cat=%d pow=%3d type=%02d acc=%3d pp=%2d ch=%02x tgt=%04x prio=%d' %
              (k, m['cat'], m['pow'], m['type'], m['acc'], m['pp'], m['chance'], m['tgt'], m['prio']))
