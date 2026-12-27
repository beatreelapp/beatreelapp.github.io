# Full check of Edit (v168+): every tool, the 15 edits by name, saving both ways; the saved picture is compared with the preview.
# Runs in the virtual phone (emu-edit.yml), or on a computer: LOCAL=1 with Chrome on port 9222 and the site on port 8765.
import json, os, subprocess, sys, time, base64, io, re, urllib.request
import websocket, numpy as np
from PIL import Image, ImageDraw
LOCAL = os.environ.get("LOCAL") == "1"; ONLY = os.environ.get("ONLY", ""); PK = "io.github.beatreelapp.twa.test"; CACHE = f"/data/user/0/{PK}/cache/"
os.makedirs("shots", exist_ok=True)
def sh(c): return subprocess.run(c, shell=True, capture_output=True, text=True).stdout
def log(*a): print(*a, flush=True)
if not LOCAL:
    sock = None
    for _ in range(60):
        for line in sh("adb shell cat /proc/net/unix").splitlines():
            if "webview_devtools_remote" in line: sock = line.split("@")[-1].strip(); break
        if sock: break
        time.sleep(2)
    if not sock: log("NO DEVTOOLS SOCKET"); sys.exit(1)
    sh(f"adb forward tcp:9222 localabstract:{sock}")
page = next(p for p in json.load(urllib.request.urlopen("http://localhost:9222/json")) if p.get("type") == "page")
ws = websocket.create_connection(page["webSocketDebuggerUrl"], timeout=900, suppress_origin=True); n = [0]
def ev(js, timeout=300):
    n[0] += 1; ws.send(json.dumps({"id": n[0], "method": "Runtime.evaluate", "params": {"expression": js, "awaitPromise": True, "returnByValue": True, "userGesture": True}}))
    ws.settimeout(timeout)
    while True:
        m = json.loads(ws.recv())
        if m.get("id") == n[0]:
            r = m.get("result", {})
            if "exceptionDetails" in r: return "JS ERROR " + json.dumps(r["exceptionDetails"])[:500]
            return r.get("result", {}).get("value")
LIB = r"""(()=>{window.ZT={err:[]};if(!window.__h){window.__h=1;addEventListener('error',e=>ZT.err.push('E '+e.message+' @'+(e.lineno||'')));addEventListener('unhandledrejection',e=>ZT.err.push('R '+String(e.reason&&e.reason.message||e.reason).slice(0,160)));const b0=bug;bug=(w,m)=>{ZT.err.push('bug '+w+' '+String(m).slice(0,160));try{return b0(w,m)}catch(_){}}}
const W=ms=>new Promise(r=>setTimeout(r,ms));ZT.W=W;
ZT.file=async(name,type)=>{const u=window.LOCALT?'/_t/'+name:Capacitor.convertFileSrc('%s'+name);const r=await fetch(u);if(!r.ok)throw new Error('no file '+name);const f=new File([await r.blob()],name,{type:type||'video/mp4'});if(!window.LOCALT)f._np='%s'+name;return f};
ZT.video=async name=>{const f=await ZT.file(name);$('vf').onchange({target:{files:[f],value:''}});await W(800);for(let i=0;i<80&&!(clDur()>0&&$('bgv').readyState>=2);i++)await W(300);return clDur()};
ZT.song=async name=>{const f=await ZT.file(name,'audio/mpeg');$('f').onchange({target:{files:[f],value:''}});for(let i=0;i<60&&!edMuOn();i++)await W(400);await W(1500);return edMuOn()};
ZT.reset=()=>{au.pause();try{agClose()}catch(_){}EDSUB='';EDOSEL=-1;EDFSEL=-1;EDMSEL=false;CLSEL=-1;EDLY=false;OVL.forEach(lyFree);OVL=[];EFX=[];EDLK=lkNew();EDVV=null;EDBG={m:'blur',om:'crop',k:2,c:'#000000',p:0};const t=$('ttl');if(t.value){t.value='';t.dispatchEvent(new Event('input'))}edRSet('orig');CL=[{a:0,b:Math.min(8,clDur()),sp:1,src:0}];edSet(edCopyL());edTL();M3BAD=false;ZT.err.length=0};
ZT.grab=async t=>{CLSEL=-1;EDOSEL=-1;EDSUB='';au.pause();edGo(t);await W(350);for(let i=0;i<20&&($('bgv').seeking||$('bgv').readyState<2);i++)await W(150);await W(350);frameBody();const R=EDR==='framed'?{x:0,y:0,w:720,h:1280}:OF,k=cv.width/720,c2=document.createElement('canvas');c2.width=96;c2.height=Math.round(96*R.h/R.w/2)*2;c2.getContext('2d').drawImage(cv,R.x*k,R.y*k,R.w*k,R.h*k,0,0,c2.width,c2.height);return c2.toDataURL('image/png')};
ZT.save=async()=>{XQW=window.CKQ||360;au.pause();CS=0;CE=edEnd();const t0=performance.now(),o={why:m3Why(),len:+edEnd().toFixed(2)};o.r=await Promise.race([offlineExport(),W(600000).then(()=>'TIMEOUT')]);o.secs=Math.round((performance.now()-t0)/1000);o.m3=!!M3OUT;o.bad=!!M3BAD;o.enh=!!M3ENH;o.enhbad=ENHBAD;if(!M3OUT&&blob&&!window.LOCALT)await m3Put('chk.mp4',blob);return o};
ZT.b64=async()=>{const a=new Uint8Array(await blob.arrayBuffer());let s='';for(let i=0;i<a.length;i+=32768)s+=String.fromCharCode.apply(null,a.subarray(i,i+32768));return btoa(s)};
ZT.recipe=async k=>{agOpen();agRecipe(k);await W(300);const wb=[...document.querySelectorAll('#agm [data-who=robot]')].pop();if(wb)wb.click();await W(700);for(let i=0;i<2400;i++){if(!AG.busy)break;AG.fast=true;await W(150)}await W(900);return{msg:msg.textContent,n:clList().length,len:+clLen().toFixed(2),end:+edEnd().toFixed(2),mu:edMuOn()?+(EDMU[0].e-EDMU[0].s).toFixed(2):0,tx:clList().filter(q=>q.tx&&q.tx!=='none').length,fx:EFX.length,want:{tx:!!(RC[k].tr||RC[k].trs||RC[k].dt),fx:(RC[k].fx||[]).length}}};
return APPV})()""" % (CACHE, CACHE)
R = []; NS = [0]
def res(name, ok, info=""):
    R.append((name, bool(ok), str(info))); log("T|" + ("PASS" if ok else "FAIL") + "|" + name + "|" + str(info)[:900])
def js(body, timeout=300):
    r = ev("(async()=>{try{return JSON.stringify(await(async()=>{%s})())}catch(e){return JSON.stringify({ERR:String(e&&e.stack||e).slice(0,400)})}})()" % body, timeout)
    try: return json.loads(r)
    except Exception: return {"ERR": str(r)[:400]}
def errs():
    e = js("const e=ZT.err.slice();ZT.err.length=0;return e"); return [x for x in e if not re.search(r"workers\.dev|ResizeObserver|Failed to fetch|NetworkError|ResizeObserver|hit|no video chip", x)] if isinstance(e, list) else [str(e)]
def check(name, body, test, timeout=300):
    if ONLY and not re.search(ONLY, name): return None
    t0 = time.time(); o = js("ZT.err.length=0;" + body, timeout); e = errs()
    try: good = not (isinstance(o, dict) and "ERR" in o) and test(o) and not e
    except Exception as x: good = False; e.append("test " + str(x))
    res(name, good, json.dumps(o, ensure_ascii=False)[:800] + (" ERRORS " + str(e[:3]) if e else "") + f" {time.time()-t0:.0f}s"); return o
def media(fn):
    v = sh(f"ffprobe -v error -select_streams v -show_entries stream=width,height,nb_frames,duration -of csv=p=0 {fn}").strip().split(",")
    a = sh(f"ffprobe -v error -select_streams a -show_entries stream=duration -of csv=p=0 {fn}").strip(); return v, a
def saveck(name, times=(0.6, 2.2, 3.7, 5.3), lim=16, audio=None, setup="", limit=900):
    """save the project, then compare its pictures with the preview at some times"""
    if ONLY and not re.search(ONLY, name): return
    t0 = time.time(); s0 = js("ZT.err.length=0;" + setup + ";return {end:edEnd(),cuts:clList().map((q,k)=>[clStart(k),k&&q.tx&&q.tx!=='none'&&!(GLT&&GLT.t[trGN(q.tx)]||{}).ts?trTD(q):0])}")
    if "ERR" in s0: res(name, False, s0); return
    ts = [t for t in times if t < s0["end"] - .15]
    # inside a transition the paused preview shows another outgoing picture than the saved file: move just after it
    for i, t in enumerate(ts):
        for c, td in s0["cuts"]:
            if td and c - .08 <= t <= c + td + .06: ts[i] = t = round(c + td + .09, 3)
    ts = [t for t in ts if t < s0["end"] - .15 and not any(td and c - .08 <= t <= c + td + .06 for c, td in s0["cuts"])]; pv = []
    if not ts: ts = [.3]
    js(f"await ZT.grab({ts[0]+.3})")  # the first picture after a change can be an old one
    for t in ts:
        d = js(f"return await ZT.grab({t})"); pv.append(np.asarray(Image.open(io.BytesIO(base64.b64decode(d.split(",")[1]))).convert("RGB"), float) if isinstance(d, str) else None)
    o = js("return await ZT.save()", limit); NS[0] += 1; fn = "shots/s%02d_%s.mp4" % (NS[0], re.sub(r"\W+", "_", name))
    if o.get("ERR") or o.get("r") not in ("ok", True): res(name, False, f"{o} {errs()[:3]}"); return
    if LOCAL: open(fn, "wb").write(base64.b64decode(ev("ZT.b64()")))
    else: sh(f"adb exec-out run-as {PK} cat cache/m3/{'m3_out' if o['m3'] else 'chk'}.mp4 > {fn}")
    (v, a) = media(fn); bad = []; dif = []; tiles = []
    try: dur = float(v[2])
    except Exception: res(name, False, f"file {v} {o}"); return
    if abs(dur - o["len"]) > .25: bad.append(f"length {dur} instead of {o['len']}")
    if not a: bad.append("no sound track")
    for t, p in zip(ts, pv):
        if p is None: bad.append("preview"); continue
        h, w = p.shape[:2]; best = 1e9; bi = None
        for dt in (0, -.034, .034, -.067, .067, .1):
            raw = subprocess.run(f"ffmpeg -v error -ss {max(0,t+dt):.3f} -i {fn} -frames:v 1 -vf scale={w}:{h}:flags=area -f rawvideo -pix_fmt rgb24 -", shell=True, capture_output=True).stdout
            if len(raw) == w*h*3:
                q = np.frombuffer(raw, np.uint8).reshape(h, w, 3).astype(float); d = np.abs(q-p).mean()
                if d < best: best, bi = d, q
        dif.append(round(float(best), 1)); tiles.append((p, bi))
        if best > lim: bad.append(f"picture at {t}s differs {best:.0f}")
    u = sh(f"ffmpeg -v error -i {fn} -vf scale=64:-2 -an -f framemd5 - | grep -v '^#' | awk -F, '{{print $6}}' | sort -u | wc -l").strip(); nf = int(dur*30)
    if nf and int(u or 0) < nf*.35: bad.append(f"only {u} different pictures of {nf}")
    if audio:
        lv = []
        for x, y in audio["ranges"]:
            z = re.search(r"max_volume: (-?[\d.]+|-inf)", subprocess.run(f"ffmpeg -ss {x} -t {y-x} -i {fn} -vn -af volumedetect -f null -", shell=True, capture_output=True, text=True).stderr); lv.append(-91 if not z or z.group(1) == "-inf" else float(z.group(1)))
        if not audio["ok"](lv): bad.append("sound " + str(lv))
        o["lv"] = lv
    if tiles:
        h, w = tiles[0][0].shape[:2]; im = Image.new("RGB", (w*len(tiles), h*2))
        for i, (p, q) in enumerate(tiles):
            im.paste(Image.fromarray(p.astype(np.uint8)), (i*w, 0)); im.paste(Image.fromarray((q if q is not None else p*0).astype(np.uint8)), (i*w, h))
        im.save(fn[:-4] + ".jpg")
    e = errs(); os.path.getsize(fn) > 6e6 and os.remove(fn)
    res(name, not bad and not e, f"{'fast' if o['m3'] else 'slow'} why={o['why']} {o['secs']}s file {v} diff {dif} {o.get('lv','')} enh={o.get('enh')}/{o.get('enhbad')} {bad} {e[:3]}")
