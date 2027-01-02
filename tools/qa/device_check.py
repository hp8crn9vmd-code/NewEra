"""Uses the installed NewEra on a disposable Android emulator the way a person does, and measures it.

update   installs a published release and updates it to another one from inside the app
measure  size, cold start, memory and processor time of an APK
probes   runs the probes of the test APK against an APK, and pairs with the wireless debugging of this Android
activation  goes the whole way of a first activation on a phone where nothing is switched on yet. With --automatic NewEra
            reads the code itself, and then has to come back after an update and after a restart, once there is Wi-Fi
"""
import argparse
import json
import re
import statistics
import subprocess
import threading
import time
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path

PACKAGE = "com.newera.app"
START = f"{PACKAGE}/com.headswap.desk.dex.DexSetupActivity"
RELEASES = "https://github.com/hp8crn9vmd-code/NewEra/releases/download"
RUNNER = f"{PACKAGE}.test/com.headswap.desk.qa.CompatibilityProbe"
# Those that need nothing but a fresh emulator.
PROBES = ["branding", "surface-timing", "picture-cost", "av-playout", "audio", "density", "live-density", "live-picture", "app-shapes", "display-isolation", "phone-sleep", "wireless-opt-out", "media-artwork",
          "vdm-gates", "vdm-runtime", "vdm-ime", "vdm-audio", "generic-fullscreen", "voice", "hardware-input", "phone-curtain", "pairing-ui",
          "activation-flow", "settings", "phone-pages", "phone-app", "notices", "bluetooth", "desktop-knob", "ads-start", "unity-ads", "pairing-search"]
# These run through the virtual device of the car picture.
ONLY_ANDROID_17 = {"vdm-runtime", "vdm-ime", "vdm-audio"}
PREFS = f"/data/data/{PACKAGE}/shared_prefs/headswap_dex.xml"


def adb(*args, timeout=120, check=True, binary=False):
    done = subprocess.run(["adb", *args], capture_output=True, timeout=timeout)
    if done.returncode and b"device offline" in done.stderr:
        # Android starts its adb anew when Wireless debugging is switched. Nothing of the command has reached it.
        subprocess.run(["adb", "reconnect", "offline"], capture_output=True, timeout=30)
        subprocess.run(["adb", "wait-for-device"], capture_output=True, timeout=60)
        done = subprocess.run(["adb", *args], capture_output=True, timeout=timeout)
    if check and done.returncode:
        raise RuntimeError(f"adb {' '.join(args)}: {done.stdout.decode(errors='replace')} {done.stderr.decode(errors='replace')}")
    return done.stdout if binary else done.stdout.decode(errors="replace").strip()


def shell(command, timeout=120, check=True):
    return adb("shell", command, timeout=timeout, check=check)


class Screen:
    """What is on the screen now, by the texts a person reads."""

    def __init__(self, out):
        self.out, self.count, self.silent = out, 0, []

    def tree(self):
        shell("rm -f /sdcard/ui.xml", check=False)
        said = shell("uiautomator dump /sdcard/ui.xml", check=False)
        text = shell("cat /sdcard/ui.xml", check=False)
        try:
            return ET.fromstring(text[text.index("<?xml"):])
        except (ValueError, ET.ParseError):
            # Android gives nothing while anything on the screen still changes, such as in the first minute of a system.
            self.silent.append(said.strip()[-120:] or "nothing")
            return None

    @staticmethod
    def middle(node):
        left, top, right, bottom = map(int, re.findall(r"-?\d+", node.get("bounds")))
        return (left + right) // 2, (top + bottom) // 2

    def nodes(self):
        root = self.tree()
        if root is None:
            return []
        found = []
        for node in root.iter("node"):
            label = node.get("text") or node.get("content-desc") or ""
            if label:
                found.append((label, *self.middle(node), node.get("package"), node.get("enabled") == "true"))
        return found

    def switch(self, label):
        """The switch in the row of [label]: the words themselves open a page."""
        root = self.tree()
        if root is None:
            return None
        rows = [node for node in root.iter("node") if any(child.get("text") == label for child in node.iter("node"))
                and any(child.get("checkable") == "true" for child in node.iter("node"))]
        # The innermost row that holds both comes last.
        return next((self.middle(child) for child in rows[-1].iter("node") if child.get("checkable") == "true"), None) if rows else None

    @staticmethod
    def wait_for_app(nodes):
        """Android covers the screen with "... isn't responding" on a slow emulator. For NewEra itself that is a failure."""
        button = next((node for node in nodes if node[3] == "android" and node[0] == "Wait"), None)
        if button is None:
            return False
        said = next((node[0] for node in nodes if node[3] == "android" and "responding" in node[0]), "an app does not respond")
        print(f"    Android: {said}")
        if "NewEra" in said:
            raise RuntimeError(said)
        shell(f"input tap {button[1]} {button[2]}")
        time.sleep(2)
        return True

    def show(self, name):
        self.count += 1
        nodes = self.nodes()
        if self.wait_for_app(nodes):
            nodes = self.nodes()
        print(f"--- {self.count:02d} {name}")
        self.shoot(name)
        for label, _, _, package, enabled in nodes:
            print(f"    [{package.rsplit('.', 1)[-1]}]{'' if enabled else ' (off)'} {label[:160]}")
        return nodes

    def shoot(self, name):
        """The screen as a picture. Android 13 gives none of a page that asks for the screen lock."""
        picture = adb("exec-out", "screencap", "-p", binary=True, check=False)
        if picture.startswith(b"\x89PNG"):
            (self.out / f"{self.count:02d}-{name}.png").write_bytes(picture)

    def tap(self, pattern, wait=30, package=None):
        end = time.time() + wait
        self.silent = []
        while time.time() < end:
            nodes = self.nodes()
            if self.wait_for_app(nodes):
                continue
            for label, x, y, owner, enabled in nodes:
                if enabled and re.search(pattern, label) and (package is None or package in owner):
                    print(f"    tap: {label[:80]}")
                    shell(f"input tap {x} {y}")
                    return True
            time.sleep(1)
        print(f"    not found: {pattern}, last seen: {[node[0][:40] for node in nodes][:12]}" + (f"; {len(self.silent)} times no screen: {self.silent[-1]}" if self.silent else ""))
        return False


def latest():
    """The newest published version, by the address its page leads to: that is not limited per address as the API is."""
    with urllib.request.urlopen(RELEASES.replace("/download", "/latest"), timeout=60) as page:
        return re.fullmatch(r".*/tag/v([\d.]+)", page.url).group(1)


def download(version, folder):
    name = f"NewEra-{version}-{PACKAGE}.apk"
    target = folder / name
    if not target.exists():
        with urllib.request.urlopen(f"{RELEASES}/v{version}/{name}", timeout=60) as source:
            target.write_bytes(source.read())
    return target


def installed():
    match = re.search(r"versionName=(\S+)", shell(f"dumpsys package {PACKAGE}"))
    return match.group(1) if match else None


def wait_for_network(seconds=60):
    """A system that has just started has no network yet."""
    end = time.time() + seconds
    while time.time() < end:
        if re.search(r"NetworkAgentInfo.*VALIDATED", shell("dumpsys connectivity", check=False)):
            return True
        time.sleep(2)
    print("no validated network")
    return False


def wait_for_no_network(seconds=20):
    """Switching it off takes a slow system a moment. A download that began before waits for its answer first."""
    end = time.time() + seconds
    while time.time() < end and "Active default network: none" not in shell("dumpsys connectivity", check=False):
        time.sleep(1)


