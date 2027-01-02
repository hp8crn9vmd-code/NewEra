"""Exercise the installed APK's demo and real CarLife Wi-Fi receiver in an Android emulator."""
from contextlib import ExitStack
from pathlib import Path
import re
import socket
import subprocess
import sys
import threading
import time
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "app/src/main/python"))

from hu_lab.honda_reference import MD_FEATURE_REQUEST
from hu_lab.protocol import (CMD, TOUCH, VIDEO, FrameParser, HARD_KEY, HU_VERSION, Packet,
                             VERSION_MATCH, VIDEO_DATA, VIDEO_INIT, VIDEO_INIT_DONE, VIDEO_START, protobuf)
from hu_lab.wireless import CHANNEL_PORTS, InnerChannelParser


def adb(*args, timeout=20):
    return subprocess.check_output(["adb", *args], timeout=timeout)


def tap(node):
    left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
    adb("shell", "input", "tap", str((left + right) // 2), str((top + bottom) // 2))


def other_app_hangs(seen):
    """Android's question about another app, such as the home screen of a slow test device, covers this one."""
    return any(re.search(r"isn.t responding", text) and "NewEra Emulator" not in text for text in seen)


def button(label, wait=40, click=True):
    # Android reports a dialog's buttons in capitals.
    deadline, seen = time.monotonic() + wait, []
    while time.monotonic() < deadline:
        try:
            adb("shell", "uiautomator", "dump", "/sdcard/newera-emulator-ui.xml", timeout=14)
            root = ElementTree.fromstring(adb("shell", "cat", "/sdcard/newera-emulator-ui.xml"))
            seen = [node.get("text") for node in root.iter("node") if node.get("text")]
            wanted = "Close app" if other_app_hangs(seen) else label
            for node in root.iter("node"):
                if wanted.lower() in (node.get("text", "").lower(), node.get("class", "").lower()):
                    if wanted != label:
                        print(f"Closing Android's message: {seen}")
                        tap(node)
                        break
                    if click:
                        tap(node)
                    return
        except (subprocess.SubprocessError, ElementTree.ParseError):
            pass
        time.sleep(.5)
    raise AssertionError(f"Missing Android UI element: {label}. On the screen: {seen}")


def shown(labels, wait=40):
    """The first of these texts that appears."""
    deadline, seen = time.monotonic() + wait, []
    while time.monotonic() < deadline:
        try:
            adb("shell", "uiautomator", "dump", "/sdcard/newera-emulator-ui.xml", timeout=14)
            root = ElementTree.fromstring(adb("shell", "cat", "/sdcard/newera-emulator-ui.xml"))
            seen = [node.get("text") for node in root.iter("node") if node.get("text")]
            found = next((label for label in labels if label in seen), None)
            if found:
                return found
        except (subprocess.SubprocessError, ElementTree.ParseError):
            pass
        time.sleep(.5)
    raise AssertionError(f"None of {labels}. On the screen: {seen}")


def carlink_wifi():
    """Whether this device can play the car without a cable. An emulated one may not, and then the app has to say why."""
    for permission in ("NEARBY_WIFI_DEVICES", "BLUETOOTH_ADVERTISE", "BLUETOOTH_CONNECT"):
        adb("shell", "pm", "grant", "com.newera.emulator", f"android.permission.{permission}")
    strings = ElementTree.parse(ROOT / "app/src/main/res/values/strings.xml").getroot()
    texts = {node.get("name"): node.text for node in strings}
    button("Wi-Fi")
    button("ICCOA CarLink")
    found = shown([texts["iccoa_waiting"]] + [text for name, text in texts.items() if name.startswith("radio_")])
    print(f"CarLink over Wi-Fi: {found}")
    if found != texts["iccoa_waiting"]:
        return
    adb("forward", "tcp:57209", "tcp:57209")
    with socket.create_connection(("127.0.0.1", 57209), 5):
        pass
    button("Disconnect")


def start_demo():
    # The first tap can come before the picture area exists, or land on a system message. A user taps again.
    for attempt in range(3):
        button("Demo")
        try:
            return button("Local demo", click=False)
        except AssertionError as missing:
            print(f"Demo, attempt {attempt + 1}: {missing}")
    raise AssertionError("The demo did not start")


def access_units():
    # Generated from a solid 640×360 color with libx264 and one AUD per frame.
    # Keeping the small fixture avoids an FFmpeg runtime dependency on the runner.
    data = (ROOT / "tests/fixtures/smoke-640x360.annexb").read_bytes()
    offsets = [m.start() for m in re.finditer(rb"\x00\x00(?:\x00)?\x01\x09", data)] + [len(data)]
    assert len(offsets) == 25, "Expected one access-unit delimiter per encoded frame"
    return [data[a:b] for a, b in zip(offsets, offsets[1:])]


def session(frames, listeners, opened, key_seen, done):
    with ExitStack() as sockets:
        peers = {}
        for channel, listener in listeners.items():
            peer, _ = listener.accept()
            peers[channel] = sockets.enter_context(peer)
        opened.set()
        command, touch = peers[CMD], peers[TOUCH]
        command.settimeout(15)
        parser, frames_on_wire = InnerChannelParser(CMD), FrameParser()

        def send(packet):
            peers[packet.channel].sendall(packet.encode()[8:])

        started = False
        while not started:
            data = command.recv(65536)
            if not data:
                raise RuntimeError("Android receiver closed before video start")
            for wire in parser.feed(data):
                for packet in frames_on_wire.feed(wire):
                    if packet.message == HU_VERSION:
                        send(Packet(CMD, VERSION_MATCH, protobuf(f1=1)))
                        send(Packet(CMD, MD_FEATURE_REQUEST))
                    elif packet.message == VIDEO_INIT:
                        send(Packet(CMD, VIDEO_INIT_DONE, protobuf(f1=640, f2=360, f3=24)))
                    elif packet.message == VIDEO_START:
                        started = True

        touch.setblocking(False)
        parser = InnerChannelParser(TOUCH)
        for index in range(24 * 50):
            if done.is_set():
                return
            send(Packet(VIDEO, VIDEO_DATA, frames[index % len(frames)], index * 1000 // 24))
            try:
                data = touch.recv(65536)
            except BlockingIOError:
                data = b""
            for wire in parser.feed(data):
                if any(packet.message == HARD_KEY for packet in frames_on_wire.feed(wire)):
                    key_seen.set()
            time.sleep(1 / 24)
        raise RuntimeError("Timed out while sending projection frames")


def run(apk, evidence):
    evidence.mkdir(parents=True, exist_ok=True)
    # Without this, a message about a hanging home screen can take the taps meant for the app. An app that hangs is then
    # closed at once, so a hang of the emulator itself still fails the check. Android reads it when the display changes.
    adb("shell", "settings", "put", "global", "hide_error_dialogs", "1")
    adb("shell", "wm", "size", "1280x720")
    adb("shell", "wm", "density", "160")
    adb("shell", "settings", "put", "system", "screen_off_timeout", "600000")
    adb("install", "-r", str(apk), timeout=90)
    adb("shell", "am", "start", "-W", "-n", "com.newera.emulator/.MainActivity", timeout=40)
    start_demo()
    evidence.joinpath("demo.png").write_bytes(adb("exec-out", "screencap", "-p"))
    button("Disconnect")

    frames = access_units()
    with ExitStack() as stack:
        listeners = {}
        for channel, port in CHANNEL_PORTS.items():
            listener = stack.enter_context(socket.socket(socket.AF_INET))
            listener.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            listener.bind(("127.0.0.1", port))
            listener.settimeout(60)
            listener.listen(1)
            listeners[channel] = listener
        opened, key_seen, done = threading.Event(), threading.Event(), threading.Event()

        failure = []
        def project():
            try:
                session(frames, listeners, opened, key_seen, done)
            except Exception as error:
                if not done.is_set():
                    failure.append(str(error))

        worker = threading.Thread(target=project, daemon=True)
        worker.start()
        try:
            button("Wi-Fi")
            button("CarLife")
            button("android.widget.EditText")
            adb("shell", "input", "text", "10.0.2.2")
            button("Connect")
            assert opened.wait(20), f"Six Android channels were not opened: {failure}"
            button("CarLife connected · 640 × 360 · 24 fps", click=False)
            button("Home")
            assert key_seen.wait(5), f"Android Home input was not returned: {failure}"
            evidence.joinpath("carlife.png").write_bytes(adb("exec-out", "screencap", "-p"))
        finally:
            done.set()
        worker.join(4)
        assert not failure, failure
    button("Disconnected", click=False)
    carlink_wifi()
    evidence.joinpath("carlink-wifi.png").write_bytes(adb("exec-out", "screencap", "-p"))


if __name__ == "__main__":
    if len(sys.argv) != 3:
        raise SystemExit("Usage: python3 scripts/android_smoke.py APK EVIDENCE_DIRECTORY")
    evidence = Path(sys.argv[2])
    try:
        run(Path(sys.argv[1]), evidence)
        print("Android smoke test passed: the demo rendered, and CarLife video and Home key round-tripped.")
    finally:
        evidence.mkdir(parents=True, exist_ok=True)
        try:
            log = adb("logcat", "-d", "-t", "2000")
            evidence.joinpath("logcat.txt").write_bytes(log)
            wanted = rb"com\.newera\.emulator|FATAL|ANR in|not responding" if sys.exc_info()[0] else rb"ANR in"
            print(b"\n".join([line for line in log.splitlines() if re.search(wanted, line)][-60:]).decode(errors="replace"))
            evidence.joinpath("last.png").write_bytes(adb("exec-out", "screencap", "-p"))
        except subprocess.SubprocessError:
            pass
