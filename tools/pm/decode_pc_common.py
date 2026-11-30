import sys, struct, json
sys.path.insert(0, '.')
from ndsfile import Nds, Narc

ENC = {v[0]: (k, v[1]) for k, v in json.load(open('macro_enc.json')).items()}
# retail common.s ScriptEntry order (the CallCommonScript ids)
NAMES = """HandleSignpostInput CheckBagPocketForItem PokecenterNurse FieldEffectPoisonFainted 2004
SaveAndStoreResult SaveGame Dummy2007 HoneyTree ObtainPoketchApp Dummy2010 Dummy2011
SendToUndergroundPC ObtainUndergroundTrap ObtainUndergroundSphere ObtainAccessoryWaitForConfirm
AddItemQuantityNoLineFeed BagIsFull PC VendorGreetingGeneric PlayerHouseBlackOutRecover
PokecenterBlackOutRecover Dummy2022 2023 Dummy2024 Geonet 2026 Vent SweetScentNothingHere
SweetScentFaded BikeParking HatchEgg RepelsEffectWoreOff 2033 ImpossibleToSave
BlockPokecenterBasement ObtainContestBackdropWaitForConfirm Dummy2037 PlateObtainedEngraving
TryUseAzureFlute SetCounterpartBGM FadeToDefaultMusic SetRivalBGM FadeToDefaultMusic_2
AddItemQuantity ObtainContestBackdrop""".split()

def table(m):
    ts = []
    i = 0
    while i < len(m) - 4:
        v = struct.unpack_from('<i', m, i)[0]
        t = i + 4 + v
        if not (0 <= t < len(m)):
            break
        ts.append(t); i += 4
    return ts

def disasm(m, start, end):
    p = start
    out = []
    while p + 1 < end:
        op = m[p] | (m[p + 1] << 8)
        sc = p
        if op not in ENC:
            out.append(f'  {sc:#06x}: ??? {op:#06x}  {m[sc:sc + 12].hex()}')
            break
        name, fmt = ENC[op]
        p += 2
        args = []
        ok = True
        for k in fmt:
            need = 1 if k == 'b' else (2 if k == 'h' else 4)
            if p + need > end:
                ok = False; break
            if k == 'b':
                args.append(f'{m[p]:#04x}'); p += 1
            elif k == 'h':
                args.append(f'{m[p] | (m[p + 1] << 8):#06x}'); p += 2
            else:
                rel = struct.unpack_from('<i', m, p)[0]
                args.append(f'-> {p + 4 + rel:#06x}'); p += 4
        if not ok:
            break
        out.append(f'  {sc:#06x}: {name} ' + ', '.join(args))
    return out

rn = Nds(os.environ['PM_CLEAN_ROM'])   # the clean retail Platinum (USA rev 1)
rom = Nds(os.environ['PM_ROM'])          # the Project PM ROM
r = Narc(rn.file(337)); n = Narc(rom.file(344))
which = sys.argv[1] if len(sys.argv) > 1 else 'PM'
ids = [int(x) for x in sys.argv[2:]] or list(range(67))
narc, tag = (n, 'PM') if which == 'PM' else (r, 'RETAIL')
m = narc.member(211)
ts = table(m)
for k in ids:
    if k >= len(ts):
        continue
    t = ts[k]
    end = ts[k + 1] if k + 1 < len(ts) else len(m)
    if m[t:end] == b'':
        continue
    nm = NAMES[k] if k < len(NAMES) else f'PM_EXTRA_{k}'
    print(f'=== {tag} CommonScript id {k} ({nm}) @ {t:#x} len {end - t}')
    for ln in disasm(m, t, end):
        print(ln)
    print()
