# Makes every sound of the room. The opening window and the gear are synthesised; the rest is cut and mixed from the free
# recordings in tools/recordings (sources and licences: docs/SOUNDS.md).
# Usage: python3 tools/make_sounds.py app/src/main/res/raw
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
def save(n,x,peak,loop=False):
    x=x-x.mean()
    if not loop: k=int(.004*SR); x[:k]*=np.linspace(0,1,k); k=int(.04*SR); x[-k:]*=np.linspace(1,0,k)
    x=np.tanh(1.2*x/np.abs(x).max()); x*=peak/np.abs(x).max()
    p=f'{out}/{n}'
    subprocess.run(['ffmpeg','-v','error','-y','-f','s16le','-ar',str(SR),'-ac','1','-i','-','-c:a','libvorbis','-q:a','5',p+'.ogg'],input=(x*32767).astype('<i2').tobytes(),check=True)
# 2 window: soft hinge squeak
d=.85;T=t(d); f=lambda p:330+190*np.sin(np.pi*p/.8)**2+25*np.sin(2*np.pi*7*p)
ex=stick(d,f,.03)*np.interp(T,[0,.1,.3,.42,.6,.8],[0,.8,.5,.75,.5,0])
save('window',room(lp(modes(ex,[(620,18,.8),(980,26,1.),(1480,30,.6),(2150,34,.25)]),3200),.3),.26)
# 3 gear: a run of small ratchet ticks
d=.8;T=t(d);ex=np.zeros(len(T))
for k,p in enumerate(np.cumsum(np.r_[.02,np.linspace(.052,.1,9)])):
    i=int(p*SR); n=int(.0015*SR); ex[i:i+n]+=rng.normal(0,1,n)*(1 if k%2 else .7)
save('gear',room(modes(ex,[(1250,28,.7),(2180,40,.6),(3420,50,.35),(410,10,.8)]),.2),.34)

here=os.path.join(os.path.dirname(os.path.abspath(__file__)),'recordings')
def rec(name,a=0.,b=None,speed=1.):
    "a cut of a recording, seconds a..b, level 1; speed below 1 is slower and lower"
    raw=subprocess.run(['ffmpeg','-v','error','-i',f'{here}/{name}','-ac','1','-ar',str(SR),'-f','f32le','-'],capture_output=True,check=True).stdout
    x=np.frombuffer(raw,'<f4').astype(float)[int(a*SR):None if b is None else int(b*SR)]
    if speed!=1: x=np.interp(np.arange(0,len(x)-1,speed),np.arange(len(x)),x)
    return x/np.abs(x).max()
def shape(x,ts,gs): return x*np.interp(np.arange(len(x))/SR,ts,gs)
def mix(d,*parts):
    "parts are (start, gain, sound)"
    y=np.zeros(int(d*SR))
    for at,g,x in parts:
        i=int(at*SR); n=min(len(x),len(y)-i); y[i:i+n]+=g*x[:n]
    return y
def ring(x,over=.25):
    "closes a cut into a seamless loop: its end is folded into its start with equal power"
    k=int(over*SR); a=np.linspace(0,np.pi/2,k); y=x[:-k].copy(); y[:k]=y[:k]*np.sin(a)+x[-k:]*np.cos(a); return y
