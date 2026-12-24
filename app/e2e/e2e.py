"""Drives the installed app on an emulator, with a fake mail server on this side (10.0.2.2 there).

Every check prints one line; the exit code is the number of failed ones.
"""
import base64, datetime, email, email.header, os, re, shlex, socket, ssl, subprocess, sys
import threading, time, traceback
import xml.etree.ElementTree as ET

PKG = "io.nebulosa.smsbymail"
DIR = f"/data/user/0/{PKG}/no_backup"
PASSWORD = "e2e-password"
T0 = time.time()
failed = []


def adb(*args, check=True, timeout=120):
    r = subprocess.run(["adb", *args], capture_output=True, text=True, timeout=timeout)
    if check and r.returncode:
        raise RuntimeError(f"adb {' '.join(args)}: {r.stdout}{r.stderr}")
    return r.stdout


def sh(cmd, **kw):
    return adb("shell", cmd, **kw)


def until(what, fn, seconds=90, every=1.0):
    end = time.time() + seconds
    while True:
        v = fn()
        if v:
            return v
        if time.time() > end:
            raise AssertionError(f"not within {seconds} s: {what}")
        time.sleep(every)


class Smtp:
    """Implicit TLS. `up` False hangs up on everyone before saying anything."""

    def __init__(self):
        self.up, self.mails, self.auths, self.bad_tls, self.hits = True, [], 0, [], 0
        self.refuse = False
        self.ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        self.ctx.load_cert_chain("build/e2e/server.pem", "build/e2e/server.key")
        self.s = socket.create_server(("0.0.0.0", 2465))
        threading.Thread(target=self.serve, daemon=True).start()

    def serve(self):
        while True:
            c, _ = self.s.accept()
            threading.Thread(target=self.client, args=(c,), daemon=True).start()

    def client(self, raw):
        self.hits += 1
        if not self.up:
            raw.close()
            return
        try:
            c = self.ctx.wrap_socket(raw, server_side=True)
            self.talk(c, c.makefile("rb"))
            c.close()
        except OSError as e:
            self.bad_tls.append(str(e))

    def talk(self, c, f):
        say = lambda t: c.sendall(t.encode() + b"\r\n")
        say("220 e2e")
        to = None
        for line in f:
            w = line.decode().strip()
            if w.startswith("EHLO"):
                say("250-e2e\r\n250 AUTH PLAIN")
            elif w.startswith("AUTH PLAIN "):
                self.auths += 1
                ok = base64.b64decode(w.split()[2]) == f"\0u\0{PASSWORD}".encode()
                say("235 ok" if ok else "535 no")
            elif w.startswith("RCPT"):
                to = w[9:-1]
                say("550 no such mailbox" if self.refuse else "250 ok")
            elif w == "DATA":
                say("354 go")
                data = b""
                for l in f:
                    if l == b".\r\n":
                        break
                    data += l
                m = email.message_from_bytes(data)
                sub = str(email.header.make_header(email.header.decode_header(m["Subject"])))
                self.mails.append((to, sub, m.get_payload(decode=True).decode()))
                say("250 ok")
            elif w == "QUIT":
                say("221 bye")
                return
            else:
                say("250 ok")

    def with_text(self, text):
        return [m for m in self.mails if text in m[2]]


def nodes():
    for _ in range(5):
        if "dumped" in sh("uiautomator dump /sdcard/ui.xml 2>&1", check=False):
            return list(ET.fromstring(adb("exec-out", "cat", "/sdcard/ui.xml")).iter("node"))
        time.sleep(1)
    raise AssertionError("uiautomator gives no screen")


def screen():
    return "\n".join(n.get("text") for n in nodes() if n.get("text"))


def center(n):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
    return (x1 + x2) // 2, (y1 + y2) // 2


def tap(pattern, seconds=20, cls=None):
    """Taps the first thing whose text matches, scrolling down (then up) to find it."""
    end, turn = time.time() + seconds, 0
    while True:
        for n in nodes():
            if re.search(pattern, n.get("text") or n.get("content-desc") or "") and (
                    cls is None or n.get("class").endswith(cls)):
                sh("input tap %d %d" % center(n))
                time.sleep(1)
                return
        if time.time() > end:
            raise AssertionError(f"nothing to tap says {pattern!r}:\n{screen()}")
        turn += 1
        sh("input swipe 360 1200 360 700" if turn % 8 < 5 else "input swipe 360 500 360 1400")
        time.sleep(0.5)


def allow():
    """Says yes to the system's question, which ignores a tap while it is still opening."""
    tap("^Allow$")
    for _ in range(20):
        time.sleep(1)
        if not re.search("^Allow$", screen(), re.M):
            return
        try:
            tap("^Allow$")
        except AssertionError:
            pass  # it went away between the look and the tap
    raise AssertionError("the question does not go away")


def write(where, value):
    """Types into a field instead of what it had, and looks that it got all of it in order."""
    def box():
        return next((n for n in nodes() if n.get("class").endswith("EditText")
                     and n.get("focused") == "true"), None)

    sh("input tap %d %d" % where)
    # A slow emulator places the cursor after the first letters came, and mixes them up.
    until("the focus", lambda: box() is not None, 20)
    time.sleep(1)
    sh("input keycombination 113 29"); sh("input keyevent 67")
    sh(f"input text {shlex.quote(value)}")

    def there():
        n = box()
        return n is not None and (len(n.get("text")) == len(value) if n.get("password") == "true"
                                  else n.get("text") == value)

    until(f"what was typed, {len(value)} letters", there, 20)
    sh("input keyevent 111")  # closes the keyboard, not the form
    time.sleep(1)


def fill(label, value):
    """Types into the field under a label of the form."""
    for turn in range(12):
        ns = nodes()
        for a, b in zip(ns, ns[1:]):
            if (a.get("text") or "").startswith(label) and b.get("class").endswith("EditText"):
                write(center(b), value)
                return
        sh("input swipe 360 900 360 600" if turn < 9 else "input swipe 360 500 360 1300")
        time.sleep(0.5)
    raise AssertionError(f"no field {label!r}:\n{screen()}")


def shot(name):
    with open(f"out/{name}.png", "wb") as f:
        f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)


def top():
    sh(f"am start -W --activity-clear-top -n {PKG}/.MainActivity")
    # Along the margin: a slow phone takes a swipe that starts on a row for a tap.
    for _ in range(3):
        sh("input swipe 8 500 8 1500 200")
    time.sleep(1.5)


def settings_screen():
    top()
    tap("^(Ajustes|Settings)$")


def toggle(which=0):
    """Flips a switch of the screen, counted from the top."""
    switches = [n for n in nodes() if n.get("class").endswith("Switch")]
    sh("input tap %d %d" % center(switches[which]))
    time.sleep(1.5)
    return switches[which].get("checked") == "false"


def address(text):
    """Writes another address in the open sheet and saves it."""
    if not [n for n in nodes() if n.get("class").endswith("EditText")]:
        tap("^(Otro correo|Another address)$")
    write(center([n for n in nodes() if n.get("class").endswith("EditText")][0]), text)
    tap("^(Guardar|Save)$")


def pid():
    return sh(f"pidof {PKG}", check=False).strip()


def files(pattern="*"):
    return sh(f"cat {DIR}/queue/{pattern} 2>/dev/null", check=False)


def pending():
    return files().count("state=PENDING")


marks = []


def sms(text, sender="5550001"):
    marks.append(text.split()[0])
    adb("emu", "sms", "send", sender, text)


def sim():
    for _ in range(100):
        if re.search(r"LOADED|READY", sh("getprop gsm.sim.state", check=False)):
            return True
        time.sleep(1)
    return False


