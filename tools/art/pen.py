import numpy as np, cv2
A='build/art/'
r=cv2.imread(A+'room1.png').astype(np.float32)
# --- the ballpoint and its shadow: the page is smooth, so a surface fitted to the paper around them takes their place
def P(l): return np.array([[int(x/4+570),int(y/4+2110)] for x,y in l])
gone=np.zeros(r.shape[:2],np.uint8); cv2.fillPoly(gone,[P([(815,430),(880,392),(1180,308),(1390,268),(1432,280),(1440,345),(1432,382),(1290,402),(1170,425),(1000,470),(850,492),(822,470)])],1)
page=np.zeros_like(gone); cv2.fillPoly(page,[P([(900,370),(1060,235),(1200,232),(1330,268),(1520,318),(1440,390),(1240,555),(1000,500),(790,475)])],1)
gone=gone&page|gone; ok=(page==1)&(cv2.dilate(gone,np.ones((3,3)))==0)
yy,xx=np.mgrid[:r.shape[0],:r.shape[1]]; X=(xx-860)/80; Y=(yy-2205)/40
B=np.stack([X**i*Y**j for i in range(4) for j in range(4-i)],-1)
fill=r.copy(); rng=np.random.default_rng(1)
for c in range(3):
    k,*_=np.linalg.lstsq(B[ok],r[ok][:,c],rcond=None); fill[...,c]=np.where(gone==1,B@k,r[...,c])
grain=cv2.GaussianBlur(rng.normal(0,1,gone.shape).astype(np.float32),(0,0),.9)*2.6
fill+=grain[...,None]*gone[...,None]
w=cv2.GaussianBlur(gone.astype(np.float32),(0,0),1.1)[...,None]
r=r*(1-w)+fill*w
# --- the dip pen
s=cv2.imread(A+'pen.png',cv2.IMREAD_UNCHANGED).astype(np.float32); al=s[...,3:]/255
pm=cv2.resize(np.dstack([s[...,:3]*al,al]),(200,90),interpolation=cv2.INTER_AREA)
x0,y0=774,2157; reg=r[y0:y0+90,x0:x0+200]
sh=pm[...,3]
def cast(dx,dy,b,k): return cv2.GaussianBlur(cv2.warpAffine(sh,np.float32([[1,0,dx],[0,1,dy]]),(200,90)),(0,0),b)[...,None]*k
reg=reg*(1-cast(-3,5,2.6,.42))*(1-cast(-1,2,1.0,.35))
pm[...,:3]*=np.float32([.86,.93,.97])  # lamp light
r[y0:y0+90,x0:x0+200]=reg*(1-pm[...,3:])+pm[...,:3]
o=np.clip(r+.5,0,255).astype(np.uint8); cv2.imwrite(A+'room2.png',o)
cv2.imwrite(A+'../m.png',cv2.resize(o[2110:2310,570:1010],None,fx=4,fy=4,interpolation=3))