if LOCAL: ev("window.LOCALT=1")
log("APP", ev(LIB))
ev("(async()=>{try{if(window.BRN&&BRN.hideHome)await BRN.hideHome()}catch(_){}const h=document.getElementById('home');if(h&&window.LOCALT)h.remove();brEdit();PRO=true})()"); time.sleep(3)
check("open video", "return {d:await ZT.video('ec.mp4'),on:EDON}", lambda o: o["d"] > 20 and o["on"])
# ---- cutting
check("split / delete / undo / redo", "ZT.reset();await ZT.W(300);edGo(3);edSplit();const a=clList().length;CLSEL=0;edTL();edDel();const b=clLen();edUndo();const c=clList().length;edRedo();const d=clList().length;edUndo();return{a,b,c,d}", lambda o: o["a"] == 2 and abs(o["b"]-5) < .1 and o["c"] == 2 and o["d"] == 1)
check("plus on the red line: gap, close, photo in the middle, effects follow, undo", """ZT.reset();edGo(3);edSplit();EFX=[{f:0,o0:.5,o1:1,k:50},{f:0,o0:4,o1:4.6,k:50}];CLSEL=-1;edGo(3.6);edTL();await ZT.W(400);const o={};$('edpb').click();await ZT.W(300);o.gap=!!$('edgp')&&!!$('edpm')&&$('edpm').children.length;o.at=+edPos().toFixed(2);
$('edpb').click();await ZT.W(300);o.shut=!$('edgp')&&!$('edpm')&&clList().length;const c=document.createElement('canvas');c.width=400;c.height=600;c.getContext('2d').fillRect(0,0,400,600);const b=await new Promise(r=>c.toBlob(r,'image/jpeg'));
EDINS={at:1,on:1};await new Promise(r=>edAddMedia(new File([b],'p.jpg',{type:'image/jpeg'}),false,true,r));EDINS=null;o.w=clList().map(q=>+cW(q).toFixed(1));o.fx=EFX.map(e=>+e.o0.toFixed(1));edUndo();await ZT.W(300);o.un=[clList().length,+EFX[1].o0.toFixed(1)];EFX=[];edTL();return o""", lambda o: o["gap"] == 3 and abs(o["at"]-3) < .05 and o["shut"] == 2 and len(o["w"]) == 3 and o["fx"][0] == .5 and abs(o["fx"][1]-4-o["w"][1]) < .15 and o["un"] == [2, 4.0])
check("copy a clip", "ZT.reset();edGo(3);edSplit();CLSEL=0;edTL();edCopy();return{n:clList().length,len:clLen()}", lambda o: o["n"] == 3 and abs(o["len"]-11) < .1)
check("auto split", "ZT.reset();CL=[{a:0,b:clDur(),sp:1,src:0}];edSet(edCopyL());await edAutoSplit();return{n:clList().length,l:window.ASLAST}", lambda o: 9 <= o["n"] <= 14, 400)
# ---- each tool, then the saved file against the preview
saveck("save: plain cut", setup="ZT.reset();CL=[{a:1,b:4,sp:1,src:0},{a:9,b:13,sp:1,src:0}];edSet(edCopyL())", audio={"ranges": [(0.3, 2.5), (3.5, 6.5)], "ok": lambda l: min(l) > -40})
saveck("save: speed 2x and 0.5x", setup="ZT.reset();CL=[{a:0,b:6,sp:2,src:0},{a:8,b:10,sp:.5,src:0}];edSet(edCopyL())")
saveck("save: speed curve", setup="ZT.reset();CL=[{a:0,b:8,sp:1,src:0,cv:CVP.hero.p}];edSet(edCopyL())", times=(0.6, 1.8, 3.2))
saveck("save: keyframes zoom move turn", setup="ZT.reset();CL=[{a:0,b:7,sp:1,src:0,motion:[{t:.5,v:[100,0,0,0,100],e:1},{t:3.5,v:[150,15,-10,30,100],e:3},{t:6,v:[110,0,0,0,60],e:0}]}];edSet(edCopyL())")
saveck("save: mirror", setup="ZT.reset();CL=[{a:0,b:6,sp:1,src:0,fl:true}];edSet(edCopyL())")
saveck("save: look", setup="ZT.reset();EDLK=Object.assign(lkNew(),{f:3,k:.9,v:.4});edTL()")
saveck("save: title", setup="ZT.reset();const t=$('ttl');t.value='BeatReel check';t.dispatchEvent(new Event('input'))")
saveck("save: format 9:16 fill", setup="ZT.reset();edRSet('fill');await ZT.W(400)")
saveck("save: format framed", setup="ZT.reset();edRSet('framed');await ZT.W(400)", lim=20)
# v213: shapes with a background around the whole picture (blur, colour, moving clip, a tall second video, after the last clip)
_B = "ZT.reset();EDBG={m:'%s',om:'crop',k:%d,c:'#5ab4f0',p:0};edRSet('%s');await ZT.W(400)"
saveck("save: shape 9:16 blur", setup=_B % ("blur", 2, "r916"))
saveck("save: shape 1:1 strong blur", setup=_B % ("blur", 3, "r11"))
saveck("save: shape 4:5 colour", setup=_B % ("color", 2, "r45"))
saveck("save: shape 2.35:1 light blur", setup=_B % ("blur", 1, "r235"))
saveck("save: shape 9:16 crop", setup=_B % ("crop", 2, "r916"))
saveck("save: shape blur + moved clip + look + effect", setup=_B % ("blur", 2, "r916") + ";CL[0].motion=[{t:0,v:[120,6,-8,12,100],e:0},{t:6,v:[70,-10,10,-20,80],e:0}];edSet(edCopyL());await ZT.W(300)")
saveck("save: shape photo background", setup=_B % ("img", 2, "r34") + ";{const o=document.createElement('canvas');o.width=300;o.height=500;const x=o.getContext('2d'),g=x.createLinearGradient(0,0,300,500);g.addColorStop(0,'#e76f51');g.addColorStop(1,'#173149');x.fillStyle=g;x.fillRect(0,0,300,500);const i=new Image();i.src=o.toDataURL();await i.decode();EDBI=i}")
for m in ("line", "mirror", "circle"):
    saveck("save: mask " + m, setup="ZT.reset();CL=[{a:0,b:6,sp:1,src:0,mk:Object.assign(mkNew('%s'),{a:20,f:.1})}];edSet(edCopyL())" % m)
saveck("save: mask with keyframes", setup="ZT.reset();CL=[{a:0,b:6,sp:1,src:0,mk:mkNew('circle'),motion:[{t:0,v:[100,0,0,0,100],e:0,mk:[.3,.5,0,0,.3,.3]},{t:5,v:[100,0,0,0,100],e:0,mk:[.7,.5,0,0,.8,.8]}]}];edSet(edCopyL())")
PH = "const c2=document.createElement('canvas');c2.width=400;c2.height=300;const x2=c2.getContext('2d');x2.fillStyle='#e07020';x2.fillRect(0,0,400,300);x2.fillStyle='#fff';x2.fillRect(40,40,120,90);const pb=await new Promise(r=>c2.toBlob(r,'image/png'));edGo(0);edAddOvl(new File([pb],'o.png',{type:'image/png'}));await ZT.W(1500);const o=OVL[OVL.length-1];o.o0=0;o.o1=6;o.w=OF.w*.5;"
saveck("save: photo layer", setup="ZT.reset();" + PH + "edTL()")
saveck("save: photo layer with mask and keyframes", setup="ZT.reset();" + PH + "o.mk=mkNew('line');o.motion=[{t:0,v:[50,-20,0,0,100],e:0,mk:[.5,.2,0,0,.3,.5]},{t:5,v:[90,20,0,40,100],e:0,mk:[.5,.8,30,.1,.3,.5]}];edTL()")
MF = "ZT.reset();await gltLoad();CL=[{a:0,b:2,sp:1,src:0},{a:9,b:11,sp:1,src:0,tx:'g:MangaClassic',td:1.6},{a:4,b:6,sp:1,src:0,tx:'g:MangaClassic',td:1.6,tk:.4,tz:.4,ts:1,tn:.7,tb:1}];edSet(edCopyL());"
def twoways(name, setup, times, lim=8):
    """phone only: the fast save and the page's save, compared picture by picture"""
    if LOCAL or (ONLY and not re.search(ONLY, name)): return
    F = []; o = {}
    for sw in (0, 1):
        js("ZT.err.length=0;window.BR_NOM3=%d;window.BR_NOENH=1;" % sw + setup); o = js("return await ZT.save()", 900); fn = "shots/tw%d.mp4" % sw
        if o.get("r") not in ("ok", True) or bool(o["m3"]) == bool(sw): res(name, False, f"{sw} {o} {errs()[:3]}"); js("window.BR_NOM3=0;window.BR_NOENH=0"); return
        sh(f"adb exec-out run-as {PK} cat cache/m3/{'m3_out' if o['m3'] else 'chk'}.mp4 > {fn}"); F.append(fn)
    js("window.BR_NOM3=0;window.BR_NOENH=0"); im = []; dif = []
    def pic(fn, t):
        raw = subprocess.run(f"ffmpeg -v error -ss {t:.3f} -i {fn} -frames:v 1 -vf scale=320:180:flags=area -f rawvideo -pix_fmt rgb24 -", shell=True, capture_output=True).stdout
        return np.frombuffer(raw, np.uint8).reshape(180, 320, 3).astype(float) if len(raw) == 320*180*3 else np.zeros((180, 320, 3))
    for t in times:
        a = pic(F[0], t); q = min(((np.abs(a-b).mean(), i, b) for i, b in enumerate(pic(F[1], t+d) for d in (0, -.034, .034))), key=lambda z: z[0]); dif.append(round(float(q[0]), 1)); im.append(np.vstack([a, q[2]]))
    Image.fromarray(np.hstack(im).astype(np.uint8)).save("shots/" + re.sub(r"\W+", "_", name) + ".jpg"); res(name, max(dif) < lim, f"diff {dif}")
