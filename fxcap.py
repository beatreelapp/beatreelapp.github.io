# short windows of the tutorials to look at and measure; the archive is encrypted, nothing of other people is readable on the repo
import subprocess,os
V={'7720286345481948438':('demonslayereditz_1',[('ural0',0),('ural1',20),('ural2',40),('ural3',60),('uralend',-20)]),
'7720661589187104008':('wanzenn',[('kai0',0),('kaiend',-20)])}
os.makedirs('w',exist_ok=True);os.makedirs('out',exist_ok=True)
for k,(by,W) in V.items():
    r=subprocess.run(['yt-dlp','-q','-f','mp4/best','-o',k+'.mp4','https://www.tiktok.com/@%s/video/%s'%(by,k)],capture_output=True,text=True)
    if not os.path.exists(k+'.mp4'):print('none',k,r.stderr[-200:],flush=True);continue
    print(k,os.path.getsize(k+'.mp4'),subprocess.run(['ffprobe','-v','error','-select_streams','v','-show_entries','stream=width,height,avg_frame_rate,duration','-of','csv=p=0',k+'.mp4'],capture_output=True,text=True).stdout.strip(),flush=True)
    for n,t in W:subprocess.run(['ffmpeg','-v','error','-y','-ss' if t>=0 else '-sseof',str(t),'-i',k+'.mp4','-t','20','-an','-vf','scale=540:-2','-c:v','libx264','-preset','fast','-crf','19','w/%s_%s.mp4'%(n,k[-6:])])
