import java.nio.file.*;
import java.util.*;

/** 1) statics pointing at the overworld FieldSystem during battle; 2) full party-decode sanity. */
public class FindFsAndParty {
    static byte[] r;
    static int u32(int off) { return (r[off]&0xFF)|((r[off+1]&0xFF)<<8)|((r[off+2]&0xFF)<<16)|((r[off+3]&0xFF)<<24); }
    static int u16(int off) { return (r[off]&0xFF)|((r[off+1]&0xFF)<<8); }
    static boolean inMain(int v) { return v >= 0x02000000 && v < 0x02400000; }
    static int o(int v) { return v - 0x02000000; }

    static byte[] crypt(int off, int len, int seed) {
        byte[] out = new byte[len]; long s = seed & 0xFFFFFFFFL;
        for (int i = 0; i < len; i += 2) { s = (s * 0x41C64E6DL + 0x6073L) & 0xFFFFFFFFL; int w = u16(off + i) ^ (int)(s >>> 16); out[i] = (byte) w; out[i+1] = (byte)(w >> 8); }
        return out;
    }

    public static void main(String[] args) throws Exception {
        r = Files.readAllBytes(Paths.get(args[0]));
        // 1. pointers to the overworld FieldSystem in the battle state
        String target = args.length > 1 ? args[1] : null;
        if (target != null) {
            int t = (int) Long.parseLong(target.replace("0x", ""), 16);
            System.out.println("=== pointers to " + Integer.toHexString(t) + ":");
            for (int off = 0; off + 4 <= r.length; off += 4) {
                if (u32(off) == t) System.out.printf("  slot RAM 0x%08X (dump 0x%X)%n", 0x02000000 + off, off);
            }
        }
        // 2. party decode: full sanity per mon at 0x2B2EB4 (body+0x98)
        int[] mons = {0x2B2EB4};
        int base = 0x2B2EB4;
        String[] ORDERS = {"ABCD","ACBD","ADBC","ABDC","ACDB","ADCB","BACD","BADC","BCAD","BCDA","BDAC","BDCA",
            "CABD","CADB","CBAD","CBDA","CDAB","CDBA","DABC","DACB","DBAC","DBCA","DCAB","DCBA"};
        for (int i = 0; i < 6; i++) {
            int off = base + i * 0xEC;
            int pid = u32(off), flags = u16(off + 4), chk = u16(off + 6);
            byte[] plain = Arrays.copyOfRange(r, off + 8, off + 0x88);
            int sum = 0; for (int k = 0; k < 0x80; k += 2) sum += u16(off + 8 + k);
            byte[] blocks; boolean blocksPlain;
            if ((flags & 2) != 0) { blocks = plain; blocksPlain = true; }
            else { blocks = crypt(off + 8, 0x80, chk); blocksPlain = false; }
            int s2 = 0; for (int k = 0; k < 0x80; k += 2) s2 += u16a(blocks, k);
            boolean blocksOk = (s2 & 0xFFFF) == chk;
            int orderIdx = ((pid >>> 13) & 0x1F) % 24;
            int aOff = ORDERS[orderIdx].indexOf('A') * 32;
            int species = blocksOk ? u16a(blocks, aOff) : -1;
            // party fields at +0x88..0xEC (0x64 bytes)
            byte[] pPlain = Arrays.copyOfRange(r, off + 0x88, off + 0xEC);
            byte[] pDec = crypt(off + 0x88, 0x64, pid);
            String pPlainS = String.format("lv=%d hp=%d max=%d", pPlain[4] & 0xFF, u16a(pPlain, 6), u16a(pPlain, 8));
            String pDecS = String.format("lv=%d hp=%d max=%d", pDec[4] & 0xFF, u16a(pDec, 6), u16a(pDec, 8));
            boolean sanePlain = (pPlain[4] & 0xFF) >= 1 && (pPlain[4] & 0xFF) <= 100 && u16a(pPlain, 8) >= 1 && u16a(pPlain, 8) <= 999 && u16a(pPlain, 6) <= u16a(pPlain, 8);
            boolean saneDec = (pDec[4] & 0xFF) >= 1 && (pDec[4] & 0xFF) <= 100 && u16a(pDec, 8) >= 1 && u16a(pDec, 8) <= 999 && u16a(pDec, 6) <= u16a(pDec, 8);
            System.out.printf("mon%d: pid=%08X flags=%04X blocksEnc=%s blocksOk=%s species=%d | partyPlain[%s sane=%b] partyDec[%s sane=%b] flagBit0=%d%n",
                i, pid, flags, blocksPlain ? "plain" : "enc", blocksOk, species, pPlainS, sanePlain, pDecS, saneDec, flags & 1);
        }
    }
    static byte[] arr(byte[] b) { return b; }
    static int u16a(byte[] b, int off) { return (b[off]&0xFF)|((b[off+1]&0xFF)<<8); }
}
