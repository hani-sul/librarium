# Synthesises the five sounds. No samples used: everything is generated here.
import numpy as np, sys, subprocess, os
from scipy.signal import butter, sosfilt, lfilter
SR=44100; rng=np.random.default_rng(7); out=sys.argv[1]
def t(d): return np.arange(int(d*SR))/SR
def bp(x,a,b,o=2): return sosfilt(butter(o,[a,b],'band',fs=SR,output='sos'),x)
def lp(x,f,o=2): return sosfilt(butter(o,f,'low',fs=SR,output='sos'),x)
def modes(ex,ms):
    y=np.zeros_like(ex)
    for f,q,g in ms:
        r=np.exp(-np.pi*f/q/SR); w=2*np.pi*f/SR
        y+=g*lfilter([1-r],[1,-2*r*np.cos(w),r*r],ex)
    return y
def stick(d,rate,jit=.25):
    "stick-slip pulse train; rate(t) in Hz"
    x=np.zeros(int(d*SR)); p=0.
    while p<d:
        i=int(p*SR); x[i]+=rng.uniform(.5,1.); p+=max(1/SR,(1+rng.normal(0,jit))/max(rate(p),5))
    return x
def room(x,wet=.18,d=.25):
    n=int(d*SR); ir=rng.normal(0,1,n)*np.exp(-np.arange(n)/SR/.06); ir=lp(ir,2500); ir/=np.sqrt((ir**2).sum())
    return x+wet*np.convolve(x,ir)[:len(x)]
def save(n,x,peak):
    x=x-x.mean(); k=int(.004*SR); x[:k]*=np.linspace(0,1,k); k=int(.04*SR); x[-k:]*=np.linspace(1,0,k)
    x=np.tanh(1.2*x/np.abs(x).max()); x*=peak/np.abs(x).max()
    p=f'{out}/{n}'
    subprocess.run(['ffmpeg','-v','error','-y','-f','s16le','-ar',str(SR),'-ac','1','-i','-','-c:a','libvorbis','-q:a','5',p+'.ogg'],input=(x*32767).astype('<i2').tobytes(),check=True)
wood=[(92,9,1.),(147,11,.9),(231,14,.7),(318,16,.5),(470,20,.35),(690,24,.22),(1040,26,.1)]
# 1 shelf: heavy cellar door, groan then thud
d=.92;T=t(d); g=stick(d,lambda p:42+38*np.sin(np.pi*min(p/.62,1))+9*np.sin(2*np.pi*5*p),.1)*np.interp(T,[0,.08,.45,.62,.7],[0,1,.8,.35,0])
rub=lp(rng.normal(0,1,len(T)),420)*np.interp(T,[0,.1,.55,.68],[0,.5,.35,0])*.05
th=np.zeros(len(T)); i=int(.64*SR); n=int(.02*SR); th[i:i+n]=np.hanning(n)*3
save('shelf',room(modes(g+rub,wood)+modes(th,[(62,5,2.6),(98,7,2),(163,9,1),(290,12,.4)]),.3),.55)
# 2 window: soft hinge squeak
d=.85;T=t(d); f=lambda p:330+190*np.sin(np.pi*p/.8)**2+25*np.sin(2*np.pi*7*p)
ex=stick(d,f,.03)*np.interp(T,[0,.1,.3,.42,.6,.8],[0,.8,.5,.75,.5,0])
save('window',room(lp(modes(ex,[(620,18,.8),(980,26,1.),(1480,30,.6),(2150,34,.25)]),3200),.3),.26)
# 3 gear: a run of small ratchet ticks
d=.8;T=t(d);ex=np.zeros(len(T))
for k,p in enumerate(np.cumsum(np.r_[.02,np.linspace(.052,.1,9)])):
    i=int(p*SR); n=int(.0015*SR); ex[i:i+n]+=rng.normal(0,1,n)*(1 if k%2 else .7)
save('gear',room(modes(ex,[(1250,28,.7),(2180,40,.6),(3420,50,.35),(410,10,.8)]),.2),.34)
# 4 lamp: pull-chain click, two transients
d=.2;T=t(d);ex=np.zeros(len(T))
for p,a in((.006,1.),(.062,.65)):
    i=int(p*SR); n=int(.001*SR); ex[i:i+n]+=rng.normal(0,1,n)*a
save('lamp',room(modes(ex,[(880,8,1.),(1900,14,.7),(3300,20,.4),(260,5,.8)]),.1),.4)
# 5 cover: leather creak + page whoosh + soft pat
d=.6;T=t(d); wh=bp(rng.normal(0,1,len(T)),500,3600)*np.interp(T,[0,.12,.26,.45],[0,.9,.6,0])**2
cr=modes(stick(d,lambda p:95+60*p,.3)*np.interp(T,[0,.03,.2,.3],[0,1,.4,0]),[(260,8,1),(540,12,.6),(910,14,.3)])
pat=np.zeros(len(T)); i=int(.4*SR); n=int(.012*SR); pat[i:i+n]=np.hanning(n); pat=modes(pat,[(110,4,1),(210,5,.6)])
nm=lambda a:a/np.abs(a).max()
save('cover',room(.5*nm(wh)+.4*nm(cr)+.6*nm(pat),.15),.4)
