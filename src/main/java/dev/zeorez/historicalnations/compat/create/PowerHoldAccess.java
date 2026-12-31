package dev.zeorez.historicalnations.compat.create;

/** Implemented on Create's KineticBlockEntity by {@code KineticPowerGuard}. */
public interface PowerHoldAccess {
    /** Re-evaluates the approval hold. Needed where a guard cancels the machine's own tick. */
    void hnc$recheckPower();
}
