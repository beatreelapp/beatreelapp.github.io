# from a tutorial to the edit it copies: the account tagged in the caption, then that account's videos and the sound page. Output encrypted, nothing of other people is readable on the repo
import asyncio,shutil,subprocess,os,json,re,time
from TikTokApi import TikTokApi
T=[('ketikajazan','7712458870865530133'),('demonslayereditz_1','7712174548598164758')];WORD='porsche|orvem'
os.makedirs('w',exist_ok=True);os.makedirs('out',exist_ok=True);R={'les':[],'prof':{},'sound':{},'got':[]};t0=time.time()
def slim(d):
    s=d.get('statsV2') or d.get('stats') or {};m=d.get('music') or {};a=d.get('author') or {}
    return dict(id=str(d.get('id')),by=a.get('uniqueId') if isinstance(a,dict) else a,nick=a.get('nickname') if isinstance(a,dict) else '',desc=d.get('desc'),likes=int(s.get('diggCount') or 0),views=int(s.get('playCount') or 0),dur=(d.get('video') or {}).get('duration'),mus=m.get('title'),musby=m.get('authorName'),musid=str(m.get('id')),tags=[(x.get('userUniqueId'),x.get('hashtagName')) for x in d.get('textExtra') or []])
async def main():
    async with TikTokApi() as api:
        await api.create_sessions(num_sessions=1,sleep_after=3,executable_path=shutil.which('google-chrome'),override_browser_args=['--headless'])
        for by,i in T:
            for n in range(3):
                try:R['les'].append(slim(await api.video(url='https://www.tiktok.com/@%s/video/%s'%(by,i)).info()));break
                except Exception as e:print('les',n,str(e)[:80],flush=True);await asyncio.sleep(2)
        us={u for l in R['les'] for u,_ in l['tags'] if u};print('tagged accounts',len(us),'lessons',len(R['les']),round(time.time()-t0),flush=True)
        for u in us:
            r=subprocess.run(['yt-dlp','--flat-playlist','-J','https://www.tiktok.com/@'+u],capture_output=True,text=True,timeout=240)
            E=(json.loads(r.stdout).get('entries') or []) if r.returncode==0 else []
            R['prof'][u]=[dict(id=str(e.get('id')),desc=e.get('title') or e.get('description'),likes=e.get('like_count'),views=e.get('view_count'),dur=e.get('duration'),mus=e.get('track'),art=e.get('artist')) for e in E];print('profile',len(E),r.stderr[-120:],round(time.time()-t0),flush=True)
        for s in {l['musid'] for l in R['les']}:
            v=[]
            try:
                async for x in api.sound(id=s).videos(count=60):v.append(slim(x.as_dict))
            except Exception as e:print('sound',str(e)[:80],flush=True)
            R['sound'][s]=v;print('sound page',len(v),round(time.time()-t0),flush=True)
        try:
            v=[]
            async for x in api.hashtag(name='porscheedit').videos(count=5):v.append(slim(x.as_dict))
            R['tag']=v
        except Exception as e:print('tag',str(e)[:60])
asyncio.run(main())
def dl(by,i,k):
    r=subprocess.run(['yt-dlp','-q','-f','mp4/best','--write-info-json','-o','w/%s_%s.%%(ext)s'%(k,i),'https://www.tiktok.com/@%s/video/%s'%(by,i)],capture_output=True,text=True);ok=os.path.exists('w/%s_%s.mp4'%(k,i));R['got'].append([k,by,i,ok]);print('dl',k,ok,r.stderr[-90:],flush=True)
for by,i in T:dl(by,i,'les')
lt=min(int(i)>>32 for _,i in T)
for u,P in R['prof'].items():
    # videos posted before the tutorials, up to 40 days, plus any that names it
    C=[x for x in P if x['id'].isdigit() and (re.search(WORD,(x['desc'] or '')+(x['mus'] or ''),re.I) or 0<lt-(int(x['id'])>>32)<40*86400)];C.sort(key=lambda x:-(x['likes'] or 0))
    for x in C[:8]:dl(u,x['id'],'org')
for f in os.listdir('w'):
    if f.endswith('.info.json'):
        j=json.load(open('w/'+f));json.dump({k:j.get(k) for k in('id','uploader','description','like_count','view_count','duration','track','artist','upload_date','width','height')},open('w/'+f,'w'),ensure_ascii=False)
json.dump(R,open('w/R.json','w'),ensure_ascii=False);print('done',round(time.time()-t0),flush=True)