check("manga: list, strength, apply to all, undo", MF + "const n=GLT.tabs.find(t=>t.mf).items.length,bad=[];const g=trGL();GLT.tabs.find(t=>t.mf).items.forEach(x=>{if(!trProg(g,x))bad.push(x)});edSnap();CL[2].tk=.7;const s2=CL[2].tk;edUndo();return{n,bad,a:trMF(CL[1]),b:trMF(CL[2]),s2,f:[trFind('manga'),trFind('MangaBlood'),trFind('manga ice dots')]}", lambda o: o["n"] == 24 and not o["bad"] and o["a"] == [1, .2, .5, 1, 0] and o["b"] == [.4, .4, 1, .7, 1] and o["f"] == ["g:MangaClassic", "g:MangaBlood", "g:MangaIceDots"])
twoways("save: manga two ways", MF + "await ZT.W(300)", (2.1, 2.3, 2.6, 3.1, 4.15, 4.4, 4.9), 12)
saveck("save: manga flash", setup=MF, times=(0.6, 1.8, 3.8, 5.7), lim=12)
GN = "ZT.reset();CL=[{a:0,b:7,sp:1,src:0}];edSet(edCopyL());edGo(0);await edAddGen('dots');await ZT.W(400);const o=OVL[EDOSEL];o.o0=0;o.o1=6;"
check("blend: dots, undo, panel", GN + "const a=o.bl,b=o.op,n=[...document.querySelectorAll('#edsub button')].map(x=>x.textContent);document.querySelectorAll('#edsub button')[2].click();const c2=o.bl;edUndo();const d=OVL[0].bl;await edAddGen('white');return{a,b,n,c2,d,w:+(OVL[EDOSEL].o1-OVL[EDOSEL].o0).toFixed(2),wb:OVL[EDOSEL].bl||null}", lambda o: o["a"] == "overlay" and o["b"] == .25 and o["n"] == ["Normal", "Overlay", "Multiply", "Darken", "Screen"] and o["c2"] == "multiply" and o["d"] == "overlay" and o["w"] == .2 and o["wb"] is None)
for m in ("overlay", "multiply", "darken", "screen"):
    saveck("save: blend dots " + m, setup=GN + "o.bl='%s';o.op=.8;o.w*=4;edTL()" % m, lim=12)
