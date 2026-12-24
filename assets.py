import os,subprocess,json,urllib.request,urllib.parse,traceback
os.makedirs('out',exist_ok=True)
S=['EDM Detection Mode','Cyborg Ninja','Raving Energy','Deep Haze','Dream Catcher','Volatile Reaction','Dreams Become Real','Ultralounge','Half Mystery','Neon Laser Horizon','Electro Sketch','Aggressor','Blip Stream','Killers','Ossuary 6 - Air','Tech Live','Harmful or Fatal','Sneaky Snitch','Floating Cities','Beat One']
ok=[]
for n in S:
    u='https://incompetech.com/music/royalty-free/mp3-royaltyfree/'+urllib.parse.quote(n)+'.mp3';f='s_'+n.replace(' ','_').replace('-','')+'.mp3'
    try:
        r=urllib.request.Request(u,headers={'User-Agent':'Mozilla/5.0'});open(f,'wb').write(urllib.request.urlopen(r,timeout=60).read());ok.append((n,f));print('song',n,os.path.getsize(f))
    except Exception as e:print('no',n,str(e)[:80])
import torch
from beat_this.inference import File2Beats,load_model
R={}
for m in ('small0','final0'):
    f2b=File2Beats(checkpoint_path=m,device='cpu',dbn=False)
    for n,f in ok:
        try:
            subprocess.run(['ffmpeg','-v','error','-y','-i',f,'-t','150','-ac','1','-ar','44100',f+'.wav'],check=True);b,d=f2b(f+'.wav');R.setdefault(n,{})[m]=[[round(float(x),3) for x in b],[round(float(x),3) for x in d]];print(m,n,len(b),len(d))
        except Exception as e:print('ERR',m,n,str(e)[:200])
json.dump(R,open('out/beats.json','w'))
try:
    net=load_model('small0','cpu').eval()
    class W(torch.nn.Module):
        def __init__(s,n):super().__init__();s.n=n
        def forward(s,x):o=s.n(x);return o['beat'],o['downbeat']
    w=W(net);x=torch.randn(1,1500,128)
    with torch.no_grad():ref=w(x)
    try:torch.onnx.export(w,(x,),'out/beat_small.onnx',input_names=['spect'],output_names=['beat','downbeat'],opset_version=17,dynamo=False)
    except Exception as e:
        print('old export failed',str(e)[:300]);torch.onnx.export(w,(x,),'out/beat_small.onnx',input_names=['spect'],output_names=['beat','downbeat'],opset_version=18,dynamo=True)
    import onnxruntime as ort,time
    s=ort.InferenceSession('out/beat_small.onnx');t=time.time();o=s.run(None,{'spect':x.numpy()});print('onnx diff',float(abs(o[0]-ref[0].numpy()).max()),'time',round(time.time()-t,2),'size',os.path.getsize('out/beat_small.onnx'))
except Exception:traceback.print_exc()
for n,f in ok:subprocess.run(['ffmpeg','-v','error','-y','-i',f,'-t','150','-b:a','128k','out/'+f],check=True)
# Sintel (c) Blender Foundation, CC BY 3.0, durian.blender.org
for u in ('https://download.blender.org/durian/movies/Sintel.2010.1080p.mkv','https://download.blender.org/durian/movies/Sintel.2010.720p.mkv'):
    try:
        for i,(a,d) in enumerate(((95,60),(400,75),(560,75))):
            subprocess.run(['ffmpeg','-v','error','-y','-ss',str(a),'-i',u,'-t',str(d),'-an','-vf','crop=iw:ih-0,scale=1280:-2','-r','24','-c:v','libx264','-preset','medium','-crf','21','out/film%d.mp4'%i],check=True,timeout=500);print('film',i,os.path.getsize('out/film%d.mp4'%i))
        break
    except Exception as e:print('film no',u,str(e)[:200])
