# Pug Words word lists

The files in `jami-android/app/src/main/assets/pugwords/` are built from free spell-checking
dictionaries by `tools/pugwords/build.sh`: every word form is expanded, names, abbreviations
and words with other characters are dropped, and the result is stored as a compact word graph.
These are modified versions of the original dictionaries.

| File | Source | Authors | Licence | Notice |
|---|---|---|---|---|
| en.dawg | SCOWL, size 80, American and British | Kevin Atkinson and others | SCOWL licence (MIT-like) | english-scowl*.txt |
| hr.dawg | hr_HR Hunspell dictionary | Denis Lacković | LGPL / SISSL | croatian-hr_HR.txt |
| bs.dawg | bs_BA Hunspell dictionary (LibreOffice) | LibreOffice contributors | GPL-2+ or LGPL-2.1+ or MPL-1.1 | bosnian-bs_BA.txt |
| sr.dawg | dict-sr Hunspell dictionary | Goran Rakić and others | LGPL-2.1+ / MPL-1.1+ / GPL-2+ / CC BY-SA 3.0 | serbian-sr.txt |
| ru.dawg | ru_RU Hunspell dictionary | Alexander I. Lebedev | BSD-style | russian-ru_RU.txt |
| mk.dawg | hunspell-mk | Dimitrij Mijoski | GPL-3 | macedonian-mk_MK.txt |
