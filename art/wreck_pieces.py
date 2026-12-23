"""Six Suns GP: the six ships cut into their own pieces, with torn metal where they break, and the bought upgrades bolted on.
Everything in the game's own ship space (nose +x, 0.076 long, y up)."""
import sys, os, numpy as np
R=os.path.expanduser("~/ImpossibleRace"); sys.path.insert(0,R+"/art")
KEYS=dict(daybreak="ship",icicle="rival0",anvil="rival1",twinspark="rival2",nightjar="rival3",salamandra="rival4")
def load(key):
    a=np.fromfile(f"{R}/app/src/main/assets/ships/{key}.mesh","<f4").reshape(-1,3,9).astype(float); return a
def clip(tris,n,d):
    """Keep the side where n.p >= d. tris (m,3,9). Returns kept triangles and the cut's edge segments."""
    n=np.array(n,float); out=[]; seg=[]
    for t in tris:
        s=t[:,:3]@n-d; k=s>=0
        if k.all(): out.append(t); continue
        if not k.any(): continue
        poly=[]; cut=[]
        for i in range(3):
            j=(i+1)%3
            if k[i]: poly.append(t[i])
            if k[i]!=k[j]: u=s[i]/(s[i]-s[j]); v=t[i]+(t[j]-t[i])*u; poly.append(v); cut.append(v[:3])
        for i in range(1,len(poly)-1): out.append(np.array([poly[0],poly[i],poly[i+1]]))
        if len(cut)==2: seg.append(cut)
    return np.array(out).reshape(-1,3,9),seg
DARK=(44,40,54); HOT=(255,120,30); STEEL=(150,158,172); PALE=(206,214,226)
class Toy:
    def __init__(s): s.t=[]                       # (3 corners, colour, glow)
    def tri(s,a,b,c,col,glow=0.,ref=None):
        p=np.array([a,b,c],float); m=np.cross(p[1]-p[0],p[2]-p[0])
        if np.linalg.norm(m)<1e-12: return
        if ref is not None and m@(p.mean(0)-np.array(ref,float))<0: p=p[::-1]
        s.t.append((p,np.array(col,float)/255,glow))
    def poly(s,p,col,glow=0.,ref=None):
        for i in range(1,len(p)-1): s.tri(p[0],p[i],p[i+1],col,glow,ref)
    def loft(s,rings,col,glow=0.,first=True,last=True):
        rings=[np.array(r,float) for r in rings]
        for a,b in zip(rings,rings[1:]):
            c=(a.mean(0)+b.mean(0))/2
            for i in range(len(a)): j=(i+1)%len(a); s.poly([a[i],a[j],b[j],b[i]],col,glow,c)
        if first: s.poly(rings[0],col,glow,rings[1].mean(0))
        if last: s.poly(rings[-1],col,glow,rings[-2].mean(0))
    def tube(s,prof,y,z,col,glow=0.,N=12,first=True,last=True):
        """Round, along x, from (x, radius) steps."""
        s.loft([[[x,y+r*np.cos(2*np.pi*(i+.5)/N),z+r*np.sin(2*np.pi*(i+.5)/N)] for i in range(N)] for x,r in prof],col,glow,first,last)
    def blade(s,pts,t,col,glow=0.):
        """A flat plate from its corners (3D, in order), t thick."""
        p=np.array(pts,float); n=np.cross(p[1]-p[0],p[2]-p[0]); n/=np.linalg.norm(n); s.loft([p-n*t/2,p+n*t/2],col,glow)
    def dome(s,x,y,z,r,col,glow=0.,up=1,N=12):
        s.loft([[[x+r*np.cos(e)*np.cos(a),y+up*r*np.sin(e),z+r*np.cos(e)*np.sin(a)] for a in np.linspace(0,2*np.pi,N,endpoint=False)] for e in (0,.5,1.0,1.45)],col,glow)
    def add(s,o): s.t+=o.t; return s
