package io.nebulosa.smsbymail;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.io.IOException;

/** After a reboot or an update of this app: alarms are gone, so everything is set up again. */
public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (Early.locked(context)) {
            Early.start(context, intent.getAction());
            return;
        }
        try {
            Engine.get(context).log("started by " + intent.getAction());
        } catch (IOException e) {
            throw new IllegalStateException("no storage", e);
        }
        KeepService.start(context);
        Work.arm(context);
    }
}
