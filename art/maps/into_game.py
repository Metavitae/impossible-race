"""The six Sun maps into the game: real tracks (tracks_on_maps.py) -> names written with the right accents -> assets/systems/*.jpg,
and the film cameras' table (900 x 514) from places.json. usage: python art/maps/into_game.py <folder with the maps with tracks>"""
import sys,os,json,re,glob
from PIL import Image,ImageDraw,ImageFont
A=os.path.dirname(os.path.abspath(__file__)); R=A+"/../../app/src/main/"; P=json.load(open(A+"/places.json")); J=R+"java/com/metavitae/impossiblerace/"
F=[f for f in glob.glob("/usr/share/fonts/**/*Bold.ttf",recursive=True) if "Mono" not in f and "Serif" not in f][0]
C=dict(auren=(255,215,110),cobre=(255,180,110),brasa=(255,170,90),cian=(150,240,255),albor=(190,225,255),umbra=(160,255,150)); S=2400/1810; INK=(12,10,36)
for k,m in P.items():
    im=Image.open(f"{sys.argv[1]}/{k}.png").convert("RGB").resize((2400,1355),Image.LANCZOS); d=ImageDraw.Draw(im); f=ImageFont.truetype(F,40); g=ImageFont.truetype(F,88)
    for n,(x,y,r) in zip(m["names"],m["planets"]): d.text((x*S,(y+r-8)*S),n.upper(),font=f,fill="white",stroke_width=6,stroke_fill=INK,anchor="mm")
    x,y,r=m["sun"]; d.text((x*S,(y+(0 if k!="cian" else 105))*S),k.upper(),font=g,fill=C[k],stroke_width=9,stroke_fill=INK,anchor="mm")
    im.save(R+f"assets/systems/{k}.jpg",quality=86,optimize=True)
X=lambda v:round(v*900/1810); Y=lambda v:round(v*514/1022)
rows=",\n        ".join("arrayOf("+", ".join("intArrayOf(%d, %d, %d, %d)"%(X(p[0]),Y(p[1]),X(s[0]),Y(s[1])) for p,s in zip(m["planets"],m["scenes"]))+")" for m in P.values())
for f in ("CinemaActivity","FilmActivity"):
    t=open(J+f+".kt").read(); name="PLANET_AT" if f[0]=="C" else "AT"
    t,n=re.subn(r"(val "+name+r" = arrayOf\(\n\s*)arrayOf\(.*?\)\)\)",lambda q:q.group(1)+rows+")",t,count=1,flags=re.S); print(f,n)
    if f[0]=="C": t,n=re.subn(r"val SUN_AT = arrayOf\(.*\)","val SUN_AT = arrayOf("+", ".join("intArrayOf(%d, %d)"%(X(m["sun"][0]),Y(m["sun"][1])) for m in P.values())+")",t); print("suns",n)
    open(J+f+".kt","w").write(t)
