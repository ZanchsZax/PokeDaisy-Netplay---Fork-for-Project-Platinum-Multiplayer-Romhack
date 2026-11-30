#!/usr/bin/env python3
"""calls.py - map a romhack build's ARM9 / overlay functions against clean Platinum (USA rev 1)
by byte-pattern search (python port of tools/pm/MapRom.java, built on ndsfile.py).

usage:
    python calls.py <clean.nds> <pm.nds> [name ...]
    (no names = the whole PK_NDS_CALL table, CallFns in pk_nds_call.cpp)

For each retail function: take the first bytes at its (Thumb-cleared) address from the clean
ROM, search every code region of the PM ROM (ARM9 + overlays, decompressed if LZ77), and report
the hit addresses. Multi-hit and no-match lines are exactly what they say: a 24-byte pattern that
matches several places, or code that changed in the hack.

Results against PM 0.4.8 (2026-11-14, details in call-notes.md): every shipped PLATINUM_PM address
confirmed; scriptContextCreateAndStart's pattern is dead (code changed) - it was mapped
structurally to 0x020414DC by walking BL callers of PM's id-resolver (0x02041544, which matches
retail 0x0203EB20's first 24 bytes uniquely); fieldMapMain 0x021DED6D is confirmed by PM's ov5
Application template triple, not by its (co-op-modified) bytes.

API (for other tools):
    rom = Rom(path)                # code regions: rom.arm9 + rom.ov[n]
    rom.read(addr, n) / rom.find(pattern)
    pattern_hits(clean_rom, pm_rom, addr, length=24)
    bl_callers(rom, 'arm9')        # Thumb BL target -> [call sites], for structural hunts
"""
import struct
import sys
import os

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from ndsfile import Nds  # noqa: E402

# pk_nds_call.cpp's PLATINUM table (US rev 1, pret/pokeplatinum's xMAP; Thumb, bit 0 set) plus
# the hook point. fieldMapMain lives in ov5; everything else is ARM9.
FN_ADDRS = {
    "scriptManagerSet": 0x0203E881,
    "fieldTaskGetEnv": 0x02050A65,
    "scriptContextCreateAndStart": 0x0203EAB9,
    "scriptContextJump": 0x0203E819,
    "stringTemplateNew": 0x0200B369,
    "stringInit": 0x02023791,
    "scriptManagerGetMemberPtr": 0x0203EF61,
    "fieldMovesSetUsableMoves": 0x02070729,
    "fieldMovesCheckFly": 0x02070951,
    "checkFlyLocationUnlocked": 0x0203A921,
    "saveDataGetParty": 0x0207A269,
    "partyGetPokemonBySlotIndex": 0x0207A0FD,
    "flyContextNew": 0x0207064D,
    "fieldMovesFlyTask": 0x02070681,
    "fieldSystemCreateTask": 0x02050905,
    "journalCreateEventUsedMove": 0x0202BE01,
    "journalSaveData": 0x0202B759,
    "fieldMapMain": 0x021D0F69,
}

# PK_NDS_CALL.cpp's PLATINUM_PM as shipped (the inert callSet 11), for the diff against this tool's
# own mapping.
PM_SHIPPED = {
    "scriptManagerSet": 0x020412A4,
    "fieldTaskGetEnv": 0x02054EF0,
    "scriptContextCreateAndStart": 0,
    "scriptContextJump": 0x0204123C,
    "stringTemplateNew": 0x0200B7F4,
    "stringInit": 0x02024410,
    "scriptManagerGetMemberPtr": 0x02041984,
    "fieldMovesSetUsableMoves": 0x02076D4C,
    "fieldMovesCheckFly": 0,
    "checkFlyLocationUnlocked": 0x0203D2E8,
    "saveDataGetParty": 0,
    "partyGetPokemonBySlotIndex": 0x020816A0,
    "flyContextNew": 0x02076C70,
    "fieldMovesFlyTask": 0,
    "fieldSystemCreateTask": 0x02054D80,
    "journalCreateEventUsedMove": 0x0202DD28,
    "journalSaveData": 0x0202D680,
    "fieldMapMain": 0x021DED6D,
}


def lz77_decompress(data):
    """NDS LZ10 (0x10 header byte = type, 3 bytes = size)."""
    assert data[0] == 0x10, "not LZ10"
    size = data[1] | (data[2] << 8) | (data[3] << 16)
    out = bytearray()
    i = 4
    while len(out) < size:
        flags = data[i]
        i += 1
        for bit in range(8):
            if len(out) >= size:
                break
            if flags & (0x80 >> bit):
                b1, b2 = data[i], data[i + 1]
                i += 2
                length = (b1 >> 4) + 3
                disp = ((b1 & 0xF) << 8) | b2
                for _ in range(length):
                    out.append(out[-disp - 1])
            else:
                out.append(data[i])
                i += 1
    return bytes(out)


class Region:
    __slots__ = ("name", "base", "data")

    def __init__(self, name, base, data):
        self.name, self.base, self.data = name, base, data

    def __repr__(self):
        return f"{self.name} @{self.base:08X} len 0x{len(self.data):X}"


