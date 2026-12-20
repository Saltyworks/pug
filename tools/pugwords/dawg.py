# Pug Words word list tool. Part of Pug, GPL-3.0-or-later.
# Builds a minimal word automaton and writes it as big-endian 32-bit edges.
import sys, struct
alph = sys.argv[1]; words_path = sys.argv[2]; out = sys.argv[3]
idx = {c:i for i,c in enumerate(alph)}
class N:
    __slots__=('e','f','id','key')
    def __init__(s): s.e={}; s.f=False; s.id=None; s.key=None
reg={}
def sig(n):
    return (n.f, tuple(sorted((c, id(ch)) for c,ch in n.e.items())))
def minimize(n):
    for c in list(n.e):
        ch=n.e[c]
        minimize_child(n,c)
def minimize_child(parent, c):
    ch=parent.e[c]
    k=sig(ch)
    if k in reg: parent.e[c]=reg[k]
    else: reg[k]=ch
root=N(); prev=''; stack=[root]  # stack[i] node after prefix of len i
cnt=0
for w in open(words_path, encoding='utf-8'):
    w=w.strip()
    if not w: continue
    assert w>prev, (prev,w)
    cp=0
    while cp<len(w) and cp<len(prev) and w[cp]==prev[cp]: cp+=1
    # minimize nodes deeper than cp
    for i in range(len(prev), cp, -1):
        parent=stack[i-1]; minimize_child(parent, prev[i-1])
    del stack[cp+1:]
    for i in range(cp, len(w)):
        n=N(); stack[i].e[w[i]]=n; stack.append(n)
    stack[len(w)].f=True
    prev=w; cnt+=1
for i in range(len(prev),0,-1): minimize_child(stack[i-1], prev[i-1])
# serialize: each node -> contiguous list of edges; final flag on edge = child.f
order=[]; seen={}
def assign(n):
    # iterative DFS post assignment
    st=[n]
    while st:
        x=st.pop()
        if id(x) in seen: continue
        seen[id(x)]=None; order.append(x)
        for c in sorted(x.e, key=lambda c: idx[c], reverse=True): st.append(x.e[c])
assign(root)
pos={}; p=1
for x in order:
    if x.e: pos[id(x)]=p; p+=len(x.e)
    else: pos[id(x)]=0
edges=[0]*p
for x in order:
    if not x.e: continue
    base=pos[id(x)]; cs=sorted(x.e, key=lambda c: idx[c])
    for j,c in enumerate(cs):
        ch=x.e[c]
        v=idx[c] | (64 if ch.f else 0) | (128 if j==len(cs)-1 else 0) | (pos[id(ch)]<<8)
        assert pos[id(ch)] < (1<<24)
        edges[base+j]=v
with open(out,'wb') as f:
    f.write(b'PUGW'); f.write(struct.pack('>II', cnt, p)); f.write(struct.pack('>%dI'%p, *edges))
print(out, cnt, 'words', p, 'edges', (p*4)//1024, 'KB')
