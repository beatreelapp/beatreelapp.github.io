# short windows of the tutorials to look at and measure; the archive is encrypted, nothing of other people is readable on the repo
import subprocess,os
V={'7721446252394728734':('xisop.tfx',[('jelly0',0),('jelly1',20),('jelly2',40),('jellyend',-20)]),
'7719949255217040670':('xisop.tfx',[('cube0',0),('cube1',20),('cube2',40),('cube3',60),('cubeend',-20)]),
'7720291876737289493':('jnkrbyjne',[('friend0',0),('friend1',20),('friend2',40),('friendend',-20)]),
'7720284445395143975':('slyde.tutorials',[('hard0',0),('hardend',-20)])}
os.makedirs('w',exist_ok=True);os.makedirs('out',exist_ok=True)
for k,(by,W) in V.items():
    r=subprocess.run(['yt-dlp','-q','-f','mp4/best','-o',k+'.mp4','https://www.tiktok.com/@%s/video/%s'%(by,k)],capture_output=True,text=True)
    if not os.path.exists(k+'.mp4'):print('none',k,r.stderr[-200:],flush=True);continue
    print(k,os.path.getsize(k+'.mp4'),subprocess.run(['ffprobe','-v','error','-select_streams','v','-show_entries','stream=width,height,avg_frame_rate,duration','-of','csv=p=0',k+'.mp4'],capture_output=True,text=True).stdout.strip(),flush=True)
    for n,t in W:subprocess.run(['ffmpeg','-v','error','-y','-ss' if t>=0 else '-sseof',str(t),'-i',k+'.mp4','-t','20','-an','-vf','scale=540:-2','-c:v','libx264','-preset','fast','-crf','19','w/%s_%s.mp4'%(n,k[-6:])])
