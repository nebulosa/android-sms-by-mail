package io.nebulosa.smsbymail;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.Process;

import io.nebulosa.smsbymail.core.Arrivals;
import io.nebulosa.smsbymail.core.Config;
import io.nebulosa.smsbymail.core.Format;
import io.nebulosa.smsbymail.core.Router;
import io.nebulosa.smsbymail.core.Rule;
import io.nebulosa.smsbymail.core.Setup;
import io.nebulosa.smsbymail.core.Sim;
import io.nebulosa.smsbymail.core.Stats;
import io.nebulosa.smsbymail.core.TransportException;

import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;

/**
 * What can be set from a computer when nobody can touch the screen, with "adb shell content":
 * <pre>
 * content write --uri content://io.nebulosa.smsbymail/settings &lt; settings.txt
 * content call --uri content://io.nebulosa.smsbymail --method server
 * content call --uri content://io.nebulosa.smsbymail --method sims
 * content call --uri content://io.nebulosa.smsbymail --method sim --arg "1 on me@example.com"
 * content call --uri content://io.nebulosa.smsbymail --method sim --arg "1 off"
 * content write --uri content://io.nebulosa.smsbymail/compare &lt; lines-like-1-me@example.com
 * content call --uri content://io.nebulosa.smsbymail --method compare
 * content call --uri content://io.nebulosa.smsbymail --method early --arg on
 * content call --uri content://io.nebulosa.smsbymail --method agree
 * </pre>
 * The settings come by a pipe, so the password is in no command line and no file of the phone. No
 * answer holds it, nor a whole address: to know that one was typed well, "compare" takes lines with
 * a slot and its addresses and says "same" or "different" for each. On a new phone nothing goes out
 * before "agree", so that comes last. The number is the slot, as on the screen; what is kept is the
 * SIM that is in it now. The manifest asks for a permission that the shell has, and here nobody but
 * the shell gets through, not even an app somebody gave that permission to.
 */
public final class Door extends ContentProvider {
    private static final int MOST = 64 * 1024;
    private static final long DAY = 24 * 60 * 60 * 1000L;
    private static final long WAIT_MS = 10 * 1000L;

    private final Object lock = new Object();
    private boolean writing;
    private String wrote = "";

    @Override
    public boolean onCreate() {
        return true;
    }

    private static void onlyTheShell() {
        int who = Binder.getCallingUid();
        if (who != Process.SHELL_UID && who != Process.ROOT_UID) {
            throw new SecurityException("only for adb");
        }
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        onlyTheShell();
        boolean compare = "/compare".equals(uri.getPath());
        if (!compare && !"/settings".equals(uri.getPath()) || !mode.startsWith("w")) {
            throw new FileNotFoundException("only settings and compare, and only to write them");
        }
        try {
            ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createReliablePipe();
            synchronized (lock) {
                writing = true;
            }
            new Thread(() -> take(pipe[0], compare), "door").start();
            return pipe[1];
        } catch (IOException e) {
            throw new FileNotFoundException(e.getClass().getSimpleName());
        }
    }

