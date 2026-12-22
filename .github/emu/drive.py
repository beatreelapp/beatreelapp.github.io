# Drives the BeatReel TEST app inside the virtual phone through Chrome DevTools (debug build only).
import json, subprocess, sys, time, urllib.request
import websocket  # pip install websocket-client

def sh(c): return subprocess.run(c, shell=True, capture_output=True, text=True).stdout
def log(*a): print(*a, flush=True)

sock = None
for _ in range(60):
    for line in sh("adb shell cat /proc/net/unix").splitlines():
        if "webview_devtools_remote" in line:
            sock = line.split("@")[-1].strip(); break
    if sock: break
    time.sleep(2)
if not sock: log("NO DEVTOOLS SOCKET"); sys.exit(1)
sh(f"adb forward tcp:9222 localabstract:{sock}")
pages = json.load(urllib.request.urlopen("http://localhost:9222/json"))
page = next(p for p in pages if p.get("type") == "page")
ws = websocket.create_connection(page["webSocketDebuggerUrl"], timeout=300, suppress_origin=True)
n = [0]
def ev(js, timeout=300):
    n[0] += 1
    ws.send(json.dumps({"id": n[0], "method": "Runtime.evaluate", "params": {"expression": js, "awaitPromise": True, "returnByValue": True, "timeout": timeout * 1000}}))
    while True:
        m = json.loads(ws.recv())
        if m.get("id") == n[0]:
            r = m.get("result", {})
            if "exceptionDetails" in r: return "JS ERROR: " + json.dumps(r["exceptionDetails"])[:400]
            return r.get("result", {}).get("value")
def shot(name): sh(f"adb exec-out screencap -p > shots/{name}.png")

