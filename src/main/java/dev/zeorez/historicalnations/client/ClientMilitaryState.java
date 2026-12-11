package dev.zeorez.historicalnations.client;

/** Last manpower snapshot received from the server; drives the HUD indicator and faction-screen lockdown. */
public final class ClientMilitaryState {
    private ClientMilitaryState() {}

    private static volatile int available = -1, adults, quota, soldiers, reserved;
    private static volatile String law = "";
    private static volatile boolean enabled, toggle, factionsDisabled, originalIcons = true, hiddenByPlayer, synced;

    public static void accept(int available, int adults, int quota, int soldiers, int reserved, String law,
                              boolean enabled, boolean toggle, boolean factionsDisabled, boolean originalIcons) {
        ClientMilitaryState.available = available;
        ClientMilitaryState.adults = adults;
        ClientMilitaryState.quota = quota;
        ClientMilitaryState.soldiers = soldiers;
        ClientMilitaryState.reserved = reserved;
        ClientMilitaryState.law = law == null ? "" : law;
        ClientMilitaryState.enabled = enabled;
        ClientMilitaryState.toggle = toggle;
        ClientMilitaryState.factionsDisabled = factionsDisabled;
        ClientMilitaryState.originalIcons = originalIcons;
        if (!toggle) hiddenByPlayer = false;
        synced = true;
    }

    public static void reset() { synced = false; available = -1; factionsDisabled = false; }

    /** Hidden when the player has no nation, the server disables it, or the player toggled it off. */
    public static boolean visible() { return synced && enabled && available >= 0 && !hiddenByPlayer; }
    public static void togglePlayerVisibility() { if (toggle) hiddenByPlayer = !hiddenByPlayer; }
    public static boolean canToggle() { return toggle; }
    public static boolean hiddenByPlayer() { return hiddenByPlayer; }
    public static boolean factionsDisabled() { return synced && factionsDisabled; }
    public static boolean originalIcons() { return originalIcons; }
    public static int available() { return Math.max(0, available); }
    public static int adults() { return adults; }
    public static int quota() { return quota; }
    public static int soldiers() { return soldiers; }
    public static int reserved() { return reserved; }
    public static String law() { return law; }
}