def loops(seg):
    """The cut's edges gathered into separate outlines (corners in order)."""
    ids={}; pts=[]; adj={}
    def at(p):
        k=tuple(np.round(p*20000).astype(int))
        for dx in (0,1,-1):
            for dy in (0,1,-1):
                for dz in (0,1,-1):
                    q=(k[0]+dx,k[1]+dy,k[2]+dz)
                    if q in ids: return ids[q]
        ids[k]=len(pts); pts.append(p); return ids[k]
    for a,b in seg:
        i,j=at(a),at(b)
        if i!=j: adj.setdefault(i,set()).add(j); adj.setdefault(j,set()).add(i)
    seen=set(); out=[]
    for i in adj:
        if i in seen: continue
        st=[i]; g=[]
        while st:
            v=st.pop()
            if v in seen: continue
            seen.add(v); g.append(v); st+=adj[v]
        out.append(np.array([pts[v] for v in g]))
    return out
def torn(toy,seg,n,seed):
    """The open wound: dark inside, a hot rim, and jagged strips of metal sticking out."""
    rng=np.random.RandomState(seed); out=-np.array(n,float); a=np.cross(out,[0,1,0]); a=a/np.linalg.norm(a) if np.linalg.norm(a)>.1 else np.array([1.,0,0]); b=np.cross(out,a)
    for P in loops(seg) if seg else []:
        c=(P.max(0)+P.min(0))/2; size=np.linalg.norm(P-c,axis=1).max()
        if len(P)<3 or size<.0008: continue
        q=P-c; w=np.abs(q@a).max()+1e-9; h=np.abs(q@b).max()+1e-9
        if min(w,h)<.0002: continue
        P=P[np.argsort(np.arctan2(q@b/h,q@a/w))]; keep=[0]
        for i in range(1,len(P)):
            if np.linalg.norm(P[i]-P[keep[-1]])>size*.07: keep.append(i)
        P=P[keep]; k=len(P)
        if k<3: continue
        r=min(.0010,.4*min(w,h)); q=P-c; inner=c+q*np.maximum(.35,1-r/np.maximum(np.linalg.norm(q,axis=1,keepdims=True),1e-9)); back=c-out*min(w,h,.003)*.5
        for i in range(k): j=(i+1)%k; toy.poly([P[i],P[j],inner[j],inner[i]],HOT,1.,c-out); toy.poly([inner[i],inner[j],back],DARK,0.,c-out)
        for _ in range(int(min(6,2+size/.003))):               # bent strips of metal
            i=rng.randint(k); m=P[i]*.8+c*.2; l=np.clip(size*.55,.0008,.0045)*rng.uniform(.5,1.); side=np.cross(out,m-c); side=side/max(np.linalg.norm(side),1e-9)*min(size*.13,.0011)
            tip=m+out*l+(rng.rand(3)-.5)*l*.7; mm=(m+tip)/2+(rng.rand(3)-.5)*l*.3; th=(c-m)/max(np.linalg.norm(c-m),1e-9)*.0003; toy.loft([[m-side,m+side,m+side+th,m-side+th],[mm-side*.8,mm+side*.8,mm+side*.8+th,mm-side*.8+th],[tip-side*.15,tip+side*.15,tip+side*.15+th,tip-side*.15+th]],STEEL)