saveck("save: blend photo turned, fading", setup="ZT.reset();CL=[{a:0,b:3,sp:1,src:0},{a:9,b:12,sp:1,src:0}];edSet(edCopyL());" + PH + "o.bl='overlay';o.r=25;o.motion=[{t:0,v:[60,0,0,25,100],e:0},{t:5,v:[60,20,0,25,10],e:0}];edTL()", lim=8)
saveck("save: blend under a normal colour", setup=GN + "o.bl='multiply';o.op=.6;o.w*=4;edGo(2);await edAddGen('red');OVL[EDOSEL].o1=3;edTL()", lim=12)
saveck("save: blend over a photo (page)", setup=GN + "const g=o;" + PH.replace("const o=", "const o2=").replace("o.o0=0;o.o1=6;o.w=OF.w*.5;", "o2.o0=0;o2.o1=6;o2.w=OF.w*.5;o2.tr=0;g.tr=1;lyNorm();") + "edTL()", lim=8)
saveck("save: video layer", setup="ZT.reset();edGo(0);edAddOvl(await ZT.file('ec2.mp4'));await ZT.W(1500);const o=OVL[OVL.length-1];for(let i=0;i<100&&!(lyS(o).px||(o.vd&&lyS(o).d));i++)await ZT.W(400);o.o0=0;o.o1=5;o.w=OF.w*.4;o.x=OF.x+OF.w*.7;edTL();await ZT.W(1500)", lim=20)
saveck("save: second video", setup="ZT.reset();edAddMedia(await ZT.file('ec2.mp4'),false);await ZT.W(4000);CL=[{a:0,b:3,sp:1,src:0},{a:0,b:3,sp:1,src:SRCS.length-1}];edSet(edCopyL());await ZT.W(800)", lim=20, times=(0.6, 2.2, 3.7, 5.3))
EN = "ZT.reset();window.CKQ=1080;CL=[{a:9,b:11,sp:1,src:0}];edSet(edCopyL());"
saveck("save: enhance off, 1080", setup=EN + "window.BR_NOENH=1", times=(0.4, 1.2))
saveck("save: enhance on, 1080", setup=EN + "window.BR_NOENH=0", times=(0.4, 1.2))
saveck("save: enhance with a video layer", setup="window.CKQ=720;ZT.reset();CL=[{a:0,b:2,sp:1,src:0},{a:9,b:11,sp:2,src:0}];edSet(edCopyL());edGo(0);edAddOvl(await ZT.file('ec2.mp4'));await ZT.W(1500);const o=OVL[OVL.length-1];for(let i=0;i<100&&!(lyS(o).px||(o.vd&&lyS(o).d));i++)await ZT.W(400);o.o0=0;o.o1=3;o.w=OF.w*.7;edTL();await ZT.W(1500)", lim=20, times=(0.6, 2.5))
ev("window.CKQ=0")
FZ = "ZT.reset();CL=[{a:1,b:4,sp:1,src:0},{a:6,b:9,sp:1,src:0}];edSet(edCopyL());edGo(%s);await ZT.W(1200);await edFreeze();await ZT.W(600);"
check("freeze: cut, still picture, undo", FZ % 1.5 + "const L=clList().map(q=>[q.a,q.b,q.src]),n=edTotal();edUndo();await ZT.W(400);return{L,n,u:clList().length}", lambda o: len(o["L"]) == 4 and abs(o["L"][0][1]-2.5) < .05 and o["L"][1][2] > 0 and abs(o["n"]-7) < .05 and o["u"] == 2)
RV = "ZT.reset();CL=[{a:2.2,b:3.7,sp:1,src:0,motion:[{t:2.2,v:[100,0,0,0,100],e:0},{t:3.7,v:[130,0,0,0,100],e:0}]},{a:6.1,b:7.6,sp:1,src:0}];edSet(edCopyL());await ZT.W(900);edGo(.1);await ZT.W(900);CLSEL=0;edTL();"
check("reverse: backwards, same place, and back again", RV + "const px=async t=>{edGo(t);await ZT.W(900);const z=document.createElement('canvas');z.width=36;z.height=64;const g=z.getContext('2d');g.drawImage(cv,0,0,36,64);return g.getImageData(0,0,36,64).data};const df=(a,b)=>{let s=0;for(let i=0;i<a.length;i++)s+=Math.abs(a[i]-b[i]);return +(s/a.length).toFixed(1)};const M0=clList()[0].motion;const L=edCopyL();delete L[0].motion;edSet(L);await ZT.W(500);const a=await px(.2),b=await px(1.28);CLSEL=0;const t0=performance.now();await edReverse();const ms=Math.round(performance.now()-t0),m=msg.textContent;await ZT.W(500);const q=clList()[0],ra=await px(.2),rb=await px(1.28),S=SRCS[q.src]||{};CLSEL=0;await edReverse();const z=clList()[0];return{way:(window.RVLAST||{}).enc,why:(window.RVLAST||{}).why,nat:(window.RVLAST||{}).ms,n:(window.RVLAST||{}).n,ms,m,src:q.src,len:+(q.b-q.a).toFixed(2),d:S.d,np:S.np,ab:df(a,b),x:[df(a,rb),df(b,ra)],y:[df(a,ra),df(b,rb)],back:[z.src||0,+z.a.toFixed(2),+z.b.toFixed(2)]}", lambda o: o["src"] > 0 and abs(o["len"]-1.5) < .06 and o["x"][0] < o["y"][0] and o["x"][1] < o["y"][1] and o["back"][0] == 0 and abs(o["back"][1]-2.2) < .06)
saveck("save: reverse with zoom", setup=RV + "await edReverse();await ZT.W(700)", times=(0.3, 0.8, 1.3, 2.2), lim=14)
check("reverse: second way", RV + "window.BR_RVSLOW=1;SRCS.forEach(x=>{if(x)delete x.rkey});const px=async t=>{edGo(t);await ZT.W(900);const z=document.createElement('canvas');z.width=36;z.height=64;const g=z.getContext('2d');g.drawImage(cv,0,0,36,64);return g.getImageData(0,0,36,64).data};const df=(a,b)=>{let s=0;for(let i=0;i<a.length;i++)s+=Math.abs(a[i]-b[i]);return +(s/a.length).toFixed(1)};const M0=clList()[0].motion;const L=edCopyL();delete L[0].motion;edSet(L);await ZT.W(500);const a=await px(.2),b=await px(1.28);CLSEL=0;const t0=performance.now();await edReverse();const ms=Math.round(performance.now()-t0),m=msg.textContent;await ZT.W(500);const q=clList()[0],ra=await px(.2),rb=await px(1.28),S=SRCS[q.src]||{};CLSEL=0;await edReverse();window.BR_RVSLOW=0;const z=clList()[0];return{way:(window.RVLAST||{}).enc,why:(window.RVLAST||{}).why,nat:(window.RVLAST||{}).ms,n:(window.RVLAST||{}).n,ms,m,src:q.src,len:+(q.b-q.a).toFixed(2),d:S.d,np:S.np,ab:df(a,b),x:[df(a,rb),df(b,ra)],y:[df(a,ra),df(b,rb)],back:[z.src||0,+z.a.toFixed(2),+z.b.toFixed(2)]}", lambda o: o["src"] > 0 and abs(o["len"]-1.5) < .06 and o["x"][0] < o["y"][0] and o["x"][1] < o["y"][1] and o["back"][0] == 0 and abs(o["back"][1]-2.2) < .06)
saveck("save: reverse, second way", setup=RV + "window.BR_RVSLOW=1;SRCS.forEach(x=>{if(x)delete x.rkey});await edReverse();window.BR_RVSLOW=0;await ZT.W(700)", times=(0.3, 0.8, 1.3, 2.2), lim=14)
saveck("save: freeze", setup=FZ % 1.5, times=(0.6, 1.8, 2.3, 3.2, 5.2))
saveck("save: freeze with effect, look, keyframes and transition", setup=FZ % 1.5 + "const L=edCopyL();L[1].lk={f:5,k:.8};L[1].motion=[{t:0,v:[100,0,0,0,100],e:0},{t:1,v:[150,0,0,20,100],e:0}];L[2].tx='g:PullIn';L[2].td=.3;await gltLoad();edSet(L);EFX.push({f:FXL.findIndex(x=>x[0]==='Shake combo'),o0:1.5,o1:2.5,k:.8});edTL()", times=(0.6, 1.8, 2.2, 3.4, 5.2), lim=20)
CUT = "const cut=async(P,ok)=>{ctOpen();await ZT.W(300);const st=$('ctst'),r=st.getBoundingClientRect(),V=CTO.api.V,cv=$('ctcv'),k=Math.min(1,1280/640);const pe=(n,x,y)=>st.dispatchEvent(new PointerEvent(n,{pointerId:5,pointerType:'mouse',clientX:r.left+V.x+x*V.s,clientY:r.top+V.y+y*V.s,bubbles:true,cancelable:true}));D0=document.querySelector('[data-t=b]').click();$('ctsz').value=40;$('ctsz').oninput({target:$('ctsz')});pe('pointerdown',P[0][0],P[0][1]);for(const q of P)pe('pointermove',q[0],q[1]);pe('pointerup',P[P.length-1][0],P[P.length-1][1]);await ZT.W(300);$(ok).click();await ZT.W(500)};var D0;"
# v215 Auto: the server is played by the page (an oval), then the real tool goes on
check("cutout: Auto button, picture and video", "ZT.reset();window.BR_CUT=async(u,o)=>{const b=await createImageBitmap(o.body),q=document.createElement('canvas');q.width=b.width;q.height=b.height;const x=q.getContext('2d');x.beginPath();x.ellipse(b.width/2,b.height/2,b.width/5,b.height/3,0,0,7);x.fill();return new Response(await new Promise(r=>q.toBlob(r,'image/png')))};CL=[{a:0,b:1.2,sp:1,src:0}];edSet(edCopyL());CLSEL=0;edGo(.3);ctOpen();for(let i=0;i<60&&!$('ctinf').textContent!=='';i++){await ZT.W(200);if(i>8&&!$('ctinf').textContent)break}$('ctau').click();for(let i=0;i<150&&!/check/.test($('ctinf').textContent);i++)await ZT.W(200);$('ctok').click();await ZT.W(500);const a=!!clList()[0].ct;edUndo();await ZT.W(200);delete window.BR_CUT;return{a,b:!!clList()[0].ct,open:!!CTO}", lambda o: o["a"] and not o["b"] and not o["open"])
check("cutout: here, undo, as a layer", CUT + FZ % 1.5 + "await cut([[200,180],[440,180]],'ctok');const a=!!clList()[1].ct;edUndo();await ZT.W(300);const b=!!clList()[1].ct;CLSEL=1;await cut([[200,180],[440,180]],'ctly');const v=OVL[OVL.length-1];return{a,b,n:OVL.length,ct:!!v.ct,o:[v.o0,v.o1],open:!!CTO}", lambda o: o["a"] and not o["b"] and o["n"] == 1 and o["ct"] and abs(o["o"][0]-1.5) < .05 and not o["open"])
CUTV = "const cutv=async(P,ok)=>{ctOpen();for(let i=0;i<200&&(!CTO||CTO.api.info.busy||!CTO.api.info.n);i++)await ZT.W(200);const st=$('ctst'),r=st.getBoundingClientRect(),V=CTO.api.V,k=CTO.api.info.W/640;const pe=(n,x,y)=>st.dispatchEvent(new PointerEvent(n,{pointerId:5,pointerType:'mouse',clientX:r.left+V.x+x*k*V.s,clientY:r.top+V.y+y*k*V.s,bubbles:true,cancelable:true}));document.querySelector('[data-t=b]').click();$('ctsz').value=40;$('ctsz').oninput({target:$('ctsz')});pe('pointerdown',P[0][0],P[0][1]);for(const q of P)pe('pointermove',q[0],q[1]);pe('pointerup',P[P.length-1][0],P[P.length-1][1]);await ZT.W(300);for(let i=0;i<600&&CTO.api.info.run;i++)await ZT.W(200);CTI=CTO.api.info;CTI.secs=CTO.secs;$(ok).click();await ZT.W(900)};var CTI;"
TWO = "ZT.reset();CL=[{a:2.1,b:3.6,sp:1,src:0},{a:6.1,b:7.6,sp:1,src:0}];edSet(edCopyL());await ZT.W(900);edGo(.1);await ZT.W(900);CLSEL=0;edTL();"
check("cutout on a video clip: here, undo, as a layer", CUTV + TWO + "await cutv([[200,180],[440,180]],'ctok');const a=!!ctMov(clList()[0]),i1=CTI;edUndo();await ZT.W(300);const b=!!clList()[0].ct;CLSEL=0;await cutv([[200,180],[440,180]],'ctly');const v=OVL[0];return{a,b,i1:{n:i1.n,m:i1.m,s:i1.secs,w:i1.W},ct:!!ctMov(v),o:[v.o0,v.o1],vol:v.vol,open:!!CTO,why:m3Why()}", lambda o: o["a"] and not o["b"] and o["i1"]["n"] >= 20 and o["i1"]["m"] == o["i1"]["n"] and o["ct"] and not o["open"] and o["vol"] == 0)
saveck("save: cutout on a video clip", setup=CUTV + TWO + "await cutv([[200,180],[440,180]],'ctok')", times=(0.3, 0.9, 1.3, 2.2), lim=14)
saveck("save: cutout on a video clip as a layer, bigger, look and effect", setup=CUTV + TWO + "await cutv([[200,180],[440,180]],'ctly');const v=OVL[0];v.w*=1.4;v.r=12;EDLK={f:5,k:.8,b:0,c:0,s:0,w:0,v:0};EFX.push({f:FXL.findIndex(x=>x[0]==='Mirror'),o0:0,o1:1.5,k:1});edTL()", times=(0.3, 0.9, 1.3, 2.2), lim=14)
saveck("save: cutout on the main track", setup=CUT + FZ % 1.5 + "await cut([[200,180],[440,180]],'ctok')", times=(0.6, 1.8, 3.2))
saveck("save: cutout as a layer, moving", setup=CUT + FZ % 1.5 + "await cut([[200,180],[440,180]],'ctly');const v=OVL[0];v.motion=[{t:0,v:[100,0,0,0,100],e:0},{t:1,v:[160,0,0,20,100],e:0}];const L=edCopyL();L[1].lk={f:5,k:.8};edSet(L);edTL()", times=(0.6, 1.6, 2.2, 3.2), lim=20)
check("freeze on a video layer, then cutout", CUT + "ZT.reset();edGo(0);edAddOvl(await ZT.file('ec2.mp4'));await ZT.W(1500);const o=OVL[OVL.length-1];for(let i=0;i<100&&!(lyS(o).px||(o.vd&&lyS(o).d));i++)await ZT.W(400);o.o0=0;o.o1=4;edTL();edGo(2);await ZT.W(900);EDOSEL=0;EDLY=true;await lyFreeze();await ZT.W(400);const z=OVL[EDOSEL],S=lyS(z);const r=OVL.map(v=>[+v.o0.toFixed(2),+v.o1.toFixed(2),lyS(v).t]);await cut([[60,300],[300,300]],'ctok');return{r,w:S.el.naturalWidth,ct:!!OVL.find(v=>v.ct)}", lambda o: len(o["r"]) == 3 and o["r"][1] == [2, 3, "i"] and o["r"][2] == [3, 5, "v"] and o["w"] >= 360 and o["ct"])
saveck("save: second video, photo, speed and transition", setup="ZT.reset();await gltLoad();edAddMedia(await ZT.file('ec2.mp4'),false);await ZT.W(4000);const kv=SRCS.length-1;const c2=document.createElement('canvas');c2.width=500;c2.height=700;const x2=c2.getContext('2d');x2.fillStyle='#207060';x2.fillRect(0,0,500,700);x2.fillStyle='#fff';x2.fillRect(60,250,150,150);const pb=await new Promise(r=>c2.toBlob(r,'image/png'));edAddMedia(new File([pb],'p.png',{type:'image/png'}),false);await ZT.W(1500);const kp=SRCS.length-1;CL=[{a:0,b:2,sp:1,src:0},{a:1,b:5,sp:2,src:kv,tx:'g:PullIn',td:.3},{a:0,b:1.5,sp:1,src:kp},{a:6,b:8,sp:1,src:0}];edSet(edCopyL());await ZT.W(800)", lim=20, times=(0.6, 2.7, 3.6, 4.6, 6.6))
# ---- effects and transitions
check("effects: every one draws", "ZT.reset();await ZT.grab(1.5);const g=lkGL(),bad=[],same=[];const src=document.createElement('canvas');src.width=180;src.height=320;src.getContext('2d').drawImage(cv,0,0,180,320);const px=c_=>{const z=document.createElement('canvas');z.width=45;z.height=80;const q=z.getContext('2d');q.drawImage(c_,0,0,45,80);return q.getImageData(0,0,45,80).data},b=px(src);let n=0;for(const D of FXL){if(D[2][0]==='@')continue;n++;let mx=0;if(D[1]===99){for(const k of [.05,.3,.6,.999]){const o=fxDraw(g,src,0,0,1,1,180,320,{sh:D[2],A:[1.2,.6,1,0],k:k},0,1,.3,9,1);if(!o){bad.push(D[0]);break}const m=px(o);let s=0;for(let i=0;i<m.length;i++)s+=Math.abs(m[i]-b[i]);if(k<.4)mx=Math.max(mx,s/m.length)}if(mx<.1)same.push(D[0]+' '+mx.toFixed(2));continue}for(const Q of [.03,.09,.12,.3,.6]){const o=fxDraw(g,src,0,0,1,1,180,320,{sh:D[2],A:D[3],k:1},Math.exp(-Q*7),1.3+Q*9,.37+Q*3,Q,1);if(!o){bad.push(D[0]);break}const m=px(o);let s=0;for(let i=0;i<m.length;i++)s+=Math.abs(m[i]-b[i]);mx=Math.max(mx,s/m.length)}if(mx<.1)same.push(D[0]+' '+mx.toFixed(2))}const ov=[];for(const k in OVD){const P=await ovLoad(k);ov.push(k+':'+(P.B?P.B.length:0))}return{n,bad,same,ov}", lambda o: o["n"] >= 120 and not o["bad"] and len(o["same"]) == 0 and all(not x.endswith(":0") for x in o["ov"]))
check("transitions: every one compiles", "await gltLoad();const g=trGL(),N=Object.keys(GLT.t),bad=[];for(const n of N){if(!trProg(g,n))bad.push(n)}return{n:N.length,bad:bad.slice(0,20)}", lambda o: o["n"] >= 480 and not o["bad"], 900)
FX = lambda names: "ZT.reset();" + "".join("EFX.push({f:FXL.findIndex(x=>x[0]==='%s'),o0:%s,o1:%s,k:%s});" % x for x in names) + "edTL();for(const k in OVD)await ovLoad(k)"
saveck("save: motion effects A", setup=FX([("Shake combo", 0, 2, .8), ("Turbulence", 2, 4, .8), ("Intense focus", 4, 6, .8), ("Pixel stretch", 6, 8, .8)]), times=(0.1, 0.6, 2.1, 4.1, 6.1), lim=20)
saveck("save: wide angle, free and with keyframes", setup=FX([("Wide angle", 0, 4, .8), ("Wide angle", 4, 8, 1)]) + ";EFX[1].kf=[{t:0,v:[100],e:1},{t:3.9,v:[0],e:0}];edTL()", times=(0.4, 0.9, 2.45, 4.1, 5.4), lim=20)
saveck("save: ripple twist, speed and keyframes", setup=FX([("Ripple twist", 0, 4, .8), ("Ripple twist", 4, 8, .8)]) + ";EFX[1].sp=100;EFX[1].kf=[{t:0,v:[100],e:1},{t:3,v:[0],e:0}];edTL()", times=(0.4, 0.9, 2.45, 4.2, 7.4), lim=20)
saveck("save: stretch twist, jitter blur, omniflexion vertical", setup=FX([("Stretch twist", 0, 2, .8), ("Jitter blur", 2, 4.5, .8), ("Omniflexion vertical", 4.5, 8, .8)]) + ";EFX[1].sp=0;EFX[2].sp=8;EFX[2].kf=[{t:0,v:[100],e:1},{t:3,v:[0],e:0}];edTL()", times=(0.9, 2.15, 3.15, 4.7, 7.7), lim=20)
saveck("save: shaky glitch, tremor strobe, camera shake", setup=FX([("Shaky glitch", 0, 2.5, .8), ("Tremor strobe", 2.5, 5, .8), ("Camera shake", 5, 8, .8)]) + ";EFX[0].sp=0;EFX[1].sp=0;EFX[2].sp=30;edTL()", times=(0.5, 1.5, 2.6, 3.7, 6.4), lim=20)
check("effects: a tapped effect plays once by itself", "ZT.reset();edGo(1.4);await ZT.W(500);$('edfx').click();await ZT.W(700);const b=[...document.querySelectorAll('#fxg button[data-x]')].find(x=>x.textContent==='Ripple twist');b.click();let mx=0,pl=0;for(let i=0;i<90;i++){await ZT.W(100);if(!au.paused){pl++;mx=Math.max(mx,edPos())}else if(pl>5)break}await ZT.W(500);const E=EFX[0],r={pl,mx:+mx.toFixed(2),pos:+edPos().toFixed(2),paused:au.paused,o:[E.o0,E.o1].map(x=>+x.toFixed(2))};edShow('');EDFSEL=0;edBar();await ZT.W(300);r.sp=!!$('edfs2');if(r.sp){$('edfs2').click();await ZT.W(300);const i=$('edfsr');i.value=90;i.oninput();i.onchange();r.v=EFX[0].sp;edUndo();await ZT.W(300);r.u=EFX[0].sp==null?-1:EFX[0].sp}return r", lambda o: o["pl"] > 5 and o["mx"] > o["o"][1] - .5 and abs(o["pos"] - o["o"][0]) < .1 and o["paused"] and o["sp"] and o["v"] == 90 and o["u"] == -1)
check("effects: wide angle holds everywhere in its bar", "ZT.reset();const f=FXL.findIndex(x=>x[0]==='Wide angle'),r=[];const px=async(t,k)=>{EFX=k?[{f,o0:1,o1:4,k:.8}]:[];edGo(t);await ZT.W(700);frameBody();const z=document.createElement('canvas');z.width=40;z.height=40;const q=z.getContext('2d');q.drawImage(cv,OF.x*cv.width/720,OF.y*cv.width/720,OF.w*cv.width/720,OF.h*cv.width/720,0,0,40,40);return q.getImageData(0,0,40,40).data};for(const t of [.6,1.02,1.35,1.48,2.2,3.45,3.9,4.4]){const a=await px(t,0),b=await px(t,1);let s=0;for(let i=0;i<a.length;i++)s+=Math.abs(a[i]-b[i]);r.push(+(s/a.length).toFixed(1))}EFX=[];return{r}", lambda o: o["r"][0] < 1 and o["r"][-1] < 1 and min(o["r"][1:-1]) > 2)
saveck("save: motion effects B", setup=FX([("Zoom shake", 0, 2, .8), ("Omniflexion", 2, 4, .8), ("Oblique blur", 4, 6, .8), ("Beat motion blur", 6, 8, .8)]), times=(0.1, 0.6, 2.1, 4.1, 6.1), lim=20)
FK = "ZT.reset();EFX.push({f:FXL.findIndex(x=>x[0]==='Glitch'),o0:1,o1:5,k:.8});EDFSEL=0;edTL();await ZT.W(900);"
check("effect keyframes: diamonds, strength, undo", FK + "const at=async t=>{edGo(t);await ZT.W(500)};await at(1.02);kEdit('toggle');fxSetK(EFX[0],0);kSaved=false;await at(3);fxSetK(EFX[0],100);kSaved=false;await at(4.9);fxSetK(EFX[0],0);kSaved=false;const r=[1.02,2,3,4,4.9].map(t=>+fxKAt(EFX[0],t).toFixed(2)),n=EFX[0].kf.length,d=document.querySelectorAll('.efx .kmark').length;edUndo();await ZT.W(300);const u=EFX[0].kf.length;for(let i=0;i<3;i++){edUndo();await ZT.W(200)}return{r,n,d,u,v:EFX[0].kf?EFX[0].kf.length:0,k:EFX[0].k}", lambda o: o["n"] == 3 and o["d"] == 3 and o["r"][0] < .02 and .4 < o["r"][1] < .6 and o["r"][2] > .98 and o["r"][4] < .02 and o["u"] == 2 and o["v"] == 0)
WA = "ZT.reset();await gltLoad();const f=FXL.findIndex(x=>x[0]==='Water ripple');CL=[{a:0,b:4,sp:1,src:0},{a:9,b:12,sp:1,src:0,tx:'g:WaterRipple',td:.9}];edSet(edCopyL());EFX=[{f,o0:.5,o1:2.2,k:.65},{f,o0:2.2,o1:3.9,k:.65,kf:[{t:0,v:[0,50,100,75,4,60],e:0},{t:1,v:[90,70,50,0,6,100],e:1}]}];edTL();"
check("water ripple: Adjust panel, diamonds on six values, undo", WA + "EFX.length=1;EDFSEL=0;EDSUB='';edGo(.52);await ZT.W(500);edTL();edBar();$('edfa').click();const S=(i,v)=>{const s=$('fad'+i);s.value=v;s.oninput();s.onchange();au.pause()};const n=document.querySelectorAll('#edsub.fad input').length;S(4,6);const a=JSON.stringify(EFX[0].ad);edGo(.52);await ZT.W(500);kEdit('toggle');S(0,0);S(2,100);edGo(1.52);await ZT.W(500);S(0,80);S(2,50);const k=EFX[0].kf.length,ph=fxPhase(EFX[0],1.52);edGo(1.02);await ZT.W(500);edBar();const m=+$('fad0').value;const l=EDUNDO.length;edUndo();return{n,a,k,ph,m,l,u:JSON.stringify(EFX[0].kf)}", lambda o: o["n"] == 6 and o["a"] == "[50,50,0,6,60]" and o["k"] == 2 and 1.4 < o["ph"] < 1.6 and 35 <= o["m"] <= 45)
twoways("save: water ripple two ways", WA + "await ZT.W(300)", (.8, 1.1, 1.6, 2.4, 3.0, 3.4, 3.7, 4.1, 4.3, 4.6, 5.2), 8)
saveck("save: water ripple, effect and transition", setup=WA, times=(.8, 1.1, 1.6, 2.5, 3.0, 3.4), lim=16)
saveck("save: effect strength keyframes", setup=FX([("Fisheye", 0, 4, .8), ("Gold sparks", 4, 7, 1)]) + ";EFX[0].kf=[{t:0,v:[0],e:3},{t:2,v:[100],e:0},{t:4,v:[0],e:0}];EFX[1].kf=[{t:0,v:[0],e:0},{t:2,v:[100],e:0}];edTL()", times=(0.1, 1.1, 2.1, 3.2, 5.1), lim=20)
saveck("save: effect strength keyframes, fast way", setup=FX([("Fisheye", 0, 4, .8), ("RGB split", 4, 8, 1)]) + ";EFX[0].kf=[{t:0,v:[0],e:3},{t:2,v:[100],e:0},{t:4,v:[0],e:0}];EFX[1].kf=[{t:0,v:[0],e:0},{t:2,v:[100],e:0}];edTL()", times=(0.1, 1.1, 2.1, 3.2, 5.1), lim=20)
saveck("save: light overlays", setup=FX([("Gold sparks", 0, 2, 1), ("White smoke", 2, 4, .9), ("Warm light leak", 4, 6, .9), ("Cinema flash", 6, 7.2, 1)]), times=(0.6, 2.6, 5.1, 6.3))
saveck("save: measured effects A", setup=FX([("Shake", 0, 1.5, .9), ("Motion blur", 1.5, 3, .9), ("Glitch", 3, 4.5, .9), ("Ripple", 4.5, 6, .9), ("Glow", 6, 8, .8)]) + ";EFX[1].kf=[{t:0,v:[100],e:1},{t:1.4,v:[0],e:0}];edTL()", times=(0.7, 1.7, 3.5, 4.8, 6.8), lim=20)
saveck("save: measured effects B", setup=FX([("White flash", 0, 2, .9), ("Glitch", 2, 4, .3), ("Omniflexion", 4, 6, .8)]) + ";EFX[2].sp=8;edTL()", times=(0.5, 1.2, 2.6, 4.4, 5.2), lim=24)
saveck("save: measured effects C", setup=FX([("Blur shake", 0, 2, .9), ("Glitch", 2, 4, .16), ("Manga ink", 4, 6, 1)]) + ";edTL()", times=(0.5, 1.2, 2.6, 3.4), lim=24)
check("smooth slow motion: new pictures between the pictures", "ZT.reset();CL=[{a:0,b:clDur(),sp:1,src:0}];edSet(edCopyL());window.RVLAST=null;window.SMLAST=null;const o=[{a:2,b:3,src:0,sp:.25},{a:6,b:7,src:0,sp:1}];const t0=performance.now(),F=await rcSmooth(o,()=>{});const S=SRCS[F[0].src],L=F.map(p=>[p.a,p.b,p.sp]);return{L,sm:RVLAST&&RVLAST.sm,enc:RVLAST&&RVLAST.enc,why:RVLAST&&RVLAST.why,web:window.SMLAST,secs:+((performance.now()-t0)/1000).toFixed(1),baked:S&&S.baked}", lambda o: o["baked"] and abs(o["L"][0][1]-4) < .1 and abs(o["L"][1][1]-5) < .1 and (o.get("web") or (o.get("sm") and not o.get("why"))), 240)
saveck("save: measured effects D", setup=FX([("Pendulum", 0, 2, .9), ("Jitter beat", 2, 4, .9), ("Rock up-down", 4, 5.5, .9), ("Rock sideways", 5.5, 7, .9)]) + ";edTL()", times=(0.7, 1.5, 2.3, 3.2, 4.4, 5.9), lim=24)
saveck("save: clip animations", setup="ZT.reset();CL=[{a:0,b:2,sp:1,src:0,an:{i:['paddle',.8],o:['rockv',.6]}},{a:5,b:7,sp:1,src:0,an:{i:['smoke',.9],o:['fade',.6]}},{a:10,b:12,sp:1,src:0,an:{c:['pend',2.4]}},{a:15,b:17,sp:1,src:0,an:{i:['turb',.7],o:['flip',.6],c:['slowz',1]}}];edSet(edCopyL())", times=(.2, .5, 1.1, 1.75, 2.25, 3.75, 4.6, 6.2, 7.6), lim=26)
check("animations: the button of a clip, In and Out, split keeps them", "ZT.reset();CL=[{a:0,b:3,sp:1,src:0},{a:5,b:7,sp:1,src:0}];edSet(edCopyL());CLSEL=0;edTL();edBar();const b=$('edan');if(!b)return{none:1};b.click();await ZT.W(900);const n=document.querySelectorAll('#fxg [data-an]').length;document.querySelector('#fxg [data-an=rockv]').click();await ZT.W(2500);document.querySelector('#fxtb [data-t=\"1\"]').click();await ZT.W(300);document.querySelector('#fxg [data-an=fade]').click();await ZT.W(2500);TRPV++;au.pause();const an=CL[0].an;edShow(null);CLSEL=0;edGo(1.5);await ZT.W(300);edSplit();const s=CL.map(q=>q.an||null);edUndo();return{n,an,s,u:CL.length}", lambda o: o.get("n", 0) >= 10 and o["an"]["i"][0] == "rockv" and o["an"]["o"][0] == "fade" and "o" not in o["s"][0] and "i" not in o["s"][1] and o["u"] == 2)
check("transitions: two halves around the cut", "ZT.reset();await gltLoad();const mk=tx=>{CL=[{a:0,b:2,sp:1,src:0},{a:5,b:7,sp:1,src:0,tx:tx,td:.4}];edSet(edCopyL())};const px=async t=>{edGo(t);await ZT.W(700);for(let i=0;i<30&&($('bgv').seeking||$('bgv').readyState<2);i++)await ZT.W(150);await ZT.W(400);frameBody();await ZT.W(60);frameBody();const z=document.createElement('canvas');z.width=40;z.height=40;const q=z.getContext('2d');q.drawImage(cv,OF.x*cv.width/720,OF.y*cv.width/720,OF.w*cv.width/720,OF.h*cv.width/720,0,0,40,40);return q.getImageData(0,0,40,40).data},T=[1.6,1.92,2.06,2.35],R={};mk('none');const b=[];for(const t of T)b.push(await px(t));for(const n of ['SlideLeftPro','SpinPro','PullInPro','ObliqueBlurPro']){mk('g:'+n);const r=[];for(let i=0;i<4;i++){const a=await px(T[i]);let s=0;for(let j=0;j<a.length;j++)s+=Math.abs(a[j]-b[i][j]);r.push(+(s/a.length).toFixed(1))}R[n]=r}return R", lambda o: all(r[0] < 3 and r[1] > 3 and r[2] > 3 and r[3] < 3 for r in o.values()) and len(o) == 4)
saveck("save: two halves transitions", setup="ZT.reset();await gltLoad();CL=[{a:0,b:2,sp:1,src:0},{a:5,b:7,sp:1,src:0,tx:'g:SlideLeftPro',td:.6},{a:10,b:12,sp:1,src:0,tx:'g:SpinPro',td:.6},{a:15,b:17,sp:1,src:0,tx:'g:VerticalBlurPro',td:.6}];edSet(edCopyL())", times=(1.4, 1.78, 2.17, 3.78, 4.2, 5.82, 6.2), lim=30)
saveck("save: new effects A", setup=FX([("Light hearts", 0, 1.5, .7), ("Canvas dots", 1.5, 2.5, .8), ("Solar quake", 2.5, 4, .6), ("Halo blur", 4, 5, .7), ("Shaky ripples", 5, 6.5, .7), ("Jelly", 6.5, 8, .7)]) + ";edTL()", times=(0.5, 2, 3.1, 4.5, 5.45, 7.2), lim=34)
saveck("save: new effects B", setup=FX([("Misaligned glitch", 0, 1.2, .7), ("Light stream", 1.2, 2.2, .7), ("Negative panels", 2.2, 3.4, .8), ("Chrome blur", 3.4, 4.2, .7), ("Spinning space", 4.2, 5.4, .7), ("Color strobe", 5.4, 6.4, .7), ("Music card", 6.4, 8, .8)]) + ";edTL()", times=(0.55, 1.7, 2.5, 3.8, 4.8, 5.5, 7.5), lim=34)
saveck("save: new effects C", setup=FX([("Square blur", 0, 1.5, .6), ("Soul echo", 1.5, 3.5, .7), ("Cube rotation", 3.5, 6, .8)]) + ";edTL()", times=(0.7, 2.2, 3.75, 5), lim=34)
saveck("save: new effects D", setup=FX([("Astral", 0, 1.2, .8), ("Rose petals", 1.2, 2.4, .8), ("Fireplace", 2.4, 3.6, .85), ("Feathery snow", 3.6, 4.8, .85), ("Glass break", 4.8, 6, .85), ("Vibration flash", 6, 7, .7), ("Rebound swing", 7, 8, .8)]) + ";edTL()", times=(0.25, 1.8, 3, 4.2, 5.05, 6.5, 7.7), lim=34)
saveck("save: jagged pixels, new animations B", setup="ZT.reset();await gltLoad();CL=[{a:0,b:2,sp:1,src:0,an:{i:['lcrash',.6],o:['rentry',1]}},{a:5,b:7,sp:1,src:0,an:{i:['fshake',.4]}},{a:10,b:12,sp:1,src:0,tx:'g:XMergePro',td:.6},{a:14,b:16,sp:1,src:0,tx:'g:ComparisonPro',td:.6}];edSet(CL);EFX.push({f:FXL.findIndex(x=>x[0]==='Jagged pixels'),o0:2.6,o1:3.8,k:.6});edTL()", times=(0.2, 1.4, 2.15, 3.2, 4.3, 6.3), lim=34)
saveck("save: new transitions B", setup="ZT.reset();await gltLoad();CL=[{a:0,b:1.4,sp:1,src:0},{a:5,b:6.4,sp:1,src:0,tx:'g:StretchLeftPro',td:.6},{a:10,b:11.4,sp:1,src:0,tx:'g:BlurryShinePro',td:.6},{a:14,b:15.4,sp:1,src:0,tx:'g:DelayZoomPro',td:.6},{a:3,b:4.4,sp:1,src:0,tx:'g:FlashbackPro',td:.6},{a:8,b:9.4,sp:1,src:0,tx:'g:MiddleUnfoldPro',td:.6}];edSet(CL);edTL()", times=(1.3, 1.55, 2.7, 4.35, 5.5, 5.8, 7.1), lim=34)
saveck("save: puzzle, cross shake, ripple, flash hit, smear", setup="ZT.reset();await gltLoad();CL=[{a:0,b:2,sp:1,src:0,an:{i:['puzzle',.9],o:['whit',.35]}},{a:5,b:7,sp:1,src:0,an:{i:['cross',.4]}},{a:10,b:12,sp:1,src:0,an:{i:['ripple',.5]}},{a:14,b:16,sp:1,src:0,tx:'g:DynamicSmearPro',td:.44}];edSet(CL);edTL()", times=(0.4, 1.3, 2.12, 4.25, 5, 7), lim=34)
saveck("save: new animations and transitions", setup="ZT.reset();await gltLoad();CL=[{a:0,b:2,sp:1,src:0,an:{i:['hblur',.5],o:['unfold',.6]}},{a:5,b:7,sp:1,src:0,tx:'g:BeehivePro',td:.6,an:{o:['vblur',.5]}},{a:10,b:12,sp:1,src:0,tx:'g:SquareOutPro',td:.6},{a:14,b:16,sp:1,src:0,tx:'g:MattePro',td:.6}];edSet(CL);edTL()", times=(0.2, 1.7, 2.35, 3.75, 4.3, 6.2, 7), lim=34)
saveck("save: zoom hit, zoom flash", setup="ZT.reset();await gltLoad();CL=[{a:0,b:2,sp:1,src:0},{a:5,b:7,sp:1,src:0,tx:'g:ZoomHitPro',td:.44},{a:10,b:12,sp:1,src:0,tx:'g:ZoomFlashPro',td:.56}];edSet(edCopyL())", times=(1.4, 1.9, 2.05, 2.15, 3.9, 4.1, 4.2), lim=30)
saveck("save: smooth transitions", setup="ZT.reset();await gltLoad();CL=[{a:0,b:2,sp:1,src:0}].concat(['SplitSlidePro','WindowZoomPro','StepDropPro','FlickerPro','DarkDipPro'].map((n,i)=>({a:4+i*3,b:5.6+i*3,sp:1,src:0,tx:'g:'+n,td:.56})));edSet(edCopyL())", times=(1.9, 2.2, 3.3, 4.1, 4.9, 5.6, 6.5, 7.1, 8.3, 8.55), lim=34)  # not in the middle of the ones that need the last picture before the cut: a stopped preview has none
saveck("save: transitions", setup="ZT.reset();await gltLoad();CL=[{a:0,b:2,sp:1,src:0},{a:5,b:7,sp:1,src:0,tx:'g:PullIn',td:.4},{a:10,b:12,sp:1,src:0,tx:'whip',td:.4},{a:15,b:17,sp:1,src:0,tx:'g:Cube',td:.5}];edSet(edCopyL())", times=(0.6, 3.2, 5.2, 7.2))
# ---- music and sound
check("music: add, becomes a piece", "ZT.reset();return{on:await ZT.song('test-song.mp3'),mu:EDMU,cmp:EDCMP&&EDCMP.len}", lambda o: o["on"] and len(o["mu"]) == 1)
check("music: split, delete, move, undo", "ZT.reset();EDMU=[{s:26,e:32,t:0,v:1}];await edMuCompose(0);edGo(2);EDMSEL=true;EDMSI=0;edMuSplit();const a=EDMU.length;EDMSEL=true;EDMSI=0;edMuDelP();await ZT.W(2500);const b=EDMU.length;edSnap();EDMU[0].t=1;await edMuCompose();const c=EDMU[0].t;edUndo();await ZT.W(2500);return{a,b,c,d:EDMU[0]&&EDMU[0].t,n:EDMU.length}", lambda o: o["a"] == 2 and o["b"] == 1 and o["c"] == 1 and abs(o["d"]-2) < .05)
for dl in (0, 250, 1200):
    check("music: delete the first part, one drag back to the start, sound ready after %d ms" % dl, "const B0=window.edMuBuf;const DL=%d;" % dl + """ZT.reset();EDMU=[{s:0,e:12,t:0,v:1},{s:12,e:24,t:12,v:1}];await edMuCompose(12);await ZT.W(800);window.edMuBuf=async()=>{await ZT.W(DL);return B0()};EDMSEL=true;EDMSI=0;edMuDelP();await ZT.W(60);
const e=document.querySelector('#edtl .emu[data-mi="0"]'),r=$('edtl').getBoundingClientRect(),y=e.getBoundingClientRect().top+9,P=(t,x)=>e.dispatchEvent(new PointerEvent(t,{bubbles:true,cancelable:true,pointerId:77,pointerType:'touch',clientX:x,clientY:y}));
P('pointerdown',r.left+r.width*.7);await ZT.W(520);for(let i=1;i<=8;i++){P('pointermove',r.left+r.width*(.7-.075*i));await ZT.W(25)}let k=0;while(EDMU[0].t>0&&k++<60)await ZT.W(100);const t=EDMU[0].t;P('pointerup',r.left+r.width*.1);await ZT.W(1500);window.edMuBuf=B0;await ZT.W(DL);return{t,secs:k/10,n:EDMU.length,after:EDMU[0].t,stuck:!!EDDRAG}""", lambda o: o["t"] == 0 and o["after"] == 0 and o["n"] == 1 and not o["stuck"])
saveck("save: music pieces with silence", setup="ZT.reset();EDVV=0;EDMU=[{s:26,e:28,t:0,v:1},{s:26,e:28,t:5,v:.5,fi:1}];await edMuCompose(0);await ZT.W(1500)", audio={"ranges": [(0.3, 1.7), (2.5, 4.5), (6.2, 6.9)], "ok": lambda l: l[0] > -20 and l[1] < -55 and -40 < l[2] < l[0]})
saveck("save: sound per clip", setup="ZT.reset();EDMU=[];try{edMuLeave()}catch(_){}await ZT.W(2500);EDVV=1;CL=[{a:0,b:3,sp:1,src:0,vol:1},{a:5,b:8,sp:1,src:0,vol:0}];edSet(edCopyL());await ZT.W(1500)", audio={"ranges": [(0.3, 2.6), (3.4, 5.8)], "ok": lambda l: l[0] > -40 and l[1] < -55})
# ---- the robot
check("robot 3D", "for(let i=0;i<40&&AG3.st===1;i++)await ZT.W(500);return{st:AG3.st,ok:AG3.ok}", lambda o: o["st"] in (2, -1))
check("assistant: words", "return{a:rcFind('velocity edit'),b:rcAsk('edit'),c:rcFind('add a shake effect'),n:Object.keys(RC).length}", lambda o: o["a"] == "velocity" and o["b"] and not o["c"] and o["n"] >= 15)
check("music for the edits", "ZT.reset();CL=[{a:0,b:clDur(),sp:1,src:0}];edSet(edCopyL());return{on:await ZT.song('test-song.mp3')}", lambda o: o["on"])
for k in (js("return Object.keys(RC)") if not ONLY or "edit" in ONLY else []):
    if ONLY and not re.search(ONLY, "edit: " + k): continue
    check("edit: " + k, f"const o=await ZT.recipe('{k}');ZT.err=ZT.err.filter(e=>!/pick/.test(e));return o", lambda o: "✓" in o["msg"] and o["n"] >= 4 and abs(o["len"]-o["mu"]) < .3 and (o["tx"] > 0 or not o["want"]["tx"]) and o["fx"] >= min(1, o["want"]["fx"]), 600)
    saveck("save edit: " + k, times=(0.7, 3.3, 7.6, 11.2), lim=34 if k == "glitch" else 22)  # the ink dots of glitch are finer than the small pictures compared here
