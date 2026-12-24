package io.nebulosa.smsbymail.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** One known SIM and the addresses its messages go to. */
public final class Rule {
    public final int subId;
    /** The carrier the SIM had when it was assigned: a second check, see {@link Router}. */
    public final String mccMnc;
    public final String label;
    public final List<String> to;

    public Rule(int subId, String mccMnc, String label, List<String> to) {
        this.subId = subId;
        this.mccMnc = mccMnc;
        this.label = label.replaceAll("[|\\p{Cntrl}]+", " ").trim();
        this.to = Collections.unmodifiableList(new ArrayList<>(to));
    }
}
