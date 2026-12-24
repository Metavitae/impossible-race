"""Each pilot's head cut out of its flat blue background -> assets/pilots/head_<name>.webp"""
import numpy as np, glob, os
from PIL import Image, ImageFilter
from scipy import ndimage as nd
A='/home/metavitae/ImpossibleRace/app/src/main/assets/pilots/'
sheet=Image.new('RGB',(6*200,400),(200,120,60)); i=0
for n in ['player_w','player_m','kessa','kessa_b','bram','bram_b','ilse','ilse_b','tavo','tavo_b','mira','mira_b']:
    im=Image.open(A+n+'.jpg').convert('RGB'); a=np.asarray(im).astype(int); h,w,_=a.shape
    # the background is one navy that slides slowly in brightness: compare with a smooth fit of the border colours
    ys,xs=np.mgrid[0:h,0:w]/h; near=np.zeros((h,w),bool); near[:14]=1; near[:h//3,:10]=1; near[:h//3,-10:]=1
    d0=np.abs(a-np.median(a[:14].reshape(-1,3),0)).max(2); near&=d0<34
    M=np.stack([np.ones_like(xs),xs,ys,xs*xs,ys*ys],-1); fit=np.stack([M@np.linalg.lstsq(M[near],a[...,k][near],rcond=None)[0] for k in range(3)],-1)
    med=np.median(a[near],0); ref=np.where(ys[...,None]<0.4,fit,med)
    like=np.minimum(np.abs(a-ref).max(2),np.abs(a-med).max(2))<26
    lab,_=nd.label(like); edge=set(lab[0])|set(lab[:,0])|set(lab[:,-1]); edge.discard(0); bg=np.isin(lab,list(edge))
    fg=nd.binary_fill_holes(~bg); fg=nd.binary_opening(fg,iterations=2); l2,k=nd.label(fg); fg=l2==1+np.argmax(nd.sum(fg,l2,range(1,k+1)))
    fg=nd.binary_erosion(fg,iterations=3)       # drops the bright blue halo
    al=Image.fromarray((fg*255).astype('uint8')).filter(ImageFilter.GaussianBlur(1.2)); o=im.convert('RGBA'); o.putalpha(al)
    o=o.resize((320,320),Image.LANCZOS); o.save(A+'head_'+n+'.webp',quality=86); t=o.resize((200,200)); sheet.paste(t,((i%6)*200,(i//6)*200),t); i+=1
sheet.save('/home/metavitae/SixSuns-garage-2026-12-23/heads.jpg'); print(sum(os.path.getsize(f) for f in glob.glob(A+'head_*'))//1024,'KB')