def cut(name):
    """name -> list of (piece name, painted triangles, Toy of torn metal)."""
    T=load(KEYS[name]); X=T[...,0]; Z=T[...,2]; pcs=[]; body=T; cy=lambda t:t[...,:3].reshape(-1,3).mean(0)
    # planes in ship space per ship: nose cut x, wing cut |z|, engine cut x, twist of each plane (so no two look alike)
    N={'daybreak':(.017,.0108,-.0155),'icicle':(.013,.0062,-.0262),'anvil':(.0150,.0078,-.0160),'twinspark':(.016,.0092,-.0285),'nightjar':(.012,.0165,-.022),'salamandra':(.0125,.0165,-.0200)}[name]
    xn,zw,xe=N; k=0
    def part(tr,planes):
        toy=Toy(); nonlocal k; pl=[(np.array(n,float)/np.linalg.norm(n),d/np.linalg.norm(n)) for n,d in planes]
        for i,(n,d) in enumerate(pl):
            tr,seg=clip(tr,n,d); k+=1; seg=[g for g in seg if all((np.array(g)@m>=e-1e-6).all() for j,(m,e) in enumerate(pl) if j>i)]; torn(toy,seg,n,k*7+len(name))
        return tr,toy
    nose=(1,.10,.18); rear=(-1,.12,.10)
    if name=='nightjar':                                   # cockpit pod, two long engines, the bird plank with its fin
        zc=.0095; side=lambda s,d:((0,0,s*1.),d)
        pcs.append(("nose",)+part(T,[((1,.05,.10),.0145),side(1,-zc),side(-1,-zc)]))
        for s_,l in((1,"engineL"),(-1,"engineR")): pcs.append((l,)+part(T,[((.10,.04*s_,s_),zw)]))
        body=[(-np.array((.10,.04,1.)),-zw),(-np.array((.10,-.04,-1.)),-zw)]
        t,toy=part(T,body+[(-np.array((1,.05,.10)),-.0145)]); pcs.append(("body",t,toy)); return pcs
    pcs.append(("nose",)+part(T,[(nose,xn)]))
    w=lambda s:(.12,.05*s,s*1.)
    if name=='anvil':                                      # its wings sit in front of the engines
        T2,_=clip(T,(1,0,0),-.0065); f=((1,0,0),-.0065); [pcs.append((l,)+part(T,[(w(s_),zw),f])) for s_,l in((1,"wingL"),(-1,"wingR"))]
        r=((-1,0,0),.0065); [pcs.append((l,)+part(T,[r,((0,.02,s_),.0035)])) for s_,l in((1,"engineL"),(-1,"engineR"))]
        pcs.append(("body",)+part(T,[(-np.array(nose),-xn),(-np.array(w(1)),-zw),(-np.array(w(-1)),-zw),f])); return pcs
    pcs.append(("wingL",)+part(T,[(w(1),zw)])); pcs.append(("wingR",)+part(T,[(w(-1),zw)]))
    mid=[(-np.array(nose),-xn),(-np.array(w(1)),-zw),(-np.array(w(-1)),-zw)]
    if name in('icicle',): pcs.append(("engine",)+part(T,[(rear,-xe),(-np.array(w(1)),-zw*1.0),(-np.array(w(-1)),-zw*1.0)]) )
    elif name in('nightjar',): pass
    else:
        for s,l in((1,"engineL"),(-1,"engineR")): pcs.append((l,)+part(T,[(rear,-xe),(-np.array(w(s)),-zw),((0,.02,s),0.0)]))
    pcs.append(("body",)+part(T,mid+([(-np.array(rear),xe)] if name!='nightjar' else [])))
    return pcs

NOZ=dict(ship=[(-.0371,.0021,.0080,.0029)],rival0=[(-.0371,.0044,0,.0040)],rival1=[(-.0369,.0027,.0104,.0046)],rival2=[(-.0373,-.0001,.0037,.0022)],rival3=[(-.0371,-.0016,.0225,.0026)],rival4=[(-.0325,.0019,0,.0016),(-.0325,.0019,.0186,.0016)])
ORG=(255,122,24); GRN=(60,214,110); RED=(240,40,48); BLU=(40,160,255); LBL=(170,225,255); GUN=(84,90,106)
def surf(T,x,z,top=True):
    """How high (or low) the ship's skin is at (x, z); None = no ship there."""
    P=T[...,:3]; a,b,c=P[:,0],P[:,1],P[:,2]; d=(b[:,2]-c[:,2])*(a[:,0]-c[:,0])+(c[:,0]-b[:,0])*(a[:,2]-c[:,2]); ok=np.abs(d)>1e-12; d=np.where(ok,d,1)
    u=((b[:,2]-c[:,2])*(x-c[:,0])+(c[:,0]-b[:,0])*(z-c[:,2]))/d; v=((c[:,2]-a[:,2])*(x-c[:,0])+(a[:,0]-c[:,0])*(z-c[:,2]))/d; m=ok&(u>=0)&(v>=0)&(u+v<=1)
    if not m.any(): return None
    y=u*a[:,1]+v*b[:,1]+(1-u-v)*c[:,1]; return y[m].max() if top else y[m].min()
