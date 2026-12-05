"""Check chat with the real Android input method on the disposable CI emulator."""
import re
import subprocess
import sys
import time
from pathlib import Path
from xml.etree import ElementTree

PACKAGE = "com.samsung.health.mysteps"
DEST = Path(sys.argv[1])


def adb(*args):
    return subprocess.check_output(["adb", *args], timeout=20)


def tree():
    adb("shell", "uiautomator", "dump", "/sdcard/meonjeobom-window.xml")
    return ElementTree.fromstring(adb("exec-out", "cat", "/sdcard/meonjeobom-window.xml"))


def node(root, label=None, kind=None):
    return next((n for n in root.iter("node") if
                 (label is None or n.get("text") == label or n.get("content-desc") == label) and
                 (kind is None or n.get("class") == kind)), None)


def wait_for(check, description):
    until = time.monotonic() + 50
    while time.monotonic() < until:
        try:
            result = check()
            if result is not None and result is not False:
                return result
        except (subprocess.CalledProcessError, ElementTree.ParseError):
            pass
        time.sleep(0.6)
    raise RuntimeError(description)


def bounds(item):
    return tuple(map(int, re.findall(r"\d+", item.attrib["bounds"])))


def tap(item):
    x0, y0, x1, y1 = bounds(item)
    adb("shell", "input", "tap", str((x0 + x1) // 2), str((y0 + y1) // 2))


def shot(name):
    picture = adb("exec-out", "screencap", "-p")
    assert picture.startswith(b"\x89PNG")
    (DEST / (name + ".png")).write_bytes(picture)


DEST.mkdir(parents=True, exist_ok=True)
adb("shell", "am", "force-stop", PACKAGE)
adb("shell", "am", "start", "-W", "-n", PACKAGE + "/.presentation.MainActivity")
nearby = wait_for(lambda: node(tree(), label="주변 병원 찾기"), "Chat quick action missing on launch")
shot("chat-home")
tap(nearby)
wait_for(lambda: node(tree(), label="주변 병원 지도"), "Map action missing from chat")
shot("chat-map")
tap(wait_for(lambda: node(tree(), kind="android.widget.EditText"), "Composer missing"))
wait_for(lambda: re.search(r"\bmInputShown=true\b", adb("shell", "dumpsys", "input_method").decode()) is not None,
         "Android never displayed its input method")


def keyboard_layout():
    current = tree()
    editor = node(current, kind="android.widget.EditText")
    answer = node(current, label="주변 병원 지도")
    if editor is None or answer is None or node(current, label="설정") is not None:
        return None
    _, _, _, answer_bottom = bounds(answer)
    _, editor_top, _, editor_bottom = bounds(editor)
    return (answer_bottom, editor_top, editor_bottom) if answer_bottom <= editor_top < editor_bottom else None


layout = wait_for(keyboard_layout, "IME covered the reply or composer, or bottom tabs remained visible")
shot("chat-keyboard")
print("Real IME visible; reply, editor top and bottom (physical pixels):", layout)
