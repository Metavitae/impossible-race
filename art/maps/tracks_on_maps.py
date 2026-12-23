"""Draws each planet's REAL race track (tracks.json, read out of the engine by Dump.java) under it on the Sun maps.
usage: python art/maps/tracks_on_maps.py <folder with auren.png...> <out folder>"""
import sys,json,os
from PIL import Image,ImageDraw,ImageFilter
import numpy as np
A=os.path.dirname(os.path.abspath(__file__)); IN,OUT=sys.argv[1:3]; os.makedirs(OUT,exist_ok=True)
T={t["name"]:t for t in json.load(open(A+"/tracks.json"))}; P=json.load(open(A+"/places.json"))
# where the track goes when the space right under the planet is taken (1810 x 1022)
AT={"Escarcha":(1045,738,.78),"Roca":(1275,700),"Aro":(1325,885),"Llama":(1228,402),"Nieve":(1478,782),"Noche":(1300,461,.74),"Halo":(560,828),"Horno":(1308,802),"Corona":(1395,440),"Cristal":(1228,680),"Aceite":(425,900),"Órbita":(1160,952)}
BW,BH=224,112; Q=4   # box in map units; supersampling
def track(name,col,S,z=1):
    p=np.array(T[name]["p"]); x=p[:,0]; y=p[:,2]*0.52-p[:,1]*1.5; depth=p[:,2]+p[:,1]*3
    k=min(BW/np.ptp(x),BH/np.ptp(y))*S*Q*z; pad=int(16*S*Q)
    X=(x-x.min())*k+pad; Y=(y-y.min())*k+pad; w=0.20*k
    im=Image.new("RGBA",(int(np.ptp(x)*k)+2*pad,int(np.ptp(y)*k)+2*pad),(0,0,0,0)); d=ImageDraw.Draw(im)
    tx=np.gradient(x); tz=np.gradient(p[:,2]); L=np.hypot(tx,tz)+1e-9; nx=-tz/L; nz=tx/L*0.52
    def rib(i,j,h,c,dy=0): d.polygon([(X[i]+nx[i]*h,Y[i]+nz[i]*h+dy),(X[j]+nx[j]*h,Y[j]+nz[j]*h+dy),(X[j]-nx[j]*h,Y[j]-nz[j]*h+dy),(X[i]-nx[i]*h,Y[i]-nz[i]*h+dy)],fill=c)
    ink=(14,10,36,255); road=tuple(int(c*0.80+50) for c in col)+(255,); edge=(255,255,255)+(255,)
    n=len(x)-1; fl=p[:,3].astype(int)
    for f in sorted(set(fl)):           # lower floors first, so bridges pass over
        idx=[i for i in range(n) if fl[i]==f]; R=range(0,1)
        for i in idx: rib(i,min(i+2,n),w*0.5+2.6*S*Q,ink); rib(i,min(i+2,n),w*0.5+2.6*S*Q,ink,3.5*S*Q)
        for i in idx: rib(i,min(i+2,n),w*0.5,edge)
        for i in idx: rib(i,min(i+2,n),w*0.5-1.0*S*Q,road)
        for i in idx:
            if i//9%2==0: rib(i,min(i+1,n),0.55*S*Q,ink)
    # start line: a small chequered strip
    for a in range(4):
        for b in range(2):
            u0=-w/2+w/4*a; c=(255,255,255,255) if (a+b)%2 else ink; i=3+b*4
            q=[(X[i]+nx[i]*u0,Y[i]+nz[i]*u0),(X[i+4]+nx[i+4]*u0,Y[i+4]+nz[i+4]*u0),(X[i+4]+nx[i+4]*(u0+w/4),Y[i+4]+nz[i+4]*(u0+w/4)),(X[i]+nx[i]*(u0+w/4),Y[i]+nz[i]*(u0+w/4))]; d.polygon(q,fill=c)
    return im.resize((im.width//Q,im.height//Q),Image.LANCZOS)
for k,m in P.items():
    f=f"{IN}/{k}.png"
    im=Image.open(f).convert("RGB"); S=im.width/1810; a=np.asarray(im)
    for nm,(x,y,r) in zip(m["names"],m["planets"]):
        yy,xx=np.mgrid[int((y-r*.6)*S):int((y+r*.6)*S),int((x-r*.6)*S):int((x+r*.6)*S)]; c=a[yy,xx].reshape(-1,3).astype(float)
        c=c[c.sum(1)>np.percentile(c.sum(1),45)].mean(0); c=c/c.max()*235           # the planet's own colour, bright
        cx,cy,z=(tuple(AT.get(nm,(x,y+r+30+BH/2)))+(1,))[:3]; t=track(nm,c,S,z); at=(int(cx*S-t.width/2),int(cy*S-t.height/2))
        sh=Image.new("RGBA",t.size,(6,4,24,255)); sh.putalpha(t.getchannel("A").filter(ImageFilter.GaussianBlur(9*S)).point(lambda v:int(v*.7)))
        im.paste(sh,(at[0],at[1]+int(6*S)),sh); im.paste(t,at,t)
    im.save(f"{OUT}/{k}.png")