# ---- v195 Choso: half a beat forward, half a beat backwards from one reversed file, very short pictures, and what the user can do with them
CHO = "ZT.reset();RCB=null;CL=[{a:0,b:clDur(),sp:1,src:0}];edSet(edCopyL());"
check("choso: hears the song, every piece in one file", CHO + "window.BR_RVSLOW=false;const o=await ZT.recipe('choso'),L=clList(),F=window.FLOWLAST;if(!F)return{msg:o.msg,none:1};let gap=0;L.forEach((q,i)=>{if(i)gap=Math.max(gap,Math.abs(q.a-L[i-1].b))});const V=window.RVLAST||{},U=F.P.U,H=F.P.H.map(h=>h.t),mv=U.filter(u=>u.a>=F.P.drop-.05&&u.k!=='S').map(u=>u.a);return{msg:o.msg,n:o.n,len:o.len,gap:+gap.toFixed(4),src:new Set(L.map(q=>q.src||0)).size,k:F.kd.join(''),on:mv.filter(t=>H.some(x=>Math.abs(x-t)<.05)).length+'/'+mv.length,fx:EFX.map(e=>FXL[e.f][0]),bpm:EARM&&EARM.M?Math.round(EARM.M.bpm):0,why:m3Why(),clips:NAT?m3Clips(clLen()).length:0,made:V.n,ms:V.ms,enc:V.enc,w2:V.why}", lambda o: "✓" in o["msg"] and o["gap"] < .002 and o["src"] == 1 and "H" in o["k"] and "f" in o["k"] and "Manga ink" in o["fx"] and o["bpm"] in (60, 120) and (LOCAL or (o["why"] == "" and o["clips"] == 1)), 900)
saveck("save choso", times=(0.7, 3.3, 5.2, 7.7, 11.2), lim=22)
check("choso: the second way of making the pieces", CHO + "const t0=performance.now(),T=[];for(let i=0;i<90;i++)T.push(i<45?2+i/30:3.5-(i-45)/30);if(!NAT)return{skip:1};const r=await BRN.bakeTimes({path:VNP,t:T,fps:30,id:'w2test',slow:true}),q=await BRN.bakeTimes({path:VNP,t:T,fps:30,id:'w1test'});const grab=async(p,t)=>{const v=document.createElement('video');v.muted=true;v.src=Capacitor.convertFileSrc(p);await new Promise((a,b)=>{v.onloadeddata=a;v.onerror=()=>b(new Error('open '+p));setTimeout(()=>b(new Error('slow')),15000)});const o=[];for(const x of t){await seekTo(v,x);const c=document.createElement('canvas');c.width=48;c.height=27;const z=c.getContext('2d');z.drawImage(v,0,0,48,27);o.push(z.getImageData(0,0,48,27).data)}return o};const ts=[.2,.9,1.4,1.7,2.6],A=await grab(r.path,ts),B=await grab(q.path,ts);const df=A.map((a,i)=>{let s=0;for(let k=0;k<a.length;k++)s+=Math.abs(a[k]-B[i][k]);return +(s/a.length).toFixed(1)});return{w2:[r.n,r.ms,r.enc,r.why],w1:[q.n,q.ms,q.enc],df}", lambda o: o.get("skip") or max(o["df"]) < 9, 400)
STR = CHO + "window.confirm=()=>true;const strips=async(k,n)=>{agOpen();agRecipe(k);await ZT.W(400);[...document.querySelectorAll('#agm [data-who=me]')].pop().click();for(let i=0;i<240&&!(STP&&STP.S.length&&!STP.wait&&STP.V[0].rd&&STP.V[0].th.length>=(n||6));i++)await ZT.W(400)};const mk=async()=>{let dn=0;const p=stMake().then(r=>{dn=1;return r});for(let i=0;i<2400&&!dn;i++){AG.fast=true;await ZT.W(150)}await ZT.W(600);return await p};"
check("strips: choose a moment by hand", STR + "await strips('lucia');const X=STP,V=X.V[0],n=X.S.length;stGo();await ZT.W(2500);const L=X.S[0].L,f=$('stfs'),b=f.getBoundingClientRect(),ev=(t,x)=>f.dispatchEvent(new PointerEvent(t,{pointerId:1,clientX:x,clientY:b.top+50,bubbles:true}));const a0=X.a;ev('pointerdown',300);for(let i=1;i<=10;i++){ev('pointermove',300-i*14);await ZT.W(30)}await ZT.W(150);ev('pointerup',160);await ZT.W(5000);const a1=X.a,v=$('stc'),pl=(!v.paused||v.seeking)&&v.currentTime>=a1-1&&v.currentTime<=a1+L+1,fl=X.FL?X.FL.F.length:0;stUse();await ZT.W(300);const p=X.S[0].p,cn=$('stcn').textContent;stFill();await ZT.W(300);const all=X.S.every(s=>s.p),dbl=X.S.filter((s,i)=>X.S.some((z,j)=>j<i&&z.p.v===s.p.v&&Math.abs(z.p.a-s.p.a)<.2)).length,th=V.th.length,nat=!!V.np;stBack();return{n,a0,a1,pl,fl,pa:p&&p.a,cn,all,dbl,th,nat,gone:!STP}", lambda o: o["n"] >= 6 and o["a1"] > o["a0"] + .2 and o["pl"] and o["fl"] >= 3 and abs(o["pa"]-o["a1"]) < .02 and o["cn"].startswith("1 /") and o["all"] and o["gone"], 300)
for _k in ("choso", "manga", "lucia", "vreverse", "darkfade", "deathwolf", "glitch", "velocity"):
    check("strips: build " + _k, STR + f"window.RVLAST=null;await strips('{_k}');stFill();const n=STP.S.length,P=STP.S.map(s=>[s.p.a,s.p.a+s.L]);const ok=await mk(),L=clList();ZT.err=ZT.err.filter(e=>!/pick/.test(e));const out=L.filter(q=>!q.src&&!P.some(p=>q.a>=p[0]-.08&&q.b<=p[1]+.08)).length,V=window.RVLAST||{{}};return{{n,ok,m:msg.textContent.slice(0,40),c:L.length,len:+clLen().toFixed(2),mu:edMuOn()?+(EDMU[0].e-EDMU[0].s).toFixed(2):0,out,fx:EFX.length,enc:V.enc||'',ms:V.ms||0,pics:V.n||0,why:V.why||'',px:(V.w||0)+'x'+(V.h||0)}}", lambda o: o["ok"] and "✓" in o["m"] and o["c"] >= o["n"] and o["out"] == 0 and abs(o["len"]-o["mu"]) < .3, 600)
