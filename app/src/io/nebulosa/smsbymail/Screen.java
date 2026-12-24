package io.nebulosa.smsbymail;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import io.nebulosa.smsbymail.core.Config;
import io.nebulosa.smsbymail.core.Format;
import io.nebulosa.smsbymail.core.Item;
import io.nebulosa.smsbymail.core.Sim;
import io.nebulosa.smsbymail.core.Stats;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * What the screens share: a bar on top, a page that scrolls, buttons that stay at the bottom, and
 * a look at the state every few seconds that builds the page again only when something changed.
 */
abstract class Screen extends Activity {
    static final int ASK_SMS = 1;
    static final int ASK_PHONE = 2;
    static final int ASK_INBOX = 3;
    static final int ASK_NOTICES = 4;
    private static int open;
    private static final long REFRESH_MS = 3000;
    private static final int LOG_LINES = 40;

    /** Everything the screens show, read away from the main thread. */
    static final class Snapshot {
        /** Null when the settings cannot be read. */
        Config config;
        List<Sim> sims;
        List<Item> items;
        int damaged;
        Stats stats;
        List<String> log;
        boolean sms;
        boolean phone;
        boolean battery;
        boolean kept;
        boolean online;
        /** The person said yes to looking in the inbox, and Android lets the app. */
        boolean inbox;
        boolean notices;
        /** All of the above as text: the page is built again when it changes. */
        String key;

        Config configOrEmpty() {
            return config == null ? Config.EMPTY : config;
        }

        int waiting() {
            int n = 0;
            for (Item i : items) {
                n += i.isDone() ? 0 : 1;
            }
            return n;
        }
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Runnable refresh = this::refresh;
    private String shown = "";
    private LinearLayout root;
    private ScrollView scroll;

    Look look;
    LinearLayout bar;
    LinearLayout page;
    LinearLayout foot;
    /** The last one read; null until the first. */
    Snapshot now;

    /** Fills bar, page and foot, which are empty. */
    abstract void build(Snapshot s);

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        Configuration only = new Configuration();
        only.setLocales(Words.language(base));
        // 0 leaves the size of the letters as the phone has it.
        only.fontScale = 0;
        applyOverrideConfiguration(only);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        look = new Look(this);
        root = look.column();
        root.setBackgroundColor(getColor(R.color.back));
        root.setFitsSystemWindows(true);
        bar = look.column();
        root.addView(bar);
        page = look.column();
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.addView(page);
        root.addView(scroll, new LinearLayout.LayoutParams(Look.MATCH, 0, 1));
        foot = look.column();
        foot.setPadding(look.dp(16), look.dp(8), look.dp(16), look.dp(8));
        root.addView(foot);
        setContentView(root);
    }

    /** Whether the person has the app in front: what works then proves little. */
    static boolean open() {
        return open > 0;
    }

    @Override
    protected void onStart() {
        super.onStart();
        open++;
    }

