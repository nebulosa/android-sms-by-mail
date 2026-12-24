"""Takes the pictures of the README and docs/setup.md: English, made-up people, numbers, carriers.

They go to out/screenshots; docs/screenshots.sh brings them to the repo.
"""
import base64, datetime, os, subprocess, time
import e2e
from e2e import (PASSWORD, PKG, adb, address, booted, clip, fill, reboot, screen, server, sh, sms,
                 sql, tap, toggle, top, trust_test_ca, until)

ME = "me@example.com"
TEXTS = (("0730", "5550101", "Good morning! Coffee at ten?"),
         ("0815", "5550102", "The plumber comes on Thursday at 4 pm."),
         ("0847", "5550103", "Your library book is ready to pick up."),
         ("0912", "5550101", "Great, see you at the park."))


def take(name):
    time.sleep(2)
    os.makedirs("out/screenshots", exist_ok=True)
    raw = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout
    open("out/one.png", "wb").write(raw)
    subprocess.run(["cwebp", "-quiet", "-metadata", "none", "-resize", "540", "0", "-q", "88",
                    "-m", "6", "out/one.png", "-o", f"out/screenshots/{name}.webp"], check=True)


def demo(**what):
    sh("am broadcast -a com.android.systemui.demo " + " ".join(f"-e {k} {v}" for k, v in
                                                               what.items()))


def clean_bar():
    sh("settings put global sysui_demo_allowed 1")
    demo(command="enter")
    demo(command="clock", hhmm="0915")
    demo(command="battery", level="100", plugged="false")
    demo(command="network", wifi="show", level="4", fully="true")
    demo(command="network", mobile="show", level="4", datatype="none", fully="true")
    demo(command="notifications", visible="false")


def clock(at):
    sh(f"date $(date +%m%d){at}$(date +%Y)")


def carriers():
    """The emulator's SIM belongs to a real carrier, which has no business in the pictures."""
    for key, value in (("carrier_name_override_bool", "true"),
                       ("carrier_name_string", "'Example Mobile'"),
                       ("operator_name_filter_pattern_string", "'(.{0})'")):
        sh(f"cmd phone cc set-value -s 0 {key} {value}", check=False)
    sh("cmd overlay fabricate --target android --name nosim "
       "android:string/lockscreen_carrier_default 0x03 'Sample Telecom'; "
       "cmd overlay enable com.android.shell:nosim", check=False)
    sh("cmd connectivity airplane-mode enable"); time.sleep(8)
    sh("cmd connectivity airplane-mode disable"); time.sleep(20)
    for name, sub in (("Personal", 1), ("Work", 2)):
        sh(f"CLASSPATH=/data/local/tmp/addsim.dex app_process / AddSim {name} {sub}")
    print([l[:0] + " ".join(w for w in l.split() if w.startswith(("displayName", "carrierName")))
           for l in sh("dumpsys isub", check=False).splitlines() if "carrierName=" in l][:4])
    until("a network", lambda: "VALIDATED" in sh("dumpsys connectivity", check=False), 120, 2)


booted()
sh("settings put global auto_time 0; settings put system time_12_24 24; "
   "cmd alarm set-timezone Etc/GMT+6", check=False)
sql("update siminfo set display_name='Personal', name_source=2 where _id=1")
sh("setprop persist.radio.multisim.config dsds")
reboot()
time.sleep(15)
adb("push", "build/e2e/simdex/classes.dex", "/data/local/tmp/addsim.dex")
sh("CLASSPATH=/data/local/tmp/addsim.dex app_process / AddSim Work 2>&1; true")
time.sleep(3)
carriers()
adb("install", "build/sms-by-mail.apk"); adb("install", "build/e2e/form.apk")
tomorrow = datetime.datetime.now() + datetime.timedelta(days=1)
sh(f"date {tomorrow:%m%d}0720{tomorrow:%Y}")
sh(f"cmd locale set-app-locales {PKG} --locales en")
for p in ("RECEIVE_SMS", "READ_PHONE_STATE", "READ_SMS", "POST_NOTIFICATIONS"):
    sh(f"pm grant {PKG} android.permission.{p}")
sh(f"dumpsys deviceidle whitelist +{PKG}; "
   f"cmd appops set --uid {PKG} AUTO_REVOKE_PERMISSIONS_IF_UNUSED ignore;"
   f"cmd appops set {PKG} AUTO_REVOKE_PERMISSIONS_IF_UNUSED ignore")
trust_test_ca()
clean_bar()
top()
take("before-you-start")
tap("^I agree$")
tap("^Yes, look for them$"); tap("^Allow notifications$")
until("the server", lambda: "Step 2 of" in screen(), 20)
for label, value in {"Server": "smtp.example.com", "User": ME, "Password": "not-a-password",
                     "Address shown": ME}.items():
    fill(label, value)
take("server")
clip(f"smtp.host=10.0.2.2\nsmtp.port=2465\nsmtp.security=tls\nsmtp.user=u\n"
     f"smtp.password={PASSWORD}\nfrom={ME}\n")
tap("^Paste all$")
until("the SIMs", lambda: "Step 3 of" in screen(), 40)
time.sleep(4)
toggle(0); address(ME)
time.sleep(2)
take("sims")
tap("^Send a test mail$")
until("the last step", lambda: "Step 4 of" in screen(), 40)
tap("^It came$")
sh("input keyevent HOME")
for at, who, text in TEXTS:
    clock(at)
    sms(text, who)
    until("mail", lambda: server.with_text(text), 60)
clean_bar()
top()
until("the list", lambda: "5550103" in screen(), 20)
shown = screen()
print(shown)
assert "Everything works" in shown and "T-Mobile" not in shown, shown
take("list-light")
sh("cmd uimode night yes")
time.sleep(6)
take("list-dark")
sh("cmd uimode night no")
to, subject, body = server.with_text(TEXTS[2][2])[0]
mail = f"{subject}\nFrom: {ME}\nTo: {to}\n{body.replace(chr(13), '')}"
print(mail)
sh("am start -W -n e2e.form/e2e.saver.Mail --es mail "
   + base64.b64encode(mail.encode()).decode())
take("mail")
adb("emu", "kill", check=False)
e2e.sys.stdout.flush()
os._exit(0)
