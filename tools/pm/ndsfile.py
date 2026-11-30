"""Minimal NitroFS (NDS filesystem) + NARC reader for capture/ROM analysis.

usage:
    from ndsfile import Nds
    rom = Nds(path)
    data = rom.file(330)          # FIELDDATA/ENCOUNTDATA/pl_enc_data.narc (the wild narc)
    narc = Narc(data)
    entry = narc.member(146)      # Route 205 (N)'s wild entry, 424 bytes (header 349's)
"""
import struct, os


class Nds:
    def __init__(self, path):
        self.path = path
        with open(path, "rb") as f:
            self.data = f.read()
        self.fnt_off, self.fnt_size, self.fat_off, self.fat_size = struct.unpack_from("<IIII", self.data, 0x40)
        assert self.fat_size % 8 == 0, "bad FAT size"

    def n_files(self):
        return self.fat_size // 8

    def file(self, fid):
        assert 0 <= fid < self.n_files(), f"file id {fid} out of range"
        start, end = struct.unpack_from("<II", self.data, self.fat_off + fid * 8)
        return self.data[start:end]

    def list_files(self):
        return self.n_files()

    def paths(self):
        """file id -> nitro path, by walking the FNT.

        DPPt layout: a main table of {u32 listOffset, u16 firstFileId, u16 parentDirId}
        records (its byte size is the first u32 of the FNT), then the dir entry lists. Dir ids
        are 0xF000 + main-table index (root = index 0 / id 0xF000). A dir's list entries:
        {kindLen u8 (kind = >>5, a dir when != 0; name length = & 0x1F)}, name, [u16 own dir
        id when a dir]; a 0x00 byte ends the list. A dir's k-th file gets id firstFileId + k
        (the ids are pre-assigned per dir, so a dir's direct files never collide with its
        subdirs' ranges).
        """
        out = {}
        fnt = self.fnt_off
        main_size, = struct.unpack_from("<I", self.data, fnt)
        ents = [struct.unpack_from("<IHH", self.data, fnt + i * 8) for i in range(main_size // 8)]

        def parse_list(off):
            out, pos = [], fnt + off
            while pos < fnt + self.fnt_size:
                kl = self.data[pos]; pos += 1
                kind, nl = kl >> 5, kl & 0x1F
                if kind == 0 and nl == 0:  # list terminator
                    break
                name = self.data[pos:pos + nl]; pos += nl
                did = struct.unpack_from("<H", self.data, pos)[0] if kind else None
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
                    out[ff + files] = nm
                    files += 1
            return files

        walk(0, "")
        return out


class Narc:
    def __init__(self, data):
        self.data = data
        magic, bom, ver, size, hdr, nsec = struct.unpack_from("<4sHHIHH", data, 0)
        assert magic == b"NARC", f"not a NARC: {magic!r}"
        assert hdr == 0x10 and nsec == 3
        fatb_off = 0x10
        fatb_size = struct.unpack_from("<I", data, fatb_off + 4)[0]
        fntb_off = fatb_off + fatb_size
        fntb_size = struct.unpack_from("<I", data, fntb_off + 4)[0]
        gmif_off = fntb_off + fntb_size
        assert data[gmif_off:gmif_off + 4] == b"GMIF", "no GMIF chunk"
        # the FAT's (start,end) pairs are relative to the GMIF *data*, i.e. GMIF+8
        # (the game's own reader seeks to gmifStart + 8 + fileStart)
        self.data_start = gmif_off + 8
        self.count = struct.unpack_from("<I", data, fatb_off + 8)[0]
        self.offsets = []
        for i in range(self.count):
            s, e = struct.unpack_from("<II", data, fatb_off + 12 + i * 8)
            self.offsets.append((s, e))

    def member(self, idx):
        s, e = self.offsets[idx]
        return self.data[self.data_start + s:self.data_start + e]

    def member_size(self, idx):
        s, e = self.offsets[idx]
        return e - s
