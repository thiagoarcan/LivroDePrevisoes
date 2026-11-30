"""Rebuild the original leather binding and manuscript textures used by the Android UI."""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter
import numpy as np
import math, random

out = Path(__file__).resolve().parents[1] / "app/src/main/res/drawable-nodpi"
out.mkdir(exist_ok=True)
rng = np.random.default_rng(42)
pen = random.Random(14)
w,h=480,620
y,x=np.mgrid[:h,:w]
def texture(color,noise,light):
    return Image.fromarray(np.uint8(np.clip(np.array(color)[None,None,:]+(rng.normal(0,noise,(h,w))+light)[:,:,None],0,255)))
cloud=np.asarray(Image.fromarray(rng.integers(0,80,(19,16),dtype=np.uint8)).resize((w,h),Image.Resampling.BICUBIC)).astype(float)-40
edge=np.minimum(np.minimum(x,w-1-x),np.minimum(y,h-1-y))
paper=texture([222,193,139],2.8,cloud*.35-30*np.exp(-edge/12)+14*np.sin(x/w*math.pi))
ink=ImageDraw.Draw(paper)
for k in (20,24):ink.rectangle((k,k,w-k,h-k),outline=(145,104,65),width=1)
for cy in (130,):
    for rad in (74,66,52,30):
        ink.ellipse((240-rad,cy-rad,240+rad,cy+rad),outline=(122,82,52),width=2)
    for n in range(48):
        a=n*math.pi/24
        ink.line((240+60*math.cos(a),cy+60*math.sin(a),240+66*math.cos(a),cy+66*math.sin(a)),fill=(119,83,53))
    for n in range(2):
        pts=[(240+64*math.cos(i*2*math.pi/3+n*math.pi/3),cy+64*math.sin(i*2*math.pi/3+n*math.pi/3)) for i in range(3)]
        ink.line(pts+[pts[0]],fill=(111,71,46),width=2)
for baseline in range(239,565,16):
    pos=48
    while pos<416:
        length=pen.randint(3,10)
        for i in range(length):
            height=pen.choice((3,4,5,8))
            ink.line([(pos,baseline),(pos+3,baseline-height),(pos+2,baseline),(pos+5,baseline-2)],fill=(110,79,54),width=1)
            pos+=4
        pos+=pen.randint(5,11)
paper.save(out/'grimoire_page.webp',quality=92)
cover=texture([81,39,29],5,cloud*.65+23*np.exp(-((x-19)/14)**2)-22*np.exp(-((x-44)/5)**2)+10*np.sin(x/w*math.pi))
d=ImageDraw.Draw(cover)
gold=(203,158,77); hi=(244,206,125); shade=(95,61,34)
for inset in (12,18,33,38,53):
    d.rounded_rectangle((inset+20,inset,w-inset,h-inset),radius=13,outline=shade,width=4)
    d.rounded_rectangle((inset+19,inset-1,w-inset-1,h-inset-1),radius=13,outline=gold,width=2)
for xx,yy,sx,sy in [(49,16,1,1),(w-15,16,-1,1),(w-15,h-16,-1,-1),(49,h-16,1,-1)]:
    pts=[(xx+sx*a,yy+sy*b) for a,b in [(0,0),(82,0),(69,8),(39,15),(18,39),(8,66),(0,75)]]
    d.polygon(pts,fill=gold);d.line(pts+[pts[0]],fill=hi,width=2)
    cx,cy=xx+sx*9,yy+sy*8
    d.ellipse((cx-4,cy-4,cx+4,cy+4),fill=shade);d.point((cx-1,cy-2),fill=hi)
cx,cy=251,300
for r,col,th in [(109,shade,6),(107,gold,4),(98,hi,2),(86,gold,2),(52,shade,6),(51,gold,3)]:
    d.ellipse((cx-r,cy-r,cx+r,cy+r),outline=col,width=th)
for i in range(32):
    a=i*math.pi/16
    d.line([(cx+89*math.cos(a),cy+89*math.sin(a)),(cx+96*math.cos(a),cy+96*math.sin(a))],fill=gold,width=2)
for i in range(8):
    a=i*math.pi/4
    def point(rad,ang):return cx+rad*math.cos(ang),cy+rad*math.sin(ang)
    d.polygon([(cx,cy),point(25,a-.35),point(84 if i%2==0 else 63,a)],fill=hi)
    d.polygon([(cx,cy),point(25,a+.35),point(84 if i%2==0 else 63,a)],fill=(159,109,51))
d.ellipse((cx-11,cy-11,cx+11,cy+11),fill=(51,99,89),outline=hi,width=3)
for yy in (90,134,484,528):
    d.rounded_rectangle((0,yy,37,yy+11),4,fill=shade,outline=gold,width=2)
# Perspective warp a tooled cover over a stepped gilt fore-edge.
size=640
quad=np.array([[93,133],[413,51],[558,451],[206,560]],float)
def warped(image,q):
    src=[(0,0),(w,0),(w,h),(0,h)];M=[];b=[]
    for (u,v),(a,c) in zip(src,q):
        M.extend([[a,c,1,0,0,0,-u*a,-u*c],[0,0,0,a,c,1,-v*a,-v*c]]);b.extend([u,v])
    return image.convert('RGBA').transform((size,size),Image.Transform.PERSPECTIVE,np.linalg.solve(M,b),Image.Resampling.BICUBIC)
canvas=Image.new('RGBA',(size,size));d=ImageDraw.Draw(canvas)
for off in reversed(range(33)):
    q=quad+[0,off];tone=pen.randint(-15,16)
    color=(76,42,32) if off>27 else (183+tone,147+tone,88+tone)
    d.polygon([tuple(p) for p in q],fill=color)
canvas.alpha_composite(warped(cover,quad))
canvas.resize((384,384),Image.Resampling.LANCZOS).save(out/'grimoire_icon.png')