def booted():
    adb("wait-for-device", timeout=300)
    until("boot", lambda: sh("getprop sys.boot_completed", check=False).strip() == "1", 300, 2)

    def root():
        adb("root", check=False)
        time.sleep(3)
        return sh("id -u", check=False).strip() == "0"

    until("root", root, 60)
    if not sim():
        # Now and then the emulator starts without its modem, and never finds it by itself.
        print("no SIM, starting the emulator's phone again", flush=True)
        adb("reboot"); time.sleep(10)
        adb("wait-for-device", timeout=300)
        until("boot", lambda: sh("getprop sys.boot_completed", check=False).strip() == "1", 300, 2)
        until("root", root, 60)
        assert sim(), "no SIM"
    until("a network", lambda: "VALIDATED" in sh("dumpsys connectivity", check=False), 180, 2)
    # The emulator's launcher is slow enough to be called stuck, in a dialog over everything. What
    # this hides of the app itself is looked for at the end.
    # Pop-ups of the messaging app would take the taps too.
    sh("settings put global hide_error_dialogs 1; "
       "settings put global heads_up_notifications_enabled 0; input keyevent 82")
    time.sleep(5)
    if user() == "RUNNING_LOCKED":
        return  # the screen cannot be read before the PIN, and nothing is tapped there
    # One that was up before that setting stays up, over everything. Only Android's own is answered.
    for turn in range(20):
        said = screen()
        if "isn't responding" not in said:
            break
        assert re.search("^(System UI|Pixel Launcher|Launcher3?) isn't responding", said,
                         re.M), said
        print("Android's own dialog is up, waiting:", said.splitlines()[0], flush=True)
        tap("^Wait$")
        time.sleep(10)
    else:
        raise AssertionError("the emulator does not become usable: " + said)
    settled()


def settled():
    """After a boot everything starts at once; an Android that is not calm loses taps and texts."""
    t = time.time()
    while time.time() - t < 180:
        waiting = float(re.search(r"some avg10=([\d.]+)", sh("cat /proc/pressure/cpu")).group(1))
        if waiting < 60:
            break
        time.sleep(3)
    print(f"calm after {time.time() - t:.0f} s, waiting for the processor {waiting} %", flush=True)


def reboot():
    sh("sync")
    adb("reboot")
    time.sleep(8)
    booted()


def trust_test_ca():
    """Adds the test authority to the system's own list, which is the only one the app trusts."""
    name = subprocess.run(["openssl", "x509", "-subject_hash_old", "-noout", "-in",
                           "build/e2e/ca.pem"], capture_output=True, text=True).stdout.strip()
    adb("push", "build/e2e/ca.pem", f"/data/local/tmp/{name}.0")
    sh(f"""set -e
rm -rf /data/local/tmp/cas; cp -r /apex/com.android.conscrypt/cacerts /data/local/tmp/cas
mount -t tmpfs tmpfs /system/etc/security/cacerts
cp /data/local/tmp/cas/* /data/local/tmp/{name}.0 /system/etc/security/cacerts/
chmod 644 /system/etc/security/cacerts/*
chcon u:object_r:system_security_cacerts_file:s0 /system/etc/security/cacerts/*
for p in 1 $(pidof zygote64) $(pidof zygote); do
  nsenter --mount=/proc/$p/ns/mnt -- mount --bind /system/etc/security/cacerts \
    /apex/com.android.conscrypt/cacerts
done""")
    kill()


def kill():
    # Android starts the process of a screen in sight again at once.
    sh("input keyevent HOME")
    time.sleep(1)
    if pid():
        sh(f"kill -9 {pid()}")
        time.sleep(1)


def door(component, opened):
    """A maker's manager does not let Android start the app through this component, or does."""
    sh(f"pm {'enable' if opened else 'disable'} {PKG}/.{component}")
    time.sleep(1)


def net(on):
    sh(f"svc wifi {'enable' if on else 'disable'}; svc data {'enable' if on else 'disable'}")


def sql(q):
    db = "/data/user_de/0/com.android.providers.telephony/databases/telephony.db"
    return sh(f"sqlite3 -cmd '.timeout 15000' {db} {shlex.quote(q)}")


def step(fn):
    t = time.time()
    try:
        fn()
        print(f"PASS  {fn.__doc__} ({time.time() - t:.0f} s)", flush=True)
    except Exception:
        failed.append(fn.__name__)
        print(f"FAIL  {fn.__doc__}\n{traceback.format_exc()}", flush=True)
        shot("fail-" + fn.__name__)
        print(sh(f"logcat -d -t 60 -s SmsByMail AndroidRuntime JobScheduler", check=False))
        print(sh(f"cat {DIR}/stats; tail -15 {DIR}/log", check=False), flush=True)
        with open(f"out/fail-{fn.__name__}.txt", "w") as f:
            f.write(sh(f"dumpsys jobscheduler {PKG}; dumpsys connectivity; dumpsys alarm | "
                       f"grep -A4 {PKG}; ip addr; logcat -d -t 1500", check=False))


server = Smtp()


def core_on_android():
    """The unit tests on Android's own runtime and TLS stack"""
    sh("rm -rf /data/local/tmp/t; mkdir -p /data/local/tmp/t/tmp")
    adb("push", "build/e2e/classes.dex", "/data/local/tmp/t/classes.dex")
    adb("push", "build/test/certs", "/data/local/tmp/t/certs")
    adb("push", "res", "/data/local/tmp/t/res")
    out = sh("cd /data/local/tmp/t; CLASSPATH=/data/local/tmp/t/classes.dex app_process / "
             f"{PKG}.core.AllTests $PWD/certs $PWD/res $PWD/tmp 2>&1; true",
             timeout=600)
    open("out/core-on-android.txt", "w").write(out)
    print("      " + out.strip().splitlines()[-1])
    assert re.search(r"[1-9]\d* tests, 0 failed", out), out[-6000:]


def first_run():
    """Nothing is asked before the explanation; then one question per screen, up to the SIMs"""
    if PKG not in sh("pm list packages"):
        adb("install", "build/sms-by-mail.apk")
    top()
    shot("0-consent-en")
    assert "Before you start" in screen() and "I agree" in screen(), screen()
    sh(f"cmd locale set-app-locales {PKG} --locales es-MX")
    top()
    s = screen()
    assert "Antes de empezar" in s and "Paso" not in s, s
    tap("^Acepto$")
    until("Android's question", lambda: "SMS messages" in screen(), 15)
    allow()  # says yes to SMS and to Phone, which comes right after it
    questions()
    assert "Paso 2 de" in screen(), screen()
    smtp_form()
    # This phone does not trust the server yet: said here, before the password goes anywhere.
    tap("^Probar la conexión$")
    until("the reason", lambda: "No se pudo conectar" in screen(), 40)
    assert "certificado" in screen() and server.bad_tls and server.auths == 0, screen()
    tap("^Guardar sin probar$")
    until("the third question", lambda: "Paso 3 de" in screen(), 15)
    assert "No se reenvía" in screen(), screen()
    raw = subprocess.run(["adb", "exec-out", "cat", f"{DIR}/settings"], capture_output=True).stdout
    assert len(raw) > 150 and b"10.0.2.2" not in raw and PASSWORD.encode() not in raw


def questions():
    """What the app asks by itself: to look in the inbox, and to warn. Yes to both."""
    if "Sí, buscarlos" in screen():
        tap("^Sí, buscarlos$")
        if re.search("^Allow$", screen(), re.M):
            allow()
        until("the other question", lambda: "Permitir avisos" in screen(), 15)
        assert "READ_SMS: granted=true" in sh(f"dumpsys package {PKG}")
        tap("^Permitir avisos$"); allow()
        time.sleep(1)


def smtp_form():
    for label, value in {"Servidor": "10.0.2.2", "Puerto": "2465", "Usuario": "u",
                         "Contraseña": PASSWORD, "Correo que sale": "courier@example.com"}.items():
        fill(label, value)


