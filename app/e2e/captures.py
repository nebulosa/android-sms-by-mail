"""A picture of every screen in every state, light and dark, in one language, with made-up data.

Usage: captures.py es|en. The pictures go to out/LANGUAGE-NAME-light.png and -dark.png.
"""
import datetime, re, sys, time, traceback
import xml.etree.ElementTree as ET
import e2e
from e2e import (DIR, PASSWORD, PKG, adb, address, allow, booted, fill, kill, net, nodes, paste,
                 reboot, screen, server, settings_screen, sh, shot, sms, sql, tap, toggle, top,
                 trust_test_ca, until)

LANG = sys.argv[1]
ME, FAMILY = ("yo@example.com", "familia@example.com") if LANG == "es" else (
    "me@example.com", "family@example.com")
W = {e.get("name"): (e.text or "").replace("\\n", "\n").replace("\\'", "'") for e in ET.parse(
    "res/values%s/strings.xml" % ("" if LANG == "en" else "-" + LANG)).iter("string")}
bad = []


def w(name):
    return "^" + re.escape(W[name]) + "$"


def dark(on):
    sh(f"cmd uimode night {'yes' if on else 'no'}")
    time.sleep(2.5)


def both(name, again=None):
    """Light and dark; a dialog goes away with the change, so `again` opens it."""
    for theme in ("light", "dark"):
        dark(theme == "dark")
        if again:
            again()
        time.sleep(1)
        shot(f"{LANG}-{name}-{theme}")
        if again:
            sh("input keyevent BACK")
            time.sleep(1)
    dark(False)


def big(name):
    sh("settings put system font_scale 1.3")
    dark(True)
    shot(f"{LANG}-{name}-big-dark")
    dark(False)
    sh("settings put system font_scale 1.0")
    time.sleep(3)


def buttons(name, again=None):
    """With the three buttons at the bottom instead of the line of the gestures."""
    navigation("threebutton")
    if again:
        again()
    shot(f"{LANG}-{name}-buttons")
    if again:
        sh("input keyevent BACK")
    navigation("gestural")


def navigation(kind):
    sh("cmd overlay enable-exclusive --category com.android.internal.systemui.navbar." + kind)
    time.sleep(4)


def scrolled(name):
    both(name)
    for theme in ("light", "dark"):
        dark(theme == "dark")
        for _ in range(3):
            sh("input swipe 360 1300 360 400 200")
        time.sleep(1)
        shot(f"{LANG}-{name}-end-{theme}")
    dark(False)


def smtp_form():
    for key, value in {"f_host": "10.0.2.2", "f_port": "2465", "f_user": "u",
                       "f_password": PASSWORD, "f_from": ME}.items():
        fill(W[key], value)


def phone():
    names = ("Personal", "Trabajo") if LANG == "es" else ("Personal", "Work")
    sh("settings put global sysui_demo_allowed 1; settings put global auto_time 0; "
       "settings put system time_12_24 24; cmd alarm set-timezone Etc/GMT+6", check=False)
    sql(f"update siminfo set display_name='{names[0]}', name_source=2 where _id=1")
    sh("setprop persist.radio.multisim.config dsds")
    reboot()
    time.sleep(15)
    e2e.tools()
    adb("push", "build/e2e/simdex/classes.dex", "/data/local/tmp/addsim.dex")
    sh("CLASSPATH=/data/local/tmp/addsim.dex app_process / AddSim "
       f"{names[1]} 2>&1; true")
    time.sleep(3)
    adb("install", "build/sms-by-mail.apk")
    sh(f"cmd locale set-app-locales {PKG} --locales {LANG}")
    # A morning, so that everything is from today. Tomorrow's: the certificates are from now, and a
    # phone that is still in an earlier hour does not take them as valid.
    tomorrow = datetime.datetime.now() + datetime.timedelta(days=1)
    sh(f"date {tomorrow:%m%d}0720{tomorrow:%Y}")


def clock(at):
    sh(f"date $(date +%m%d){at}$(date +%Y)")


def consent():
    top()
    both("01-consent")
    big("01-consent")
    buttons("01-consent")
    tap(w("agree"))
    time.sleep(1.5)
    shot(f"{LANG}-02-android-asks-light")
    tap("^Don.t allow$")
    time.sleep(1)
    shot(f"{LANG}-03-blocked-help-light")
    tap(w("close"))


def steps():
    both("04-step1-sms")
    tap(w("allow_sms"))
    until("the second question", lambda: "phone calls" in screen() or tap("^Allow$"), 30)
    tap("^Don.t allow$")
    tap(w("close"))
    both("05-step1-phone")
    tap(w("allow_phone")); allow()
    both("051-step1-inbox")
    buttons("051-step1-inbox")
    tap(w("inbox_yes"))
    until("the other question", lambda: W["ask_notices"] in screen(), 15)
    both("052-step1-notices")
    tap(w("notices_yes")); allow()
    both("06-step2-server")
    big("06-step2-server")
    buttons("06-step2-server")
    # What is typed for the password does not outlive the change to dark, on purpose.
    for theme in ("dark", "light"):
        dark(theme == "dark")
        smtp_form()
        shot(f"{LANG}-07-step2-filled-{theme}")
        tap(w("try_server"))
        until("the reason", lambda: W["try_failed"] in screen(), 40)
        time.sleep(1)
        shot(f"{LANG}-07-step2-refused-{theme}")
    tap(w("save_anyway"))
    until("the SIMs", lambda: W["ask_sims"] in screen(), 15)
    both("08-step3-sims-off")
    both("09-sheet-first", lambda: toggle(0))
    buttons("09-sheet-first", lambda: toggle(0))
    toggle(0)
    address(ME)
    time.sleep(2)
    both("10-step3-sims-on")
    tap(w("send_test"))
    until("the reason", lambda: W["test_failed"] in screen(), 40)
    both("11-step3-test-failed")
    trust_test_ca()
    top()
    tap(w("send_test"))
    until("the test", lambda: W["check_mail"] in screen(), 40)
    both("12-step4")
    big("12-step4")
    buttons("12-step4")
    both("13-not-come", lambda: tap(w("it_did_not")))
    tap(w("it_came"))
    time.sleep(1.5)
    both("14-step5-arrival")
    big("14-step5-arrival")
    buttons("14-step5-arrival")
    tap(w("arrival_later"))