def may_install():
    return "allow" in shell(f"cmd appops get {PACKAGE} REQUEST_INSTALL_PACKAGES", check=False)


def prepare():
    """A phone on which the first setup is done."""
    adb("root", check=False)
    adb("wait-for-device")
    # A slow emulator reports that its own launcher hangs, and that message covers the screen.
    shell("settings put global hide_error_dialogs 1", check=False)
    shell(f"am start -W -n {START}")
    time.sleep(4)
    shell(f"am force-stop {PACKAGE}")
    if shell("id -u") == "0":
        owner = shell(f"stat -c %u /data/data/{PACKAGE}")
        shell(f"mkdir -p {PREFS.rsplit('/', 1)[0]}; echo '<?xml version=\"1.0\" encoding=\"utf-8\" standalone=\"yes\" ?>"
              f"<map><boolean name=\"initial_setup_auto_pending\" value=\"false\" /><boolean name=\"initial_setup_completed\" value=\"true\" />"
              f"</map>' > {PREFS}; chown {owner}:{owner} {PREFS}; chmod 660 {PREFS}")
    else:
        print("    a system that is locked like a phone in a shop: the first setup stays open")
    shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard", check=False)
    close_message_of_another_app()


def settle(most=240):
    """
    Right after its start a phone updates Google's apps for minutes, and Android 13 then delivers a tap many seconds late.
    So the calls and notifications wait until there is less to do. It is no cure for an emulator that freezes as a whole:
    that depends on what draws for it, see device-run.yml.
    """
    started, calm, loads = time.time(), 0, []
    while calm < 3 and time.time() - started < most:
        load = shell("cat /proc/loadavg", check=False).split()
        if not load:
            print("    the phone does not answer, so there is nothing to wait for", flush=True)
            return
        loads.append(float(load[0]))
        calm = calm + 1 if loads[-1] < 3 else 0
        if calm < 3:
            time.sleep(5)
    print(f"    the phone is {shell('cut -d. -f1 /proc/uptime', check=False)} s old, its load went from {loads[0]} to {loads[-1]} in {time.time() - started:.0f} s", flush=True)


def close_message_of_another_app():
    """The message may be older than the setting that hides it. It goes with its app. One about NewEra stays and counts."""
    for app in re.findall(r"Application Not Responding: ([\w.]+)", focused()):
        if app != PACKAGE:
            print(f"    {app} of the emulator hangs, its message is closed")
            shell(f"am force-stop {app}", check=False)
            time.sleep(2)


def stack():
    """The activities from front to back, and whether NewEra still runs in the same process."""
    text = shell("dumpsys activity activities", check=False)
    names = re.findall(r"\* Hist\s+#\d+: ActivityRecord\{\S+ \S+ (\S+)", text)
    return f"process {shell(f'pidof {PACKAGE}', check=False) or 'gone'}, activities {' > '.join(names[:5])}"


def one_update(args, screen, allowed):
    """From the notice on the home page to the installed version. [allowed]: NewEra may install apps already."""
    print(f"=== {args.before} to {args.after}, installing apps {'was allowed before' if allowed else 'has to be allowed on the way'}")
    adb("uninstall", PACKAGE, check=False)
    adb("install", str(download(args.before, screen.out)))
    if allowed:
        shell(f"cmd appops set {PACKAGE} REQUEST_INSTALL_PACKAGES allow")
    prepare()
    wait_for_network()
    shell(f"rm -f /data/data/{PACKAGE}/shared_prefs/*update*.xml; logcat -c", check=False)
    shell(f"am start -W -n {START}")
    time.sleep(8)
    screen.show("home")
    screen.tap(rf"Version {re.escape(args.after)}", wait=20)
    time.sleep(2)
    screen.show("updates")
    screen.tap(r"^Install", wait=15)
    switched = False
    for step in range(12):
        time.sleep(3)
        labels = " | ".join(node[0] for node in screen.show("installing"))
        print("    " + stack())
        if installed() == args.after:
            break
        if "Allow from this source" in labels:
            if not switched:
                switched = screen.tap(r"Allow from this source", wait=2)
                time.sleep(2)
                # Android brings its own question to the front as soon as the permission is given.
                print(f"    may install: {may_install()}, {stack()}")
        elif not screen.tap(r"^Settings$", wait=1, package="installer"):
            screen.tap(r"^(Update|Install|Update anyway|Install anyway)$", wait=1, package="installer")
    screen.show("after")
    done = installed() == args.after
    print(f"=== {'PASS' if done else 'FAIL'} installed now: {installed()}")
    events = shell("logcat -d -b events,main,system", check=False)
    (screen.out / f"logcat-{'allowed' if allowed else 'first'}.txt").write_text(events)
    # Whether the installed version found the new one at all: that depends on GitHub, which limits questions per address.
    said = [index for index, line in enumerate(events.splitlines()) if "NewEra update" in line]
    print("\n".join(line[:230] for index in said for line in events.splitlines()[index:index + 2]) or "NewEra said nothing about updates")
    wanted = r"am_kill|am_proc_died|am_proc_start|wm_(create|finish|destroy)_activity|wm_restart|PackageInstaller|InstallStart|InstallStag|StorageManager.*(kill|op)|Killing"
    lines = [line for line in events.splitlines() if re.search(wanted, line) and re.search(r"newera|packageinstaller|InstallS|PackageInst|ettings", line)]
    print("\n".join(line[:230] for line in lines[-70:]))
    return done


def update(args, out):
    screen = Screen(out)
    results = [one_update(args, screen, allowed) for allowed in (True, False)]
    (out / "app.log").write_text(shell(f"cat /sdcard/Android/data/{PACKAGE}/files/*.log", check=False))
    return 0 if all(results) else 1


def offer(args, out):
    """The update inside a build that isn't published yet, up to the signature: only a published NewEra has the real key.
    The internet is off at the first tap, as in a car park, and back at the second."""
    screen = Screen(out)
    adb("install", args.apk[0])
    prepare()
    wait_for_network()
    shell(f"rm -f /data/data/{PACKAGE}/shared_prefs/*update*.xml", check=False)
    shell(f"am start -W -n {START}")
    screen.tap(r"^Version [\d.]+ is", wait=120)
    time.sleep(2)
    screen.show("updates")
    shell("svc wifi disable; svc data disable")
    wait_for_no_network()
    screen.tap(r"^Install", wait=15)
    said, end = False, time.time() + 12
    while not said and time.time() < end:
        time.sleep(2)
        said = any("no internet connection" in node[0] for node in screen.nodes())
    screen.show("without-internet")
    shell("svc wifi enable; svc data enable")
    time.sleep(3)
    wait_for_network()
    screen.tap(r"^Install", wait=15)
    text, end = "", time.time() + 90
    while "NewEra key" not in text and time.time() < end:
        time.sleep(2)
        text = " | ".join(node[0] for node in screen.nodes())
    screen.show("after")
    print(shell("logcat -d -s NewEra:*", check=False)[-3000:])
    done = said and "NewEra key" in text
    print(f"=== {'PASS' if done else 'FAIL'} said that there is no internet: {said}, downloaded and checked afterwards: {'NewEra key' in text}")
    return 0 if done else 1


def cold_starts(count):
    times = []
    for _ in range(count):
        shell(f"am force-stop {PACKAGE}")
        time.sleep(1.5)
        times.append(int(re.search(r"TotalTime: (\d+)", shell(f"am start -W -n {START}")).group(1)))
        time.sleep(2)
    return times


