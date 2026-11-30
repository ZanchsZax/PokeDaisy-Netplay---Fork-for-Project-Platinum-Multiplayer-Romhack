import java.nio.file.*;
import java.util.*;

/** Maps PM 0.4.8's ARM9 functions against clean Platinum by byte-pattern search. */
public class MapRom {
    static byte[] clean, pm;
    static int u32(byte[] b, int off) { return (b[off]&0xFF)|((b[off+1]&0xFF)<<8)|((b[off+2]&0xFF)<<16)|((b[off+3]&0xFF)<<24); }

    static String[] FN_NAMES = {
        "scriptManagerSet", "fieldTaskGetEnv", "scriptContextCreateAndStart", "scriptContextJump", "stringTemplateNew",
        "stringInit", "scriptManagerGetMemberPtr", "fieldMovesSetUsableMoves", "fieldMovesCheckFly", "checkFlyLocationUnlocked",
        "saveDataGetParty", "partyGetPokemonBySlotIndex", "flyContextNew", "fieldMovesFlyTask", "fieldSystemCreateTask",
        "journalCreateEventUsedMove", "journalSaveData",
    };
    static int[] FN_ADDRS = {
        0x0203E881, 0x02050A65, 0x0203EAB9, 0x0203E819, 0x0200B369, 0x02023791, 0x0203EF61,
        0x02070729, 0x02070951, 0x0203A921, 0x0207A269, 0x0207A0FD, 0x0207064D, 0x02070681, 0x02050905, 0x0202BE01, 0x0202B759,
    };

    public static void main(String[] args) throws Exception {
        clean = Files.readAllBytes(Paths.get(args[0]));
        pm = Files.readAllBytes(Paths.get(args[1]));
        int c9off = u32(clean, 0x20), c9len = u32(clean, 0x2C);
        int p9off = u32(pm, 0x20), p9len = u32(pm, 0x2C);
        System.out.printf("clean ARM9: rom 0x%X len 0x%X | pm ARM9: rom 0x%X len 0x%X%n", c9off, c9len, p9off, p9len);
        byte[] c9 = Arrays.copyOfRange(clean, c9off, c9off + c9len);
        byte[] p9 = Arrays.copyOfRange(pm, p9off, p9off + p9len);

        System.out.println("=== CallFns mapping (pattern = 24 bytes at the retail address):");
        for (int i = 0; i < FN_NAMES.length; i++) {
            int addr = FN_ADDRS[i] & ~1;
            int off = addr - 0x02000000;
            if (off + 24 > c9.length) { System.out.println(FN_NAMES[i] + ": out of range"); continue; }
            List<Integer> hits = find(p9, c9, off, 24);
            System.out.printf("%-30s retail %08X -> ", FN_NAMES[i], FN_ADDRS[i]);
            if (hits.isEmpty()) System.out.println("NO MATCH (code changed)");
            else if (hits.size() == 1) System.out.printf("pm %08X (unique ✓)%n", 0x02000000 + hits.get(0));
            else {
                System.out.printf("%d matches:", hits.size());
                for (int h : hits) System.out.printf(" %08X", 0x02000000 + h);
                System.out.println();
            }
        }

        System.out.println("=== overlay tables:");
        dumpOvt(clean, "clean");
        dumpOvt(pm, "pm");
    }

    static List<Integer> find(byte[] hay, byte[] pat_src, int pat_off, int pat_len) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i + pat_len <= hay.length; i++) {
            boolean ok = true;
            for (int k = 0; k < pat_len && ok; k++) if (hay[i + k] != pat_src[pat_off + k]) ok = false;
            if (ok) out.add(i);
        }
        return out;
    }

    static void dumpOvt(byte[] rom, String tag) {
        int ovt = u32(rom, 0x50), ovtLen = u32(rom, 0x54);
        System.out.printf("%s OVT: rom 0x%X len 0x%X (%d overlays)%n", tag, ovt, ovtLen, ovtLen / 32);
        for (int id = 0; id < Math.min(ovtLen / 32, 40); id++) {
            int e = ovt + id * 32;
            int ram = u32(rom, e + 8), ramSize = u32(rom, e + 12), bss = u32(rom, e + 16);
            int cs = u32(rom, e + 20), ce = u32(rom, e + 24), dl = u32(rom, e + 28);
            if (ram == 0 && ramSize == 0 && bss == 0 && cs == 0 && ce == 0 && dl == 0) continue;
            System.out.printf("  ov%d: ram %08X size %06X bss %06X comp %08X..%08X decompLen %06X%n", id, ram, ramSize, bss, cs, ce, dl);
        }
    }
}