    @Override
    protected void onStop() {
        open--;
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refresh);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        worker.shutdown();
        super.onDestroy();
    }

    // ---- The state ----

    void refresh() {
        handler.removeCallbacks(refresh);
        worker.execute(() -> {
            Snapshot s = read();
            runOnUiThread(() -> show(s));
        });
        handler.postDelayed(refresh, REFRESH_MS);
    }

    private void show(Snapshot s) {
        now = s;
        if (!s.key.equals(shown)) {
            shown = s.key;
            rebuild();
        }
    }

    /** Builds the page again from what is known. */
    void rebuild() {
        if (now == null) {
            return;
        }
        bar.removeAllViews();
        page.removeAllViews();
        foot.removeAllViews();
        build(now);
        foot.setVisibility(foot.getChildCount() == 0 ? View.GONE : View.VISIBLE);
    }

    void toTop() {
        scroll.scrollTo(0, 0);
    }

    Engine engine() {
        try {
            return Engine.get(this);
        } catch (IOException e) {
            throw new IllegalStateException("no storage", e);
        }
    }

    private Snapshot read() {
        Engine engine = engine();
        Snapshot s = new Snapshot();
        try {
            s.config = engine.settings.load();
        } catch (SettingsStore.Unreadable e) {
            // The strip says it; the send job writes down why.
            s.config = null;
        }
        s.sims = Sims.present(this);
        s.stats = engine.stats;
        s.sms = has(Manifest.permission.RECEIVE_SMS);
        s.phone = Sims.allowed(this);
        s.battery = getSystemService(PowerManager.class)
                .isIgnoringBatteryOptimizations(getPackageName());
        s.kept = getPackageManager().isAutoRevokeWhitelisted();
        s.inbox = Inbox.allowed(this);
        s.online = Trouble.online(this);
        s.notices = Trouble.mayTell(this);
        StringBuilder key = new StringBuilder();
        try {
            s.items = engine.queue.all();
            s.damaged = engine.queue.damaged();
            s.log = engine.journal.lines(LOG_LINES);
        } catch (IOException e) {
            throw new IllegalStateException("the storage cannot be read", e);
        }
        for (Item i : s.items) {
            key.append(i.id);
            for (Item.Delivery d : i.deliveries) {
                key.append(d.to).append(d.sentAt).append(d.error).append(d.refused());
            }
        }
        for (Sim sim : s.sims) {
            key.append(sim.subId).append(sim.slot).append(sim.name).append(sim.mccMnc);
        }
        s.key = key.append(s.config == null ? "?" : s.config.toText(true)).append(s.stats.text())
                .append(s.log).append(s.sms).append(s.phone).append(s.battery)
                .append(s.kept).append(s.online).append(s.inbox).append(s.notices).append(s.damaged)
                .append(Format.date("yyyyMMdd", System.currentTimeMillis(),
                        TimeZone.getDefault())).toString();
        return s;
    }

    boolean save(Config config) {
        try {
            engine().save(now == null || now.config == null ? config : now.config, config);
        } catch (IOException | GeneralSecurityException e) {
            say(words(R.string.not_saved, e.getClass().getSimpleName()));
            return false;
        }
        Work.now(this);
        refresh();
        return true;
    }

    /** Remembers a number of the state; a disk that fails is said and stops nothing. */
    void remember(String key, long value) {
        try {
            engine().stats.set(key, value);
        } catch (IOException e) {
            say(words(R.string.not_saved, e.getClass().getSimpleName()));
        }
        refresh();
    }

    // ---- Permissions ----

    boolean has(String permission) {
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    void askSms() {
        requestPermissions(new String[] {Manifest.permission.RECEIVE_SMS}, ASK_SMS);
    }

    void askPhone() {
        requestPermissions(new String[] {Manifest.permission.READ_PHONE_STATE}, ASK_PHONE);
    }

    /** Yes or no to looking in the inbox for what the phone did not tell. */
    void inbox(boolean yes) {
        if (yes && !Inbox.granted(this)) {
            requestPermissions(new String[] {Manifest.permission.READ_SMS}, ASK_INBOX);
            return;
        }
        try {
            engine().stats.lookInInbox(yes, System.currentTimeMillis());
        } catch (IOException e) {
            say(words(R.string.not_saved, e.getClass().getSimpleName()));
            return;
        }
        if (yes) {
            KeepService.inboxAllowed(this);
            Work.watchInbox(this);
            Sender.run(this, () -> {});
        }
        refresh();
    }

    /** After a second no Android asks nothing any more; its settings remain. */
    void askNotices() {
        if (engine().stats.get(Stats.NOTICES) == 1
                && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
            startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
            return;
        }
        requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, ASK_NOTICES);
    }

    /** To the maker's own manager of apps, when this phone has one that is known. */
    void openMaker(Maker maker) {
        if (maker.screen != null) {
            try {
                startActivity(maker.screen);
                return;
            } catch (ActivityNotFoundException | SecurityException e) {
                engine().log("the screen of " + maker.name + " does not open: "
                        + e.getClass().getSimpleName());
            }
        }
        say(words(R.string.maker_closed, maker.name));
    }

    void askBattery() {
        open(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
    }

    void askUnused() {
        open(Intent.ACTION_AUTO_REVOKE_PERMISSIONS);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        super.onRequestPermissionsResult(code, names, results);
        if (results.length == 0) {
            return;
        }
        if (code == ASK_INBOX && results[0] == PackageManager.PERMISSION_GRANTED) {
            inbox(true);
            return;
        }
        if (code == ASK_NOTICES) {
            // A no is an answer too: the screen goes on warning.
            remember(Stats.NOTICES, 1);
            return;
        }
        if (results[0] == PackageManager.PERMISSION_GRANTED) {
            granted(code);
            return;
        }
        new AlertDialog.Builder(this).setTitle(R.string.blocked_title)
                .setMessage(code != ASK_PHONE ? R.string.blocked_sms : R.string.blocked_phone)
                .setPositiveButton(R.string.open_settings,
                        (d, w) -> open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS))
                .setNegativeButton(R.string.close, null).show();
    }

    void granted(int code) {}

    // ---- Small pieces ----

    String words(int id, Object... args) {
        return Words.get(this, id, args);
    }

    /** The name of the screen, a way back unless it is the first, and an icon at the end. */
    void top(CharSequence title, boolean back, int icon, int iconSays, Runnable action) {
        LinearLayout t = look.row();
        t.setPadding(look.dp(back ? 4 : 16), look.dp(4), look.dp(4), look.dp(4));
        t.setMinimumHeight(look.dp(56));
        if (back) {
            t.addView(tool(R.drawable.i_back, R.string.back, this::finish));
        }
        TextView name = look.medium(title, 20, R.color.text);
        name.setAccessibilityHeading(true);
        LinearLayout.LayoutParams p = look.rest();
        p.setMarginStart(look.dp(back ? 2 : 0));
        t.addView(name, p);
        if (icon != 0) {
            t.addView(tool(icon, iconSays, action));
        }
        bar.addView(t);
    }

    private View tool(int icon, int says, Runnable action) {
        ImageView i = look.icon(icon, 24, R.color.muted);
        i.setLayoutParams(look.size(look.dp(48), look.dp(48)));
        i.setPadding(look.dp(10), look.dp(10), look.dp(10), look.dp(10));
        i.setContentDescription(words(says));
        look.tappable(i, null, 24, action);
        return i;
    }

    /** The margins of a page of cards. */
    void margins(int side, int top) {
        page.setPadding(look.dp(side), look.dp(top), look.dp(side), look.dp(16));
        page.setGravity(Gravity.NO_GRAVITY);
    }

    View go() {
        return look.icon(R.drawable.i_go, 24, R.color.muted);
    }

    void open(String action) {
        startActivity(new Intent(action, Uri.fromParts("package", getPackageName(), null)));
    }

    void go(Class<? extends Activity> screen) {
        startActivity(new Intent(this, screen));
    }

    void browse(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException e) {
            // No browser: the address itself is what there is to give.
            say(url);
        }
    }

    void say(CharSequence message) {
        if (isDestroyed()) {
            return;
        }
        new AlertDialog.Builder(this).setMessage(message).setPositiveButton(R.string.ok, null)
                .show();
    }

    void confirm(CharSequence question, Runnable yes) {
        new AlertDialog.Builder(this).setMessage(question)
                .setPositiveButton(R.string.yes, (d, w) -> yes.run())
                .setNegativeButton(R.string.no, null).show();
    }

    /** The hour alone for today, the day too for any other: as this phone writes them. */
    String when(long at) {
        String time = DateFormat.getTimeFormat(this).format(new Date(at));
        return android.text.format.DateUtils.isToday(at) ? time
                : DateFormat.getDateFormat(this).format(new Date(at)) + " " + time;
    }

    String hour(long at) {
        return DateFormat.getTimeFormat(this).format(new Date(at));
    }
}