    private void take(ParcelFileDescriptor from, boolean compare) {
        String said;
        try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(from)) {
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            byte[] some = new byte[4096];
            for (int n = in.read(some); n > 0 && all.size() <= MOST; n = in.read(some)) {
                all.write(some, 0, n);
            }
            if (all.size() == 0 || all.size() > MOST) {
                said = "NOTHING CHANGED: empty or too long";
            } else {
                Engine e = Engine.get(getContext());
                Config before = e.settings.load();
                String text = new String(all.toByteArray(), StandardCharsets.UTF_8);
                if (compare) {
                    said = compare(getContext(), before, text);
                } else {
                    e.save(before, before.edited(text));
                    Work.now(getContext());
                    said = "saved";
                }
            }
        } catch (Config.BadConfig e) {
            said = "NOTHING CHANGED: " + e.getMessage(); // the line and the key, never the value
        } catch (SettingsStore.Unreadable | IOException | GeneralSecurityException e) {
            said = "FAILED: " + e.getClass().getSimpleName();
        }
        synchronized (lock) {
            writing = false;
            wrote = said;
            lock.notifyAll();
        }
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        onlyTheShell();
        String said;
        // From here on it is the app that asks, for its own SIMs and its own inbox.
        long who = Binder.clearCallingIdentity();
        try {
            said = answer(getContext(), Engine.get(getContext()), method,
                    arg == null ? new String[0] : arg.trim().split(" +"));
        } catch (SettingsStore.Unreadable | IOException | GeneralSecurityException x) {
            said = "FAILED: " + x.getClass().getSimpleName();
        } finally {
            Binder.restoreCallingIdentity(who);
        }
        Bundle b = new Bundle();
        b.putString("answer", said);
        return b;
    }

    private String answer(Context c, Engine e, String method, String[] args)
            throws SettingsStore.Unreadable, IOException, GeneralSecurityException {
        String wrong = null;
        switch (method) {
            case "server":
                return server(e);
            case "compare":
                return written();
            case "sims":
                break;
            case "sim":
                wrong = sim(c, e, args);
                break;
            case "early":
                return early(c, e, args);
            case "agree":
                Setup.agreed(e.stats, e.settings.load(), System.currentTimeMillis());
                if (Inbox.granted(c)) {
                    e.stats.lookInInbox(true, System.currentTimeMillis());
                }
                if (Trouble.mayTell(c)) {
                    e.stats.set(Stats.NOTICES, 1);
                }
                e.log("agreed from a computer");
                KeepService.start(c);
                Sender.run(c, () -> {});
                return "agreed";
            default:
                wrong = "say: server, sims, sim, compare, early or agree";
        }
        return wrong == null ? sims(c, e.settings.load()) : "NOTHING CHANGED: " + wrong;
    }

    /** What became of the settings that were written, and whether the server takes them. */
    private String server(Engine e) throws SettingsStore.Unreadable {
        String last = written();
        Config config = e.settings.load();
        String why = "it works";
        if (!config.canSend()) {
            why = "not set up";
        } else {
            try {
                Sender.transport(config, e.texts, (int) WAIT_MS).check();
            } catch (TransportException x) {
                why = x.getMessage();
            } catch (IOException goodbye) {
                e.log("the server closed the test badly: " + goodbye);
            }
        }
        return (last.isEmpty() ? "" : "settings: " + last + "; ") + "server: "
                + Early.masked(why);
    }

    /** What became of what came by the pipe, once it is all there. */
    private String written() {
        synchronized (lock) {
            long end = System.currentTimeMillis() + WAIT_MS;
            while (writing && System.currentTimeMillis() < end) {
                try {
                    lock.wait(WAIT_MS);
                } catch (InterruptedException x) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            return writing ? "still coming" : wrote;
        }
    }

    private static String compare(Context c, Config config, String text) {
        StringBuilder b = new StringBuilder();
        for (String line : text.trim().split("\\s*\n\\s*")) {
            String[] f = line.split(" +", 2);
            Rule r = null;
            for (Sim s : Sims.present(c)) {
                if (f[0].equals(String.valueOf(s.slot + 1))) {
                    r = Router.route(s.subId, s, config.rules).rule;
                }
            }
            boolean same = f.length == 2 && r != null && new TreeSet<>(r.to).equals(
                    new TreeSet<>(Arrays.asList(f[1].trim().split(","))));
            b.append(b.length() == 0 ? "" : "; ").append("slot ").append(f[0])
                    .append(same ? ": same" : ": different");
        }
        return b.toString();
    }

    private static String early(Context c, Engine e, String[] args) throws IOException {
        String wrong = "";
        if (args.length == 1 && args[0].matches("on|off")) {
            Early.set(c, e, args[0].equals("on"));
        } else if (args.length != 0) {
            wrong = "NOTHING CHANGED: say: on, or: off; ";
        }
        return wrong + "sending before the unlock: " + (Early.on(c) ? "ON" : "OFF")
                + (Inbox.allowed(c) ? "" : ", the app may not look in the inbox");
    }

    /** @return what is wrong, or null when it is done */
    private static String sim(Context c, Engine e, String[] args)
            throws SettingsStore.Unreadable, IOException, GeneralSecurityException {
        boolean on = (args.length == 3 || args.length == 4) && args[1].equals("on");
        if (!on && !(args.length == 2 && args[1].equals("off"))) {
            return "say: SLOT on ADDRESS[,ADDRESS] [SINCE], or: SLOT off";
        }
        Sim sim = null;
        for (Sim s : Sims.present(c)) {
            sim = args[0].equals(String.valueOf(s.slot + 1)) ? s : sim;
        }
        if (sim == null) {
            return "no SIM in slot " + args[0];
        }
        long now = System.currentTimeMillis();
        long since = now;
        if (args.length == 4) {
            // For a phone where another copy of the app forwarded it until that moment.
            since = args[3].matches("[0-9]{13}") ? Long.parseLong(args[3]) : 0;
            if (since > now || since < now - DAY) {
                return "since when: in milliseconds, and of the last day";
            }
        }
        Config before = e.settings.load();
        Config after = before.switchedOff(sim.subId);
        if (on) {
            List<String> to = new ArrayList<>();
            for (String a : args[2].split(",", -1)) {
                if (!Config.isAddress(a)) {
                    return "that is not an address";
                }
                if (!to.contains(a)) {
                    to.add(a);
                }
            }
            // Before it is on: whoever does this can still find that an address is wrong.
            e.stats.waitForConsent();
            after = before.withRule(new Rule(sim.subId, sim.mccMnc, sim.name, to));
        }
        e.save(before, after);
        if (args.length == 4) {
            Arrivals.onSince(e.stats, sim.subId, since);
            Early.mirror(c, e);
        }
        e.log("SIM in slot " + args[0] + " switched " + args[1] + " from a computer");
        Work.now(c);
        return null;
    }

    private static String sims(Context c, Config config) {
        StringBuilder b = new StringBuilder();
        for (Sim s : Sims.present(c)) {
            Rule r = Router.route(s.subId, s, config.rules).rule;
            b.append(b.length() == 0 ? "" : "; ").append("slot ").append(s.slot + 1)
                    .append(": ").append(s.name).append(", subscription ").append(s.subId)
                    .append(r == null ? ": OFF" : ": ON ->");
            if (r != null) {
                for (String to : r.to) {
                    b.append(' ').append(Format.mask(to));
                }
            }
        }
        return b.toString();
    }

    // ---- It is no database ----

    @Override
    public Cursor query(Uri uri, String[] what, String where, String[] args, String order) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String where, String[] args) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String where, String[] args) {
        return 0;
    }
}
