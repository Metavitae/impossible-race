import sys,os,json,glob
from PIL import Image,ImageDraw,ImageFont
H=os.path.expanduser("~/SixSuns-newlook-2026-12-23/"); D=sys.argv[1]
# read off the full-size maps, in 1810 x 1022: Sun, planets, scenes
M=dict(
 auren=((255,205,90),(880,370,250),"Lumen Miel Escarcha Roca Anillo",[(555,235,66),(537,550,66),(884,670,68),(1243,548,66),(1236,235,62)],[(208,300),(208,665),(830,887),(1597,670),(1597,298)]),
 cobre=((255,170,100),(888,350,130),"Polvo Charco Vidrio Imán Aro",[(547,228,86),(1277,268,86),(547,546,82),(1277,572,86),(907,680,92)],[(182,310),(1630,310),(182,627),(1630,632),(898,895)]),
 brasa=((255,150,70),(943,323,255),"Ceniza Lava Viento Horno Corona",[(484,258,66),(537,605,74),(929,748,82),(1308,655,74),(1383,303,64)],[(484,258),(170,584),(188,839),(1647,665),(1639,188)]),
 cian=((130,235,255),(863,449,140),"Hielo Bruma Cristal Ancla Halo",[(565,253,72),(1097,198,70),(1228,528,88),(975,737,82),(574,660,76)],[(192,368),(192,650),(1597,163),(1597,457),(1597,770)]),
 albor=((170,215,255),(907,332,195),"Abismo Llama Nieve Aceite Órbita",[(522,302,82),(1365,298,92),(1372,572,90),(453,665,98),(1160,785,102)],[(247,260),(1620,260),(1663,617),(168,762),(818,848)]),
 umbra=((140,255,130),(866,334,190),"Sombra Noche Tormenta Fragua Final",[(476,255,75),(1301,340,72),(493,620,96),(849,713,105),(1243,613,102)],[(169,328),(169,558),(169,801),(1625,253),(1625,584)]))
F=[f for f in glob.glob("/usr/share/fonts/**/*Bold.ttf",recursive=True) if "Mono" not in f and "Serif" not in f]; F=(F or glob.glob("/usr/share/fonts/**/*Bold*.ttf",recursive=True))[0]; print(F)
json.dump({k:dict(sun=v[1],names=v[2].split(),planets=v[3],scenes=v[4]) for k,v in M.items()},open(H+"maps/places.json","w"),ensure_ascii=False)
S=2400/1810
for i,(k,(c,s,n,p,_)) in enumerate(M.items()):
    im=Image.open(H+f"maps/{k}.png").convert("RGB").resize((2400,1355),Image.LANCZOS); d=ImageDraw.Draw(im); f=ImageFont.truetype(F,46); g=ImageFont.truetype(F,92)
    for j,(nm,(x,y,r)) in enumerate(zip(n.split(),p)): d.text((x*S,(y+r+26)*S),nm.upper(),font=f,fill="white",stroke_width=6,stroke_fill=(12,10,36),anchor="mm")
    d.text((s[0]*S,s[1]*S),k.upper(),font=g,fill=c,stroke_width=9,stroke_fill=(12,10,36),anchor="mm")
    im.save(f"{D}/{i+3} Map {k.capitalize()}.jpg",quality=90); im.resize((900,508)).save(f"/tmp/claude-1000/s/310925614755/scratchpad/n{i}.jpg")
W=Image.new("RGB",(1800,1524)); [W.paste(Image.open(f"/tmp/claude-1000/s/310925614755/scratchpad/n{i}.jpg"),(i%2*900,i//2*508)) for i in range(6)]; W.save("/tmp/claude-1000/s/310925614755/scratchpad/names.jpg",quality=88)
P=H+"rig/pics/"; T=ImageFont.truetype(F,44)
def sheet(rows,out,w,h):
    im=Image.new("RGB",(w*len(rows[0]),(h+64)*len(rows)),(20,22,44)); d=ImageDraw.Draw(im)
    for r,row in enumerate(rows):
        for q,(a,t) in enumerate(row):
            z=Image.open(a).convert("RGB"); z.thumbnail((w,h)); im.paste(z,(q*w+(w-z.width)//2,r*(h+64)+64)); d.text((q*w+20,r*(h+64)+6),t,font=T,fill="white")
    im.save(D+"/"+out,quality=90)
sheet([[(P+"s_a2.png","BEFORE"),(P+"nv_a2.png","NEW ANVIL, front and back")],[(H+"maps/anvil.png","The new drawing"),(P+"nv_side.png","In the race")]],"1 New Anvil.jpg",1100,620)
sheet([[(P+"nv_a0.png","DAYBREAK"),(P+"nv_a1.png","ICICLE")],[(P+"nv_a2.png","ANVIL"),(P+"nv_a3.png","TWINSPARK")],[(P+"nv_a4.png","NIGHTJAR"),(P+"nv_a5.png","SALAMANDRA")]],"2 All six ships.jpg",1100,509)
