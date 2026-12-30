#!/usr/bin/env python3
"""Activate or restore NewEra from an authorized computer over USB ADB."""

import argparse
import shutil
import subprocess
import sys


def main():
    parser = argparse.ArgumentParser(description=__doc__, epilog="Select From computer in NewEra → Settings → Activation first.")
    parser.add_argument("--adb", default="adb", help="Path to adb from Android Platform-Tools")
    parser.add_argument("--wait", action="store_true", help="Wait up to 90 seconds for an authorized USB device")
    parser.add_argument("--audio", action="store_true", help="Include playback audio if it is enabled in NewEra")
    parser.add_argument("--screen", action="store_true", help="Include panel control if it is enabled in NewEra")
    options = parser.parse_args()

    adb = shutil.which(options.adb)
    if adb is None:
        parser.error("adb was not found. Install Android Platform-Tools or supply --adb.")

    # -d selects USB even if the computer also has network devices or emulators.
    usb = [adb, "-d"]
    if options.wait:
        try:
            subprocess.run([*usb, "wait-for-usb-device"], check=True, timeout=90)
        except (subprocess.CalledProcessError, subprocess.TimeoutExpired, OSError):
            print("An authorized USB phone was not available. Check the cable and confirm USB debugging on the phone.",
                  file=sys.stderr)
            return 1

    flags = [flag for flag, enabled in (("--audio", options.audio), ("--screen", options.screen)) if enabled]
    command = ('apk=$(pm path com.newera.app | cut -d: -f2 | head -n 1); '
               'if [ -z "$apk" ]; then echo "NewEra is not installed." >&2; exit 1; fi; '
               'CLASSPATH="$apk" app_process / com.headswap.desk.dex.ManualAccessLauncher')
    try:
        result = subprocess.run([*usb, "shell", " ".join([command, *flags])],
                                capture_output=True, encoding="utf-8", errors="replace", timeout=150)
    except (subprocess.TimeoutExpired, OSError) as error:
        print(f"USB activation did not finish: {error}", file=sys.stderr)
        return 1

    sys.stdout.write(result.stdout)
    sys.stderr.write(result.stderr)
    if result.returncode != 0 or "HEADSWAP_READY" not in result.stdout.splitlines():
        print("NewEra did not confirm activation. Check the message above before connecting the phone to the car.",
              file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