def measure(args, out):
    results = []
    for apk in [download(latest() if version == "latest" else version, out) for version in args.release] + [Path(apk) for apk in args.apk]:
        adb("uninstall", PACKAGE, check=False)
        wait_for_network()
        adb("install", str(apk))
        prepare()
        fresh = cold_starts(args.starts)
        # What Android does by itself in the first nights: it compiles the parts the APK and the use name.
        shell(f"am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE {PACKAGE}/androidx.profileinstaller.ProfileInstallReceiver", check=False)
        time.sleep(2)
        shell(f"cmd package compile -m speed-profile -f {PACKAGE}", check=False)
        starts = cold_starts(args.starts)
        time.sleep(8)
        memory = shell(f"dumpsys meminfo {PACKAGE}")
        pid = shell(f"pidof {PACKAGE}").split()[0]
        ticks = lambda: sum(map(int, shell(f"cat /proc/{pid}/stat").rsplit(")", 1)[1].split()[11:13]))
        shell(f"dumpsys gfxinfo {PACKAGE} reset", check=False)
        before = ticks()
        time.sleep(20)
        spent = (ticks() - before) * 10
        frames = re.search(r"Total frames rendered: (\d+)", shell(f"dumpsys gfxinfo {PACKAGE}", check=False))
        row = {"apk": apk.name, "bytes": apk.stat().st_size, "start_ms_after_installation": statistics.median(fresh),
               "start_ms_compiled": statistics.median(starts), "starts": [fresh, starts],
               "pss_kb": int(re.search(r"TOTAL PSS:\s+(\d+)", memory).group(1)), "cpu_ms_in_20_s_on_the_home_page": spent,
               "frames_in_20_s_on_the_home_page": int(frames.group(1)) if frames else None,
               "code_bytes": int(shell(f"du -sk $(dirname $(pm path {PACKAGE} | head -1 | cut -d: -f2)) | cut -f1")) * 1024,
               "threads": int(shell(f"ls /proc/{pid}/task | wc -l"))}
        (out / f"meminfo-{apk.stem}.txt").write_text(memory)
        results.append(row)
        print(json.dumps(row, indent=1))
    (out / "measure.json").write_text(json.dumps(results, indent=1))
    return 0


def instrument(name, seconds=100, **options):
    extras = " ".join(f"-e {key} {value}" for key, value in options.items())
    started = time.time()
    try:
        text = shell(f"timeout {seconds} am instrument --no-hidden-api-checks -w -e probe {name} {extras} {RUNNER}", timeout=seconds + 20, check=False)
    except subprocess.TimeoutExpired:
        text = "no end"
    passed = "INSTRUMENTATION_CODE: -1" in text and "error=" not in text
    # The ad service may have no ad for an emulator. That is an answer too, so it is printed.
    told = [line for line in text.splitlines() if "NOT_RUN" in line or re.search(r"RESULT: (video|banner)=", line)]
    if told:
        print("    " + " ".join(told)[:300])
    # What the apps of this system show to the voice search, and each step after a failure. How late sound and picture were.
    if name in ("voice", "av-playout", "picture-cost", "phone-pages", "phone-app", "notices", "pairing-search", "bluetooth", "desktop-knob", "ads-config", "car-lock-facts", "live-density", "live-picture", "app-shapes", "phone-sleep", "phone-sleep-pin", "phone-sleep-kinds"):
        # A failure is told by the last steps, not by the first ones.
        cut = lambda line: line if len(line) <= (1500 if passed else 4000) else line[:1500] if passed else f"{line[:1000]} … {line[-3000:]}"
        print("\n".join("    " + cut(line) for line in text.splitlines() if "RESULT: " in line and "RESULT: error=" not in line))
    reason = "" if passed else re.sub(r"\s+", " ", text)[-900 if "error=" not in text else 0:][:3000]
    print(f"{'PASS' if passed else 'FAIL'}  {name}  {time.time() - started:.0f} s  {reason}", flush=True)
    shell(f"am force-stop {PACKAGE}; input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; input keyevent KEYCODE_HOME", check=False)
    return passed, text


EMULATOR_MEMORY = []


