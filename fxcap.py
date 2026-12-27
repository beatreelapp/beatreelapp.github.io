# originals to look at; the archive is encrypted, nothing of other people is readable on the repo
import subprocess,os
V=[tuple(x.split('/')) for x in open('les.txt').read().split()]
os.makedirs('w',exist_ok=True);os.makedirs('out',exist_ok=True)
for by,k in V:
    r=subprocess.run(['yt-dlp','-q','-f','mp4/best','-o',k+'.mp4','https://www.tiktok.com/@%s/video/%s'%(by,k)],capture_output=True,text=True)
    ok=os.path.exists(k+'.mp4');print(by,k,os.path.getsize(k+'.mp4') if ok else 'none '+r.stderr[-200:],flush=True)
    if ok:subprocess.run(['ffmpeg','-v','error','-y','-i',k+'.mp4','-vf','scale=1080:-2','-c:v','libx264','-preset','fast','-crf','20','-c:a','aac','w/%s.mp4'%k])
