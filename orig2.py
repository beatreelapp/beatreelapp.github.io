# which video of the account is the edit shown at the start of the tutorial: compare pictures. Output encrypted
import subprocess,os,json,numpy as np,time
from concurrent.futures import ThreadPoolExecutor
os.makedirs('w',exist_ok=True);os.makedirs('out',exist_ok=True);t0=time.time()
L=[('demonslayereditz_1','7712174548598164758','crop=400:400:88:184',12),('ketikajazan','7712458870865530133','crop=490:488:42:142',12)];U='orvem'
def dl(by,i):
    f=i+'.mp4';r=subprocess.run(['yt-dlp','-q','-f','mp4/best','-o',f,'https://www.tiktok.com/@%s/video/%s'%(by,i)],capture_output=True,text=True);return f if os.path.exists(f) else None
def fr(f,vf,T=None):
    r=subprocess.run(['ffmpeg','-v','error','-i',f]+(['-t',str(T)] if T else [])+['-vf',vf+'fps=10,scale=24:24','-f','rawvideo','-pix_fmt','gray','-'],capture_output=True).stdout
    a=np.frombuffer(r,np.uint8).reshape(-1,576).astype(np.float32);a=a[a.std(1)>8];a=a-a.mean(1,keepdims=True);return a/(np.linalg.norm(a,axis=1,keepdims=True)+1e-3)
S=[fr(dl(b,i),c+',',T) for b,i,c,T in L]
r=subprocess.run(['yt-dlp','--flat-playlist','-J','https://www.tiktok.com/@'+U],capture_output=True,text=True);E=json.loads(r.stdout)['entries'];lt=int(L[0][1])>>32
C=[str(e['id']) for e in E if 0<lt-(int(e['id'])>>32)<40*86400];print('candidates',len(C),round(time.time()-t0),flush=True)
def one(i):
    f=dl(U,i)
    if not f:return None
    a=np.maximum.reduce([0]) if 0 else None;B=[]
    w,h=map(int,subprocess.run(['ffprobe','-v','error','-select_streams','v:0','-show_entries','stream=width,height','-of','csv=p=0',f],capture_output=True,text=True).stdout.strip().rstrip(',').split(',')[:2])
    for vf in ('',"crop='min(iw,ih)':'min(iw,ih)',"):
        a=fr(f,vf);B.append([round(float((s@a.T).max(1).mean()),3) for s in S])
    return i,w,h,[max(x) for x in zip(*B)]
with ThreadPoolExecutor(6) as p:Q=[q for q in p.map(one,C) if q]
Q.sort(key=lambda q:-max(q[3]))
for q in Q[:6]:print('match',q,round(time.time()-t0),flush=True)
for n in range(len(L)):
    b=max(Q,key=lambda q:q[3][n]);print('best',n,b,flush=True);os.system('cp %s.mp4 w/best%d_%s.mp4'%(b[0],n,b[0]))
json.dump(Q,open('w/Q.json','w'));print('done',round(time.time()-t0))
