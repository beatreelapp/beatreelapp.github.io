/* BeatReel: the eye. Finds the shots of a video and, in every shot, the picture where the blow lands. Plain JS: the same file runs in the app and in the tests.
   Input: small grey pictures (64 x 36, 30 a second) and 8 x 5 colours of each. Idea of the "visual beat" (Davis & Agrawala, Visual Rhythm and Beat, 2018): a movement that
   suddenly stops is for the eye what a drum is for the ear. Written from scratch. */
(function(root){
const W=64,H=36,N=W*H,BX=8,BY=4;
function Eye(){this.g=[];this.c=[];this.t=[];this.f=[];this.lo=new Uint8Array(N).fill(255);this.hi=new Uint8Array(N);this.sum=new Float64Array(N);this.sq=new Float64Array(N)}
/* one picture: g = Uint8Array 2304, c = Uint8Array 120 (rgb 8x5) */
Eye.prototype.add=function(t,g,c){const i=this.t.length;this.t.push(t);this.c.push(c);if(i%3===0)for(let p=0;p<N;p++){const v=g[p];this.sum[p]+=v;this.sq[p]+=v*v}this.g.push(g)};
/* the part of the picture that lives: bars, borders and titles that never change stay out */
Eye.prototype.rect=function(){const n=Math.ceil(this.t.length/3),sd=new Float32Array(N);for(let p=0;p<N;p++){const m=this.sum[p]/n;sd[p]=Math.sqrt(Math.max(0,this.sq[p]/n-m*m))}const row=y=>{let k=0;for(let x=0;x<W;x++)if(sd[y*W+x]>9)k++;return k/W},col=(x,a,b)=>{let k=0;for(let y=a;y<=b;y++)if(sd[y*W+x]>9)k++;return k/(b-a+1)};
 /* the longest run of living rows */let y0=0,y1=H-1,best=0;for(let y=0,s=-1;y<=H;y++){const on=y<H&&row(y)>.45;if(on&&s<0)s=y;if(!on&&s>=0){if(y-s>best){best=y-s;y0=s;y1=y-1}s=-1}}if(best<8){y0=0;y1=H-1}
 let x0=0,x1=W-1;best=0;for(let x=0,s=-1;x<=W;x++){const on=x<W&&col(x,y0,y1)>.45;if(on&&s<0)s=x;if(!on&&s>=0){if(x-s>best){best=x-s;x0=s;x1=x-1}s=-1}}if(best<12){x0=0;x1=W-1}
 /* a real frame: everything around it stands still */{let s=0,k=0;for(let y=0;y<H;y++)for(let x=0;x<W;x++)if(x<x0-1||x>x1+1||y<y0-1||y>y1+1){s+=sd[y*W+x]>6?1:0;k++}this.frame=k>N*.05&&s/k<.06}
 return[x0,y0,x1-x0+1,y1-y0+1]};
/* where did the 8 x 4 parts go? (whole points, then a half point) */
function flow(a,b,R,o){const bw=R[2]/BX,bh=R[3]/BY,S=6,w=Math.max(4,Math.round(bw)),h=Math.max(4,Math.round(bh));for(let j=0;j<BY;j++)for(let i=0;i<BX;i++){const x0=Math.round(R[0]+i*bw),y0=Math.round(R[1]+j*bh);let tx=0,m=0;
  for(let y=0;y<h;y++)for(let x=0;x<w;x++){const X=x0+x,Y=y0+y;if(X<W&&Y<H)m+=a[Y*W+X]}m/=w*h;for(let y=0;y<h;y++)for(let x=0;x<w;x++){const X=x0+x,Y=y0+y;if(X<W&&Y<H)tx+=Math.abs(a[Y*W+X]-m)}
  const xe=Math.min(W,x0+w),ye=Math.min(H,y0+h),l0=R[0],l1=R[0]+R[2],t0=R[1],t1=R[1]+R[3],ful=(xe-x0)*(ye-y0);
  /* stops as soon as it cannot win any more */
  const sad=(dx,dy,lim)=>{const ax=Math.max(x0,l0-dx),bx_=Math.min(xe,l1-dx),ay=Math.max(y0,t0-dy),by_=Math.min(ye,t1-dy),k=(bx_-ax)*(by_-ay);if(bx_<=ax||by_<=ay||k<w*h*.45)return 1e9;const mx=lim==null?1e9:lim*k;let s=0;for(let Y=ay;Y<by_;Y++){let p=Y*W+ax,q=(Y+dy)*W+ax+dx;for(let X=ax;X<bx_;X++){const v=a[p++]-b[q++];s+=v<0?-v:v}if(s>mx)return 1e9}return s/k};
  const z=sad(0,0);let bs=z*.94-.3,bx=0,by=0;if(z>2.2)for(let dy=-4;dy<=4;dy++)for(let dx=-S;dx<=S;dx++){const pen=.12*(Math.abs(dx)+Math.abs(dy)),s=sad(dx,dy,bs-pen)+pen;if(s<bs){bs=s;bx=dx;by=dy}}
  let fx=bx,fy=by;if(z>2.2&&bs<1e8){const p=(l,c,r)=>{const k=l-2*c+r;return k>.01&&l<1e8&&r<1e8?Math.max(-.5,Math.min(.5,.5*(l-r)/k)):0},c=sad(bx,by);fx+=p(sad(bx-1,by),c,sad(bx+1,by));fy+=p(sad(bx,by-1),c,sad(bx,by+1))}
  const q=(j*BX+i)*4;o[q]=fx*W/R[2];o[q+1]=fy*W/R[2];o[q+2]=Math.min(60,bx||by?bs:z);o[q+3]=Math.min(40,tx/(w*h))}}
const med=a=>{const b=[...a].sort((x,y)=>x-y);return b.length?b[b.length>>1]:0};
const pct=(a,p)=>{const b=[...a].sort((x,y)=>x-y);return b.length?b[Math.min(b.length-1,Math.floor(b.length*p))]:0};
/* everything about the video. A = the sound of the video as onsets [{t,s,lo}] (may be missing) */
Eye.prototype.done=function(A){const n=this.t.length,T=this.t,R=this.rect(),G=this.g,C=this.c,fl=new Float32Array(BX*BY*4),DIR=8;
 const mv=new Float32Array(n),gx=new Float32Array(n),gy=new Float32Array(n),rs=new Float32Array(n),Y=new Float32Array(n),sd=new Float32Array(n),cd=new Float32Array(n),D=[],loc=new Float32Array(n),px=new Float32Array(n),py=new Float32Array(n),sharp=new Float32Array(n);
 const dist=(i,j)=>{if(i<0||j>=n)return 0;const a=C[i],b=C[j];let s=0;for(let k=0;k<a.length;k++)s+=Math.abs(a[k]-b[k]);return s/a.length};
 const gd=(i,j)=>{if(i<0||j<0||i>=n||j>=n)return 0;const a=G[i],b=G[j];let s=0,k=0;for(let y=R[1];y<R[1]+R[3];y++)for(let x=R[0];x<R[0]+R[2];x++){s+=Math.abs(a[y*W+x]-b[y*W+x]);k++}return s/k};
 for(let i=0;i<n;i++){const a=G[i];let m=0,m2=0,k=0,e=0;for(let y=R[1];y<R[1]+R[3];y++)for(let x=R[0];x<R[0]+R[2];x++){const v=a[y*W+x];m+=v;m2+=v*v;k++;if(x+1<R[0]+R[2])e+=Math.abs(v-a[y*W+x+1])}m/=k;Y[i]=m;sd[i]=Math.sqrt(Math.max(0,m2/k-m*m));sharp[i]=e/k/(sd[i]+6);
  const d=new Float32Array(DIR);D.push(d);if(!i)continue;cd[i]=dist(i-1,i);flow(G[i-1],a,R,fl);const vx=[],vy=[];let r=0;for(let q=0;q<fl.length;q+=4){if(fl[q+3]>3){vx.push(fl[q]);vy.push(fl[q+1])}r+=fl[q+2]}rs[i]=r/(BX*BY);gx[i]=med(vx);gy[i]=med(vy);
  let s=0,l=0,cx=0,cy=0,cw=0;for(let b=0;b<BX*BY;b++){const u=fl[b*4],v=fl[b*4+1],w=Math.hypot(u,v);if(w>.25){let o=Math.round(Math.atan2(v,u)/(2*Math.PI)*DIR);o=(o+DIR)%DIR;d[o]+=w/(BX*BY)}s+=w;const z=Math.hypot(u-gx[i],v-gy[i])+.12*fl[b*4+2];l+=z;cx+=z*(b%BX+.5)/BX;cy+=z*(Math.floor(b/BX)+.5)/BY;cw+=z}mv[i]=s/(BX*BY);loc[i]=l/(BX*BY);px[i]=cw?cx/cw:.5;py[i]=cw?cy/cw:.5}
 /* the drawn hit picture of anime (black and white ink, or all white) and the real flash: one to six pictures that are almost only black and white */
 const ex=new Float32Array(n),wh=new Float32Array(n),ink=new Uint8Array(n),run=new Int32Array(n).fill(-1),RUN=[];for(let i=0;i<n;i++){const a=G[i];let k=0,lo=0,hi=0,mid=0;for(let y=R[1];y<R[1]+R[3];y++)for(let x=R[0];x<R[0]+R[2];x++){const v=a[y*W+x];k++;if(v<48)lo++;else if(v>205)hi++;else mid++}let st=0;const c=C[i];for(let z=0;z<c.length;z+=3)st+=Math.max(c[z],c[z+1],c[z+2])-Math.min(c[z],c[z+1],c[z+2]);st/=c.length/3;wh[i]=hi/k;ex[i]=st<26&&sd[i]>52&&hi/k>.12&&lo/k>.06?1:st<34&&hi/k>.72?.8:0}
 for(let i=0;i<n;i++)if(ex[i]){let e=i;while(e<n&&ex[e])e++;if(e-i<=7&&(i>0||e<n)){for(let k=i;k<e;k++){ink[k]=1;run[k]=RUN.length}RUN.push([i,e])}i=e}
 const unlike=(i,j)=>dist(i,j)*.8+gd(i,j)*.6;
 /* cuts: a big jump, and what follows does not look like what was before (a flash or one drawn hit picture comes back) */
 const cut=[0];for(let i=1;i<n;i++){if(T[i]-T[i-1]>.2){cut.push(i);continue}const j=gd(i-1,i)*.6+cd[i]*.8;if(ink[i]&&run[i]===run[i-1])continue;
  /* an ink picture: is the world after it the one before it? If not, the new shot begins with the ink picture */
  if(ink[i]&&!ink[i-1]){const[q0,q1]=RUN[run[i]];if(q1<n&&q0>1&&Math.min(unlike(q0-1,q1),unlike(q0-2,Math.min(n-1,q1+2)))>17&&i-cut[cut.length-1]>=4)cut.push(i);continue}if(ink[i-1])continue;
  let nb=0;for(let k=-4;k<=4;k++)if(k&&i+k>0&&i+k<n)nb+=(gd(i+k-1,i+k)*.6+cd[i+k]*.8)/8;if(j<16||j<2.1*nb+5)continue;
  let back=1e9;for(let k=2;k<=6;k++)if(i+k<n)for(let b=1;b<=5;b++)if(i-b>=0&&i-b>=cut[cut.length-1])back=Math.min(back,dist(i-b,i+k)*.8+gd(i-b,i+k)*.6);if(back<Math.min(.45*j,14))continue;if(i-cut[cut.length-1]<4){continue}cut.push(i)}
 /* smooth over pictures that stand twice (drawn on twos and threes): the movement of a short while */
 const sm=(a,i,r,f)=>{let s=0,k=0;for(let j=Math.max(0,i-r);j<=Math.min(n-1,i+r);j++){const v=f?f(j):a[j];s+=v;k++}return s/k};
 const isCut=new Uint8Array(n);cut.forEach(i=>{isCut[i]=1});const shot=new Int32Array(n);{let k=-1;for(let i=0;i<n;i++){if(isCut[i])k++;shot[i]=k}}
 /* act = how much happens; imp = a movement that suddenly stops or turns */
 const act=new Float32Array(n);for(let i=0;i<n;i++)act[i]=isCut[i]?0:mv[i]+.09*rs[i];
 const imp=new Float32Array(n),fla=new Float32Array(n),shk=new Float32Array(n);
 for(let i=2;i<n-2;i++){if(ink[i]&&!ink[i-1]){const L=RUN[run[i]];fla[i]=ex[i]>=1?95:70;shk[i]=0;continue}if(ink[i])continue;if(shot[i-2]!==shot[i]||isCut[i]||isCut[i-1]||ink[i-1]||ink[i-2])continue;let s=0;for(let d=0;d<DIR;d++){let a=0,b=0;for(let k=1;k<=5;k++)if(i-k>=0&&shot[i-k]===shot[i]&&!isCut[i-k])a+=D[i-k][d]/4.5;let m=0;for(let k=0;k<=3;k++)if(i+k<n&&shot[i+k]===shot[i]){b+=D[i+k][d];m++}b=m?b/m:0;s+=Math.max(0,a-b)}imp[i]=s;
  /* a light or a dark that jumps and goes back, or a picture drawn the other way round */let y0=0,k0=0;for(let k=1;k<=5;k++)if(i-k>=0&&shot[i-k]===shot[i]){y0+=Y[i-k];k0++}if(k0){y0/=k0;const nw=Math.max(Math.abs(Y[i]-Y[i-1]),.6*Math.abs(sd[i]-sd[i-1])),j=Math.min(Math.abs(Y[i]-y0),nw*1.3),up=Y[i]>=Y[i-1]?1:.6;fla[i]=(j*.5+Math.max(0,gd(i-1,i)-10)*.5)*up}
  /* the camera shakes after a blow: it changes its way again and again */let c=0;for(let k=0;k<8&&i+k+1<n&&shot[i+k+1]===shot[i];k++){const u=gx[i+k]*gx[i+k+1]+gy[i+k]*gy[i+k+1];if(u<-.3)c+=Math.min(3,Math.sqrt(-u))}shk[i]=c}
 const nz=a=>{const p=Math.max(1e-3,pct(Array.from(a).filter(v=>v>0),.95)),o=new Float32Array(n);for(let i=0;i<n;i++)o[i]=Math.min(1.6,a[i]/p);return o},I=nz(imp),F=nz(fla),S=nz(shk),AC=nz(act);
 const snd=new Float32Array(n);if(A&&A.length){let j=0;for(const h of A){while(j+1<n&&T[j+1]<=h.t+.012)j++;for(let k=-1;k<=1;k++)if(j+k>=0&&j+k<n)snd[j+k]=Math.max(snd[j+k],h.s*(k?.7:1))}}
 const sc=new Float32Array(n);for(let i=0;i<n;i++){let before=0;for(let k=1;k<=9;k++)if(i-k>=0&&(shot[i-k]===shot[i]||ink[i]||k<5))before=Math.max(before,AC[i-k]);sc[i]=(1.0*I[i]+.9*F[i]+.5*S[i])*(.45+.55*Math.min(1,before*1.2))+.55*snd[i]*(.4+.6*Math.min(1,I[i]+F[i]))}
 /* the flash itself is the blow, not the moment when it is over */for(let i=2;i<n;i++)if(!ink[i]&&F[i]>.6&&F[i]>=F[i-1]&&sc[i]>.3){let m=sc[i];for(let k=1;k<=6&&i+k<n;k++){if(F[i+k]>1.2*F[i])break;if(sc[i+k]>.8*sc[i]){m=Math.max(m,.9*sc[i+k]);sc[i+k]=Math.min(sc[i+k],.75*m)}}sc[i]=m}
 /* the ink picture is the blow; what moves right after it is only its echo */for(const[a,b]of RUN){if(ex[a]<1&&!(a>0&&AC[a-1]>.35))continue;sc[a]+=ex[a]>=1?1.5:.7;for(let k=a+1;k<Math.min(n,b+9);k++)sc[k]=Math.min(sc[k],.3*sc[a])}
 /* a scene that sinks into black (often with a title on it) ends there; what comes out of the black is a new one */{const X=[];cut.forEach((a,k)=>{const b=k+1<cut.length?cut[k+1]:n;if(b-a<12)return;const V=Array.from(Y.slice(a,b)),hi=V.slice().sort((x,y)=>x-y)[Math.floor(V.length*.8)];if(hi<20)return;const th=Math.max(15,hi*.38);let i=a;while(i<b){let j=i;const d=Y[i]<th;while(j<b&&(Y[j]<th)===d)j++;if(d&&j-i>=5){let m=0;for(let z=i;z<j;z++)m+=Y[z];if(m/(j-i)<17){if(i-a>=5)X.push(i);if(b-j>=5)X.push(j)}}i=j}});if(X.length){for(const x of X)if(!cut.includes(x))cut.push(x);cut.sort((x,y)=>x-y)}}
 const P=cut.map((a,k)=>{const b=k+1<cut.length?cut[k+1]:n,q={a:T[a],b:b<n&&T[b]-T[b-1]<.2?T[b]:T[b-1]+1/30,i0:a,i1:b};const r=(f,x,y)=>{let s=0,c=0;for(let i=x;i<y;i++){s+=f[i];c++}return c?s/c:0};q.act=r(act,a+1,b);q.gx=+r(gx,a+1,b).toFixed(2);q.gy=+r(gy,a+1,b).toFixed(2);q.mv=r(mv,a+1,b);q.y=r(Y,a,b);q.sd=r(sd,a,b);q.sh=r(sharp,a,b);
  const c=new Float32Array(C[0].length),st=Math.max(1,Math.floor((b-a)/6));let m=0;for(let i=a;i<b;i+=st){for(let z=0;z<c.length;z++)c[z]+=C[i][z];m++}q.c=Array.from(c,v=>v/m);let sat=0;for(let z=0;z<c.length;z+=3){const x=Math.max(q.c[z],q.c[z+1],q.c[z+2]),y=Math.min(q.c[z],q.c[z+1],q.c[z+2]);sat+=x?(x-y)/Math.max(40,x):0}q.sat=sat/(c.length/3);
  /* the hits of this shot, the strongest first, at least a fifth of a second apart */q.h=[];const L=[];for(let i=a;i<b-1;i++){if(i<a+2&&!ink[i])continue;let top=true;for(let k=-3;k<=3;k++)if(i+k>=a&&i+k<b&&sc[i+k]>sc[i])top=false;if(top&&sc[i]>.35)L.push(i)}L.sort((x,y)=>sc[y]-sc[x]);for(const i of L){if(q.h.some(h=>Math.abs(h.t-T[i])<(h.w?.34:.2)))continue;q.h.push({t:T[i],s:+sc[i].toFixed(3),i:+I[i].toFixed(2),f:+F[i].toFixed(2),k:+S[i].toFixed(2),n:+snd[i].toFixed(2),w:ink[i]?ex[i]:0,x:+px[Math.max(a,i-1)].toFixed(2),y:+py[Math.max(a,i-1)].toFixed(2)});if(q.h.length>=5)break}
  q.pow=q.h.length?q.h[0].s:0;return q});
 /* the echo of a blow that opens with the next shot */for(let k=1;k<P.length;k++){const l=P[k-1].h.slice().sort((x,y)=>y.t-x.t)[0];if(l)P[k].h=P[k].h.filter(h=>h.w||h.t-l.t>.25||h.s>1.3*l.s)}
 return{shots:P,frame:!!this.frame,rect:R.map((v,i)=>v/(i%2?H:W)),n:n,T:T,act:act,sc:sc,Y:Y}};
/* ===== the brain: which moment goes into which strip =====
   S = the strips [{i,a,e,L,k,g,rp,A:[[part of the strip, weight]]}] (A = the beats inside, 0 = its start), E = the videos [{d,shots,ex:[extra per shot {f,pw,calm,bad}]}], o = {seed}
   1. the drop gets the strongest blow, exactly on its first picture; the strip before it shows the same scene until that very picture
   2. the strips after it get the other blows, each on its beat, in the order of the film, never two alike side by side
   3. the quiet strips get calm clear pictures from before; the last one a picture that stays */
function cut(S,E,o){o=o||{};const sd=o.seed||0,rnd=(a,b)=>{const x=Math.sin(a*127.1+b*311.7+sd*74.7)*43758.5453;return x-Math.floor(x)},SH=[];
 E.forEach((e,v)=>{if(!e||!e.shots)return;e.shots.forEach((q,k)=>SH.push(Object.assign({v,k,x:(e.ex&&e.ex[k])||{},d:q.b-q.a},q)))});if(!SH.length)return null;
 const rank=(f,n)=>{const A=[...SH].sort((a,b)=>f(a)-f(b));A.forEach((q,i)=>{q[n]=A.length>1?i/(A.length-1):.5})};rank(q=>q.act,'rA');rank(q=>q.sh,'rS');rank(q=>q.sd,'rD');rank(q=>q.sat,'rC');
 const mxP=Math.max(1e-3,...SH.map(q=>q.pow));SH.forEach(q=>{q.q=.3*q.rS+.35*q.rD+.15*q.rC+.45*(q.x.f||0)-(q.y<20?1:q.y<32?.55:q.y<46?.25:0)-(q.y>222?.8:0)-(q.sd<12?.8:0)-3*(q.x.bad||0)});
 const of=v=>SH.filter(q=>q.v===v),by=E.map((_,v)=>of(v)),shotAt=(v,t)=>{const A=by[v];let k=0;while(k+1<A.length&&A[k+1].a<=t+1e-3)k++;return A[k]};
 const HT=[];SH.forEach(q=>q.h.forEach((h,j)=>{if(q.x.bad)return;HT.push({v:q.v,t:h.t,s:Math.min(1,h.s/Math.min(mxP,3.6))*(1+.5*(q.x.pw||0)),q:q,w:h.w,j:j})}));
 const like=(a,b)=>{let d=0;for(let i=0;i<a.c.length;i++)d+=Math.abs(a.c[i]-b.c[i]);d/=a.c.length;return Math.max(a===b?1:a.v===b.v&&Math.abs(a.k-b.k)<=1?.45:0,Math.max(0,Math.min(1,(30-d)/24)))};
 const P=S.map(()=>null),busy=[],clash=(v,a,b)=>{let m=0;for(const z of busy)if(z[0]===v){const w=Math.min(b,z[2])-Math.max(a,z[1]);if(w>.04)m+=w}return m};
 const cuts=(v,a,b)=>{let n=0;for(const q of by[v])if(q.a>a+.06&&q.a<b-.06)n++;return n},mean=(v,a,b,f)=>{let s=0,w=0;for(const q of by[v]){const x=Math.min(b,q.b)-Math.max(a,q.a);if(x>0){s+=x*f(q);w+=x}}return w?s/w:0};
 const put=(i,v,a,why,h)=>{const L=S[i].L,d=E[v].d;a=Math.max(0,Math.min(d-L-.02,a));P[i]={v,a:+a.toFixed(4),why,h:h?h.t:null,s:h?+h.s.toFixed(2):0,q:shotAt(v,a+Math.min(L*.5,.3))};busy.push([v,a,a+L])};
 const fits=(i,v,a)=>a>=-.01&&a+S[i].L<=E[v].d-.01;
 const free=S.filter(s=>s.rp==null&&!P[s.i]),D=S.find(s=>s.g===2&&s.rp==null)||null,di=D?D.i:-1,PRE=S.filter(s=>s.rp==null&&(D?s.i<di:s.g<=1)),POST=S.filter(s=>s.rp==null&&s.i>=(D?di:PRE.length)),END=POST.length>3?POST[POST.length-1]:null;
 /* how good is the piece that starts at a for the strip i? every blow that falls on a beat counts */
 const onbeat=(i,v,a)=>{const s=S[i];let z=0,b=null;for(const h of HT){if(h.v!==v||h.t<a-.05||h.t>a+s.L)continue;for(const[u,w]of s.A){const e=Math.abs(h.t-(a+u*s.L));if(e<.055){const g=w*h.s*(1-e/.11);z+=g;if(!b||g>b.g)b={g,h}}}}return{z:Math.min(1.9,z),b}};
 const val=(i,v,a)=>{const L=S[i].L,q=shotAt(v,a+Math.min(.12,L*.3)),o=onbeat(i,v,a),c=cuts(v,a,a+L),per=Math.max(0,c-Math.floor(L/.55));let z=1.25*o.z+.75*q.q+.25*q.rA-.35*per-3*clash(v,a,a+L)/L-mean(v,a,a+L,q=>q.x.bad?4:0);
  /* a tail of the next scene at the very end looks like a mistake */const A=by[v];for(const s of A){const r=a+L-s.a;if(r>.03&&r<Math.min(.16,L*.3))z-=.45}return{z,o,q}};
 S.forEach(s=>{if(s.lk&&s.rp==null&&E[s.lk.v])put(s.i,s.lk.v,s.lk.a,'own',null)});
 if(o.list!=null){const i=o.list,s=S[i],L=s.L,own=o.P[i],C=[];o.P.forEach((p,j)=>{if(p&&j!==i)busy.push([p.v,p.a,p.a+S[j].L])});
  const quiet=D?i<di:s.g<=1,last=s.g===4&&L>.75;if(!quiet&&!last)for(const h of HT)for(const[u]of s.A){const a=h.t-.012-u*L;if(fits(i,h.v,a))C.push({v:h.v,a,h:h.t,z:val(i,h.v,a).z})}
  for(const q of SH){const a=q.a+.03;if(q.x.bad||!fits(i,q.v,a)||q.d<Math.min(.3,L*.5))continue;C.push({v:q.v,a,h:null,z:quiet||last?1.1*q.q-.8*mean(q.v,a,a+L,z=>z.rA)+.7*(q.x.calm||0)-.38*cuts(q.v,a,a+L)-3*clash(q.v,a,a+L)/L:val(i,q.v,a).z-.2})}
  C.sort((a,b)=>b.z-a.z);const O=[];for(const c of C){if(O.length>=o.n)break;if(own&&own.v===c.v&&Math.abs(own.a-c.a)<.35||clash(c.v,c.a,c.a+L)>.12||O.some(z=>z.v===c.v&&Math.abs(z.a-c.a)<.6))continue;O.push({v:c.v,a:+c.a.toFixed(4),h:c.h})}return O}
 if(D&&!P[di]){let best=null;const pv=PRE.length?PRE[PRE.length-1]:null,pL=pv?pv.L:0;for(const h of HT){const a=h.t-.012;if(!fits(di,h.v,a))continue;const r=val(di,h.v,a),la=h.t-pL,c=cuts(h.v,Math.max(0,la),h.t),film=h.t/E[h.v].d;let z=1.5*h.s+.7*r.z+(h.w?.25:0)+(la>=0?.35-.22*c:-.5)+.3*Math.min(1,film*2.2)+.35*rnd(h.t,1)*(sd?1:.1);if(pL&&la>=0)z+=.3*mean(h.v,la,h.t,q=>q.rA);if(!best||z>best.z)best={z,h,a,c,la}}
  if(best){put(di,best.h.v,best.a,'drop',best.h);if(pv&&!P[pv.i]&&best.la>=0&&best.c<=Math.max(1,Math.floor(pL/.6)))put(pv.i,best.h.v,best.la-.012,'lead',null)}}
 /* after the drop: the best pieces of all, then in the order of the film */
 const todo=POST.filter(s=>!P[s.i]&&s!==END),PK=[];if(todo.length){const avg=todo.reduce((a,s)=>a+s.L,0)/todo.length,mid=todo[Math.floor(todo.length/2)];
  const C=[];for(const h of HT)for(const[u,w]of mid.A){const a=h.t-.012-u*mid.L;if(fits(mid.i,h.v,a))C.push({v:h.v,a,h,u,w})}for(const q of SH)if(q.d>=Math.min(avg,.5)&&!q.x.bad)C.push({v:q.v,a:q.a+.03,h:null,u:0,w:0});
  C.forEach(c=>{c.r=val(mid.i,c.v,c.a);c.z=c.r.z+.3*rnd(c.a,2)*(sd?1:.15)});
  while(PK.length<todo.length){let b=null,bz=-1e9;for(const c of C){if(c.x||!fits(mid.i,c.v,c.a))continue;if(PK.some(p=>p.v===c.v&&Math.abs(p.a-c.a)<avg*.95))continue;const cl=clash(c.v,c.a,c.a+avg)/avg;let lk=0;for(const p of PK)lk=Math.max(lk,like(p.r.q,c.r.q));const z=c.z-2.2*cl-.5*lk;if(z>bz){bz=z;b=c}}if(!b)break;b.x=1;b.zz=bz;PK.push(b)}
  /* the order: as in the film; the two strongest wait for the middle and the last beat; then neighbours that look alike change places */
  const O=PK.slice().sort((a,b)=>a.v-b.v||a.a-b.a);if(O.length>=5){const T=O.slice().sort((a,b)=>b.z-a.z).slice(0,2);T.forEach((t,j)=>{const at=j?O.length-1:Math.floor(O.length/2);O.splice(O.indexOf(t),1);O.splice(Math.min(O.length,at),0,t)})}
  const bad=()=>{let s=0;const Q=[P[di]&&P[di].q].concat(O.map(c=>c.r.q));for(let i=1;i<Q.length;i++)if(Q[i]&&Q[i-1]){const l=like(Q[i],Q[i-1]);s+=l*l}return s};let c0=bad();for(let it=0;it<3;it++)for(let i=0;i+1<O.length;i++){[O[i],O[i+1]]=[O[i+1],O[i]];const c=bad();if(c<c0-.12)c0=c;else[O[i],O[i+1]]=[O[i+1],O[i]]}
  todo.forEach((s,j)=>{const c=O[j];if(!c)return;if(!c.h){let n=null;for(const h of HT)if(h.v===c.v&&Math.abs(h.t-c.a)<.16&&(!n||h.s>n.s))n=h;if(n)c.h=n}let b=null;if(c.h)for(const[u,w]of s.A){const a=c.h.t-.012-u*s.L;if(!fits(s.i,c.v,a))continue;const r=val(s.i,c.v,a);if(!b||r.z>b.z)b={z:r.z,a,h:c.h}}put(s.i,c.v,b?b.a:c.a,c.h?'hit':'move',c.h)})}
 /* the end: a long one rests on a clear face or view, a short one is the last blow */
 if(END&&!P[END.i]){let b=null;for(const q of SH){if(q.x.bad)continue;const Z=[[q.a+.03,null]].concat(q.h.slice(0,1).map(h=>[h.t-.012,h]));for(const[a,h]of Z){if(!fits(END.i,q.v,a))continue;const long=END.L>.75,c=cuts(q.v,a,a+END.L),film=a/E[q.v].d;const z=(long?1.3*q.q-.5*q.rA+.5*(q.x.calm||0)+.5*(q.x.end||0):1.5*onbeat(END.i,q.v,a).z+.5*q.q)+.5*film-.7*c-3*clash(q.v,a,a+END.L)/END.L-.5*(P[END.i-1]&&P[END.i-1].q?like(P[END.i-1].q,q):0)+.2*rnd(a,3)*(sd?1:0);if(!b||z>b.z)b={z,a,v:q.v,h}}}if(b)put(END.i,b.v,b.a,'end',END.L>.75?null:b.h)}
 /* before the drop: calm, clear, whole scenes; from the time before the big blow when there is enough */
 const dp=di>=0&&P[di]?P[di]:null,pre=PRE.filter(s=>!P[s.i]);{const PC=[];const need=pre.length?Math.max(...pre.map(s=>s.L)):0;for(const q of SH){if(q.x.bad)continue;for(let a=q.a+.03;a<q.b-.25;a+=Math.max(.6,need*.7)){if(a+need>E[q.v].d-.02)break;const c=cuts(q.v,a,a+need),z=1.1*q.q-.8*mean(q.v,a,a+need,z=>z.rA)+.7*(q.x.calm||0)+.5*(q.x.open||0)-.38*c-mean(q.v,a,a+need,z=>z.x.bad?4:0)+(dp&&q.v===dp.v&&a+need>dp.a?-.45:0)+.25*rnd(a,4)*(sd?1:.1);PC.push({v:q.v,a,z,q})}}
  const G=[];while(G.length<pre.length){let b=null,bz=-1e9;for(const c of PC){if(c.x||G.some(p=>p.v===c.v&&Math.abs(p.a-c.a)<need*.97))continue;const z=c.z-2.5*clash(c.v,c.a,c.a+need)/Math.max(.1,need)-.6*Math.max(0,...G.concat(END&&P[END.i]&&P[END.i].q?[{q:P[END.i].q}]:[]).map(p=>like(p.q,c.q)));if(z>bz){bz=z;b=c}}if(!b)break;b.x=1;G.push(b)}G.sort((a,b)=>a.v-b.v||a.a-b.a);pre.forEach((s,j)=>{const c=G[j];if(c)put(s.i,c.v,c.a,'calm',null)})}
 /* anything still empty: the liveliest part nobody has */
 S.forEach(s=>{if(s.rp!=null||P[s.i])return;let b=null;E.forEach((e,v)=>{if(!e)return;for(let a=0;a+s.L<e.d-.02;a+=.35){const z=mean(v,a,a+s.L,q=>q.rA+.4*q.q-(q.x.bad?4:0))-2*clash(v,a,a+s.L)/s.L;if(!b||z>b.z)b={z,v,a}}});if(b)put(s.i,b.v,b.a,'move',null)});
 return{P:P.map(p=>p&&{v:p.v,a:p.a,why:p.why,h:p.h,s:p.s}),hits:HT.length,act:SH.reduce((a,q)=>a+q.act*q.d,0)/SH.reduce((a,q)=>a+q.d,0),pow:HT.filter(h=>h.s>.45).length,calm:SH.filter(q=>q.act<1.2&&q.d>1).length/SH.length}}
/* other moments for one strip, the best first, none that another strip shows */
function others(i,S,E,P,n){return cut(S,E,{list:i,P:P,n:n||10})||[]}
if(typeof WorkerGlobalScope!=='undefined'&&root instanceof WorkerGlobalScope){const V={};root.onmessage=ev=>{const m=ev.data;try{let r=null;if(m.k==='new')V[m.v]=new Eye();else if(m.k==='pics'){const g=new Uint8Array(m.g),c=new Uint8Array(m.c);for(let i=0;i<m.t.length;i++)V[m.v].add(m.t[i],g.subarray(i*N,i*N+N),c.subarray(i*120,i*120+120));r=V[m.v].t.length}else if(m.k==='done'){const d=V[m.v].done(m.A);r={shots:d.shots,rect:d.rect,n:d.n,frame:d.frame};delete V[m.v]}else if(m.k==='cut')r=cut(m.S,m.E,m.o);else if(m.k==='others')r=others(m.i,m.S,m.E,m.P,m.n);root.postMessage({id:m.id,r:r})}catch(e){root.postMessage({id:m.id,err:String(e&&e.message||e)})}}}
Eye.cut=cut;Eye.others=others;root.BrEye=Eye;if(typeof module!=='undefined')module.exports=Eye;
})(typeof self!=='undefined'?self:globalThis);
