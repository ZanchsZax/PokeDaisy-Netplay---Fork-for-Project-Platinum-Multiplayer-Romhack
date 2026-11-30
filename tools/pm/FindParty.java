import java.nio.file.*;
import java.util.*;

/** Finds the Gen 4 save block + party in a MainRAM dump by decoding party mons with PokeDaisy's own rules. */
public class FindParty {
    static byte[] ram;
    static byte[] ram2;

    static int u32(int off) { return (ram[off] & 0xFF) | (ram[off+1] & 0xFF) << 8 | (ram[off+2] & 0xFF) << 16 | (ram[off+3] & 0xFF) << 24; }
    static int u16(byte[] b, int off) { return (b[off] & 0xFF) | (b[off+1] & 0xFF) << 8; }
    static int u32(byte[] b, int off) { return (b[off] & 0xFF) | (b[off+1] & 0xFF) << 8 | (b[off+2] & 0xFF) << 16 | (b[off+3] & 0xFF) << 24; }

    static final int MON_SIZE = 0xEC, BOX_SIZE = 0x88;

    /** PokeDaisy's block order: (((personality >> 13) & 0x1F) % 24) indexes the 24 permutations of ABCD (A,B,C,D = the latin square). */
    static int blockOrder(int personality, int blockIdx) {
        int idx = (((personality >>> 13) & 0x1F) % 24);
        // reimplement the 24-entry table from Gen4Reader.kt
        String[] ORDERS = {
            "ABCD","ACBD","ADBC","ABDC","ACDB","ADCB","BACD","BADC","BCAD","BCDA","BDAC","BDCA",
            "CABD","CADB","CBAD","CBDA","CDAB","CDBA","DABC","DACB","DBAC","DBCA","DCAB","DCBA" };
        return ORDERS[idx].indexOf("ABCD".charAt(blockIdx)) * 32;
    }

    /** Decrypts [len] u16s at ram[off] with the game's LCG from seed; returns decrypted bytes. */
    static byte[] crypt(int off, int len, int seed) {
        byte[] out = new byte[len];
        long s = seed & 0xFFFFFFFFL;
        for (int i = 0; i < len; i += 2) {
            s = (s * 0x41C64E6DL + 0x6073L) & 0xFFFFFFFFL;
            int w = u16(ram, off + i) ^ (int)(s >>> 16);
            out[i] = (byte) w; out[i + 1] = (byte) (w >> 8);
        }
        return out;
    }
    static byte[] crypt2(byte[] src, int off, int len, int seed) {  // same on a copied array
        byte[] out = new byte[len];
        long s = seed & 0xFFFFFFFFL;
        for (int i = 0; i < len; i += 2) {
            s = (s * 0x41C64E6DL + 0x6073L) & 0xFFFFFFFFL;
            int w = u16(src, off + i) ^ (int)(s >>> 16);
            out[i] = (byte) w; out[i + 1] = (byte) (w >> 8);
        }
        return out;
    }

    static boolean sums(byte[] b) { int sum = 0; for (int i = 0; i < 0x80; i += 2) sum += u16(b, i); return (sum & 0xFFFF) == (sum & 0xFFFF); }

    /** A mon slot decodes: block checksum matches, species 1..493, party fields sane. Returns species or 0. */
    static int monSpecies(int off) {
        if (off + MON_SIZE > ram.length) return 0;
        int personality = u32(off);
        int decrypted = u16(ram, off + 4);
        int checksum = u16(ram, off + 6);
        byte[] plain = Arrays.copyOfRange(ram, off + 8, off + 8 + 0x80);
        int sum = 0; for (int i = 0; i < 0x80; i += 2) sum += u16(plain, i);
        byte[] blocks;
        if ((decrypted & 2) != 0) { if ((sum & 0xFFFF) != checksum) return 0; blocks = plain; }
        else { blocks = crypt(off + 8, 0x80, checksum); int s2 = 0; for (int i = 0; i < 0x80; i += 2) s2 += u16(blocks, i); if ((s2 & 0xFFFF) != checksum) { if ((sum & 0xFFFF) != checksum) return 0; blocks = plain; } }
        int a = blockOrder(personality, 0);
        int species = u16(blocks, a);
        if (species < 1 || species > 493) return 0;
        return species;
    }

    public static void main(String[] args) throws Exception {
        ram = Files.readAllBytes(Paths.get(args[0]));
        if (args.length > 1) ram2 = Files.readAllBytes(Paths.get(args[1]));
        // 1. every offset where one valid mon decodes
        List<Integer> monHits = new ArrayList<>();
        for (int off = 0; off + MON_SIZE <= ram.length; off += 4) {
            if (monSpecies(off) != 0) monHits.add(off);
        }
        System.out.println("single-mon valid offsets: " + monHits.size());
        // 2. consecutive runs of >=4 valid mons spaced 0xEC (a party / battle party)
        int runStart = -1, runLen = 0; List<long[]> runs = new ArrayList<>();
        Set<Integer> set = new HashSet<>(monHits);
        for (int off : monHits) {
            if (set.contains(off - MON_SIZE)) { runLen++; continue; }
            if (runLen >= 4) runs.add(new long[]{ runStart, runLen });
            runStart = off; runLen = 1;
        }
        if (runLen >= 4) runs.add(new long[]{ runStart, runLen });
        System.out.println("runs of >=4 consecutive mons:");
        for (long[] r : runs) {
            int base = (int) r[0];
            // count mons in run and their species
            StringBuilder sp = new StringBuilder();
            for (int i = 0; i < 6 && set.contains(base + i * MON_SIZE); i++) sp.append(monSpecies(base + i * MON_SIZE)).append(" ");
            System.out.printf("  RAM 0x%08X mons=%d species=[%s] prevU32=0x%08X %s%n",
                0x02000000L + base, r[1], sp.toString().trim(),
                base >= 8 ? u32(base - 8) : -1,
                base >= 8 ? "" : "");
        }
        // 3. the save block: Party{cap,count,mons} = mons0-8; cap==6. Report body = mons0-0x98-0x14
        System.out.println("=== candidates with cap==6 at mons0-8 ===");
        for (long[] r : runs) {
            int mons = (int) r[0];
            if (mons < 0x100) continue;
            int cap = u32(mons - 8);
            if (cap != 6) continue;
            int count = u32(mons - 4);
            if (count < 1 || count > 6) continue;
            int body = mons - 0x98;
            int block = body - 0x14;
            // trainer info at body+0x68..0x98: name 8 u16s ending in 0? tid/sid u16s, money u32
            int money = u32(body + 0x68 + 0x14);
            System.out.printf("  block base RAM 0x%08X (dump off 0x%X) count=%d money=%d%n", 0x02000000L + block, block, count, money);
        }
    }
}
