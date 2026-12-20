# Pug Words word list tool. Part of Pug, GPL-3.0-or-later.
import sys, re
dic, aff, enc_override = sys.argv[1], sys.argv[2], (sys.argv[3] if len(sys.argv)>3 else None)
def rd(p, enc): return open(p, encoding=enc, errors='replace').read().splitlines()
enc='utf-8'
for line in open(aff,'rb').read().decode('latin-1').splitlines():
    if line.startswith('SET '): enc=line.split()[1].lower().replace('iso8859','iso8859-').replace('--','-'); break
enc = enc_override or enc
flagtype='char'; needaffix=None; forbidden=None; onlycomp=None
rules={}  # flag -> (kind, cross, [ (strip, add, addflags, cond_re) ])
lines=rd(aff,enc)
def parse_flags(s):
    if not s: return []
    if flagtype=='long': return [s[i:i+2] for i in range(0,len(s),2)]
    if flagtype=='num': return [x for x in s.split(',') if x]
    return list(s)
i=0
for ln in lines:
    t=ln.split()
    if not t: continue
    if t[0]=='FLAG': flagtype=t[1].lower()
    elif t[0]=='NEEDAFFIX': needaffix=t[1]
    elif t[0]=='FORBIDDENWORD': forbidden=t[1]
    elif t[0]=='ONLYINCOMPOUND': onlycomp=t[1]
aliases=[]
for ln in lines:
    t=ln.split()
    if len(t)>=2 and t[0]=='AF' and not t[1].isdigit() or (len(t)>=2 and t[0]=='AF' and aliases is not None and len(t)>2 and t[2].startswith('#')):
        aliases.append(parse_flags(t[1]))
for ln in lines:
    t=ln.split()
    if len(t)<4 or t[0] not in('SFX','PFX'): continue
    kind,flag=t[0],t[1]
    if flag not in rules:
        rules[flag]=[kind, t[2]=='Y', []]; continue
    strip=t[2] if t[2]!='0' else ''
    a=t[3]; af=[]
    if '/' in a:
        a,f=a.split('/',1); af=aliases[int(f)-1] if (aliases and f.isdigit()) else parse_flags(f)
    if a=='0': a=''
    cond=t[4] if len(t)>4 else '.'
    if af and aliases and len(af)==1 and af[0].isdigit() is False: pass
    try:
        cre=re.compile((cond+'$') if kind=='SFX' else ('^'+cond))
    except re.error: cre=re.compile('.')
    rules[flag][2].append((strip,a,af,cre))
def apply(word, flag, depth):
    r=rules.get(flag)
    if not r: return
    kind,cross,ents=r
    for strip,add,af,cre in ents:
        if kind=='SFX':
            if not cre.search(word) or (strip and not word.endswith(strip)): continue
            nw=word[:len(word)-len(strip)]+add
        else:
            if not cre.search(word) or (strip and not word.startswith(strip)): continue
            nw=add+word[len(strip):]
        yield nw, af, kind, cross
out=set()
dl=rd(dic,enc)
for ln in dl[1:]:
    ln=ln.split('\t')[0].strip()
    if not ln or ln.startswith('#'): continue
    ln=ln.split(' ')[0]
    if '/' in ln:
        w,f=ln.split('/',1); fl=aliases[int(f)-1] if (aliases and f.isdigit()) else parse_flags(f)
    else: w,fl=ln,[]
    if forbidden in fl or onlycomp in fl: continue
    if needaffix not in fl: out.add(w)
    sfx=[]; 
    for f in fl:
        for nw,af,kind,cross in apply(w,f,0):
            if needaffix not in af: out.add(nw)
            for f2 in af:
                for nw2,af2,k2,_ in apply(nw,f2,1):
                    if needaffix not in af2: out.add(nw2)
            if kind=='SFX' and cross: sfx.append((nw,af))
    for nw,af in sfx:
        for f in fl:
            r=rules.get(f)
            if r and r[0]=='PFX' and r[1]:
                for nw2,_,_,_ in apply(nw,f,1): out.add(nw2)
sys.stdout.write('\n'.join(sorted(out))+'\n')
