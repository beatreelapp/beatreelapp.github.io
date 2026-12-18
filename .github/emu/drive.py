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
log("PAGES", [(p.get("type"), p.get("url", "")[:80]) for p in pages])
page = next((p for p in pages if p.get("type") == "page" and ("localhost" in p.get("url", "") or "beatreel" in p.get("url", ""))), None) or next(p for p in pages if p.get("type") == "page")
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
# ===== TEMP DEBUG (v117 keyframes): add 2 keyframes, delete them, play. Not for main. =====
def cdp(method, params):
    n[0] += 1
    ws.send(json.dumps({"id": n[0], "method": method, "params": params}))
    while True:
        m = json.loads(ws.recv())
        if m.get("id") == n[0]: return m
def rect(sel, i=0):
    r = ev("(()=>{const e=document.querySelectorAll(%s)[%d];if(!e)return 'null';const r=e.getBoundingClientRect();return JSON.stringify([r.x+r.width/2,r.y+r.height/2,innerWidth])})()" % (json.dumps(sel), i))
    return json.loads(r) if r else None
def tap(sel, i=0):
    p = rect(sel, i)
    if not p: log("NO ELEMENT", sel); return
    if p[0] < 0 or p[0] > p[2]: log("OFF SCREEN", sel, p)
    cdp("Input.dispatchTouchEvent", {"type": "touchStart", "touchPoints": [{"x": p[0], "y": p[1]}]}); time.sleep(.08)
    cdp("Input.dispatchTouchEvent", {"type": "touchEnd", "touchPoints": []}); time.sleep(.6)
def pinch(sel, scale):
    p = rect(sel)
    pts = lambda d: [{"x": p[0] - d, "y": p[1], "id": 1}, {"x": p[0] + d, "y": p[1], "id": 2}]
    cdp("Input.dispatchTouchEvent", {"type": "touchStart", "touchPoints": pts(40)})
    for k in range(1, 11):
        cdp("Input.dispatchTouchEvent", {"type": "touchMove", "touchPoints": pts(40 * (1 + (scale - 1) * k / 10))}); time.sleep(.04)
    cdp("Input.dispatchTouchEvent", {"type": "touchEnd", "touchPoints": []}); time.sleep(.6)
ST = """JSON.stringify({au:+au.currentTime.toFixed(2),aup:au.paused,bv:+$('bgv').currentTime.toFixed(2),bvp:$('bgv').paused,rs:$('bgv').readyState,sk:$('bgv').seeking,
 cs:+(CS||0).toFixed(2),ce:+CE.toFixed(2),sel:CLSEL,cl:clList().map(q=>[+q.a.toFixed(2),+q.b.toFixed(2),(q.motion||[]).map(m=>+m.t.toFixed(3)+':'+Math.round(m.v[0]))]),err:(window.__errs||[]).slice(-3)})"""
def sample(label, secs, shots=()):
    for k in range(int(secs / .5)):
        log("STATE", label, ev(ST))
        if k in shots: shot(f"{label}_{k:02d}")
        time.sleep(.5)

log("GALLERY OPEN", tap_text(["Music"])); time.sleep(9)
log("GALLERY PICK", tap_text(["Test Song"])); time.sleep(1); log("GALLERY USE", tap_text(["Use this song"])); time.sleep(10)
log("SONG", ev("JSON.stringify({song:curFile&&curFile.name,cs:CS,ce:CE,dur:au.duration})"))
log("HIDE HOME", ev("BRN.hideHome().then(()=>'hidden')")); time.sleep(1)
ev("window.__errs=[];addEventListener('error',e=>__errs.push(String(e.message)));addEventListener('unhandledrejection',e=>__errs.push('rej '+String(e.reason)));'ok'")
log("EDIT", ev("""(async()=>{try{const P='/data/user/0/io.github.beatreelapp.twa.test/cache/as_h264.mp4';const r=await fetch(Capacitor.convertFileSrc(P));const b=await r.blob();const f=new File([b],'as_h264.mp4',{type:'video/mp4'});f._np=P;
 EDIT=true;setMode('music');SJ=10;sceneUI();$('vf').onchange({target:{files:[f],value:''}});
 for(let i=0;i<120&&!(clDur()>0&&!SHBUSY&&SHK===$('bgv').src);i++)await new Promise(r=>setTimeout(r,500));
 au.pause();return JSON.stringify({dur:clDur(),len:clLen(),cs:CS,ce:CE,edon:EDON,cl:CL&&CL.length})}catch(e){return 'ERR '+(e&&e.stack||e)}})()""", 120))
time.sleep(2); shot("k0_edit")
ev("au.pause();edGo(1);'ok'"); time.sleep(1); tap("#kfbtn"); log("STATE after diamond at 1s", ev(ST))
ev("edGo(3);'ok'"); time.sleep(1); pinch("#eds", 1.7); log("STATE after pinch at 3s", ev(ST)); shot("k1_zoomed")
ev("edGo(0);'ok'"); time.sleep(.8); tap("#edpl"); sample("PLAY_WITH_KF", 6, (2, 7)); ev("au.pause();'ok'"); time.sleep(1)
for t in (1, 3):
    ev("edGo(%s);'ok'" % (t + .4)); time.sleep(.8)
    log("MARKS", ev("JSON.stringify([...document.querySelectorAll('.kmark')].map(e=>{const r=e.getBoundingClientRect();return [e.dataset.idx,Math.round(r.x),Math.round(r.y)]}))"))
    tap(".kmark", 0); log("STATE after mark tap", ev(ST))
    log("DIAMOND", ev("JSON.stringify({hidden:$('kfbtn').hidden,active:$('kfbtn').classList.contains('active')})"))
    tap("#kfbtn"); log("STATE after diamond", ev(ST))
shot("k2_deleted")
tap("#edpl"); sample("PLAY_AFTER_DELETE", 12, (1, 5, 9, 13, 17, 21))
ev("au.pause();'ok'")
log("END", ev("JSON.stringify({errs:window.__errs,msg:msg.textContent})"))
