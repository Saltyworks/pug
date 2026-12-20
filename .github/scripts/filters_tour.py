"""Installs Pug on a running emulator and saves screenshots of the photo filters screen and
the video call filters preview into the given folder."""
import os
import re
import subprocess
import sys
import time
import urllib.request

PKG = "com.saltyworks.pug"
APK = sys.argv[1]
OUT = sys.argv[2]
MODE = "dark"
# A group photo with three faces, from the dlib examples.
PHOTO_URL = "https://raw.githubusercontent.com/davisking/dlib/master/examples/faces/2008_001322.jpg"


def adb(*args, check=False):
    return subprocess.run(["adb", *args], capture_output=True, text=True, check=check).stdout


def nodes():
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    return re.findall(r"<node [^>]*>", adb("shell", "cat", "/sdcard/ui.xml"))


def bounds(rid=None, text=None):
    for n in nodes():
        if rid and f'resource-id="{PKG}:id/{rid}"' not in n:
            continue
        if text:
            t = re.search(r' text="([^"]*)"', n)
            d = re.search(r' content-desc="([^"]*)"', n)
            label = ((t.group(1) if t else "") + " " + (d.group(1) if d else "")).lower()
            if text.lower() != label.strip() and text.lower() not in label.split(" "):
                continue
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
        if b:
            return tuple(map(int, b.groups()))
    return None


def dismiss_anr():
    """Closes "isn't responding" dialogs from other apps, which the slow emulator shows."""
    for n in nodes():
        if 'text="Close app"' in n or 'text="Wait"' in n:
            b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
            if b:
                x1, y1, x2, y2 = map(int, b.groups())
                adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
                time.sleep(1)
                return


def tap(rid=None, text=None, wait=10):
    dismiss_anr()
    end = time.time() + wait
    while time.time() < end:
        b = bounds(rid, text)
        if b:
            adb("shell", "input", "tap", str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2))
            time.sleep(2)
            return True
        time.sleep(1)
    print("not found:", rid, text)
    return False


def swipe_left(y):
    adb("shell", "input", "swipe", "900", str(y), "200", str(y), "300")
    time.sleep(1)


def shot(name, wait=2):
    time.sleep(wait)
    dismiss_anr()
    os.makedirs(os.path.join(OUT, MODE), exist_ok=True)
    with open(os.path.join(OUT, MODE, name + ".png"), "wb") as f:
        f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
    print("screenshot", name)


adb("install", "-r", "-g", APK, check=True)
adb("root")
time.sleep(3)
adb("wait-for-device")
adb("shell", "pm", "grant", PKG, "android.permission.CAMERA")

# Start the app once so it sets itself up.
adb("shell", "monkey", "-p", PKG, "-c", "android.intent.category.LAUNCHER", "1")
time.sleep(15)
shot("00-launch")

photo = os.path.join(OUT, "face.jpg")
os.makedirs(OUT, exist_ok=True)
urllib.request.urlretrieve(PHOTO_URL, photo)
cache = f"/data/data/{PKG}/cache"
adb("push", photo, "/data/local/tmp/face.jpg")
adb("shell", f"mkdir -p {cache} && cp /data/local/tmp/face.jpg {cache}/face.jpg && chown -R $(stat -c %u:%g /data/data/{PKG}) {cache} && restorecon -R {cache}")
os.remove(photo)

adb("shell", "am", "start", "-n", f"{PKG}/cx.ring.filters.PugPhotoEditActivity", "--es", "file", f"{cache}/face.jpg")
time.sleep(8)
shot("01-photo-looks")
tap(text="Honey")
shot("02-photo-honey")
tap(text="Noir")
shot("03-photo-noir")
tap(text="None")
tap(text="Face effects")
shot("04-photo-effects")
for i, name in enumerate(["Pug", "Kitty", "Bunny", "Shades", "Crown"]):
    tap(text=name)
    shot(f"05-photo-effect-{i}-{name.lower()}")
b = bounds(text="Crown")
if b:
    swipe_left((b[1] + b[3]) // 2)
for i, name in enumerate(["Party hat", "Moustache", "Hearts", "Masked"]):
    tap(text=name)
    shot(f"06-photo-effect-{i}-{name.lower().replace(' ', '-')}")
adb("shell", "input", "keyevent", "KEYCODE_BACK")
time.sleep(2)

adb("shell", "am", "start", "-n", f"{PKG}/cx.ring.filters.PugFilterPreviewActivity", "--ez", "show_sent", "true")
time.sleep(10)
shot("07-call-preview")
tap(text="Vintage")
shot("08-call-vintage", 4)
tap(text="Punch")
shot("09-call-punch", 4)
tap(text="None")
print(adb("logcat", "-d", "-s", "PugFilterPipeline:*", "PugFilterPreview:*", "AndroidRuntime:E")[-4000:])
