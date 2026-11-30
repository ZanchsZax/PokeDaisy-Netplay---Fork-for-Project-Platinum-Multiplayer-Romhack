import java.nio.file.*;
import java.util.*;

/** Finds PM's BattleSystem.battleInput: a pointer field whose target's +0x4D0 holds a pointer (panels drawn). */
public class FindBattleInput {
    static byte[] r;
    static int u32(int off) { return (r[off]&0xFF)|((r[off+1]&0xFF)<<8)|((r[off+2]&0xFF)<<16)|((r[off+3]&0xFF)<<24); }
    static boolean inMain(int v) { return v >= 0x02000000 && v < 0x02400000; }
    static int o(int v) { return v - 0x02000000; }

    public static void main(String[] args) throws Exception {
        r = Files.readAllBytes(Paths.get(args[0]));
        int bs = 0x2F45FC;   // BattleSystem in ss0 (mid-battle, move selection open, panels drawn)
        for (int off = 0; off <= 0x2D80; off += 4) {
            int p = u32(bs + off);
            if (!inMain(p)) continue;
            int panel = u32(o(p) + 0x4D0);
            if (inMain(panel)) {
                System.out.printf("bs+0x%X -> input=%08X, input+0x4D0 = %08X  (inMain ✓)%n", off, p, panel);
            }
        }
        // also: dump every inMain pointer field with its target's +0x4D0 for manual review
        System.out.println("=== all pointer fields (for review):");
        for (int off = 0; off <= 0x2D80; off += 4) {
            int p = u32(bs + off);
            if (!inMain(p)) continue;
            System.out.printf("bs+0x%X -> %08X (target+0x4D0 = %08X)%n", off, p, u32(o(p) + 0x4D0));
        }
    }
}