def clip(text):
    """Copies a text, as someone who got the settings in a chat."""
    adb("push", "build/e2e/simdex/classes.dex", "/data/local/tmp/tools.dex")
    code = base64.b64encode(text.encode()).decode()
    out = sh("su shell sh -c 'CLASSPATH=/data/local/tmp/tools.dex app_process / SetClip "
             + code + "' 2>&1")
    assert "copied" in out, out


def paste(text):
    """Gives the app settings text by way of the clipboard."""
    settings_screen()
    clip(text)
    tap("Asunto y direcciones|Subject and addresses")
    tap("^(Pegar todo|Paste all)$")
    until("saved", lambda: not re.search("Pegar todo|Paste all", screen()), 10)


def unassigned():
    """A SIM that is off forwards nothing and its text is not stored"""
    before = server.hits
    sms("marker-unassigned 111111")
    until("count", lambda: "notForwarded=1" in sh(f"cat {DIR}/stats"), 30)
    time.sleep(5)
    assert not server.mails and server.hits == before
    assert "marker" not in sh(f"cat {DIR}/stats") + files()


def refused_certificate():
    """A server with an unknown certificate gets nothing: the test says why and the SMS waits"""
    assert toggle()
    assert "¿A quién van los SMS de la SIM 1?" in screen(), screen()
    address("owner@example.com")
    until("on", lambda: "Se envía a" in screen(), 10)
    tap("^Enviar un correo de prueba$")
    until("the reason", lambda: "La prueba no salió" in screen(), 40)
    assert "certificado" in screen(), screen()
    sms("marker-first 222222")
    until("queued", lambda: pending() == 1, 30)
    until("reason", lambda: "certificado" in sh(f"cat {DIR}/stats"), 30)
    assert server.bad_tls and server.auths == 0 and not server.mails


def reboot_delivers():
    """After a reboot the waiting SMS goes out by itself, without opening the app"""
    reboot()
    trust_test_ca()
    until("mail", lambda: server.with_text("marker-first"), 400, 2)
    to, subject, body = server.with_text("marker-first")[0]
    assert to == "owner@example.com", to
    assert re.fullmatch(r"\[SMS by Mail\] SMS de \+?5550001 - "
                        r"\d\d/\d\d [AP]M \d\d:\d\d", subject), subject
    assert re.fullmatch(r"Remitente: \+?5550001\r\nmarker-first 222222\s*", body), repr(body)
    until("text erased", lambda: "marker" not in files(), 10)


def finish_setup():
    """The first run goes on where it was, ends with the test mail, and leaves nothing missing"""
    top()
    assert "Paso 3 de" in screen(), screen()
    # The step before left one in the log too.
    tests = lambda: sh(f"cat {DIR}/log").count("test mail")
    before = tests()
    for _ in range(3):
        # A busy machine may take the tap while the screen is still being built, and lose it.
        tap("^Enviar un correo de prueba$")
        time.sleep(8)
        if tests() > before:
            break
    until("the last question", lambda: "Paso 4 de" in screen(), 40)
    assert "owner@example.com" in screen(), screen()
    assert [m for m in server.mails if "Correo de prueba" in m[1]]
    # Back leads to the SIMs, not out of the app.
    sh("input keyevent BACK")
    until("one step back", lambda: "Paso 3 de" in screen(), 10)
    tap("^Enviar un correo de prueba$")
    until("again", lambda: "Paso 4 de" in screen(), 40)
    tap("^Me llegó$")
    time.sleep(1.5)
    assert "envía un SMS a" in screen() and "(SIM 1)" in screen(), screen()
    sh("input keyevent HOME")
    time.sleep(2)
    sms("marker-proof 121212")
    until("mail", lambda: server.with_text("marker-proof"), 60)
    top()
    until("the list", lambda: "Envíos de hoy" in screen(), 40)
    tap("^Dejar que trabaje en segundo plano$"); allow()
    until("battery", lambda: PKG in sh("dumpsys deviceidle whitelist"), 10)
    top()
    tap("^No pausar esta app$")
    tap("Pause app activity|Manage app if unused|unused")
    sh("input keyevent BACK")
    top()
    s = screen()
    assert "Todo funciona" in s and "Falta una cosa" not in s and "1 se reenvía" in s, s
    assert "marker" not in s
    settings_screen()
    tap("Asunto y direcciones")
    fill("Correos que se ofrecen", "second@example.com")
    tap("^Guardar$")
    time.sleep(1.5)


def switches():
    """Off, a SIM sends nothing; on again, it asks for whom instead of guessing"""
    top()
    tap("^Tus SIM$")
    assert not toggle()
    until("off", lambda: "No se reenvía" in screen(), 10)
    left = int(re.search(r"notForwarded=(\d+)", sh(f"cat {DIR}/stats")).group(1))
    sms("marker-off 131313")
    until("count", lambda: f"notForwarded={left + 1}" in sh(f"cat {DIR}/stats"), 30)
    assert "marker" not in files()
    top()
    assert "No hay ninguna SIM encendida" in screen(), screen()
    tap("^Elegir SIM$")
    toggle()
    s = screen()
    assert "¿A quién van" in s and "owner@example.com" in s and "second@example.com" in s, s
    tap("^owner@example.com$", cls="CheckBox")
    tap("^Guardar$")
    until("on", lambda: "Se envía a" in screen(), 10)
    sms("marker-on 141414")
    until("mail", lambda: server.with_text("marker-on"), 60)


def languages():
    """Screen and mails follow the language of the phone; any other than Spanish is English"""
    for tag, sign, start in (("fr-FR", "Everything works", "From: "),
                             ("en-US", "Everything works", "From: "),
                             ("es-ES", "Todo funciona", "Remitente: ")):
        sh(f"cmd locale set-app-locales {PKG} --locales {tag}")
        top()
        until(sign, lambda: sign in screen(), 15)
        for state in ("open", "dead"):
            if state == "dead":
                kill()
            mark = f"marker-{tag}-{state}"
            sms(mark + " 151515")
            until("mail", lambda: server.with_text(mark), 60)
            assert server.with_text(mark)[0][2].startswith(start), (mark, server.mails[-1])


def dead_process():
    """An SMS starts the app when no process of it exists"""
    door("KeepService", False)
    kill()
    assert not pid()
    t = time.time()
    sms("marker-dead 333333")
    until("mail", lambda: server.with_text("marker-dead"), 60, 0.5)
    print(f"      SMS to mail in {time.time() - t:.1f} s")
    door("KeepService", True)


def multipart():
    """A long SMS, which the network splits in parts, is one mail with its accents"""
    text = "marker-largo " + "áéíóú ñandú código " * 9 + "fin"
    sms(text)
    until("mail", lambda: server.with_text("marker-largo"), 60)
    got = server.with_text("marker-largo")
    assert len(got) == 1 and text in got[0][2], got


def forgotten():
    """An app nobody opened for months, for which Android runs no jobs, still sends at once"""
    sh(f"dumpsys deviceidle whitelist -{PKG}; dumpsys battery unplug")
    # Android ignores the order until it has noticed, some moments later, that the exemption is gone.
    until("the last group", lambda: sh(f"am set-standby-bucket {PKG} never; "
                                       f"am get-standby-bucket {PKG}").strip() == "50", 30)
    kill()
    sms("marker-forgotten 101010")
    until("mail", lambda: server.with_text("marker-forgotten"), 60)
    sh(f"dumpsys deviceidle whitelist +{PKG}; dumpsys battery reset; "
       f"am set-standby-bucket {PKG} active")


def offline_and_killed():
    """Offline, then killed: the SMS waits on disk and goes out once when there is network"""
    net(False)
    time.sleep(5)
    sms("marker-offline 444444")
    until("queued", lambda: pending() == 1, 30)
    kill()
    assert pending() == 1 and not server.with_text("marker-offline")
    net(True)
    until("mail", lambda: server.with_text("marker-offline"), 180, 2)


