"""Exercise the normal NewEra rewarded-video screens on a clean Android test emulator."""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

PACKAGE = "com.newera.app"
OVERLAY = f"{PACKAGE}/com.startapp.sdk.ads.interstitials.OverlayActivity"
RESULT = Path("ad-check")
RESULT.mkdir(exist_ok=True)


def adb(*args, check=True, timeout=35):
    return subprocess.run(["adb", *args], capture_output=True, check=check, timeout=timeout).stdout


def shell(*args, check=True, timeout=35):
    return adb("shell", *args, check=check, timeout=timeout).decode(errors="replace").strip()


def screenshot(name):
    (RESULT / name).write_bytes(adb("exec-out", "screencap", "-p"))


def tap(label, *, scroll=False):
    deadline = time.monotonic() + 210
    while time.monotonic() < deadline:
        try:
            shell("uiautomator", "dump", "/sdcard/newera-ad-check.xml", timeout=30)
            root = ET.fromstring(adb("exec-out", "cat", "/sdcard/newera-ad-check.xml"))
        except (ET.ParseError, subprocess.SubprocessError):
            time.sleep(1)
            continue
        desired = label.casefold()
        for node in root.iter("node"):
            text = node.get("text", "").casefold()
            system_tip = node.get("package") == "com.android.systemui" and text == "got it"
            optional_permission = node.get("package") in {"com.android.permissioncontroller", "com.google.android.permissioncontroller"} and text in {"don\u0027t allow", "don\u2019t allow"}
            if node.get("enabled") != "true" or (text != desired and not (system_tip or optional_permission)):
                continue
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds", "")))
            if x2 > x1 and y2 > y1:
                shell("input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
                print(f"Tapped {node.get('text')}", flush=True)
                if system_tip or optional_permission:
                    break
                return
        if scroll:
            shell("input", "swipe", "360", "1080", "360", "480", "430")
        time.sleep(1)
    screenshot("ui-timeout.png")
    active = [line.strip() for line in shell("dumpsys", "activity", "activities").splitlines()
              if "ResumedActivity" in line]
    (RESULT / "outcome.txt").write_text(
        f"Waiting for {label}; active screen entries: {active}.\n"
    )
    raise RuntimeError(f"Could not find enabled button {label!r}")


def ad_diagnostic():
    logs = shell("logcat", "-d", "-s", "DriveReserveAds:W")
    match = re.findall(r"Start\.io ([A-Z_]+): ([A-Z_]+) · ([A-Z_]+)", logs)
    return " / ".join(match[-1]) if match else None


def test_credit():
    xml = shell("run-as", PACKAGE, "cat", "shared_prefs/drive_reserve_test_only.xml", check=False)
    return bool(re.search(r'<long name="seconds" value="43200"\s*/>', xml))


def main():
    assert shell("getprop", "ro.kernel.qemu") == "1", "Requires an isolated Android emulator"
    print(f"Android API {shell('getprop', 'ro.build.version.sdk')}, Start.io 211578051, test mode", flush=True)
    print("Installing the test APK", flush=True)
    print(adb("install", "--no-streaming", "-r", "android/app/build/outputs/apk/debug/app-debug.apk", timeout=300).decode(), flush=True)
    shell("input", "keyevent", "224")
    shell("wm", "dismiss-keyguard", check=False)
    # Dismiss Android's one-time fullscreen tutorial on this disposable test device.
    shell("settings", "--user", "0", "put", "secure", "immersive_mode_confirmations", "confirmed")
    shell("settings", "put", "system", "screen_off_timeout", "600000")
    shell("wm", "size", "720x1280")
    shell("wm", "density", "240")
    shell("logcat", "-c")
    launch = shell("am", "start", "-n", f"{PACKAGE}/com.headswap.desk.dex.DexSetupActivity",
                   "--ez", "com.headswap.desk.RETURN_TO_SETUP", "true", timeout=150)
    print(launch, flush=True)
    if "Error:" in launch:
        raise RuntimeError(launch)
    print("Waiting for the Drive Reserve screen to be drawn", flush=True)
    tap("Recharge Reserve +12h", scroll=True)
    tap("I am parked")
    tap("Allow reward videos")

    appeared = False
    captured_playback = False
    first_seen = 0
    deadline = time.monotonic() + 220
    while time.monotonic() < deadline:
        activities = shell("dumpsys", "activity", "activities")
        resumed = [line for line in activities.splitlines() if "ResumedActivity" in line]
        if any(OVERLAY in line for line in resumed):
            if not appeared:
                appeared = True
                first_seen = time.monotonic()
                screenshot("test-ad-open.png")
                print("Start.io video overlay reached resumed state", flush=True)
            elif not captured_playback and time.monotonic() - first_seen >= 2:
                captured_playback = True
                screenshot("test-ad-playback.png")
        if test_credit():
            screenshot("test-ad-completed.png")
            summary = f"Overlay observed: {appeared}. Completed rewarded-video callback: yes. Test credit: 43200 seconds."
            (RESULT / "outcome.txt").write_text(summary + "\n")
            print(summary)
            return
        problem = ad_diagnostic()
        if problem:
            screenshot("sdk-failure.png")
            (RESULT / "outcome.txt").write_text(f"Overlay observed: {appeared}. SDK failure: {problem}\n")
            sys.exit(f"SDK failure: {problem}")
        time.sleep(1.1)

    screenshot("ad-timeout.png")
    (RESULT / "outcome.txt").write_text(f"Overlay observed: {appeared}. Completion callback unverified.\n")
    if not appeared:
        sys.exit("No video overlay appeared within the observation window")
    print("Overlay observed, test-credit callback unverified")


if __name__ == "__main__":
    main()
