# Draws the pocket watch's case, crown and bow large, on the outline it has in room.png (RoomGeometry.watchPath).
# Usage: python3 tools/art/watch.py app/src/main/res/drawable-nodpi/watch_close.webp
import numpy as np, sys
from PIL import Image
from scipy.ndimage import gaussian_filter
from scipy.interpolate import PchipInterpolator
K,SS=12,2; X0,Y0,W,H=998,2185,94,74
S=K*SS; yy,xx=np.mgrid[0:H*S,0:W*S].astype(np.float32); X=X0+(xx+.5)/S; Y=Y0+(yy+.5)/S
rng=np.random.default_rng(3)
def sm(a,b,x): t=np.clip((x-a)/(b-a),0,1); return t*t*(3-2*t)
RAMP=np.array([[20,12,5],[62,42,16],[116,88,38],[168,134,68],[212,180,108],[242,221,164],[255,249,230]],float); AT=[0,.15,.33,.5,.68,.85,1]
def brass(v,warm=0):
    c=np.stack([np.interp(v,AT,RAMP[:,i]) for i in range(3)],-1); c[...,0]*=1+.05*warm; c[...,2]*=1-.12*warm; return c
def env(nx,ny,nz):
    "polished metal in a dark room: a lamp up to the left, a dim window glow, a warm table below"
    up=-ny
    v=.36+.16*up+.10*nz
    v+=.62*np.exp(-((nx+.50)**2+(up-.62)**2)/.12)+.36*np.exp(-((nx-.55)**2+(up-.45)**2)/.07)
    v+=.50*np.exp(-((nx+.72)**2+(up+.12)**2)/.13)+.42*np.exp(-((up+.84)**2)/.016)+.20*np.exp(-((nx+.35)**2+(up+.55)**2)/.05)
    v-=.20*np.exp(-((up+.42)**2)/.040)+.15*np.exp(-((up-.10)**2)/.02)*(1-nz)
    return np.clip(v,0,1)
def norm(x,y,z): n=np.sqrt(x*x+y*y+z*z)+1e-6; return x/n,y/n,z/n
rgb=np.zeros(X.shape+(3,)); A=np.zeros(X.shape)
def over(c,a):
    global rgb,A
    o=a+A*(1-a); rgb=np.where(o[...,None]>0,(c*a[...,None]+rgb*(A*(1-a))[...,None])/np.maximum(o,1e-6)[...,None],0); A=o
def shade(a,k): 
    "darkens what is already there"
    global rgb; rgb=rgb*(1-k*a)[...,None]
px=1/S
# bow
def bez(p0,p1,p2,p3,n=160): t=np.linspace(0,1,n)[:,None]; return (1-t)**3*p0+3*(1-t)**2*t*p1+3*(1-t)*t*t*p2+t**3*p3
P=lambda *a:np.array(a,float)
c=np.r_[bez(P(1064,2201),P(1056,2197),P(1057,2192),P(1064,2190.5)),bez(P(1064,2190.5),P(1076,2187),P(1088,2191),P(1087.7,2200)),bez(P(1087.7,2200),P(1087.5,2208),P(1078.5,2210),P(1075,2202))]
d=np.full(X.shape,1e9,np.float32); near=np.zeros(X.shape,int)
for i,(a,b) in enumerate(c):
    q=(X-a)**2+(Y-b)**2; m=q<d; d[m]=q[m]; near[m]=i