# Android 9 and older ask for storage when saving: tap "Allow" like the user does
import threading, re as _re
def _allow():
    while True:
        try:
            x = sh("adb shell uiautomator dump /sdcard/u2.xml >/dev/null 2>&1; adb shell cat /sdcard/u2.xml")
            m = _re.search(r'text="(ALLOW|Allow|Allow all|ALLOW ALL|AUTORISER)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)
            if m:
                a, b, c, d2 = map(int, m.groups()[1:])
                sh(f"adb shell input tap {(a+c)//2} {(b+d2)//2}"); log("PERMISSION DIALOG: tapped", m.group(1))
        except Exception as e: pass
        time.sleep(3)
threading.Thread(target=_allow, daemon=True).start()
log("APP", ev("APPV+' NAT='+(typeof NAT!=='undefined'&&NAT)"))
# native start screen: welcome on first launch, then home; nothing may play or open by itself
time.sleep(2); shot("0b_welcome")
log("STILL", ev("JSON.stringify({auPaused:au.paused,bgv:!!$('bgv').src,curFile:!!curFile,home:getComputedStyle(document.getElementById('home')).display,mcs:getComputedStyle(document.querySelector('.mcs')).display})"))
def tap_text(words, tries=3):
    import re as _r
    for _t in range(tries):
        x = sh("adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml")
        for w in words:
            m = _r.search(r'text="' + w + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)
            if m:
                a1, b1, c1, d1 = map(int, m.groups()); sh(f"adb shell input tap {(a1+c1)//2} {(b1+d1)//2}"); return w
        time.sleep(1.5)
    return None
log("WELCOME NEXT", tap_text(["Next"])); time.sleep(1); shot("0c_welcome2")
log("WELCOME SKIP", tap_text(["Skip"])); time.sleep(2); shot("0d_home")
log("CLIP SOON", tap_text(["Clipping"])); time.sleep(1); shot("0e_soon")
log("EDIT OPENS GALLERY", tap_text(["Edit"])); time.sleep(4); tap_text(["Allow all","Allow"],1); time.sleep(3); shot("0e2_edit_gallery"); subprocess.run("adb shell input keyevent 4", shell=True); time.sleep(2); shot("0e3_back_home")
# BeatReel's own gallery (v87): Music on the start screen -> access dialog (auto Allow) -> in-app song list -> pick -> editor
log("GALLERY OPEN", tap_text(["Music"])); time.sleep(4); shot("0f_gallery_a"); time.sleep(5); shot("0f_gallery")
_g = sh("adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml")
log("GALLERY SHOWN", "Choose a song" in _g, "song listed:", "Test Song" in _g)
log("GALLERY PICK", tap_text(["Test Song"])); time.sleep(1); log("GALLERY USE", tap_text(["Use this song"])); time.sleep(10); shot("0g_after_gallery")
log("GALLERY RESULT", ev("JSON.stringify({song:curFile&&curFile.name,mode:MODE,edit:EDIT})"))
ev("BRN.showHome();true"); time.sleep(2)
# gallery grid: the FIRST tile must be pickable (bug on the P20 in v87), then the second
def tiles():
    import re as _r
    x = sh("adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml")
    g = _r.search(r'class="android.widget.GridView"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)
    if not g: return [], x
    gx0, gy0, gx1, gy1 = map(int, g.groups())
    out = []
    for m in _r.finditer(r'class="android.widget.FrameLayout"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x):
        a1, b1, c1, d1 = map(int, m.groups())
        if b1 >= gy0 and d1 <= gy1 + 5 and (c1 - a1) < (gx1 - gx0) / 2 and (d1 - b1) > (c1 - a1): out.append((b1, a1, c1, d1))
    return sorted(set(out)), x
def hint_of(x):
    import re as _r
    m = _r.search(r'text="([0-9]+ picked|Tap to pick[^"]*)"', x); return m.group(1) if m else None
ev("BRN.gallery({kind:'media',multi:true,target:'edaf'});true"); time.sleep(5)
for tabname in ["Videos", "Photos"]:
    if tabname == "Photos": tap_text(["Photos"]); time.sleep(3)
    T, x = tiles(); log("GRID " + tabname + " tiles", len(T))
    for i in range(min(2, len(T))):
        b1, a1, c1, d1 = T[i]; sh(f"adb shell input tap {(a1+c1)//2} {(b1+d1)//2}"); time.sleep(1.2)  # (top, left, right, bottom)
        time.sleep(1); _, x = tiles(); log("GRID " + tabname + " tap tile", i + 1, T[i], "->", hint_of(x))
shot("0h_grid")
log("GRID ADD", tap_text(["Add \\(4\\)", "Add \\([0-9]+\\)"])); time.sleep(3)
ev("BRN.showHome();true"); time.sleep(2)
log("HIDE HOME", ev("BRN.hideHome().then(()=>'hidden')")); time.sleep(1)
# 1) share the song from "another app" (Android share sheet) and see what the app receives
ev("window.__SH=null;try{BRN.addListener('shared',d=>{window.__SH=d})}catch(e){window.__SH={err:String(e)}};true")
import os
sid = os.environ.get("SONG_ID", "")
log("SHARE INTENT", sh(f"adb shell am start -a android.intent.action.SEND -t audio/mpeg --eu android.intent.extra.STREAM content://media/external/audio/media/{sid} --grant-read-uri-permission -n io.github.beatreelapp.twa.test/io.github.beatreelapp.twa.MainActivity"))
time.sleep(10)
got = ev("JSON.stringify(window.__SH)")
log("SHARE RECEIVED", got, "| curFile:", ev("curFile?curFile.name+' '+curFile.size:'none'"))
shot("1b_after_share")
if ev("!!curFile") is not True:
    log("SHARE DID NOT LOAD A SONG -> loading a generated song with JS instead")
    log(ev("""(async()=>{const sr=22050,d=60,oc=new OfflineAudioContext(1,sr*d,sr);const ch=[[220,277,330],[196,247,294],[262,330,392],[349,440,523]];
for(let i=0;i<d/2;i++){const sec=(i>=8&&i<16)||(i>=24)?2:0;const set=ch[sec+(i%2)];set.forEach(f=>{const o=oc.createOscillator(),g=oc.createGain();o.frequency.value=f;g.gain.value=(sec?0.25:0.1);o.connect(g);g.connect(oc.destination);o.start(i*2);o.stop(i*2+2)})}
const b=await oc.startRendering(),x=b.getChannelData(0),n=x.length,ab=new ArrayBuffer(44+n*2),v=new DataView(ab),W=(o,t)=>{for(let k=0;k<t.length;k++)v.setUint8(o+k,t.charCodeAt(k))};
W(0,'RIFF');v.setUint32(4,36+n*2,true);W(8,'WAVE');W(12,'fmt ');v.setUint32(16,16,true);v.setUint16(20,1,true);v.setUint16(22,1,true);v.setUint32(24,sr,true);v.setUint32(28,sr*2,true);v.setUint16(32,2,true);v.setUint16(34,16,true);W(36,'data');v.setUint32(40,n*2,true);
for(let k=0;k<n;k++)v.setInt16(44+k*2,Math.max(-1,Math.min(1,x[k]))*32000,true);
const f=new File([ab],'generated-song.wav',{type:'audio/wav'});EDIT=false;setMode('music');sceneUI();$('f').onchange({target:{files:[f],value:''}});return 'generated song loaded'})()"""))
t0 = time.time(); last = ""
while time.time() - t0 < 180:
    m = ev("msg.textContent") or ""
    if m != last: log(f"[{int(time.time()-t0)}s] MSG:", m); last = m
    if "Your video is ready" in m or "Lyrics:" in m: break
    time.sleep(3)
shot("2_auto_done")
log("STATE", ev("JSON.stringify({SJ,CS:+CS.toFixed(1),CE:+CE.toFixed(1),lines:L.length,lyrics:L.slice(0,4),gemini:GMOOD?{mood:GMOOD.mood,model:GMOOD.model,why:GMOOD.why,scene:GMOOD.scene}:null,look:LSTY[MLOOK]&&LSTY[MLOOK].n,player:PLON(),title:PLT,artist:PLA})"))
ev("au.pause();CE=Math.min(CE,CS+6);clipUI();true")
log("XQCAPS", ev("xqCaps().then(o=>JSON.stringify({ok:o,nat:XQNAT}))"))
# v105: Download opens the quality panel; tap 1080p (the default row)
log("DOWNLOAD", ev("$('rec').click();setTimeout(()=>{const b=document.querySelector('#xql .xqr[data-w=\"1080\"]');if(b)b.click()},500);'clicked'"))
t0 = time.time(); last = ""
while time.time() - t0 < 600:
    m = ev("msg.textContent") or ""
    if m != last: log(f"[{int(time.time()-t0)}s] MSG:", m[:200]); last = m
    if any(k in m.lower() for k in ["saved", "gallery", "could not", "error"]) and "saving" not in m.lower(): break
    if int(time.time() - t0) % 60 == 0: shot(f"3_export_{int(time.time()-t0)}")
    time.sleep(4)
shot("4_after_save")
log("ERRORS", ev("JSON.stringify((window.ERRS||[]).slice(-5))"))
# the saved file must be a real H.264 MP4 made by the phone's encoder (MediaCodec), and it must play
log("NATENC", ev("""(async()=>{const o={enc:LASTENC,secs:LASTSECS,ext:ext,size:blob.size,natbad:NATBAD};try{const v=document.createElement('video');v.muted=true;v.src=URL.createObjectURL(blob);
 await new Promise((r,j)=>{v.onloadeddata=r;v.onerror=()=>j(new Error('decode error '+(v.error&&v.error.code)));setTimeout(()=>j(new Error('load timeout')),15000)});o.w=v.videoWidth;o.h=v.videoHeight;o.dur=+v.duration.toFixed(2);
 v.currentTime=Math.min(2,v.duration/2);await new Promise(r=>{v.onseeked=r;setTimeout(r,5000)});const c2=document.createElement('canvas');c2.width=72;c2.height=128;const x=c2.getContext('2d');x.drawImage(v,0,0,72,128);const p=x.getImageData(0,0,72,128).data;let s=0,mn=255,mx=0;for(let i=0;i<p.length;i+=4){const g=p[i]+p[i+1]+p[i+2];s+=g;mn=Math.min(mn,g/3);mx=Math.max(mx,g/3)}o.avg=Math.round(s/(p.length/4)/3);o.min=Math.round(mn);o.max=Math.round(mx)}catch(e){o.err=String(e&&e.message||e)}return JSON.stringify(o)})()"""))
log("SHARE ROW", ev("JSON.stringify({uri:LASTURI,row:!$('shr').hidden,btns:[...$('shr').querySelectorAll('button')].map(b=>b.textContent),save:!$('save').hidden,pv:!$('pv').hidden})"))
log("SHARE APPS", ev("BRN.shareApps().then(r=>JSON.stringify((r.apps||[]).map(a=>a.id+':'+(a.icon||'').length)))"))
log("SHARE MORE", ev("BRN.share({uri:LASTURI}).then(()=>'opened').catch(e=>'ERR '+e)")); time.sleep(3); shot("4b_share_sheet"); sh("adb shell input keyevent 4"); time.sleep(2)
log("HOME AFTER SAVE", ev("BRN.showHome().then(()=>'shown')")); time.sleep(3); shot("4c_home_videos")
sh("adb shell input keyevent 4"); time.sleep(1); shot("4d_after_back")
log("HIDE HOME", ev("BRN.hideHome().then(()=>'hidden')")); time.sleep(1)

# 3) AI Story for real (Gemini plan + Cloudflare FLUX pictures), with typed lyrics
# Off by default: each run used up the free daily picture budget (FLUX) that the real users need. Set RUN_STORY=1 to run it.
if os.environ.get('RUN_STORY') == '1':
    log("STORY", ev("""(()=>{L=['I left my home at night','the city lights were cold','I miss your voice','one day I will come back'];RNG=L.map((x,i)=>({s:(CS||0)+i*3,e:(CS||0)+i*3+3}));RW=L.map(()=>[]);$('lyt').value=L.join('\\n');makeStory();return 'started'})()"""))
    t0 = time.time(); last = ""
    while time.time() - t0 < 170:
        m = ev("msg.textContent") or ""
        if m != last and "drawing your story" not in m: log(f"[{int(time.time()-t0)}s] MSG:", m[:200]); last = m
        if "Story ready" in m or "Could not" in m or "could not" in m: break
        time.sleep(3)
    log("STORY ERROR", ev("String(window.__STERR||'')"))
    log("STORY STATE", ev("JSON.stringify(STORY?{n:STORY.sc.length,look:STORY.look,size:STORY.sc.map(x=>x.img.width+'x'+x.img.height)}:null)"))
    for k, tt in enumerate([0.5, 3.5, 6.5, 9.5]):
        ev(f"au.pause();au.currentTime=(CS||0)+{tt};true"); time.sleep(1.5); shot(f"5_story_{k}")
else:
    log("STORY skipped")

# 4) Auto effects director for real (Gemini, Groq backup): plan for typed caption lines + animated emoji decode
log("FX", ev("""(async()=>{const list=await aelGet();const lines=['Did you know that 90% of people','leave a video in the first 3 seconds?','The secret is simple: start with a question','never start by introducing yourself','this trick made me 1000 dollars','هل تعرف أن هذا خطأ كبير؟'];
 const t0=performance.now();const r=await fetch(API_URL+'/fx',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({lines:lines,emojis:list.map(x=>x.c+' '+(x.t||''))})});
 const j=await r.json().catch(()=>null);const e=(j&&j.fx||[]).find(x=>x.k==='emoji');const c=e?e.e:'1f525';await aemLoad(c);const o=AEM[c];const dec=c+' '+(o.f?o.f.length+' frames':o.img?'img':'bad')
 return 'status '+r.status+' '+Math.round(performance.now()-t0)+'ms list '+list.length+' '+JSON.stringify(j).slice(0,900)+' emoji '+dec})()"""))

# the app may be in the background after the Back key above: videos only play when it is in front
sh("adb shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n io.github.beatreelapp.twa.test/io.github.beatreelapp.twa.MainActivity"); time.sleep(4)
log("HIDE HOME", ev("BRN.hideHome().then(()=>'hidden')")); time.sleep(1)
log("VISIBLE", ev("document.visibilityState"))
# 5) Edit timeline (CapCut style): the video saved above goes into Edit, split / delete / undo, a photo clip, an image on top, export
log("EDIT", ev("""(async()=>{try{const vf=new File([blob],'made.mp4',{type:'video/mp4'});
 EDIT=true;setMode('music');SJ=10;sceneUI();$('vf').onchange({target:{files:[vf],value:''}});
 for(let i=0;i<120&&!(clDur()>0&&!SHBUSY&&SHK===$('bgv').src);i++)await new Promise(r=>setTimeout(r,500));
 const o={dur:+clDur().toFixed(2),shots:SH.length,edon:EDON};edGo(2);edSplit();o.split=CL.length;CLSEL=0;edTL();edDel();o.del=CL.length;edUndo();o.undo=CL.length;
 const c2=document.createElement('canvas');c2.width=400;c2.height=500;const x=c2.getContext('2d');x.fillStyle='#ee77cc';x.fillRect(0,0,400,500);
 const pb=await new Promise(r=>c2.toBlob(r,'image/png'));CLSEL=-1;edAddMedia(new File([pb],'p.png',{type:'image/png'}),false);await new Promise(r=>setTimeout(r,1500));o.clips=CL.map(q=>q.src+':'+cW(q).toFixed(1));
 edAddOvl(new File([pb],'o.png',{type:'image/png'}));await new Promise(r=>setTimeout(r,1000));o.ovl=OVL.length;{const im_=OVL[EDOSEL];if(im_){im_.w=200;im_.x=OF.x+OF.w*.75;im_.y=OF.y+OF.h*.2;im_.o1=Math.max(im_.o0+.5,clLen());lyChanged()}}
 au.pause();CE=Math.min(DUR||CE,CS+9);clipUI();o.len=+clLen().toFixed(2);o.ce=+(CE-CS).toFixed(2);return JSON.stringify(o)}catch(e){return 'ERR '+(e&&e.stack||e)}})()""", 200))
shot("6_edit_timeline")
log("EDIT EXPORT", ev("""(async()=>{XQW=720;const t0=performance.now();let r;try{r=await offlineExport()}catch(e){r='ERR '+e}const o={r:r,secs:Math.round((performance.now()-t0)/1000),enc:LASTENC,size:blob&&blob.size};
 try{const v=document.createElement('video');v.muted=true;v.src=URL.createObjectURL(blob);await new Promise((a,b)=>{v.onloadeddata=a;v.onerror=b;setTimeout(b,15000)});o.dur=+v.duration.toFixed(2);
  const st=clStart(CL.findIndex(q=>q.src>0))+1;v.currentTime=st;await new Promise(a=>{v.onseeked=a;setTimeout(a,5000)});const c2=document.createElement('canvas');c2.width=72;c2.height=128;const x=c2.getContext('2d');x.drawImage(v,0,0,72,128);const p=x.getImageData(36,64,1,1).data;o.photoPx=[p[0],p[1],p[2]];o.at=+st.toFixed(2)}catch(e){o.err=String(e)}
 return JSON.stringify(o)})()""", 600))

# 6) Auto split (v93): the phone's own decoder reads every picture; expected cuts near 2.0, 4.5, 6.0 s and no cut at the flash (3.0 s)
for name in ["as_h264.mp4", "as_hevc.mp4"]:
    p = "/data/user/0/io.github.beatreelapp.twa.test/cache/" + name
    log("AUTOSPLIT " + name, ev("""(async()=>{try{const P='%s';const r=await fetch(Capacitor.convertFileSrc(P));if(!r.ok)return 'no file '+r.status;const b=await r.blob();const f=new File([b],'%s',{type:'video/mp4'});f._np=P;
 EDIT=true;setMode('music');SJ=10;sceneUI();$('vf').onchange({target:{files:[f],value:''}});
 for(let i=0;i<60&&!(clDur()>0&&$('bgv').readyState>=2);i++)await new Promise(r=>setTimeout(r,500));
 const o={np:VNP===P,dur:+clDur().toFixed(2)};await edAutoSplit();o.last=window.ASLAST;o.msg=msg.textContent;o.cl=(CL||[]).map(q=>+q.a.toFixed(2)+'-'+(+q.b.toFixed(2)));o.th=SH.filter(q=>q.th).map(q=>q.th.width);
 const m=await BRN.shotScan({path:P});const R=shotFind(m);o.nat={ms:m.ms,dec:m.dec,frames:m.t.length,w:m.w,h:m.h,fps:m.fps,rot:m.rot,cuts:R.cuts.map(i=>+m.t[i].toFixed(3)),flashes:R.flashes.map(x=>+m.t[x[0]].toFixed(3))};
 const th=await BRN.shotThumbs({times:[1,3.2,5,7]});o.thumbs=(th.th||[]).map(x=>x.length);
 return JSON.stringify(o)}catch(e){return 'ERR '+(e&&e.stack||e)}})()""" % (p, name), 300))
    shot("7_autosplit_" + name.split(".")[0])

# 7) Edit assistant (v99): a real request to /agent (Gemini, Groq backup); the helper does the steps on the timeline
log("AGENT START", ev("""(()=>{try{CLSEL=-1;edSet([{a:0,b:clDur(),sp:1,src:0}]);EDLK=lkNew();window.__ag0=performance.now();agOpen();window.__agp=agSend('قسم الفيديو في الثانية 2 وزيد لون سينمائي');return 'sent, clips '+clList().length}catch(e){return 'ERR '+(e&&e.stack||e)}})()"""))
for k in range(16):
    time.sleep(2.5); shot(f"8_agent_{k}")
    if k > 1 and ev("(!AG.wait&&!AG.busy)?'idle':'busy'") == 'idle': break
log("AGENT", ev("""JSON.stringify({ms:Math.round(performance.now()-window.__ag0),clips:clList().map(q=>+q.a.toFixed(2)+'-'+(+q.b.toFixed(2))),look:LKF[EDLK.f][0],chat:[...$('agm').querySelectorAll('.m')].map(e=>e.className.slice(2)+': '+e.textContent).slice(-3),left:AG.left,kind:AG.kind,undo:EDUNDO.length})"""))
log("AGENT UNDO", ev("(()=>{edUndo();return JSON.stringify({clips:clList().length,look:LKF[EDLK.f][0]})})()"))

# 8) Transitions library (v103): the catalog loads, every shader compiles in the phone's WebView, the panel opens with thumbnails
log("TRANS", ev("""(async()=>{const b0=bug;try{await gltLoad();const g=trGL();if(!g)return 'no GL';bug=()=>{};const t0=performance.now(),N=Object.keys(GLT.t);let ok=0;const bad=[];
 for(const n of N){if(trProg(g,n))ok++;else bad.push(n);for(const k in g.P){if(k!==n){try{g.gl.deleteProgram(g.P[k])}catch(_){}delete g.P[k]}}if(g.gl.isContextLost()){bad.push('LOST@'+n);break}}
 bug=b0;return JSON.stringify({n:N.length,ok:ok,bad:bad.slice(0,40),ms:Math.round(performance.now()-t0)})}catch(e){bug=b0;return 'ERR '+(e&&e.stack||e)}})()""", 900))
log("TRANS PANEL", ev("""(()=>{try{if(TRGL)TRGL.bad={};edSet([{a:0,b:2,sp:1,src:0},{a:2,b:clDur(),sp:1,src:0,tx:'g:WhipPan',td:.5}]);ETRC=1;TRTAB=-1;edShow('tr',1);return $('trg').querySelectorAll('[data-x]').length+' tiles, tabs '+$('trtb').children.length}catch(e){return 'ERR '+e}})()"""))
time.sleep(3); shot("9_transitions")

# 9) Effects library (v104): every effect shader compiles in the phone's WebView
log("FX", ev("""(()=>{const b0=bug;try{const g=lkGL();if(!g)return 'no GL';bug=()=>{};const t0=performance.now();const ids=[...new Set(FXL.map(x=>x[2]))].filter(x=>x[0]!=='@');const bad=ids.filter(id=>!fxProg(g,id));bug=b0;return JSON.stringify({effects:FXL.length,shaders:ids.length,bad:bad,ms:Math.round(performance.now()-t0)})}catch(e){bug=b0;return 'ERR '+(e&&e.stack||e)}})()"""))
log("FX PANEL", ev("""(()=>{try{edShow('fx',1);return $('fxtb').children.length+' tabs, '+$('fxg').children.length+' in Trending'}catch(e){return 'ERR '+e}})()"""))
time.sleep(3); shot("10_effects")

# 7) v107 Media3 export (Edit): video with its path in the app cache, split at 4 s, 2nd clip at 2x speed, a title; the phone makes the video
p = "/data/user/0/io.github.beatreelapp.twa.test/cache/as_h264.mp4"
log("M3 EXPORT", ev("""(async()=>{try{const P='%s';const r=await fetch(Capacitor.convertFileSrc(P));const b=await r.blob();const f=new File([b],'as_h264.mp4',{type:'video/mp4'});f._np=P;
 EDIT=true;setMode('music');SJ=10;sceneUI();$('vf').onchange({target:{files:[f],value:''}});
 for(let i=0;i<60&&!(clDur()>0&&$('bgv').readyState>=2);i++)await new Promise(r=>setTimeout(r,500));
 PRO=true;edRSet('orig');EFX=[];EDLK=lkNew();const t=$('ttl');t.value='M3 TEST';t.dispatchEvent(new Event('input'));
 CL=[{a:0,b:4,sp:1,src:0},{a:4,b:8,sp:2,src:0}];edTL();au.pause();CS=0;CE=clLen();XQW=720;
 const o={why:m3Why(),len:clLen(),clips:m3Clips(clLen())};const t0=performance.now();o.r=await offlineExport();o.secs=Math.round((performance.now()-t0)/1000);
 o.enc=LASTENC;o.m3out=M3OUT;o.m3bad=M3BAD;o.ovl=M3OVL.length;o.msg=msg.textContent;return JSON.stringify(o)}catch(e){return 'ERR '+(e&&e.stack||e)}})()""" % p, 300))
# 7b) v109 Original format (default): a wide 640x360 video must be saved wide (1280x720 at 720p), also by the phone's own encoder (a look forces that way); M3FILE above shows the Media3 file size
log("ORIG NATIVE", ev("""(async()=>{try{EDLK=Object.assign(lkNew(),{f:3,k:.9});XQW=720;CS=0;CE=clLen();window.BR_NOM3FX=true;const why=m3Why();const r=await offlineExport();window.BR_NOM3FX=false;const u=URL.createObjectURL(blob);const v=document.createElement('video');v.muted=true;v.src=u;await new Promise(z=>{v.onloadedmetadata=z;v.onerror=z;setTimeout(z,8000)});
 const o={why:why,r:r,enc:LASTENC,w:v.videoWidth,h:v.videoHeight,d:+(v.duration||0).toFixed(2),cv:[cv.width,cv.height],crop:CROPR};EDLK=lkNew();edRSet('fill');o.fillOF=[OF.w,OF.h];edRSet('orig');o.origOF=[OF.w,OF.h];return JSON.stringify(o)}catch(e){return 'ERR '+(e&&e.stack||e)}})()""", 300))
# 7c) v110 Media3 stage 2: a look, an effect and a GL transition are made by Media3 with our shaders.
# The same project is then saved the old way (page draws everything) and both files are compared picture by picture.
log("M3 FX", ev("""(async()=>{try{CL=[{a:0,b:4,sp:1,src:0},{a:4,b:8,sp:1,src:0,tx:'g:CrossZoom',td:.6}];edTL();await gltLoad();
 EDLK=Object.assign(lkNew(),{f:3,k:.9,v:.5});const fi=FXL.findIndex(x=>/film burn/i.test(x[0]));EFX=[{f:fi>=0?fi:4,o0:1,o1:3,k:.9}];
 XQW=720;CS=0;CE=clLen();au.pause();const o={why:m3Why()};const t0=performance.now();o.r=await offlineExport();o.secs=Math.round((performance.now()-t0)/1000);
 o.enc=LASTENC;o.m3out=M3OUT;o.m3bad=M3BAD;o.fx=M3FXN;o.msg=msg.textContent;return JSON.stringify(o)}catch(e){return 'ERR '+(e&&e.stack||e)}})()""", 300))
log("M3 FX REF", ev("""(async()=>{try{M3BAD=true;const t0=performance.now();const r=await offlineExport();M3BAD=false;const o={r:r,secs:Math.round((performance.now()-t0)/1000),enc:LASTENC,size:blob&&blob.size};
 if(blob)await m3Put('ref.mp4',blob);
 const P='/data/user/0/io.github.beatreelapp.twa.test/cache/m3/';const m3u=Capacitor.convertFileSrc(P+'m3_out.mp4'),refu=URL.createObjectURL(blob);
 const grab=async(src,t)=>{const v=document.createElement('video');v.muted=true;v.preload='auto';v.src=src;await new Promise(z=>{v.onloadeddata=z;v.onerror=z;setTimeout(z,9000)});v.currentTime=t;await new Promise(z=>{v.onseeked=z;setTimeout(z,6000)});
  const c=document.createElement('canvas');c.width=160;c.height=90;const x=c.getContext('2d');x.drawImage(v,0,0,160,90);return [x.getImageData(0,0,160,90).data,v.videoWidth+'x'+v.videoHeight]};
 o.cmp={};for(const t of [0.5,2,4.15,4.35,6.5]){const a=await grab(m3u,t),b=await grab(refu,t);let s=0;for(let i=0;i<a[0].length;i+=4)s+=Math.abs(a[0][i]-b[0][i])+Math.abs(a[0][i+1]-b[0][i+1])+Math.abs(a[0][i+2]-b[0][i+2]);o.cmp[t]=+(s/(160*90*3)).toFixed(1);o.sz=a[1]+' vs '+b[1]}
 return JSON.stringify(o)}catch(e){M3BAD=false;return 'ERR '+(e&&e.stack||e)}})()""", 300))
# 7d) v112 Phone preview (test): the same project played by Media3 CompositionPlayer in a native view
log("PHONE PREVIEW", ev("""(async()=>{try{window.__pv={};const h1=await BRN.addListener('pvready',e=>{window.__pv.ready=e.ms});const h2=await BRN.addListener('pverr',e=>{window.__pv.err=e.e});
 await edPvOpen();await new Promise(r=>setTimeout(r,6000));return JSON.stringify({pv:window.__pv,msg:msg.textContent})}catch(e){return 'ERR '+(e&&e.stack||e)}})()""", 60))
time.sleep(1); shot("pv_open"); time.sleep(1.5); shot("pv_open2")
sh("adb shell input keyevent 4"); time.sleep(1.5); shot("pv_closed")
log("PHONE PREVIEW CLOSED", ev("""JSON.stringify({msg:msg.textContent,edx:!document.getElementById('edx').hidden})""", 20))
# 7d2) v133 Overlay: a video layer (the HEVC test file) on top of the project
PK = "io.github.beatreelapp.twa.test"
log("OVERLAY ADD", ev("""(async()=>{try{const f=new File([new Uint8Array(8)],'lay.mp4',{type:'video/mp4'});f._np='/data/user/0/%s/cache/as_hevc.mp4';
 edGo(1);edAddOvl(f);const o=OVL[EDOSEL];for(let i=0;i<80&&!(lyS(o).px||o.vd&&lyS(o).d);i++)await new Promise(r=>setTimeout(r,250));
o.x=OF.x+OF.w*.7;o.y=OF.y+OF.h*.3;o.w=OF.w*.45;o.r=15;o.op=1;edTL();
 const S=lyS(o);return JSON.stringify({n:OVL.length,px:S.px?{n:S.px.n,w:S.px.w,h:S.px.h}:null,vd:!!o.vd,d:S.d,o0:o.o0,o1:o.o1,w:o.w,tr:o.tr,total:edTotal(),why:m3Why(),msg:msg.textContent})}catch(e){return 'ERR '+(e&&e.stack||e)}})()""" % PK, 60))
time.sleep(1.5); shot("ly_edit")
log("OVERLAY PREVIEW", ev("""(async()=>{try{window.__pv={};await BRN.addListener('pvready',e=>{window.__pv.ready=e.ms;window.__pv.layers=e.layers});await BRN.addListener('pverr',e=>{window.__pv.err=e.e});
 await edPvOpen();await new Promise(r=>setTimeout(r,7000));return JSON.stringify({pv:window.__pv,msg:msg.textContent})}catch(e){return 'ERR '+(e&&e.stack||e)}})()""", 60))
time.sleep(1); shot("ly_pv")
sh("adb shell input keyevent 4"); time.sleep(1.5)
log("OVERLAY SAVE", ev("""(async()=>{try{XQW=720;CS=0;CE=clLen();au.pause();const o={why:m3Why(),layers:lyM3(720,1280,clLen(),EDR==='orig'&&OF.w>0?OF:null)};const t0=performance.now();o.r=await offlineExport();o.secs=Math.round((performance.now()-t0)/1000);
 o.enc=LASTENC;o.m3out=M3OUT;o.m3bad=M3BAD;o.msg=msg.textContent;return JSON.stringify(o)}catch(e){return 'ERR '+(e&&e.stack||e)}})()""", 300))
sh(f"adb exec-out run-as {PK} cat cache/m3/m3_out.mp4 > shots/ly1_m3.mp4")
# 7d3) the main video must play on under a layer: layer hidden (opacity 0) -> the same picture as without the layer.
# Variants: gap before the layer (A), layer from 0 (B), filled with the layer's own file instead of gaps (C), gaps + a look (D)
# only the video layer stays (the pink photo from the Edit step is removed, it is not part of these checks)
log("LYX SETUP", ev("""(()=>{OVL=OVL.filter(v=>lyS(v).t==='v');EDOSEL=-1;CL=[{a:0,b:8,sp:1,src:0}];EFX=[];EDLK=lkNew();edTL();const L=OVL[OVL.length-1];L.op=0;L.o0=1;L.o1=8;L.a=0;CS=0;CE=clLen();au.pause();return JSON.stringify({len:clLen(),why:m3Why(),ovl:OVL.length})})()""", 20))
def lyx(name, js, ref=False):
    if ref:
        r = ev("""(async()=>{try{%s;const keep=OVL.slice();OVL=[];M3BAD=true;const r=await offlineExport();M3BAD=false;OVL=keep;if(blob)await m3Put('ref.mp4',blob);return JSON.stringify({r:r,enc:LASTENC})}catch(e){M3BAD=false;return 'ERR '+(e&&e.stack||e)}})()""" % js, 300)
        sh(f"adb exec-out run-as {PK} cat cache/m3/ref.mp4 > shots/lyx_{name}.mp4")
    else:
        r = ev("""(async()=>{try{%s;const r=await offlineExport();return JSON.stringify({r:r,m3out:M3OUT,m3bad:M3BAD,enc:LASTENC,ly:lyM3(1280,720,clLen(),null).map(x=>[x.t0,x.t1,x.fill])})}catch(e){return 'ERR '+(e&&e.stack||e)}})()""" % js, 300)
        sh(f"adb exec-out run-as {PK} cat cache/m3/m3_out.mp4 > shots/lyx_{name}.mp4")
    log("LYX " + name, r)
def psnr(a, b):
    out = []
    for t in ["0.5", "1.5", "2.5", "3.5", "4.5", "5.5", "6.5", "7.5"]:
        x = sh(f"ffmpeg -ss {t} -i shots/lyx_{a}.mp4 -ss {t} -i shots/lyx_{b}.mp4 -frames:v 1 -lavfi '[0][1]psnr' -f null - 2>&1 | grep -o 'average:[0-9.inf]*'").strip()
        out.append(t + "=" + x.replace("average:", "")[:5])
    log("LYCMP", a, "vs", b, " ".join(out))
LY = "const L=OVL[OVL.length-1];L.o0=1;L.o1=8;L.op=0;window.BR_LYFILL='gap'"
# A: one clip, nothing else
lyx("ref", "CL=[{a:0,b:8,sp:1,src:0}];EFX=[];EDLK=lkNew();edTL()", ref=True)
lyx("A", LY)
# F: two clips + a transition (composition effect after the layers)
lyx("refF", "CL=[{a:0,b:4,sp:1,src:0},{a:4,b:8,sp:1,src:0,tx:'g:CrossZoom',td:.6}];edTL()", ref=True)
lyx("F", LY)
# G: one clip + an effect from 1 to 3 s
lyx("refG", "CL=[{a:0,b:8,sp:1,src:0}];edTL();const fi=FXL.findIndex(x=>/film burn/i.test(x[0]));EFX=[{f:fi>=0?fi:4,o0:1,o1:3,k:.9}]", ref=True)
lyx("G", LY)
# D: one clip + a look
lyx("refD", "EFX=[];EDLK=Object.assign(lkNew(),{f:3,k:.9})", ref=True)
lyx("D", LY)
# V: the layer VISIBLE (moved, turned 15 degrees, opacity .8) with the look: Media3 vs the page drawing the same (old way, phone pictures)
VJS = "const L=OVL[OVL.length-1];L.o0=1;L.o1=7;L.op=.8;L.r=15;L.x=OF.x+OF.w*.65;L.y=OF.y+OF.h*.45;L.w=OF.w*.3;window.BR_LYFILL='gap'"
r = ev("""(async()=>{try{%s;M3BAD=true;const r=await offlineExport();M3BAD=false;if(blob)await m3Put('ref.mp4',blob);return JSON.stringify({r:r,enc:LASTENC})}catch(e){M3BAD=false;return 'ERR '+(e&&e.stack||e)}})()""" % VJS, 300)
sh(f"adb exec-out run-as {PK} cat cache/m3/ref.mp4 > shots/lyx_refV.mp4"); log("LYX refV", r)
lyx("V", VJS)
# VS: the same visible layer at 2x speed (Media3 SpeedChangeEffect on the layer vs the page's own pictures)
VSJ = VJS + ";L.sp=2;L.o1=Math.min(L.o0+3,8)"
r = ev("""(async()=>{try{%s;M3BAD=true;const r=await offlineExport();M3BAD=false;if(blob)await m3Put('ref.mp4',blob);return JSON.stringify({r:r,enc:LASTENC})}catch(e){M3BAD=false;return 'ERR '+(e&&e.stack||e)}})()""" % VSJ, 300)
sh(f"adb exec-out run-as {PK} cat cache/m3/ref.mp4 > shots/lyx_refVS.mp4"); log("LYX refVS", r)
lyx("VS", VSJ)
# CV (v143): a speed curve (Hero) on the main clip: Media3 SpeedProvider vs the old way (the page picks each picture itself)
ev("window.BR_M3CV=true;1", 10)  # v160: curves are saved by the page; the switch keeps testing Media3
lyx("refCV", "CL=[{a:0,b:8,sp:1,src:0,cv:CVP.hero.p}];EFX=[];EDLK=lkNew();edTL();window.BR_LYFILL='gap'", ref=True)
lyx("CV", LY)
log("CV STEPS", ev("""(()=>{const q=clList()[0],st=clSteps(q);let o=0;for(let i=0;i<st.length;i+=2){const s1=i+2<st.length?st[i+2]:q.b-q.a;o+=(s1-st[i])/st[i+1]}return JSON.stringify({len:+clLen().toFixed(3),sum:+o.toFixed(3),n:st.length/2,why:m3Why()})})()""", 20))
# CVL (v143): the visible layer with a Bullet curve, main clip back to one speed
CVLJ = "CL=[{a:0,b:8,sp:1,src:0}];edTL();" + VJS + ";L.sp=1;L.cv=CVP.bullet.p;delete L.cw;L.o1=Math.min(8,L.o0+3/spM(L))"
r = ev("""(async()=>{try{%s;M3BAD=true;const r=await offlineExport();M3BAD=false;if(blob)await m3Put('ref.mp4',blob);return JSON.stringify({r:r,enc:LASTENC})}catch(e){M3BAD=false;return 'ERR '+(e&&e.stack||e)}})()""" % CVLJ, 300)
sh(f"adb exec-out run-as {PK} cat cache/m3/ref.mp4 > shots/lyx_refCVL.mp4"); log("LYX refCVL", r)
lyx("CVL", CVLJ)
ev("""(()=>{const L=OVL[OVL.length-1];delete L.cv;delete L.cw;L.sp=1;window.BR_M3CV=false;return 1})()""", 10)
for v, r in [("A", "ref"), ("F", "refF"), ("G", "refG"), ("D", "refD"), ("V", "refV"), ("VS", "refVS"), ("CV", "refCV"), ("CVL", "refCVL")]: psnr(v, r)
sh("for t in 0.5 1.5 3 4.5 6.5 7.5; do ffmpeg -v error -y -ss $t -i shots/lyx_V.mp4 -frames:v 1 -vf scale=240:-1 shots/lv_$t.png; ffmpeg -v error -y -ss $t -i shots/lyx_refV.mp4 -frames:v 1 -vf scale=240:-1 shots/lr_$t.png; done")
ev("""(()=>{window.BR_LYFILL='';EDLK=lkNew();EFX=[];CL=[{a:0,b:8,sp:1,src:0}];edTL();return 1})()""", 10)
sh("ffmpeg -v error -y -i shots/ly1_m3.mp4 -vf \"select='not(mod(n\\,20))',scale=180:-1,tile=6x1\" -frames:v 1 shots/ly1_sheet.jpg")
log("LYFILE", sh("ffprobe -v error -show_entries stream=codec_type,width,height,nb_frames,duration -of csv=p=0 shots/ly1_m3.mp4 | tr '\\n' ' '"))
log("OVERLAY DONE", ev("""(()=>{OVL.forEach(lyFree);OVL=[];EDOSEL=-1;edTL();return 'cleared'})()""", 20))

# 7e) v114: the song is longer than the video -> the video plays once, then black until the song ends (Media3: the same file turned black)
log("M3 TAIL", ev("""(async()=>{try{if(!au.src||curVid)return 'no song loaded, skipped';const ad=au.duration||0,n=clLen();if(!(ad>n+1))return 'song too short '+ad+' '+n;
 CS=0;CE=Math.min(ad,n+2.5);au.pause();const o={why:m3Why(),len:n,end:edEnd(),clips:m3Clips(edEnd()).map(c=>[c.a,c.b,c.black||0])};const t0=performance.now();o.r=await offlineExport();
 o.secs=Math.round((performance.now()-t0)/1000);o.enc=LASTENC;o.m3bad=M3BAD;o.msg=msg.textContent;return JSON.stringify(o)}catch(e){return 'ERR '+(e&&e.stack||e)}})()""", 300))
# 7c2) v128 keyframes + mirror by Media3: zoom, move, rotation past 180, opacity, mirror, a 2x clip; then the old way, compared picture by picture
log("M3 KF", ev("""(async()=>{try{EFX=[];EDLK=lkNew();CL=[{a:0,b:4,sp:1,src:0,motion:[{t:.5,v:[100,0,0,0,100],e:1},{t:3.5,v:[150,20,-10,200,60],e:3}]},{a:4,b:8,sp:2,src:0,fl:true,motion:[{t:4.5,v:[80,0,0,-30,100],e:0},{t:7.5,v:[120,5,5,30,90],e:0}]}];edTL();
 XQW=720;CS=0;CE=clLen();au.pause();const o={why:m3Why(),len:clLen()};const t0=performance.now();o.r=await offlineExport();o.secs=Math.round((performance.now()-t0)/1000);
 o.enc=LASTENC;o.m3out=M3OUT;o.m3bad=M3BAD;o.fx=M3FXN;o.msg=msg.textContent;return JSON.stringify(o)}catch(e){return 'ERR '+(e&&e.stack||e)}})()""", 300))
log("M3 KF REF", ev("""(async()=>{try{window.BR_NOM3KF=true;M3BAD=true;const t0=performance.now();const r=await offlineExport();M3BAD=false;window.BR_NOM3KF=false;const o={r:r,secs:Math.round((performance.now()-t0)/1000),enc:LASTENC,size:blob&&blob.size};
 if(blob)await m3Put('ref.mp4',blob);
 const P='/data/user/0/io.github.beatreelapp.twa.test/cache/m3/';const m3u=Capacitor.convertFileSrc(P+'m3_out.mp4'),refu=URL.createObjectURL(blob);
 const grab=async(src,t)=>{const v=document.createElement('video');v.muted=true;v.preload='auto';v.src=src;await new Promise(z=>{v.onloadeddata=z;v.onerror=z;setTimeout(z,9000)});v.currentTime=t;await new Promise(z=>{v.onseeked=z;setTimeout(z,6000)});
  const c=document.createElement('canvas');c.width=90;c.height=160;const x=c.getContext('2d');x.drawImage(v,0,0,90,160);return [x.getImageData(0,0,90,160).data,v.videoWidth+'x'+v.videoHeight]};
 o.cmp={};const T=[0.4,1.5,2.6,3.6,4.3,5.5],K=document.createElement('canvas');K.width=160*T.length;K.height=180;const kx=K.getContext('2d');
 for(let j=0;j<T.length;j++){const t=T[j],a=await grab(m3u,t),b=await grab(refu,t);let s=0;for(let i=0;i<a[0].length;i+=4)s+=Math.abs(a[0][i]-b[0][i])+Math.abs(a[0][i+1]-b[0][i+1])+Math.abs(a[0][i+2]-b[0][i+2]);o.cmp[t]=+(s/(90*160*3)).toFixed(1);o.sz=a[1]+' vs '+b[1];
  const ia=new ImageData(a[0],90,160),ib=new ImageData(b[0],90,160),ca=document.createElement('canvas');ca.width=90;ca.height=160;const cx=ca.getContext('2d');cx.putImageData(ia,0,0);kx.drawImage(ca,0,0,90,160,j*160,0,160,90);cx.putImageData(ib,0,0);kx.drawImage(ca,0,0,90,160,j*160,90,160,90)}
 o.img=K.toDataURL('image/jpeg',.75);
 return JSON.stringify(o)}catch(e){M3BAD=false;return 'ERR '+(e&&e.stack||e)}})()""", 300))
