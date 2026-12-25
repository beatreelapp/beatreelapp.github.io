import asyncio,shutil,subprocess,os,json,numpy as np
from TikTokApi import TikTokApi
V={'genz':('gen_z.capcut','7718726136821239060',172.5,[26,31,37,42,48,59,64,70,76,80,85,92,100,107,111,115,122,134,139,146]),
'billie':('hamproject016','7713244372304678145',153,[24,27,30,34,42,46,53,55,62,69,74,79,82,88,94,98,103,110,120,126,131,136,144,148]),
'yamal':('wanzenn','7718061390367411508',101.5,[3,6,8,12,24,30,36,41,47,56,63,65,69,73,78,82,90,94,97,99]),
'wyw':('wanzenn','7698316658712120594',107,[4,20,24,27,30,34,38,43,49,54,60,65,69,74,80,86,89,93,97,101]),
'wolf':('hamproject016','7716215573381713173',153,[28,30,34,39,45,51,56,61,69,72,75,80,85,90,99,108,115,122,131,136,141]),
'stretch':('nq_tutorials','7713595378792287510',0,[8,13,17,21,26,30,35,39])}
os.makedirs('out',exist_ok=True)
async def ses(api):await api.create_sessions(num_sessions=1,sleep_after=3,executable_path=shutil.which('google-chrome'),override_browser_args=['--headless'])
async def dl(k,by,i):
    for n in range(3):
        try:
            async with TikTokApi() as api:
                await ses(api);v=api.video(url='https://www.tiktok.com/@%s/video/%s'%(by,i));await v.info();b=await v.bytes()
                if len(b)>20000:open(k+'.mp4','wb').write(b);return True
        except Exception as e:print(k,n,str(e)[:90],flush=True);await asyncio.sleep(2)
    return False
for k,(by,i,t0,T) in V.items():
    u='https://www.tiktok.com/@%s/video/%s'%(by,i);r=subprocess.run(['yt-dlp','-q','-f','mp4/best','-o',k+'.mp4',u],capture_output=True,text=True)
    if not os.path.exists(k+'.mp4'):print('yt',k,r.stderr[-120:]);asyncio.run(dl(k,by,i))
    if not os.path.exists(k+'.mp4'):continue
    D=float(subprocess.run(['ffprobe','-v','error','-show_entries','format=duration','-of','csv=p=0',k+'.mp4'],capture_output=True,text=True).stdout or 0);print(k,D,os.path.getsize(k+'.mp4'),flush=True)
    ff=lambda *a:subprocess.run(['ffmpeg','-v','error','-y']+list(map(str,a)))
    ff('-ss',t0,'-i',k+'.mp4','-t',18,'-vf','fps=10,scale=200:-2,tile=12x15','-frames:v',1,'-q:v',4,'out/%s_res.jpg'%k)
    ff('-ss',t0,'-i',k+'.mp4','-t',18,'-ac',1,'-ar',22050,'out/%s.wav'%k)
    for a,t in enumerate(T):ff('-ss',t,'-i',k+'.mp4','-frames:v',1,'-vf','scale=360:-2','s_%s_%02d.jpg'%(k,a))
    ff('-pattern_type','glob','-i','s_%s_*.jpg'%k,'-vf','tile=6x4','-frames:v',1,'-q:v',4,'out/%s_set.jpg'%k)
    W,H=96,96;r=subprocess.run(['ffmpeg','-v','error','-ss',str(t0),'-i',k+'.mp4','-t','18','-vf','fps=30,scale=%d:%d'%(W,H),'-f','rawvideo','-pix_fmt','gray','-'],capture_output=True).stdout
    a=np.frombuffer(r,np.uint8).reshape(-1,H,W).astype(np.float32);z=a[:,8:-8,8:-8].reshape(len(a),-1);q=z-z.mean(1,keepdims=True);q/=np.linalg.norm(q,axis=1,keepdims=True)+1e-3
    json.dump(dict(y=[round(float(v),1) for v in z.mean(1)],sd=[round(float(v),1) for v in z.std(1)],c=[0]+[round(1-float((q[i]*q[i-1]).sum()),3) for i in range(1,len(q))],m=[0]+[round(float(np.abs(z[i]-z[i-1]).mean()),1) for i in range(1,len(z))]),open('out/%s.json'%k,'w'))
