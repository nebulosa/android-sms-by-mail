package io.nebulosa.smsbymail;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * The time of a retry came, or a few minutes went by, or the alarm of
 * {@link io.nebulosa.smsbymail.core.Soon} rang because the service is gone.
 */
public final class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (Work.SOON.equals(intent.getAction()) && KeepService.lives()) {
            return;
        }
        if (Early.locked(context)) {
            Early.start(context, null);
            Early.runFrom(this, context);
            return;
        }
        Work.at(context, 0);
        KeepService.start(context);
        // First the job: if there is no network now, it is the one that waits for it.
        Work.now(context);
        Sender.runFrom(this, context);
    }
}
