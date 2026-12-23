"""Makes assets/ships/<key>.wreck (the ship cut into its own pieces + the bought parts, levels 1-3) and assets/parts/<part><level>.webp (the marketplace pictures).
Founder, Dec 23 2026: the damage must be seen growing on the ships, and the bought upgrades must show and break off too.
Layout (little endian): int pieces; each: byte kind (0 nose 1 body 2 wing/engine that goes with the wing 3 engine that can go 4 other), byte side, 3 floats middle,
int n triangles painted, per corner 3 shorts place (x 1.5e-6), 3 bytes normal, 3 bytes facing; then toy. toy = int n, per triangle 9 shorts, 3 bytes colour, 1 byte glow.
Then 4 parts x 3 levels: byte count; each: byte flags (1 goes with the wing, 2 goes with the engine), 3 floats middle, toy."""
import sys,struct,os; sys.path.insert(0,os.path.dirname(os.path.abspath(__file__)))
from wreck_pieces import *; Q=1.5e-6
from multiprocessing import Pool
Toy.tube.__defaults__=(0.,8,True,True); Toy.dome.__defaults__=(0.,1,8)   # fewer sides than the pictures: these are small and there are six ships
def sh(p): v=np.round(np.asarray(p)/Q); assert np.abs(v).max()<32768,v; return v.astype('<i2')
def toyb(t):
    o=[struct.pack('<i',len(t.t))]
    for p,c,g in t.t: o.append(sh(p).tobytes()+bytes(int(round(min(1,max(0,x))*255)) for x in (*c,g)))
    return b''.join(o)
WZ=dict(daybreak=.0108,icicle=.0062,anvil=.0078,twinspark=.0092,nightjar=.0165,salamandra=.0165); EX=dict(daybreak=-.0155,anvil=-.0065,twinspark=-.0285,salamandra=-.0200)
def one(n):
    o=[]; pcs=cut(n); has={p[0] for p in pcs}; o.append(struct.pack('<i',len(pcs))); npt=0
    for name,tr,toy in pcs:
        kind={'nose':0,'body':1,'wingL':2,'wingR':4,'engine':4}.get(name); 
        if name=='engineL': kind=2 if 'wingL' not in has else 4
        if name=='engineR': kind=3 if 'wingL' in has else 4
        mid=(tr[...,:3].reshape(-1,3).max(0)+tr[...,:3].reshape(-1,3).min(0))/2; side=int(np.sign(mid[2])) if abs(mid[2])>.002 else 0; npt+=len(tr)
        o.append(struct.pack('<bb3fi',kind,side,*mid,len(tr))); f=tr.reshape(-1,9)
        u=lambda v:np.round(v/np.maximum(np.linalg.norm(v,axis=1,keepdims=True),1e-9)*127).astype(np.int8)
        a=np.zeros(len(f),dtype=[('p','<i2',3),('n','i1',3),('k','i1',3)]); a['p']=sh(f[:,:3]); a['n']=u(f[:,3:6]); a['k']=u(f[:,6:9]); o.append(a.tobytes()); o.append(toyb(toy))
    nk=0
    for p in range(4):
        for lv in (1,2,3):
            K=kit(n,p,lv); o.append(struct.pack('<b',len(K)))
            for t,mid in K:
                fl=(1 if mid[2]>WZ[n]-.001 else 0)|(2 if n in EX and mid[2]<-.0015 and mid[0]<EX[n]-.002 and p==0 else 0); o.append(struct.pack('<b3f',fl,*mid)); o.append(toyb(t)); nk+=len(t.t) if lv==3 else 0
    b=b''.join(o); open(f"{R}/app/src/main/assets/ships/{KEYS[n]}.wreck",'wb').write(b); return n,KEYS[n],len(b)//1024,'KB; painted tris',npt,'kit tris at level 3',nk,'pieces',[(p[0],len(p[1]),len(p[2].t)) for p in pcs]
if __name__=="__main__":
    with Pool(3) as q:
        for r in q.imap(one,KEYS): print(*r,flush=True)