def main_list():
    time.sleep(2)
    both("20-main-empty-one-more-thing")
    sh(f"dumpsys deviceidle whitelist +{PKG}; "
       f"cmd appops set --uid {PKG} AUTO_REVOKE_PERMISSIONS_IF_UNUSED ignore;"
       f"cmd appops set {PKG} AUTO_REVOKE_PERMISSIONS_IF_UNUSED ignore")
    top()
    both("21-main-unproved")
    clock("0725")
    sh("input keyevent HOME")
    for at, who in (("0730", "5550101"), ("0847", "5550102")):
        clock(at)
        n = len(server.mails)
        sms("x marker", who)
        until("mail", lambda: len(server.mails) > n, 60)
    clock("0912")
    sms("x marker", "5550103")
    time.sleep(6)
    top()
    both("22-main-fine")
    big("22-main-fine")
    buttons("22-main-fine")
    both("23-detail-sent", lambda: tap("^555-?0103$|5550103"))


def sims():
    top(); tap(w("your_sims"))
    both("30-sims")
    paste(f"rule.9=|{'SIM anterior' if LANG == 'es' else 'Old SIM'}|{FAMILY}")
    top(); tap(w("your_sims"))
    both("31-sims-one-away")
    big("31-sims-one-away")
    both("32-sheet", lambda: toggle(1))
    buttons("32-sheet", lambda: toggle(1))
    both("33-forget", lambda: tap(w("forget")))


def settings():
    settings_screen()
    scrolled("40-settings")
    top(); settings_screen()
    both("41-other-options", lambda: tap(w("s_rest")))
    buttons("41-other-options", lambda: tap(w("s_rest")))
    tap(w("s_smtp"))
    both("43-server")
    buttons("43-server")
    settings_screen()
    tap(w("diagnosis"))
    both("42-diagnosis")
    buttons("42-diagnosis")


def troubles():
    server.up = False
    for who in ("5550104", "5550105"):
        sms("x marker", who)
    until("tries", lambda: re.search("failedSessions=[1-9]", sh(f"cat {DIR}/stats")), 60)
    top()
    both("50-server-down")
    net(False)
    time.sleep(6)
    top()
    both("51-offline")
    big("51-offline")
    net(True)
    time.sleep(8)
    server.up = True
    paste("smtp.password=not-the-one")
    until("refused", lambda: "loginRefused=1" in sh(f"cat {DIR}/stats"), 90)
    top()
    both("52-login-refused")
    big("52-login-refused")
    paste(f"smtp.password={PASSWORD}")
    until("all out", lambda: "state=PENDING" not in e2e.files(), 60)
    server.refuse = True
    sms("x marker", "5550106")
    until("refused", lambda: "attempts=1" in e2e.files(), 60)
    top()
    both("54-refused")
    both("55-detail-refused", lambda: tap("^555-?0106$|5550106"))
    server.refuse = False


def late():
    """The phone did not tell the app: found in the inbox, sent late, and said on the phone."""
    sh("input keyevent HOME")
    e2e.fake(1, "5550107", "x marker", told=False, ago=600)
    n = len(server.mails)
    until("the late mail", lambda: len(server.mails) > n, 90)
    print(server.mails[-1])
    top()
    until("the warning", lambda: W["h_blocked"] in screen(), 90)
    both("56-blocked")
    big("56-blocked")
    both("57-detail-late", lambda: tap("^555-?0107$|5550107"))
    sh("cmd statusbar expand-notifications"); time.sleep(2)
    shot(f"{LANG}-58-notification")
    sh("cmd statusbar collapse")


def nothing_works():
    top(); tap(w("your_sims"))
    tap(w("forget")); tap(w("yes"))
    time.sleep(1)
    toggle(0)
    top()
    both("60-no-sim-on")
    sh(f"pm revoke {PKG} android.permission.RECEIVE_SMS")
    top()
    assert W["h_no_sms"] in screen(), screen()
    both("61-no-sms-permission")
    sh(f"pm grant {PKG} android.permission.RECEIVE_SMS")
    sh(f"echo damaged-beyond-reading > {DIR}/settings")
    kill()
    top()
    both("62-settings-lost")


booted()
for part in (phone, consent, steps, main_list, sims, settings, troubles, late, nothing_works):
    try:
        part()
        print("OK", part.__name__, flush=True)
    except Exception:
        bad.append(part.__name__)
        shot(f"{LANG}-fail-{part.__name__}")
        print("FAIL", part.__name__, traceback.format_exc(), flush=True)
crashes = sh("dumpsys dropbox --print data_app_crash; dumpsys dropbox --print data_app_anr")
if PKG in crashes:
    bad.append("crash")
    print(crashes[-6000:])
print("failed:", bad)
sys.stdout.flush()
adb("emu", "kill", check=False)
e2e.os._exit(len(bad))
