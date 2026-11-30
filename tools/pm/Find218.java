import java.nio.file.*;
public class Find218 {
    static byte[] r;
    static int u16(int o){return (r[o]&0xFF)|((r[o+1]&0xFF)<<8);}
    public static void main(String[] a) throws Exception {
        r = Files.readAllBytes(Paths.get(a[0]));
        // find the save body by the trainer name chars (0x013D 0x0159 0x0149 0x0154), take the last match
        int name = -1;
        for (int off = 0x100000; off < 0x400000 - 8; off += 4) {
            if (u16(off) == 0x013D && u16(off+2) == 0x0159 && u16(off+4) == 0x0149 && u16(off+6) == 0x0154) name = off;
        }
        System.out.println("trainer name (last) at dump 0x" + Integer.toHexString(name));
        int body = name - 0x60;
        int bag = body + 0x630;
        System.out.println("=== bag slots with item 218 (the PM green Repel):");
        for (int i = 0; i < 500; i++) {
            int id = u16(bag + i*4), qty = u16(bag + i*4 + 2);
            if (id == 218) System.out.printf("  bag slot %3d: item 218 qty %d%n", i, qty);
        }
        System.out.println("=== the first 8 bag slots:");
        for (int i = 0; i < 8; i++) System.out.printf("  slot %d: item %d qty %d%n", i, u16(bag + i*4), u16(bag + i*4 + 2));
    }
}
