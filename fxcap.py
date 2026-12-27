# two originals and their lessons, to look at and measure; the archive is encrypted, nothing of other people is readable on the repo
import subprocess,os
V=[('aerzy_7_','7684717336829447446'),('youngsensitiveeditor','7711003529564966166')]+[tuple(x.split('/')) for x in open('les.txt').read().split()]
os.makedirs('w',exist_ok=True);os.makedirs('out',exist_ok=True)
for by,k in V:
    r=subprocess.run(['yt-dlp','-q','-f','mp4/best','-o','w/'+k+'.mp4','https://www.tiktok.com/@%s/video/%s'%(by,k)],capture_output=True,text=True)
    ok=os.path.exists('w/'+k+'.mp4');print(by,k,os.path.getsize('w/'+k+'.mp4') if ok else 'none '+r.stderr[-200:],flush=True)
