# short windows of the tutorials to look at and measure; the archive is encrypted, nothing of other people is readable on the repo
import asyncio,shutil,subprocess,os
from TikTokApi import TikTokApi
V={'7698022789625711880':('wanzenn',[('mix',40),('vblur',78),('shake',109),('wide',160)]),
'7678381768751500566':('trendingcapcuttemplates',[('shake',9),('ripple',29),('glitch',42),('mblur',48)]),
'7695049746691509525':('hamproject016',[('shake',106)]),
'7697282931450039570':('rubynietut',[('ripple',92)]),
'7696895808179948833':('lil.nzo.mp4',[('glow',26),('ripple',46)]),
'7713244372304678145':('hamproject016',[('ripple',116)]),
'7720286345481948438':('demonslayereditz_1',[('flash',73),('mblur',118)]),
'7707290738228317462':('demonslayereditz_1',[('mblur',75)]),
'7716951635007687937':('hamproject016',[('slide',56),('mblur',78)]),
'7703867025478667552':('bohitocapcutedits',[('omni',18)]),
'7720661589187104008':('wanzenn',[('omni',105),('glitch',179),('trall',190)]),
'7674261272367549728':('demonslayereditz_1',[('omni',67)]),
'7698687673258511624':('wanzenn',[('wide',235),('mix',263)]),
'7713911135296097544':('kyhfx',[('flash',35)]),
'7716577040207695112':('wanzenn',[('flash',75)]),
'7714868162730282254':('inxky.cc',[('glow',92)]),
'7717713759971675431':('trendingcapcuttemplates',[('bflash',138),('glow',155)]),
'7679860997514988831':('dimifx1',[('glow',99)]),
'7716215573381713173':('hamproject016',[('glitch',95)]),
'7712487365255826695':('wanzenn',[('glitch',55),('pullin',166),('pullout',182)]),
'7708011296410619157':('ds_template',[('slide',201)]),
'7716241820992457987':('demonslayereditz_1',[('slide',64)]),
'7683149265744481544':('rubynietut',[('slide',43)]),
'7719543330580827444':('hamproject016',[('spin',25)]),
'7714486401294667041':('slyde.tutorials',[('spin',10)]),
'7697001056600870152':('amd_vfx',[('trall',36),('glitch',135)]),
'7701468897685343508':('nicano.biz',[('vblur',11)]),
'7698387876291071252':('hamproject016',[('oblique',139)]),
'7708794787066957076':('hamproject016',[('oblique',116)]),
'7677616158140534036':('hamproject016',[('pullin',119)])}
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