def server_down():
    """With the server down it retries by itself, with growing waits"""
    server.up = False
    before = server.hits
    sms("marker-down 555555")
    until("two tries", lambda: server.hits >= before + 2, 150)
    assert "failedSessions=" in sh(f"cat {DIR}/stats")
    server.up = True
    until("mail", lambda: server.with_text("marker-down"), 300, 2)


def doze():
    """In Doze the SMS still goes out"""
    sh("dumpsys battery unplug; input keyevent 223; dumpsys deviceidle force-idle deep")
    assert "IDLE" in sh("dumpsys deviceidle get deep")
    t = time.time()
    sms("marker-doze 666666")
    until("mail", lambda: server.with_text("marker-doze"), 120)
    print(f"      SMS to mail in {time.time() - t:.1f} s")
    sh("dumpsys deviceidle unforce; dumpsys battery reset; input keyevent 224; input keyevent 82")


def version():
    return int(re.search(r"versionCode=(\d+)", sh(f"dumpsys package {PKG}")).group(1))


def update():
    """A newer version installs over it and keeps settings and queue; what waited goes out"""
    server.up = False
    sms("marker-update 777777")
    until("queued", lambda: pending() == 1, 30)
    was = version()
    adb("install", "-r", "build/next.apk")
    assert version() > was
    server.up = True
    until("mail", lambda: server.with_text("marker-update"), 120)


def other_sim():
    """Another SIM in the same slot forwards nothing; the first one back works by itself"""
    icc = sql("select icc_id from siminfo where _id=1").strip()
    print("      before:", sql("select _id, sim_id from siminfo").split())
    # The telephony database knows SIMs by their ICC id. With row 1 renamed, the emulator's SIM
    # is one the phone never saw, as after a swap.
    sql("update siminfo set icc_id='8900000000000000001' where _id=1")
    reboot()
    print("      swapped:", sql("select _id, sim_id from siminfo").split())
    trust_test_ca()
    n = len(server.mails)
    left = int(re.search(r"notForwarded=(\d+)", sh(f"cat {DIR}/stats")).group(1))
    sms("marker-swapped 888888")
    until("count", lambda: int(re.search(r"notForwarded=(\d+)", sh(
        f"cat {DIR}/stats")).group(1)) == left + 1, 60)
    time.sleep(10)
    assert len(server.mails) == n and "marker" not in files()
    top()
    shot("7-other-sim")
    s = screen()
    assert "No hay ninguna SIM encendida" in s, s
    tap("^Elegir SIM$")
    s = screen()
    assert "No se reenvía" in s and "No están en el teléfono" in s and "owner@" in s, s
    new = sql(f"select max(_id) from siminfo where icc_id='{icc}'").strip()
    assert new != "1", new
    sql(f"update siminfo set icc_id='8900000000000000002' where _id={new}")
    sql(f"update siminfo set icc_id='{icc}' where _id=1")
    reboot()
    trust_test_ca()
    print("      back:", sql("select _id, sim_id from siminfo").split())
    sms("marker-back 999999")
    until("mail", lambda: server.with_text("marker-back"), 120)


def wrong_password():
    """A password the server no longer takes: the screen says so, SMS wait, a pasted text mends it"""
    settings_screen()
    tap("^Servidor de correo")
    s = screen()
    assert "10.0.2.2" in s and "se queda la guardada" in s and PASSWORD not in s, s
    fill("Contraseña", "not-the-one")
    tap("^Probar la conexión$")
    until("the reason", lambda: "no acepta ese usuario" in screen(), 40)
    shot("server-1-wrong-password")
    tap("^Guardar sin probar$")
    until("the settings", lambda: "La app" in screen() or "Permisos" in screen(), 10)
    sms("marker-login 121212")
    until("refused", lambda: "loginRefused=1" in sh(f"cat {DIR}/stats"), 60)
    assert pending() == 1
    top()
    shot("server-2-needed")
    s = screen()
    assert "El servidor no te deja entrar" in s and "Hay 1 SMS esperando" in s and "espera" in s, s
    tap("^Revisar los datos$")
    clip("smtp.host=10.0.2.2\nsmtp.port=2465\nsmtp.security=tls\nsmtp.user=u\n"
         f"smtp.password={PASSWORD}\nfrom=courier@example.com\n")
    tap("^Pegar todo$")
    until("mail", lambda: server.with_text("marker-login"), 60)
    until("the list again", lambda: "Todo funciona" in screen(), 20)
    clipboard = sh("dumpsys clipboard", check=False)
    assert PASSWORD not in clipboard, clipboard


def behind_the_lock():
    """Locked with a PIN and every door closed: started from a computer it works, still locked"""
    sh("input keyevent HOME; locksettings set-pin 1357")
    try:
        for d in DOORS:
            door(d, False)
        sh("input keyevent SLEEP"); time.sleep(3)
        sh(f"am force-stop {PKG}")
        time.sleep(5)
        assert not pid(), "alive"
        fake(1, "5550178", "marker-locked 171720", told=False)
        door("KeepService", True)
        assert not pid(), "alive"
        t = time.time()
        # Android puts off the start of a screen while the phone sleeps; the lock stays.
        sh(f"input keyevent WAKEUP; am start -n {PKG}/.MainActivity")
        until("the service", lambda: "service alive" in sh(f"dumpsys activity service {PKG}"), 30)
        print(f"      the service runs {time.time() - t:.0f} s after it")
        until("the alarm", lambda: f"{PKG}/.AlarmReceiver" in sh("dumpsys alarm"), 10)
        until("late mail", lambda: server.with_text("marker-locked"), 90)
        print(f"      the mail that was missing: {time.time() - t:.0f} s after it")
        assert re.search(r"mDreamingLockscreen=true|isKeyguardShowing=true|mShowingLockscreen=true",
                         sh("{ dumpsys window; dumpsys activity activities; } "
                            "| grep -iE 'lockscreen|keyguard'")), "not locked"
    finally:
        for d in DOORS:
            door(d, True)
        sh("locksettings clear --old 1357; input keyevent WAKEUP; wm dismiss-keyguard")
        time.sleep(3)
        sh("input keyevent HOME")


def support():
    """The test mail and the log to copy are in the settings, and the log holds nothing private.
    The version is the commit alone, without Android's version code"""
    top()
    s = screen()
    assert "Todo funciona" in s and "marker" not in s, s
    settings_screen()
    tap("^Enviar un correo de prueba$"); tap("^Sí$")
    until("said", lambda: "Revisa que haya llegado" in screen(), 40)
    tap("Entendido")
    name = re.search(r"versionName=(\S+)", sh(f"dumpsys package {PKG}")).group(1)
    for _ in range(6):
        s = screen()
        if name in s:
            break
        sh("input swipe 360 1200 360 700"); time.sleep(1)
    assert f"SMS by Mail {name}" in s.splitlines(), (name, s)
    tap("^Estado técnico$")
    shot("diagnosis")
    s = screen()
    assert f"SMS by Mail {name}, Android " in s, (name, s)
    for part in ("SMS by Mail", "receive SMS: yes", "in slot 1", "waiting: 0", "last error"):
        assert part in s, (part, s)
    tap("^Copiar registro$")
    assert "Copiado" in screen()
    log = sh(f"cat {DIR}/log")
    open("out/app-log.txt", "w").write(log)
    for private in ("marker", "5550001", PASSWORD, "owner@"):
        assert private not in log and private not in s, private


def once_and_quiet():
    """Every SMS went out exactly once, and no text of any is in the log"""
    # Those that came through a SIM that was off must not have gone out at all.
    never = {"marker-unassigned", "marker-swapped", "marker-off"}
    counts = {m: len(server.with_text(m + " ")) for m in marks}
    print("     ", counts)
    assert all(n == (0 if m in never else 1) for m, n in counts.items()), counts
    uid = re.search(r"userId=(\d+)|appId=(\d+)", sh(f"dumpsys package {PKG}"))
    log = sh(f"logcat -d --uid={uid.group(1) or uid.group(2)}")
    assert "marker" not in log and PASSWORD not in log
    for tag in ("data_app_crash", "data_app_anr"):
        assert PKG not in sh(f"dumpsys dropbox --print {tag}"), tag
    everything = sh("logcat -d -b all")
    ours = [l for l in everything.splitlines() if "marker-" in l and "input" not in l]
    print(f"      {len(log.splitlines())} log lines of the app; lines of others with a text:",
          len(ours))


