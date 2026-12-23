"""A small copy of the game's cartoon drawing (two-step light, painted panels, ink outline) for pictures on the laptop."""
import numpy as np, os
from PIL import Image
R=os.path.expanduser("~/ImpossibleRace"); LV=np.array([-.35,.85,.40]); LV/=np.linalg.norm(LV)
def rot(ax,deg):
    a=np.array(ax,float); a/=np.linalg.norm(a); t=np.radians(deg); K=np.array([[0,-a[2],a[1]],[a[2],0,-a[0]],[-a[1],a[0],0]]); return np.eye(3)+np.sin(t)*K+(1-np.cos(t))*K@K
class Canvas:
    def __init__(s,w,h,eye,at,fov,bg=(28,34,66),ss=2):
        s.W,s.H,s.ss=w*ss,h*ss,ss; s.c=np.tile(np.array(bg,float)/255,(s.H,s.W,1)); s.z=np.full((s.H,s.W),1e9)
        g=np.linspace(1.25,.75,s.H)[:,None,None]; s.c*=g; e,a=np.array(eye,float),np.array(at,float); f=(a-e)/np.linalg.norm(a-e); r=np.cross(f,[0,1,0]); r/=np.linalg.norm(r); u=np.cross(r,f); s.V=np.array([r,u,-f]); s.e=e; s.k=s.H/2/np.tan(np.radians(fov)/2); s.tex={}
    def pr(s,p): q=(p-s.e)@s.V.T; d=-q[...,2]; return np.stack([s.W/2+q[...,0]/d*s.k,s.H/2-q[...,1]/d*s.k,d],-1)
    def fill(s,P,shade,back=False,push=0.):
        """P (m,3,3) in the world; shade(i, weights) -> colours."""
        S=s.pr(P)
        for i,q in enumerate(S):
            ar=(q[1,0]-q[0,0])*(q[2,1]-q[0,1])-(q[2,0]-q[0,0])*(q[1,1]-q[0,1])
            if abs(ar)<1e-6 or (ar>0)!=back: continue            # y runs down: a face towards us turns the negative way
            x0,x1=int(max(0,np.floor(q[:,0].min()))),int(min(s.W-1,np.ceil(q[:,0].max()))); y0,y1=int(max(0,np.floor(q[:,1].min()))),int(min(s.H-1,np.ceil(q[:,1].max())))
            if x1<x0 or y1<y0: continue
            X,Y=np.meshgrid(np.arange(x0,x1+1)+.5,np.arange(y0,y1+1)+.5); w1=((X-q[0,0])*(q[2,1]-q[0,1])-(q[2,0]-q[0,0])*(Y-q[0,1]))/ar; w2=((q[1,0]-q[0,0])*(Y-q[0,1])-(X-q[0,0])*(q[1,1]-q[0,1]))/ar; w0=1-w1-w2
            m=(w0>=-1e-4)&(w1>=-1e-4)&(w2>=-1e-4)
            if not m.any(): continue
            iz=np.array([w0[m],w1[m],w2[m]])/q[:,2][:,None]; d=1/iz.sum(0); w=iz*d; yy,xx=np.where(m); yy+=y0; xx+=x0; b=d+push<s.z[yy,xx]
            if not b.any(): continue
            s.z[yy[b],xx[b]]=d[b]+push; s.c[yy[b],xx[b]]=shade(i,w[:,b].T)
    def ink(s,P,M,t,px=2.6):
        """The outline: every corner pushed out on the screen, seen from behind."""
        q=np.round(P.reshape(-1,3)*40000).astype(int); _,inv=np.unique(q,axis=0,return_inverse=True); inv=inv.ravel(); n=np.cross(P[:,1]-P[:,0],P[:,2]-P[:,0]); n/=np.maximum(np.linalg.norm(n,axis=1,keepdims=True),1e-12); n=np.repeat(n,3,0)
        N=np.zeros((inv.max()+1,3)); np.add.at(N,inv,n); N=N[inv]; N/=np.maximum(np.linalg.norm(N,axis=1,keepdims=True),1e-9); W=P.reshape(-1,3)@M.T+t; n=N@M.T; d=-((W-s.e)@s.V.T)[:,2]; W=W+n*(px*s.ss*d/s.k)[:,None]; s.fill(W.reshape(-1,3,3),lambda i,w:np.array([.085,.07,.13]),back=True)
    def lit(s,n): d=float(n@LV); x=np.clip((d-.10)/.06,0,1); return x*x*(3-2*x)
    def ship(s,key,T,M=np.eye(3),t=(0,0,0),scorch=0.,ink=True):
        if len(T)==0: return
        if key not in s.tex: hw=[float(v) for v in open(f"{R}/app/src/main/assets/ships/{key}.txt").read().split()]; s.tex[key]=(np.asarray(Image.open(f"{R}/app/src/main/assets/ships/{key}.webp").convert("RGB"),float)/255,hw)
        A,(hh,ww)=s.tex[key]; P=T[...,:3]; t=np.array(t,float); W=P@M.T+t; g=np.cross(P[:,1]-P[:,0],P[:,2]-P[:,0]); g/=np.maximum(np.linalg.norm(g,axis=1,keepdims=True),1e-12)
        fl=(g*T[:,0,3:6]).sum(1)<0; W[fl]=W[fl][:,::-1]; P=P.copy(); P[fl]=P[fl][:,::-1]; g[fl]*=-1
        if ink: s.ink(P,M,t)
        nw=g@M.T; o=T[:,0,6:9]
        def shade(i,w):
            p=w@P[i]; X=np.clip(.5+p[:,0]/.076,.004,.996); Y=np.clip(.5-(p[:,1]-.006)/hh,.01,.99); Z=np.clip(.5+p[:,2]/ww,.006,.994); v=o[i]/np.linalg.norm(o[i]); a=[v[1]*1.3,-v[1],abs(v[2]),-v[0]*1.05]; k=int(np.argmax(a))
            U,V=((X,Z*.3594),(X,.3594+(1-Z)*.3594),(X*.625,.71875+Y*.28125),(.625+Z*.375,.71875+Y*.28125))[k]; c=A[np.clip(V*1024,0,1023).astype(int),np.clip(U*1024,0,1023).astype(int)]
            c=c*(np.array([.74,.70,.82])*(1-s.lit(nw[i]))+1.06*s.lit(nw[i]))
            if scorch>0:                                         # burnt patches, hard-edged like the drawings
                h=np.sin(p[:,0]*560+2.1*np.sin(p[:,2]*420))*np.sin(p[:,2]*610+1.7*np.sin(p[:,0]*380+1))+.35*np.sin(p[:,0]*1500)*np.sin(p[:,2]*1400); c=np.where((h>1-scorch)[:,None],c*.26+.03,np.where((h>.86-scorch)[:,None],c*.62,c))
            return np.clip(c,0,1)
        s.fill(W,shade)
    def toy(s,toy,M=np.eye(3),t=(0,0,0),ink=True):
        if not toy.t: return
        P=np.array([q[0] for q in toy.t]); t=np.array(t,float); g=np.cross(P[:,1]-P[:,0],P[:,2]-P[:,0]); g/=np.maximum(np.linalg.norm(g,axis=1,keepdims=True),1e-12)
        if ink: s.ink(P,M,t,2.0)
        nw=g@M.T; S=np.array([.56,.50,.68])
        def shade(i,w): l=s.lit(nw[i]); c=toy.t[i][1]; q=toy.t[i][2]; return np.clip(c*((S*(1-l)+l)*(1-q)+q),0,1)
        s.fill(P@M.T+t,shade)
    def out(s): a=(np.clip(s.c,0,1)*255).astype(np.uint8); return Image.fromarray(a).resize((s.W//s.ss,s.H//s.ss),Image.LANCZOS)