check("choso: replace a short picture with a photo", CHO + "const im=await new Promise(r=>{const q=document.createElement('canvas');q.width=720;q.height=1080;const x=q.getContext('2d');x.fillStyle='#fff';x.fillRect(0,0,720,1080);x.fillStyle='#000';x.fillRect(200,200,300,600);q.toBlob(b=>r(new File([b],'manga.jpg',{type:'image/jpeg'})),'image/jpeg',.9)});await ZT.recipe('choso');const L2=clList(),h2=FLOWLAST.kd.indexOf('H');CLSEL=h2;const a0=cW(L2[h2]),b0=clLen();await new Promise(r=>edAddMedia(im,true,true,r));const z=clList()[h2];return{w:[+a0.toFixed(3),+cW(z).toFixed(3)],len:[+b0.toFixed(2),+clLen().toFixed(2)],mo:(z.motion||[]).length,why:m3Why()}", lambda o: abs(o["w"][0]-o["w"][1]) < .003 and abs(o["len"][0]-o["len"][1]) < .02 and o["mo"] == 2, 900)
# ---- every button: press it, nothing may break
SKIP = "Add|Replace|Delete|Remove|Main track|Extract|Download|Record|Auto lyrics|Captions|Sticker|Your video|photo|Preview|Phone|Cutout"
for st, pre in (("nothing selected", ""), ("a clip", "CLSEL=0;"), ("a photo layer", "EDLY=true;EDOSEL=0;CLSEL=-1;"), ("the music", "EDMSEL=true;EDMSI=0;CLSEL=-1;")):
    check("buttons with " + st + " selected", "ZT.reset();CL=[{a:0,b:3,sp:1,src:0},{a:5,b:9,sp:1,src:0}];edSet(edCopyL());" + (PH if "photo" in st else "") + pre + "edTL();edBar();await ZT.W(300);const N=[...document.querySelectorAll('#edct button')].map(b=>b.textContent.trim()),out=[],bad=[];for(const n of N){if(!n||/" + SKIP + "/i.test(n))continue;" + pre + "try{edShow&&$('edpn')&&($('edpn').hidden=true)}catch(_){}EDSUB='';edTL();edBar();const b=[...document.querySelectorAll('#edct button')].find(b=>b.textContent.trim()===n);if(!b)continue;const e0=ZT.err.length;try{b.click()}catch(e){bad.push(n+' '+e.message)}await ZT.W(350);if(ZT.err.length>e0){const m_=ZT.err[ZT.err.length-1];if(!/ResizeObserver/.test(m_))bad.push(n+' '+m_)};try{if(CVE)cvClose()}catch(_){}try{if(SPX)spClose()}catch(_){}try{$('edpn').hidden=true}catch(_){}out.push(n)}ZT.err.length=0;return{n:out.length,out,bad}", lambda o: o["n"] >= 2 and not o["bad"])
