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


def update(args, out):
    screen = Screen(out)
    adb("install", str(download(args.before, out)))
    prepare()
    wait_for_network()
    shell(f"rm -f /data/data/{PACKAGE}/shared_prefs/*update*.xml; logcat -c", check=False)
    shell(f"am start -W -n {START}")
    time.sleep(12)
    screen.show("home")
    if not screen.tap(rf"Version {re.escape(args.after)}", wait=20):
        screen.show("no-notice")
    time.sleep(2)
    screen.show("updates")
    screen.tap(r"^Install", wait=15)
    result = 1
    for step in range(14):
        time.sleep(3)
        nodes = screen.show("installing")
        labels = " | ".join(n[0] for n in nodes)
        if installed() == args.after:
            result = 0
            break
        if re.search(r"Allow from this source|not allowed to install|For your security", labels):
            if may_install():
                shell("input keyevent KEYCODE_BACK")
            elif not screen.tap(r"^Settings$", wait=2, package="installer"):
                screen.tap(r"Allow from this source", wait=2)
                time.sleep(2)
                print("    may install:", may_install())
                shell("input keyevent KEYCODE_BACK")
            continue
        screen.tap(r"^(Update|Install|Update anyway|Install anyway)$", wait=2, package="installer")
    time.sleep(3)
    screen.show("after")
    print("installed now:", installed())
    shell(f"am start -W -n {START}")
    time.sleep(8)
    screen.show("started")
    (out / "logcat.txt").write_text(shell("logcat -d", check=False))
    logs = shell(f"cat /sdcard/Android/data/{PACKAGE}/files/*.log", check=False)
    (out / "app.log").write_text(logs)
    print("--- the app about its update")
    print("\n".join(line for line in logs.splitlines() if re.search(r"update|Exception|FATAL", line, re.I))[:6000])
    return result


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
        before = ticks()
        time.sleep(20)
        row = {"apk": apk.name, "bytes": apk.stat().st_size, "start_ms_after_installation": statistics.median(fresh),
               "start_ms_compiled": statistics.median(starts), "starts": [fresh, starts],
               "pss_kb": int(re.search(r"TOTAL PSS:\s+(\d+)", memory).group(1)), "cpu_ms_in_20_s_on_the_home_page": (ticks() - before) * 10,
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
    shell("am start -W -a android.settings.APPLICATION_DEVELOPMENT_SETTINGS --es :settings:fragment_args_key toggle_adb_wireless", check=False)
    time.sleep(3)
    screen.show("developer-options")
    screen.tap(r"^Wireless debugging$", wait=15)
    if not screen.tap(r"^Pair device with pairing code$", wait=15):
        screen.show("no-pairing")
        return False, "no pairing window"
    time.sleep(2)
    labels = [node[0] for node in screen.nodes()]
    code = next((label for label in labels if re.fullmatch(r"\d{6}", label)), None)
    port = next((label.rsplit(":", 1)[1] for label in labels if re.fullmatch(r"[\d.]+:\d+", label)), None)
    connect = shell("getprop service.adb.tls.port")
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
    results = {}
    for name in args.probe or PROBES:
        shell("logcat -c", check=False)
        results[name], text = instrument(name)
        (out / f"{name}.txt").write_text(text + "\n\n" + shell("logcat -d -t 3000", check=False))
    if not args.probe:
        shell("logcat -c", check=False)
        results["wireless-pairing"], text = pairing(Screen(out))
        (out / "wireless-pairing.txt").write_text(text + "\n\n" + shell("logcat -d -t 3000", check=False))
    (out / "probes.json").write_text(json.dumps(results, indent=1))
    print("RESULT " + json.dumps(results))
    return 0


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("what", choices=["update", "measure", "probes"])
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
    return {"update": update, "measure": measure, "probes": probes}[args.what](args, args.out)


if __name__ == "__main__":
    raise SystemExit(main())
