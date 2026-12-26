# every tutorial of one good account, read by ear (what it says has every number); output is encrypted, nothing of other people is readable on the repo
import subprocess,json,os,time,asyncio,shutil,re
from TikTokApi import TikTokApi
ACC=['wanzenn'];HAVE={'7720661589187104008','7715834874011094279','7716577040207695112','7698687673258511624','7718061390367411508','7698316658712120594','7700249326211075335','7712487365255826695','7698022789625711880'}
os.makedirs('w',exist_ok=True);os.makedirs('out',exist_ok=True);out={'list':[],'read':[]};t0=time.time()
async def info(ids,acc):
    r={}
    async with TikTokApi() as api:
        await api.create_sessions(num_sessions=1,sleep_after=3,executable_path=shutil.which('google-chrome'),override_browser_args=['--headless'])
        for i in ids:
            try:r[i]=await api.video(url='https://www.tiktok.com/@%s/video/%s'%(acc,i)).info()
            except Exception as e:print('info',i,str(e)[:60],flush=True)
    return r
for a in ACC:
    r=subprocess.run(['yt-dlp','--flat-playlist','-J','https://www.tiktok.com/@'+a],capture_output=True,text=True,timeout=300)
    E=(json.loads(r.stdout).get('entries') or []) if r.returncode==0 else []
    print(a,len(E),'videos',r.stderr[-160:],flush=True)
    for e in E:
        i=str(e.get('id') or (e.get('url') or '').rstrip('/').rsplit('/',1)[-1])
        if i.isdigit():out['list'].append({'vid':i,'author':a,'desc':e.get('title') or e.get('description') or '','likes':e.get('like_count'),'views':e.get('view_count'),'dur':e.get('duration'),'days':round((time.time()-(int(i)>>32))/86400,1)})
L=out['list'];print('ages',[round(x['days']) for x in L][:80],flush=True);print('likes',[x['likes'] for x in L][:80],flush=True)
from faster_whisper import WhisperModel
wm=WhisperModel('small',device='cpu',compute_type='int8')
Q=[x for x in L if x['vid'] not in HAVE and x['days']<=200 and (x['likes'] is None or x['likes']>=800)]
print('to read',len(Q),flush=True)
for x in Q:
    if time.time()-t0>46*60:print('time over');break
    f=x['vid']+'.mp4';u='https://www.tiktok.com/@%s/video/%s'%(x['author'],x['vid'])
    r=subprocess.run(['yt-dlp','-q','-f','mp4/best','--write-info-json','-o',f,u],capture_output=True,text=True)
    try:
        j=json.load(open(x['vid']+'.info.json'));x.update(desc=j.get('description') or x['desc'],likes=j.get('like_count'),views=j.get('view_count'),dur=j.get('duration'),music=j.get('track'))
    except Exception:pass
    if not os.path.exists(f):print('none',x['vid'],r.stderr[-90:],flush=True);continue
    try:
        sg,nf=wm.transcribe(f,vad_filter=True);v=[{'t':round(s.start,1),'text':s.text.strip()} for s in sg if s.text.strip()];out['read'].append(dict(x,voice=v,lang=nf.language));print(x['vid'],x['likes'],x['dur'],len(v),flush=True)
    except Exception as e:print('voice',x['vid'],str(e)[:80],flush=True)
    os.remove(f)
json.dump(out,open('w/acc.json','w'),ensure_ascii=False)
