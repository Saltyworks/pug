"""Shows the call button bar from a test build in an emulator and saves screenshots."""
import os
import subprocess
import sys
import time

PKG = "com.saltyworks.pug"
APK, OUT = sys.argv[1], sys.argv[2]
os.makedirs(os.path.join(OUT, "dark"), exist_ok=True)


def adb(*a):
    return subprocess.run(["adb", *a], capture_output=True, text=True).stdout


def shot(name):
    with open(os.path.join(OUT, "dark", name + ".png"), "wb") as f:
        f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
    print("screenshot", name)


print(adb("install", "-r", "-g", APK))
adb("shell", "monkey", "-p", PKG, "-c", "android.intent.category.LAUNCHER", "1")
time.sleep(20)
for few in ("false", "true"):
    adb("logcat", "-c")
    print(adb("shell", "am", "start", "-W", "-n", f"{PKG}/cx.ring.debug.CallBarPreviewActivity", "--ez", "few", few))
    time.sleep(3)
    shot(f"bar-{few}-1")
    time.sleep(2)
    shot(f"bar-{few}-2-filters-hidden")
    time.sleep(3)
    shot(f"bar-{few}-3-filters-back")
    # Try to drag the bar up; it should stay put.
    adb("shell", "input", "swipe", "540", "1900", "540", "600", "400")
    time.sleep(2)
    shot(f"bar-{few}-4-after-drag")
    print(adb("logcat", "-d", "-b", "crash"))
    adb("shell", "am", "force-stop", PKG)
    time.sleep(2)
