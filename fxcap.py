# short windows of the tutorials to look at and measure; the archive is encrypted, nothing of other people is readable on the repo
import asyncio,shutil,subprocess,os
from TikTokApi import TikTokApi
V={'7716644757971209493':('gen_z.capcut',[('nA',12),('nA2',32)]),
'7708794787066957076':('hamproject016',[('nB',106)]),
'7720521782381301000':('popo_hrtz',[('nC',116)]),
'7703217991370018056':('wanzenn',[('nD',76),('nD2',108)]),
'7707671959680666898':('wanzenn',[('nE',142)]),
'7718053938058218758':('hamproject016',[('nF',88)])}
os.makedirs('w',exist_ok=True);os.makedirs('out',exist_ok=True)
async def dl(k,by,i):
    for n in range(2):
        try:
            async with TikTokApi() as api:
                await api.create_sessions(num_sessions=1,sleep_after=3,executable_path=shutil.which('google-chrome'),override_browser_args=['--headless']);v=api.video(url='https://www.tiktok.com/@%s/video/%s'%(by,i));await v.info();b=await v.bytes()
                if len(b)>20000:open(k+'.mp4','wb').write(b);return
        except Exception as e:print(k,n,str(e)[:90],flush=True);await asyncio.sleep(2)
for i,(by,W) in V.items():
    k=i;u='https://www.tiktok.com/@%s/video/%s'%(by,i);r=subprocess.run(['yt-dlp','-q','-f','mp4/best','-o',k+'.mp4',u],capture_output=True,text=True)
    if not os.path.exists(k+'.mp4'):print('yt',k,r.stderr[-120:]);asyncio.run(dl(k,by,i))
    if not os.path.exists(k+'.mp4'):print('none',k);continue
    print(k,os.path.getsize(k+'.mp4'),subprocess.run(['ffprobe','-v','error','-select_streams','v','-show_entries','stream=width,height,avg_frame_rate','-of','csv=p=0',k+'.mp4'],capture_output=True,text=True).stdout.strip(),flush=True)
    for n,t in W:subprocess.run(['ffmpeg','-v','error','-y','-ss',str(t),'-i',k+'.mp4','-t','20','-an','-vf','scale=540:-2','-c:v','libx264','-preset','fast','-crf','19','w/%s_%s.mp4'%(n,k[-6:])])
