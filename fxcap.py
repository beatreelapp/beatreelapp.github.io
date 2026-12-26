# short windows of the tutorials to look at and measure; the archive is encrypted, nothing of other people is readable on the repo
import asyncio,shutil,subprocess,os
from TikTokApi import TikTokApi
V={'7720284445395143975':('slyde.tutorials',[('shakeA',11),('shakeB',34)]),
'7691011083196173590':('crucian31_eng',[('shakeC',27)]),
'7720697755894549783':('crucian31_eng',[('shakeD',0),('shakeE',11)]),
'7718809969180593441':('slyde.tutorials',[('shakeF',9)]),
'7715834874011094279':('wanzenn',[('shakeG',149)]),
'7715362618487115047':('xj.edits_',[('shakeH',12)]),
'7717362067660885270':('crucian31_eng',[('shakeI',10)]),
'7720137630901456129':('dgtemplate_',[('shakeJ',62)]),
'7718842833305652519':('xj.edits_',[('shakeK',8)]),
'7719311116844715303':('slyde.tutorials',[('shakeL',27)]),
'7711719823381761302':('trendingcapcuttemplates',[('shakeM',10)]),
'7696610388678413601':('alexander_eng20',[('tremble',36)]),
'7698316658712120594':('wanzenn',[('bglow',78)]),
'7706566196514082070':('latesttrendingcapcuts',[('glowA',70)]),
'7716644757971209493':('gen_z.capcut',[('glowB',68)]),
'7713744477403352359':('alexander_eng20',[('glowC',52)]),
'7707283937835388182':('xj.edits_',[('pullout',31)])}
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
