"""Installs Pug on a running emulator, creates an account, puts sample chess games on the
phone and saves screenshots of the chess screens into the given folder."""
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


def sample_games():
    """Three games: one going on (my move), an invite from the peer, and one I won."""
    t = int(time.time() * 1000) - 3 * 86400_000
    n = [0]

    def ev(kind_type, ply, me, arg=""):
        n[0] += 1
        return {"t": kind_type, "p": ply, "a": arg, "n": f"demo{n[0]}", "m": me, "ts": t + n[0] * 3_600_000, "u": ""}

    ongoing = [ev("inv", 0, True, "w"), ev("acc", 0, False)]
    for i, m in enumerate("e2e4 e7e5 g1f3 b8c6 f1c4 f8c5 c2c3 g8f6 d2d4 e5d4".split()):
        ongoing.append(ev("mv", i, i % 2 == 0, m))
    invite = [ev("inv", 0, False, "w")]
    won = [ev("inv", 0, True, "b"), ev("acc", 0, False)]
    for i, m in enumerate("f2f3 e7e5 g2g4 d8h4".split()):
        won.append(ev("mv", i, i % 2 == 1, m))
    return [
        {"c": "swarm:demo1", "g": "game1", "k": "chess", "e": ongoing},
        {"c": "swarm:demo2", "g": "game2", "k": "chess", "e": invite},
        {"c": "swarm:demo3", "g": "game3", "k": "chess", "e": won},
    ]


def board_square(b, square, flipped=False):
    """The centre of a square such as e2 on the board with bounds b."""
    x1, y1, x2, y2 = b
    inset = (x2 - x1) * 0.015
    cell = ((x2 - x1) - 2 * inset) / 8
    f = ord(square[0]) - ord("a")
    r = int(square[1]) - 1
    col = 7 - f if flipped else f
    row = r if flipped else 7 - r
    return int(x1 + inset + (col + 0.5) * cell), int(y1 + inset + (row + 0.5) * cell)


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
        adb("shell", "am", "start", "-n", f"{PKG}/cx.ring.games.chess.ChessActivity",
            "--es", "account", account, "--es", "conversation", conv, "--es", "game", game)
        time.sleep(8)

    open_game("game1", "swarm:demo1")
    shot("chess-01-board")
    b = bounds(text="Chess board")
    if b:
        x, y = board_square(b, "c3")
        adb("shell", "input", "tap", str(x), str(y))
        shot("chess-02-legal-moves", 1)
        x, y = board_square(b, "f3")
        adb("shell", "input", "tap", str(x), str(y))
        shot("chess-03-knight-moves", 1)
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    time.sleep(2)

    open_game("game2", "swarm:demo2")
    shot("chess-04-invite")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    time.sleep(2)

    open_game("game3", "swarm:demo3")
    shot("chess-05-checkmate")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    time.sleep(2)

    adb("shell", "am", "start", "-n", f"{PKG}/cx.ring.games.GamesActivity")
    time.sleep(6)
    shot("chess-06-games-list")


for MODE in ("dark", "light"):
    tour()
