"""Installs Pug on a running emulator, creates an account, puts sample games of Ne ljuti se
čovječe on the phone and saves screenshots of its screens into the given folder."""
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



# Sample games made with the game's own rules (net.jami.games.ludo), so every move is legal:
# ludo1 a game for four where it's my turn, ludo2 a game for two waiting on Luka,
# ludo3 a group invite with one seat left for me, ludo4 a game I won.
SAMPLES = json.loads('[{"c":"swarm:ludo1","g":"ludo1","k":"ludo","e":[{"t":"inv","p":0,"a":"4.seed4x17","n":"ludo1","m":true,"ts":1797485409011,"u":""},{"t":"acc","p":0,"a":"a17","n":"ludo2","m":false,"ts":1797487209011,"u":"Ana"},{"t":"acc","p":0,"a":"m17","n":"ludo3","m":false,"ts":1797489009011,"u":"Marko"},{"t":"acc","p":0,"a":"i17","n":"ludo4","m":false,"ts":1797490809011,"u":"Iva"},{"t":"mv","p":0,"a":"3","n":"ludo5","m":true,"ts":1797492609011,"u":""},{"t":"mv","p":1,"a":"3","n":"ludo6","m":true,"ts":1797494409011,"u":""},{"t":"mv","p":2,"a":"3","n":"ludo7","m":false,"ts":1797496209011,"u":"Marko"},{"t":"mv","p":3,"a":"3","n":"ludo8","m":false,"ts":1797498009011,"u":"Marko"},{"t":"mv","p":4,"a":"3","n":"ludo9","m":false,"ts":1797499809011,"u":"Marko"},{"t":"mv","p":5,"a":"3","n":"ludo10","m":true,"ts":1797501609011,"u":""},{"t":"mv","p":6,"a":"3","n":"ludo11","m":false,"ts":1797503409011,"u":"Marko"},{"t":"mv","p":7,"a":"3","n":"ludo12","m":true,"ts":1797505209011,"u":""},{"t":"mv","p":8,"a":"3","n":"ludo13","m":false,"ts":1797507009011,"u":"Marko"},{"t":"mv","p":9,"a":"3","n":"ludo14","m":true,"ts":1797508809011,"u":""},{"t":"mv","p":10,"a":"3","n":"ludo15","m":false,"ts":1797510609011,"u":"Marko"},{"t":"mv","p":11,"a":"3","n":"ludo16","m":false,"ts":1797512409011,"u":"Iva"},{"t":"mv","p":12,"a":"3","n":"ludo17","m":false,"ts":1797514209011,"u":"Iva"},{"t":"mv","p":13,"a":"3","n":"ludo18","m":true,"ts":1797516009011,"u":""},{"t":"mv","p":14,"a":"2","n":"ludo19","m":false,"ts":1797517809011,"u":"Marko"},{"t":"mv","p":15,"a":"2","n":"ludo20","m":false,"ts":1797519609011,"u":"Marko"},{"t":"mv","p":16,"a":"3","n":"ludo21","m":false,"ts":1797521409011,"u":"Iva"},{"t":"mv","p":17,"a":"2","n":"ludo22","m":true,"ts":1797523209011,"u":""},{"t":"mv","p":18,"a":"2","n":"ludo23","m":true,"ts":1797525009011,"u":""},{"t":"mv","p":19,"a":"3","n":"ludo24","m":false,"ts":1797526809011,"u":"Marko"},{"t":"mv","p":20,"a":"2","n":"ludo25","m":false,"ts":1797528609011,"u":"Iva"},{"t":"mv","p":21,"a":"2","n":"ludo26","m":false,"ts":1797530409011,"u":"Iva"},{"t":"mv","p":22,"a":"1","n":"ludo27","m":true,"ts":1797532209011,"u":""},{"t":"mv","p":23,"a":"1","n":"ludo28","m":true,"ts":1797534009011,"u":""},{"t":"mv","p":24,"a":"3","n":"ludo29","m":false,"ts":1797535809011,"u":"Marko"},{"t":"mv","p":25,"a":"2","n":"ludo30","m":false,"ts":1797537609011,"u":"Iva"},{"t":"mv","p":26,"a":"3","n":"ludo31","m":true,"ts":1797539409011,"u":""},{"t":"mv","p":27,"a":"3","n":"ludo32","m":false,"ts":1797541209011,"u":"Ana"},{"t":"mv","p":28,"a":"3","n":"ludo33","m":false,"ts":1797543009011,"u":"Ana"},{"t":"mv","p":29,"a":"3","n":"ludo34","m":false,"ts":1797544809011,"u":"Marko"},{"t":"mv","p":30,"a":"2","n":"ludo35","m":false,"ts":1797546609011,"u":"Iva"},{"t":"mv","p":31,"a":"3","n":"ludo36","m":true,"ts":1797548409011,"u":""},{"t":"mv","p":32,"a":"2","n":"ludo37","m":false,"ts":1797550209011,"u":"Ana"},{"t":"mv","p":33,"a":"2","n":"ludo38","m":false,"ts":1797552009011,"u":"Ana"},{"t":"mv","p":34,"a":"1","n":"ludo39","m":false,"ts":1797553809011,"u":"Marko"},{"t":"mv","p":35,"a":"3","n":"ludo40","m":false,"ts":1797555609011,"u":"Marko"},{"t":"mv","p":36,"a":"1","n":"ludo41","m":false,"ts":1797557409011,"u":"Iva"},{"t":"mv","p":37,"a":"2","n":"ludo42","m":false,"ts":1797559209011,"u":"Iva"},{"t":"mv","p":38,"a":"3","n":"ludo43","m":true,"ts":1797561009011,"u":""},{"t":"mv","p":39,"a":"3","n":"ludo44","m":false,"ts":1797562809011,"u":"Ana"},{"t":"mv","p":40,"a":"1","n":"ludo45","m":false,"ts":1797564609011,"u":"Marko"},{"t":"mv","p":41,"a":"1","n":"ludo46","m":false,"ts":1797566409011,"u":"Iva"},{"t":"mv","p":42,"a":"2","n":"ludo47","m":false,"ts":1797568209011,"u":"Iva"},{"t":"mv","p":43,"a":"3","n":"ludo48","m":true,"ts":1797570009011,"u":""},{"t":"mv","p":44,"a":"3","n":"ludo49","m":false,"ts":1797571809011,"u":"Ana"},{"t":"mv","p":45,"a":"0","n":"ludo50","m":false,"ts":1797573609011,"u":"Marko"},{"t":"mv","p":46,"a":"3","n":"ludo51","m":false,"ts":1797575409011,"u":"Marko"},{"t":"mv","p":47,"a":"3","n":"ludo52","m":false,"ts":1797577209011,"u":"Marko"},{"t":"mv","p":48,"a":"2","n":"ludo53","m":false,"ts":1797579009011,"u":"Iva"},{"t":"mv","p":49,"a":"3","n":"ludo54","m":true,"ts":1797580809011,"u":""},{"t":"mv","p":50,"a":"3","n":"ludo55","m":false,"ts":1797582609011,"u":"Ana"},{"t":"mv","p":51,"a":"3","n":"ludo56","m":false,"ts":1797584409011,"u":"Marko"},{"t":"mv","p":52,"a":"2","n":"ludo57","m":false,"ts":1797586209011,"u":"Iva"},{"t":"mv","p":53,"a":"0","n":"ludo58","m":true,"ts":1797588009011,"u":""},{"t":"mv","p":54,"a":"3","n":"ludo59","m":true,"ts":1797589809011,"u":""},{"t":"mv","p":55,"a":"3","n":"ludo60","m":false,"ts":1797591609011,"u":"Ana"},{"t":"mv","p":56,"a":"1","n":"ludo61","m":false,"ts":1797593409011,"u":"Marko"},{"t":"mv","p":57,"a":"2","n":"ludo62","m":false,"ts":1797595209011,"u":"Iva"},{"t":"mv","p":58,"a":"3","n":"ludo63","m":true,"ts":1797597009011,"u":""},{"t":"mv","p":59,"a":"3","n":"ludo64","m":true,"ts":1797598809011,"u":""},{"t":"mv","p":60,"a":"3","n":"ludo65","m":false,"ts":1797600609011,"u":"Ana"},{"t":"mv","p":61,"a":"1","n":"ludo66","m":false,"ts":1797602409011,"u":"Marko"},{"t":"mv","p":62,"a":"2","n":"ludo67","m":false,"ts":1797604209011,"u":"Iva"},{"t":"mv","p":63,"a":"3","n":"ludo68","m":true,"ts":1797606009011,"u":""},{"t":"mv","p":64,"a":"3","n":"ludo69","m":false,"ts":1797607809011,"u":"Ana"},{"t":"mv","p":65,"a":"1","n":"ludo70","m":false,"ts":1797609609011,"u":"Marko"},{"t":"mv","p":66,"a":"2","n":"ludo71","m":false,"ts":1797611409011,"u":"Iva"},{"t":"mv","p":67,"a":"2","n":"ludo72","m":true,"ts":1797613209011,"u":""},{"t":"mv","p":68,"a":"3","n":"ludo73","m":false,"ts":1797615009011,"u":"Ana"},{"t":"mv","p":69,"a":"3","n":"ludo74","m":false,"ts":1797616809011,"u":"Marko"},{"t":"mv","p":70,"a":"0","n":"ludo75","m":false,"ts":1797618609011,"u":"Iva"},{"t":"mv","p":71,"a":"2","n":"ludo76","m":false,"ts":1797620409011,"u":"Iva"},{"t":"mv","p":72,"a":"2","n":"ludo77","m":true,"ts":1797622209011,"u":""},{"t":"mv","p":73,"a":"3","n":"ludo78","m":false,"ts":1797624009011,"u":"Ana"},{"t":"mv","p":74,"a":"0","n":"ludo79","m":false,"ts":1797625809011,"u":"Marko"},{"t":"mv","p":75,"a":"0","n":"ludo80","m":false,"ts":1797627609011,"u":"Iva"}]},{"c":"swarm:ludo2","g":"ludo2","k":"ludo","e":[{"t":"inv","p":0,"a":"2.two1","n":"ludo81","m":true,"ts":1797629409011,"u":""},{"t":"acc","p":0,"a":"luka1","n":"ludo82","m":false,"ts":1797631209011,"u":"Luka"},{"t":"mv","p":0,"a":"3","n":"ludo83","m":false,"ts":1797633009011,"u":"Luka"},{"t":"mv","p":1,"a":"3","n":"ludo84","m":false,"ts":1797634809011,"u":"Luka"},{"t":"mv","p":2,"a":"3","n":"ludo85","m":false,"ts":1797636609011,"u":"Luka"},{"t":"mv","p":3,"a":"3","n":"ludo86","m":false,"ts":1797638409011,"u":"Luka"},{"t":"mv","p":4,"a":"3","n":"ludo87","m":false,"ts":1797640209011,"u":"Luka"},{"t":"mv","p":5,"a":"3","n":"ludo88","m":true,"ts":1797642009011,"u":""},{"t":"mv","p":6,"a":"3","n":"ludo89","m":true,"ts":1797643809011,"u":""},{"t":"mv","p":7,"a":"3","n":"ludo90","m":true,"ts":1797645609011,"u":""},{"t":"mv","p":8,"a":"3","n":"ludo91","m":false,"ts":1797647409011,"u":"Luka"},{"t":"mv","p":9,"a":"3","n":"ludo92","m":true,"ts":1797649209011,"u":""},{"t":"mv","p":10,"a":"3","n":"ludo93","m":false,"ts":1797651009011,"u":"Luka"},{"t":"mv","p":11,"a":"3","n":"ludo94","m":true,"ts":1797652809011,"u":""},{"t":"mv","p":12,"a":"3","n":"ludo95","m":false,"ts":1797654609011,"u":"Luka"},{"t":"mv","p":13,"a":"3","n":"ludo96","m":true,"ts":1797656409011,"u":""},{"t":"mv","p":14,"a":"2","n":"ludo97","m":false,"ts":1797658209011,"u":"Luka"},{"t":"mv","p":15,"a":"2","n":"ludo98","m":false,"ts":1797660009011,"u":"Luka"},{"t":"mv","p":16,"a":"2","n":"ludo99","m":true,"ts":1797661809011,"u":""},{"t":"mv","p":17,"a":"2","n":"ludo100","m":true,"ts":1797663609011,"u":""},{"t":"mv","p":18,"a":"3","n":"ludo101","m":false,"ts":1797665409011,"u":"Luka"},{"t":"mv","p":19,"a":"3","n":"ludo102","m":true,"ts":1797667209011,"u":""},{"t":"mv","p":20,"a":"3","n":"ludo103","m":false,"ts":1797669009011,"u":"Luka"},{"t":"mv","p":21,"a":"3","n":"ludo104","m":true,"ts":1797670809011,"u":""},{"t":"mv","p":22,"a":"3","n":"ludo105","m":false,"ts":1797672609011,"u":"Luka"},{"t":"mv","p":23,"a":"3","n":"ludo106","m":true,"ts":1797674409011,"u":""},{"t":"mv","p":24,"a":"3","n":"ludo107","m":false,"ts":1797676209011,"u":"Luka"},{"t":"mv","p":25,"a":"1","n":"ludo108","m":true,"ts":1797678009011,"u":""},{"t":"mv","p":26,"a":"1","n":"ludo109","m":true,"ts":1797679809011,"u":""},{"t":"mv","p":27,"a":"3","n":"ludo110","m":false,"ts":1797681609011,"u":"Luka"},{"t":"mv","p":28,"a":"3","n":"ludo111","m":true,"ts":1797683409011,"u":""},{"t":"mv","p":29,"a":"2","n":"ludo112","m":false,"ts":1797685209011,"u":"Luka"},{"t":"mv","p":30,"a":"3","n":"ludo113","m":true,"ts":1797687009011,"u":""},{"t":"mv","p":31,"a":"1","n":"ludo114","m":false,"ts":1797688809011,"u":"Luka"},{"t":"mv","p":32,"a":"1","n":"ludo115","m":false,"ts":1797690609011,"u":"Luka"},{"t":"mv","p":33,"a":"3","n":"ludo116","m":true,"ts":1797692409011,"u":""}]},{"c":"swarm:ludo3","g":"ludo3","k":"ludo","e":[{"t":"inv","p":0,"a":"3.inviteseed","n":"ludo117","m":false,"ts":1797694209011,"u":"Ana"},{"t":"acc","p":0,"a":"markoseed","n":"ludo118","m":false,"ts":1797696009011,"u":"Marko"}]},{"c":"swarm:ludo4","g":"ludo4","k":"ludo","e":[{"t":"inv","p":0,"a":"2.won2","n":"ludo119","m":true,"ts":1797697809011,"u":""},{"t":"acc","p":0,"a":"lw2","n":"ludo120","m":false,"ts":1797699609011,"u":"Luka"},{"t":"mv","p":0,"a":"3","n":"ludo121","m":false,"ts":1797701409011,"u":"Luka"},{"t":"mv","p":1,"a":"3","n":"ludo122","m":false,"ts":1797703209011,"u":"Luka"},{"t":"mv","p":2,"a":"3","n":"ludo123","m":false,"ts":1797705009011,"u":"Luka"},{"t":"mv","p":3,"a":"3","n":"ludo124","m":true,"ts":1797706809011,"u":""},{"t":"mv","p":4,"a":"3","n":"ludo125","m":true,"ts":1797708609011,"u":""},{"t":"mv","p":5,"a":"2","n":"ludo126","m":false,"ts":1797710409011,"u":"Luka"},{"t":"mv","p":6,"a":"2","n":"ludo127","m":false,"ts":1797712209011,"u":"Luka"},{"t":"mv","p":7,"a":"3","n":"ludo128","m":true,"ts":1797714009011,"u":""},{"t":"mv","p":8,"a":"3","n":"ludo129","m":false,"ts":1797715809011,"u":"Luka"},{"t":"mv","p":9,"a":"3","n":"ludo130","m":true,"ts":1797717609011,"u":""},{"t":"mv","p":10,"a":"3","n":"ludo131","m":false,"ts":1797719409011,"u":"Luka"},{"t":"mv","p":11,"a":"2","n":"ludo132","m":true,"ts":1797721209011,"u":""},{"t":"mv","p":12,"a":"3","n":"ludo133","m":true,"ts":1797723009011,"u":""},{"t":"mv","p":13,"a":"3","n":"ludo134","m":false,"ts":1797724809011,"u":"Luka"},{"t":"mv","p":14,"a":"2","n":"ludo135","m":true,"ts":1797726609011,"u":""},{"t":"mv","p":15,"a":"3","n":"ludo136","m":false,"ts":1797728409011,"u":"Luka"},{"t":"mv","p":16,"a":"3","n":"ludo137","m":true,"ts":1797730209011,"u":""},{"t":"mv","p":17,"a":"3","n":"ludo138","m":false,"ts":1797732009011,"u":"Luka"},{"t":"mv","p":18,"a":"3","n":"ludo139","m":true,"ts":1797733809011,"u":""},{"t":"mv","p":19,"a":"3","n":"ludo140","m":false,"ts":1797735609011,"u":"Luka"},{"t":"mv","p":20,"a":"3","n":"ludo141","m":true,"ts":1797737409011,"u":""},{"t":"mv","p":21,"a":"1","n":"ludo142","m":false,"ts":1797739209011,"u":"Luka"},{"t":"mv","p":22,"a":"1","n":"ludo143","m":false,"ts":1797741009011,"u":"Luka"},{"t":"mv","p":23,"a":"3","n":"ludo144","m":true,"ts":1797742809011,"u":""},{"t":"mv","p":24,"a":"3","n":"ludo145","m":false,"ts":1797744609011,"u":"Luka"},{"t":"mv","p":25,"a":"3","n":"ludo146","m":true,"ts":1797746409011,"u":""},{"t":"mv","p":26,"a":"3","n":"ludo147","m":false,"ts":1797748209011,"u":"Luka"},{"t":"mv","p":27,"a":"3","n":"ludo148","m":true,"ts":1797750009011,"u":""},{"t":"mv","p":28,"a":"2","n":"ludo149","m":false,"ts":1797751809011,"u":"Luka"},{"t":"mv","p":29,"a":"3","n":"ludo150","m":true,"ts":1797753609011,"u":""},{"t":"mv","p":30,"a":"3","n":"ludo151","m":false,"ts":1797755409011,"u":"Luka"},{"t":"mv","p":31,"a":"3","n":"ludo152","m":true,"ts":1797757209011,"u":""},{"t":"mv","p":32,"a":"0","n":"ludo153","m":false,"ts":1797759009011,"u":"Luka"},{"t":"mv","p":33,"a":"2","n":"ludo154","m":false,"ts":1797760809011,"u":"Luka"},{"t":"mv","p":34,"a":"3","n":"ludo155","m":true,"ts":1797762609011,"u":""},{"t":"mv","p":35,"a":"2","n":"ludo156","m":false,"ts":1797764409011,"u":"Luka"},{"t":"mv","p":36,"a":"3","n":"ludo157","m":true,"ts":1797766209011,"u":""},{"t":"mv","p":37,"a":"2","n":"ludo158","m":false,"ts":1797768009011,"u":"Luka"},{"t":"mv","p":38,"a":"3","n":"ludo159","m":true,"ts":1797769809011,"u":""},{"t":"mv","p":39,"a":"2","n":"ludo160","m":false,"ts":1797771609011,"u":"Luka"},{"t":"mv","p":40,"a":"2","n":"ludo161","m":true,"ts":1797773409011,"u":""},{"t":"mv","p":41,"a":"2","n":"ludo162","m":false,"ts":1797775209011,"u":"Luka"},{"t":"mv","p":42,"a":"2","n":"ludo163","m":true,"ts":1797777009011,"u":""},{"t":"mv","p":43,"a":"2","n":"ludo164","m":false,"ts":1797778809011,"u":"Luka"},{"t":"mv","p":44,"a":"2","n":"ludo165","m":false,"ts":1797780609011,"u":"Luka"},{"t":"mv","p":45,"a":"3","n":"ludo166","m":true,"ts":1797782409011,"u":""},{"t":"mv","p":46,"a":"2","n":"ludo167","m":false,"ts":1797784209011,"u":"Luka"},{"t":"mv","p":47,"a":"2","n":"ludo168","m":true,"ts":1797786009011,"u":""},{"t":"mv","p":48,"a":"0","n":"ludo169","m":false,"ts":1797787809011,"u":"Luka"},{"t":"mv","p":49,"a":"2","n":"ludo170","m":true,"ts":1797789609011,"u":""},{"t":"mv","p":50,"a":"0","n":"ludo171","m":false,"ts":1797791409011,"u":"Luka"},{"t":"mv","p":51,"a":"2","n":"ludo172","m":true,"ts":1797793209011,"u":""},{"t":"mv","p":52,"a":"2","n":"ludo173","m":false,"ts":1797795009011,"u":"Luka"},{"t":"mv","p":53,"a":"2","n":"ludo174","m":false,"ts":1797796809011,"u":"Luka"},{"t":"mv","p":54,"a":"2","n":"ludo175","m":true,"ts":1797798609011,"u":""},{"t":"mv","p":55,"a":"2","n":"ludo176","m":false,"ts":1797800409011,"u":"Luka"},{"t":"mv","p":56,"a":"2","n":"ludo177","m":true,"ts":1797802209011,"u":""},{"t":"mv","p":57,"a":"1","n":"ludo178","m":false,"ts":1797804009011,"u":"Luka"},{"t":"mv","p":58,"a":"1","n":"ludo179","m":false,"ts":1797805809011,"u":"Luka"},{"t":"mv","p":59,"a":"2","n":"ludo180","m":true,"ts":1797807609011,"u":""},{"t":"mv","p":60,"a":"2","n":"ludo181","m":false,"ts":1797809409011,"u":"Luka"},{"t":"mv","p":61,"a":"1","n":"ludo182","m":true,"ts":1797811209011,"u":""},{"t":"mv","p":62,"a":"1","n":"ludo183","m":true,"ts":1797813009011,"u":""},{"t":"mv","p":63,"a":"2","n":"ludo184","m":false,"ts":1797814809011,"u":"Luka"},{"t":"mv","p":64,"a":"2","n":"ludo185","m":true,"ts":1797816609011,"u":""},{"t":"mv","p":65,"a":"2","n":"ludo186","m":false,"ts":1797818409011,"u":"Luka"},{"t":"mv","p":66,"a":"2","n":"ludo187","m":true,"ts":1797820209011,"u":""},{"t":"mv","p":67,"a":"0","n":"ludo188","m":false,"ts":1797822009011,"u":"Luka"},{"t":"mv","p":68,"a":"2","n":"ludo189","m":false,"ts":1797823809011,"u":"Luka"},{"t":"mv","p":69,"a":"1","n":"ludo190","m":true,"ts":1797825609011,"u":""},{"t":"mv","p":70,"a":"2","n":"ludo191","m":false,"ts":1797827409011,"u":"Luka"},{"t":"mv","p":71,"a":"2","n":"ludo192","m":true,"ts":1797829209011,"u":""},{"t":"mv","p":72,"a":"2","n":"ludo193","m":false,"ts":1797831009011,"u":"Luka"},{"t":"mv","p":73,"a":"2","n":"ludo194","m":true,"ts":1797832809011,"u":""},{"t":"mv","p":74,"a":"2","n":"ludo195","m":false,"ts":1797834609011,"u":"Luka"},{"t":"mv","p":75,"a":"2","n":"ludo196","m":false,"ts":1797836409011,"u":"Luka"},{"t":"mv","p":76,"a":"0","n":"ludo197","m":true,"ts":1797838209011,"u":""},{"t":"mv","p":77,"a":"1","n":"ludo198","m":true,"ts":1797840009011,"u":""},{"t":"mv","p":78,"a":"1","n":"ludo199","m":true,"ts":1797841809011,"u":""},{"t":"mv","p":79,"a":"2","n":"ludo200","m":false,"ts":1797843609011,"u":"Luka"},{"t":"mv","p":80,"a":"1","n":"ludo201","m":true,"ts":1797845409011,"u":""},{"t":"mv","p":81,"a":"2","n":"ludo202","m":false,"ts":1797847209011,"u":"Luka"},{"t":"mv","p":82,"a":"1","n":"ludo203","m":true,"ts":1797849009011,"u":""},{"t":"mv","p":83,"a":"0","n":"ludo204","m":false,"ts":1797850809011,"u":"Luka"},{"t":"mv","p":84,"a":"1","n":"ludo205","m":true,"ts":1797852609011,"u":""},{"t":"mv","p":85,"a":"2","n":"ludo206","m":false,"ts":1797854409011,"u":"Luka"},{"t":"mv","p":86,"a":"1","n":"ludo207","m":true,"ts":1797856209011,"u":""},{"t":"mv","p":87,"a":"0","n":"ludo208","m":false,"ts":1797858009011,"u":"Luka"},{"t":"mv","p":88,"a":"1","n":"ludo209","m":true,"ts":1797859809011,"u":""},{"t":"mv","p":89,"a":"1","n":"ludo210","m":true,"ts":1797861609011,"u":""},{"t":"mv","p":90,"a":"1","n":"ludo211","m":true,"ts":1797863409011,"u":""},{"t":"mv","p":91,"a":"0","n":"ludo212","m":false,"ts":1797865209011,"u":"Luka"},{"t":"mv","p":92,"a":"0","n":"ludo213","m":true,"ts":1797867009011,"u":""},{"t":"mv","p":93,"a":"0","n":"ludo214","m":false,"ts":1797868809011,"u":"Luka"},{"t":"mv","p":94,"a":"0","n":"ludo215","m":true,"ts":1797870609011,"u":""},{"t":"mv","p":95,"a":"0","n":"ludo216","m":false,"ts":1797872409011,"u":"Luka"},{"t":"mv","p":96,"a":"0","n":"ludo217","m":true,"ts":1797874209011,"u":""},{"t":"mv","p":97,"a":"0","n":"ludo218","m":false,"ts":1797876009011,"u":"Luka"},{"t":"mv","p":98,"a":"0","n":"ludo219","m":true,"ts":1797877809011,"u":""},{"t":"mv","p":99,"a":"0","n":"ludo220","m":false,"ts":1797879609011,"u":"Luka"},{"t":"mv","p":100,"a":"0","n":"ludo221","m":true,"ts":1797881409011,"u":""},{"t":"mv","p":101,"a":"1","n":"ludo222","m":false,"ts":1797883209011,"u":"Luka"},{"t":"mv","p":102,"a":"0","n":"ludo223","m":false,"ts":1797885009011,"u":"Luka"},{"t":"mv","p":103,"a":"0","n":"ludo224","m":true,"ts":1797886809011,"u":""},{"t":"mv","p":104,"a":"0","n":"ludo225","m":false,"ts":1797888609011,"u":"Luka"},{"t":"mv","p":105,"a":"0","n":"ludo226","m":false,"ts":1797890409011,"u":"Luka"},{"t":"mv","p":106,"a":"0","n":"ludo227","m":true,"ts":1797892209011,"u":""},{"t":"mv","p":107,"a":"0","n":"ludo228","m":false,"ts":1797894009011,"u":"Luka"},{"t":"mv","p":108,"a":"0","n":"ludo229","m":true,"ts":1797895809011,"u":""},{"t":"mv","p":109,"a":"0","n":"ludo230","m":false,"ts":1797897609011,"u":"Luka"},{"t":"mv","p":110,"a":"0","n":"ludo231","m":true,"ts":1797899409011,"u":""},{"t":"mv","p":111,"a":"1","n":"ludo232","m":false,"ts":1797901209011,"u":"Luka"},{"t":"mv","p":112,"a":"1","n":"ludo233","m":false,"ts":1797903009011,"u":"Luka"},{"t":"mv","p":113,"a":"0","n":"ludo234","m":true,"ts":1797904809011,"u":""},{"t":"mv","p":114,"a":"0","n":"ludo235","m":false,"ts":1797906609011,"u":"Luka"},{"t":"mv","p":115,"a":"0","n":"ludo236","m":true,"ts":1797908409011,"u":""},{"t":"mv","p":116,"a":"1","n":"ludo237","m":false,"ts":1797910209011,"u":"Luka"},{"t":"mv","p":117,"a":"1","n":"ludo238","m":true,"ts":1797912009011,"u":""},{"t":"mv","p":118,"a":"1","n":"ludo239","m":false,"ts":1797913809011,"u":"Luka"},{"t":"mv","p":119,"a":"1","n":"ludo240","m":false,"ts":1797915609011,"u":"Luka"},{"t":"mv","p":120,"a":"1","n":"ludo241","m":false,"ts":1797917409011,"u":"Luka"},{"t":"mv","p":121,"a":"0","n":"ludo242","m":true,"ts":1797919209011,"u":""},{"t":"mv","p":122,"a":"0","n":"ludo243","m":true,"ts":1797921009011,"u":""},{"t":"mv","p":123,"a":"0","n":"ludo244","m":true,"ts":1797922809011,"u":""},{"t":"mv","p":124,"a":"0","n":"ludo245","m":true,"ts":1797924609011,"u":""},{"t":"mv","p":125,"a":"0","n":"ludo246","m":true,"ts":1797926409011,"u":""},{"t":"mv","p":126,"a":"1","n":"ludo247","m":false,"ts":1797928209011,"u":"Luka"},{"t":"mv","p":127,"a":"1","n":"ludo248","m":false,"ts":1797930009011,"u":"Luka"},{"t":"mv","p":128,"a":"0","n":"ludo249","m":true,"ts":1797931809011,"u":""},{"t":"mv","p":129,"a":"1","n":"ludo250","m":false,"ts":1797933609011,"u":"Luka"},{"t":"mv","p":130,"a":"0","n":"ludo251","m":true,"ts":1797935409011,"u":""},{"t":"mv","p":131,"a":"1","n":"ludo252","m":false,"ts":1797937209011,"u":"Luka"},{"t":"mv","p":132,"a":"0","n":"ludo253","m":true,"ts":1797939009011,"u":""},{"t":"mv","p":133,"a":"0","n":"ludo254","m":true,"ts":1797940809011,"u":""},{"t":"mv","p":134,"a":"0","n":"ludo255","m":true,"ts":1797942609011,"u":""}]}]')


def sample_games():
    return SAMPLES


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
        adb("shell", "am", "start", "-n", f"{PKG}/cx.ring.games.ludo.PugLudoActivity",
            "--es", "account", account, "--es", "conversation", conv, "--es", "game", game)
        time.sleep(8)

    open_game("ludo1", "swarm:ludo1")
    shot("ludo-01-your-turn")
    tap(text="Roll the die")
    shot("ludo-02-rolled", 3)
    tap(text="More")
    tap(text="Rules")
    shot("ludo-03-rules", 1)
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    time.sleep(1)
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    time.sleep(2)

    open_game("ludo2", "swarm:ludo2")
    shot("ludo-04-two-players")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    time.sleep(2)

    open_game("ludo3", "swarm:ludo3")
    shot("ludo-05-group-invite")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    time.sleep(2)

    open_game("ludo4", "swarm:ludo4")
    shot("ludo-06-won")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    time.sleep(2)

    adb("shell", "am", "start", "-n", f"{PKG}/cx.ring.games.GamesActivity")
    time.sleep(6)
    shot("ludo-07-games-list")


for MODE in ("dark", "light"):
    tour()
