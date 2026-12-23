"""assets/parts/<part><level>.webp: the marketplace's pictures of the parts (part 0..3, level 1..3), see-through background. Same layout as the sheet the founder approved Dec 23 2026."""
import sys,os; sys.path.insert(0,os.path.dirname(os.path.abspath(__file__)))
from wreck_pieces import *; from wreck_draw import *; from multiprocessing import Pool
def one(a):
    p,lv=a; c=Canvas(300,225,(0,.35,3.2),(0,0,0),33,ss=3); K=[t for t,mid in kit('daybreak',p,lv) if mid[2]>=-.0005]; view=rot((1,0,0),18)
    if p==2: G=Toy(); [G.add(k) for k in K]; K=[G]
    T={0:[rot((0,1,0),215),rot((0,1,0),-35)@rot((0,0,1),12)],1:[rot((0,1,0),-20)@rot((1,0,0),62),rot((0,1,0),-25)@rot((1,0,0),10),rot((0,1,0),-32)@rot((0,0,1),8)],2:[rot((0,1,0),-32)],3:[np.eye(3),np.eye(3),rot((0,1,0),-62)]}[p]
    S=[[(0,0,1.8)]]*3 if p==2 else [[(0,0,1.25)],[(-.52,.02,1.10),(.52,0,1.15)],[(-.52,.02,1.25),(.55,0,1.20)]] if p==0 else [[(0,0,1.25)],[(-.46,.10,1.05),(.55,-.18,.95)],[(-.62,.16,.95),(.12,-.30,.80),(.72,.22,.85)]]
    for i,t in enumerate(K[:len(S[lv-1])]):
        P=np.concatenate([q[0] for q in t.t]); mid=(P.max(0)+P.min(0))/2; M=view@T[i]; W=(P-mid)@M.T; x,y,z=S[lv-1][i]; s=z/max(np.ptp(W[:,0]),np.ptp(W[:,1])*1.15); b=Toy(); b.t=[((q-mid)*s,col,g) for q,col,g in t.t]; c.toy(b,M,np.array([x,y,0.]))
    al=(c.z<1e8).astype(float)[...,None]; im=np.concatenate([np.clip(c.c,0,1)*al,al],2).reshape(225,3,300,3,4).mean((1,3)); im[...,:3]/=np.maximum(im[...,3:],1e-6)
    d=f"{R}/app/src/main/assets/parts"; os.makedirs(d,exist_ok=True); Image.fromarray((np.clip(im,0,1)*255).astype(np.uint8),"RGBA").save(f"{d}/{p}{lv}.webp",quality=88)
if __name__=="__main__":
    with Pool(3) as q: q.map(one,[(p,l) for p in range(4) for l in (1,2,3)])
    S=Image.new("RGB",(900,900),(28,34,66)); [S.paste(i,(300*(l-1),225*p),i) for p in range(4) for l in (1,2,3) for i in [Image.open(f"{R}/app/src/main/assets/parts/{p}{l}.webp")]]; S.save("/tmp/claude-1000/s/310925614755/scratchpad/parts.jpg")
