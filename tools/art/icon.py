# Draws the launcher icon's foreground: an old, precious book lying wide open. The background stays as it is.
# Usage: python3 tools/art/icon.py app/src/main/res/drawable-nodpi app/src/main/res/mipmap-xxxhdpi/ic_open_book_fg.webp
import numpy as np, sys
from PIL import Image, ImageDraw, ImageFilter
from scipy.ndimage import gaussian_filter, map_coordinates
res,out=sys.argv[1:3]
N=432; K=4; S=N*K; rng=np.random.default_rng(11)
yy,xx=np.mgrid[0:S,0:S].astype(np.float32); X=(xx+.5)/K-216; Y=(yy+.5)/K-216; U=np.abs(X); side=np.sign(X)
def sm(a,b,x): t=np.clip((x-a)/(b-a),0,1); return t*t*(3-2*t)
def noise(s,seed):
    n=int(N/s)+4; a=np.random.default_rng(seed).normal(0,1,(n,n)); z=map_coordinates(gaussian_filter(a,1,mode='wrap'),[(Y+216)/s+1,(X+216)/s+1],order=3); return z/np.abs(z).max()
n40,n14,n5,n2=noise(40,1),noise(14,2),noise(5,3),noise(1.6,4)
rgb=np.zeros((S,S,3)); A=np.zeros((S,S))
def cov(d): return np.clip(d*K+.5,0,1)
def over(c,a):
    global rgb,A
    o=a+A*(1-a); rgb=(c*a[...,None]+rgb*(A*(1-a))[...,None])/np.maximum(o,1e-6)[...,None]; A=o
def box(w,h0,h1,r,dy=0):
    "distance inside a rounded rectangle, half-width w, from y=h0 to h1"
    cy=(h0+h1)/2+dy; hh=(h1-h0)/2; qx=U-w+r; qy=np.abs(Y-cy)-hh+r
    return r-(np.hypot(np.maximum(qx,0),np.maximum(qy,0))+np.minimum(np.maximum(qx,qy),0))
# how high the open leaves stand at each distance from the spine: a steep rise, then a long slope to the edge
def rise(u): return 11.5*sm(0,20,u)*(1-.80*sm(18,112,u))
W=112; R=rise(U)
# cover: oxblood leather, rubbed pale and brown along its edges
cover=box(121,-74,82,7)+.9*n5+.5*n2
leather=np.array([104,26,28.])*(1+.16*n14+.14*n5+.10*n2)[...,None]
rub=np.exp(-np.clip(cover,0,99)/2.6)*(.75+.5*n14); leather=leather*(1-rub[...,None])+np.array([176,112,66.])*rub[...,None]
leather*=(1.12-.5*sm(-80,90,Y))[...,None]
over(leather,cov(cover))
# brass corners and clasps' studs
cx,cy=121-U,np.where(Y<4,Y+74,82-Y); corner=np.minimum(27-(cx+cy),cover-.8)+1.2*np.cos((cx-cy)*.55)
t=.62+.30*np.cos((cx*1.0+cy*.4)*.33)-.25*sm(-60,80,Y)+.12*n5
brass=np.stack([np.interp(t,[0,.35,.7,1],c) for c in ([58,150,222,255],[34,104,176,240],[12,46,96,190])],-1)
over(brass,cov(corner))
edge=np.exp(-(corner/1.0)**2); rgb*=(1-.45*edge*(A>0))[...,None]
# block of leaves under the open ones: gilt edges, uneven
top=lambda u:-66-rise(u)*.55
bot=lambda u:68-rise(u)*.85
for k in range(7,0,-1):
    w=W+k*.85+.8*n14*(k%2)+.35*n5; d=np.minimum(np.minimum(w-U,Y-(top(U)+k*.25)),(bot(U)+k*1.05+.5*n14)-Y)
    c=np.array([206,158,78.] if k%2 else [150,104,46.])*(1+.22*np.cos(Y*.07+k)+.18*n14)[...,None]
    over(c,cov(d))
# the two open pages, with nibbled and torn edges
bite=np.zeros((S,S))
for bx,by,r in [(114,-32,6),(116,20,5.5),(-115,41,7),(-116,-14,5)]: bite=np.maximum(bite,r*1.25-np.hypot((X-bx)*1.0,(Y-by)*.55)+3.2*n5+2.2*n14)
for tx,ty,dx,dy,l in [(92,68,-.35,-1,17),(-70,69,.25,-1,12)]:
    s=np.clip(((X-tx)*dx+(Y-ty)*dy)/np.hypot(dx,dy),-9,l); q=np.hypot(X-tx-s*dx/np.hypot(dx,dy)-1.0*n5,Y-ty-s*dy/np.hypot(dx,dy)); bite=np.maximum(bite,2.4*(1-(s+9)/(l+9))-q)
