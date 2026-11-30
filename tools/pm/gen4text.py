"""Gen 4 message-file reader: a Python port of PokeDaisy's Gen4Text.kt (pret/pokeheartgold's
tools/msgenc format). The charmap comes from the repo's own Gen4Charmap.kt / Gen4TablesHeartGold.kt.

usage:
    from gen4text import Gen4Text
    lines = Gen4Text.lines(narc_member_bytes)   # every line of one message file
"""
import re, os

_HERE = os.path.dirname(os.path.abspath(__file__))
_KT_DIR = os.path.join(_HERE, "..", "..", "app", "src", "main", "kotlin",
                       "com", "pokedaisy", "app", "companion", "data")


def _unescape(s):
    """Kotlin string literal (with \\uXXXX escapes) -> python str."""
    out, i = [], 0
    while i < len(s):
        if s[i] == "\\":
            if s[i + 1] == "u":
                out.append(chr(int(s[i + 2:i + 6], 16))); i += 6; continue
            m = {"n": "\n", "t": "\t", "r": "\r", '"': '"', "\\": "\\", "$": "$", "0": "\0"}
            out.append(m.get(s[i + 1], s[i + 1])); i += 2; continue
        out.append(s[i]); i += 1
    return "".join(out)


def _load_names():
    cs, vs = None, None
    for fn in ("Gen4Charmap.kt", "Gen4TablesHeartGold.kt"):
        p = os.path.join(_KT_DIR, fn)
        if not os.path.exists(p):
            continue
        src = open(p, encoding="utf-8", errors="replace").read()
        m = re.search(r'GEN4_CHAR_CODES\s*=\s*"((?:[^"\\]|\\.)*)"', src, re.S)
        if m and cs is None:
            cs = _unescape(m.group(1))
        m = re.search(r'GEN4_CHAR_VALUES\s*=\s*"((?:[^"\\]|\\.)*)"', src, re.S)
        if m and vs is None:
            vs = _unescape(m.group(1))
    return cs, vs


_CHARS = {}


def _init():
    if _CHARS:
        return
    codes, values = _load_names()
    vals = values.split('\x00')
    for i, c in enumerate(codes):
        _CHARS[ord(c)] = vals[i] if i < len(vals) else ""
    _CHARS[0xF1] = "\u30FC"  # the Japanese carts' katakana long vowel


def _u16(b, o):
    return b[o] | (b[o + 1] << 8)


def _u32(b, o):
    return _u16(b, o) | (_u16(b, o + 2) << 16)


def lines(file_bytes):
    """Every line of a message file (the format pret's msgenc writes: count, key, XORed
    (offset,length) pairs, then 16-bit codes XORed with a per-line keystream)."""
    _init()
    b = file_bytes
    if len(b) < 4:
        return []
    count = _u16(b, 0)
    key = _u16(b, 2)
    out = []
    for i in range(count):
        n = i + 1
        k = (765 * n * key) & 0xFFFF
        k |= k << 16
        off = (_u32(b, 4 + i * 8) ^ k)
        length = (_u32(b, 8 + i * 8) ^ k)
        if off < 0 or length < 0 or off + length * 2 > len(b):
            out.append("")
            continue
        seed = (n * 596947) & 0xFFFF
        sb = []
        j = 0
        while j < length:
            c = _u16(b, off + j * 2) ^ seed
            seed = (seed + 18749) & 0xFFFF
            j += 1
            if c == 0xFFFF:
                break
            if c == 0xFFFE:  # {COMMAND args}: command, argc, args
                args = b[off + (j + 1) * 2] | b[off + (j + 1) * 2 + 1] << 8 if j < length else 0
                j += 2 + args
                continue
            sb.append(_CHARS.get(c, ""))
        out.append("".join(sb))
    return out