def watch_emulator():
    """Notes every five seconds how much memory of this computer the emulator holds."""
    def note():
        while True:
            said = subprocess.run(["ps", "-eo", "rss,args"], capture_output=True).stdout.decode(errors="replace")
            EMULATOR_MEMORY.append(sum(int(line.split()[0]) for line in said.splitlines() if "qemu-system" in line) // 1024)
            time.sleep(5)
    threading.Thread(target=note, daemon=True).start()


def live_log(file):
    """Follows the log from outside. What Android said last is otherwise lost together with the emulator."""
    with open(file, "wb") as out:
        return subprocess.Popen(["adb", "logcat", "-b", "main,system,events", "-v", "time"], stdout=out, stderr=subprocess.DEVNULL)


def emulator_ended(live):
    """A probe without an answer may have lost its whole phone. Then this computer knows why, and Android does not."""
    if adb("get-state", check=False) == "device":
        return
    print("    The emulator itself has ended, so no probe after this one can run.")
    print(f"    Its memory in MB, every five seconds: {EMULATOR_MEMORY[-40:]}")
    for command in (["free", "-m"], ["sudo", "-n", "dmesg", "--ctime"], ["find", "/tmp/android-runner", "-name", "*.dmp", "-size", "+0"]):
        said = subprocess.run(command, capture_output=True, timeout=20).stdout.decode(errors="replace").splitlines()
        if "dmesg" in command:
            said = [line for line in said if re.search(r"(?i)oom|out of memory|killed|segfault|trap|qemu", line)]
        print("\n".join("    " + line[:230] for line in said[-12:]), flush=True)
    print("    What Android said last:")
    print("\n".join("    " + line[:230] for line in live.read_text(errors="replace").splitlines()[-70:]), flush=True)


def tap_build_number():
    """The last row of About phone, once that page was opened at it."""
    width, height = map(int, re.search(r"(\d+)x(\d+)", shell("wm size")).groups())
    shell(f"for i in 1 2 3 4 5 6 7; do input tap {width // 3} {int(height * 0.92)}; done")


def scroll_to_row(screen, label, from_top=False):
    """Brings a row of a settings page into view, and looks at the page from its beginning first if it may have been passed."""
    height = int(re.search(r"\d+x(\d+)", shell("wm size")).group(1))

    def seen():
        nodes = screen.nodes()
        row = next((node for node in nodes if node[0] == label), None)
        # Where the page stands. The clock of the phone is no part of it.
        return row, [node[:3] for node in nodes if node[3] != "com.android.systemui"]

    row, before = seen()
    if from_top and not row:
        for _ in range(20):
            shell("input swipe 500 600 500 1900 120")
            time.sleep(1)
            row, now = seen()
            if row or (now and now == before):
                break
            before = now
    for _ in range(40):
        # At the lower edge the gesture bar of Android takes the tap.
        if row and row[2] < height * 0.8:
            return True
        # Slowly: a page that is thrown runs past the row that is looked for.
        shell("input swipe 500 1700 500 1100 400" if row else "input swipe 500 1700 500 700 1200")
        time.sleep(1)
        row, now = seen()
        if not row and now and now == before:
            break
        before = now
    return False


def developer_options(wireless=False):
    """Opens the page on an Android that nobody has made a developer's phone yet."""
    page = "am force-stop com.android.settings; am start -W -a android.settings.APPLICATION_DEVELOPMENT_SETTINGS"
    opened = shell(page, check=False)
    if "Disabled" in opened:
        # Up to Android 14 the page is switched on by the settings alone, when the build number is tapped.
        shell("settings put global development_settings_enabled 0")
        shell("am force-stop com.android.settings; am start -W -a android.settings.DEVICE_INFO_SETTINGS --es :settings:fragment_args_key build_number "
              "--ez :settings:show_fragment_args 1", check=False)
        time.sleep(3)
        # The clock on this page keeps uiautomator from reading it, so its last row is brought to where it is tapped.
        for _ in range(4):
            shell("input swipe 500 1700 500 500 200")
            time.sleep(0.7)
        time.sleep(1)
        tap_build_number()
        time.sleep(2)
        print(f"    developer options after seven taps: {shell('settings get global development_settings_enabled', check=False)}")
        if wireless:
            shell("settings put global adb_wifi_enabled 1")
        opened = shell(page, check=False)
    return opened


def pairing(screen):
    """The pairing window of Android shows a code and a port, as on the phone of a driver."""
    shell("settings put global development_settings_enabled 1; settings put global adb_wifi_enabled 1")
    time.sleep(3)
    if any(re.search("Allow wireless debugging", node[0]) for node in screen.show("wireless")):
        screen.tap(r"^(Allow|ALLOW)$", wait=5)
    opened = developer_options(wireless=True)
    print("    " + opened.replace("\n", " "))
    time.sleep(3)
    scroll_to_row(screen, "Wireless debugging")
    screen.show("developer-options")
    for _ in range(3):
        # A list that is still moving takes a tap as "stop", and the page stays closed.
        screen.tap(r"^Wireless debugging$", wait=5)
        time.sleep(3)
        if not any(node[0] == "USB debugging" for node in screen.nodes()):
            break
    address = re.compile(r"[\d.]+:(\d+)")
    connect = next((match.group(1) for match in (address.fullmatch(node[0]) for node in screen.nodes()) if match), None)
    if not screen.tap(r"^Pair device with pairing code$", wait=15):
        screen.show("no-pairing")
        return False, "no pairing window"
    time.sleep(2)
    labels = [node[0] for node in screen.nodes()]
    code = next((label for label in labels if re.fullmatch(r"\d{6}", label)), None)
    port = next((match.group(1) for match in map(address.fullmatch, labels) if match), None)
    if not (code and port and connect):
        screen.show("no-code")
        return False, f"code {bool(code)}, port {port}, connect {connect}"
    return instrument("wireless-pairing", pairing_port=port, code=code, connect_port=connect)


def drive_time(args):
    """The hours at the beginning come once, also for a NewEra that was removed and installed again."""
    record = "settings get global newera_drive_time"
    shell(f"settings delete global newera_drive_time; pm clear {PACKAGE}")
    shell(f"pm grant {PACKAGE} android.permission.WRITE_SECURE_SETTINGS")
    first, text = instrument("drive-time")
    before = shell(record)
    adb("uninstall", PACKAGE)
    kept = shell(record)
    print(f"    in Android's settings: {before}; without NewEra: {'the same' if kept == before else kept}")
    adb("install", "-t", args.apk[0])
    second, more = instrument("drive-time", again=1)
    return first and second and kept == before != "null", f"{text}\n\n{more}"


def emulated_modem():
    """Makes the calls a probe asks for. Only the console of the emulator can, and that is outside of Android."""
    done = threading.Event()

    def serve():
        while not done.is_set():
            try:
                wish = shell("settings get global newera_gsm", check=False)
                match = re.fullmatch(r"(call|cancel|accept):(\+?\d+)", wish)
                if match:
                    said = adb("emu", "gsm", *match.groups(), check=False)
                    print(f"    modem: {match.group(1)} {said}")
                    shell("settings delete global newera_gsm", check=False)
            except subprocess.TimeoutExpired:
                pass
            done.wait(0.4)

    threading.Thread(target=serve, daemon=True).start()
    return done


def hang_up():
    """Ends what an earlier probe has left behind when it broke off. The emulator rings no number that it still holds."""
    for number in ("+966501234567", "0112223344"):
        adb("emu", "gsm", "cancel", number, check=False)
    time.sleep(1)
    # Without a call this key turns the screen off.
    if re.search(r"mCallState=[12]", shell("dumpsys telephony.registry", check=False)):
        shell("input keyevent KEYCODE_ENDCALL")
        time.sleep(2)


def modem_alone(tries=12):
    """Calls that only Android and the emulator know: NewEra does not run. Says how many of them the modem loses."""
    def state():
        # Each SIM card has a line. 0 nothing, 1 ringing, 2 in a call.
        return max(map(int, re.findall(r"mCallState=(\d)", shell("dumpsys telephony.registry", check=False))), default=0)

    def reaches(wanted, seconds):
        end = time.time() + seconds
        while time.time() < end:
            if state() == wanted:
                return True
            time.sleep(0.3)
        return False

    shell(f"am force-stop {PACKAGE}", check=False)
    rang = taken = kept = ended_by_android = 0
    for _ in range(tries):
        adb("emu", "gsm", "call", "+966501234567", check=False)
        if not reaches(1, 8):
            continue
        rang += 1
        time.sleep(0.5)
        shell("logcat -b radio -c", check=False)
        shell("input keyevent KEYCODE_CALL")
        if reaches(2, 5):
            taken += 1
            time.sleep(2)
            kept += state() == 2
        ended_by_android += "HANGUP" in shell("logcat -d -b radio -v brief", check=False)
        shell("input keyevent KEYCODE_ENDCALL")
        adb("emu", "gsm", "cancel", "+966501234567", check=False)
        reaches(0, 8)
        time.sleep(1)
    print(f"    without NewEra: {rang} of {tries} calls rang, {taken} were taken, {kept} went on for 2 s, {ended_by_android} were ended by Android", flush=True)
    return rang > 0


def probes(args, out):
    adb("install", "-t", args.apk[0])
    adb("install", "-t", args.tests)
    prepare()
    shell(f"appops set {PACKAGE} SYSTEM_ALERT_WINDOW allow", check=False)
    wait_for_network()
    # The browser opens a page at once, without its welcome.
    shell("echo '_ --disable-fre --no-default-browser-check --no-first-run' > /data/local/tmp/chrome-command-line; "
          "chmod 644 /data/local/tmp/chrome-command-line", check=False)
    # NewEra gets a shell, not root, and its helpers refuse anything else.
    adb("unroot", check=False)
    time.sleep(2)
    adb("wait-for-device")
    results = {}
    watch_emulator()
    android = int(shell("getprop ro.build.version.sdk"))
    for name in args.probe or [name for name in PROBES if android >= 37 or name not in ONLY_ANDROID_17]:
        shell("logcat -c", check=False)
        close_message_of_another_app()
        if name == "modem-alone":
            results[name] = modem_alone()
            print(f"{'PASS' if results[name] else 'FAIL'}  {name}", flush=True)
            continue
        if name == "phone-app":
            hang_up()
        if name == "pairing-search":
            shell("settings put global development_settings_enabled 1")
            print("    " + developer_options().replace("\n", " "))
        if name in ("phone-app", "notices"):
            settle()
        modem = emulated_modem() if name == "phone-app" else None
        live = out / f"{name}-live.txt"
        follower = live_log(live)
        passed, text = instrument(name, 260 if name in ("av-playout", "ads-start", "unity-ads", "voice", "phone-pages", "phone-app", "notices", "car-lock-facts", "app-shapes", "live-picture") else 200 if name in ("phone-sleep", "pairing-search") else 480 if name in ("phone-sleep-pin", "phone-sleep-kinds") else 100)
        if modem:
            modem.set()
        follower.kill()
        if name in ("phone-app", "notices"):
            for picture in shell(f"ls /sdcard/Android/data/{PACKAGE}/files/", check=False).split():
                if re.fullmatch(name + r"-[\w-]+\.png", picture):
                    adb("pull", f"/sdcard/Android/data/{PACKAGE}/files/{picture}", out / picture, check=False)
        results[name] = passed and results.get(name, True)
        if name == "phone-pages":
            for page in ("home", "settings", "settings-search"):
                name_png = f"phone-{page}.png"
                adb("pull", f"/sdcard/Android/data/{PACKAGE}/files/{name_png}", out / name_png, check=False)
        # A probe that waited in vain is explained by what came long before its end.
        log = shell("logcat -d -t 3000" if passed else "logcat -d", check=False)
        (out / f"{name}.txt").write_text(text + "\n\n" + log)
        if "banner=none" in text:
            told = [line for line in log.splitlines() if re.search(r"(?i)ironsource|levelplay|unityads", line) and re.search(r"(?i)banner|error|fail|exception", line)]
            print("\n".join("    " + line[:330] for line in told[-25:]))
        if not passed:
            emulator_ended(live)
        live.unlink()
        if not passed:
            crash = shell("logcat -d -b crash", check=False).splitlines()[:25]
            told = [line for line in log.splitlines() if re.search(r" (NewEra|TestRunner|HeadSwap\w*|System.err) *:| (ActivityTaskManager|ActivityManager) *:.*newera| (PowerManagerService|Keyguard\w*|SystemUI\w*|MediaRouter\w*|WindowManager) *:", line)][-40:]
            print("\n".join("    " + line[:230] for line in crash + told))
        if not passed and name == "vdm-ime":
            # Who asked for the keyboard, who refused it, and where the touch went.
            heard = re.compile(r" (ImeTracker|InputMethod\w*|IMMS\w*|InputDispatcher|InputManager\w*|InsetsController|PowerManagerService|NewEra|LatinIME\w*|GoogleInputMethod\w*) *:")
            print("\n".join("    " + line[:300] for line in [line for line in log.splitlines() if heard.search(line)][-140:]))
        if not passed and name == "phone-app":
            # Only Android's own words say whether the call rang, was answered or had ended. The number is made up.
            heard = re.compile(r"(?i) (Telecom\w*|AS\.\w+|MediaFocusControl|TelephonyConnection\w*|GsmCdma\w+|InCallController|PhoneWindowManager) *:")
            calls = [line for line in log.splitlines() if heard.search(line) or "setMode" in line or "KEYCODE_CALL" in line]
            print("\n".join("    " + line[:260] for line in calls[-160:]))
    if not args.probe:
        shell("logcat -c", check=False)
        results["wireless-pairing"], text = pairing(Screen(out))
        (out / "wireless-pairing.txt").write_text(text + "\n\n" + shell("logcat -d -t 3000", check=False))
        results["drive-time"], text = drive_time(args)
        (out / "drive-time.txt").write_text(text)
    (out / "probes.json").write_text(json.dumps(results, indent=1))
    print("RESULT " + json.dumps(results))
    return 0 if all(results.values()) else 1


def front():
    """The activity a person sees."""
    match = re.search(r"topResumedActivity=ActivityRecord\{\S+ \S+ (\S+)", shell("dumpsys activity activities", check=False))
    return match.group(1) if match else ""


def focused():
    """The window that gets the next touch."""
    return " ".join(re.findall(r"mCurrentFocus=(.*)", shell("dumpsys window", check=False)))


def notice(number=72):
    """Title and text of a notification of NewEra, and whether the code can be typed into it."""
    text = shell("dumpsys notification --noredact", check=False)
    for record in re.split(r"\n\s+NotificationRecord\(", text)[1:]:
        if f"pkg={PACKAGE}" in record[:300] and re.search(rf"\bid={number}\b", record[:300]):
            said = {key: match.group(1) if (match := re.search(rf"android\.{key}=\w+ \((.*?)\)\n", record, re.S)) else "" for key in ("title", "text")}
            return said["title"], said["text"], "Type the code" in record
    return "", "", False


def rights():
    """What "Allow all" stands for, as Android itself reports it."""
    permissions = shell(f"dumpsys package {PACKAGE}", check=False)
    return {
        "stay activated": "android.permission.WRITE_SECURE_SETTINGS: granted=true" in permissions,
        "notifications": PACKAGE in shell("settings get secure enabled_notification_listeners", check=False),
        "over other apps": "allow" in shell(f"cmd appops get {PACKAGE} SYSTEM_ALERT_WINDOW", check=False),
        "battery": PACKAGE in shell("cmd deviceidle whitelist", check=False),
        "updates": may_install(),
        "nearby": "android.permission.BLUETOOTH_CONNECT: granted=true" in permissions,
        "calls": "android.permission.READ_PHONE_STATE: granted=true" in permissions,
        "microphone": "android.permission.RECORD_AUDIO: granted=true" in permissions,
    }


def question_about_the_network(screen):
    """Where Android's question about this network has its answers. While the reader works, nobody may look at the screen
    with uiautomator: Android switches every accessibility service off for that moment."""
    shell("settings put global development_settings_enabled 1; settings put global adb_wifi_enabled 1")
    time.sleep(4)
    nodes = screen.show("the-question-beforehand")
    places = [next((node[1:3] for node in nodes if re.search(words, node[0])), None) for words in ("^Always allow on this network$", "^(Allow|ALLOW)$")]
    shell("input keyevent KEYCODE_BACK")
    time.sleep(1)
    shell("settings put global adb_wifi_enabled 0; settings put global development_settings_enabled 0")
    return places


def process():
    return shell(f"pidof {PACKAGE}", check=False).strip()


def stayed(step, before):
    """Up to 0.0.64 Android ended NewEra in the middle of its activation, and the page was gone for some seconds."""
    said = re.findall(r"ACTIVATION without a new start: (.*)|ACTIVATION start: .*(stays=\w+)", shell("logcat -d -s NewEra:*", check=False))
    step("NewEra went on through its activation and never left the screen", before and process() == before, f"process {before} and {process()}, {said}")


def activated():
    """The last word of NewEra about an activation."""
    said = re.findall(r"ACTIVATION (ready|failed)|phase=(FAILED)", shell("logcat -d -s NewEra:*", check=False))
    return "".join(said[-1]) if said else ""


def like_a_phone():
    """An emulator has no cable, so its debugging listens at a port that it names nowhere. On a phone it does not, and what
    NewEra cannot explain it leaves alone. Named, the port is one that the phone has already: NewEra may use it, once it is allowed."""
    if int(shell("getprop ro.build.version.sdk")) >= 37:
        adb("tcpip", "5555", check=False)
        time.sleep(3)
        adb("wait-for-device", timeout=60)
        settled()


def what_debugging_did(always=True):
    """How Android took the code, and how often it refused the key afterwards: its own words beside those of NewEra."""
    refused = shell("logcat -d -s NewEra:*", check=False).count("reason=AUTHORIZATION_REJECTED")
    print(f"    the key was refused {refused} times after the code")
    if always or refused > 4:
        lines = shell("logcat -b all -d -v time", check=False).splitlines()
        told = [line for line in lines if re.search(r"(?i)[ /]adbd|AdbDebugging|AdbKeyStore|AdbService|PHONE (pairing|activation)|operation=pair", line)]
        print("\n".join("    " + re.sub(r"\b\d{6}\b", "(code)", line)[:230] for line in told[-90:]))


def keeps_a_port():
    """Android 17: the number of the port at which debugging answers without a network."""
    port = shell("getprop service.adb.tcp.port", check=False).strip()
    return port if port not in ("", "0", "-1") and int(shell("getprop ro.build.version.sdk")) >= 37 else ""


def compiled():
    """What Android says about the code of NewEra."""
    told = re.search(r"\[" + re.escape(PACKAGE) + r"\]\n(.*?)(?=\n *\[[a-z]\w*\.|\Z)", shell("dumpsys package dexopt", check=False), re.S)
    return " ".join(re.findall(r"\[(?:status|reason)=[^\]]*\]", told[1])) if told else ""


def without_wifi(screen, step, until, what, ask=False):
    """Wi-Fi is for the activation. Then the phone leaves the house, a cable starts debugging anew, and NewEra is swept away.
    Returns whether Android 17 was allowed to drive without Wi-Fi."""
    allowed = False
    android17 = int(shell("getprop ro.build.version.sdk")) >= 37
    if ask and android17:
        # The page asks when nothing else covers it.
        shell(f"am start -W -n {START}")
        asked = until(lambda: any(node[0] == "Drive without Wi-Fi" for node in screen.nodes()), 30)
        screen.show("drive-without-wifi")
        step("Android 17 asks once whether it may drive without Wi-Fi", asked is not None, f"after {asked} s")
        screen.tap("^Allow$", wait=10, package=PACKAGE)
        took = until(lambda: "Local ADB recovery prepared" in shell("logcat -d -s NewEra:*", check=False), 60)
        allowed = step("The way to debugging is set up with one tap", took is not None and keeps_a_port(), f"after {took} s, port {keeps_a_port()}")
        if not allowed:
            print("\n".join("    " + line[:260] for line in shell("logcat -d -s NewEra:*", check=False).splitlines()[-25:]))
        time.sleep(3)
    before, marks = process(), ("ACTIVATION start", "STOPPED protocol=1", "ACTIVATION failed")
    shell("logcat -c; svc wifi disable; input keyevent KEYCODE_HOME")
    time.sleep(4)
    daemon = shell("pidof adbd", check=False)
    port = keeps_a_port()
    adb(*(("tcpip", port) if port else ("usb",)), check=False)
    time.sleep(2)
    adb("wait-for-device", timeout=60)
    settled()
    task = re.search(r"taskId=(\d+):[^\n]*" + re.escape(PACKAGE), shell("am stack list", check=False))
    if task:
        shell(f"am stack remove {task[1]}", check=False)
    # The longest pause after which NewEra would ask for a network is 20 seconds.
    time.sleep(25)
    said = [line.strip()[-160:] for line in shell("logcat -d -s NewEra:* HeadSwapDelegated:*", check=False).splitlines() if any(mark in line for mark in marks)]
    step(f"After {what} the activation outlives Wi-Fi, a new start of debugging and the list of recent apps",
         before and process() == before and not said, f"process {before} and {process()}, adbd {daemon} and {shell('pidof adbd', check=False)}, task {task and task[1]}, {said}")
    step(f"After {what} nobody is asked for Wi-Fi", not notice(76)[0], str(notice(76)))
    shell(f"am start -W -n {START}")
    took = until(lambda: any(node[0] in ("Connect", "Ready to connect") for node in screen.nodes()), 30)
    labels = [node[0] for node in screen.show("without-wifi")]
    step(f"After {what} NewEra is ready for the next drive without Wi-Fi", took is not None, f"after {took} s, {labels[:12]}")
    if android17:
        # A line from before the loss does not count.
        took = until(lambda: re.findall("VDM host (lost|ready)", shell("logcat -d -s NewEra:*", check=False))[-2:] == ["lost", "ready"], 60)
        step(f"After {what} the car screen of Android 17 is back without Wi-Fi", took is not None, f"after {took} s")
    print("\n".join("    " + line[:260] for line in shell("logcat -d -s NewEra:*", check=False).splitlines()[-25:]))
    shell("svc wifi enable")
    wait_for_network()
    return allowed


def by_itself(args, screen, step, until, places, what_android_did):
    """From the one answer on, the person enters the screen lock and allows the network. Everything else is NewEra's."""
    step("Allow leads to Accessibility", screen.tap("^Allow$", wait=10, package=PACKAGE) and until(lambda: "ettings" in front(), 15) is not None, front())
    time.sleep(2)
    screen.show("accessibility")
    if not any(node[0] == "NewEra automatic pairing" for node in screen.nodes()):
        scroll_to_row(screen, "NewEra automatic pairing")
    screen.tap("^NewEra automatic pairing$", wait=10)
    time.sleep(2)
    screen.show("the-service")
    screen.tap("^Use NewEra automatic pairing$", wait=10)
    time.sleep(2)
    screen.show("what-android-says-about-it")
    if not step("The person switches the service on", screen.tap("^(Allow|ALLOW)$", wait=10)):
        return
    # From here on nothing reads the screen but NewEra.
    started, locks, questions, said, seen, before = time.time(), 0, 0, [], [], process()
    while time.time() - started < 300 and not activated():
        page = front()
        if not seen or seen[-1] != page:
            seen.append(page)
            print(f"    {time.time() - started:.0f} s: {page}", flush=True)
            screen.count += 1
            screen.shoot("by-itself")
        # A person answers what they see: the window is there a moment after its activity. Keys that come before it go nowhere.
        if re.search("ConfirmLock|ConfirmDeviceCredential", page) and until(lambda: "Confirm" in focused(), 10) is not None:
            locks += 1
            shell("input text 1234; input keyevent KEYCODE_ENTER")
            time.sleep(2)
        elif "WifiDebugging" in page and all(places) and until(lambda: "WifiDebugging" in focused(), 10) is not None:
            questions += 1
            time.sleep(1)
            for x, y in places:
                shell(f"input tap {x} {y}")
                time.sleep(0.7)
        title = notice()[0]
        if title and title not in said:
            said.append(title)
        time.sleep(0.5)
    took, end = time.time() - started, activated()
    screen.count += 1
    screen.shoot("after-the-activation")
    print(f"    from the service to an activated NewEra: {took:.0f} s, the screen lock {locks} times, the network {questions} times")
    print("\n".join("    " + line[6:200] for line in shell("logcat -d -s NewEra:*", check=False).splitlines() if "pairing reader" in line))
    if not step("NewEra read the code, entered it and is active", end == "ready", end or "no end"):
        screen.show("where-it-stopped")
        what_debugging_did()
        what_android_did()
        return
    stayed(step, before)
    took = until(lambda: PACKAGE in front(), 20)
    step("The page of NewEra is in front", took is not None, f"after {took} s, {front()}")
    step("The screen lock and the network stay with the person", locks and questions, f"{locks} and {questions}")
    step("Nobody was asked to do NewEra's part", not said, str(said))
    took = until(lambda: all(rights().values()), 60)
    step("What was agreed to is allowed without another question", took is not None, f"after {took} s, {rights()}")
    services = shell("settings get secure enabled_accessibility_services", check=False)
    step("The reader is off again", PACKAGE not in services, services)
    screen.show("activated")

    allowed = without_wifi(screen, step, until, "the first activation", ask=True)

    def comes_back(what, begin, needs_wifi=True):
        """[begin] ends the activation. Only Wi-Fi is missing then, and only Wi-Fi is asked for."""
        shell("svc wifi disable; input keyevent KEYCODE_HOME")
        time.sleep(3)
        shell("logcat -c")
        begin()
        if needs_wifi:
            took = until(lambda: notice(76)[0] == "Connect to Wi-Fi", 240)
            step(f"After {what} NewEra asks for Wi-Fi", took is not None, f"after {took} s, {notice(76)}")
            shell("svc wifi enable")
        took = until(lambda: activated() == "ready", 150)
        done = step(f"After {what} it activates itself with Wi-Fi", took is not None, f"after {took} s, {activated()}")
        step(f"After {what} the request is gone", until(lambda: not notice(76)[0], 15) is not None, str(notice(76)))
        if not done:
            print("\n".join("    " + line[:240] for line in shell("logcat -d -s NewEra:*", check=False).splitlines()[-40:]))
        # An update runs uncompiled until a night on the charger, unless the activation asks for it. Android never does it for
        # a debug build.
        debug = bool(re.search(r"flags=\[[^\]]*\bDEBUGGABLE\b", shell(f"dumpsys package {PACKAGE}", check=False)))
        took = None if debug else until(lambda: "status=speed-profile" in compiled(), 120)
        if debug:
            print(f"    a debug build: {compiled()}")
        elif not step(f"After {what} Android has compiled NewEra", took is not None, f"after {took} s, {compiled()}"):
            print("\n".join(line[:240] for line in shell("logcat -d -s NewEra:* ProfileInstaller:* ArtService:* artd:*", check=False).splitlines() if re.search("CODE|rofile|dexopt", line)))
            print(shell(f"am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE {PACKAGE}/androidx.profileinstaller.ProfileInstallReceiver; cmd package compile -v -r bg-dexopt {PACKAGE}", check=False))
        without_wifi(screen, step, until, what)

    # The way to debugging that Android 17 was allowed to keep lasts until the phone restarts, so an update needs no network.
    comes_back("an update", lambda: adb("install", "-r", args.apk[0], timeout=240), needs_wifi=not allowed)

    def restart():
        adb("reboot")
        time.sleep(15)
        adb("wait-for-device", timeout=300)
        until(lambda: shell("getprop sys.boot_completed", check=False) == "1", 240)
        time.sleep(8)
        shell("input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard", check=False)
        time.sleep(3)
        shell("input text 1234; input keyevent KEYCODE_ENTER", check=False)
        like_a_phone()

    comes_back("a restart", restart)


def activation(args, out):
    """Nothing is switched on: no developer options, no wireless debugging, no permission. The phone has a screen lock."""
    screen, steps, started = Screen(out), [], time.time()

    def step(name, done, more=""):
        steps.append(bool(done))
        print(f"=== {'PASS' if done else 'FAIL'} {name} {more}", flush=True)
        return done

    def until(condition, seconds=20):
        begin = time.time()
        while time.time() - begin < seconds:
            if condition():
                return round(time.time() - begin, 1)
            time.sleep(0.3)
        return None

    def allow_what_android_asks():
        gone = 0
        for _ in range(8):
            if not re.search("permission", front(), re.I):
                # Android may take its question back and bring it again. A person would answer the second one.
                gone += 1
                if gone == 3:
                    return
                time.sleep(1)
                continue
            gone = 0
            if not screen.tap(r"^(Allow|ALLOW)$", wait=15):
                print(f"    nothing to allow: {front()}, {[node[0] for node in screen.nodes()]}")
                continue
            time.sleep(1.5)

    def what_android_did():
        """Who closed a question or a page: only Android's own log knows."""
        text = shell("logcat -d -v time NewEra:I ActivityTaskManager:I GrantPermissionsActivity:V PermissionController:V ActivityManager:I Activity:W InputDispatcher:W *:S", check=False)
        lines = [line for line in text.splitlines() if re.search(r"ermission|com\.newera|NewEra|died|Killing|ANR|not respond|android\.settings", line)]
        print("what Android did:\n" + "\n".join("    " + line[:240] for line in lines[-60:]))

    print("the system:", *(f"{name}={shell('getprop ' + name)}" for name in ("ro.build.type", "ro.adb.secure", "service.adb.tcp.port", "persist.adb.tcp.port")))
    shell("settings put global verifier_verify_adb_installs 0", check=False)
    adb("install", args.apk[0])
    if int(shell("getprop ro.build.version.sdk")) >= 36:
        # Android holds notifications back in the first two minutes after a start.
        until(lambda: float(shell("cat /proc/uptime").split()[0]) > 210, 210)
    shell("settings put global hide_error_dialogs 1; input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard", check=False)
    shell("settings put global adb_wifi_enabled 0; settings put global development_settings_enabled 0; locksettings set-pin 1234", check=False)
    wait_for_network()
    places = question_about_the_network(screen) if args.automatic else None
    if args.automatic:
        like_a_phone()
    shell(f"logcat -c; am start -W -n {START}")
    time.sleep(3)
    screen.show("first-start")
    screen.tap(r"^Continue$")
    time.sleep(2)
    screen.show("activation")
    screen.tap(r"^(Activate|Turn on Developer options)$")
    asked = until(lambda: re.search("permission", front(), re.I), 10)
    step("NewEra asks for its notifications first", asked is not None, f"after {asked} s")
    allow_what_android_asks()
    if not step("Basic activation needs no offline restoration consent",
                not any(node[0] == "Drive without Wi-Fi" for node in screen.nodes())):
        return 1
    offered = any(node[0] == "NewEra activates itself" for node in screen.show("who-reads-the-code"))
    step("NewEra offers to read the code itself", offered)
    granted = "android.permission.POST_NOTIFICATIONS: granted=true" in shell(f"dumpsys package {PACKAGE}", check=False)
    if not step("The answer about notifications counts", granted):
        what_android_did()

    def end(steps_expected):
        print(f"the whole way: {time.time() - started:.0f} s on this emulator")
        log = shell("logcat -d -s NewEra:* AndroidRuntime:E", check=False)
        (out / "activation.txt").write_text(log)
        print("\n".join(line[:260] for line in log.splitlines() if not re.search(r"\bat [\w.$]+\(", line))[-9000:])
        return 0 if all(steps) and len(steps) >= steps_expected else 1

    if args.automatic:
        by_itself(args, screen, step, until, places, what_android_did)
        return end(27)
    # Whoever leaves Android's page without switching the service on types the code. That is the only way to it.
    screen.tap("^Allow$", wait=10, package=PACKAGE)
    until(lambda: "ettings" in front(), 15)
    time.sleep(2)
    shell("input keyevent KEYCODE_BACK")
    step("Without the service the code can be entered by hand", screen.tap("^Enter the code by hand$", wait=15), front())
    time.sleep(1)
    screen.show("developer-options-are-off")
    screen.tap(r"^Open About phone$")
    time.sleep(3)
    (out / "about-phone.png").write_bytes(adb("exec-out", "screencap", "-p", binary=True))
    # The running clock on this page keeps uiautomator from reading it. The build number is the last row, and it is only
    # there without scrolling because NewEra opened the page at it.
    tap_build_number()
    time.sleep(2)
    screen.show("after-seven-taps")
    shell("input text 1234; input keyevent KEYCODE_ENTER")
    if not step("About phone opened at the build number", until(lambda: shell("settings get global development_settings_enabled") == "1", 10)):
        what_android_did()
        return 1
    # From here on nobody touches the phone until the page with the switch is open.
    took = until(lambda: any(node[0] == "Wireless debugging" for node in screen.nodes()) and "ettings" in front(), 30)
    allow_what_android_asks()
    took = took or until(lambda: any(node[0] == "Wireless debugging" for node in screen.nodes()), 15)
    if took is None and "DevelopmentSettings" in front():
        # NewEra asks Android to open the page at this row. A slow Android ends up beside it, and a person scrolls.
        print("    Android opened the page beside the row")
        took = 45 if scroll_to_row(screen, "Wireless debugging", from_top=True) else None
    screen.show("developer-options")
    step("NewEra came back by itself and opened Developer options", took, f"after {took} s, {front()}")
    step("The notification says what to do there", notice()[0] == "Turn on Wireless debugging" and not notice()[2], str(notice()))
    switch = screen.switch("Wireless debugging")
    if switch:
        shell(f"input tap {switch[0]} {switch[1]}")
    time.sleep(2)
    if any("Allow wireless debugging" in node[0] for node in screen.show("allow-this-network")):
        screen.tap(r"^Always allow on this network$", wait=3)
        screen.tap(r"^(Allow|ALLOW)$", wait=5)
    took = until(lambda: notice()[0] == "Get the pairing code")
    step("The next notification follows the switch", took is not None, f"after {took} s, {notice()}")
    screen.tap(r"^Wireless debugging$", wait=10)
    time.sleep(2)
    screen.tap(r"^Pair device with pairing code$", wait=15)
    for name in ("window-1", "window-2", "window-3"):
        time.sleep(0.5)
        screen.shoot(name)
    code = None
    if until(lambda: any(re.fullmatch(r"\d{6}", node[0]) for node in screen.nodes())) is not None:
        code = next((node[0] for node in screen.nodes() if re.fullmatch(r"\d{6}", node[0])), None)
    took = until(lambda: notice()[0] == "Enter the 6 digits")
    step("The notification comes up as Android shows the code", code and took is not None, f"after {took} s, {notice()}")
    screen.show("the-code")
    shell("cmd statusbar expand-notifications")
    time.sleep(2)
    if not any(node[0].lower() == "type the code" for node in screen.show("shade")):
        # Below other notifications this one is folded. A tap brings it up again over the window, which has to stay open.
        screen.tap(r"^Enter the 6 digits$", wait=5)
        for name in ("up-again-1", "up-again-2"):
            time.sleep(1)
            screen.shoot(name)
        step("A tap on the folded notification keeps the window with the code open", any(node[0] == code for node in screen.nodes()))
        shell("cmd statusbar expand-notifications")
        time.sleep(2)
        labels = screen.nodes()
        folded = next((index for index, node in enumerate(labels) if node[0] == "Enter the 6 digits"), len(labels))
        arrow = next((node for node in labels[folded:folded + 6] if node[0] == "Expand"), None)
        if arrow:
            shell(f"input tap {arrow[1]} {arrow[2]}")
            time.sleep(1)
    step("The shade offers the place to type", screen.tap(r"^(?i:Type the code)$", wait=8))
    time.sleep(1)
    shell(f"input text {code or '000000'}")
    screen.show("typed")
    before = process()
    shell("input keyevent KEYCODE_ENTER")
    # Reading the screen would take away what NewEra needs for a moment, so its own words tell when it is done.
    took = until(lambda: re.search(r"ACTIVATION (ready|failed)|phase=FAILED", shell("logcat -d -s NewEra:*", check=False)), 100)
    print(f"    from the code to an activated NewEra: {took} s")
    if took is not None:
        took = until(lambda: PACKAGE in front(), 20)
    what_debugging_did(always=not step("Activated, NewEra is back", took is not None and activated() == "ready", f"after {took} s, {front()}, {activated()}"))
    stayed(step, before)
    took = until(lambda: all(rights().values()), 60)
    asked = any(node[0].startswith("Allow everything") for node in screen.show("activated"))
    step("What was agreed to is allowed without another question", took is not None and not asked, f"after {took} s, {rights()}")
    if int(shell("getprop ro.build.version.sdk")) >= 37:
        # Whoever says no has an activated NewEra all the same, and the question does not come again.
        asked = until(lambda: any(node[0] == "Drive without Wi-Fi" for node in screen.nodes()), 30)
        step("Android 17 may answer the question about Wi-Fi with no", asked is not None and screen.tap("^Not now$", wait=10), f"after {asked} s")
        time.sleep(2)
    # Whoever ends the access stays on the page as well, and the phone gives nothing more to NewEra.
    ended = screen.tap("^Settings$", wait=10) and screen.tap("^Activation$", wait=10)
    if int(shell("getprop ro.build.version.sdk")) >= 37:
        # Here debugging keeps a port that it names nowhere (see like_a_phone). NewEra changes nothing and says so.
        tapped = screen.tap("^Drive without Wi-Fi$", wait=10) and screen.tap("^Allow$", wait=10, package=PACKAGE)
        took = until(lambda: any(node[0] == "Each drive needs Wi-Fi on this phone" for node in screen.nodes()), 60)
        screen.show("not-on-this-phone")
        step("A phone that does not allow it is not promised anything", tapped and took is not None and screen.tap("^OK$", wait=5), f"after {took} s")
        time.sleep(2)
    if ended and not any(node[0] == "End access" for node in screen.nodes()):
        scroll_to_row(screen, "End access")
    ended = ended and screen.tap("^End access$", wait=5)
    took = until(lambda: "STOPPED protocol=1" in shell("logcat -d -s HeadSwapDelegated:*", check=False), 20)
    time.sleep(2)
    screen.show("access-ended")
    step("Ending the access leaves NewEra open", ended and took is not None and process() == before and PACKAGE in front(), f"after {took} s, process {process()}, {front()}")
    shell(f"am force-stop {PACKAGE}; am start -W -n {START}")
    time.sleep(5)
    labels = [node[0] for node in screen.show("next-start")]
    step("The next start shows the home page", "Settings" in labels and "Set up NewEra" not in labels)
    return end(15)


def settled():
    """A system that has just started may end its connection once more. It counts from five answers in a row."""
    answers = 0
    for _ in range(90):
        answers = answers + 1 if adb("shell", "getprop sys.boot_completed", check=False) == "1" else 0
        if answers == 5:
            return
        time.sleep(1)
    raise RuntimeError("The emulator does not answer")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("what", choices=["update", "offer", "measure", "probes", "activation"])
    parser.add_argument("--from", dest="before")
    parser.add_argument("--to", dest="after")
    parser.add_argument("--apk", action="append", default=[])
    parser.add_argument("--release", action="append", default=[], help="a published version, or latest")
    parser.add_argument("--tests")
    parser.add_argument("--probe", action="extend", nargs="+", default=[])
    parser.add_argument("--starts", type=int, default=9)
    parser.add_argument("--automatic", action="store_true", help="activation: NewEra reads the code itself")
    parser.add_argument("--out", type=Path, default=Path("device-check"))
    args = parser.parse_args()
    settled()
    if shell("getprop ro.kernel.qemu") != "1":
        parser.error("Only for a disposable Android emulator")
    args.out.mkdir(parents=True, exist_ok=True)
    return {"update": update, "offer": offer, "measure": measure, "probes": probes, "activation": activation}[args.what](args, args.out)


if __name__ == "__main__":
    raise SystemExit(main())
