#!/usr/bin/env bash
# Rebuilds the Pug Words word lists in jami-android/app/src/main/assets/pugwords/.
# Needs Debian/Ubuntu packages scowl, hunspell-bs, plus npm and python3.
# Sources (all free licences, see licenses/pugwords/):
#   en  SCOWL size 80, American + British (Debian package "scowl")
#   hr  npm dictionary-hr (hr_HR, Denis Lacković)
#   bs  Debian package hunspell-bs (LibreOffice bs_BA)
#   sr  npm dictionary-sr (Goran Rakić)
#   ru  npm dictionary-ru (ru_RU, Alexander Lebedev)
#   mk  npm dictionary-mk (hunspell-mk, Dimitrij Mijoski)
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
OUT="$HERE/../../jami-android/app/src/main/assets/pugwords"
WORK="$(mktemp -d)"
cd "$WORK"
declare -A ALPHA=(
  [en]=abcdefghijklmnopqrstuvwxyz
  [hr]=abcčćdđefghijklmnoprsštuvzž
  [bs]=abcčćdđefghijklmnoprsštuvzž
  [sr]=абвгдђежзијклљмнњопрстћуфхцчџш
  [ru]=абвгдежзийклмнопрстуфхцчшщъыьэюя
  [mk]=абвгдѓежзѕијклљмнњопрстќуфхцчџш
)
for l in hr sr ru mk; do
  mkdir -p "$l" && (cd "$l" && npm pack "dictionary-$l" --silent >/dev/null && tar xzf ./*.tgz)
  python3 -I "$HERE/expand.py" "$l/package/index.dic" "$l/package/index.aff" > "$l.exp"
done
python3 -I "$HERE/expand.py" /usr/share/hunspell/bs_BA.dic /usr/share/hunspell/bs_BA.aff iso8859-2 > bs.exp
S=/usr/share/dict/scowl
for n in 10 20 35 40 50 55 60 70 80; do cat "$S/english-words.$n" "$S/american-words.$n" "$S/british-words.$n"; done | iconv -f latin1 -t utf-8 > en.exp
mkdir -p "$OUT"
for l in en hr bs sr ru mk; do
  python3 -I "$HERE/filter.py" "$l" "$l.exp" "$l.words"
  python3 -I -c 'import sys;p=sys.argv[1];w=sorted(set(open(p,encoding="utf-8").read().split()));open(p,"w",encoding="utf-8").write("\n".join(w)+"\n")' "$l.words"
  python3 -I "$HERE/dawg.py" "${ALPHA[$l]}" "$l.words" "$OUT/$l.dawg"
  python3 -I "$HERE/check.py" "${ALPHA[$l]}" "$OUT/$l.dawg" "$l.words"
done
# tiles.py prints the letter counts and values used in WordLanguage.kt.
