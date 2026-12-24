"""Nothing to touch lies under the system's bars or the keyboard; no password manager is asked.

Every screen, sheet and dialog with something to touch, with gestures and with three buttons at the
bottom, with the usual letters and with the largest. Usage: fit.py [APK].
"""
import re, sys, time, traceback
import e2e
from e2e import (DIR, PASSWORD, PKG, adb, address, booted, center, clip, nodes, screen, server,
                 settings_screen, sh, shot, tap, toggle, top, trust_test_ca, until)

APK = sys.argv[1] if len(sys.argv) > 1 else "build/sms-by-mail.apk"
WAYS = [(bar, size) for size in ("1.0", "2.0") for bar in ("gestural", "threebutton")]
SETTINGS = ("smtp.host=10.0.2.2\nsmtp.port=2465\nsmtp.security=tls\nsmtp.user=u\n"
            f"smtp.password={PASSWORD}\nfrom=courier@example.com\n")
way = "", ""
bad = []
known = set()  # the times the password manager was asked that were already reported


def wrong(what):
    bad.append(what)
    print("FAIL ", what, flush=True)


def frames(kind):
    """The visible frames of a kind of system bar: left, top, right, bottom."""
    found = re.findall("type=" + kind + r" frame=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"
                       r"[^\n]*? visible=true", sh("dumpsys window displays | grep type="))
    return [tuple(map(int, f)) for f in found if f[1] != f[3]]


def keyboard():
    # Searched there: the keyboard's own part is so long that the link to the emulator breaks on it.
    return "mInputShown=true" in sh("dumpsys input_method | grep mInputShown; true")


def be(bar, size):
    """This navigation and this size of letters."""
    global way
    sh(f"cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.{bar}; "
       f"settings put system font_scale {size}")
    way = bar, size
    tall = 60 if bar == "threebutton" else 1
    until(bar, lambda: [f for f in frames("navigationBars") if f[3] - f[1] >= tall], 30)
    time.sleep(3)


def bounds(n):
    return tuple(map(int, re.findall(r"-?\d+", n.get("bounds"))))


def row(label, touch):
    """What is touched for this label: itself, or the smallest thing around it that can be."""
    l, t, r, b = bounds(label)
    around = [f for f in map(bounds, touch) if f[0] <= l and f[1] <= t and f[2] >= r and f[3] >= b]
    return min(around, key=lambda f: (f[2] - f[0]) * (f[3] - f[1]), default=None)


def fit(name, needs, typing=False):
    """`needs` can be reached and is whole, and nothing that can be touched is covered."""
    name = "-".join((name, *way)) + ("-typing" if typing else "")
    if typing:
        until("the keyboard", keyboard, 15)
        time.sleep(1.5)
    time.sleep(1)
    shot("fit-" + name)
    low = min(f[1] for f in frames("navigationBars") + (frames("ime") if typing else []))
    high = max(f[3] for f in frames("statusBars"))
    for turn in range(6):
        seen = [n for n in nodes() if n.get("package") == PKG]
        touch = [n for n in seen if n.get("clickable") == "true"]
        labels = [n for n in seen if n.get("text") == needs]
        for n in touch + labels:
            b = bounds(n)
            if b[3] > low or b[1] < high:
                wrong(f"{name}: {n.get('text') or n.get('class')!r} {b} outside {high}..{low}")
                return
        # 48 dp is 84 on a screen of 280 dots per inch. Less is a row that is not whole in sight.
        hit = [f for f in (row(n, touch) for n in labels) if f and f[3] - f[1] >= 84]
        if hit:
            print("OK   ", name, hit[0], "above", low, flush=True)
            return
        sh(f"input swipe 40 {low - 60} 40 {max(high + 60, low - 460)} 300")
        time.sleep(1)
    wrong(f"{name}: no whole {needs!r}\n{screen()}")


def every(fn):
    for w in WAYS:
        try:
            be(*w)
            fn()
        except Exception:
            wrong(f"{fn.__name__} {w}: {traceback.format_exc()}")
            shot("fit-fail-" + fn.__name__ + "-".join(w))


