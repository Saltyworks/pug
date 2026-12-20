"""Installs Pug on a running emulator, creates an account, puts sample Pug Words games on the
phone and saves screenshots of the game screens into the given folder."""
import json
import os
import re
import subprocess
import sys
import time

PKG = "com.saltyworks.pug"
APK = sys.argv[1]
OUT = sys.argv[2]
MODE = "dark"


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
            if text.lower() not in label:
                continue
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
        if b:
            return tuple(map(int, b.groups()))
    return None


def tap(rid=None, text=None, wait=15):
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


def shot(name, wait=2):
    time.sleep(wait)
    os.makedirs(os.path.join(OUT, MODE), exist_ok=True)
    with open(os.path.join(OUT, MODE, name + ".png"), "wb") as f:
        f.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
    print("screenshot", name)


def dismiss_dialogs():
    for label in ("Allow", "While using the app", "Not now", "OK", "Got it"):
        b = bounds(text=label)
        if b:
            adb("shell", "input", "tap", str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2))
            time.sleep(1)


def as_root(cmd):
    return adb("shell", cmd)



# Sample games, made with the game's own rules and word lists so every move is legal.
ONGOING = ("en.5a1f00c3b2d4e6f7", "9c3e5a7b1d2f4a60",
           "w4.7.12,5.7.14,6.7.14,7.7.17 w2.6.14,3.6.22,4.6.4 w2.4.16,2.5.20,2.7.19,2.8.0,2.9.18 "
           "w0.6.2,1.6.7,5.6.3 w0.7.14,0.8.11,0.9.3,0.10.4,0.11.17 w8.4.1,8.5.4,8.6.6,8.7.18 "
           "w9.6.4,10.6.13,11.6.4,12.6.18 w9.5.12 w12.4.15,12.5.14,12.7.8,12.8.4,12.9.18 w11.8.9,13.8.19")
# My rack in that game (letter numbers, b = blank) and a play to drag onto the board: "ms" and "jets".
ONGOING_RACK = "12,b,2,13,11,24,18".split(",")
ONGOING_PLAY = [(14, 7, "12"), (14, 8, "18")]
FINISHED = ("en.3c4d5e6f7a8b9c0d", "1f2e3d4c5b6a7980",
            "w5.7.9,6.7.0,7.7.12 w8.7.1,8.8.14,8.9.17,8.10.13,8.11.4 w9.7.18,9.8.7,9.9.4 "
            "w4.10.15,5.10.4,6.10.2,7.10.0 w5.9.5,5.11.13,5.12.2,5.13.4 w2.14.13,3.14.8,4.14.19,5.14.18 "
            "w10.9.3,10.10.0,10.11.12,10.12.15 w3.12.14,4.12.2,6.12.20,7.12.17")


def sample_games():
    """Three games: one going on (my move), an invite in Croatian from the peer, and one the peer gave up."""
    t = int(time.time() * 1000) - 3 * 86400_000
    n = [0]

    def ev(kind_type, ply, me, arg=""):
        n[0] += 1
        return {"t": kind_type, "p": ply, "a": arg, "n": f"demo{n[0]}", "m": me, "ts": t + n[0] * 3_600_000, "u": ""}

    def played(setup):
        inv, acc, moves = setup
        events = [ev("inv", 0, True, inv), ev("acc", 0, False, acc)]
        for i, m in enumerate(moves.split()):
            events.append(ev("mv", i, i % 2 == 0, m))
        return events

    ongoing = played(ONGOING)
    invite = [ev("inv", 0, False, "hr.1b2c3d4e5f607182")]
    finished = played(FINISHED) + [ev("rs", 8, False)]
    return [
        {"c": "swarm:demo1", "g": "words1", "k": "words", "e": ongoing},
        {"c": "swarm:demo2", "g": "words2", "k": "words", "e": invite},
        {"c": "swarm:demo3", "g": "words3", "k": "words", "e": finished},
    ]


def class_bounds(cls):
    for n in nodes():
        if f'class="{cls}"' in n:
            b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
            if b:
                return tuple(map(int, b.groups()))
    return None


def density():
    m = re.search(r"(\d+)", adb("shell", "wm", "density").split(":")[-1])
    return int(m.group(1)) / 160 if m else 2.625


def table_geometry(b):
    """The same layout maths as PugWordsTableView."""
    x1, y1, x2, y2 = b
    w, h = x2 - x1, y2 - y1
    d = density()
    pad = 4 * d
    rack_cell = min(w / 7.6, 64 * d)
    board = min(w - 2 * pad, h - rack_cell - 28 * d)
    cell = board / 15
    left = x1 + (w - board) / 2
    top = y1 + pad
    rack_top = top + board + 16 * d
    rack_left = x1 + (w - rack_cell * 7) / 2
    return cell, left, top, rack_cell, rack_top, rack_left