def over_earlier():
    """This version installs over an earlier one: it keeps all there was and goes on, unopened"""
    top()
    rows = re.findall(r"\+?555\d+", screen())
    assert rows
    kill()
    stats = lambda: dict(l.split("=", 1) for l in sh(f"cat {DIR}/stats").splitlines() if "=" in l)
    settings = lambda: sh(f"md5sum {DIR}/settings").split()[0]
    before, kept = stats(), settings()
    server.up = False
    sms("marker-earlier 161616"); sms("marker-earlier-too 161617")
    until("queued", lambda: pending() == 2, 30)
    was = version()
    adb("install", "-r", "build/sms-by-mail.apk")
    assert version() > was
    assert settings() == kept and pending() == 2
    t = time.time()
    until("the service", lambda: "service alive" in sh(f"dumpsys activity service {PKG}"), 60)
    print(f"      the service runs {time.time() - t:.0f} s after the update, with nobody opening it")
    server.up = True
    for mark in ("marker-earlier ", "marker-earlier-too "):
        # Each failure at once after another makes the next wait longer.
        until("mail", lambda: server.with_text(mark), 240)
    kill()
    sms("marker-new-version 171717")
    until("mail", lambda: server.with_text("marker-new-version"), 60)
    # One the app was not told about.
    tools()
    fake(1, "5550177", "marker-unheard 171718", told=False)
    t = time.time()
    until("its mail", lambda: server.with_text("marker-unheard"), 60)
    print(f"      one it was not told about: {time.time() - t:.0f} s, still with nobody opening it")
    sms("marker-heard 171719")
    until("mail", lambda: server.with_text("marker-heard"), 60)
    # All of that with no screen of the app open.
    assert f"{PKG}/.MainActivity" not in sh("dumpsys activity activities | grep -i resumed")
    after = stats()
    for k in ("notForwarded", "consentAt", "setup"):
        assert before[k] == after[k], (k, before, after)
    top()
    s = screen()
    assert "Todo funciona" in s and "Falta una cosa" not in s, s
    assert len(re.findall(r"\+?555\d+", s)) == len(rows) + 5, (rows, s)
    tap("^Tus SIM$")
    assert "Se envía a\nowner@example.com" in screen(), screen()
    settings_screen()
    s = screen()
    assert "courier@example.com" in s, s
    tap("^Servidor de correo")
    s = screen()
    assert "10.0.2.2" in s and "2465" in s and "se queda la guardada" in s, s
    shot("8-server-after-update")


def install_earlier():
    """A build with a lower number is there first"""
    adb("install", "build/earlier.apk")


# ---- A phone that does not let the app start, with the SIMs of two people ----

ONE, OTHER = "owner@example.com", "other@example.com"
DOORS = ("SmsReceiver", "KeepService", "SendJob", "AlarmReceiver", "BootReceiver")
rows = 0


def tools():
    adb("push", "build/e2e/simdex/classes.dex", "/data/local/tmp/tools.dex")


def fake(sub, sender, text, told=True, written=True, ago=0):
    """An SMS on any SIM: the apps are told, the messaging app writes it down, or only one."""
    global rows
    rows += 1
    now = int(sh("date +%s")) * 1000 - ago * 1000
    if written:
        sh(f"content insert --uri content://sms/inbox --bind address:s:{sender} "
           f"--bind body:s:{shlex.quote(text)} --bind date:l:{now} --bind date_sent:l:{now - 1000} "
           f"--bind sub_id:i:{sub} --bind read:i:1")
    if told:
        code = base64.b64encode(text.encode()).decode()
        out = sh("CLASSPATH=/data/local/tmp/tools.dex app_process / FakeSms "
                 f"{sub} {sender} {code} {now - 1000} 2>&1")
        assert "told 0" in out, out


def arrives(text, to, seconds=60, late=None):
    """Seconds until its one mail comes, to its own person; says so in it when it is late."""
    t = time.time()
    until("mail of " + text, lambda: server.with_text(text), seconds, 0.5)
    took = time.time() - t
    time.sleep(3)
    mails = server.with_text(text)
    assert [m[0] for m in mails] == [to], mails
    if late is not None:
        assert ("ENVIADO TARDE" in mails[0][1]) == late, mails
        assert ("ENVIADO TARDE" in mails[0][2]) == late, mails
    return took


chat_rows = 0


def chat(sub, sender, text, name=None, box=1, kind=132, late=False, more=False, ago=0):
    """An RCS message as Google Messages writes it down: the row, then its sender, then its text"""
    global chat_rows
    chat_rows += 1
    name = name or f"proto:e2e{chat_rows}"
    at = int(sh("date +%s")) - ago
    sh(f"content insert --uri content://mms --bind msg_box:i:{box} --bind m_type:i:{kind} "
       f"--bind sub_id:i:{sub} --bind date:l:{at} --bind date_sent:l:{at} --bind ct_t:s:text/plain "
       f"--bind {shlex.quote('tr_id:s:' + name.replace(':', chr(92) + ':'))} "
       "--bind read:i:0 --bind seen:i:0")
    row = re.search(r"_id=(\d+)", sh("content query --uri content://mms --projection _id "
                                     "--sort '_id DESC'")).group(1)
    if more:
        sh(f"content insert --uri content://mms/{row}/part --bind mid:i:{row} --bind seq:i:0 "
           "--bind ct:s:image/png --bind name:s:attachment")
    if not late:
        filled(row, sender, text)
    return row


def filled(row, sender, text):
    sh(f"content insert --uri content://mms/{row}/addr --bind address:s:{sender} "
       "--bind type:i:137 --bind charset:i:106")
    if text:
        sh(f"content insert --uri content://mms/{row}/part --bind mid:i:{row} --bind seq:i:0 "
           f"--bind ct:s:text/plain --bind name:s:body --bind text:s:{shlex.quote(text)}")