def back(times=1):
    for _ in range(times):
        sh("input keyevent BACK")
        time.sleep(1)


def field(which=0):
    """Touches a field, so that the keyboard comes."""
    for _ in range(4):
        boxes = [n for n in nodes() if n.get("class").endswith("EditText")]
        if len(boxes) > which:
            break
        sh("input swipe 40 900 40 500 300")
    sh("input tap %d %d" % center(boxes[which]))
    time.sleep(1.5)


# ---- The password manager ----

def asked(who):
    """Each time Android went to the manager with a screen of that app."""
    return set(re.findall(r"id=(\d+) uid=\d+ a=\{?" + re.escape(who) + "/",
                          sh("dumpsys autofill | grep id=; true")))


def heed(wishes):
    """Whether Android heeds an app that wants to be left alone. On some phones it does not."""
    for flag in ("trigger_fill_request_on_unimportant_view",
                 "trigger_fill_request_on_filtered_important_views",
                 "include_all_autofill_type_not_none_views_in_assist_structure"):
        sh(f"device_config put autofill {flag} {'false' if wishes else 'true'}")


def offers():
    """Whether Android shows the question of saving a password."""
    return "showsSaveUi: true" in sh("dumpsys autofill | grep showsSaveUi; true")


def manager():
    """The manager is there, and it is asked about another app."""
    adb("install", "build/e2e/saver.apk"); adb("install", "build/e2e/form.apk")
    sh("device_config set_sync_disabled_for_tests persistent; "
       "settings put secure autofill_service e2e.saver/e2e.saver.Saver")
    heed(False)
    time.sleep(3)
    sh("am start -W -n e2e.form/e2e.saver.Form")
    for which, text in enumerate(("someone", "something")):
        field(which)
        # Android offers to save what is typed after the manager answered.
        until("the manager to be asked",
              lambda: "asked by e2e.form" in sh("logcat -d -s E2eSaver"), 30)
        time.sleep(1)
        sh(f"input text {text}")
        time.sleep(1)
    back()
    tap("^(Done|DONE)$")
    until("the offer to save", offers, 30)
    shot("fit-manager-asks")
    print("OK    the manager is asked about another app, and Android offers to save", flush=True)
    back()
    sh("input keyevent HOME")


def quiet(when):
    """The manager was not asked since the last time this was looked at."""
    time.sleep(3)
    new = asked(PKG) - known
    known.update(new)
    if new or offers():
        shot("fit-save-" + when.replace(" ", "-"))
        wrong(f"{when}: the password manager was asked {len(new)} times, offers: {offers()}")
        if offers():
            back()
    else:
        print("OK    no password manager,", when, flush=True)


def walk(name, *opening):
    """
    From one thing to the next with the keys of a keyboard: Android asks the manager when the focus
    comes to anything that could be filled in, a switch too, and by touch hardly any gets it.
    """
    # Without the keyboard of the screen, which would cover things.
    sh("settings put secure show_ime_with_hard_keyboard 0")
    for wishes in (True, False):
        e2e.kill()
        heed(wishes)
        top()
        for step in opening:
            step()
            time.sleep(1)
        sh("for i in 1 2 3 4 5 6 7 8 9 10 11 12; do input keyevent TAB; sleep 0.2; done")
        assert [n for n in nodes() if n.get("focused") == "true"], "nothing has the focus"
        quiet(f"keys through {name}, wishes {'heeded' if wishes else 'ignored'}")
    e2e.kill()
    sh("settings put secure show_ime_with_hard_keyboard 1")


# ---- The screens, in the order of the first run ----

def consent():
    top(); fit("consent", "Acepto")


def blocked():
    tap("^Permitir SMS$")
    time.sleep(2)
    if "Don’t allow" in screen():
        tap("^Don.t allow$")
    fit("blocked", "Abrir ajustes")
    back()
    fit("step1", "Permitir SMS")


def phone():
    top(); fit("step1-phone", "Permitir Teléfono")


def inbox():
    top(); fit("inbox", "No, gracias")


def notices():
    top(); fit("notices", "No, gracias")


