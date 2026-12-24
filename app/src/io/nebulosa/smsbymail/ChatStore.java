package io.nebulosa.smsbymail;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.Telephony.Mms;

import io.nebulosa.smsbymail.core.Chats;
import io.nebulosa.smsbymail.core.Config;
import io.nebulosa.smsbymail.core.Intake;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads the RCS messages that Google Messages keeps in Android's store, among the MMS: they came in,
 * and their transaction is called "proto:". It is no documented interface, only what that app does.
 * The question names the SIMs that are on, as in {@link Inbox}.
 */
final class ChatStore {
    private static final String[] ROW = {Mms._ID, Mms.SUBSCRIPTION_ID, Mms.TRANSACTION_ID, Mms.DATE};
    private static final String RCS = Mms.MESSAGE_BOX + " = " + Mms.MESSAGE_BOX_INBOX + " AND "
            + Mms.MESSAGE_TYPE + " = 132 AND " + Mms.TRANSACTION_ID + " LIKE 'proto:%' AND ";
    /** In the addresses of a message, the one that wrote it. */
    private static final String FROM = Mms.Addr.TYPE + " = 137";
    private static final String NOBODY = "insert-address-token";

    /** Of this process: which ones are being waited for. Only the thread that sends uses it. */
    private static final Chats CHATS = new Chats();

    private ChatStore() {}

    /** @return true when one is being written right now and it is too early to tell */
    static boolean look(Context c, Engine engine, Config config) throws IOException {
        long now = System.currentTimeMillis();
        if (config.rules.isEmpty() || !Inbox.allowed(c)) {
            return false;
        }
        ContentResolver from = c.getContentResolver();
        List<Chats.Row> open = new ArrayList<>();
        try (Cursor q = from.query(Mms.CONTENT_URI, ROW, RCS + Inbox.sims(config), null, Mms._ID)) {
            if (q == null) {
                engine.log("the phone did not show its chats");
                return false;
            }
            Chats.start(engine.stats, q.moveToLast() ? q.getLong(0) : 0, now);
            q.moveToPosition(-1);
            while (q.moveToNext()) {
                Chats.Row r = new Chats.Row(q.getLong(0), q.getInt(1), q.getString(2),
                        q.getLong(3) * 1000);
                if (Chats.isOpen(engine.stats, r)) {
                    open.add(r);
                }
            }
        }
        for (Chats.Row r : open) {
            fill(from, r);
        }
        Intake intake = new Intake(engine.queue, engine.stats, engine.texts);
        for (Chats.Row r : CHATS.ready(open, now)) {
            Intake.Outcome outcome = intake.chat(config, Sims.find(c, r.subId), r, now);
            engine.log("RCS found, subscription " + r.subId + ": " + outcome + ", it came "
                    + (now - r.date) / 1000 + " s ago");
        }
        CHATS.settle(engine.stats);
        return CHATS.fresh;
    }

    private static void fill(ContentResolver from, Chats.Row r) {
        Uri message = Uri.withAppendedPath(Mms.CONTENT_URI, Long.toString(r.row));
        try (Cursor q = from.query(Uri.withAppendedPath(message, "addr"),
                new String[] {Mms.Addr.ADDRESS}, FROM, null, null)) {
            if (q != null && q.moveToFirst() && q.getString(0) != null
                    && !q.getString(0).equals(NOBODY)) {
                r.sender = q.getString(0).trim();
            }
        }
        try (Cursor q = from.query(Uri.withAppendedPath(message, "part"),
                new String[] {Mms.Part.CONTENT_TYPE, Mms.Part.TEXT}, null, null, Mms.Part._ID)) {
            while (q != null && q.moveToNext()) {
                String text = q.getString(1);
                if (!"text/plain".equals(q.getString(0))) {
                    r.parts = true;
                    r.attached = true;
                } else if (text != null && !text.isEmpty()) {
                    r.parts = true;
                    r.text += (r.text.isEmpty() ? "" : "\n") + text;
                }
            }
        }
    }
}