def chats():
    """RCS: each to its own person, once; not what was there before, nor what did not come in"""
    t = time.time()
    chat(1, "shop@rbm.goog", "marker-chat-one 40")
    print(f"      mail {arrives('marker-chat-one', ONE, 60, late=False):.1f} s after it was written")
    assert "Remitente: shop@rbm.goog" in server.with_text("marker-chat-one")[0][2]
    chat(2, "shop@rbm.goog", "marker-chat-two 41")
    arrives("marker-chat-two", OTHER, 60, late=False)
    # The same text again is another message.
    chat(1, "shop@rbm.goog", "marker-chat-same 42"); chat(1, "shop@rbm.goog", "marker-chat-same 42")
    until("both", lambda: len(server.with_text("marker-chat-same")) == 2, 60)
    # Its text comes seconds later, and then its state changes.
    row = chat(1, "", "", late=True)
    time.sleep(9)
    filled(row, "shop@rbm.goog", "marker-chat-slow 43")
    arrives("marker-chat-slow", ONE, 30)
    sh(f"content update --uri content://mms/{row} --bind read:i:1 --bind seen:i:1")
    # The same one written down again.
    chat(1, "shop@rbm.goog", "marker-chat-named 44", name="proto:mine")
    arrives("marker-chat-named", ONE, 60)
    chat(1, "shop@rbm.goog", "marker-chat-named 44", name="proto:mine")
    # Of no line, sent from here, a draft, an ordinary MMS.
    chat(-1, "shop@rbm.goog", "marker-chat-not line")
    chat(1, "shop@rbm.goog", "marker-chat-not outgoing", box=2, kind=128)
    chat(1, "shop@rbm.goog", "marker-chat-not draft", box=3, kind=128)
    chat(1, "5550140", "marker-chat-not mms", name="T0123")
    # Only a picture.
    pictures = lambda: [m for m in server.mails if "pictures@rbm.goog" in m[2]]
    chat(1, "pictures@rbm.goog", "", more=True)
    until("the line", pictures, 330)
    assert "Trae algo que solo está en el teléfono" in pictures()[0][2], pictures()
    # Whom nobody wants to hear.
    sh(f"echo 'rcs.blocked=12345,NEWS.EXAMPLE' | content write --uri content://{PKG}/settings")
    assert "saved" in ask("server"), ask("server")
    chat(1, "12345", "marker-chat-not blocked"); chat(2, "NEWS.EXAMPLE", "marker-chat-not blocked")
    chat(1, "1234567", "marker-chat-longer 45")
    arrives("marker-chat-longer", ONE, 60)
    # By both ways.
    chat(1, "shop@rbm.goog", "marker-chat-both 46")
    arrives("marker-chat-both", ONE, 60)
    fake(1, "5550141", "marker-chat-both 46")
    # While the app is dead, and dead again once it was sent.
    kill()
    chat(2, "shop@rbm.goog", "marker-chat-dead 47")
    arrives("marker-chat-dead", OTHER, 400)
    kill(); until("alive", pid, 400)
    time.sleep(40)
    for text, n in (("one", 1), ("two", 1), ("same", 2), ("slow", 1), ("named", 1), ("longer", 1),
                    ("both", 1), ("dead", 1), ("not", 0), ("before", 0)):
        assert len(server.with_text(f"marker-chat-{text}")) == n, server.with_text("marker-chat")
    assert len(pictures()) == 1
    print("      " + "\n      ".join(l for l in sh(f"cat {DIR}/log").splitlines() if "RCS" in l))


def two_sims():
    """Two SIMs, each of another person; one that works does not make the other one green"""
    sh("setprop persist.radio.multisim.config dsds")
    sql("update siminfo set display_name='Uno', name_source=2 where _id=1")
    reboot()
    time.sleep(15)
    tools()
    sh("CLASSPATH=/data/local/tmp/tools.dex app_process / AddSim Dos 2>&1; true")
    time.sleep(3)
    fake(1, "5550100", "marker-before 1", told=False)
    chat(1, "shop@rbm.goog", "marker-chat-before 2")
    adb("install", "build/sms-by-mail.apk")
    sh(f"cmd locale set-app-locales {PKG} --locales es-MX; "
       f"dumpsys deviceidle whitelist +{PKG}; "
       f"cmd appops set --uid {PKG} AUTO_REVOKE_PERMISSIONS_IF_UNUSED ignore; "
       f"cmd appops set {PKG} AUTO_REVOKE_PERMISSIONS_IF_UNUSED ignore")
    trust_test_ca()
    # MediaTek's manager checks before each delivery, also when the app is alive.
    door("SmsReceiver", False)
    top(); tap("^Acepto$"); allow(); questions()
    clip("smtp.host=10.0.2.2\nsmtp.port=2465\nsmtp.security=tls\nsmtp.user=u\n"
         f"smtp.password={PASSWORD}\nfrom=courier@example.com\n")
    tap("^Pegar todo$")
    until("the SIMs", lambda: "Paso 3 de" in screen(), 40)
    toggle(0); address(ONE); time.sleep(2)
    toggle(1); address(OTHER); time.sleep(2)
    tap("^Enviar un correo de prueba$")
    until("the last mail", lambda: "Paso 4 de" in screen(), 40)
    tap("^Me llegó$"); time.sleep(1.5)
    shot("blocked-1-arrival")
    assert "Uno" in screen() and "(SIM 1)" in screen(), screen()
    # With the app in front it proves nothing.
    fake(1, "5550101", "marker-in-front 2")
    arrives("marker-in-front", ONE, late=False)
    assert "Paso 5 de" in screen() and "(SIM 1)" in screen(), screen()
    sh("input keyevent HOME"); time.sleep(2)
    fake(1, "5550101", "marker-one 3")
    arrives("marker-one", ONE, late=False)
    top()
    assert "Paso 5 de" in screen() and "(SIM 2)" in screen(), screen()
    tap("^Terminar sin comprobar$")
    until("not green", lambda: "Falta comprobarlo" in screen() and "Dos" in screen(), 10)
    shot("blocked-2-unproved")
    sh("input keyevent HOME"); time.sleep(2)
    fake(2, "5550102", "marker-two 4")
    arrives("marker-two", OTHER, late=False)
    top()
    until("green", lambda: "Todo funciona" in screen(), 10)
    assert not server.with_text("marker-before")
    sh("input keyevent HOME")


def both_at_once():
    """The same sender writes to both SIMs at the same time: each text goes to its own person"""
    fake(1, "55512", "marker-same-one 5"); fake(2, "55512", "marker-same-two 6")
    arrives("marker-same-one", ONE, late=False); arrives("marker-same-two", OTHER, late=False)
    sms("marker-real 7", "5550103")
    print(f"      a real one of the emulator: {arrives('marker-real', ONE, late=False):.1f} s")
    time.sleep(40)  # the inbox is compared meanwhile
    arrives("marker-same-one", ONE); arrives("marker-real", ONE)


def only_the_listener():
    """The receiver of the manifest refused, alive or not, and no inbox: the service is told"""
    sh(f"cmd appops set --uid {PKG} READ_SMS ignore")
    sms("marker-listener 8", "5550104"); fake(2, "5550104", "marker-listener-two 81")
    print(f"      SMS to mail in {arrives('marker-listener ', ONE, late=False):.1f} s")
    arrives("marker-listener-two", OTHER, late=False)
    sh(f"cmd appops set --uid {PKG} READ_SMS allow")


def only_the_inbox():
    """No broadcast gets to the app at all, and it is alive: it sees the inbox change"""
    sh(f"cmd appops set --uid {PKG} RECEIVE_SMS ignore")
    try:
        sms("marker-inbox 82", "5550104")
        print(f"      SMS to mail in {arrives('marker-inbox ', ONE, 30, late=False):.1f} s")
        fake(2, "5550104", "marker-inbox-two 83", told=False)
        print(f"      on the other SIM {arrives('marker-inbox-two', OTHER, 30, late=False):.1f} s")
        lines = [l for l in sh(f"cat {DIR}/log*").splitlines() if "found in the inbox" in l]
        assert len(lines) >= 2, lines
    finally:
        sh(f"cmd appops set --uid {PKG} RECEIVE_SMS allow")
    top()
    assert "Todo funciona" in screen(), screen()
    sh("input keyevent HOME")


def killed():
    """Killed, and no SMS may start it: Android brings the service back and the inbox is compared"""
    n = pid()
    t = time.time()
    sh(f"kill -9 {n}")
    sms("marker-killed 9", "5550105"); fake(2, "5550105", "marker-killed-two 10", told=False)
    until("alive", pid, 120, 0.5)
    print(f"      alive again after {time.time() - t:.0f} s")
    print(f"      mails after {arrives('marker-killed ', ONE, 1200):.0f} s and "
          f"{arrives('marker-killed-two', OTHER, 1200):.0f} s more")


def second_alarm():
    """The one that does not wake the phone, which only a killed service lets ring."""
    return re.search(r"ELAPSED #\d+: Alarm\{[^}]* " + re.escape(PKG) + "}", sh("dumpsys alarm"))


