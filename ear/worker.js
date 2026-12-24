/* BeatReel: the ear and the eyes work here, away from the page, so nothing on the screen stops. Models: see LICENSES.txt */
importScripts('ort.wasm.min.js');
/* The ear: beats and bars (Beat This! small, MIT, CPJKU), every hit with its strength and colour (low / middle / high), silences, and how full the music is.
   Input: mono Float32Array at 22050 Hz. Plain JS: the same file runs in the app and in the tests. */
(function(root){
const SR=22050;
function fft(n){const L=Math.log2(n)|0,rv=new Uint32Array(n),cs=new Float32Array(n/2),sn=new Float32Array(n/2);for(let i=0;i<n;i++){let r=0;for(let j=0;j<L;j++)r=r<<1|(i>>j&1);rv[i]=r}for(let i=0;i<n/2;i++){cs[i]=Math.cos(2*Math.PI*i/n);sn[i]=Math.sin(2*Math.PI*i/n)}
 return(re,im)=>{for(let i=0;i<n;i++){const j=rv[i];if(j>i){let t=re[i];re[i]=re[j];re[j]=t;t=im[i];im[i]=im[j];im[j]=t}}
  for(let s=2;s<=n;s<<=1){const h=s>>1,st=n/s;for(let i=0;i<n;i+=s)for(let k=0;k<h;k++){const c=cs[k*st],d=sn[k*st],a=i+k,b=a+h,xr=re[b]*c+im[b]*d,xi=im[b]*c-re[b]*d;re[b]=re[a]-xr;im[b]=im[a]-xi;re[a]+=xr;im[a]+=xi}}}}
const F=fft(1024),W=new Float32Array(1024).map((_,i)=>.5-.5*Math.cos(2*Math.PI*i/1024));
/* magnitudes of two frames at once */
function mags(x,c0,c1,A,B){const re=mags.r||(mags.r=new Float32Array(1024)),im=mags.i||(mags.i=new Float32Array(1024)),n=x.length;for(let i=0;i<1024;i++){let p=c0-512+i,q=c1-512+i;if(p<0)p=-p;if(q<0)q=-q;if(p>=n)p=2*n-2-p;if(q>=n)q=2*n-2-q;re[i]=(x[p]||0)*W[i];im[i]=(x[q]||0)*W[i]}
 F(re,im);A[0]=Math.abs(re[0]);B[0]=Math.abs(im[0]);for(let k=1;k<=512;k++){const m=1024-k&1023,ar=(re[k]+re[m])/2,ai=(im[k]-im[m])/2,br=(im[k]+im[m])/2,bi=(re[m]-re[k])/2;A[k]=Math.hypot(ar,ai);B[k]=Math.hypot(br,bi)}}
/* slaney mel filters, 128 bands, 30 to 11000 Hz (as in Beat This) */
let MEL=null;function mel(){if(MEL)return MEL;const f2m=f=>f<1000?f*3/200:15+Math.log(f/1000)/(Math.log(6.4)/27),m2f=m=>m<15?m*200/3:1000*Math.exp((m-15)*Math.log(6.4)/27),a=f2m(30),b=f2m(11000),P=[];for(let i=0;i<130;i++)P.push(m2f(a+(b-a)*i/129));
 MEL=[];for(let j=0;j<128;j++){const L=[];for(let k=0;k<=512;k++){const f=k*(SR/2)/512,w=Math.max(0,Math.min((f-P[j])/(P[j+1]-P[j]),(P[j+2]-f)/(P[j+2]-P[j+1])));if(w>0)L.push(k,w)}MEL.push(L)}return MEL}
function logMel(x){const n=Math.floor(x.length/441)+1,M=mel(),O=new Float32Array(n*128),A=new Float32Array(513),B=new Float32Array(513);for(let t=0;t<n;t+=2){mags(x,t*441,(t+1)*441,A,B);for(let z=0;z<2&&t+z<n;z++){const S=z?B:A;for(let j=0;j<128;j++){const L=M[j];let s=0;for(let i=0;i<L.length;i+=2)s+=S[L[i]]*L[i+1];O[(t+z)*128+j]=Math.log1p(1000*s/32)}}}return{n,O}}
/* run = async(Float32Array 1500*128) => {beat,downbeat} logits */
async function beats(x,run,mel_,win){const{n,O}=mel_||logMel(x),Q=[],b=new Float32Array(n).fill(-9),d=new Float32Array(n).fill(-9),C=win||1500,E=C<1000?14:6;for(let s=-E;s<n;s+=C-2*E){const I=new Float32Array(C*128);let off=s;if(s+C>n+E&&n>C-2*E)off=n+E-C;for(let i=0;i<C;i++){const t=off+i;if(t>=0&&t<n)I.set(O.subarray(t*128,t*128+128),i*128)}Q.push([off,run(I)]);if(off!==s)break}
 for(const[off,p]of Q){const r=await p;for(let i=E;i<C-E;i++){const t=off+i;if(t>=0&&t<n){b[t]=r.beat[i];d[t]=r.downbeat[i]}}}
 const pk=v=>{const r=[];for(let i=0;i<n;i++){if(v[i]<=0)continue;let m=true;for(let k=-3;k<=3;k++)if(v[i+k]>v[i]){m=false;break}if(m){if(r.length&&i-r[r.length-1]<=1)r[r.length-1]=(r[r.length-1]+i)/2;else r.push(i)}}return r.map(i=>i/50)};
 const bt=pk(b),db=pk(d);const nb=t=>{let q=0;for(let i=1;i<bt.length;i++)if(Math.abs(bt[i]-t)<Math.abs(bt[q]-t))q=i;return bt[q]};return{t:bt,bar:[...new Set(db.map(nb))].filter(v=>v!=null)}}
const pct=(a,p)=>{const s=Float32Array.from(a).sort();return s[Math.min(s.length-1,Math.floor(s.length*p))]||0};
/* every hit: 10 ms steps, three bands; s = how strong it feels against the rest of the song (0..1+) */
function hits(x){const H=220,n=Math.floor(x.length/H),BD=[[2,7],[8,90],[230,500]],E=[0,1,2].map(()=>new Float32Array(n)),A=new Float32Array(513),B=new Float32Array(513),R=new Float32Array(n);
 for(let t=0;t<n;t+=2){mags(x,t*H,(t+1)*H,A,B);for(let z=0;z<2&&t+z<n;z++){const S=z?B:A;let al=0;BD.forEach((b,j)=>{let s=0;for(let k=b[0];k<=b[1];k++)s+=S[k]*S[k];E[j][t+z]=Math.log1p(30*Math.sqrt(s/(b[1]-b[0]+1)))});for(let k=2;k<450;k++)al+=S[k]*S[k];R[t+z]=Math.sqrt(al)/16}}
 const FL=E.map(e=>{const f=new Float32Array(n);for(let i=3;i<n;i++)f[i]=Math.max(0,e[i]-Math.max(e[i-2],e[i-3]*.98));return f}),nm=FL.map(f=>Math.max(1e-6,pct(f.filter(v=>v>.02),.97)));
 const c=new Float32Array(n);for(let i=0;i<n;i++)c[i]=.5*FL[0][i]/nm[0]+.35*FL[1][i]/nm[1]+.25*FL[2][i]/nm[2];const out=[];
 for(let i=4;i<n-4;i++){const v=c[i];if(v<.16)continue;let m=true;for(let k=-4;k<=4;k++)if(c[i+k]>v||(k<0&&c[i+k]===v)){m=false;break}if(!m)continue;let av=0,q=0;for(let k=Math.max(0,i-40);k<Math.min(n,i+40);k++){av+=c[k];q++}av/=q;if(v<av*1.7+.05)continue;const mx=j=>{let r=0;for(let k=-2;k<=2;k++)r=Math.max(r,FL[j][i+k]/nm[j]);return Math.min(1.3,r)};const o={t:i*H/SR,s:0,lo:mx(0),mi:mx(1),hi:mx(2)};let ld=0;for(let k=0;k<10;k++)ld=Math.max(ld,R[Math.min(n-1,i+k)]);o.r=ld;out.push(o)}
 const rm=Math.max(1e-6,pct(R,.95));out.forEach(o=>{o.s=Math.min(1.2,(.62*o.lo+.42*o.mi+.16*o.hi)*(.35+.65*Math.min(1,o.r/rm)))});return{h:out,R:R,rm:rm,dt:H/SR}}
root.Ear={SR,logMel,beats,hits,pct}
})(self);
ort.env.wasm.numThreads=1;ort.env.wasm.wasmPaths=new URL('./',self.location.href).href;
const M={},get=f=>M[f]||(M[f]=fetch(f).then(r=>{if(!r.ok)throw new Error(f+' '+r.status);return r.arrayBuffer()}).then(b=>ort.InferenceSession.create(b,{executionProviders:['wasm']})));
let chain=Promise.resolve();
onmessage=e=>{const q=e.data;chain=chain.then(async()=>{try{let r,t=[];
  if(q.k==='hits'){r=Ear.hits(q.x);t=[r.R.buffer]}
  else if(q.k==='mel'){r=Ear.logMel(q.x);t=[r.O.buffer]}
  else if(q.k==='warm'){await get('beat.onnx');r=1}
  else if(q.k==='win'){const S=await get('beat.onnx'),o=await S.run({spect:new ort.Tensor('float32',q.I,[1,q.I.length/128,128])});r={beat:Float32Array.from(o.beat.data),downbeat:Float32Array.from(o.downbeat.data)}}
  else if(q.k==='face'){const S=await get('face.onnx'),o=await S.run({input:new ort.Tensor('float32',q.I,[1,3,240,320])}),s=o.scores.data,b=o.boxes.data;let k=0;for(let i=1;i<s.length/2;i++)if(s[2*i+1]>s[2*k+1])k=i;const w=b[4*k+2]-b[4*k],h=b[4*k+3]-b[4*k+1];r={p:s[2*k+1],s:Math.sqrt(Math.max(0,w*h)),x:b[4*k]+w/2,y:b[4*k+1]+h/2}}
  postMessage({id:q.id,r:r},t)}catch(x){postMessage({id:q.id,err:String(x&&x.message||x).slice(0,200)})}})};
