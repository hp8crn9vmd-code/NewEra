"""Uses the installed NewEra on a disposable Android emulator the way a person does, and measures it.

update   installs a published release and updates it to another one from inside the app
measure  size, cold start, memory and processor time of an APK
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
    shell("logcat -c", check=False)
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
            if not screen.tap(r"^Settings$", wait=2, package="installer"):
                screen.tap(r"Allow from this source", wait=2)
                time.sleep(1)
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


def measure(args, out):
    results = []
    for apk in map(Path, args.apk):
        adb("uninstall", PACKAGE, check=False)
        adb("install", str(apk))
        prepare()
        shell(f"cmd package compile -m speed-profile -f {PACKAGE}", check=False)
        starts = []
        for _ in range(args.starts):
            shell(f"am force-stop {PACKAGE}")
            time.sleep(1.5)
            starts.append(int(re.search(r"TotalTime: (\d+)", shell(f"am start -W -n {START}")).group(1)))
            time.sleep(2)
        time.sleep(8)
        memory = shell(f"dumpsys meminfo {PACKAGE}")
        pid = shell(f"pidof {PACKAGE}").split()[0]
        ticks = lambda: sum(map(int, shell(f"cat /proc/{pid}/stat").rsplit(")", 1)[1].split()[11:13]))
        before = ticks()
        time.sleep(20)
        row = {"apk": apk.name, "bytes": apk.stat().st_size, "start_ms_median": statistics.median(starts), "starts": starts,
               "pss_kb": int(re.search(r"TOTAL PSS:\s+(\d+)", memory).group(1)), "cpu_ms_in_20_s_on_the_home_page": (ticks() - before) * 10,
               "code_bytes": int(shell(f"du -sk $(dirname $(pm path {PACKAGE} | head -1 | cut -d: -f2)) | cut -f1")) * 1024,
               "threads": int(shell(f"ls /proc/{pid}/task | wc -l"))}
        (out / f"meminfo-{apk.stem}.txt").write_text(memory)
        results.append(row)
        print(json.dumps(row, indent=1))
    (out / "measure.json").write_text(json.dumps(results, indent=1))
    return 0


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("what", choices=["update", "measure"])
    parser.add_argument("--from", dest="before")
    parser.add_argument("--to", dest="after")
    parser.add_argument("--apk", action="append", default=[])
    parser.add_argument("--starts", type=int, default=9)
    parser.add_argument("--out", type=Path, default=Path("device-check"))
    args = parser.parse_args()
    if shell("getprop ro.kernel.qemu") != "1":
        parser.error("Only for a disposable Android emulator")
    args.out.mkdir(parents=True, exist_ok=True)
    return {"update": update, "measure": measure}[args.what](args, args.out)


if __name__ == "__main__":
    raise SystemExit(main())
