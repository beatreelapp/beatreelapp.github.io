import torch,os
from beat_this.inference import load_model
os.makedirs('out',exist_ok=True)
net=load_model('small0','cpu').eval()
class W(torch.nn.Module):
    def __init__(s,n):super().__init__();s.n=n
    def forward(s,x):o=s.n(x);return o['beat'],o['downbeat']
w=W(net)
for T in (400,500,750):
    x=torch.rand(1,T,128)*3
    with torch.no_grad():ref=w(x)
    f=f'out/beat_{T}.onnx'
    try:torch.onnx.export(w,(x,),f,input_names=['spect'],output_names=['beat','downbeat'],opset_version=17,dynamo=False)
    except Exception as e:print('old export failed',str(e)[:200]);torch.onnx.export(w,(x,),f,input_names=['spect'],output_names=['beat','downbeat'],opset_version=18,dynamo=True)
    import onnxruntime as ort
    o=ort.InferenceSession(f).run(None,{'spect':x.numpy()});print(T,'diff',float(abs(o[0]-ref[0].numpy()).max()),os.path.getsize(f))
