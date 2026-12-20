"""Installs Pug on a running emulator, walks through the main screens and
saves a screenshot of each one into the given folder."""
import os
import re
import subprocess
import sys
import time

PKG = "com.saltyworks.pug"
OUT = sys.argv[2]
APK = sys.argv[1]
os.makedirs(OUT, exist_ok=True)
MODE = "dark"


def adb(*args, check=False):
    return subprocess.run(["adb", *args], capture_output=True, text=True, check=check).stdout


def shot(name):
    time.sleep(2)
    # The emulator's launcher sometimes stops responding; wave that dialog away.
    for _ in range(3):
        p = find(text="isn't responding") and find(text="Wait")
        if not p:
            break
        adb("shell", "input", "tap", str(p[0]), str(p[1]))
        time.sleep(3)
    os.makedirs(os.path.join(OUT, MODE), exist_ok=True)
    with open(os.path.join(OUT, MODE, name + ".png"), "wb") as f:
        f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
    print("screenshot", name)


def nodes():
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    xml = adb("shell", "cat", "/sdcard/ui.xml")
    return re.findall(r"<node [^>]*>", xml)


def find(rid=None, text=None):
    for n in nodes():
        if rid and f'resource-id="{PKG}:id/{rid}"' not in n:
            continue
        if text:
            t = re.search(r' text="([^"]*)"', n)
            d = re.search(r' content-desc="([^"]*)"', n)
            label = ((t.group(1) if t else "") + " " + (d.group(1) if d else "")).lower()
            if text.lower() not in label:
                continue
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
        if b:
            x1, y1, x2, y2 = map(int, b.groups())
            return (x1 + x2) // 2, (y1 + y2) // 2
    return None


def tap(rid=None, text=None, wait=15):
    end = time.time() + wait
    while time.time() < end:
        p = find(rid, text)
        if p:
            adb("shell", "input", "tap", str(p[0]), str(p[1]))
            time.sleep(2)
            return True
        time.sleep(1)
    print("not found:", rid, text)
    return False


def dismiss_dialogs():
    for label in ("Allow", "While using the app", "Not now", "OK", "Got it"):
        p = find(text=label)
        if p:
            adb("shell", "input", "tap", str(p[0]), str(p[1]))
            time.sleep(1)


def sample_photo(path):
    """A warm sunset picture, written with the standard library only."""
    import struct
    import zlib
    w, h = 540, 960
    rows = []
    for y in range(h):
        t = y / h
        row = bytearray(b"\0")
        for x in range(w):
            dx, dy = x - w * 0.5, y - h * 0.55
            if dx * dx + dy * dy < 110 * 110:
                r, g, b = 255, 214, 140
            elif y > h * 0.62:
                r, g, b = int(40 + 30 * t), int(30 + 10 * t), int(28 + 8 * t)
            else:
                r, g, b = int(245 - 60 * t), int(170 - 110 * t), int(90 - 40 * t)
            row += bytes((r, g, b))
        rows.append(bytes(row))
    def chunk(kind, data):
        c = struct.pack(">I", len(data)) + kind + data
        return c + struct.pack(">I", zlib.crc32(kind + data) & 0xffffffff)
    png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0))
    png += chunk(b"IDAT", zlib.compress(b"".join(rows), 6)) + chunk(b"IEND", b"")
    with open(path, "wb") as f:
        f.write(png)


def hold_and_shot(name, x=540, y=1100):
    """Holds a finger on a story, which pauses it, while the screenshot is taken."""
    p = subprocess.Popen(["adb", "shell", "input", "swipe", str(x), str(y), str(x), str(y), "9000"])
    time.sleep(1)
    shot(name)
    p.wait()


