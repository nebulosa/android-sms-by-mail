package io.nebulosa.smsbymail.core;

/** A SIM as an ordinary app sees it. The subscription id is its identity, the rest describes it. */
public final class Sim {
    public final int subId;
    /** Position in the phone, from 0. Shown to people, never used to decide. */
    public final int slot;
    public final String name;
    /** Country and network code of the SIM's carrier, "" while the system has not read it. */
    public final String mccMnc;

    public Sim(int subId, int slot, String name, String mccMnc) {
        this.subId = subId;
        this.slot = slot;
        this.name = name;
        this.mccMnc = mccMnc;
    }
}
