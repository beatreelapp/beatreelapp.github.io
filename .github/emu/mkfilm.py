import numpy as np,subprocess,sys
W,H,F=640,360,30;rng=np.random.default_rng(5);N=14;L=51;K=[17+(i*7)%19 for i in range(N)]
p=subprocess.Popen(['ffmpeg','-v','error','-y','-f','rawvideo','-pix_fmt','rgb24','-s','%dx%d'%(W,H),'-r','30','-i','-','-c:v','libx264','-crf','20','-g','30','-pix_fmt','yuv420p',sys.argv[1]],stdin=subprocess.PIPE)
yy,xx=np.mgrid[0:H,0:W]
for s in range(N):
    c=rng.integers(40,200,3);f=rng.uniform(.008,.03,2);ph=rng.uniform(0,6);bg=np.clip(c+38*np.sin(xx*f[0]+ph)[...,None]+30*np.sin(yy*f[1]*1.7+ph)[...,None],0,255);col=255-c;up=s%2
    tex=(rng.integers(0,2,(6,6))*110-55).repeat(20,0).repeat(20,1)
    for k in range(L):
        t=k;h=K[s];x=40+min(t,h)*(430/h) if not up else 250;y=120 if not up else 230-min(t,h)*(210/h)
        im=bg.copy();x0,y0=int(x),int(y);im[y0:y0+120,x0:x0+120]=np.clip(col+tex[...,None],0,255)[:H-y0]
        if s%3==0 and k in(h,h+1):g=im.mean(2);im=np.where((g>g.mean())[...,None],250,5).repeat(3,2)
        elif s%3==1 and k in(h,h+1,h+2):im=im*.35+255*.65
        p.stdin.write(im.astype(np.uint8).tobytes())
p.stdin.close();p.wait();print([round(s*L/F+K[s]/F,3) for s in range(N)])
