package io.nebulosa.smsbymail;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Telephony;
import android.telephony.SmsMessage;
import android.telephony.SubscriptionManager;

import io.nebulosa.smsbymail.core.Arrivals;
import io.nebulosa.smsbymail.core.Config;
import io.nebulosa.smsbymail.core.Format;
import io.nebulosa.smsbymail.core.Intake;
import io.nebulosa.smsbymail.core.Msg;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * An SMS arrived. The system starts the app for this even when it is not running. The message is
 * on disk before this returns; then it is sent right away if it can be.
 */
public final class SmsReceiver extends BroadcastReceiver {
    /** Those of this process: the service listens too, and each SMS is told twice. */
    private static final Set<String> told = new LinkedHashSet<>();

    private final String by;

    /** The one of the manifest. */
    public SmsReceiver() {
        this("manifest");
    }

    /** @param by who listens, for the log */
    SmsReceiver(String by) {
        this.by = by;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Telephony.Sms.Intents.SMS_RECEIVED_ACTION.equals(intent.getAction())) {
            return;
        }
        Engine engine;
        try {
            engine = Engine.get(context);
        } catch (IOException e) {
            throw new IllegalStateException("no storage for the queue", e);
        }
        if (engine.stats.waitsForConsent()) {
            return; // it is in the inbox, and found there if the SIM is on since before it came
        }
        SmsMessage[] parts = Telephony.Sms.Intents.getMessagesFromIntent(intent);
        if (parts == null || parts.length == 0 || parts[0] == null) {
            engine.report(Msg.err_bad_sms, new IllegalArgumentException("no pdus"));
            return;
        }
        List<String> texts = new ArrayList<>();
        List<byte[]> pdus = new ArrayList<>();
        for (SmsMessage part : parts) {
            texts.add(part.getMessageBody());
            pdus.add(part.getPdu());
        }
        int subId = intent.getIntExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX,
                SubscriptionManager.INVALID_SUBSCRIPTION_ID);
        String id = Format.id(subId, pdus);
        if (!told.add(id)) {
            return;
        }
        if (told.size() > 50) {
            told.remove(told.iterator().next());
        }
        KeepService.start(context);
        Config config = null;
        try {
            config = engine.settings.load();
        } catch (SettingsStore.Unreadable e) {
            engine.report(Msg.err_settings, e);
        }
        try {
            Intake.Outcome outcome = new Intake(engine.queue, engine.stats, engine.texts)
                    .accept(config, subId, Sims.find(context, subId), id,
                    Format.sender(parts[0].getOriginatingAddress(), engine.texts),
                    Format.join(texts), parts[0].getTimestampMillis(),
                    System.currentTimeMillis());
            if (!Screen.open()) {
                Arrivals.arrived(engine.stats, subId, System.currentTimeMillis());
            }
            boolean started = SystemClock.elapsedRealtime()
                    - Process.getStartElapsedRealtime() < 5000;
            engine.log("SMS in, " + parts.length + " part(s), subscription " + subId + ": "
                    + outcome + ", told by the " + by + (started ? ", it started the app" : ""));
            if (outcome == Intake.Outcome.QUEUED || outcome == Intake.Outcome.HELD) {
                // First the job: it stays if this process dies or there is no network.
                Work.now(context);
                Sender.runFrom(this, context);
            }
        } catch (IOException e) {
            told.remove(id);
            engine.report(Msg.err_store_sms, e);
        }
    }
}