check("leave Edit and come back", "ZT.reset();edLeave&&edLeave();await ZT.W(1200);brEdit();await ZT.W(1500);return{on:EDON,n:clList().length}", lambda o: o["on"])
# ---- v174-v175: Edit from the start screen, with real taps (last: the page starts again)
# ---- v189 templates: 8 pictures (4 videos, 4 photos), the song, the character cut or skipped, the robot, saved both ways ----
TPQ = r"""const mkI=(i,w,h)=>new Promise(r=>{const q=document.createElement('canvas');q.width=w;q.height=h;const x=q.getContext('2d');x.fillStyle=['#264','#842','#248','#a62','#626','#066','#553','#357'][i];x.fillRect(0,0,w,h);x.fillStyle='#fff';x.font='700 '+h*.4+'px sans-serif';x.textAlign='center';x.textBaseline='middle';x.fillText(i+1,w/2,h/2);x.fillStyle='#fc3';x.fillRect(w*.08,h*.08,w*.12,w*.12);q.toBlob(b=>r(new File([b],'p'+i+'.jpg',{type:'image/jpeg'})),'image/jpeg',.95)});
const tpRun=async o=>{ZT.reset();try{if(TP)tpClose()}catch(_){}tpOpen('ural');const A=performance.now(),F=[await mkI(0,1080,1920),await ZT.file('ec.mp4'),await mkI(2,1920,1080),await ZT.file('ec2.mp4'),await mkI(4,1080,1350),await ZT.file('ec.mp4'),await mkI(6,1080,1920),await ZT.file('ec2.mp4')];TP.at=0;TP.rep=false;await tpFiles(F);const n0=TP.F.filter(Boolean).length,ms=Math.round(performance.now()-A);
 for(const [i,a] of [[1,2.2],[5,9.1],[7,3]]){const x=await tpStill(TP.F[i].f,a);Object.assign(TP.F[i],{a:a,im:x.im,b:x.b,sm:tpSmall(x.im)})}
 if(!(TP.song&&TP.song.B)){TP.sf=null;if(!(curFile&&!curVid)){const f=await ZT.file('test-song.mp3','audio/mpeg');$('f').onchange({target:{files:[f],value:''}})}for(let i=0;i<150&&!(TP.song&&TP.song.B);i++)await W(300)}
 const W=ZT.W;TP.fmt=o.fmt||null;const q=TP.F[6];if(o.cut){const m=document.createElement('canvas');m.width=q.w;m.height=q.h;const x=m.getContext('2d');x.fillStyle='rgb(240,50,95)';x.beginPath();x.ellipse(q.w/2,q.h/2,q.w*.33,q.h*.3,0,0,7);x.fill();q.ct=ctMake(q.im,m)}else q.skip=true;
 const P=tpTimes(),T=P.cut;tpGo();for(let i=0;i<300&&TP;i++)await W(100);await W(500);for(let i=0;i<900&&AG.busy;i++){if(!o.show)AG.fast=true;await W(100)}await W(1200);
 return{n0:n0,ms:ms,per:+P.per.toFixed(3),start:+P.start.toFixed(2),cut:T.map(t=>+t.toFixed(3)),n:clList().length,len:+clLen().toFixed(3),end:+edEnd().toFixed(3),ly:OVL.map(v=>lyS(v).name+':'+v.tr+':'+v.o0.toFixed(2)+'-'+v.o1.toFixed(2)),kf:clList().filter(q=>q.motion&&q.motion.length).length,fl:clList().filter(q=>q.fl).length,fx:EFX.length,mu:EDMU.length,why:m3Why(),of:[OF.w,OF.h],undo:EDUNDO.length,msg:msg.textContent}};"""