def stories():
    """Posts a text story, shows the story screens, then adds sample stories
    from two contacts (the emulator cannot add real ones) to show the rings."""
    shot("14-story-row")
    if not tap(text="My story", wait=8):
        return
    shot("15-story-add-sheet")
    if tap(text="Write a text story", wait=5):
        time.sleep(2)
        adb("shell", "input", "text", "Good%smorning%sfrom%sPug")
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        tap(text="Change background", wait=3)
        shot("16-story-text")
        if tap(text="My contacts", wait=4):
            shot("17-story-privacy")
            adb("shell", "input", "keyevent", "KEYCODE_BACK")
            time.sleep(2)
        tap(text="Share", wait=5)
        time.sleep(3)
    shot("18-story-row-mine")
    if tap(text="My story", wait=5):
        # The viewers sheet pauses the story; then hold it for the viewer shot.
        if tap(text="Seen by", wait=3):
            shot("20-story-seen-by")
            adb("shell", "input", "keyevent", "KEYCODE_BACK")
            time.sleep(1)
        hold_and_shot("19-story-viewer-mine")
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        time.sleep(2)

    # Sample stories from two contacts, written straight into Pug's story store.
    adb("root")
    time.sleep(3)
    adb("wait-for-device")
    base = f"/data/data/{PKG}/files/pug_stories"
    accounts = adb("shell", f"ls {base}").split()
    if not accounts:
        print("no story store")
        return
    acc = accounts[0]
    now = int(adb("shell", "date", "+%s").strip() or time.time()) * 1000
    adb("shell", "am", "force-stop", PKG)
    time.sleep(2)
    import json
    index = json.loads(adb("shell", f"cat {base}/{acc}/index.json") or "[]")
    photo = os.path.join(OUT, "sample.png")
    sample_photo(photo)
    size = os.path.getsize(photo)
    lena = "a5e1" + "0" * 36
    marko = "b7c2" + "1" * 36
    index += [
        {"id": "sample1", "owner": lena, "kind": "PHOTO", "created": now - 3 * 3600_000,
         "expires": now + 21 * 3600_000, "caption": "Sunset at the lake", "text": "", "bg": 0,
         "parts": 1, "size": size, "complete": True, "seen": False, "viewers": [], "sentTo": []},
        {"id": "sample2", "owner": lena, "kind": "TEXT", "created": now - 40 * 60_000,
         "expires": now + 23 * 3600_000, "caption": "", "text": "Coffee later? ☕", "bg": 3,
         "parts": 0, "size": 0, "complete": True, "seen": False, "viewers": [], "sentTo": []},
        {"id": "sample3", "owner": marko, "kind": "TEXT", "created": now - 5 * 3600_000,
         "expires": now + 19 * 3600_000, "caption": "", "text": "New week, new goals", "bg": 5,
         "parts": 0, "size": 0, "complete": True, "seen": True, "viewers": [], "sentTo": []},
    ]
    local = os.path.join(OUT, "index.json")
    with open(local, "w") as f:
        json.dump(index, f)
    adb("push", local, f"{base}/{acc}/index.json")
    adb("push", photo, f"{base}/{acc}/{lena}_sample1")
    adb("shell", f"chown -R $(stat -c %u:%g /data/data/{PKG}) {base} && restorecon -R {base}")
    os.remove(local)
    os.remove(photo)
    adb("shell", "monkey", "-p", PKG, "-c", "android.intent.category.LAUNCHER", "1")
    time.sleep(15)
    dismiss_dialogs()
    shot("21-story-row-contacts")
    if tap(text="a5e1", wait=5):
        time.sleep(1)
        hold_and_shot("22-story-viewer-photo")
        adb("shell", "input", "tap", "900", "1100")
        time.sleep(1)
        hold_and_shot("23-story-viewer-text")
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        time.sleep(2)
    shot("24-story-row-watched")


adb("install", "-r", "-g", APK, check=True)


def dismiss_anr():
    for _ in range(3):
        hit = False
        for n in nodes():
            if 'text="Wait"' in n or 'text="Close app"' in n:
                b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
                if b:
                    x1, y1, x2, y2 = map(int, b.groups())
                    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
                    time.sleep(1)
                    hit = True
                    break
        if not hit:
            return


_tap = tap


def tap(rid=None, text=None, wait=15):
    dismiss_anr()
    return _tap(rid, text, wait)


def scroll_to(rid, tries=8):
    for _ in range(tries):
        if find(rid=rid):
            return True
        adb("shell", "input", "swipe", "540", "1800", "540", "900", "400")
        time.sleep(1)
    return False


def log(name):
    with open(os.path.join(OUT, MODE, name + ".txt"), "w") as f:
        f.write(adb("logcat", "-d", "-t", "400"))


def tour():
    adb("shell", "pm", "clear", PKG)
    for perm in ("POST_NOTIFICATIONS", "CAMERA", "RECORD_AUDIO", "READ_CONTACTS"):
        adb("shell", "pm", "grant", PKG, "android.permission." + perm)
    adb("shell", "monkey", "-p", PKG, "-c", "android.intent.category.LAUNCHER", "1")
    time.sleep(15)
    dismiss_dialogs()
    tap(rid="ring_create_btn")
    tap(rid="skip", wait=5) or tap(rid="create_account_username", wait=5)
    tap(rid="create_account_password")
    time.sleep(5)
    tap(rid="next_create_account") or tap(rid="skip_create_account")
    time.sleep(25)
    dismiss_dialogs()
    time.sleep(3)
    dismiss_dialogs()
    dismiss_anr()
    shot("01-home")
    adb("logcat", "-c")
    adb("root")
    time.sleep(3)
    adb("wait-for-device")
    files = adb("shell", f"ls /data/data/{PKG}/files")
    acc = next((d for d in files.split() if re.fullmatch(r"[0-9a-f]{16}", d)), "")
    print("account", acc, files)
    adb("logcat", "-b", "all", "-c")
    print(adb("shell", "am", "start", "-W", "-n", f"{PKG}/cx.ring.client.RingtoneActivity",
        "--es", "cx.ring.account.AccountEditionFragmentaccountId", acc))
    time.sleep(6)
    print("CRASH LOG START")
    print(adb("logcat", "-d", "-b", "crash"))
    print(adb("logcat", "-d", "*:E")[-15000:])
    print("CRASH LOG END")
    shot("02-ringtone-direct")
    log("02-log")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    time.sleep(2)
    adb("logcat", "-c")
    dismiss_anr()
    adb("shell", "input", "tap", "944", "2160")
    time.sleep(3)
    shot("02b-settings")
    scroll_to("settings_ringtone")
    shot("03-settings-sounds")
    tap(rid="settings_ringtone")
    time.sleep(4)
    shot("04-ringtone-screen")
    log("04-log")
    tap(text="Pug Groove", wait=5)
    time.sleep(2)
    shot("05-ringtone-picked")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    time.sleep(2)
    shot("06-back")
    tap(rid="settings_ringtone")
    time.sleep(3)
    shot("07-ringtone-reopened")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    time.sleep(2)
    scroll_to("settings_message_sound")
    tap(rid="settings_message_sound")
    time.sleep(2)
    shot("08-message-sound-picker")
    tap(text="Ding", wait=5)
    shot("09-message-sound-picked")
    tap(text="OK", wait=5)
    shot("10-settings-after")
    log("10-log")


tour()