def warm(x,f=5200): return lp(x,f,1)
# 4 shelf_move: wood dragged over wood, with the groan of an old door; loops for as long as the shelf travels
rub=rec('drawer-wood.mp3',.2,.74,.62); rub=ring(np.r_[ring(rub,.1),ring(rub[::-1],.1),ring(rub,.1)],.3)
d=len(rub)/SR; k=int(.12*SR)
groan=rec('Door-Creak-Short.ogg',.3,.88,.6); groan=shape(groan,[0,.1,.75,.96],[0,1,1,0])
creak=rec('door-creak.wav',.3,.8,.55); creak=shape(creak,[0,.12,.6,.9],[0,1,.8,0])
y=mix(d,(0,.75,warm(rub,2600)),(.12,.5,warm(groan,3200)),(max(0,d-1.15),.22,warm(creak,2200)))
save('shelf_move',y,.5,loop=True)
# 5 shelf_stop: the shelf comes to rest against its frame
save('shelf_stop',room(mix(.75,(0,.45,warm(rec('drawer-wood.mp3',.79,1.3,.72),3000)),(.02,.6,warm(rec('door-close-1.wav',.17,.6,.72),1900))),.22),.55)
# 6 lamp: the little chain is drawn, then the brass switch snaps over; the two directions differ, as they do in a real one
chain=lambda s:shape(rec('chain-rattle.mp3',1.0,1.22,s),[0,.03,.12,.17],[0,1,.6,0])
save('lamp_on',room(mix(.62,(0,.16,chain(1.15)),(.10,.85,warm(shape(rec('switch-lamp.mp3',.04,.255,.78),[0,.2,.27],[1,1,0]),6000)),(.10,.35,warm(rec('Switch-Breaker-Household.ogg',.09,.45,.8),2400))),.12),.45)
save('lamp_off',room(mix(.6,(0,.13,chain(1.3)),(.08,.85,warm(rec('switch-lamp.mp3',.27,.58,.7),4800)),(.12,.3,warm(rec('Switch-Breaker-Household.ogg',.09,.4,.68),1900))),.12),.42)
# 7 cover: the board and spine give, then a leaf is lifted and laid over
save('cover',room(mix(1.95,(0,1.,rec('book-open.mp3',.03,1.2)),(.78,.62,warm(rec('page-turn.mp3',.05,1.1),9000))),.1,.2),.5)
# 8 ash: the cigar is pressed and twisted in the brass tray; the ember crackles and hisses out
grind=shape(rec('hands-rub.mp3',1.5,2.02,.8),[0,.08,.2,.33,.46,.62],[0,1,.45,1,.5,0])
hiss=shape(rec('water-sizzle.mp3',.05,1.1),[0,.05,.3,.95],[0,1,.35,0])
save('ash',room(mix(1.75,(0,.8,warm(grind,3800)),(.12,.32,bp(hiss,900,7500)),(.45,.5,warm(rec('match-light.mp3',.85,1.75),7000)),(.42,.5,warm(grind,3000))),.12),.45)
# 9 tick: a pocket watch held to the ear, five beats a second; loops
one=rec('stopwatch-tick.mp3',.08,.27); one*=np.exp(-np.arange(len(one))/SR/.03); tick=one+.5*warm(one,900); tock=warm(rec('stopwatch-tick.mp3',.08,.27,.86),4200); tock*=np.exp(-np.arange(len(tock))/SR/.035)
y=np.zeros(int(2*SR))
for k in range(10):
    x=(tick if k%2==0 else .85*tock)*rng.uniform(.9,1.); i=int(k*.2*SR); n=min(len(x),int(.19*SR)); y[i:i+n]+=x[:n]*np.r_[np.ones(n-400),np.linspace(1,0,400)]
save('tick',y,.5,loop=True)
# 10 crow, wings
save('crow',room(warm(rec('crow-caw.mp3',0,1.45,.95),4200),.25),.26)
save('wings',room(shape(warm(rec('wings-flap.mp3',.05,1.5,.9),5000),[0,.05,.8,1.6],[0,1,.8,0]),.2),.36)
# 11 window_close: the leaves swing home and meet with a small wooden knock, the old latch dropping behind them
swing=shape(warm(rec('door-creak.wav',.3,.62,1.25),3000),[0,.04,.16,.25],[0,1,.7,0])
knock=warm(rec('door-close-1.wav',.17,.6,1.12),2600); latch=warm(shape(rec('Switch-Breaker-Household.ogg',.09,.3,1.1),[0,.1,.19],[1,.6,0]),4200)
save('window_close',room(mix(.62,(0,.6,swing),(.20,.8,knock),(.27,.20,latch)),.2,.2),.42)