def kit(name,part,lv):
    """The bought part (0 engine, 1 steering, 2 weapons, 3 shield) at level 1..3: a list of loose pieces [(Toy, middle)], both sides."""
    if lv<1: return []
    key=KEYS[name]; T=load(key); half=np.abs(T[...,2]).max(); out=[]
    def put(f,sides=(1,-1)):
        for s in sides: t=Toy(); f(t,s); (t.t and out.append((t,np.mean([q[0].mean(0) for q in t.t],0))))
    span=lambda z,: [x for x in np.arange(-.036,.036,.001) if surf(T,x,z) is not None]
    zc={'ship':.0165,'rival0':.0095,'rival1':.0125,'rival2':.0170,'rival3':.0125,'rival4':.0225}[key]; xs=span(zc); wx=(min(xs)+max(xs))/2; g=1+.16*(lv-1)
    if part==0:
        for x,y,z,r in NOZ[key]:
            def bell(t,s,x=x,y=y,z=z,r=r):                    # a longer, wider nozzle with a glowing lip
                a=r*1.35; L=.0032+.0014*lv; t.tube([(x+.0012,a),(x-.0010,a*1.12),(x-.0011,a*.95),(x-L,a*(1.05+.12*lv))],y,s*z,PALE); t.tube([(x-L,a*(1.05+.12*lv)),(x-L-.0008,a*(1.05+.12*lv))],y,s*z,ORG,.6)
                t.tube([(x-L-.0009,a*(.80+.10*lv)),(x-L-.0010,a*(.5))],y,s*z,(255,226,120),1.)
                for i in range(lv*2 if lv>1 else 0): e=2*np.pi*i/(lv*2)+.5; c,q=np.cos(e),np.sin(e); t.blade([[x+.001,y+c*a*1.05,s*z+q*a*1.05],[x-L,y+c*a*(1.0+.12*lv),s*z+q*a*(1.0+.12*lv)],[x-L-.0014,y+c*a*(1.5+.2*lv),s*z+q*a*(1.5+.2*lv)],[x-.0022,y+c*a*1.35,s*z+q*a*1.35]],.0005,ORG)
            put(bell,(1,-1) if z else (1,))
        if lv>=2:
            def pod(t,s):                                     # rocket boosters on the back
                z={'ship':.0030,'rival0':.0062,'rival1':.0040,'rival2':.0042,'rival3':.0085,'rival4':.0085}[key]; x={'rival2':-.0135,'rival3':-.012,'rival0':-.0235,'rival4':-.018}.get(key,-.0225); h=surf(T,x,s*z); h=.012 if h is None else h; r=.0016*g; y=h+r*.75
                t.tube([(x+.0088,.0002),(x+.0066,r*.75),(x+.0040,r),(x-.0055,r)],y,s*z,PALE); t.tube([(x+.0030,r*1.12),(x+.0014,r*1.12)],y,s*z,ORG); t.tube([(x-.0055,r*.7),(x-.0085,r*1.05)],y,s*z,GUN); t.tube([(x-.0086,r*.8),(x-.0087,r*.3)],y,s*z,(255,200,80),1.)
            put(pod)
    if part==1:
        def canard(t,s):                                      # little wings by the nose
            x={'rival3':.0165,'rival0':.012,'rival4':.0105,'rival1':.0170}.get(key,.0135); zz=[z for z in np.arange(0,.03,.0004) if surf(T,x,s*z) is not None]; z0=max(zz)-.0008 if zz else .004
            if key=='rival3': z0=.0068
            hh=surf(T,x,s*(z0-.0002)); y=(.006 if hh is None else hh)-.0006; L=.0052*g+.0008*lv; t.blade([[x+.0034,y,s*z0],[x-.0026,y+.0030,s*(z0+L)],[x-.0052,y+.0032,s*(z0+L)],[x-.0036,y,s*z0]],.0007,PALE); t.blade([[x-.0022,y+.0029,s*(z0+L*.93)],[x-.0030,y+.0037,s*(z0+L*1.16)],[x-.0060,y+.0038,s*(z0+L*1.16)],[x-.0053,y+.0030,s*(z0+L*.93)]],.0009,GRN,.25)
        put(canard)
        if lv>=2:
            def keel(t,s):                                    # fins under the tail
                z=zc*.55 if key!='rival3' else .0225; x=-.020; h=surf(T,x,s*z,False); h=0. if h is None else h; L=.0052*g; t.blade([[x+.0055,h+.0008,s*z],[x-.0030,h-L,s*(z+.0022)],[x-.0068,h-L,s*(z+.0022)],[x-.0055,h+.0008,s*z]],.0007,PALE); t.blade([[x-.0018,h-L*.86,s*(z+.0019)],[x-.0036,h-L*1.15,s*(z+.0026)],[x-.0074,h-L*1.15,s*(z+.0026)],[x-.0066,h-L*.86,s*(z+.0019)]],.0009,GRN,.25)
            put(keel)
        if lv>=3:
            def jet(t,s):                                     # side jets at the wing tips
                z=half-.0012; q=[x for x in np.arange(-.036,.036,.0008) if surf(T,x,s*z) is not None]; x=np.mean(q) if q else -.02; h=surf(T,x,s*z); y=.006 if h is None else (h if key!='rival2' else .004); z=half+.0006; t.tube([(x+.0050,.0003),(x+.0032,.0013),(x-.0030,.0013),(x-.0046,.0017)],y,s*z,GUN); t.tube([(x+.0018,.0016),(x+.0002,.0016)],y,s*z,GRN,.35); t.tube([(x-.0047,.0013),(x-.0048,.0004)],y,s*z,(190,255,190),1.)
            put(jet)
    if part==2:
        def gun(t,s,dz=0.):                                   # cannons under the wings
            z=zc+dz; h=surf(T,wx,s*z,False); h=0. if h is None else h; r=.00105*g; y=h-r*1.7; x=wx; t.loft([[[x+.0030,h+.0003,s*z-.0005],[x+.0030,h+.0003,s*z+.0005],[x-.0030,h+.0003,s*z+.0005],[x-.0030,h+.0003,s*z-.0005]],[[x+.0020,y,s*z-.0005],[x+.0020,y,s*z+.0005],[x-.0020,y,s*z+.0005],[x-.0020,y,s*z-.0005]]],GUN)
            t.tube([(x-.0060,r*.8),(x-.0048,r*1.25),(x+.0022,r*1.25)],y,s*z,GUN); t.tube([(x+.0022,r*.72),(x+.0105+.0012*lv,r*.72)],y,s*z,PALE); t.tube([(x+.0100+.0012*lv,r*1.15),(x+.0128+.0012*lv,r*1.15)],y,s*z,RED,.15); t.tube([(x+.01281+.0012*lv,r*.7),(x+.0129+.0012*lv,r*.2)],y,s*z,(20,18,26))
        put(gun if lv==1 else lambda t,s: gun(t,s,.0018))
        if lv>=2: put(lambda t,s: gun(t,s,-.0018))
        if lv>=3:
            def rack(t,s):                                    # a rocket rack on each wing
                z=zc; h=surf(T,wx-.002,s*z); h=.006 if h is None else h; x=wx-.002; w=.0026; t.loft([[[x+.0036,h-.0004,s*z-w],[x+.0036,h-.0004,s*z+w],[x+.0036,h+.0030,s*z+w],[x+.0036,h+.0030,s*z-w]],[[x-.0046,h-.0004,s*z-w],[x-.0046,h-.0004,s*z+w],[x-.0046,h+.0022,s*z+w],[x-.0046,h+.0022,s*z-w]]],GUN)
                for d in(-1,0,1): t.tube([(x+.0034,.00075),(x+.0050,.00075)],h+.0014,s*z+d*.0016,PALE); t.tube([(x+.0050,.00075),(x+.0068,.0001)],h+.0014,s*z+d*.0016,RED)
            put(rack)
    if part==3:
        def emit(x,z,r):
            def f(t,s): h=surf(T,x,s*z); h=.006 if h is None else h; t.tube([(0,0)],0,0,BLU) if 0 else None; t.loft([[[x+q*np.cos(a),y,s*z+q*np.sin(a)] for a in np.linspace(0,2*np.pi,12,endpoint=False)] for q,y in((r*1.5,h-.0006),(r*1.35,h+.0008),(r*1.0,h+.0010))],PALE); t.dome(x,h+.0009,s*z,r,BLU,.45); t.dome(x,h+.0009+r*.55,s*z,r*.55,LBL,1.)
            return f
        bx={'ship':-.012,'rival0':-.004,'rival1':-.003,'rival2':-.010,'rival3':-.008,'rival4':-.013}[key]; put(emit(bx,0,.0021*g),(1,))
        if lv>=2: put(emit(wx-.001 if key!='rival3' else -.004,zc*1.12 if key!='rival3' else .0225,.0014*g))
        if lv>=3:
            def hoop(t,s):                                    # an arch of light over the body
                x=bx-.0065 if key!='rival3' else -.0015; hz=[z for z in np.arange(0,.04,.0004) if surf(T,x,z) is not None and surf(T,x,z)>.004]; w=min(max(hz) if hz else .008,.0125); top=(surf(T,x,0) or .010)+.0075; b=.005; A=np.linspace(0,np.pi,13); pt=lambda a,k:[w*k*np.cos(a),b+(top-b)*k*np.sin(a)]
                for i in range(12):
                    q=[[x,pt(A[i+u],k)[1],pt(A[i+u],k)[0]] for u,k in((0,1.),(1,1.),(1,1.16),(0,1.16))]; t.loft([[[c[0]+.0009,c[1],c[2]] for c in q],[[c[0]-.0009,c[1],c[2]] for c in q]],LBL if i%3==1 else BLU,.8 if i%3==1 else .35)
            put(hoop,(1,))
    return out