def arrival():
    top(); fit("arrival", "Terminar sin comprobar")


def account():
    top(); fit("step2", "Probar la conexión")
    field(3); fit("step2", "Probar la conexión", True)
    back()
    clip(SETTINGS)
    tap("^Pegar todo$")
    until("the reason", lambda: "No se pudo conectar" in screen(), 40)
    fit("step2-error", "Guardar sin probar")
    assert "El certificado" in screen(), "a reason starts with a capital: " + screen()
    field(1); fit("step2-error", "Guardar sin probar", True)
    back()


def first_sheet():
    top(); fit("step3", "Enviar un correo de prueba")
    toggle(0); fit("sheet-first", "Guardar")
    # The button works where it is drawn.
    tap("^Guardar$")
    until("the button answers", lambda: "Elige al menos un correo" in screen(), 10)
    field(); fit("sheet-first", "Guardar", True)
    back(2)


def last_step():
    top(); fit("step4", "No me llegó")
    tap("^No me llegó$"); fit("not-come", "Enviar otra vez")
    back()


def unfinished():
    top(); fit("unfinished", "Dejar que trabaje en segundo plano")
    s = screen()
    assert "Falta una cosa" in s and "Todo funciona" not in s, s


def sims():
    top(); tap("^Tus SIM$")
    tap("^Cambiar$")
    fit("sheet", "Guardar")
    tap("^Otro correo$"); fit("sheet", "Guardar", True)
    back(2)
    tap("^Olvidar$"); fit("forget", "Sí")
    back()


def settings():
    settings_screen()
    for _ in range(4):
        sh("input swipe 360 1200 360 500 200")
    fit("settings", "Código fuente")
    settings_screen(); tap("Asunto y direcciones"); fit("other-options", "Guardar")
    field(1); fit("other-options", "Guardar", True)
    back(1); tap("^Cancelar$")
    tap("^Estado técnico$"); fit("diagnosis", "Copiar registro")
    tap("^Copiar registro$"); fit("said", "Entendido")
    back()


def server_screen():
    settings_screen(); tap("^Servidor de correo"); fit("server", "Probar la conexión")
    field(3); fit("server", "Probar la conexión", True)
    back()


def type_password():
    """Typed by hand, field after field, tried and saved: when a manager would offer to save."""
    settings_screen(); tap("^Servidor de correo")
    for label, value in {"Usuario": "u", "Contraseña": PASSWORD}.items():
        e2e.fill(label, value)
    tap("^STARTTLS$"); tap("^TLS$")
    tap("^Probar la conexión$")
    until("saved", lambda: "Permisos" in screen() or "Correo que envía" in screen(), 40)
    quiet("after the server screen saved a typed password")
    settings_screen(); tap("^Servidor de correo")
    e2e.fill("Contraseña", "left-there")
    back()
    quiet("after leaving the server screen with a password typed")


# ---- The icons of the status bar ----

def icons(dark, size):
    """The clock can be read against the page: how long after a change of theme and of letters."""
    sh(f"settings put system font_scale {size}; cmd uimode night {'yes' if dark else 'no'}")
    t, last = time.time(), None
    while time.time() - t < 20:
        raw = e2e.subprocess.run(["adb", "exec-out", "screencap"], capture_output=True).stdout
        w = int.from_bytes(raw[:4], "little")
        row = [raw[16 + 4 * (y * w + x) + 1] for y in range(10, 40, 2) for x in range(30, 170)]
        page = row[0]
        if max(abs(p - page) for p in row) > 60:
            break
        last = time.time() - t
        time.sleep(0.3)
    said = f"{'dark' if dark else 'light'} at {size}: icons " + (
        "always readable" if last is None else f"unreadable up to {last:.1f} s after the change")
    print("     ", said, flush=True)
    shot(f"fit-icons-{'dark' if dark else 'light'}-{size}")
    if time.time() - t >= 20:
        wrong("status bar, " + said)