d=np.sqrt(d); R=1.95; ox=(X-c[near,0])/R; oy=(Y-c[near,1])/R; z=np.sqrt(np.clip(1-ox*ox-oy*oy,0,1))
v=env(*norm(ox,oy,z)); over(brass(v,.6),np.clip((R-d)/px+.5,0,1))
# crown: a knurled drum on a short neck, leaning as the case does
ax=np.array([.27,-.963]); cr=np.array([1067.3,2208.2]); u=(X-cr[0])*ax[0]+(Y-cr[1])*ax[1]; w=(X-cr[0])*-ax[1]+(Y-cr[1])*ax[0]
half=PchipInterpolator([-15,-9,-5,-3.6,-2.6,-1.6,5.2,6.6,7.8,8.5,8.9],[10,8.6,7.2,6.3,6.1,7.2,7.0,6.5,5.2,3.4,0])(np.clip(u,-15,8.9)); s=np.clip(w/np.maximum(half,.01),-1,1)
nz=np.sqrt(1-s*s*.96); slope=np.interp(u,[-9,-3,-2,-1.2,5.0,8.9],[-.5,-.3,.7,0,.1,1.6])
ph=np.arcsin(s)*13; kn=np.where((u>-1.3)&(u<5.4),1,0)*sm(-1.3,-.8,u)*(1-sm(4.9,5.4,u)); tilt=.62*np.cos(ph*1.)*kn
nx=s*-ax[1]+slope*ax[0]+tilt*-ax[1]; ny=s*ax[0]+slope*ax[1]+tilt*ax[0]
v=env(*norm(nx,ny,nz))*(1-.42*kn*(np.sin(ph)<-.55))
shade(sm(3.6,0,np.abs(u-8.6))*(np.abs(w)<7),.30)
over(brass(v),np.clip((half-np.abs(w))/px+.5,0,1)*((u>-15)&(u<8.9)))
# case
def ell(cx,cy,rx,ry): r=np.sqrt(((X-cx)/rx)**2+((Y-cy)/ry)**2); g=np.sqrt(((X-cx)/rx**2)**2+((Y-cy)/ry**2)**2)/np.maximum(r,1e-6); return r,(r-1)/np.maximum(g,1e-6)
rc,dc=ell(1040.25,2231.75,39.75,25.25); rd,dd=ell(1041.25,2229.25,33.25,19.75)
th=np.arctan2((Y-2230.5)/22.5,(X-1040.75)/36.5); ex,ey=np.cos(th),np.sin(th)
t=np.clip(dd/np.maximum(dd-dc,1e-3),0,1)       # 0 at the glass, 1 at the outline
low=sm(-.35,.6,ey)                             # the side of the case shows below
z=np.interp(t,[0,1],[0,1])
prof_top=np.interp(t,[0,.08,.16,.5,.80,.90,1],[-1.5,-.9,-.35,.12,.75,1.3,2.6])
prof_low=np.interp(t,[0,.05,.10,.26,.40,.45,.49,.53,.60,.76,.86,.89,.92,.96,1],[-1.5,-.9,-.35,.10,.75,1.5,2.4,-.5,.25,.85,1.5,2.4,-.3,.7,2.6])
sl=prof_top*(1-low)+prof_low*low
nx,ny,nz=norm(ex*sl,ey*sl*1.0+.10*low,np.ones_like(sl))
v=env(nx,ny,nz)
g=lambda a,k:np.exp(-((t-a)/k)**2)
v=v*(1-.50*g(.505,.022)*low-.45*g(.905,.016)*low)
v+=.45*g(.952,.020)*low+.10*g(.70,.07)*low+.12*g(.30,.07)*(1-sm(-.2,.6,ey))
ang=((th/np.pi+1)*900).astype(int)%1800; grain=gaussian_filter(rng.normal(0,1,1800),1.2,mode='wrap')[ang]; v+=.012*grain
wear=gaussian_filter(rng.normal(0,1,(H*4,W*4)),3); wear=np.array(Image.fromarray(wear.astype(np.float32)).resize((W*S,H*S),3)); v+=.10*wear/np.abs(wear).max()
v*=1-.62*np.exp(-(np.clip(dd,0,9)/.6)**2)
a=np.clip(-dc/px+.5,0,1)
u2=np.hypot(X-1066.3,(Y-2213.5)*1.2); 
over(brass(np.clip(v,0,1)),a)
shade(sm(6.5,1,u2)*(dc<0),.38)
# the glass's seat; the app draws the dial over it
i=np.clip(-dd/px+.5,0,1); over(np.broadcast_to(np.array([240,228,192.]),rgb.shape),i)
im=np.dstack([np.clip(rgb,0,255),A*255])
p=im.copy(); p[...,:3]*=A[...,None]; p=p.reshape(H*K,SS,W*K,SS,4).mean((1,3)); al=p[...,3:]/255; p[...,:3]/=np.maximum(al,1e-4)
Image.fromarray(np.clip(p,0,255).round().astype('uint8'),'RGBA').save(sys.argv[1],quality=92,method=6)
