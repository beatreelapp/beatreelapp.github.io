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

# v161: do saves with speed curves keep the pictures in order? cvn.mp4 carries its frame number as 10 black/white cells.
import numpy as np
PK="io.github.beatreelapp.twa.test"; P="/data/user/0/%s/cache/cvn.mp4"%PK
log("APP", ev("APPV")); time.sleep(3); ev("BRN.hideHome().then(()=>1)"); time.sleep(1)
log("LOAD", ev("""(async()=>{try{const P='%s';const b=await(await fetch(Capacitor.convertFileSrc(P))).blob();const f=new File([b],'cvn.mp4',{type:'video/mp4'});f._np=P;
 EDIT=true;setMode('music');SJ=10;sceneUI();$('vf').onchange({target:{files:[f],value:''}});for(let i=0;i<80&&!(clDur()>0&&$('bgv').readyState>=2);i++)await new Promise(r=>setTimeout(r,500));
 await gltLoad();PRO=true;edRSet('orig');EFX=[];EDLK=lkNew();XQW=720;window.BR_M3CV=true;return clDur()+' '+VNP}catch(e){return 'ERR '+(e&&e.stack||e)}})()"""%P,120))
def add_layer():
    log("LAYER", ev("""(async()=>{const f=new File([new Uint8Array(8)],'l.mp4',{type:'video/mp4'});f._np='%s';edGo(0);edAddOvl(f);const o=OVL[EDOSEL];for(let i=0;i<120&&!lyS(o).px;i++)await new Promise(r=>setTimeout(r,250));
 o.x=OF.x+OF.w*.5;o.y=OF.y+OF.h*.15;o.w=OF.w*.15;edTL();return OVL.length+' px '+!!lyS(o).px})()"""%P,60))
VEL="""(()=>{const C=['hero','montage','bullet','flashin'].map(k=>CVP[k]).filter(Boolean),L=[];for(let i=0;i<8;i++)L.push({a:i*.9,b:i*.9+.9,sp:1,src:0,cv:C[i%C.length].p,tx:i?'g:WhipPan':undefined,td:.2});return L})()"""
ONE="[{a:0,b:8,sp:1,src:0,cv:CVP.hero.p}]"; TWO="[{a:0,b:4,sp:2,src:0},{a:4,b:8,sp:2,src:0}]"
def run(name, cl, old):
    r=ev("""(async()=>{try{CL=%s;edTL();window.BR_OLDFD=%s;M3BAD=false;OVL.forEach(o=>{o.o0=0;o.o1=Math.min(8,clLen())});CS=0;CE=clLen();au.pause();const n=Math.floor(clLen()*30),X=[];for(let f=0;f<n;f++){const A=clAt(Math.min(f/30,clLen()-.001));X.push(+A.s.toFixed(4))}
 const t0=performance.now(),w=m3Why(),r=await offlineExport();return JSON.stringify({why:w,r:r,m3:M3OUT,bad:M3BAD,secs:Math.round((performance.now()-t0)/1000),x:X,tr:clList().map((q,k)=>clStart(k))})}catch(e){return 'ERR '+(e&&e.stack||e)}})()"""%(cl,"true" if old else "false"),400)
    try: o=json.loads(r)
    except Exception: log("CASE",name,r); return
    fn=f"shots/{name}.mp4"; sh(f"adb exec-out run-as {PK} cat cache/m3/m3_out.mp4 > {fn}")
    raw=subprocess.run(f"ffmpeg -v error -i {fn} -vf crop=iw:ih/4:0:ih/2,scale=10:1:flags=area,format=gray,fps=30 -f rawvideo -",shell=True,capture_output=True).stdout
    F=[sum(1<<i for i in range(10) if raw[k*10+i]>126) for k in range(len(raw)//10)]
    x=[round(s*30) for s in o["x"]]; n=min(len(F),len(x)); bad=[]
    for k in range(n):
        if any(0<=k/30-t<.25 for t in o["tr"][1:]) and "vel" in name: continue
        near=x[max(0,k-1):k+2]
        if F[k]<min(near)-2 or F[k]>max(near)+2: bad.append((k,F[k],x[k]))
    log("CASE",name,"m3",o["m3"],o["why"],"secs",o["secs"],"frames",len(F),"expected",len(x),"WRONG",len(bad),bad[:8])
for rnd in (1,2,3):
    for old in (True,False):
        t="old" if old else "new"
        run(f"one_{t}{rnd}",ONE,old); run(f"vel_{t}{rnd}",VEL,old)
add_layer()
for rnd in (1,2,3):
    run(f"two_lay{rnd}",TWO,False)
    for old in (True,False): run(f"one_lay_{'old' if old else 'new'}{rnd}",ONE,old)
