# Pug Words word list tool. Part of Pug, GPL-3.0-or-later.
import sys, struct, random
alph=sys.argv[1]; d=open(sys.argv[2],'rb').read(); words=open(sys.argv[3],encoding='utf-8').read().split()
cnt,n=struct.unpack('>II',d[4:12]); E=struct.unpack('>%dI'%n, d[12:12+4*n]); idx={c:i for i,c in enumerate(alph)}
def has(w):
    node=1; fin=False
    for ch in w:
        if node==0: return False
        k=idx.get(ch); 
        if k is None: return False
        i=node
        while True:
            e=E[i]
            if e&63==k: node=e>>8; fin=bool(e&64); break
            if e&128: return False
            i+=1
    return fin
S=set(words); bad=sum(1 for w in words if not has(w))
random.seed(1); neg=0; tests=0
for _ in range(20000):
    w=random.choice(words); w=w[:-1] if len(w)>2 else w+alph[0]
    if w not in S: tests+=1; neg+= has(w)
print('missing',bad,'false positives',neg,'of',tests)
