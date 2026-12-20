# Pug Words word list tool. Part of Pug, GPL-3.0-or-later.
import sys, collections, math
l, alph, path = sys.argv[1], sys.argv[2], sys.argv[3]
fr=collections.Counter()
for w in open(path,encoding='utf-8'):
    fr.update(w.strip())
tot=sum(fr[c] for c in alph); f={c:fr[c]/tot for c in alph}
N=100
# square-root damping so frequent letters don't dominate
wts={c:f[c]**0.85 for c in alph}; s=sum(wts.values())
raw={c:max(1.0, N*wts[c]/s) for c in alph}
cnt={c:int(raw[c]) for c in alph}
rem=N-sum(cnt.values())
for c in sorted(alph,key=lambda c: raw[c]-int(raw[c]), reverse=True):
    if rem<=0: break
    cnt[c]+=1; rem-=1
while sum(cnt.values())>N:
    c=max(alph,key=lambda c:cnt[c]); cnt[c]-=1
mx=max(f.values())
val={c:max(1,min(10,round(1+1.45*math.log2(mx/max(f[c],1e-5))))) for c in alph}
print(l, ' '.join(f"{c}{cnt[c]}x{val[c]}" for c in alph), 'sum', sum(cnt.values()))
