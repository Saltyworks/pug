# Pug Words word list tool. Part of Pug, GPL-3.0-or-later.
import sys, collections
alph={'en':'abcdefghijklmnopqrstuvwxyz','hr':'abcčćdđefghijklmnoprsštuvzž','bs':'abcčćdđefghijklmnoprsštuvzž',
'sr':'абвгдђежзијклљмнњопрстћуфхцчџш','ru':'абвгдежзийклмнопрстуфхцчшщъыьэюя','mk':'абвгдѓежзѕијклљмнњопрстќуфхцчџш'}
VOWELS={'hr':'aeiou','bs':'aeiou','sr':'аеиоу','mk':'аеиоу','ru':'аеиоуыэюя'}
SYLLABIC_R={'hr':'r','bs':'r','sr':'р','mk':'р'}
l=sys.argv[1]; A=set(alph[l]); out=set(); fr=collections.Counter()
for w in open(sys.argv[2],encoding='utf-8'):
    w=w.strip()
    if not w or w!=w.lower(): continue
    if l=='ru': w=w.replace('ё','е')
    if not (2<=len(w)<=15 and set(w)<=A): continue
    # Units and abbreviations such as "kg" or "км" have no vowel. Keep vocalic-r words such as "krv" (3+ letters).
    if l in VOWELS and not any(c in VOWELS[l] for c in w) and not (len(w)>=3 and SYLLABIC_R.get(l,'#') in w): continue
    out.add(w)
for w in out: fr.update(w)
open(sys.argv[3],'w',encoding='utf-8').write('\n'.join(sorted(out))+'\n')
tot=sum(fr.values())
print(l,len(out),' '.join(f"{c}:{fr[c]*100/tot:.1f}" for c in alph[l]))
