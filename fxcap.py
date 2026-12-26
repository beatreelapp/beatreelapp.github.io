# short windows of the tutorials to look at and measure; the archive is encrypted, nothing of other people is readable on the repo
import asyncio,shutil,subprocess,os
from TikTokApi import TikTokApi
V={'7698687673258511624':('wanzenn',[('pA',168),('pA2',0)]),
'7698316658712120594':('wanzenn',[('pB',64),('pB2',80),('pB3',99),('pB0',0)]),
'7716644757971209493':('gen_z.capcut',[('pC',54),('pC2',110)]),
'7698022789625711880':('wanzenn',[('pD',85),('pD2',104)]),
'7720521782381301000':('popo_hrtz',[('jA',126),('jA2',208),('jA3',232),('jA0',0)]),
'7716185848143760648':('popo_hrtz',[('jB',30),('jB2',48),('jB3',118),('jB0',0)]),
'7711926843544194334':('inxky.cc',[('vA',0),('vA2',56),('vA3',76),('vA4',96),('vA5',120)]),
'7719322498524876045':('inxky.cc',[('vB',0),('vB2',84),('vB3',136)]),
'7716951635007687937':('hamproject016',[('vC',0),('vC2',42),('vC3',145)]),
'7689523609349491988':('kyvnme',[('vD',0),('vD2',74)])}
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