tpok = lambda o, n, a: o["n0"] == 8 and o["n"] == 12 and abs(o["len"] - o["cut"][-1]) < .02 and o["kf"] == 7 and o["fl"] == 2 and o["fx"] == 1 and o["mu"] == 1 and len(o["ly"]) == n and abs(o["of"][0]/o["of"][1]-a) < .02 and o["undo"] == 1
o = check("template: ural, character cut", TPQ.replace("const W=ZT.W;TP.fmt", "TP.fmt").replace("const mkI", "const W=ZT.W;const mkI") + "return await tpRun({cut:1,fmt:'9:16'})", lambda o: tpok(o, 6, 9/16) and (LOCAL or o["why"] == ""), 400)
if o and "cut" in o:
    c = o["cut"]; saveck("template: ural, character cut, saved", (.1, .35, c[1]-.05, c[1]+.25, c[2]+.25, c[3]-.11, c[3]+.25, c[5]+.25, c[6]-.15, c[6]+.3, c[7]+.2), lim=16)
    check("template: undo gives the 8 pictures back, redo", "au.pause();edUndo();await ZT.W(900);const a=[clList().length,OVL.length,EFX.length];edRedo();await ZT.W(900);return{a:a,b:[clList().length,OVL.length,EFX.length]}", lambda o: o["a"] == [8, 0, 0] and o["b"] == [12, 6, 1])
o = check("template: ural, skipped, square", TPQ.replace("const W=ZT.W;TP.fmt", "TP.fmt").replace("const mkI", "const W=ZT.W;const mkI") + "return await tpRun({fmt:'1:1'})", lambda o: tpok(o, 5, 1) and (LOCAL or o["why"] == ""), 400)
if o and "cut" in o:
    c = o["cut"]; saveck("template: ural, square, saved", (.1, c[1]+.25, c[4]+.25, c[6]-.05, c[6]+.3, c[7]+.2), lim=16)
    check("template: after it the video opens again", "try{EDSHAPE=null}catch(_){}return{d:await ZT.video('ec.mp4'),n:clList().length,ly:OVL.length}", lambda o: o["d"] > 20 and o["n"] == 1)
if not LOCAL and (not ONLY or re.search(ONLY, "start screen: edit")):
    def tap(w, tries=4, last=False):
        for _ in range(tries):
            x = sh("adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml"); m = list(re.finditer(r'text="' + w + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x)); m = m and m[-1 if last else 0]
            if m: a1, b1, c1, d1 = map(int, m.groups()); sh(f"adb shell input tap {(a1+c1)//2} {(b1+d1)//2}"); return True
            time.sleep(1.5)
        return False
    cap = lambda n: sh(f"adb exec-out screencap -p > shots/{n}.png")
    sh("ffmpeg -loglevel error -y -f lavfi -i testsrc2=s=1280x720:r=30:d=11 -f lavfi -i sine=f=500:d=11 -vf noise=alls=40:allf=t -c:v libx264 -preset veryfast -b:v 22M -c:a aac -shortest big.mp4; adb push big.mp4 /sdcard/Movies/big.mp4; adb push ec2.mp4 /sdcard/Movies/ec2.mp4; adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Movies/big.mp4; adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Movies/ec2.mp4; adb shell content call --uri content://media --method scan_volume --arg external_primary"); time.sleep(5)
    ev("BRN.showHome().then(()=>1)"); time.sleep(3); tap("Skip", 1); time.sleep(2); cap("home_1"); ev("window.__old=1")
    a = tap("Edit"); time.sleep(2); cap("home_2"); tap("New edit", 2) or tap("NEW EDIT", 1); time.sleep(3); tap("Allow all", 1) or tap("Allow", 1); time.sleep(5)
    b = tap("0:11"); c = tap("0:06"); time.sleep(1); cap("home_3"); d = tap(r"Add \(2\)") ; t0 = time.time(); cap("home_4"); time.sleep(2); cap("home_5")
    o = {}
    for _ in range(40):
        try: o = json.loads(ev("JSON.stringify({old:window.__old||0,n:clList().length,len:+clLen().toFixed(1),src:clList().map(q=>q.src||0),load:EDLOAD,on:EDON,np:VNP,why:m3Why(),e:ZT0()})".replace(",e:ZT0()", "")) or "{}")
        except Exception: o = {}
        if o.get("n") == 2 and not o.get("load"): break
        time.sleep(1)
    o["s"] = round(time.time()-t0, 1); o["taps"] = [a, b, c, d]; time.sleep(3); cap("home_6")
    res("start screen: pick 2 videos in the gallery, opened in Edit", o.get("old") == 0 and o.get("n") == 2 and o.get("on") and str(o.get("np", "")).startswith("content:") and o.get("why") == "", json.dumps(o))
    if o.get("n") == 2:
        o = json.loads(ev("(async()=>{XQW=360;CS=0;CE=edEnd();au.pause();const r=await offlineExport();const a=await edAutoSplit();return JSON.stringify({r,m3:!!M3OUT,bad:M3BAD,as:window.ASLAST&&ASLAST.how})})()", 400) or "{}"); res("start screen: save and auto split from the library file", o.get("m3") and o.get("as") == "app", json.dumps(o))
    sh(f"ffmpeg -loglevel error -y -f lavfi -i testsrc=s=600x900 -frames:v 1 ph1.png; ffmpeg -loglevel error -y -f lavfi -i smptebars=s=800x600 -frames:v 1 ph2.png; for f in ph1 ph2; do adb push $f.png /data/local/tmp/$f.png; adb shell run-as {PK} cp /data/local/tmp/$f.png {CACHE}$f.png; done")
    ev("edFromHome(" + json.dumps([{"path": CACHE + x, "name": x, "mime": "image/png", "size": 9000} for x in ("ph1.png", "ph2.png")]) + ");1"); time.sleep(25); cap("home_7")
    o = json.loads(ev("(async()=>{const a={n:clList().length,len:clLen(),of:[OF.w,OF.h],why:m3Why(),np:VNP};XQW=360;CS=0;CE=edEnd();au.pause();a.r=await offlineExport();a.m3=!!M3OUT;return JSON.stringify(a)})()", 300) or "{}"); res("start screen: only photos", o.get("n") == 2 and o.get("len") == 6 and o.get("m3") and abs(o["of"][0]/o["of"][1]-600/900) < .02, json.dumps(o))
    ev("BRN.showHome().then(()=>1)"); time.sleep(3); cap("home_8"); a = tap("Templates", last=True); time.sleep(2); cap("home_9"); b = tap("Start", 2) or tap("START", 1); time.sleep(12); cap("home_10")
    o = json.loads(ev("JSON.stringify({tp:typeof TP!=='undefined'&&!!TP&&TP.id,slots:document.querySelectorAll('#tpg button').length,v:!!$('bgv').src})") or "{}"); o["taps"] = [a, b]; res("start screen: Templates opens the slots", o.get("tp") == "ural" and o.get("slots") == 8 and not o.get("v"), json.dumps(o))
bad = [r for r in R if not r[1]]
log(f"SUMMARY {len(R)-len(bad)} / {len(R)} passed")
for b in bad: log("BROKEN|" + b[0] + "|" + b[2][:600])
