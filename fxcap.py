# short windows of the tutorials to look at and measure; the archive is encrypted, nothing of other people is readable on the repo
import asyncio,shutil,subprocess,os
from TikTokApi import TikTokApi
V={'7699136118960311560':('wanzenn',[('hearts1',153),('canvas1',88),('end1',171)]),
'7666851689256848648':('wanzenn',[('hearts2',50)]),
'7707671959680666898':('wanzenn',[('hearts3',120)]),
'7698687673258511624':('wanzenn',[('canvas2',213),('player1',122)]),
'7693152309509098760':('wanzenn',[('canvas3',83)]),
'7676499868743224594':('wanzenn',[('quake1',42)]),
'7664257588028198162':('wanzenn',[('quake2',23)]),
'7691668029486271745':('wanzenn',[('quake3',108)]),
'7718803614801726727':('wanzenn',[('quake4',173),('strobe2',202)]),
'7674261272367549728':('demonslayereditz_1',[('hblur1',60)]),
'7720137630901456129':('dgtemplate_',[('hblur2',101)]),
'7696895808179948833':('lil.nzo.mp4',[('halo1',25)]),
'7664996449398099218':('wanzenn',[('halo2',71)]),
'7708794787066957076':('hamproject016',[('sripple1',124),('negpan1',160)]),
'7716215573381713173':('hamproject016',[('sripple2',109),('square1',35)]),
'7705858730486730006':('demonslayereditz_1',[('jelly1',36)]),
'7705073394118577460':('wanzenn',[('jelly2',63),('space3',19)]),
'7670933813169573138':('wanzenn',[('misal1',46)]),
'7711756274521623816':('wanzenn',[('misal2',16)]),
'7696538457031625991':('wanzenn',[('trans1',34),('trans2',52),('transend',132)]),
'7712487365255826695':('wanzenn',[('bee2',179)]),
'7716577040207695112':('wanzenn',[('trans3',145),('trans3end',162)]),
'7715092701728853266':('wanzenn',[('trans4',262),('trans4b',276)]),
'7670562491386170632':('wanzenn',[('stream1',78),('player2',139)]),
'7672789380230122759':('wanzenn',[('stream2',90),('space1',57)]),
'7718053938058218758':('hamproject016',[('negpan2',184),('shine1',97)]),
'7667599067983121672':('wanzenn',[('chrome1',104)]),
'7716241820992457987':('demonslayereditz_1',[('chrome2',84),('hblur3',69)]),
'7721772785051127071':('xisop.tfx',[('space2',68)]),
'7720661589187104008':('wanzenn',[('strobe1',156)]),
'7653421660300692744':('wanzenn',[('unfold1',119)]),
'7716185848143760648':('popo_hrtz',[('unfold2',29)])}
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
