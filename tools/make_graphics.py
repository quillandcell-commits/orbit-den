"""Store icon and feature graphic from the launcher icon. python3 make_graphics.py icon.png house.png outdir"""
import sys
from PIL import Image, ImageDraw, ImageFont, ImageFilter
import math, random
icon, house, out = sys.argv[1:4]
F="/usr/share/fonts/truetype/google-fonts/ofl/firasans/"
# The launcher shows the middle 72 of 108 units: crop to that
i=Image.open(icon).convert("RGB"); w=i.width; m=round(w*18/108)
i.crop((m,m,w-m,w-m)).resize((512,512),Image.LANCZOS).save(out+"/icon-512.png")
W,H=1024,500
g=Image.linear_gradient("L").resize((W,H))
bg=Image.composite(Image.new("RGB",(W,H),(7,30,32)),Image.new("RGB",(W,H),(20,84,78)),g).convert("RGBA")
S=2; L=Image.new("RGBA",(W*S,H*S),(0,0,0,0)); d=ImageDraw.Draw(L); random.seed(5)
cx,cy=770*S,262*S
for _ in range(70):
    x,y,r=random.randrange(W*S),random.randrange(H*S),random.choice((1,1,2,3)); d.ellipse((x-r,y-r,x+r,y+r),fill=(242,227,196,random.randrange(60,170)))
for k,R in enumerate((190,250,320)):
    n=60+k*24
    for a in range(n):
        t=a/n*2*math.pi; x,y=cx+R*S*math.cos(t),cy+R*S*math.sin(t); d.ellipse((x-3,y-3,x+3,y+3),fill=(127,209,196,120-30*k))
for (R,t,c,r) in ((190,-0.35,(232,100,79,255),17),(250,2.5,(242,165,65,255),12),(320,0.75,(127,209,196,255),9)):
    x,y=cx+R*S*math.cos(t),cy+R*S*math.sin(t); r*=S; d.ellipse((x-r,y-r,x+r,y+r),fill=c)
bg.alpha_composite(L.resize((W,H),Image.LANCZOS))
h=Image.open(house).convert("RGBA"); h=h.crop(h.getbbox()); hh=300; h=h.resize((round(h.width*hh/h.height),hh),Image.LANCZOS)
bg.alpha_composite(h,(770-h.width//2-4,262-hh//2-14))
d=ImageDraw.Draw(bg); f=lambda n,s:ImageFont.truetype(F+n,s)
d.text((56,128),"Orbit Den",font=f("FiraSans-Black.ttf",96),fill=(242,227,196))
d.text((60,250),"Your own 32-bit disc games,",font=f("FiraSans-Medium.ttf",36),fill=(240,243,250))
d.text((60,294),"sharper than you remember",font=f("FiraSans-Medium.ttf",36),fill=(242,165,65))
bg.convert("RGB").save(out+"/feature-graphic-1024x500.png")
