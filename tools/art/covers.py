import cv2,numpy as np,sys
A='build/art/'; D='app/src/main/res/drawable-nodpi/'
I=lambda n:cv2.imread(D+f'book_{n}.png',-1).astype(np.float32)
br,nv,tn,gr,bk=[I(n) for n in('brown','navy','tan','green','black')]; alpha=br[...,3]
h,w=br.shape[:2]; rng=np.random.default_rng(11); G=lambda x,s:cv2.GaussianBlur(x,(0,0),s,borderType=cv2.BORDER_REFLECT)
gray=lambda x:x[...,:3]@np.array([.114,.587,.299],np.float32)
# leather matte: what the six colours disagree on; brass and gilding are the same in all of them
d=np.linalg.norm(tn[...,:3]-nv[...,:3],axis=2); 
ref=np.zeros((h,w),np.float32); ref[:]=1; lv=gray(tn)/max(1,np.median(gray(tn)[200:500,120:400]))
a=np.clip(d/(np.median(d[200:500,120:400])*np.clip(lv,.25,1.4)),0,1); a=G(np.clip((a-.25)/.5,0,1),.7)
# plain leather for the board: the middle of a real cover carried outward by reflection
def plain(src):
    x0,x1,y0,y1=110,398,162,512; c=gray(src)[y0:y1,x0:x1]; hp=c/G(c,34)
    p=cv2.copyMakeBorder(hp,y0,h-y1,x0,w-x1,cv2.BORDER_REFLECT_101); return p
def low(src):
    x0,x1,y0,y1=110,398,162,512; c=G(gray(src),30)[y0:y1,x0:x1]; p=cv2.copyMakeBorder(c,y0,h-y1,x0,w-x1,cv2.BORDER_REFLECT_101); return G(p/np.median(c),20)
yy,xx=np.mgrid[0:h,0:w].astype(np.float32)
board=np.zeros((h,w),np.float32); board[13:667,47:466]=1; board=G(board,1.6)
edge=np.clip(np.minimum.reduce([xx-47,464-xx,yy-13,666-yy])/26,0,1); vign=.80+.20*edge**.6
src={'teal':gr,'plum':br,'olive':gr,'rust':br,'slate':nv,'ivory':tn,'rose':br,'peacock':nv,'coffee':br}
tone={'teal':(14,60,64),'plum':(66,27,58),'olive':(74,69,30),'rust':(118,48,27),'slate':(60,66,76),'ivory':(208,186,146),'rose':(122,54,62),'peacock':(20,64,86),'coffee':(52,33,22)}
light=np.array([-.6,-.8])
def make(k):
    s=src[k]; t=np.array(tone[k][::-1],np.float32); g0=gray(s)
    con=.55 if k=='ivory' else .9
    r_out=(g0/np.median(g0[200:500,120:400]))**con                          # spine and edges as they are
    r_in=(plain(s)**(1.25*con))*(low(s)**(.8*con))*vign*(1+.02*G(rng.normal(0,1,(h,w)).astype(np.float32),.6))
    r=r_out*(1-board)+r_in*board
    r3=np.clip(r,.0,2.2)[...,None]
    col=t*r3; hi=np.clip(r3-1.25,0,1); col=col+(235-col)*hi*.35
    aa=np.maximum(a,board)[...,None]
    out=s[...,:3]*(1-aa)+col*aa
    # gilding: pressed in, lit from the upper left like the lettering
    m=cv2.imread(A+f'orn_{k}.png',-1)[...,3].astype(np.float32)/255; m=cv2.resize(m,(w,h),interpolation=cv2.INTER_AREA); m=np.clip(G(m,.55)*1.45,0,1)
    ctr=G(m,1.); gx=cv2.Sobel(ctr,cv2.CV_32F,1,0,ksize=3)/4; gy=cv2.Sobel(ctr,cv2.CV_32F,0,1,ksize=3)/4; e=-(gx*light[0]+gy*light[1])
    wear=1-.22*np.clip(G(rng.normal(0,1,(h,w)).astype(np.float32),1.6)*3.2-.2,0,1)
    glow=.86+.20*np.clip(1-np.hypot((xx-250)/330,(yy-230)/480),0,1)+.10*G(rng.normal(0,1,(h,w)).astype(np.float32),5)*9*.12
    gold=np.array((58,92,128) if k=='ivory' else (92,170,214),np.float32)
    foil=gold*(glow*(1+1.5*np.clip(e,-.4,.45)))[...,None]
    sh=np.clip(np.roll(np.roll(m,1,0),1,1)-m,0,1)[...,None]; lt=np.clip(np.roll(np.roll(m,-1,0),-1,1)-m,0,1)[...,None]
    out=out*(1-.34*lt)+ (255-out)*.0; out=out+(np.array([200,225,245])-out)*.10*sh
    mm=np.clip(m*1.12,0,1)[...,None]*wear[...,None]; out=out*(1-mm)+foil*mm
    return np.dstack([np.clip(out,0,255),alpha]).round().astype(np.uint8)
row=[]
from PIL import Image
for k in tone:
    o=make(k); Image.fromarray(cv2.cvtColor(o,cv2.COLOR_BGRA2RGBA)).save(D+f'book_{k}.webp',quality=93,method=6); row.append(o[...,:3])
cv2.imwrite(A+'covers.png',np.vstack([np.hstack(row[:5]),np.hstack(row[5:]+[br[...,:3].astype(np.uint8)])]))