def ball(t,x,y,z,r,col,glow=0.,N=14,M=8):
    t.loft([[[x+r*np.sin(e)*np.cos(a),y+r*np.cos(e),z+r*np.sin(e)*np.sin(a)] for a in np.linspace(0,2*np.pi,N,endpoint=False)] for e in np.linspace(.18,np.pi-.18,M)],col,glow)
SM1=(92,84,104); SM2=(140,132,150); FI=[(255,96,20),(255,160,30),(255,222,90)]
def smoke(seed,x,y,z,n=6,grow=1.,back=.030):
    """A trail of round cartoon puffs, bigger and paler as they fall behind."""
    q=np.random.RandomState(seed); t=[]
    for i in range(n): u=(i+.5)/n; o=Toy(); ball(o,x-back*u,y+.008*u+q.rand()*.002,z+(q.rand()-.5)*.004,(.0013+.0026*u)*grow,SM1 if i%2 else SM2); t.append(o)
    return t
def blast(seed,c,R):
    """A fireball: orange outside, yellow then white in the heart, dark smoke curling off the top."""
    q=np.random.RandomState(seed); out=[]; c=np.array(c,float)
    for i in range(13):
        d=q.randn(3); d/=np.linalg.norm(d); d[1]=abs(d[1])*.9+.25; o=Toy(); ball(o,*(c+d*R*q.uniform(.85,1.15)),R*q.uniform(.22,.36),SM1 if i%2 else SM2); out.append((o,1))
    for k,r,n,j in((.72,.36,18,0),(.62,.30,12,1)):
        for i in range(n): d=q.randn(3); d/=np.linalg.norm(d); o=Toy(); ball(o,*(c+d*R*k),R*r*q.uniform(.8,1.15),FI[j],.6); out.append((o,1))
    return out
def star(c,R,eye,n=9,seed=1):
    """A flat burst of light facing the eye."""
    c=np.array(c,float); f=np.array(eye,float)-c; f/=np.linalg.norm(f); a=np.cross(f,[0,1,0]); a/=np.linalg.norm(a); b=np.cross(a,f); q=np.random.RandomState(seed); out=[]
    for k,col in((1.,FI[0]),(.72,FI[2]),(.42,(255,255,245))):
        t=Toy(); q=np.random.RandomState(seed); P=[]
        for i in range(2*n): r=R*k*(q.uniform(.8,1.25) if i%2==0 else .45); e=np.pi*i/n; P.append(c+f*(.002+.0015*(1-k))+a*r*np.cos(e)+b*r*np.sin(e))
        for i in range(2*n): t.tri(c+f*(.002+.0015*(1-k)),P[i],P[(i+1)%(2*n)],col,1.,c-f)
        out.append(t)
    return out