fold=(U-W)+(Y-bot(U))                          # one dog-eared corner
page=np.minimum(np.minimum(W-U+.9*n5+.4*n2,Y-top(U)+.5*n5),bot(U)-Y+.8*n5); page=np.minimum(page,-bite)
ear=(X>0)*1.; page=np.where(X>0,np.minimum(page,-(fold+15)*.7),page)
grain=np.asarray(Image.open(res+'/paper_grain.webp').convert('L').resize((S//2,S//2)),float); grain=np.tile(grain,(2,2)); grain=(grain-grain.mean())/max(grain.std(),1)
P=np.array([250,232,192.])*(1+.035*n14+.02*grain)[...,None]
old=np.clip(np.exp(-np.clip(page,0,99)/7)*(.8+.6*n14)+.30*sm(.25,.8,n40)+.5*sm(.45,.8,n14)*.5,0,1)
P=P*(1-.55*old[...,None])+np.array([150,92,40.])*(.55*old)[...,None]
light=1.03-.75*np.exp(-U/5.5)-.10*np.exp(-((U-46)/40)**2)*0+.10*np.exp(-((U-24)/11)**2)-.15*sm(60,112,U)
light*=1-.10*sm(0,1,(Y+70)/140)-.05*(X>0)
rgb*=(1-.5*np.exp(-np.clip(-page,0,99)/1.6)*(page<0)*(A>0)*(np.maximum(U-W-9,0)<=0))[...,None]
ink=np.zeros((S,S)); gold=np.zeros((S,S)); red=np.zeros((S,S))
v=Y+R*.85                                       # lines follow the curve of the leaf
wd=noise(3.2,7)
def bar(x0,x1,y,h,fade=True): return cov(np.minimum(np.minimum(X-x0,x1-X),h/2-np.abs(v-y)))
# left: a title page, a rosette within a gilt frame
def frame(x0,x1,y0,y1,w):
    d=np.minimum(np.minimum(X-x0,x1-X),np.minimum(v-y0,y1-v)); return cov(w/2-np.abs(d))
gold=np.maximum(gold,frame(-98,-20,-47,54,2.6)); ink=np.maximum(ink,.75*frame(-93.5,-24.5,-42.5,49.5,1.0))
px,py=X+59,v-2; r=np.hypot(px,py); th=np.arctan2(px,-py)
gold=np.maximum(gold,np.maximum(cov(1.0-np.abs(r-27)),cov(.6-np.abs(r-23.5))))
petal=lambda n,off,r0,r1: cov(r0+(r1-r0)*np.abs(np.cos((th-off)*n/2))**.7-r)
outer=petal(12,0,12,21.5); inner=petal(12,np.pi/12,7,15.5); red=np.maximum(red,outer*(1-inner)); gold=np.maximum(gold,inner); gold*=1-red
seam=cov(.45-np.abs(r-15.5*0-7))*0+petal(12,np.pi/12,6.2,14.5); ink=np.maximum(ink,.55*(inner-seam).clip(0)); red=np.maximum(red,cov(4.2-r)); gold*=1-cov(4.2-r)
for y in(-34,40): ink=np.maximum(ink,.8*bar(-80,-38,y,2.4))
# right: text, begun with a gilt initial
gold=np.maximum(gold,cov(np.minimum(12.5-np.abs(X-34),12.5-np.abs(v+34))))
red=np.maximum(red,cov(np.minimum(9.8-np.abs(X-34),9.8-np.abs(v+34)))); gold=gold*(1-red*(X>0))
q=np.hypot(X-34,v+34); g2=cov(1.5-np.abs(q-5.4)); gold=np.maximum(gold,g2); red*=1-g2*(X>0)
for i in range(11):
    y=-44+i*9.4; x0=51 if i<3 else 21; x1=97-(28 if i==10 else 0)-3*(rng.random()<.4)
    ink=np.maximum(ink,.86*bar(x0,x1,y,3.0)*(wd>-.42))
wear=np.clip(1-.35*sm(.1,.7,n14)-.15*n2,0,1)
def lay(c,m): 
    global P; m=(m*wear)[...,None]; P=P*(1-m)+c*m
lay(np.array([64,38,22.]),ink); lay(np.array([128,30,26.]),red)
gl=.6+.35*np.sin((X*.5+Y)*.09)+.12*n5
lay(np.stack([np.interp(gl,[0,.5,1],c) for c in([134,196,250],[86,144,214],[24,60,128])],-1),gold)
P*=np.clip(light,0,1.15)[...,None]
over(P,cov(page))
# the turned-down corner
e=np.minimum(np.minimum(fold+15,14.0-(W-U)),np.where(X>0,(bot(U)-Y)*0+99,-9)); e=np.minimum(e,(U-(W-15.0)))
e=np.minimum(e,Y-(bot(U)-15.0)); e=np.minimum(e,-(fold+15)*1+14)*1.0
tri=np.where((X>0),np.minimum(np.minimum(X-(W-15),Y-(bot(U)-15)),-(fold+15)),-9)
over(np.array([205,172,116.])*(1-.25*np.exp(-np.clip(tri,0,9)/2))[...,None],cov(tri))
# ribbon
rx=5.5+2.6*np.sin((Y+10)*.035); rib=np.minimum(3.6-np.abs(X-rx),np.minimum(Y+66,100-Y-2.2*np.abs(np.abs(X-rx)-0)*-1-6)); rib=np.where(Y<88,rib,-9)
rib=np.minimum(rib,86-Y+np.abs(X-rx)*1.6-4)
sh=np.exp(-np.clip(-np.where(rib<0,rib+0,0),0,99)/2.0)*(rib<0)*(Y>-60)*(Y<82); rgb*=(1-.35*sh*(A>0))[...,None]
over(np.array([158,28,32.])*(1.05+.35*np.cos((X-rx)*.8+.6)-.25*np.exp(-np.abs(Y+66)/8))[...,None],cov(rib))
im=np.dstack([np.clip(rgb,0,255)*A[...,None],A*255]).reshape(N,K,N,K,4).mean((1,3))
a=im[...,3]/255
sha=np.zeros((N,N)); 
for s,o,dy in((3,.55,4),(11,.55,10)): sha=1-(1-sha)*(1-o*gaussian_filter(np.roll(a,dy,0),s))
tot=a+sha*(1-a); col=im[...,:3]/np.maximum(tot,1e-4)[...,None]
Image.fromarray(np.dstack([np.clip(col,0,255),tot*255]).round().astype('uint8'),'RGBA').save(out,quality=95,method=6)
