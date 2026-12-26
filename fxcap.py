# short windows of the tutorials to look at and measure; the archive is encrypted, nothing of other people is readable on the repo
import asyncio,shutil,subprocess,os
from TikTokApi import TikTokApi
V={'7716185848143760648':('popo_hrtz',[('astral1',30),('astralend',-19)]),
'7712483753184087317':('hamproject016',[('astral2',204),('astral2end',-19)]),
'7721734325540048146':('lorax_edits_345',[('glass1',10),('glassend',-19)]),
'7714868162730282254':('inxky.cc',[('jag1',262),('jag0',0),('jagend',-19)]),
'7704703239433882898':('wanzenn',[('snow1',158),('snowend',-19)]),
'7690925794423573767':('wanzenn',[('rose1',100),('roseend',-19)]),
'7670933813169573138':('wanzenn',[('fire1',58),('fireend',-19)]),
'7667121398829108488':('capcut.ed1t5',[('car0',0),('carend',-19)]),
'7709702635342826770':('ezraed1t',[('four0',0),('fourend',-19)]),
'7683149265744481544':('rubynietut',[('str0',0),('str1',20),('str2',40),('str3',60),('str4',80),('strend',-19)]),
'7722137476617276680':('rubynietut',[('stra0',0),('stra1',20),('stra2',40),('stra3',60),('stra4',80),('straend',-19)]),
'7719543330580827444':('hamproject016',[('xm1',36),('xmend',-19)]),
'7718053938058218758':('hamproject016',[('shine1',106),('shineend',-19)]),
'7715047240364035336':('wanzenn',[('fback1',15),('fbackend',-19)]),
'7716577040207695112':('wanzenn',[('sslide1',145),('sslideend',-19)]),
'7719202319845330177':('hamproject016',[('comp1',132),('comp2',150),('compend',-19)]),
'7717713759971675431':('trendingcapcuttemplates',[('face0',0),('face1',50),('face2',70),('faceend',-19)]),
'7716951635007687937':('hamproject016',[('crash1',41),('crashend',-19)]),
'7719275893947927830':('demonslayereditz_1',[('rot1',50),('rotend',-19)]),
'7722332551104204038':('hamproject016',[('vib1',129),('vibend',-19)]),
'7653421660300692744':('wanzenn',[('reb1',149),('rebend',-19)]),
'7677616158140534036':('hamproject016',[('vortex1',100),('vortexend',-19)]),
'7695049746691509525':('hamproject016',[('bop0',0),('bopend',-19)])}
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
