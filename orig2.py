# for each tutorial: the tagged accounts, their videos before the tutorial, and which one is shown in it (ORB + homography, any layout). Contact sheets only, encrypted
import re,asyncio,shutil,subprocess,os,json,time,numpy as np,cv2
from TikTokApi import TikTokApi
from concurrent.futures import ThreadPoolExecutor,ProcessPoolExecutor
ALL=[('demonslayereditz_1', '7720286345481948438', 'Ural Mountains'), ('kyhfx', '7701285401033526536', 'bass'), ('kyhfx', '7695331165049326855', 'intro transition'), ('kyhfx', '7692467869132524818', 'original sound'), ('kyhfx', '7676881570522860807', 'depth style'), ('trendingcapcuttemplates', '7678381768751500566', 'shake'), ('kyhfx', '7684307005254782215', 'Lalisa'), ('kyhfx', '7678712632043441426', 'Raya'), ('anialltyn', '7721690670196378887', 'K-on character swap'), ('wanzenn', '7699136118960311560', ''), ('wanzenn', '7698687673258511624', 'ELA PEIDA TEKK'), ('wanzenn', '7672015935250763026', ''), ('ketikajazan', '7709018405424188673', 'Choso'), ('trendingcapcuttemplates', '7712444086858419495', 'transition'), ('demonslayereditz_1', '7716241820992457987', 'Imitadora Funk'), ('demonslayereditz_1', '7718817680257518870', 'Toc Toc'), ('wanzenn', '7691298484288294152', ''), ('demonslayereditz_1', '7714396628010093827', 'Stolen from each other'), ('demonslayereditz_1', '7708829798377770262', 'Bisou'), ('kyhfx', '7694633744682044680', 'roses'), ('kyhfx', '7713193686703623442', 'gta 6'), ('demonslayereditz_1', '7715522151536676118', 'No Signal Funk'), ('latesttrendingcapcuts', '7702114451415158038', 'Imitadora'), ('demonslayereditz_1', '7718425637651811606', 'Relax'), ('wanzenn', '7715834874011094279', 'Gojo'), ('xj.edits_', '7715362618487115047', 'Chill Shake'), ('kagurakhunnn', '7689729171152522497', 'Angry and Calm'), ('wanzenn', '7685700584975928583', '')]
SH=int(os.environ['SHARD']);NM={i:n for _,i,n in ALL};T=[(b,i) for b,i,_ in ALL[SH::4]]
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
        if time.time()-t0>17*60:print('time over');break
        lf=dl((by,i,'mp4/best'));lt=int(i)>>32;C=[]
        for u in G.get(i,[]):
            P=[x for x in prof.get(u,[]) if x['id'].isdigit() and 0<lt-(int(x['id'])>>32)<240*86400];P.sort(key=lambda x:-int(x['id']));W=[w for w in re.findall(r'\w{4,}',(NM.get(i) or '').lower()) if w not in('edit','trend','shake','slowed','original','sound')];nm=lambda x:any(w in ((x['desc'] or '')+' '+(x['mus'] or '')).lower() for w in W);A=[x for x in P if nm(x)][:12];C+=[dict(x,u=u,named=1) for x in A]+[dict(x,u=u,named=0) for x in P if x not in A][:22]
        if not lf or not C:res.append(dict(les=i,by=by,why='no lesson or no videos',n=len(C),tags=len(G.get(i,[]))));print(n,'none',bool(lf),len(C),len(G.get(i,[])),flush=True);continue
        F=list(tp.map(dl,[(c['u'],c['id'],'worst[ext=mp4]/mp4/best') for c in C]));K=[(c,f) for c,f in zip(C,F) if f]
        S=list(pp.map(score,[(lf,f) for _,f in K]));Z=sorted(zip(S,K),key=lambda z:(-z[0][0],-z[0][2]))
        (h,m,t),(c,f)=Z[0];res.append(dict(les=i,by=by,best=c,hit=h,of=m,tot=t,top=[[z[0],z[1][0]] for z in Z[:4]],n=len(K)));print(n,'hit',h,'/',m,'second',Z[1][0] if len(Z)>1 else None,'of',len(K),round(time.time()-t0),flush=True)
        subprocess.run(['ffmpeg','-v','error','-y','-i',f,'-vf','fps=3,scale=140:-2,tile=14x5','-frames:v','1','-q:v','4','w/%02d_%s.jpg'%(n,c['id'])])
        json.dump(res,open('w/res.json','w'),ensure_ascii=False)
json.dump(res,open('w/res.json','w'),ensure_ascii=False);print('done',round(time.time()-t0))
