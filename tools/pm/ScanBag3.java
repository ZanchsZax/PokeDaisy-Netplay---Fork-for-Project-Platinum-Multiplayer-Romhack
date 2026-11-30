import java.nio.file.*;
public class ScanBag3 {
    static byte[] r, p;
    static int u16(int o){return (r[o]&0xFF)|((r[o+1]&0xFF)<<8);}
    static int u16p(int o){return (p[o]&0xFF)|((p[o+1]&0xFF)<<8);}
    public static void main(String[] a) throws Exception {
        r = Files.readAllBytes(Paths.get(a[0]));
        p = Files.readAllBytes(Paths.get(a[1]));
        int bag = 0x2B2E1C + 0x630;
        System.out.println("=== ss3 (2 green repels bought): repel ids 44-46, 76-79 anywhere:");
        for (int i = 0; i < 476; i++) {
            int id = u16(bag + i*4), qty = u16(bag + i*4 + 2);
            if ((id >= 44 && id <= 46) || (id >= 76 && id <= 79)) System.out.printf("  bag slot %3d: item %4d qty %d%n", i, id, qty);
        }
        System.out.println("=== every bag slot changed ss2new -> ss3:");
        for (int i = 0; i < 476; i++) {
            int a1 = u16(bag + i*4), q1 = u16(bag + i*4 + 2);
            int a0 = u16p(bag + i*4), q0 = u16p(bag + i*4 + 2);
            if (a1 != a0 || q1 != q0) System.out.printf("  slot %3d: %4d x%d -> %4d x%d%n", i, a0, q0, a1, q1);
        }
    }
}