def main():
    booted()
    sh("settings put secure show_ime_with_hard_keyboard 1")
    try:
        manager()
    except Exception:
        wrong(traceback.format_exc())
        shot("fit-fail-manager")
        print("\n".join(n.get("text") or "" for n in nodes()))
    adb("install", APK)
    sh(f"cmd locale set-app-locales {PKG} --locales es-MX")
    walk("consent")
    every(consent)
    tap("^Acepto$"); time.sleep(2); tap("^Don.t allow$"); time.sleep(1); back()
    every(blocked)
    sh(f"pm grant {PKG} android.permission.RECEIVE_SMS")
    walk("the permissions")
    every(phone)
    sh(f"pm grant {PKG} android.permission.READ_PHONE_STATE")
    top()
    walk("the inbox")
    every(inbox)
    # Said no to so often by now, Android does not ask again.
    sh(f"pm grant {PKG} android.permission.READ_SMS"); top()
    tap("^Sí, buscarlos$"); time.sleep(2)
    if re.search("^Allow$", screen(), re.M):
        e2e.allow()
    until("the other question", lambda: "Permitir avisos" in screen(), 15)
    walk("the notices")
    every(notices)
    tap("^Permitir avisos$"); e2e.allow()
    walk("the first server form")
    every(account)
    tap("^Guardar sin probar$")
    until("the SIMs", lambda: "Paso 3 de" in screen(), 15)
    quiet("after the first run saved the server")
    walk("the first SIMs")
    walk("the first sheet", lambda: toggle(0))
    every(first_sheet)
    be("gestural", "1.0")
    toggle(0); address("owner@example.com")
    quiet("after an address was typed")
    trust_test_ca()
    top(); tap("^Enviar un correo de prueba$")
    until("the last step", lambda: "Paso 4 de" in screen(), 60)
    walk("the last step")
    every(last_step)
    tap("^Me llegó$"); time.sleep(1)
    walk("the arrival")
    every(arrival)
    be("gestural", "1.0")
    sh("input keyevent HOME"); time.sleep(2)
    e2e.sms("marker-fit 1")
    until("mail", lambda: server.with_text("marker-fit"), 60)
    every(unfinished)
    sh(f"dumpsys deviceidle whitelist +{PKG}; "
       f"cmd appops set --uid {PKG} AUTO_REVOKE_PERMISSIONS_IF_UNUSED ignore; "
       f"cmd appops set {PKG} AUTO_REVOKE_PERMISSIONS_IF_UNUSED ignore")
    top()
    assert "Todo funciona" in screen() and "Falta una cosa" not in screen(), screen()
    be("gestural", "1.0")
    e2e.paste("contacts=second@example.com\nrule.9=|SIM anterior|family@example.com")
    walk("the main screen")
    cards = lambda: tap("^Tus SIM$")
    walk("the SIMs", cards)
    walk("a sheet", cards, lambda: tap("^Cambiar$"))
    walk("a sheet with an address to type", cards, lambda: tap("^Cambiar$"),
         lambda: tap("^Otro correo$"))
    walk("the settings", settings_screen)
    walk("the other options", settings_screen, lambda: tap("Asunto y direcciones"))
    walk("the technical state", settings_screen, lambda: tap("^Estado técnico$"))
    walk("the server", settings_screen, lambda: tap("^Servidor de correo"))
    for part in (sims, settings, server_screen):
        every(part)
    be("gestural", "1.0")
    type_password()
    top()
    for dark, size in ((True, "1.3"), (False, "1.0"), (True, "1.0"), (False, "1.3"), (True, "1.3"),
                       (False, "1.0")):
        icons(dark, size)


try:
    main()
except Exception:
    wrong(traceback.format_exc())
    shot("fit-fail")
if e2e.PKG in sh("dumpsys dropbox --print data_app_crash; dumpsys dropbox --print data_app_anr"):
    wrong("the app crashed: " + sh("dumpsys dropbox --print data_app_crash")[-4000:])
print(f"{len(bad)} failed, in {int(time.time() - e2e.T0) // 60} min "
      f"{int(time.time() - e2e.T0) % 60} s")
open("out/logcat.txt", "w").write(sh("logcat -d", check=False))
adb("emu", "kill", check=False)
sys.stdout.flush()
e2e.os._exit(min(len(bad), 99))
