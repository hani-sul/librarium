import numpy as np, cv2
A='build/art/'
r=cv2.imread(A+'room0.png').astype(np.float32); rng=np.random.default_rng(3)
# --- brass loop on the red spine: carry the plain leather above it down
y0,y1,x0,x1=1838,1872,1020,1082
src=r[1821:1838,x0:x1]; tile=np.concatenate([src[::-1],src,src[::-1]])[:y1-y0]
m=np.zeros((y1-y0,x1-x0),np.float32); m[2:-2,2:-3]=1; m=cv2.GaussianBlur(m,(0,0),1.3)[...,None]
r[y0:y1,x0:x1]=r[y0:y1,x0:x1]*(1-m)+tile*m
# --- smoke: rows run on from both sides, with the grain of the wood beside it
M=np.zeros(r.shape[:2],np.uint8)
poly=np.array([[222,1990],[300,1990],[308,2040],[316,2095],[318,2130],[308,2150],[298,2162],[291,2164],[291,2186],[273,2186],[273,2164],[266,2162],[250,2146],[238,2115],[232,2090],[224,2050]])
cv2.fillPoly(M,[poly],255); w=cv2.GaussianBlur(M.astype(np.float32)/255,(0,0),2.2)
soft=cv2.GaussianBlur(r,(0,0),2.0)
fill=r.copy()
for y in range(1984,2190):
    xs=np.where(M[y]>0)[0]
    if len(xs)==0: continue
    a,b=xs[0]-7,xs[-1]+7; t=((np.arange(a,b+1)-a)/(b-a))[:,None]
    row=soft[y,a-6:a+1].mean(0)*(1-t)+soft[y,b:b+7].mean(0)*t
    off,yy=(95,y if y<2056 else 2056+(y-2056)%21) if y<2125 else (170,y)
    det=(r-soft)[yy,np.arange(a,b+1)+off]
    fill[y,a:b+1]=row+(det if y<2160 else 0)
r=r*(1-w[...,None])+fill*w[...,None]
# --- watch hands
d=np.zeros(r.shape[:2],np.uint8)
def S(p): return tuple(int(round((v+o)*16)) for v,o in zip((p[0]/6+980,p[1]/6+2170-680/6),(0,0)))
for a,b,t in (((1185,975),(1212,1020),6),((1205,1020),(1330,1010),6),((1205,1015),(1240,1080),6),((1195,985),(1215,1030),6),((1250,995),(1290,1000),3)):
    a=((a[0]-840)/6+980,(a[1]-680)/6+2170); b=((b[0]-840)/6+980,(b[1]-680)/6+2170)
    cv2.line(d,tuple(int(round(v*16)) for v in a),tuple(int(round(v*16)) for v in b),255,t,cv2.LINE_AA,4)
u=np.clip(r,0,255).astype(np.uint8); clean=cv2.inpaint(u,(d>20).astype(np.uint8)*255,5,cv2.INPAINT_TELEA).astype(np.float32)
clean2=cv2.GaussianBlur(clean,(0,0),1.6); k=cv2.GaussianBlur((d>20).astype(np.float32),(0,0),1.)[...,None]
r=r*(1-k)+clean2*k
# --- the new shade
s=cv2.imread(A+'shade.png',cv2.IMREAD_UNCHANGED).astype(np.float32); al=s[...,3:]/255; pm=np.dstack([s[...,:3]*al,al])
pm=cv2.resize(pm,(320,250),interpolation=cv2.INTER_AREA); reg=r[1700:1950,770:1090]
sh=cv2.GaussianBlur(pm[...,3],(0,0),7); sh=np.roll(np.roll(sh,5,0),4,1)[...,None]*.38   # soft shadow on the books
r[1700:1950,770:1090]=reg*(1-sh*(1-pm[...,3:]))*(1-pm[...,3:])+pm[...,:3]
cv2.imwrite(A+'room1.png',np.clip(r+.5,0,255).astype(np.uint8)); np.save(A+'alpha.npy',pm[...,3])
o=np.clip(r,0,255).astype(np.uint8)
a=cv2.resize(o[1690:2200,740:1159],None,fx=2,fy=2,interpolation=3); b=cv2.resize(o[1960:2290,120:400],None,fx=2.4,fy=2.4,interpolation=3); c=cv2.resize(o[2170:2270,980:1130],None,fx=4,fy=4,interpolation=3)
q=np.zeros((1210,1520,3),np.uint8); q[:a.shape[0],:a.shape[1]]=a; q[:b.shape[0],845:845+b.shape[1]]=b; q[800:800+c.shape[0],845:845+c.shape[1]]=c
cv2.imwrite(A+'look.png',q)

al=(cv2.morphologyEx((pm[...,3]>.35).astype(np.uint8),cv2.MORPH_CLOSE,np.ones((5,5),np.uint8)))
cs,_=cv2.findContours(al,cv2.RETR_EXTERNAL,cv2.CHAIN_APPROX_NONE); cn=max(cs,key=cv2.contourArea); ap=cv2.approxPolyDP(cn,.8,True)[:,0]+[770,1700]
print(len(ap),', '.join(f'{x}f, {y}f' for x,y in ap))
q=np.zeros((900,1500,3),np.uint8);z=o[1980:2200,200:340];z=cv2.resize(z,None,fx=4,fy=4,interpolation=3);q[:880,:560]=z;z=cv2.resize(o[1700:1950,770:1070],None,fx=3.1,fy=3.1,interpolation=3)[:900];q[:z.shape[0],565:565+z.shape[1]]=z
cv2.imwrite(A+'look2.png',q)