def drag(points):
    x, y = points[0]
    adb("shell", "input", "motionevent", "DOWN", str(int(x)), str(int(y)))
    for x, y in points[1:]:
        adb("shell", "input", "motionevent", "MOVE", str(int(x)), str(int(y)))
        time.sleep(0.15)
    adb("shell", "input", "motionevent", "UP", str(int(x)), str(int(y)))
    time.sleep(1)


def place_tiles(rack, play):
    b = class_bounds("cx.ring.games.words.PugWordsTableView")
    if not b:
        print("table not found")
        return
    cell, left, top, rack_cell, rack_top, rack_left = table_geometry(b)
    lift = max(cell * 1.6, rack_cell * 0.9) * 0.7
    rack = list(rack)
    for row, col, letter in play:
        slot = rack.index(letter)
        sx = rack_left + (slot + 0.5) * rack_cell
        sy = rack_top + rack_cell / 2
        tx = left + (col + 0.5) * cell
        ty = top + (row + 0.5) * cell + lift
        drag([(sx, sy), (sx, sy - 12), (sx, rack_top - 3 * rack_cell), (tx, ty)])
        rack.pop(slot)

adb("install", "-r", "-g", APK, check=True)
adb("root")
time.sleep(3)
adb("wait-for-device")


def tour():
    adb("shell", "pm", "clear", PKG)
    adb("shell", "pm", "grant", PKG, "android.permission.POST_NOTIFICATIONS")
    if MODE == "light":
        prefs = f"/data/data/{PKG}/shared_prefs"
        xml = "<map><boolean name='darkMode' value='false' /></map>"
        as_root(f'mkdir -p {prefs} && echo "{xml}" > {prefs}/{PKG}_preferences.xml'
                f' && chown -R $(stat -c %u:%g /data/data/{PKG}) {prefs} && restorecon -R {prefs}')
    adb("shell", "input", "keyevent", "KEYCODE_HOME")
    # The first launch after clearing the app sometimes shows nothing; launch again until the welcome screen is up.
    for _ in range(4):
        adb("shell", "monkey", "-p", PKG, "-c", "android.intent.category.LAUNCHER", "1")
        time.sleep(15)
        dismiss_dialogs()
        if bounds(rid="ring_create_btn"):
            break
        shot("debug-launch")
        adb("shell", "am", "force-stop", PKG)
    tap(rid="ring_create_btn")
    tap(rid="skip", wait=5) or tap(rid="create_account_username", wait=5)
    tap(rid="create_account_password")
    time.sleep(5)
    if tap(rid="username", wait=5):
        adb("shell", "input", "text", "Salty")
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
    tap(rid="next_create_account") or tap(rid="skip_create_account")
    time.sleep(25)
    dismiss_dialogs()

    files = f"/data/data/{PKG}/files"
    accounts = [a for a in as_root(f"ls {files}").split() if re.fullmatch(r"[0-9a-f]{16}", a)]
    print("accounts", accounts)
    if not accounts:
        return
    account = accounts[0]
    adb("shell", "am", "force-stop", PKG)
    data = json.dumps(sample_games()).replace('"', '\\"')
    as_root(f'mkdir -p {files}/pug_games && echo "{data}" > {files}/pug_games/{account}.json'
            f' && chown -R $(stat -c %u:%g /data/data/{PKG}) {files}/pug_games && restorecon -R {files}/pug_games')

    def open_game(game, conv):
        adb("shell", "am", "start", "-n", f"{PKG}/cx.ring.games.words.PugWordsActivity",
            "--es", "accountId", account, "--es", "conversationId", conv, "--es", "gameId", game)
        time.sleep(8)

    open_game("words1", "swarm:demo1")
    shot("words-01-board")
    place_tiles(ONGOING_RACK, ONGOING_PLAY)
    shot("words-02-live-score", 1)
    tap(text="Recall", wait=5)
    tap(text="More", wait=5)
    tap(text="How to play", wait=5)
    shot("words-03-rules", 1)
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    time.sleep(1)
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    time.sleep(2)

    open_game("words2", "swarm:demo2")
    shot("words-04-invite")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    time.sleep(2)

    open_game("words3", "swarm:demo3")
    shot("words-05-finished")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    time.sleep(2)

    adb("shell", "am", "start", "-n", f"{PKG}/cx.ring.games.GamesActivity")
    time.sleep(6)
    shot("words-06-games-list")


for MODE in ("dark", "light"):
    tour()
