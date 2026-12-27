# for each tutorial: the tagged accounts, their videos before the tutorial, and which one is shown in it (ORB + homography, any layout). Contact sheets only, encrypted
import asyncio,shutil,subprocess,os,json,time,numpy as np,cv2
from TikTokApi import TikTokApi
from concurrent.futures import ThreadPoolExecutor,ProcessPoolExecutor
T=[('xj.edits_','7696838535696977174'),('xj.edits_','7693246002781818134'),('wanzenn','7664996449398099218'),('demonslayereditz_1','7718061461284687126'),('wanzenn','7696538457031625991'),('amd_vfx','7697001056600870152'),('wanzenn','7681696864076451079'),('popo_hrtz','7713970094975634706'),('wanzenn','7667599067983121672'),('wanzenn','7673552516835101959'),('demonslayereditz_1','7707290738228317462'),('demonslayereditz_1','7674261272367549728'),('amd_vfx','7714736350653664530'),('wanzenn','7691298484288294152'),('trendingcapcuttemplates','7712444086858419495'),('xj.edits_','7707283937835388182')]
for d in('w','out','v'):os.makedirs(d,exist_ok=True)
t0=time.time();cv2.setNumThreads(1);SKIP={'capcut'}
async def tags():
    r={}
    async with TikTokApi() as api:
        await api.create_sessions(num_sessions=1,sleep_after=3,executable_path=shutil.which('google-chrome'),override_browser_args=['--headless'])
        for by,i in T:
            for n in range(3):
                try:
                    d=await api.video(url='https://www.tiktok.com/@%s/video/%s'%(by,i)).info();r[i]=[x.get('userUniqueId') for x in d.get('textExtra') or [] if x.get('userUniqueId')];break
                except Exception as e:await asyncio.sleep(2)
    return r
def dl(a):
    by,i,q=a;f='v/%s.mp4'%i
    if os.path.exists(f):return f
    try:subprocess.run(['yt-dlp','-q','-f',q,'-o',f,'https://www.tiktok.com/@%s/video/%s'%(by,i)],capture_output=True,timeout=120)
    except Exception:pass
    return f if os.path.exists(f) else None
def feats(f,w,n,parts=(('0',999),)):
    O=cv2.ORB_create(n,fastThreshold=10);R=[]
    for ss,t in parts:
        r=subprocess.run(['ffmpeg','-v','error']+(['-sseof',ss] if ss[0]=='-' else ['-ss',ss])+['-i',f,'-t',str(t),'-vf','fps=2,scale=%d:-2'%w,'-f','image2pipe','-c:v','mjpeg','-q:v','3','-'],capture_output=True).stdout
        for b in r.split(b'\xff\xd9')[:-1]:
            im=cv2.imdecode(np.frombuffer(b+b'\xff\xd9',np.uint8),0)
            if im is None:continue
            k,d=O.detectAndCompute(im,None)
            if d is not None and len(k)>30:R.append((np.float32([p.pt for p in k]),d))
    return R
def score(a):
    lf,cf=a;L=feats(lf,480,1200,(('0',14),('-14',14)));C=feats(cf,320,500);M=cv2.BFMatcher(cv2.NORM_HAMMING);hit=0;tot=0
    for p,d in C:
        best=0
        for q,e in L:
            g=[m[0] for m in M.knnMatch(d,e,k=2) if len(m)==2 and m[0].distance<.75*m[1].distance]
            if len(g)<14:continue
            H,s=cv2.estimateAffinePartial2D(p[[m.queryIdx for m in g]],q[[m.trainIdx for m in g]],ransacReprojThreshold=5)
            if s is not None:best=max(best,int(s.sum()))
        hit+=best>=14;tot+=best
    return hit,len(C),tot
G=asyncio.run(tags());print('tags',len(G),round(time.time()-t0),flush=True);prof={};res=[]
def profile(u):
    r=subprocess.run(['yt-dlp','--flat-playlist','-J','https://www.tiktok.com/@'+u],capture_output=True,text=True,timeout=240)
    return [dict(id=str(e.get('id')),desc=e.get('title') or '',likes=e.get('like_count') or 0,dur=e.get('duration'),mus=e.get('track')) for e in (json.loads(r.stdout).get('entries') or [])] if r.returncode==0 else []
us=sorted({u for v in G.values() for u in v if u not in SKIP})
with ThreadPoolExecutor(4) as p:prof=dict(zip(us,p.map(profile,us)))
print('profiles',[(len(v)) for v in prof.values()],round(time.time()-t0),flush=True)
with ProcessPoolExecutor(4) as pp, ThreadPoolExecutor(8) as tp:
    for n,(by,i) in enumerate(T):
        if time.time()-t0>24*60:print('time over');break
        lf=dl((by,i,'mp4/best'));lt=int(i)>>32;C=[]
        for u in G.get(i,[]):
            P=[x for x in prof.get(u,[]) if x['id'].isdigit() and 0<lt-(int(x['id'])>>32)<120*86400];P.sort(key=lambda x:-int(x['id']));C+=[dict(x,u=u) for x in P[:35]]
        if not lf or not C:res.append(dict(les=i,by=by,why='no lesson or no videos',n=len(C),tags=len(G.get(i,[]))));print(n,'none',bool(lf),len(C),len(G.get(i,[])),flush=True);continue
        F=list(tp.map(dl,[(c['u'],c['id'],'worst[ext=mp4]/mp4/best') for c in C]));K=[(c,f) for c,f in zip(C,F) if f]
        S=list(pp.map(score,[(lf,f) for _,f in K]));Z=sorted(zip(S,K),key=lambda z:(-z[0][0],-z[0][2]))
        (h,m,t),(c,f)=Z[0];res.append(dict(les=i,by=by,best=c,hit=h,of=m,tot=t,second=Z[1][0] if len(Z)>1 else None,n=len(K)));print(n,'hit',h,'/',m,'second',Z[1][0] if len(Z)>1 else None,'of',len(K),round(time.time()-t0),flush=True)
        subprocess.run(['ffmpeg','-v','error','-y','-i',f,'-vf','fps=3,scale=140:-2,tile=14x5','-frames:v','1','-q:v','4','w/%02d_%s.jpg'%(n,c['id'])])
        json.dump(res,open('w/res.json','w'),ensure_ascii=False)
json.dump(res,open('w/res.json','w'),ensure_ascii=False);print('done',round(time.time()-t0))
