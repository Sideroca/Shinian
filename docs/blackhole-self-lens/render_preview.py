from PIL import Image, ImageDraw, ImageFont, ImageFilter
import numpy as np, cv2, math, os

W,H=900,1200
PAPER=(246,242,232)
INK=(35,32,26)
SUB=(141,131,112)
font_path='/usr/share/fonts/opentype/noto/NotoSerifCJK-Regular.ttc'
if not os.path.exists(font_path):
    font_path='/usr/share/fonts/opentype/noto/NotoSerifCJK-Bold.ttc'
def F(sz,bold=False):
    p='/usr/share/fonts/opentype/noto/NotoSerifCJK-Bold.ttc' if bold else font_path
    return ImageFont.truetype(p, sz, index=0)

def rounded(draw, box, r, fill, outline=None, width=1):
    draw.rounded_rectangle(box, radius=r, fill=fill, outline=outline, width=width)

def scene(with_hole=True):
    im=Image.new('RGB',(W,H),PAPER)
    d=ImageDraw.Draw(im)
    # header
    d.text((56,48),"拾念 · 黑洞自透镜",font=F(44,True),fill=INK)
    d.text((58,110),"预览：如果黑洞本身也进入透镜，会发生什么",font=F(22),fill=SUB)
    d.line((56,154,844,154),fill=(226,221,207),width=2)
    # note cards
    rounded(d,(60,205,430,505),28,(241,238,231), (228,224,214),2)
    d.text((86,230),"拾念待更新记录",font=F(28,True),fill=INK)
    body=("每个感叹号前面必须要有一个空格。\n"
          "当前状况是这样。\n我!...\n"
          "如果黑洞出现在文字附近，\n文字会被拉弯、放大、旋涡。")
    y=278
    for line in body.split('\n'):
        d.text((86,y),line,font=F(21),fill=(58,53,43)); y+=34
    rounded(d,(520,260,840,470),26,(246,243,236),(228,224,214),2)
    d.text((548,286),"目前软件的共性",font=F(28,True),fill=INK)
    d.text((548,338),"API 壳应用",font=F(22),fill=SUB)
    d.text((548,378),"内容密度和细节的世界",font=F(20),fill=(70,64,53))
    # paragraphs lower
    paras=[
        "《PCG Framework：支持程序化生成和摆放环境内容》",
        "如果 ai 助手也对蓝图不熟悉，那开发就很困难。",
        "例如：一座小镇有几十名 NPC，解决复杂度的问题。",
        "玩家仍然不是特别看重剧情，对游戏来说更重要的是画面表现力。",
        "目前在攻关的有 3D 建模、音乐 —— ai 音乐，以及网上的免费可商用音乐。",
    ]
    y=560
    for p in paras:
        d.text((60,y),p,font=F(24),fill=(44,40,32)); y+=48
    # little UI strip
    rounded(d,(56,1040,844,1100),22,(255,253,247),(230,225,214),2)
    for i,t in enumerate(['段距','插图','折叠','黑洞·预览','黑洞·吞噬']):
        x=80+i*150
        rounded(d,(x,1050,x+126,1090),16,(247,244,237),(35,32,26),2)
        bb=d.textbbox((0,0),t,font=F(18)); tw=bb[2]-bb[0]
        d.text((x+(126-tw)/2,1057),t,font=F(18),fill=INK)

    if with_hole:
        draw_hole(im, W//2, 760, 66)
    return im

def draw_hole(im,cx,cy,rc):
    # glow / disk layers on transparent overlay
    ov=Image.new('RGBA',im.size,(0,0,0,0)); d=ImageDraw.Draw(ov)
    # outer glow (soft)
    for i in range(18,0,-1):
        rr=int(rc*(4.6 - i*0.10))
        a=int(10 + i*2)
        d.ellipse((cx-rr,cy-rr,cx+rr,cy+rr),fill=(150,205,255,a))
    # blue disk
    for i in range(10,0,-1):
        rr=int(rc*(2.6 - i*0.12))
        a=int(18+i*5)
        d.ellipse((cx-rr,cy-rr,cx+rr,cy+rr),fill=(30,105,180,a))
    # ring
    for wdt,a in [(10,70),(5,130),(2,220)]:
        rr=int(rc*1.75)
        d.ellipse((cx-rr,cy-rr,cx+rr,cy+rr),outline=(130,220,255,a),width=wdt)
    # asymmetric hot arc so self-lens is obvious
    d.arc((cx-int(rc*2.15),cy-int(rc*2.15),cx+int(rc*2.15),cy+int(rc*2.15)),200,330,fill=(255,235,190,210),width=14)
    # black core
    d.ellipse((cx-rc,cy-rc,cx+rc,cy+rc),fill=(0,0,0,255))
    d.ellipse((cx-int(rc*0.55),cy-int(rc*0.55),cx+int(rc*0.55),cy+int(rc*0.55)),fill=(0,0,0,255))
    ov=ov.filter(ImageFilter.GaussianBlur(1.2))
    im.paste(ov,(0,0),ov)

def warp(im,cx,cy,R,strength,swirl):
    a=np.array(im)
    h,w=a.shape[:2]
    yy,xx=np.mgrid[0:h,0:w].astype(np.float32)
    dx=xx-cx; dy=yy-cy
    r=np.sqrt(dx*dx+dy*dy)
    q=np.clip(r/R,0,1)
    fall=1-q
    pull=strength*fall*fall
    ang=np.arctan2(dy,dx)+swirl*fall*fall
    rr=r+pull
    mapx=(cx+np.cos(ang)*rr).astype(np.float32)
    mapy=(cy+np.sin(ang)*rr).astype(np.float32)
    out=cv2.remap(a,mapx,mapy,cv2.INTER_CUBIC,borderMode=cv2.BORDER_REFLECT)
    return Image.fromarray(out)

def label(im,text,color=(35,32,26)):
    d=ImageDraw.Draw(im)
    rounded(d,(40,1140,860,1190),18,(255,253,247),(226,221,207),1)
    bb=d.textbbox((0,0),text,font=F(22,True)); tw=bb[2]-bb[0]
    d.text(((W-tw)/2,1150),text,font=F(22,True),fill=color)

outdir=os.path.dirname(os.path.abspath(__file__))
# normal: warp scene without hole, then draw hole unwarped
base=scene(False)
warped=warp(base,W//2,760,int(W*0.30),int(W*0.30)*0.38,0.42)
draw_hole(warped,W//2,760,66)
label(warped,'正常：洞不参与弯折')
warped.save(os.path.join(outdir,'normal.png'))

# self: warp scene with hole
base2=scene(True)
warped2=warp(base2,W//2,760,int(W*0.30),int(W*0.30)*0.45,0.48)
label(warped2,'奇異：洞本身也被弯折')
warped2.save(os.path.join(outdir,'self-lens.png'))

# side by side
out=Image.new('RGB',(W*2,H),(230,226,216))
out.paste(warped,(0,0)); out.paste(warped2,(W,0))
out.save(os.path.join(outdir,'comparison.png'))
print('saved to', outdir)
