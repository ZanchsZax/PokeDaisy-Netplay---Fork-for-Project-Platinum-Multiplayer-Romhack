import java.nio.file.*;
import java.util.*;

/** Decodes PM's ITEMS bag pocket from the .sav, looking for the Repels' ids. */
public class ReadBag {
    static byte[] sav;
    static int u32(int o){return (sav[o]&0xFF)|((sav[o+1]&0xFF)<<8)|((sav[o+2]&0xFF)<<16)|((sav[o+3]&0xFF)<<24);}
    static int u16(int o){return (sav[o]&0xFF)|((sav[o+1]&0xFF)<<8);}

    public static void main(String[] a) throws Exception {
        sav = Files.readAllBytes(Paths.get(a[0]));
        // the save body = the 512KB block; PokeDaisy's offsets are body-relative with body = SaveData+0x1C.
        // The .sav = the flash file: two 256KB slots, the active one starts at 0x4?? — Gen4 flash: 0x80000,
        // the save block's body = the file's "normal block" — find it by the party (species u16 1..493 runs).
        // Simpler: the ITEMS pocket in RAM = body+0x630; in the FILE, the body starts at the save block's own
        // header. Gen4 .sav: the block starts at 0x?? with the pageInfo header — search for the bag pocket
        // pattern: 165 slots × {u16 id, u16 qty} — scan for a window where the items match PokeDaisy's known
        // list (Silk Scarf 251, Heart Scale 93...). The pocket read: id pairs with qty; the used slots first,
        // zeros after.
        int best = -1, bestScore = 0;
        for (int off = 0; off + 660 <= sav.length; off += 4) {
            // the pocket's first slots from the known capture: 251, 93, 74, 106, 101, 78, 238, 94, 242, 268...
            if (u16(off) == 251 && u16(off + 4) == 93 && u16(off + 8) == 74) {
                int score = 0;
                for (int i = 0; i < 165; i++) { int id = u16(off + i*4); if (id == 0 || (id >= 1 && id <= 900)) score++; }
                if (score > bestScore) { bestScore = score; best = off; }
            }
        }
        System.out.println("ITEMS pocket at file 0x" + Integer.toHexString(best == -1 ? 0 : best));
        if (best < 0) return;
        // dump the non-empty slots
        for (int i = 0; i < 165; i++) {
            int id = u16(best + i*4), qty = u16(best + i*4 + 2);
            if (id != 0) System.out.printf("  slot %3d: item %4d  qty %d%n", i, id, qty);
        }
        // the repel candidates
        System.out.println("=== repel-range items (40..50):");
        for (int i = 0; i < 165; i++) {
            int id = u16(best + i*4), qty = u16(best + i*4 + 2);
            if (id >= 40 && id <= 55) System.out.printf("  slot %3d: item %4d  qty %d%n", i, id, qty);
        }
        // also dump the KEY ITEMS pocket (follows: 50 × 4 at pocket0end)
        int ki = best + 165*4;
        System.out.println("=== KEY ITEMS (50):");
        for (int i = 0; i < 50; i++) {
            int id = u16(ki + i*4), qty = u16(ki + i*4 + 2);
            if (id != 0) System.out.printf("  slot %2d: item %4d  qty %d%n", i, id, qty);
        }
    }
}
