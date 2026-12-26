"""Uses the installed NewEra on a disposable Android emulator the way a person does, and measures it.

update   installs a published release and updates it to another one from inside the app
measure  size, cold start, memory and processor time of an APK
probes   runs the probes of the test APK against an APK, and pairs with the wireless debugging of this Android
"""
import argparse
import json
import re
import statistics
import subprocess
import time
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path

PACKAGE = "com.newera.app"
START = f"{PACKAGE}/com.headswap.desk.dex.DexSetupActivity"
RELEASES = "https://github.com/hp8crn9vmd-code/NewEra/releases/download"
RUNNER = f"{PACKAGE}.test/com.headswap.desk.qa.CompatibilityProbe"
# Those that need nothing but a fresh emulator.
PROBES = ["branding", "surface-timing", "av-playout", "audio", "density", "display-isolation", "wireless-opt-out", "media-artwork",
          "vdm-gates", "vdm-runtime", "vdm-ime", "vdm-audio", "generic-fullscreen", "hardware-input", "phone-curtain", "pairing-ui",
          "activation-flow", "settings", "ads-start"]
# These run through the virtual device of the car picture.
ONLY_ANDROID_17 = {"vdm-runtime", "vdm-ime", "vdm-audio"}
PREFS = f"/data/data/{PACKAGE}/shared_prefs/headswap_dex.xml"


def adb(*args, timeout=120, check=True, binary=False):
    done = subprocess.run(["adb", *args], capture_output=True, timeout=timeout)
    if check and done.returncode:
        raise RuntimeError(f"adb {' '.join(args)}: {done.stdout.decode(errors='replace')} {done.stderr.decode(errors='replace')}")
    return done.stdout if binary else done.stdout.decode(errors="replace").strip()


def shell(command, timeout=120, check=True):
    return adb("shell", command, timeout=timeout, check=check)


