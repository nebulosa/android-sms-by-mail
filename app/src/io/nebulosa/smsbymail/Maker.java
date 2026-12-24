package io.nebulosa.smsbymail;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;

/**
 * The managers with which makers stop apps on their own, beside what Android does. No app can see
 * how one is set, only that it is there: so it is offered, never demanded.
 */
final class Maker {
    /** What people call it, its package, and the screens it had in one version or another. */
    private static final String[][] KNOWN = {
        {"DuraSpeed", "com.mediatek.duraspeed",
            "com.mediatek.duraspeed.view.RunningBoosterMainActivity",
            "com.mediatek.duraspeed.view.DuraSpeedMainActivity"},
        {"Honor", "com.hihonor.systemmanager",
            "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"},
        {"Huawei", "com.huawei.systemmanager",
            "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity",
            "com.huawei.systemmanager.optimize.process.ProtectActivity"},
        {"Xiaomi", "com.miui.securitycenter",
            "com.miui.permcenter.autostart.AutoStartManagementActivity"},
        {"Samsung", "com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity",
            "com.samsung.android.sm.ui.battery.BatteryActivity"},
        {"Oppo", "com.coloros.safecenter",
            "com.coloros.safecenter.permission.startup.StartupAppListActivity",
            "com.coloros.safecenter.startupapp.StartupAppListActivity"},
        {"Oppo", "com.oplus.battery"},
        {"OnePlus", "com.oneplus.security",
            "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"},
        {"Vivo", "com.vivo.permissionmanager",
            "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"},
        {"Tecno", "com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity"},
        {"Asus", "com.asus.mobilemanager", "com.asus.mobilemanager.autostart.AutoStartActivity",
            "com.asus.mobilemanager.MainActivity"}};

    final String name;
    /** Its screen, or null when it does not let other apps open it. */
    final Intent screen;

    private Maker(String name, Intent screen) {
        this.name = name;
        this.screen = screen;
    }

    /** The one of this phone, or null when none is known. */
    static Maker here(Context c) {
        PackageManager pm = c.getPackageManager();
        for (String[] k : KNOWN) {
            try {
                pm.getPackageInfo(k[1], 0);
            } catch (PackageManager.NameNotFoundException e) {
                continue;
            }
            for (int i = 2; i < k.length; i++) {
                ComponentName at = new ComponentName(k[1], k[i]);
                if (opens(c, pm, at)) {
                    return new Maker(k[0], new Intent().setComponent(at));
                }
            }
            return new Maker(k[0], pm.getLaunchIntentForPackage(k[1]));
        }
        return null;
    }

    /**
     * MediaTek's manager refuses to start the services of an app whose process ended, jobs and
     * Android's own restart of a service included, and each time marks the app as stopped, which
     * costs it the start after a reboot. It does let an alarm of the app through. Where it is,
     * nothing asks for a service while the process is gone.
     */
    static boolean refusesServices(Context c) {
        try {
            return c.getPackageManager().getApplicationInfo(KNOWN[0][1], 0).enabled;
        } catch (PackageManager.NameNotFoundException e) {
            return false; // this phone has no such manager
        }
    }

    private static boolean opens(Context c, PackageManager pm, ComponentName at) {
        try {
            ActivityInfo a = pm.getActivityInfo(at, 0);
            return a.exported && a.isEnabled() && (a.permission == null
                    || c.checkSelfPermission(a.permission) == PackageManager.PERMISSION_GRANTED);
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }
}