def maker_refuses():
    """MediaTek's manager: no job and no restart of the service, only the alarms. It comes back"""
    adb("install", "build/e2e/duraspeed.apk")
    kill()
    until("alive", pid, 400, 1)
    until("no jobs that would be refused", lambda: not re.search(
        r"JOB #\S+/[23]: ", sh(f"dumpsys jobscheduler {PKG} | sed '/Job history/q'")), 30)
    kill()
    t = time.time()
    sms("marker-refused 20", "5550111"); fake(2, "5550111", "marker-refused-two 21", told=False)
    until("alive", pid, 40, 1)
    print(f"      alive again {time.time() - t:.0f} s after it was killed")
    arrives("marker-refused ", ONE, 60, late=False)
    arrives("marker-refused-two", OTHER, 60, late=False)
    print(f"      mails {time.time() - t:.0f} s after it")
    # The alarm that brought it back is there only where it is needed.
    until("set again", second_alarm, 30)
    ask("sim", "1 off"); ask("sim", "2 off")
    until("every SIM off, no second alarm", lambda: not second_alarm(), 10)
    ask("sim", "1 on " + ONE); ask("sim", "2 on " + OTHER)
    until("on again", second_alarm, 10)
    adb("uninstall", "com.mediatek.duraspeed")
    until("no manager, no second alarm", lambda: not second_alarm(), 40)


def no_service():
    """Killed, and neither an SMS nor the service may start it: Android's job on the inbox does"""
    # The step before took the jobs away; the app sets them again when it starts.
    kill()
    until("the jobs", lambda: re.search(r"JOB #\S+/3: ", sh(
        f"dumpsys jobscheduler {PKG} | sed '/Job history/q'")), 400)
    door("KeepService", False)
    kill()
    t = time.time()
    sms("marker-job 11", "5550106"); fake(2, "5550106", "marker-job-two 12", told=False)
    arrives("marker-job ", ONE, 1200); arrives("marker-job-two", OTHER, 60)
    print(f"      mails {time.time() - t:.0f} s after the kill")
    assert time.time() - t < 200, "that was the alarm"


def only_the_alarm():
    """Killed, and only the alarm is left: a few minutes"""
    door("SendJob", False)
    kill()
    t = time.time()
    print("      " + sh(f"dumpsys alarm | grep -A3 'tag=.*{PKG}' | grep -i when | head -2").strip())
    sms("marker-alarm 13", "5550107")
    arrives("marker-alarm", ONE, 400, late=True)
    print(f"      mail {(time.time() - t) / 60:.1f} min after the kill")


def nothing_left():
    """Every door closed: the SMS waits in the inbox, goes out when the app is opened, and it says so"""
    for d in DOORS:
        door(d, False)
    kill()
    sms("marker-shut 14", "5550108"); fake(2, "5550109", "marker-shut-two 15", told=False)
    time.sleep(120)
    assert not pid() and not server.with_text("marker-shut")
    for d in DOORS:
        door(d, True)
    t = time.time()
    top()
    arrives("marker-shut ", ONE, 60, late=True); arrives("marker-shut-two", OTHER, 60, late=True)
    print(f"      mails {time.time() - t:.0f} s after it was opened")
    until("the warning", lambda: "El teléfono frenó la app" in screen(), 15)
    shot("blocked-3-warning")
    told = sh("dumpsys notification --noredact")
    assert "El teléfono frenó la app" in told, told[:3000]
    sh("cmd statusbar expand-notifications"); time.sleep(2)
    shot("blocked-4-notification")
    sh("cmd statusbar collapse"); time.sleep(1)
    tap("^555-?0108$|5550108")
    assert "lo envió tarde" in screen(), screen()
    sh("input keyevent BACK"); sh("input keyevent HOME"); time.sleep(2)
    # Each SIM clears its own warning.
    fake(1, "5550101", "marker-again 16")
    arrives("marker-again", ONE, late=False)
    top()
    until("still", lambda: "El teléfono frenó la app" in screen() and "Dos" in screen(), 10)
    sh("input keyevent HOME"); time.sleep(2)
    fake(2, "5550102", "marker-again-two 17")
    arrives("marker-again-two", OTHER, late=False)
    top()
    until("green again", lambda: "Todo funciona" in screen(), 10)
    assert "El teléfono frenó la app" not in sh("dumpsys notification --noredact | sed '/history/q'")


def service():
    return sh(f"dumpsys activity service {PKG}")


def ask(method, arg=None):
    """Through the door for adb."""
    out = sh(f"content call --uri content://{PKG} --method {method}"
             + (f" --arg {shlex.quote(arg)}" if arg else "") + " 2>&1", check=False)
    assert "answer=" in out, out
    return out.split("answer=", 1)[1].strip().rstrip("}]")


def from_a_computer():
    """A SIM is switched on and off, and its addresses set, without touching the screen"""
    print("      " + ask("sims"))
    assert "slot 2: Dos" in ask("sims") and "o***@example.com" in ask("sims")
    assert "slot 2" in ask("sim", "2 off") and ask("sims").count(": OFF") == 1
    fake(2, "5550120", "marker-shell-off 30", told=False)
    time.sleep(12)
    for wrong in ("2 on", "2 on not-an-address", "2 on a@example.com,", "7 off", "2 maybe",
                  "2 on a@example.com 12", "2 on a@example.com 1000000000000"):
        assert "NOTHING CHANGED" in ask("sim", wrong), wrong
    assert ask("sims").count(": OFF") == 1
    assert "slot 2" in ask("sim", "2 on third@example.com")
    time.sleep(2)  # what this writes in the inbox has no more than whole seconds
    fake(2, "5550120", "marker-shell-on 31", told=False)
    arrives("marker-shell-on", "third@example.com", 60)
    assert not server.with_text("marker-shell-off")
    sh(f"echo '1 owner@example.com\n2 thirds@example.com' | content write --uri content://{PKG}/compare")
    assert ask("compare") == "slot 1: same; slot 2: different", ask("compare")
    # No other app gets in: not without the permission, and not with it.
    adb("install", "build/e2e/form.apk")
    knock = "am start -W -n e2e.form/e2e.saver.Knock"
    sh(knock); time.sleep(2)
    assert "Permission Denial" in sh("logcat -d -s E2eKnock"), sh("logcat -d -s E2eKnock")
    sh("pm grant e2e.form android.permission.DUMP; logcat -c")
    sh(knock); time.sleep(2)
    assert "only for adb" in sh("logcat -d -s E2eKnock"), sh("logcat -d -s E2eKnock")
    adb("uninstall", "e2e.form")
    assert ": OFF" not in ask("sims")
    ask("sim", "2 off")


def not_before_agreed():
    """Set up from a computer, nothing goes out before the last word, and then nothing is missing"""
    sh(f"pm clear {PKG}")
    for p in ("RECEIVE_SMS", "READ_SMS", "READ_PHONE_STATE", "POST_NOTIFICATIONS"):
        sh(f"pm grant {PKG} android.permission.{p}")
    text = ("smtp.host=10.0.2.2\nsmtp.port=2465\nsmtp.security=tls\nsmtp.user=u\n"
            f"smtp.password={PASSWORD}\nfrom=courier@example.com\n")
    sh(f"printf %s {shlex.quote(text)} | content write --uri content://{PKG}/settings")
    assert "server: it works" in ask("server"), ask("server")
    sent = len(server.mails)
    assert "slot 1" in ask("sim", "1 on owner@example.com")
    time.sleep(2)  # what this writes in the inbox has no more than whole seconds
    fake(1, "5550170", "marker-not-yet 60")
    time.sleep(45)
    assert len(server.mails) == sent, server.mails[sent:]
    assert "agreed" in ask("agree")
    arrives("marker-not-yet", ONE, 60)


def secret_files():
    out = sh(f"find /data/user_de/0/{PKG} -type f -exec cat {{}} + | base64", check=False)
    return base64.b64decode("".join(out.split())).decode("latin-1")


def user():
    return sh("am get-started-user-state 0").strip()


def unlock():
    sh("input keyevent WAKEUP; wm dismiss-keyguard"); time.sleep(3)
    sh("input text 1357; input keyevent ENTER")
    until("unlocked", lambda: "UNLOCKED" in user(), 60)


