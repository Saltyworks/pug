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
    # The backup reminder covers the home screen; choose "Later".
    if find(text="Back up your account?"):
        p = find(text="Later")
        if p:
            adb("shell", "input", "tap", str(p[0]), str(p[1]))
            time.sleep(2)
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


adb("install", "-r", "-g", APK, check=True)


def tour():
    adb("shell", "pm", "clear", PKG)
    for perm in ("POST_NOTIFICATIONS", "CAMERA", "RECORD_AUDIO", "READ_CONTACTS"):
        adb("shell", "pm", "grant", PKG, "android.permission." + perm)
    if MODE == "light":
        # Pug starts dark, so turn its dark mode setting off before the first launch.
        adb("root")
        time.sleep(3)
        adb("wait-for-device")
        prefs = f"/data/data/{PKG}/shared_prefs"
        xml = "<map><boolean name='darkMode' value='false' /></map>"
        adb("shell", f'mkdir -p {prefs} && echo "{xml}" > {prefs}/{PKG}_preferences.xml'
            f' && chown -R $(stat -c %u:%g /data/data/{PKG}) {prefs} && restorecon -R {prefs}')
    time.sleep(2)
    adb("shell", "settings", "put", "global", "window_animation_scale", "0")
    adb("shell", "settings", "put", "global", "transition_animation_scale", "0")
    adb("shell", "monkey", "-p", PKG, "-c", "android.intent.category.LAUNCHER", "1")
    time.sleep(15)
    dismiss_dialogs()
    shot("01-welcome")

    tap(rid="ring_create_btn")
    shot("02-choose-username")
    if tap(rid="input_username", wait=5):
        adb("shell", "input", "text", "pugdemo" + str(int(time.time()) % 100000))
        time.sleep(6)
        shot("03-username-typed")
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
    tap(rid="skip", wait=5) or tap(rid="create_account_username", wait=5)
    shot("04-password-optional")
    tap(rid="create_account_password")
    time.sleep(5)
    shot("05-profile")
    if tap(rid="username", wait=5):
        adb("shell", "input", "text", "Salty")
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
    tap(rid="next_create_account") or tap(rid="skip_create_account")
    time.sleep(25)
    dismiss_dialogs()
    time.sleep(3)
    dismiss_dialogs()
    shot("06-home-conversations")

    tap(rid="new_swarm_fab")
    time.sleep(2)
    shot("07-plus-menu")
    if tap(rid="new_message", wait=5):
        shot("08-new-message-search")
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        time.sleep(2)
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        time.sleep(2)

    if tap(rid="menu_overflow", wait=5):
        shot("09-menu")
        for name, label in (("09a-app-settings", "App Settings"),
                            ("09b-account-settings", "Account Settings"),
                            ("09c-about", "About Pug")):
            if find(text=label) is None:
                tap(rid="menu_overflow", wait=5)
            if tap(text=label, wait=5):
                time.sleep(2)
                shot(name)
                adb("shell", "input", "swipe", "540", "1900", "540", "700", "300")
                shot(name + "-lower")
                adb("shell", "input", "keyevent", "KEYCODE_BACK")
                time.sleep(2)
        if find(rid="new_swarm_fab") is None:
            adb("shell", "input", "keyevent", "KEYCODE_BACK")
            time.sleep(2)

    # Look somebody up in the directory to open a chat and send a message.
    tap(rid="new_swarm_fab")
    if tap(rid="new_message", wait=5):
        adb("shell", "input", "text", "test")
        time.sleep(10)
        if tap(rid="conv_participant", wait=5):
            time.sleep(3)
            tap(rid="unknownContactButton", wait=4)
            time.sleep(4)
            if tap(rid="msg_input_txt", wait=5):
                adb("shell", "input", "text", "Hello%sfrom%sPug")
                tap(rid="msg_send", wait=5)
                time.sleep(3)
                adb("shell", "input", "keyevent", "KEYCODE_BACK")
            shot("11-chat")
            adb("shell", "input", "keyevent", "KEYCODE_BACK")
            time.sleep(2)
        for _ in range(3):
            if find(rid="new_swarm_fab"):
                break
            adb("shell", "input", "keyevent", "KEYCODE_BACK")
            time.sleep(2)

    # A group with only yourself opens an empty chat.
    tap(rid="new_swarm_fab")
    if tap(rid="new_group", wait=8):
        shot("10-new-group")
        for label in ("Create", "Next", "Done"):
            if tap(text=label, wait=4):
                time.sleep(4)
        shot("12-group-chat")
        if tap(rid="msg_input_txt", wait=5) or tap(text="Write", wait=3):
            adb("shell", "input", "text", "Hello%sfrom%sPug")
            tap(rid="msg_send", wait=5)
            time.sleep(3)
            adb("shell", "input", "keyevent", "KEYCODE_BACK")
            shot("12-group-chat-message")

    adb("shell", "input", "keyevent", "KEYCODE_HOME")
    adb("shell", "monkey", "-p", PKG, "-c", "android.intent.category.LAUNCHER", "1")
    time.sleep(4)
    shot("13-home-after")


for MODE in ("dark", "light"):
    tour()
