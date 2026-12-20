"""Run only a disposable Android test-mode rewarded video and record evidence."""

import re
import subprocess
import time
from pathlib import Path


PACKAGE = "com.newera.app"
RUNNER = f"{PACKAGE}.test/com.headswap.desk.qa.StartIoPlaybackProbe"
OVERLAY = f"{PACKAGE}/com.startapp.sdk.ads.interstitials.OverlayActivity"
OUTPUT = Path("ad-check")
OUTPUT.mkdir(exist_ok=True)
APK_DIRECTORY = Path("android/app/build/outputs/apk")


def adb(*args, timeout=40):
    return subprocess.run(["adb", *args], capture_output=True, check=True, timeout=timeout).stdout


def shell(*args, timeout=40):
    return adb("shell", *args, timeout=timeout).decode(errors="replace").strip()


def save_screen(name):
    try:
        picture = adb("exec-out", "screencap", "-p")
        if picture.startswith(b"\x89PNG"):
            (OUTPUT / name).write_bytes(picture)
    except subprocess.SubprocessError as error:
        print(f"Could not capture {name}: {type(error).__name__}", flush=True)


def main():
    assert shell("getprop", "ro.kernel.qemu") == "1", "Requires an isolated Android emulator"
    print(f"Android API {shell('getprop', 'ro.build.version.sdk')}, Start.io 211578051, test mode", flush=True)
    shell("settings", "put", "global", "hide_error_dialogs", "1")
    shell("settings", "--user", "0", "put", "secure", "immersive_mode_confirmations", "confirmed")
    shell("settings", "put", "system", "screen_off_timeout", "900000")
    shell("input", "keyevent", "224")
    shell("wm", "dismiss-keyguard")

    for name in ("debug/app-debug.apk", "androidTest/debug/app-debug-androidTest.apk"):
        print(f"Installing {name}", flush=True)
        print(adb("install", "--no-streaming", "-r", str(APK_DIRECTORY / name), timeout=330).decode(), flush=True)
    shell("logcat", "-c")

    appeared = False
    playback_png = False
    first_seen = 0
    transcript = OUTPUT / "instrumentation.txt"
    with transcript.open("w") as report, subprocess.Popen(
        ["adb", "shell", "am", "instrument", "-w", "-r", RUNNER], stdout=report, stderr=subprocess.STDOUT
    ) as process:
        deadline = time.monotonic() + 530
        while process.poll() is None and time.monotonic() < deadline:
            try:
                active = [line for line in shell("dumpsys", "activity", "activities", timeout=12).splitlines()
                          if "ResumedActivity" in line]
            except subprocess.SubprocessError:
                active = []
            if any(OVERLAY in line for line in active):
                if not appeared:
                    appeared = True
                    first_seen = time.monotonic()
                    print("Start.io overlay reached resumed state", flush=True)
                    save_screen("test-ad-open.png")
                elif not playback_png and time.monotonic() >= first_seen + 3:
                    playback_png = True
                    save_screen("test-ad-playback.png")
            time.sleep(1.5)
        if process.poll() is None:
            save_screen("instrumentation-timeout.png")
            process.kill()

    trace = transcript.read_text()
    print(trace, flush=True)
    logs = shell("logcat", "-d", "-s", "DriveReserveAds:W")
    matches = re.findall(r"Start\.io ([A-Z_]+): ([A-Z_]+) · ([A-Z_]+)", logs)
    diagnostic = " / ".join(matches[-1]) if matches else "none"
    completed = "INSTRUMENTATION_RESULT: test_credit_seconds=43200" in trace
    summary = f"Overlay observed: {appeared}. Completed rewarded video: {completed}. SDK diagnostic: {diagnostic}."
    print(summary, flush=True)
    (OUTPUT / "outcome.txt").write_text(summary + "\n")
    save_screen("test-ad-completed.png" if completed else "test-end.png")
    if not completed and not appeared:
        raise SystemExit("No rewarded video confirmed")


if __name__ == "__main__":
    main()
