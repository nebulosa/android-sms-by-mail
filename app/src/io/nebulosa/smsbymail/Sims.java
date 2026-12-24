package io.nebulosa.smsbymail;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;

import io.nebulosa.smsbymail.core.Sim;

import java.util.ArrayList;
import java.util.List;

/** The SIMs in the phone now, as far as an ordinary app may know them (docs/design.md). */
final class Sims {
    private Sims() {}

    static boolean allowed(Context c) {
        return c.checkSelfPermission(Manifest.permission.READ_PHONE_STATE)
                == PackageManager.PERMISSION_GRANTED;
    }

    static List<Sim> present(Context c) {
        List<Sim> sims = new ArrayList<>();
        if (!allowed(c)) {
            return sims;
        }
        List<SubscriptionInfo> active =
                c.getSystemService(SubscriptionManager.class).getActiveSubscriptionInfoList();
        if (active == null) {
            return sims;
        }
        for (SubscriptionInfo i : active) {
            String mcc = i.getMccString();
            String mnc = i.getMncString();
            sims.add(new Sim(i.getSubscriptionId(), i.getSimSlotIndex(), name(i),
                    mcc == null || mnc == null ? "" : mcc + mnc));
        }
        return sims;
    }

    /** Null when the system does not list it, or when that permission is missing. */
    static Sim find(Context c, int subId) {
        for (Sim s : present(c)) {
            if (s.subId == subId) {
                return s;
            }
        }
        return null;
    }

    private static String name(SubscriptionInfo i) {
        String carrier = i.getCarrierName() == null ? "" : i.getCarrierName().toString().trim();
        String display = i.getDisplayName() == null ? "" : i.getDisplayName().toString().trim();
        if (carrier.isEmpty()) {
            return display;
        }
        return display.isEmpty() || display.equalsIgnoreCase(carrier)
                ? carrier : display + " (" + carrier + ")";
    }
}
