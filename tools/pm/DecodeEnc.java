import java.nio.file.*;
import java.util.*;
public class DecodeEnc {
    static byte[] rom;
    static int u32(int o){return (rom[o]&0xFF)|((rom[o+1]&0xFF)<<8)|((rom[o+2]&0xFF)<<16)|((rom[o+3]&0xFF)<<24);}
    static int u16(int o){return (rom[o]&0xFF)|((rom[o+1]&0xFF)<<8);}
    public static void main(String[] a) throws Exception {
        rom = Files.readAllBytes(Paths.get(a[0]));
        int base = Integer.decode(a[1]);
        System.out.printf("NARC magic: %c%c%c%c, bom=%04X ver=%04X size=%X hdr=0x%X nsec=%d%n",
            rom[base], rom[base+1], rom[base+2], rom[base+3], u16(base+4), u16(base+6), u32(base+8), u16(base+10), u16(base+12));
        // FATN section at base+0x10: size u32, count u16
        int fatnSize = u32(base + 0x10), count = u16(base + 0x14);
        System.out.printf("FATN size 0x%X entries=%d%n", fatnSize, count);
        int rec0 = base + 0x10 + fatnSize + 8;   // FATN + FNT section header (FNT: size+count+pad)
        // entries: each = (start,end) file offsets relative to the NARC data start; compute entry size
        int s0 = u32(base + 0x18), e0 = u32(base + 0x1C);   // entry 0
        int s1 = u32(base + 0x20), e1 = u32(base + 0x24);
        System.out.printf("entry0: %X..%X (%d bytes) entry1: %X..%X (%d)%n", s0, e0, e0-s0, s1, e1, e1-s1);
        int recSize = s1 - s0;
        System.out.printf("record stride = %d (0x%X)%n", recSize, recSize);
        // decode entry 0 and a couple more: rates + grass species
        for (int n = 0; n < Math.min(count, 8); n++) {
            int ro = rec0 + n * recSize;
            System.out.printf("entry %d @NARC+0x%X: rates=[%d %d %d %d %d %d] grass species:",
                n, ro - base, rom[ro]&0xFF, rom[ro+1]&0xFF, rom[ro+2]&0xFF, rom[ro+3]&0xFF, rom[ro+4]&0xFF, rom[ro+5]&0xFF);
            for (int i = 0; i < 12; i++) System.out.printf(" %d(%d-%d)", u16(ro + 8 + i*4), rom[ro+8+i*4+2]&0xFF, rom[ro+8+i*4+3]&0xFF);
            System.out.println();
        }
    }
}