class Screen:
    """What is on the screen now, by the texts a person reads."""

    def __init__(self, out):
        self.out, self.count = out, 0

    def nodes(self):
        shell("rm -f /sdcard/ui.xml", check=False)
        shell("uiautomator dump /sdcard/ui.xml", check=False)
        text = shell("cat /sdcard/ui.xml", check=False)
        try:
            root = ET.fromstring(text[text.index("<?xml"):])
        except (ValueError, ET.ParseError):
            return []
        found = []
        for node in root.iter("node"):
            label = node.get("text") or node.get("content-desc") or ""
            left, top, right, bottom = map(int, re.findall(r"-?\d+", node.get("bounds")))
            if label:
                found.append((label, (left + right) // 2, (top + bottom) // 2, node.get("package"), node.get("enabled") == "true"))
        return found

    def show(self, name):
        self.count += 1
        nodes = self.nodes()
        for label, x, y, package, _ in nodes:
            if package == "android" and label == "Wait":
                shell(f"input tap {x} {y}")
                time.sleep(2)
                nodes = self.nodes()
                break
        (self.out / f"{self.count:02d}-{name}.png").write_bytes(adb("exec-out", "screencap", "-p", binary=True))
        print(f"--- {self.count:02d} {name}")
        for label, _, _, package, enabled in nodes:
            print(f"    [{package.rsplit('.', 1)[-1]}]{'' if enabled else ' (off)'} {label[:160]}")
        return nodes

    def tap(self, pattern, wait=30, package=None):
        end = time.time() + wait
        while time.time() < end:
            for label, x, y, owner, enabled in self.nodes():
                if enabled and re.search(pattern, label) and (package is None or package in owner):
                    print(f"    tap: {label[:80]}")
                    shell(f"input tap {x} {y}")
                    return True
            time.sleep(1)
        print(f"    not found: {pattern}")
        return False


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


def may_install():
    return "allow" in shell(f"cmd appops get {PACKAGE} REQUEST_INSTALL_PACKAGES", check=False)


def prepare():
    """A phone on which the first setup is done."""
    adb("root", check=False)
    adb("wait-for-device")
    shell(f"am start -W -n {START}")
    time.sleep(4)
    shell(f"am force-stop {PACKAGE}")
    owner = shell(f"stat -c %u /data/data/{PACKAGE}")
    shell(f"mkdir -p {PREFS.rsplit('/', 1)[0]}; echo '<?xml version=\"1.0\" encoding=\"utf-8\" standalone=\"yes\" ?>"
          f"<map><boolean name=\"initial_setup_auto_pending\" value=\"false\" /><boolean name=\"initial_setup_completed\" value=\"true\" />"
          f"</map>' > {PREFS}; chown {owner}:{owner} {PREFS}; chmod 660 {PREFS}")
    # A slow emulator reports that its own launcher hangs, and that message covers the screen.
    shell("settings put global hide_error_dialogs 1; input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard", check=False)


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
    screen.tap(r"^Version [\d.]+ is", wait=40)
    time.sleep(2)
    screen.show("updates")
    shell("svc wifi disable; svc data disable")
    screen.tap(r"^Install", wait=15)
    time.sleep(5)
    said = any("no internet connection" in node[0] for node in screen.show("without-internet"))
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
    for apk in [download(version, out) for version in args.release] + [Path(apk) for apk in args.apk]:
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
    if "NOT_RUN" in text:
        print("    " + " ".join(line for line in text.splitlines() if "NOT_RUN" in line)[:200])
    reason = "" if passed else re.sub(r"\s+", " ", text)[-900 if "error=" not in text else 0:][:900]
    print(f"{'PASS' if passed else 'FAIL'}  {name}  {time.time() - started:.0f} s  {reason}", flush=True)
    shell(f"am force-stop {PACKAGE}; input keyevent KEYCODE_WAKEUP; wm dismiss-keyguard; input keyevent KEYCODE_HOME", check=False)
    return passed, text


def pairing(screen):
    """The pairing window of Android shows a code and a port, as on the phone of a driver."""
    shell("settings put global development_settings_enabled 1; settings put global adb_wifi_enabled 1")
    time.sleep(3)
    if any(re.search("Allow wireless debugging", node[0]) for node in screen.show("wireless")):
        screen.tap(r"^(Allow|ALLOW)$", wait=5)
    print("    " + shell("am force-stop com.android.settings; am start -W -a android.settings.APPLICATION_DEVELOPMENT_SETTINGS", check=False).replace("\n", " "))
    time.sleep(3)
    for _ in range(12):
        if any(node[0] == "Wireless debugging" for node in screen.nodes()):
            break
        shell("input swipe 500 1700 500 700 400")
        time.sleep(1)
    screen.show("developer-options")
    screen.tap(r"^Wireless debugging$", wait=5)
    time.sleep(2)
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


def probes(args, out):
    adb("install", "-t", args.apk[0])
    adb("install", "-t", args.tests)
    prepare()
    shell(f"appops set {PACKAGE} SYSTEM_ALERT_WINDOW allow", check=False)
    wait_for_network()
    # NewEra gets a shell, not root, and its helpers refuse anything else.
    adb("unroot", check=False)
    time.sleep(2)
    adb("wait-for-device")
    results = {}
    android = int(shell("getprop ro.build.version.sdk"))
    for name in args.probe or [name for name in PROBES if android >= 37 or name not in ONLY_ANDROID_17]:
        shell("logcat -c", check=False)
        results[name], text = instrument(name)
        log = shell("logcat -d -t 3000", check=False)
        (out / f"{name}.txt").write_text(text + "\n\n" + log)
        if not results[name]:
            crash = shell("logcat -d -b crash", check=False).splitlines()[:25]
            told = [line for line in log.splitlines() if re.search(r" (NewEra|TestRunner|HeadSwapVDM|System.err) *:", line)][-12:]
            print("\n".join("    " + line[:230] for line in crash + told))
    if not args.probe:
        shell("logcat -c", check=False)
        results["wireless-pairing"], text = pairing(Screen(out))
        (out / "wireless-pairing.txt").write_text(text + "\n\n" + shell("logcat -d -t 3000", check=False))
    (out / "probes.json").write_text(json.dumps(results, indent=1))
    print("RESULT " + json.dumps(results))
    return 0 if all(results.values()) else 1


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("what", choices=["update", "offer", "measure", "probes"])
    parser.add_argument("--from", dest="before")
    parser.add_argument("--to", dest="after")
    parser.add_argument("--apk", action="append", default=[])
    parser.add_argument("--release", action="append", default=[], help="a published version")
    parser.add_argument("--tests")
    parser.add_argument("--probe", action="append", default=[])
    parser.add_argument("--starts", type=int, default=9)
    parser.add_argument("--out", type=Path, default=Path("device-check"))
    args = parser.parse_args()
    if shell("getprop ro.kernel.qemu") != "1":
        parser.error("Only for a disposable Android emulator")
    args.out.mkdir(parents=True, exist_ok=True)
    return {"update": update, "offer": offer, "measure": measure, "probes": probes}[args.what](args, args.out)


if __name__ == "__main__":
    raise SystemExit(main())
