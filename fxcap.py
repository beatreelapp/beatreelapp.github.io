# short windows of the tutorials to look at and measure; the archive is encrypted, nothing of other people is readable on the repo
import asyncio,shutil,subprocess,os
from TikTokApi import TikTokApi
V={'7698387876291071252':('hamproject016',[('cross1',126),('chosoend',-19)]),
'7718061390367411508':('wanzenn',[('cold1',64),('doubles1',74),('yamalend',-19)]),
'7716215573381713173':('hamproject016',[('smear1',25),('wolfend',-19)]),
'7718803614801726727':('wanzenn',[('puzzle1',94),('wolf2end',-19)]),
'7719949255217040670':('xisop.tfx',[('cube1',50),('whit1',82)]),
'7722286724553985294':('swagtour',[('cube2',106)]),
'7713244372304678145':('hamproject016',[('mansion1',98),('billieend',-19)]),
'7720521782381301000':('popo_hrtz',[('echo1',9),('imit0',0),('imitend',-19)]),
'7713911135296097544':('kyhfx',[('aripple1',18)]),
'7720240413340093704':('kyhfx',[('aripple2',40),('luciaend',-19),('lucia0',0)]),
'7718644468160679174':('anime_blur_official',[('square1',45)]),
'7719700765077441793':('chocolateedt_',[('lucia2',0),('lucia2end',-19)]),
'7720286345481948438':('demonslayereditz_1',[('ural0',0),('uralend',-19)]),
'7716241820992457987':('demonslayereditz_1',[('imit2',0),('imit2end',-19)]),
'7720661589187104008':('wanzenn',[('kaiser0',0),('strobe1',156),('kaiserend',-19)]),
'7675757859308686600':('wanzenn',[('chill1',0),('chill1end',-19)]),
'7715362618487115047':('xj.edits_',[('chill2',0),('chill2end',-19)]),
'7718726136821239060':('gen_z.capcut',[('genz0',0),('genzend',-19)]),
'7721051618757676310':('nq_tutorials',[('manga0',0),('mangaend',-19)])}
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
    for n,t in W:subprocess.run(['ffmpeg','-v','error','-y','-ss' if t>=0 else '-sseof',str(t),'-i',k+'.mp4','-t','20','-an','-vf','scale=540:-2','-c:v','libx264','-preset','fast','-crf','19','w/%s_%s.mp4'%(n,k[-6:])])