def held(text, sender):
    """An SMS while the phone is locked: again if the emulator's modem was not awake to get it"""
    for _ in range(6):
        sms(text, sender)
        time.sleep(3)
        if sender in sh("content query --uri content://sms/raw --projection address"):
            marks[:] = list(dict.fromkeys(marks))
            return
        time.sleep(7)
    raise AssertionError("the emulator lost the SMS")


def refused():
    """The parts of the app that are off, as Android has them."""
    out = sh(f"dumpsys package {PKG}")
    m = re.search(r"disabledComponents:\n((?:\s+io\.nebulosa\S+\n)+)", out)
    return m.group(1).split() if m else []


def written(sender):
    """Whether the phone's messaging app wrote an SMS of that sender down in the inbox."""
    return sender in sh("content query --uri content://sms/inbox --projection address")


def waits_in_the_inbox():
    """Off, and Android's word refused: what waited for the unlock is found in the inbox"""
    assert "OFF" in ask("early") and not secret_files().strip()
    door("SmsReceiver", False)
    time.sleep(15)  # Android writes down some seconds later which parts are enabled
    for turn in range(4):
        mark, sender = f"marker-unlocked-{turn}", f"555013{turn}"
        sh("locksettings set-pin 1357")
        try:
            reboot(); trust_test_ca()
            assert f"{PKG}.SmsReceiver" in refused(), refused()
            held(mark + " 37", sender)
            time.sleep(60)
            assert not server.with_text(mark) and not pid()
            sh("logcat -c")
            unlock()
            t = time.time()
            while not written(sender) and time.time() - t < 120:
                time.sleep(1)
            if written(sender):
                print(f"      in the inbox {time.time() - t:.0f} s after the unlock")
                until("mail", lambda: server.with_text(mark), 120)
                print(f"      sent {time.time() - t:.0f} s after the unlock")
                arrives(mark, ONE)
                print("      " + "\n      ".join(service().strip().splitlines()[-8:]))
                return
            # On a slow emulator Android may kill the messaging app with the SMS in its hands: then
            # the phone itself lost it, and this proves nothing. Any other reason is a failure.
            killed = re.search(r"Killing \d+:com\.google\.android\.apps\.messaging/.*",
                               sh("logcat -d"))
            assert killed, "it is not in the inbox, and the messaging app was not killed"
            print("      once more, the phone lost it:", killed.group(0), flush=True)
            marks.remove(mark)
        finally:
            sh("locksettings clear --old 1357", check=False)
    raise AssertionError("the messaging app was killed every time")


def before_the_pin():
    """Restarted and not unlocked: with the switch on the SMS goes out, and only once"""
    assert "OFF" in ask("early") and not secret_files().strip()
    assert "ON" in ask("early", "on")
    assert "example.com" not in secret_files() and secret_files()
    sh("locksettings set-pin 1357")
    try:
        reboot(); trust_test_ca()
        assert "UNLOCKED" not in user(), user()
        t = time.time()
        held("marker-locked-one 32", "5550121")
        t = time.time()
        sms("marker-locked-long 33 " + "y" * 200, "5550122")
        # One of the SIM that is off, in the same table.
        sh("content insert --uri content://sms/raw --bind sub_id:i:2 --bind count:i:1 "
           "--bind sequence:i:1 --bind destination_port:i:196608 --bind address:s:5550123 "
           "--bind date:l:$(date +%s)000 --bind pdu:s:$(content query --uri content://sms/raw "
           "--projection pdu --where count=1 | tail -1 | sed 's/.*pdu=//')")
        arrives("marker-locked-one", ONE, 240, late=False)
        print(f"      mail {time.time() - t:.0f} s after the SMS, {user()}")
        arrives("marker-locked-long", ONE, 120, late=False)
        assert "UNLOCKED" not in user(), user()
        assert "marker" not in secret_files() and "example.com" not in secret_files()
        print("      " + "\n      ".join(service().strip().splitlines()[-6:]))
        n = len(server.mails)
        kill()
        time.sleep(90)
        assert len(server.mails) == n, server.mails[n:]
        unlock()
        # Android tells of them again now; the app of the messages may write them down too.
        until("told again", lambda: sh(f"cat {DIR}/log").count("REPEATED") >= 2, 240, 2)
        time.sleep(40)
        assert len(server.mails) == n, server.mails[n:]
        chat(1, "shop@rbm.goog", "marker-chat-unlocked 48")
        arrives("marker-chat-unlocked", ONE, 60)
        sms("marker-after-pin 34", "5550124")
        arrives("marker-after-pin", ONE, late=False)
        print("      " + "\n      ".join(service().strip().splitlines()[-22:]))
        assert "OFF" in ask("early", "off") and not secret_files().strip()
        # Off: it waits for the unlock, as Android does, and nothing is lost.
        door("SmsReceiver", True)
        time.sleep(15)  # Android writes down some seconds later which parts are enabled
        reboot(); trust_test_ca()
        assert not refused(), refused()
        held("marker-waits 35", "5550125")
        time.sleep(90)
        assert not server.with_text("marker-waits") and not pid()
        unlock()
        arrives("marker-waits", ONE, 240)
    finally:
        sh("locksettings clear --old 1357", check=False)


def off_and_on():
    """What came while a SIM was off is not sent when it is switched on again"""
    top(); tap("^Tus SIM$")
    assert not toggle(1)
    until("off", lambda: "No se reenvía" in screen(), 10)
    fake(2, "5550110", "marker-off-two 18", told=False)
    time.sleep(35)
    toggle(1)
    tap("^other@example.com$", cls="CheckBox"); tap("^Guardar$")
    time.sleep(2)
    fake(2, "5550110", "marker-on-two 19", told=False)
    arrives("marker-on-two", OTHER, 120)
    assert not server.with_text("marker-off-two")


def quiet_service():
    """Alive with a silent notification, no lock on the processor, and a state without secrets"""
    state = sh(f"dumpsys activity service {PKG}")
    print("      " + "\n      ".join(state.strip().splitlines()[-8:]))
    assert "service alive since" in state and "555" not in state and "@" not in state, state
    assert PKG not in sh("dumpsys power | sed -n '/Wake Locks/,/Suspend/p'")
    note = sh("dumpsys notification --noredact")
    assert "Atenta a los SMS" in note


PRELUDE = [first_run, unassigned, refused_certificate, reboot_delivers, finish_setup]
# Parts that need nothing of each other, to run at the same time on several emulators.
PARTS = {
    "delivery": [core_on_android, *PRELUDE, dead_process, multipart, forgotten,
                 offline_and_killed, server_down, doze, update, once_and_quiet],
    "screens": [install_earlier, *PRELUDE, over_earlier, switches, languages, wrong_password,
                other_sim, support, once_and_quiet],
    "update": [install_earlier, *PRELUDE, over_earlier, behind_the_lock, once_and_quiet],
    "restart": [two_sims, from_a_computer, before_the_pin, waits_in_the_inbox,
                not_before_agreed],
    "chats": [two_sims, chats, quiet_service],
    "blocked": [two_sims, both_at_once, only_the_listener, only_the_inbox, killed,
                maker_refuses, no_service, only_the_alarm, nothing_left, off_and_on, quiet_service],
}


def main(steps):
    booted()
    print(f"booted in {time.time() - T0:.0f} s:", sh("getprop ro.build.fingerprint").strip(),
          flush=True)
    for s in steps:
        step(s)
        if failed and adb("get-state", check=False).strip() != "device":
            print("the emulator itself is gone (see out/emulator.log): 1 failed run, no verdict")
            sys.stdout.flush()
            os._exit(99)
    open("out/logcat.txt", "w").write(sh("logcat -d", check=False))
    adb("emu", "kill", check=False)
    print(f"{len(steps)} steps, {len(failed)} failed {failed}, in {int(time.time() - T0) // 60} "
          f"min {int(time.time() - T0) % 60} s")
    sys.stdout.flush()
    os._exit(len(failed))


if __name__ == "__main__":
    main(PARTS[sys.argv[1]])
