import java.nio.file.*;
import java.util.*;

/** Harvests PM's native-profile addresses from the 8 save states. */
public class HarvestNative {
    static byte[] r;
    static int u32(int off) { return (r[off]&0xFF)|((r[off+1]&0xFF)<<8)|((r[off+2]&0xFF)<<16)|((r[off+3]&0xFF)<<24); }
    static boolean inMain(int v) { return v >= 0x02000000 && v < 0x02400000; }
    static int o(int v) { return v - 0x02000000; }
    static String h(int v) { return String.format("0x%08X", v); }

    public static void main(String[] args) throws Exception {
        String[] names = {"ss0_battleMoveSel","ss1_partyScreen","ss2_townMap","ss3_dex","ss4_pc","ss5_trainerCard","ss6_fieldForest","ss7_fieldRoute205"};
        for (int i = 0; i < names.length; i++) {
            r = Files.readAllBytes(Paths.get(args[i]));
            System.out.println("=== " + names[i] + " ===");
            int slotVal = u32(0x1CD2F4);   // PM's "current app system" slot
            System.out.println("  currentAppSystem slot(0x021CD2F4) = " + h(slotVal));
            // chain from the overworld FS static (0x021CE4A8)
            int fs = u32(0x1CE4A8);
            System.out.println("  overworldFS static(0x021CE4A8) = " + h(fs));
            if (inMain(fs)) {
                int pm = u32(o(fs));
                System.out.println("    fs+0x00 processManager = " + h(pm));
                System.out.println("    fs+0x10 task           = " + h(u32(o(fs) + 0x10)));
                System.out.println("    fs+0x14 mapHeaderData  = " + h(u32(o(fs) + 0x14)));
                int mhd = u32(o(fs) + 0x14);
                if (inMain(mhd)) {
                    System.out.println("      mhd+0x920 grass rate u32 = " + u32(o(mhd) + 0x920) + "  u8=" + (r[o(mhd)+0x920] & 0xFF));
                    System.out.println("      mhd+0x98C surf  rate u32 = " + u32(o(mhd) + 0x98C));
                }
                System.out.println("    fs+0x1C location ptr   = " + h(u32(o(fs) + 0x1C)));
                int loc = u32(o(fs) + 0x1C);
                if (inMain(loc)) System.out.println("      loc+0 header = " + h(u32(o(loc))) + "  x=" + u32(o(loc)+8) + " z=" + u32(o(loc)+12) + " facing=" + u32(o(loc)+16));
                System.out.println("    fs+0x3C playerAvatar   = " + h(u32(o(fs) + 0x3C)));
                int av = u32(o(fs) + 0x3C);
                if (inMain(av)) {
                    System.out.println("      av+0x18 avatarState = " + h(u32(o(av) + 0x18)));
                    System.out.println("      av+0x30 mapObject   = " + h(u32(o(av) + 0x30)));
                    int obj = u32(o(av) + 0x30);
                    if (inMain(obj)) System.out.println("      obj+0x64 x = " + u32(o(obj) + 0x64) + "  obj+0x6C z = " + u32(o(obj) + 0x6C));
                }
                System.out.println("    fs+0x68 runningFieldMap = " + h(u32(o(fs) + 0x68)));
                int fm = u32(o(fs) + 0x68);
                if (inMain(fm) && u32(o(fm)) != 0) {
                    System.out.print("      fm+0x00..0x40: ");
                    for (int w = 0; w < 16; w++) System.out.print(h(u32(o(fm) + w * 4)) + " ");
                    System.out.println();
                }
                if (inMain(pm)) {
                    int child = u32(o(pm) + 4);
                    System.out.println("    pm+0x04 child = " + h(child));
                    if (inMain(child)) {
                        int init = u32(o(child));
                        System.out.println("      child+0x00 init (the app template's first word) = " + h(init));
                        int bs = u32(o(child) + 0x1C);
                        System.out.println("      child+0x1C appData = " + h(bs));
                    }
                }
            }
            // battle chain via the battle template static (0x020F2884)
            int tmplInit = u32(0xF2884);
            // find the child whose init matches, by scanning pointers to pm-like structs? keep simple: only fs chain above.
        }
    }
}