class Rom:
    """A NDS ROM's code regions: ARM9 (base 0x02000000) + the overlay table's overlays."""

    def __init__(self, path):
        self.path = path
        self.nds = Nds(path)
        d = self.nds.data
        # header: 0x20 rom offset, 0x24 entry, 0x28 ram, 0x2C size
        a9off = struct.unpack_from("<I", d, 0x20)[0]
        a9len = struct.unpack_from("<I", d, 0x2C)[0]
        self.regions = [Region("arm9", 0x02000000, d[a9off:a9off + a9len])]
        ovt, ovtlen = struct.unpack_from("<II", d, 0x50)
        for i in range(ovtlen // 32):
            oid, ram, ramsize, bss, sinit, sinitend, fid, comp = struct.unpack_from("<iIIIIIII", d, ovt + i * 32)
            if ram == 0 and ramsize == 0:
                continue
            raw = self.nds.file(fid)
            if comp >> 25:
                raw = lz77_decompress(raw)
            if len(raw) < ramsize:
                raw = raw + b"\x00" * (ramsize - len(raw))  # .sinit / tail may be cut in some dumps
            self.regions.append(Region(f"ov{oid}", ram, raw[:ramsize]))

    def region_of(self, addr):
        a = addr & ~1
        for r in self.regions:
            if r.base <= a < r.base + len(r.data):
                return r
        return None

    def read(self, addr, n):
        """Address -> n bytes, from whichever region holds it (None past the end)."""
        a = addr & ~1
        for r in self.regions:
            if r.base <= a < r.base + len(r.data):
                off = a - r.base
                return r.data[off:off + n]
        return None

    def find(self, pattern, exclude=None):
        """Byte pattern -> [(region, addr), ...] across every region."""
        out = []
        for r in self.regions:
            start = 0
            while True:
                i = r.data.find(pattern, start)
                if i < 0:
                    break
                out.append((r, r.base + i))
                start = i + 1
        return out

def pattern_hits(clean, pm, addr, length=24):
    """A retail function address -> (pattern, hits in pm's ROM)."""
    pat = clean.read(addr, length)
    if pat is None or len(pat) < length:
        return None, []
    return pat, pm.find(pat)


def bl_callers(rom, region_name="arm9"):
    """Thumb BL target address -> [call-site addresses], across one region.

    The structural fallback when a function's byte pattern is dead: find the PM twin of one of
    its callers (which does still match), then walk the BL chain to the caller's own callers.
    """
    r = [x for x in rom.regions if x.name == region_name][0]
    d = r.data
    out = {}
    i = 0
    while i < len(d) - 4:
        hw1 = struct.unpack_from("<H", d, i)[0]
        if (hw1 & 0xF800) == 0xF000:
            hw2 = struct.unpack_from("<H", d, i + 2)[0]
            if (hw2 & 0xF800) == 0xF800:
                off = ((hw1 & 0x7FF) << 12) | ((hw2 & 0x7FF) << 1)
                if off & 0x400000:
                    off -= 0x800000
                out.setdefault(r.base + i + 4 + off, []).append(r.base + i)
                i += 4
                continue
        i += 2
    return out


def _fmt_hits(hits):
    if not hits:
        return "NO MATCH (code changed)"
    parts = [f"{a:08X}[{r.name}]" for r, a in hits]
    return ", ".join(parts)


def compare(clean_path, pm_path, names=None, length=24):
    clean, pm = Rom(clean_path), Rom(pm_path)
    rows = []
    for name in (names or FN_ADDRS):
        addr = FN_ADDRS[name]
        pat, hits = pattern_hits(clean, pm, addr, length)
        row = {"name": name, "retail": addr, "pattern": pat, "hits": hits}
        if hits:
            # extended check: how far does the code match from the best hit?
            pm_bytes = {h: pm.read(h, 96) for _, h in hits}
            row["pm"] = pm_bytes
        rows.append(row)
    return rows

def main(argv):
    if len(argv) < 3:
        print(__doc__)
        return 2
    clean_path, pm_path = argv[1], argv[2]
    names = argv[3:] or list(FN_ADDRS)
    rows = compare(clean_path, pm_path, names)
    print(f"{'name':30s} {'retail':>10s}  ->  PM (pattern = first 24 bytes)")
    for row in rows:
        print(f"{row['name']:30s} {row['retail']:08X}    {_fmt_hits(row['hits'])}")
        for (r, a) in row["hits"]:
            pm_bytes = row["pm"].get(a)
            clean96 = clean_read(row, row["retail"], 96)
            if pm_bytes and clean96:
                m = 0
                for x, y in zip(clean96, pm_bytes):
                    if x != y:
                        break
                    m += 1
                if m < 24:
                    print(f"    {a:08X}: only {m}/24 lead bytes in a 96-byte match??")
    return 0


def clean_read(row, addr, n):
    return row["pattern"] if row["pattern"] and len(row["pattern"]) >= n else None


def lead_match(clean, pm, retail_addr, pm_addr, n=96):
    """How many leading bytes the two copies share (the verification column)."""
    a, b = clean.read(retail_addr, n) or b"", pm.read(pm_addr, n) or b""
    m = 0
    for x, y in zip(a, b):
        if x != y:
            break
        m += 1
    return m


if __name__ == "__main__":
    sys.exit(main(sys.argv))
