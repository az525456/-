package io.github.isxlan0.miappxspace;

/** Host regression: boot-spaces must actively stop an explicitly-disabled space whose
 *  auto-boot is off (HyperOS restarts CLONE profiles on its own), boot an auto-boot
 *  space, and leave a merely auto-boot-off space alone. */
public final class BootPolicyTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        check(BootPolicy.decide(true, false) == BootPolicy.BOOT, "autoBoot on -> boot");
        check(BootPolicy.decide(true, true) == BootPolicy.BOOT, "autoBoot wins over stale disable flag");
        check(BootPolicy.decide(false, true) == BootPolicy.KEEP_OFF, "autoBoot off + explicit disable -> keep off");
        check(BootPolicy.decide(false, false) == BootPolicy.LEAVE_ALONE, "autoBoot off only -> leave alone");
        System.out.println("PASS: boot-spaces decision table (boot / keep-off / leave-alone)");
    }
}
