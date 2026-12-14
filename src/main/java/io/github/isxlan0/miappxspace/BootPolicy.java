package io.github.isxlan0.miappxspace;

/** Single source of truth for what boot-spaces should do with one space.
 *
 *  Android/HyperOS starts CLONE profiles on its own at boot, so merely skipping
 *  boot for an auto-boot-off space is not enough: a space the user explicitly
 *  disabled must be actively stopped again. A space that only has auto-boot off
 *  (never explicitly disabled) is left untouched — the ROM may legitimately
 *  keep a running profile alive across boot, and we must not fight that. */
final class BootPolicy {
    static final int BOOT = 1;
    static final int KEEP_OFF = 2;
    static final int LEAVE_ALONE = 0;

    /** @param autoBoot  effective per-space auto-boot (autoBoot.<id> or legacy default)
     *  @param disabled  persisted explicit-disable flag (spaceState.<id>) */
    static int decide(boolean autoBoot, boolean disabled) {
        if (autoBoot) return BOOT;
        return disabled ? KEEP_OFF : LEAVE_ALONE;
    }

    private BootPolicy() { }
}
