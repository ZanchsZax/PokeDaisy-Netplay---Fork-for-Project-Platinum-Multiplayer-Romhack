import java.nio.file.*;
import java.util.*;

/** Finds PM's sFieldSystem: slots whose ss0 value looks like FieldSystem and whose ss1 value differs (battle). */
public class FindFieldSystem {
    static byte[] a, b;
    static int u32(byte[] r, int off) { return (r[off]&0xFF) | (r[off+1]&0xFF)<<8 | (r[off+2]&0xFF)<<16 | (r[off+3]&0xFF)<<24; }
    static boolean inMain(int v) { return v >= 0x02000000 && v < 0x02400000; }
    static int o(int v) { return v - 0x02000000; }

    public static void main(String[] args) throws Exception {
        a = Files.readAllBytes(Paths.get(args[0]));  // ss0 overworld
        b = Files.readAllBytes(Paths.get(args[1]));  // ss1 battle
        for (int off = 0; off + 4 <= 0x400000; off += 4) {
            int v0 = u32(a, off), v1 = u32(b, off);
            if (!inMain(v0) || v1 == v0) continue;
            if (v1 != 0 && !inMain(v1)) continue;
            // ss0: FieldSystem shape: +0 processManager, +0x10 task (0 or ptr), +0x3C playerAvatar, +0x68 runningFieldMap
            int pm0 = u32(a, o(v0)), task0 = u32(a, o(v0) + 0x10), av0 = u32(a, o(v0) + 0x3C), fm0 = u32(a, o(v0) + 0x68);
            if (!inMain(pm0) || !inMain(av0) || !inMain(fm0)) continue;
            if (task0 != 0 && !inMain(task0)) continue;
            // ss1: battle chain: pm -> child(init) -> +0x1C BattleSystem -> +0x30 ctx -> +8 command; +0x2D40 mons
            String chain = "v1=0";
            if (v1 != 0) {
                int pm1 = u32(b, o(v1));
                if (!inMain(pm1)) continue;
                int child = u32(b, o(pm1) + 4);
                if (!inMain(child)) continue;
                int init = u32(b, o(child));
                int bs = u32(b, o(child) + 0x1C);
                if (!inMain(bs)) { chain = String.format("v1=%08X pm=%08X child=%08X init=%08X bs=0", v1, pm1, child, init); continue; }
                int type = u32(b, o(bs) + 0x2C);
                int ctx = u32(b, o(bs) + 0x30);
                if (!inMain(ctx)) { chain = String.format("v1=%08X bs=%08X ctx=0 type=%08X", v1, bs, type); continue; }
                int cmd = u32(b, o(ctx) + 8);
                int mon0pid = u32(b, o(ctx) + 0x2D40 + 0x68);
                chain = String.format("v1=%08X bs=%08X type=%08X ctx=%08X cmd=%d mon0pid=%08X init=%08X", v1, bs, type, ctx, cmd, mon0pid, init);
            }
            System.out.printf("slot 0x%08X  ss0fs=%08X (pm=%08X av=%08X fm=%08X)  %s%n", 0x02000000L + off, v0, pm0, av0, fm0, chain);
        }
    }
}
