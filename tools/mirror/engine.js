
{
const $=id=>document.getElementById(id);
const clip=(x,a,b)=>Math.min(b,Math.max(a,isFinite(x)?x:0));
const sgn=x=>(x>0?"+":x<0?"−":"")+Math.abs(x).toFixed(2);
const pct=(x,d=2)=>(x>0?"+":x<0?"−":"")+Math.abs(x).toFixed(d)+"%";
const fmtP=p=>!isFinite(p)?"–":p>=1000?p.toLocaleString("en-US",{maximumFractionDigits:2}):p>=1?p.toFixed(3):p.toPrecision(4);
const money=u=>u>=1e9?"$"+(u/1e9).toFixed(2)+"B":u>=1e6?"$"+(u/1e6).toFixed(2)+"M":"$"+Math.round(u/1e3)+"K";
const avg=a=>a.reduce((x,y)=>x+y,0)/(a.length||1);
const std=a=>{const m=avg(a);return Math.sqrt(a.reduce((s,x)=>s+(x-m)**2,0)/Math.max(1,a.length-1))};
const ONCHAIN_BTC=100,RESCORE_MS=15000,MIN_TRADES=12,MODEL_P=58;
const IV={
 "1m":{H:15,label:"next 15 min",htf:"5m",per:"5m",ppy:525600,ms:6e4,scan:60000},
 "5m":{H:12,label:"next 1 hour",htf:"15m",per:"5m",ppy:105120,ms:3e5,scan:90000},
 "15m":{H:16,label:"next 4 hours",htf:"1h",per:"15m",ppy:35040,ms:9e5,scan:120000},
 "1h":{H:12,label:"next 12 hours",htf:"4h",per:"1h",ppy:8760,ms:36e5,scan:180000},
 "4h":{H:6,label:"next 24 hours",htf:"1d",per:"4h",ppy:2190,ms:144e5,scan:300000}};
const PLANS={bal:{tp:2,sl:1.5,name:"Balanced"},hw:{tp:1,sl:2,name:"High win-rate"},tr:{tp:3,sl:1.5,name:"Trend rider"}};
const FACT={trend:["Trend","EMA 20/50/200 + ADX"],momentum:["Momentum","MACD, ROC, RSI"],meanrev:["Mean reversion","RSI extremes, Bollinger z"],volflow:["Volume flow","Delta, CVD, OBV, VWAP"],
  deriv:["Derivatives","Funding, OI, L/S, taker, liquidations"],whale:["Whale trades","Large spot trades, 15 min"],book:["Order book","Bid/ask depth ±1%"],relstr:["Relative strength","vs BTC"],patterns:["Patterns","Candles, breakouts, structure"],macro:["Macro (CPI)","US inflation trend"],sent:["Sentiment","Fear & Greed"]};
const BASEW={trend:.13,momentum:.11,meanrev:.06,volflow:.11,deriv:.13,whale:.09,book:.07,relstr:.07,patterns:.09,macro:.07,sent:.07};
const STABLE=/^(USDC|FDUSD|TUSD|USDP|DAI|BUSD|EUR|AEUR|USDE|PYUSD|XUSD|USD1|BFUSD|RLUSD|EURI|GBP|TRY|BRL)USDT$/;
let WSHOST="wss://stream.binance.com:9443",wsFails=0;
const store={get(k,d){try{const v=JSON.parse(localStorage.getItem("se4-"+k));return v??d}catch(e){return d}},set(k,v){try{localStorage.setItem("se4-"+k,JSON.stringify(v))}catch(e){}}};
const G={iv:IV[store.get("iv")]?store.get("iv"):"15m",topN:store.get("topn",40),minAcc:store.get("minacc2",60),filter:"all",qs:"",userSel:false,plan:PLANS[store.get("plan")]?store.get("plan"):"bal",auto:store.get("auto",true),alerts:false,hist:store.get("hist",[]),
  cap:store.get("cap",1000),risk:store.get("risk",1),cpi:null,cpiScore:0,fg:null,fgScore:0,funding:{},nextFund:{},coins:{},tick:{},px:{},universe:[],whales:{},liq:{},thr:{},onchain:[],signals:[],near:[],sel:null,scanning:false,nextScan:0,wsOn:false,liqOn:false,chainOn:false,tab:"report"};

/* ---------- logs ---------- */
const logEl=$("log");let paused=false,queue=[];
function log(kind,msg){const d=document.createElement("div");d.className="l "+kind;const t=document.createElement("time");t.textContent=new Date().toLocaleTimeString("en-GB");const s=document.createElement("span");s.textContent=msg;d.append(t,s);if(paused){queue.push(d);$("pause").textContent="Resume ("+queue.length+")";return}logEl.prepend(d);while(logEl.childElementCount>600)logEl.lastChild.remove()}
$("pause").onclick=()=>{paused=!paused;$("pause").textContent=paused?"Resume (0)":"Pause";if(!paused){queue.forEach(d=>logEl.prepend(d));queue=[]}};
$("clearLog").onclick=()=>{logEl.textContent=""};
$("lf").addEventListener("click",e=>{const b=e.target.closest("button");if(!b)return;for(const x of $("lf").children)x.setAttribute("aria-pressed",x===b);logEl.className="logs"+(b.dataset.f?" f-"+b.dataset.f:"")});
const throttles={};
function tlog(kind,key,msg,gap=900){const n=Date.now(),T=throttles[key]||(throttles[key]={t:0,s:0});if(n-T.t<gap){T.s++;return}T.t=n;log(kind,msg+(T.s?` (+${T.s} more)`:""));T.s=0}

/* ---------- api ---------- */
async function api(u){const r=await fetch("/api/proxy?url="+encodeURIComponent(u));const t=await r.text();if(!r.ok){let m=t;try{const j=JSON.parse(t);m=j.msg||j.error||t}catch(e){}throw new Error(r.status+" "+String(m).slice(0,140))}return JSON.parse(t)}
async function pool(items,n,fn){let i=0;await Promise.all(Array.from({length:n},async()=>{while(i<items.length){const it=items[i++];await fn(it)}}))}
const kRow=r=>[+r[0],+r[1],+r[2],+r[3],+r[4],+r[5],+r[7],+r[9]];

/* ---------- CPI + Fear&Greed ---------- */
const MON=["Jan","Feb","Mar","Apr","May","Jun","Jul","Aug","Sep","Oct","Nov","Dec"];
const monthName=d=>{const [y,m]=d.split("-");return MON[+m-1]+" "+y};
async function loadCPI(){
  log("cpi","CPI: fetching US inflation data from the Bureau of Labor Statistics (api.bls.gov)…");
  try{const r=await fetch("/api/cpi");const j=await r.json();if(!r.ok||j.error)throw new Error(j.error||r.status);
    G.cpi=j;const L=j.latest,trend=j.prev_yoy==null?0:j.prev_yoy-L.yoy;
    G.cpiScore=clip(trend/.3,-1,1)*.7+(L.mom==null?0:clip((.25-L.mom)/.3,-1,1)*.3);
    log("cpi",`CPI received: ${monthName(L.date)}, index ${L.index}`);
    log("cpi",`Annual inflation ${L.yoy.toFixed(2)}% (previous month ${j.prev_yoy==null?"n/a":j.prev_yoy.toFixed(2)+"%"}), monthly ${L.mom==null?"n/a":L.mom.toFixed(2)+"%"}`);
    if(j.history&&j.history.length>2)log("cpi","12-month trend: "+j.history.map(h=>h.yoy.toFixed(1)).join(" → "));
    log("cpi",`Read: inflation is ${trend>.02?"cooling, supportive for crypto":trend<-.02?"rising, a headwind for crypto":"flat, neutral"} → macro score ${sgn(G.cpiScore)}`);
  }catch(e){G.cpiScore=0;log("err","CPI fetch failed: "+e.message+". Macro score set to 0; retrying in 10 min");setTimeout(loadCPI,600000)}
  chips();
}
async function loadFG(){
  try{const j=await api("https://api.alternative.me/fng/?limit=7");const v=+j.data[0].value,w=avg(j.data.map(x=>+x.value));G.fg={v,c:j.data[0].value_classification,w};G.fgScore=clip((50-v)/50,-1,1)*.8;
    log("info",`Fear & Greed: ${v} (${G.fg.c}), 7-day avg ${w.toFixed(0)} → sentiment ${sgn(G.fgScore)}${v<30?" (crowd is fearful: contrarian bullish)":v>70?" (crowd is greedy: contrarian bearish)":""}`)}
  catch(e){log("err","Fear & Greed fetch failed: "+e.message)}
  chips();
}

/* ---------- indicators (live) ---------- */
const ema=(a,n)=>{const k=2/(n+1);let e=a[0];const o=[e];for(let i=1;i<a.length;i++){e=a[i]*k+e*(1-k);o.push(e)}return o};
const rma=(a,n)=>{const o=[];let s=0;for(let i=0;i<a.length;i++){if(i<n){s+=a[i];o.push(s/(i+1))}else{o.push((o[i-1]*(n-1)+a[i])/n)}}return o};
function vwapArr(k,win){const o=[];let pv=0,vv=0;const q=[];for(const r of k){const tp=(r[2]+r[3]+r[4])/3;pv+=tp*r[5];vv+=r[5];q.push([tp*r[5],r[5]]);if(q.length>win){const x=q.shift();pv-=x[0];vv-=x[1]}o.push(vv?pv/vv:r[4])}return o}
function cvdArr(k){let s=0;return k.map(r=>(s+=2*r[7]-r[5]))}
function indicators(k){
  const n=k.length,c=k.map(r=>r[4]),h=k.map(r=>r[2]),l=k.map(r=>r[3]),v=k.map(r=>r[5]),last=c[n-1],lr=[];
  for(let i=1;i<n;i++)lr.push(Math.log(c[i]/c[i-1]));
  const rr=lr.slice(-100),vol=Math.max(std(rr),1e-4);
  const e20=ema(c,20).at(-1),e50=ema(c,50).at(-1),e200=ema(c,Math.min(200,n-1)).at(-1);
  const e12=ema(c,12),e26=ema(c,26),mac=e12.map((x,i)=>x-e26[i]),sg=ema(mac,9),hist=mac.at(-1)-sg.at(-1);
  const up=[],dn=[];for(let i=1;i<n;i++){const d=c[i]-c[i-1];up.push(Math.max(d,0));dn.push(Math.max(-d,0))}
  const ru=rma(up,14).at(-1),rd=rma(dn,14).at(-1),rsi=rd===0?100:100-100/(1+ru/rd);
  const roc=Math.log(last/c[Math.max(0,n-11)])/(vol*Math.sqrt(10));
  const s20=c.slice(-20),sma=avg(s20),sd=std(s20)||last*1e-4,z=(last-sma)/sd;
  const bw=[];for(let i=Math.max(20,n-100);i<=n;i++){const w=c.slice(i-20,i);bw.push(4*std(w)/avg(w))}const bwNow=bw.at(-1),bwPct=bw.filter(x=>x<=bwNow).length/bw.length*100;
  const tr=[],pdm=[],ndm=[];for(let i=1;i<n;i++){const u=h[i]-h[i-1],d=l[i-1]-l[i];pdm.push(u>d&&u>0?u:0);ndm.push(d>u&&d>0?d:0);tr.push(Math.max(h[i]-l[i],Math.abs(h[i]-c[i-1]),Math.abs(l[i]-c[i-1])))}
  const atrA=rma(tr,14),sp=rma(pdm,14),sn=rma(ndm,14),dx=sp.map((p,i)=>{const a=atrA[i]||1e-9,pd=100*p/a,nd=100*sn[i]/a;return pd+nd?100*Math.abs(pd-nd)/(pd+nd):0}),adx=rma(dx,14).at(-1),atr=atrA.at(-1);
  const pdi=100*sp.at(-1)/(atr||1e-9),ndi=100*sn.at(-1)/(atr||1e-9);
  const L20=k.slice(-20),v20=L20.reduce((s,r)=>s+r[5],0)||1,delta=L20.reduce((s,r)=>s+2*r[7]-r[5],0)/v20;
  const cvd=cvdArr(k),cvdSlope=(cvd.at(-1)-cvd[Math.max(0,n-21)])/v20;
  let obv=0;const ob=[0];for(let i=1;i<n;i++){obv+=Math.sign(c[i]-c[i-1])*v[i];ob.push(obv)}const obvSlope=(ob.at(-1)-ob[Math.max(0,n-21)])/v20;
  const vw=vwapArr(k,Math.min(n,96)).at(-1),vwapDev=(last-vw)/(last*vol*3);
  const vr=avg(v.slice(-3))/(avg(v.slice(-23,-3))||1),rv=avg(v.slice(-5))/(avg(v.slice(-100))||1);
  let peak=c[0],mdd=0;for(const x of c){peak=Math.max(peak,x);mdd=Math.min(mdd,x/peak-1)}
  const ret24=Math.log(last/c[Math.max(0,n-25)]);
  return{n,last,vol,e20,e50,e200,hist,rsi,roc,z,bwPct,adx,atr,pdi,ndi,delta,cvdSlope,obvSlope,vw,vwapDev,vr,rv,mdd,ret24,mean:avg(rr)};
}
function regimeOf(I){return I.adx>=25?"Trend":I.bwPct>=85?"High-vol":"Range"}
function weightsFor(reg){const w={...BASEW};if(reg==="Trend"){w.trend*=1.35;w.momentum*=1.15;w.meanrev*=.4}else if(reg==="Range"){w.trend*=.6;w.momentum*=.8;w.meanrev*=2}else{w.deriv*=1.2;w.book*=1.2}const s=Object.values(w).reduce((a,b)=>a+b,0);for(const k in w)w[k]/=s;return w}
function flowOf(list){const cut=Date.now()-900000;return(list||[]).filter(x=>x.t>cut)}
function whaleFlow(s){const a=G.whales[s]=flowOf(G.whales[s]);let b=0,se=0;for(const x of a)x.side==="buy"?b+=x.usd:se+=x.usd;const n=a.length;return{b,se,n,score:n<3?0:clip((b-se)/(b+se),-1,1)*clip(n/10,0,1)}}
function liqFlow(s){const a=G.liq[s]=flowOf(G.liq[s]);let lo=0,sh=0;for(const x of a)x.side==="long"?lo+=x.usd:sh+=x.usd;return{lo,sh,n:a.length,score:lo+sh<20000?0:clip((sh-lo)/(sh+lo),-1,1)}}
function pivots(k,w){const H=[],L=[];for(let i=w;i<k.length-w;i++){let ih=true,il=true;for(let j=1;j<=w;j++){if(k[i][2]<=k[i-j][2]||k[i][2]<k[i+j][2])ih=false;if(k[i][3]>=k[i-j][3]||k[i][3]>k[i+j][3])il=false}if(ih)H.push(i);if(il)L.push(i)}return{H,L}}
function patterns(k,I){
  const n=k.length,i=n-2,list=[];if(n<90)return{score:0,list,idx:i};
  const o=j=>k[j][1],h=j=>k[j][2],l=j=>k[j][3],c=j=>k[j][4],v=j=>k[j][5],body=j=>Math.abs(c(j)-o(j)),rng=j=>h(j)-l(j)||1e-12,bull=j=>c(j)>o(j),bear=j=>c(j)<o(j);
  const add=(name,dir,w,kind)=>list.push({name,dir,w,kind});
  const ctx=Math.sign(c(i-1)-c(i-6)),atr=I.atr||rng(i);let ab=0;for(let j=i-20;j<i;j++)ab+=body(j);ab/=20;
  if(bull(i)&&bear(i-1)&&c(i)>=o(i-1)&&o(i)<=c(i-1)&&body(i)>body(i-1))add("Bullish engulfing",1,.5,"candle");
  if(bear(i)&&bull(i-1)&&c(i)<=o(i-1)&&o(i)>=c(i-1)&&body(i)>body(i-1))add("Bearish engulfing",-1,.5,"candle");
  const lw=Math.min(o(i),c(i))-l(i),uw=h(i)-Math.max(o(i),c(i));
  if(body(i)>0&&lw>=2*body(i)&&uw<=body(i)*.6&&ctx<0)add("Hammer after a drop",1,.4,"candle");
  if(body(i)>0&&uw>=2*body(i)&&lw<=body(i)*.6&&ctx>0)add("Shooting star after a rise",-1,.4,"candle");
  if(body(i)<=rng(i)*.1)add("Doji (indecision)",0,0,"candle");
  if(bear(i-2)&&body(i-2)>ab&&body(i-1)<body(i-2)*.4&&bull(i)&&c(i)>(o(i-2)+c(i-2))/2)add("Morning star",1,.6,"candle");
  if(bull(i-2)&&body(i-2)>ab&&body(i-1)<body(i-2)*.4&&bear(i)&&c(i)<(o(i-2)+c(i-2))/2)add("Evening star",-1,.6,"candle");
  if([i,i-1,i-2].every(j=>bull(j)&&body(j)>ab*.7)&&c(i)>c(i-1)&&c(i-1)>c(i-2))add("Three white soldiers",1,.5,"candle");
  if([i,i-1,i-2].every(j=>bear(j)&&body(j)>ab*.7)&&c(i)<c(i-1)&&c(i-1)<c(i-2))add("Three black crows",-1,.5,"candle");
  let hh=-Infinity,ll=Infinity,va=0;for(let j=i-20;j<i;j++){hh=Math.max(hh,h(j));ll=Math.min(ll,l(j));va+=v(j)}va/=20;
  if(c(i)>hh)add(v(i)>1.5*va?"20-candle breakout on volume":"20-candle breakout (weak volume)",1,v(i)>1.5*va?.6:.25,"chart");
  if(c(i)<ll)add(v(i)>1.5*va?"20-candle breakdown on volume":"20-candle breakdown (weak volume)",-1,v(i)>1.5*va?.6:.25,"chart");
  let h50=-Infinity,l50=Infinity;for(let j=i-50;j<i;j++){h50=Math.max(h50,h(j));l50=Math.min(l50,l(j))}
  if(c(i)-l50<atr*.8&&bull(i))add("Bounce at 50-candle support",1,.3,"chart");
  if(h50-c(i)<atr*.8&&bear(i))add("Rejection at 50-candle resistance",-1,.3,"chart");
  const off=n-80,P=pivots(k.slice(off,n-1),3),Hs=P.H.slice(-2).map(x=>x+off),Ls=P.L.slice(-2).map(x=>x+off);
  if(Hs.length===2&&Ls.length===2){if(h(Hs[1])>h(Hs[0])&&l(Ls[1])>l(Ls[0]))add("Higher highs & higher lows",1,.4,"structure");if(h(Hs[1])<h(Hs[0])&&l(Ls[1])<l(Ls[0]))add("Lower highs & lower lows",-1,.4,"structure")}
  if(Hs.length===2&&Math.abs(h(Hs[1])-h(Hs[0]))<atr*.5){let neck=Infinity;for(let j=Hs[0];j<=Hs[1];j++)neck=Math.min(neck,l(j));if(c(i)<neck)add("Double top confirmed",-1,.6,"chart")}
  if(Ls.length===2&&Math.abs(l(Ls[1])-l(Ls[0]))<atr*.5){let neck=-Infinity;for(let j=Ls[0];j<=Ls[1];j++)neck=Math.max(neck,h(j));if(c(i)>neck)add("Double bottom confirmed",1,.6,"chart")}
  return{score:clip(list.reduce((a,x)=>a+x.dir*x.w,0),-1,1),list,idx:i};
}
function factors(s){
  const C=G.coins[s],I=C.ind,fr=G.funding[s],D=C.deriv||{},w=whaleFlow(s),lq=liqFlow(s),B=G.coins.BTCUSDT;C.pat=patterns(C.k,I);
  const trend=clip(.5*(I.e20-I.e50)/I.e50/(I.vol*2)+.3*Math.sign(I.last-I.e200)*Math.min(1,Math.abs(I.last-I.e200)/(I.last*I.vol*5))+.2*clip((I.adx-20)/20,0,1)*Math.sign(I.pdi-I.ndi),-1,1);
  const momentum=clip(.4*clip(I.hist/(I.last*I.vol*.5),-1,1)+.35*clip(I.roc/2,-1,1)+.25*clip((I.rsi-50)/25,-1,1),-1,1);
  const meanrev=clip((I.rsi>75?-(I.rsi-75)/25:I.rsi<25?(25-I.rsi)/25:0)+(Math.abs(I.z)>2?-Math.sign(I.z)*Math.min(1,Math.abs(I.z)-1.5):0),-1,1);
  const volflow=clip((.35*clip(I.delta*3,-1,1)+.25*clip(I.cvdSlope*3,-1,1)+.2*clip(I.obvSlope*2,-1,1)+.2*clip(I.vwapDev,-1,1))*(.8+.2*clip(I.vr,0,2)),-1,1);
  const fScore=fr==null?null:clip(-(fr-1e-4)/4e-4,-1,1),pc=Math.sign(I.last-(C.k.at(-13)||C.k[0])[4]);
  const oiS=D.oiChg==null?null:clip(D.oiChg*20*pc,-1,1),lsS=D.ls==null?null:clip(-(D.ls-1)/.8,-1,1),tkS=D.taker==null?null:clip((D.taker-1)/.3,-1,1);
  const dp=[[fScore,.3],[oiS,.25],[lsS,.15],[tkS,.2],[lq.n?lq.score:null,.1]].filter(x=>x[0]!=null),dw=dp.reduce((a,x)=>a+x[1],0);
  const deriv=dw?clip(dp.reduce((a,x)=>a+x[0]*x[1],0)/dw,-1,1):0;
  const relstr=s==="BTCUSDT"||!B?.ind?0:clip((I.ret24-B.ind.ret24)/(I.vol*Math.sqrt(24)),-1,1);
  return{f:{trend,momentum,meanrev,volflow,deriv,whale:w.score,book:C.book?C.book.score:0,relstr,patterns:C.pat.score,macro:G.cpiScore,sent:G.fgScore},x:{w,lq,fr,hasFut:fr!=null}};
}
const scoreOf=(f,w)=>clip(Object.keys(w).reduce((t,k)=>t+w[k]*f[k],0),-1,1);

/* ---------- backtest (walk-forward, technical factors only) ---------- */
function techSeries(k){
  const n=k.length,c=k.map(r=>r[4]),h=k.map(r=>r[2]),l=k.map(r=>r[3]),v=k.map(r=>r[5]),tb=k.map(r=>r[7]);
  const e20=ema(c,20),e50=ema(c,50),e200=ema(c,200),e12=ema(c,12),e26=ema(c,26),mac=e12.map((x,i)=>x-e26[i]),sg=ema(mac,9);
  const up=[0],dn=[0],tr=[h[0]-l[0]],lr=[0];for(let i=1;i<n;i++){const d=c[i]-c[i-1];up.push(Math.max(d,0));dn.push(Math.max(-d,0));tr.push(Math.max(h[i]-l[i],Math.abs(h[i]-c[i-1]),Math.abs(l[i]-c[i-1])));lr.push(Math.log(c[i]/c[i-1]))}
  const ru=rma(up,14),rd=rma(dn,14),atr=rma(tr,14),rsi=ru.map((u,i)=>rd[i]===0?100:100-100/(1+u/rd[i]));
  const vol=[],z=[],dl=[],cv=[],ob=[];let s1=0,s2=0,a1=0,a2=0,dsum=0,vsum=0,cvd=0,obv=0;
  for(let i=0;i<n;i++){s1+=lr[i];s2+=lr[i]**2;if(i>=100){s1-=lr[i-100];s2-=lr[i-100]**2}const m=Math.min(i+1,100);vol.push(Math.max(Math.sqrt(Math.max(s2/m-(s1/m)**2,0)),1e-4));
    a1+=c[i];a2+=c[i]**2;if(i>=20){a1-=c[i-20];a2-=c[i-20]**2}const mm=Math.min(i+1,20),mu=a1/mm,sd=Math.sqrt(Math.max(a2/mm-mu*mu,0))||c[i]*1e-4;z.push((c[i]-mu)/sd);
    const d=2*tb[i]-v[i];dsum+=d;vsum+=v[i];if(i>=20){dsum-=2*tb[i-20]-v[i-20];vsum-=v[i-20]}dl.push(vsum?dsum/vsum:0);
    cvd+=d;cv.push(cvd);if(i)obv+=Math.sign(c[i]-c[i-1])*v[i];ob.push(obv)}
  return{n,c,h,l,v,e20,e50,e200,mac,sg,rsi,atr,vol,z,dl,cv,ob,vs:(i)=>{let s=0;for(let j=Math.max(0,i-19);j<=i;j++)s+=v[j];return s||1}};
}
function techScore(S,i){
  const c=S.c[i],vol=S.vol[i];
  const trend=clip(.6*(S.e20[i]-S.e50[i])/S.e50[i]/(vol*2)+.4*Math.sign(c-S.e200[i])*Math.min(1,Math.abs(c-S.e200[i])/(c*vol*5)),-1,1);
  const roc=Math.log(c/S.c[Math.max(0,i-10)])/(vol*Math.sqrt(10));
  const mom=clip(.45*clip((S.mac[i]-S.sg[i])/(c*vol*.5),-1,1)+.3*clip(roc/2,-1,1)+.25*clip((S.rsi[i]-50)/25,-1,1),-1,1);
  const r=S.rsi[i],zz=S.z[i],mr=clip((r>75?-(r-75)/25:r<25?(25-r)/25:0)+(Math.abs(zz)>2?-Math.sign(zz)*Math.min(1,Math.abs(zz)-1.5):0),-1,1);
  const vs=S.vs(i),vf=clip(.4*clip(S.dl[i]*3,-1,1)+.3*clip((S.cv[i]-S.cv[Math.max(0,i-20)])/vs*3,-1,1)+.3*clip((S.ob[i]-S.ob[Math.max(0,i-20)])/vs*2,-1,1),-1,1);
  return clip(.3*trend+.28*mom+.14*mr+.28*vf,-1,1);
}
function backtest(k,H,plan){
  const S=techSeries(k),n=S.n,trades=[];let i=210;
  while(i<n-1){const sc=techScore(S,i);if(Math.abs(sc)>=.25){const dir=sc>0?1:-1,e=S.c[i],a=S.atr[i],tp=e+dir*plan.tp*a,sl=e-dir*plan.sl*a;let out=null;const end=Math.min(n-1,i+H);
      if(end-i<H)break;
      for(let j=i+1;j<=end;j++){const hitSL=dir>0?S.l[j]<=sl:S.h[j]>=sl,hitTP=dir>0?S.h[j]>=tp:S.l[j]<=tp;if(hitSL){out={win:false,r:-1,how:"SL"};break}if(hitTP){out={win:true,r:plan.tp/plan.sl,how:"TP"};break}}
      if(!out){const r=dir*(S.c[end]-e)/(plan.sl*a);out={win:r>0,r,how:"EXP"}}
      trades.push({...out,dir,sc:Math.abs(sc),t:k[i][0]});i+=H}else i++}
  const sum=list=>{const n=list.length,w=list.filter(t=>t.win).length,gw=list.filter(t=>t.r>0).reduce((a,t)=>a+t.r,0),gl=-list.filter(t=>t.r<0).reduce((a,t)=>a+t.r,0);
    return{n,w,wr:n?w/n*100:0,avgR:n?avg(list.map(t=>t.r)):0,pf:gl?gw/gl:gw?Infinity:0,tp:list.filter(t=>t.how==="TP").length,sl:list.filter(t=>t.how==="SL").length,exp:list.filter(t=>t.how==="EXP").length}};
  return{trades,all:sum(trades),L:sum(trades.filter(t=>t.dir>0)),S:sum(trades.filter(t=>t.dir<0)),nowTech:techScore(S,n-1),span:[k[210]?.[0],k.at(-1)[0]],
    calib(dir,strength){const side=trades.filter(t=>t.dir===dir),strong=side.filter(t=>t.sc>=strength*.8);return strong.length>=8?{...sum(strong),bucket:true}:{...sum(side),bucket:false}}};
}

/* ---------- Monte Carlo ---------- */
function gauss(){let u=0;while(!u)u=Math.random();return Math.sqrt(-2*Math.log(u))*Math.cos(2*Math.PI*Math.random())}
function tdist(){const z=gauss();let c=0;for(let i=0;i<4;i++){const q=gauss();c+=q*q}return z/Math.sqrt(c/4)}
function mc(last,vol,score,H,runs,reg){const drift=score*vol*.35,v=vol*(1+.3*Math.abs(score))*(reg==="High-vol"?1.25:1),out=[];for(let r=0;r<runs;r++){let cum=0;const a=[last];for(let h=0;h<H;h++){cum+=drift+tdist()*v/Math.SQRT2;a.push(last*Math.exp(cum))}out.push(a)}return out}
const q=(sorted,p)=>sorted[Math.min(sorted.length-1,Math.max(0,Math.round(p*(sorted.length-1))))];

/* ---------- confirm: order book, higher timeframe, futures ---------- */
async function confirm(s){
  const C=G.coins[s];if(!C)return;const I=IV[G.iv];
  try{const d=await api(`https://api.binance.com/api/v3/depth?symbol=${s}&limit=100`);const bb=+d.bids[0][0],ba=+d.asks[0][0],mid=(bb+ba)/2;let b=0,a=0;
    for(const [p,qq] of d.bids)if(+p>=mid*.99)b+=p*qq;for(const [p,qq] of d.asks)if(+p<=mid*1.01)a+=p*qq;C.book={b,a,spread:(ba-bb)/mid*1e4,score:b+a?clip((b-a)/(b+a)*1.5,-1,1):0}}catch(e){log("err",`${s} order book failed: ${e.message}`)}
  try{const k=await api(`https://api.binance.com/api/v3/klines?symbol=${s}&interval=${I.htf}&limit=200`);const H=indicators(k.map(kRow));C.htf=clip(.6*clip((H.e20-H.e50)/H.e50/(H.vol*2),-1,1)+.4*clip(H.hist/(H.last*H.vol*.5),-1,1),-1,1)}catch(e){log("err",`${s} ${I.htf} candles failed: ${e.message}`)}
  if(G.funding[s]!=null){C.deriv=C.deriv||{};const base="https://fapi.binance.com/futures/data/";
    await Promise.all([
      api(`${base}openInterestHist?symbol=${s}&period=${I.per}&limit=13`).then(a=>{if(a.length>1){C.deriv.oiChg=+a.at(-1).sumOpenInterest/+a[0].sumOpenInterest-1;C.deriv.oiVal=+a.at(-1).sumOpenInterestValue}}).catch(e=>log("err",`${s} open interest failed: ${e.message}`)),
      api(`${base}globalLongShortAccountRatio?symbol=${s}&period=${I.per}&limit=1`).then(a=>{if(a[0])C.deriv.ls=+a[0].longShortRatio}).catch(e=>log("err",`${s} long/short failed: ${e.message}`)),
      api(`${base}takerlongshortRatio?symbol=${s}&period=${I.per}&limit=6`).then(a=>{if(a.length)C.deriv.taker=avg(a.map(x=>+x.buySellRatio))}).catch(e=>log("err",`${s} taker ratio failed: ${e.message}`))]);
    const D=C.deriv;if(D.oiChg!=null)log("dim",`${s} futures: OI ${pct(D.oiChg*100)} (${D.oiVal?money(D.oiVal):"–"}), long/short ${D.ls?.toFixed(2)??"–"}, taker buy/sell ${D.taker?.toFixed(2)??"–"}, funding ${(G.funding[s]*100).toFixed(4)}%`)}
}

/* ---------- scan ---------- */
function runBacktest(s,verbose){const C=G.coins[s];if(!C?.k||C.k.length<300)return;C.bt=backtest(C.k,IV[G.iv].H,PLANS[G.plan]);
  if(verbose){const B=C.bt;log("bt",`${s} backtest (${PLANS[G.plan].name}, ${C.k.length} candles): ${B.all.n} trades, win ${B.all.wr.toFixed(0)}% · longs ${B.L.wr.toFixed(0)}% (${B.L.n}) · shorts ${B.S.wr.toFixed(0)}% (${B.S.n}) · PF ${isFinite(B.all.pf)?B.all.pf.toFixed(2):"∞"}`)}}
async function scan(manual){
  if(G.scanning)return;G.scanning=true;const iv=G.iv;G.nextScan=Date.now()+IV[iv].scan;chips();
  try{
    log("info",(manual?"Manual scan: ":"")+"loading the full Binance market…");
    const t=await api("https://api.binance.com/api/v3/ticker/24hr");
    const uni=t.filter(x=>x.symbol.endsWith("USDT")&&!STABLE.test(x.symbol)&&!/(UP|DOWN|BULL|BEAR)USDT$/.test(x.symbol)&&+x.quoteVolume>0&&+x.count>0).sort((a,b)=>b.quoteVolume-a.quoteVolume).slice(0,G.topN);
    log("info",`${t.length} pairs found. Top ${uni.length} coins traded ${money(uni.reduce((s,x)=>s+ +x.quoteVolume,0))} in 24h. Loading ${iv} candles…`);
    for(const x of uni){G.thr[x.symbol]=clip(+x.quoteVolume*5e-5,25000,500000);G.tick[x.symbol]={chg:+x.priceChangePercent,qv:+x.quoteVolume,hi:+x.highPrice,lo:+x.lowPrice};G.px[x.symbol]??=+x.lastPrice}
    const syms=uni.map(x=>x.symbol);if(!syms.includes("BTCUSDT"))syms.push("BTCUSDT");
    if(syms.join()!==G.universe.join()){G.universe=syms;openWhaleWS()}
    try{const f=await api("https://fapi.binance.com/fapi/v1/premiumIndex");G.funding={};for(const x of f){G.funding[x.symbol]=+x.lastFundingRate;G.nextFund[x.symbol]=+x.nextFundingTime}
      const fr=syms.map(s=>G.funding[s]).filter(x=>x!=null);log("info",`Funding rates: ${f.length} futures pairs; average across our coins ${(avg(fr)*100).toFixed(4)}%${avg(fr)>3e-4?" (overheated, longs crowded)":avg(fr)<0?" (shorts crowded)":""}`)}
    catch(e){log("err","Funding rate fetch failed: "+e.message)}
    let ok=0;
    await pool(syms,6,async s=>{try{const k=await api(`https://api.binance.com/api/v3/klines?symbol=${s}&interval=${iv}&limit=1000`);if(iv!==G.iv)return;
      const rows=k.map(kRow),old=G.coins[s];if(old&&old.k&&old.k.at(-1)[0]>rows.at(-1)[0])rows.push(old.k.at(-1));
      G.coins[s]={...(old||{}),k:rows,ind:indicators(rows)};G.px[s]=rows.at(-1)[4];runBacktest(s,false);ok++}catch(e){log("err",`${s} candles failed: ${e.message}`)}});
    if(iv!==G.iv)return;
    log("bt",`${ok}/${syms.length} coins loaded and backtested on up to 1000 candles each (${PLANS[G.plan].name} plan).`);
    const cands=syms.filter(s=>{const C=G.coins[s];if(!C?.ind)return false;return Math.abs(scoreOf(factors(s).f,weightsFor(regimeOf(C.ind))))>=.1});
    log("info",`${cands.length} coins show a tilt. Checking order book, ${IV[iv].htf} timeframe and futures data (OI, long/short, taker)…`);
    await pool(cands,4,confirm);
    if(iv!==G.iv)return;
    rescore(true);
  }catch(e){log("err","Scan failed: "+e.message)}
  finally{G.scanning=false;chips()}
}

function rescore(verbose){
  const H=IV[G.iv].H,prev=new Set(G.signals.map(x=>x.s)),list=[],near=[];
  for(const s of G.universe){const C=G.coins[s];if(!C?.ind)continue;
    const reg=regimeOf(C.ind),w=weightsFor(reg),F=factors(s),score=scoreOf(F.f,w);
    let up=0;const R=600;for(const a of mc(C.ind.last,C.ind.vol,score,H,R,reg))if(a[H]>a[0])up++;
    const upP=up/R*100,keys=Object.keys(F.f).filter(k=>Math.abs(F.f[k])>=.1),agree=keys.filter(k=>Math.sign(F.f[k])===Math.sign(score)).length,agreeF=keys.length?agree/keys.length:0;
    const conv=Math.round(100*(.6*Math.min(1,Math.abs(score)/.5)+.4*agreeF));
    let dir=upP>=MODEL_P&&score>=.15?"UP":upP<=100-MODEL_P&&score<=-.15?"DOWN":null,why="",cal=null;
    if(dir&&agreeF<.55){why=`factors disagree (${agree}/${keys.length})`;dir=null}
    else if(dir&&C.htf===undefined){why="higher timeframe not checked yet";dir=null}
    else if(dir&&(dir==="UP"?C.htf<=-.2:C.htf>=.2)){why=`${IV[G.iv].htf} trend disagrees (${sgn(C.htf)})`;dir=null}
    if(C.bt)cal=C.bt.calib(score>=0?1:-1,Math.abs(C.bt.nowTech));
    if(dir&&C.bt){const d=dir==="UP"?1:-1;
      if(Math.sign(C.bt.nowTech)!==d){why="technical score points the other way";dir=null}
      else if(cal.n<MIN_TRADES){why=`backtest too small (${cal.n} trades)`;dir=null}
      else if(cal.wr<G.minAcc){why=`backtest ${cal.wr.toFixed(0)}% < ${G.minAcc}% target`;near.push({s,d:d>0?"UP":"DOWN",wr:cal.wr,n:cal.n});dir=null}}
    else if(dir&&!C.bt){why="no backtest data";dir=null}
    Object.assign(C,{F,w,reg,score,upP,dir,conv,agree,nf:keys.length,cal,acc:cal?cal.wr:null,conf:dir==="DOWN"?100-upP:upP});
    if(verbose&&(dir||Math.abs(score)>=.1||G.universe.length<=40))log(dir?"sig":"dim",`${s} [${reg}]: trend ${sgn(F.f.trend)} · mom ${sgn(F.f.momentum)} · vol ${sgn(F.f.volflow)} · deriv ${sgn(F.f.deriv)} → score ${sgn(score)}, ${upP.toFixed(0)}% up${cal?`, backtest ${cal.wr.toFixed(0)}% (${cal.n})`:""}${dir?"  ✔ SIGNAL "+dir:why?"  ✘ "+why:"  ✘ no clear edge"}`);
    if(dir)list.push({s,dir,acc:cal.wr,n:cal.n,conv});
  }
  list.sort((a,b)=>b.acc-a.acc||b.conv-a.conv);near.sort((a,b)=>b.wr-a.wr);G.near=near.slice(0,6);
  for(const x of list)if(!prev.has(x.s)){if(!verbose)log("sig",`New signal: ${x.s} ${x.dir} (backtest ${x.acc.toFixed(0)}%, conviction ${x.conv})`);addHist(x)}
  for(const s of prev)if(!list.some(x=>x.s===s))log("dim",`${s} signal dropped, edge no longer qualifies`);
  G.signals=list;
  if(verbose)log("info",`Scan complete: ${G.universe.length} coins checked, ${list.length} passed the ${G.minAcc}% accuracy filter`);
  renderList();
  if(!G.sel||!G.coins[G.sel])select(list[0]?list[0].s:G.universe.find(s=>G.coins[s]?.ind)||null,true);else renderAll();
}

/* ---------- live track record ---------- */
let actx=null;
function beep(up){try{actx??=new AudioContext();const o=actx.createOscillator(),g=actx.createGain();o.frequency.value=up?880:330;g.gain.setValueAtTime(.15,actx.currentTime);g.gain.exponentialRampToValueAtTime(.001,actx.currentTime+.4);o.connect(g).connect(actx.destination);o.start();o.stop(actx.currentTime+.4)}catch(e){}}
function addHist(x){
  const open=G.hist.find(h=>h.s===x.s&&h.status==="OPEN");if(open)return;
  const C=G.coins[x.s],P=PLANS[G.plan],d=x.dir==="UP"?1:-1,e=C.k.at(-1)[4],a=C.ind.atr;
  G.hist.unshift({t:Date.now(),s:x.s,dir:x.dir,acc:Math.round(x.acc),conv:x.conv,entry:e,tp:e+d*P.tp*a,sl:e-d*P.sl*a,exp:Date.now()+IV[G.iv].H*IV[G.iv].ms,iv:G.iv,plan:G.plan,status:"OPEN"});
  G.hist=G.hist.slice(0,150);store.set("hist",G.hist);renderHist();
  if(G.alerts){beep(x.dir==="UP");try{if(Notification.permission==="granted")new Notification(`${x.s} ${x.dir}`,{body:`Backtest ${Math.round(x.acc)}% · conviction ${x.conv} · ${G.iv}`})}catch(e){}}
}
function trackOutcomes(){
  let ch=false;const now=Date.now();
  for(const h of G.hist){if(h.status!=="OPEN")continue;const p=G.px[h.s];if(!p)continue;const up=h.dir==="UP";
    if(up?p>=h.tp:p<=h.tp){h.status="WIN";h.exitP=p;h.exitT=now}else if(up?p<=h.sl:p>=h.sl){h.status="LOSS";h.exitP=p;h.exitT=now}
    else if(now>h.exp){h.status=(up?p>h.entry:p<h.entry)?"EXP WIN":"EXP LOSS";h.exitP=p;h.exitT=now}
    if(h.status!=="OPEN"){ch=true;log(h.status.includes("WIN")?"sig":"err",`Result: ${h.s} ${h.dir} → ${h.status} at ${fmtP(p)} (${pct((p/h.entry-1)*100*(up?1:-1))})`)}}
  if(ch){store.set("hist",G.hist);renderHist();chips()}
}
function liveStats(){const cl=G.hist.filter(h=>h.status!=="OPEN"),w=cl.filter(h=>h.status.includes("WIN")).length;return{cl:cl.length,w,open:G.hist.length-cl.length,wr:cl.length?w/cl.length*100:null}}
function renderHist(){
  $("hist").innerHTML=G.hist.length?G.hist.map(h=>{const now=h.exitP??G.px[h.s],r=now?(now/h.entry-1)*100*(h.dir==="UP"?1:-1):null,cls=h.status==="OPEN"?"m":h.status.includes("WIN")?"u":"d";
    return`<tr><td>${new Date(h.t).toLocaleString("en-GB",{day:"2-digit",month:"short",hour:"2-digit",minute:"2-digit"})}</td><td>${h.s.replace("USDT","")} <span class="m">${h.iv}</span></td><td class="${h.dir==="UP"?"u":"d"}">${h.dir} ${h.acc}%</td><td class="v">${fmtP(h.entry)}</td><td class="v">${fmtP(h.tp)}</td><td class="v">${fmtP(h.sl)}</td><td class="v">${now?fmtP(now):"–"}</td><td class="v ${r==null?"":r>=0?"u":"d"}">${r==null?"–":pct(r)}</td><td class="${cls}">${h.status}</td></tr>`}).join("")
    :`<tr><td colspan="9" class="m">No signals recorded yet.</td></tr>`;
  const L=liveStats();
  $("histSum").innerHTML=L.cl?`Live accuracy: <b>${L.w} of ${L.cl} closed signals won (${L.wr.toFixed(0)}%)</b>. ${L.open} still open. This is the honest scorecard: real signals, real prices, no hindsight.`:`Live accuracy appears here once signals close at their target, stop or expiry. ${L.open?L.open+" signal(s) open now.":""}`;
}
$("clearHist").onclick=()=>{G.hist=[];store.set("hist",[]);renderHist()};
$("csv").onclick=()=>{const rows=[["time","coin","timeframe","plan","direction","backtest_acc","entry","target","stop","status","exit"]].concat(G.hist.map(h=>[new Date(h.t).toISOString(),h.s,h.iv,h.plan,h.dir,h.acc,h.entry,h.tp,h.sl,h.status,h.exitP??""]));
  const blob=new Blob([rows.map(r=>r.join(",")).join("\n")],{type:"text/csv"}),a=document.createElement("a");a.href=URL.createObjectURL(blob);a.download="signal-history.csv";a.click();setTimeout(()=>URL.revokeObjectURL(a.href),1000)};

/* ---------- UI ---------- */
function renderList(){
  const el=$("coins"),sig=new Map(G.signals.map(x=>[x.s,x]));
  let rows=G.universe.filter(s=>G.coins[s]?.ind).map(s=>{const C=G.coins[s];return{s,C,sg:sig.get(s),rate:C.cal?C.cal.wr:null,side:C.score>=0?"↑":"↓"}});
  rows.sort((a,b)=>(!!b.sg-!!a.sg)||((b.sg?.acc??b.rate??0)-(a.sg?.acc??a.rate??0)));
  if(G.filter==="sig")rows=rows.filter(r=>r.sg);if(G.qs)rows=rows.filter(r=>r.s.includes(G.qs));
  $("listTitle").textContent=`Coins · ${G.signals.length} signal${G.signals.length===1?"":"s"}`;
  if(!rows.length)el.innerHTML=`<div class="empty">${G.universe.length?(G.filter==="sig"?`No coin is above ${G.minAcc}% right now. The engine keeps scanning.`:"No coin matches your search."):"Loading coins…"}</div>`;
  else el.innerHTML=rows.map(r=>{const t=G.tick[r.s]||{chg:0},cl=r.sg?r.sg.dir:"NONE";
    return`<button class="coin ${cl}" data-s="${r.s}" aria-current="${r.s===G.sel}"><span class="s">${r.s.replace("USDT","")}</span><span class="dd">${r.sg?r.sg.dir:"—"}<small>${r.sg?r.sg.acc.toFixed(0)+"% acc":r.rate!=null?r.rate.toFixed(0)+"% "+r.side:"no data"}</small></span><span class="c">${r.sg?r.sg.n+" tested":r.C.reg||""} · 24h ${t.chg>0?"+":""}${t.chg.toFixed(1)}%</span></button>`}).join("");
  $("scaninfo").textContent=`All ${G.universe.length} scanned coins stay listed. A coin gets an UP or DOWN signal only when its backtest win rate is ${G.minAcc}%+ (${MIN_TRADES}+ trades, ${PLANS[G.plan].name} plan), the live model agrees, and the ${IV[G.iv].htf} trend does not disagree. Others show their rate with an arrow.`;
  $("near").innerHTML="";
}
$("coins").addEventListener("click",e=>{const b=e.target.closest(".coin");if(b){G.userSel=true;select(b.dataset.s)}});
$("search").oninput=e=>{G.qs=e.target.value.trim().toUpperCase();renderList()};
$("lfilter").addEventListener("click",e=>{const b=e.target.closest("button");if(!b)return;G.filter=b.dataset.v;for(const x of $("lfilter").children)x.setAttribute("aria-pressed",x===b);renderList()});
function renderCall(){
  const C=G.coins[G.sel];$("sim").disabled=!C||A.running;
  if(!G.sel||!C){$("symName").textContent="–";$("symSub").textContent="Binance spot";$("livePx").textContent="";$("dir").className="dir NONE";$("dir").textContent=G.universe.length?"No qualified signal":"Scanning…";$("conf").innerHTML="";return}
  $("symName").textContent=G.sel.replace("USDT","")+"/USDT";$("symSub").textContent=`Binance · ${G.iv} · ${IV[G.iv].label} · ${C.reg||""} regime`;
  $("dir").className="dir "+(C.dir||"NONE");$("dir").textContent=C.dir||"No edge";
  $("conf").innerHTML=C.acc!=null?`${C.acc.toFixed(0)}%<small>backtest win rate · ${C.cal.n} trades · conviction ${C.conv}</small>`:`${C.upP.toFixed(0)}%<small>model chance up</small>`;
  updateLive();
}
function updateLive(){const C=G.coins[G.sel];if(!C)return;const p=C.k.at(-1)[4],t=G.tick[G.sel];let s=fmtP(p);if(t)s+=`  ·  24h ${pct(t.chg)}`;const fr=G.funding[G.sel];if(fr!=null){const nf=G.nextFund[G.sel],m=nf?Math.max(0,Math.round((nf-Date.now())/60000)):null;s+=`  ·  funding ${(fr*100).toFixed(4)}%${m!=null?` in ${Math.floor(m/60)}h ${m%60}m`:""}`}$("livePx").textContent=s}
function risk(C){
  const I=C.ind,ppy=IV[G.iv].ppy,annVol=I.vol*Math.sqrt(ppy)*100,H=IV[G.iv].H;
  const sims=mc(I.last,I.vol,C.score||0,H,2000,C.reg).map(a=>a[H]/a[0]-1).sort((a,b)=>a-b);
  const var95=-q(sims,.05)*100,tail=sims.slice(0,Math.max(1,Math.floor(sims.length*.05))),cvar=-avg(tail)*100,sharpe=I.mean/I.vol*Math.sqrt(ppy);
  let beta=null,corr=null;const B=G.coins.BTCUSDT;
  if(B?.ind&&G.sel!=="BTCUSDT"){const bm=new Map();B.k.forEach((r,i)=>{if(i)bm.set(r[0],Math.log(r[4]/B.k[i-1][4]))});const xs=[],ys=[];C.k.forEach((r,i)=>{if(i&&bm.has(r[0])){ys.push(Math.log(r[4]/C.k[i-1][4]));xs.push(bm.get(r[0]))}});
    const X=xs.slice(-200),Y=ys.slice(-200);if(X.length>20){const mx=avg(X),my=avg(Y);let cv=0,vx=0,vy=0;X.forEach((x,i)=>{cv+=(x-mx)*(Y[i]-my);vx+=(x-mx)**2;vy+=(Y[i]-my)**2});beta=cv/vx;corr=cv/Math.sqrt(vx*vy)}}
  const grade=annVol<50?"A (low)":annVol<80?"B (moderate)":annVol<120?"C (high)":"D (very high)";
  return{annVol,var95,cvar,sharpe,beta,corr,grade,mdd:I.mdd*100,sims};
}
function plan(C,R){
  const I=C.ind,P=PLANS[G.plan],dir=C.dir||(C.score>=0?"UP":"DOWN"),s=dir==="UP"?1:-1,entry=C.k.at(-1)[4],stop=entry-s*P.sl*I.atr,t1=entry+s*P.tp*I.atr;
  const t2=entry*(1+(dir==="UP"?q(R.sims,.8):q(R.sims,.2)));return{dir,entry,stop,t1,t2,rr:P.tp/P.sl};
}
const kv=(rows)=>`<dl class="kv">${rows.map(([a,b,c])=>`<div><dt>${a}</dt><dd class="${c||""}">${b}</dd></div>`).join("")}</dl>`;
function renderReport(){
  const el=$("t-report"),C=G.coins[G.sel];if(!C?.F){el.innerHTML=`<div class="empty">Select a qualified coin to see its full research report.</div>`;return}
  const R=risk(C),P=plan(C,R),F=C.F,w=C.w;C._plan=P;const t=G.tick[G.sel]||{},PL=PLANS[G.plan];
  const be=PL.sl/(PL.tp+PL.sl)*100;
  const fr=Object.keys(FACT).map(k=>{const v=F.f[k],col=v>=0?"var(--up)":"var(--down)",l=v>=0?50:50+v*50,wd=Math.abs(v)*50;
    return`<tr><td>${FACT[k][0]}<div class="m" style="font-size:12px">${FACT[k][1]}</div></td><td><div class="bar"><i style="left:${l}%;width:${wd}%;background:${col}"></i></div></td><td class="v">${sgn(v)}</td><td class="w">weight ${(w[k]*100).toFixed(0)}%</td><td class="v">${sgn(v*w[k])}</td></tr>`}).join("");
  el.innerHTML=
   kv([["Call",C.dir||"HOLD",C.dir==="UP"?"u":C.dir==="DOWN"?"d":""],["Backtest win rate",C.acc!=null?C.acc.toFixed(0)+"% ("+C.cal.n+")":"–"],["Conviction",`${C.conv}/100`],["Factors aligned",`${C.agree}/${C.nf}`],["Market regime",C.reg],["Risk grade",R.grade]])+
   `<div class="sec"><h2>Patterns on the last closed candle</h2></div><div class="pat">${C.pat&&C.pat.list.length?C.pat.list.map(x=>`<span class="${x.dir>0?"u":x.dir<0?"d":"m"}">${x.dir>0?"▲":x.dir<0?"▼":"•"} ${x.name}</span>`).join(""):`<span class="m">No pattern right now</span>`}</div>`+
   `<div class="callout">With the <b>${PL.name}</b> plan (TP ${PL.tp} ATR / SL ${PL.sl} ATR), the break-even win rate is <b>${be.toFixed(0)}%</b>. A win rate above that is what makes the plan profitable, not the win rate alone.</div>`+
   `<div class="sec"><h2>Multi-factor model (weights adapt to the regime)</h2></div><div class="scroll"><table><tbody>${fr}<tr><td><b>Final score</b></td><td></td><td></td><td></td><td class="v"><b class="${C.score>=0?"u":"d"}">${sgn(C.score)}</b></td></tr></tbody></table></div>`+
   `<div class="sec"><h2>Risk metrics</h2></div>`+
   kv([["Annualized volatility",R.annVol.toFixed(0)+"%"],[`VaR 95% (${IV[G.iv].label})`,"−"+R.var95.toFixed(2)+"%","d"],["CVaR 95% (expected shortfall)","−"+R.cvar.toFixed(2)+"%","d"],["Max drawdown (window)",pct(R.mdd)],["Sharpe (annualized)",R.sharpe.toFixed(2)],["Beta vs BTC",R.beta==null?"–":R.beta.toFixed(2)],["Correlation vs BTC",R.corr==null?"–":R.corr.toFixed(2)],["ATR (14)",fmtP(C.ind.atr)],["Spread",C.book?C.book.spread.toFixed(1)+" bps":"–"],["24h volume",t.qv?money(t.qv):"–"],["24h range",t.hi?fmtP(t.lo)+" – "+fmtP(t.hi):"–"],["Open interest",C.deriv?.oiVal?money(C.deriv.oiVal):"–"]])+
   `<div class="sec"><h2>Trade plan (${P.dir}, ${PL.name})</h2></div>`+
   kv([["Entry (now)",fmtP(P.entry)],[`Stop (${PL.sl} ATR)`,`${fmtP(P.stop)} (${pct((P.stop/P.entry-1)*100)})`,"d"],[`Target (${PL.tp} ATR)`,`${fmtP(P.t1)} (${pct((P.t1/P.entry-1)*100)})`,"u"],["Stretch target (sim 80%)",`${fmtP(P.t2)} (${pct((P.t2/P.entry-1)*100)})`,"u"],["Risk : reward",`1 : ${P.rr.toFixed(2)}`],["Expected value / trade",C.cal?`${(C.cal.wr/100*PL.tp/PL.sl-(1-C.cal.wr/100)).toFixed(2)} R`:"–",C.cal&&(C.cal.wr/100*PL.tp/PL.sl-(1-C.cal.wr/100))>0?"u":"d"]])+
   `<div class="calc"><div><label for="cap">Capital ($)</label><input id="cap" type="number" min="1" step="any" value="${G.cap}"></div><div><label for="rk">Risk per trade (%)</label><input id="rk" type="number" min="0.1" max="10" step="0.1" value="${G.risk}"></div><div class="calcout" id="calcout"></div></div>`;
  const calc=()=>{const cap=+$("cap").value||0,rk=+$("rk").value||0;G.cap=cap;G.risk=rk;store.set("cap",cap);store.set("risk",rk);const loss=cap*rk/100,qty=loss/Math.abs(P.entry-P.stop),nt=qty*P.entry;
    $("calcout").innerHTML=`Loss if stopped: <b>$${loss.toFixed(2)}</b> · Quantity <b>${qty<1?qty.toPrecision(4):qty.toFixed(3)}</b> · Position <b>$${nt.toFixed(2)}</b>${nt>cap?` <span class="d">(exceeds capital: ${(nt/cap).toFixed(1)}x leverage)</span>`:""}`};
  $("cap").oninput=calc;$("rk").oninput=calc;calc();
}
function renderBT(){
  const el=$("t-bt"),C=G.coins[G.sel];if(!C?.bt){el.innerHTML=`<div class="empty">Select a coin to see how this strategy performed on its own history.</div>`;return}
  const B=C.bt,PL=PLANS[G.plan],row=(n,s)=>`<tr><td>${n}</td><td class="v">${s.n}</td><td class="v ${s.wr>=G.minAcc?"u":""}">${s.wr.toFixed(1)}%</td><td class="v">${s.tp}/${s.sl}/${s.exp}</td><td class="v ${s.avgR>=0?"u":"d"}">${s.avgR.toFixed(2)} R</td><td class="v">${isFinite(s.pf)?s.pf.toFixed(2):"∞"}</td></tr>`;
  const span=B.span[0]?`${new Date(B.span[0]).toLocaleDateString("en-GB",{day:"2-digit",month:"short"})} – ${new Date(B.span[1]).toLocaleDateString("en-GB",{day:"2-digit",month:"short"})}`:"";
  el.innerHTML=`<div class="callout">Walk-forward test on <b>${C.k.length} ${G.iv} candles</b> (${span}). At each candle the technical model only saw the past; a trade opened when its score passed 0.25, then ran to <b>target ${PL.tp} ATR</b>, <b>stop ${PL.sl} ATR</b> or expiry after ${IV[G.iv].H} candles. Trades never overlap. If a candle touched both target and stop, it counts as a loss.</div>`+
   `<canvas class="eq" id="eq" aria-label="Equity curve in R"></canvas>`+
   `<div class="scroll"><table><thead><tr><th>Side</th><th class="v">Trades</th><th class="v">Win rate</th><th class="v">TP/SL/Exp</th><th class="v">Avg</th><th class="v">Profit factor</th></tr></thead><tbody>${row("All",B.all)}${row("Longs",B.L)}${row("Shorts",B.S)}${C.cal?row(`This setup (${C.cal.bucket?"similar strength":"same side"})`,C.cal):""}</tbody></table></div>`+
   `<p class="small">Futures, whale, order book, CPI and sentiment have no free history, so the backtest uses the four technical factors. The live signal adds the rest on top.</p>`;
  const cv2=$("eq"),W=cv2.clientWidth,H=cv2.clientHeight,dpr=devicePixelRatio||1;cv2.width=W*dpr;cv2.height=H*dpr;const g=cv2.getContext("2d");g.setTransform(dpr,0,0,dpr,0,0);
  let eq=0;const pts=[0,...B.trades.map(t=>eq+=t.r)],mn=Math.min(...pts),mx=Math.max(...pts),Y=v=>8+(1-(v-mn)/((mx-mn)||1))*(H-16),X=i=>10+i/(pts.length-1||1)*(W-20);
  g.strokeStyle="rgba(142,164,196,.3)";g.setLineDash([3,3]);g.beginPath();g.moveTo(10,Y(0));g.lineTo(W-10,Y(0));g.stroke();g.setLineDash([]);
  g.strokeStyle=pts.at(-1)>=0?"#2ee59d":"#ff6b7a";g.lineWidth=2;g.beginPath();pts.forEach((v,i)=>i?g.lineTo(X(i),Y(v)):g.moveTo(X(i),Y(v)));g.stroke();
  g.fillStyle="#8ea4c4";g.font="12px Inter";g.fillText(`Equity ${pts.at(-1)>=0?"+":""}${pts.at(-1).toFixed(1)} R over ${B.trades.length} trades`,14,18);
}
function renderInd(){
  const C=G.coins[G.sel];if(!C?.F){$("ind").innerHTML="";return}
  const I=C.ind,X=C.F.x,D=C.deriv||{};
  const g=(name,rows)=>`<tr><td class="g" colspan="2">${name}</td></tr>`+rows.map(([a,b,c])=>`<tr><td>${a}</td><td class="v ${c||""}">${b}</td></tr>`).join("");
  const cl=v=>v>0?"u":v<0?"d":"";
  $("ind").innerHTML=
   g("Trend",[["EMA 20",fmtP(I.e20),cl(I.last-I.e20)],["EMA 50",fmtP(I.e50),cl(I.last-I.e50)],["EMA 200",fmtP(I.e200),cl(I.last-I.e200)],["ADX (14)",I.adx.toFixed(1)+(I.adx>=25?" strong trend":" weak trend")],["+DI / −DI",I.pdi.toFixed(1)+" / "+I.ndi.toFixed(1),cl(I.pdi-I.ndi)]])+
   g("Momentum",[["RSI (14)",I.rsi.toFixed(1),I.rsi>70?"d":I.rsi<30?"u":""],["MACD histogram",I.hist.toPrecision(3),cl(I.hist)],["ROC 10 (vol-adjusted)",I.roc.toFixed(2),cl(I.roc)],["Bollinger z-score",I.z.toFixed(2)],["Bollinger width percentile",I.bwPct.toFixed(0)+"%"]])+
   g("Volume",[["Volume delta (20 candles)",pct(I.delta*100,1),cl(I.delta)],["CVD slope",I.cvdSlope.toFixed(3),cl(I.cvdSlope)],["OBV slope",I.obvSlope.toFixed(3),cl(I.obvSlope)],["VWAP",fmtP(I.vw),cl(I.last-I.vw)],["Volume spike (3 vs 20)","×"+I.vr.toFixed(2)],["Relative volume (5 vs 100)","×"+I.rv.toFixed(2)]])+
   g("Patterns",C.pat&&C.pat.list.length?C.pat.list.map(x=>[x.name+` (${x.kind})`,x.dir>0?"bullish":x.dir<0?"bearish":"neutral",x.dir>0?"u":x.dir<0?"d":""]):[["Detected","none on the last closed candle"]])+
   g("Futures / funding",X.hasFut?[["Funding rate",(X.fr*100).toFixed(4)+"%",cl(-X.fr)],["Open interest change",D.oiChg==null?"–":pct(D.oiChg*100),cl(D.oiChg)],["Open interest value",D.oiVal?money(D.oiVal):"–"],["Long/short accounts",D.ls?.toFixed(2)??"–"],["Taker buy/sell ratio",D.taker?.toFixed(3)??"–",cl((D.taker||1)-1)],["Liquidations 15m",`longs ${money(X.lq.lo)} / shorts ${money(X.lq.sh)}`]]:[["Futures","No Binance futures market for this coin"]])+
   g("Flow & macro",[["Whale buy / sell (15m)",X.w.n?`${money(X.w.b)} / ${money(X.w.se)}`:"none yet",cl(X.w.b-X.w.se)],["Order book ±1%",C.book?`${money(C.book.b)} bid / ${money(C.book.a)} ask`:"–",C.book?cl(C.book.b-C.book.a):""],["24-candle return vs BTC",G.coins.BTCUSDT?.ind?pct((I.ret24-G.coins.BTCUSDT.ind.ret24)*100):"–"],["US CPI",G.cpi?G.cpi.latest.yoy.toFixed(2)+"% YoY":"n/a"],["Fear & Greed",G.fg?`${G.fg.v} ${G.fg.c} (7d ${G.fg.w.toFixed(0)})`:"n/a"]]);
}
function renderAll(){renderCall();const ae=document.activeElement;if(G.tab==="report"&&!(ae&&(ae.id==="cap"||ae.id==="rk")))renderReport();if(G.tab==="bt")renderBT();if(G.tab==="ind")renderInd();dirty=true}
$("tabs").addEventListener("click",e=>{const b=e.target.closest("button");if(!b)return;G.tab=b.dataset.t;for(const x of $("tabs").children)x.setAttribute("aria-selected",x===b);for(const t of ["report","bt","ind","hist"])$("t-"+t).hidden=t!==G.tab;if(G.tab==="hist")renderHist();else renderAll()});
function chips(){
  const n15=G.universe.reduce((t,s)=>t+flowOf(G.whales[s]).length,0),cut=Date.now()-1800000;G.onchain=G.onchain.filter(x=>x.t>cut);
  let lo=0,sh=0;for(const s in G.liq)for(const x of flowOf(G.liq[s]))x.side==="long"?lo+=x.usd:sh+=x.usd;
  const left=Math.max(0,Math.round((G.nextScan-Date.now())/1000)),L=liveStats();
  $("chips").innerHTML=[
    `<span class="chip">CPI <b>${G.cpi?G.cpi.latest.yoy.toFixed(1)+"%":"…"}</b>${G.cpi?" "+monthName(G.cpi.latest.date):""}</span>`,
    `<span class="chip">Fear&amp;Greed <b>${G.fg?G.fg.v:"…"}</b></span>`,
    `<span class="chip"><span class="dot ${G.wsOn?"on":""}"></span>Whales 15m <b>${n15}</b></span>`,
    `<span class="chip"><span class="dot ${G.liqOn?"on":""}"></span>Liq 15m <b class="d">L ${money(lo)}</b> / <b class="u">S ${money(sh)}</b></span>`,
    `<span class="chip"><span class="dot ${G.chainOn?"on":""}"></span>BTC ${ONCHAIN_BTC}+ <b>${G.onchain.length}</b></span>`,
    `<span class="chip">Live accuracy <b>${L.wr==null?"–":L.wr.toFixed(0)+"%"}</b> ${L.cl?`(${L.w}/${L.cl})`:""}</span>`,
    `<span class="chip">Scan <b>${G.scanning?"running…":G.auto?left+"s":"off"}</b></span>`].join("");
}

/* ---------- controls ---------- */
$("ivs").innerHTML=Object.keys(IV).map(k=>`<button data-iv="${k}" aria-pressed="${k===G.iv}">${k}</button>`).join("");
function fullReset(msg){log("info",msg);G.coins={};G.signals=[];G.near=[];G.sel=null;A.paths=[];A.running=false;$("result").hidden=true;renderList();renderAll();openKline();openMark();G.scanning=false;scan(true)}
$("ivs").addEventListener("click",e=>{const b=e.target.closest("button");if(!b||b.dataset.iv===G.iv)return;G.iv=b.dataset.iv;store.set("iv",G.iv);
  for(const x of $("ivs").children)x.setAttribute("aria-pressed",x.dataset.iv===G.iv);fullReset(`Timeframe set to ${G.iv} (forecasting the ${IV[G.iv].label}). Rescanning…`)});
$("topn").value=G.topN;$("minacc").value=G.minAcc;$("plan").value=G.plan;
$("topn").onchange=e=>{G.topN=+e.target.value;store.set("topn",G.topN);log("info",`Now scanning the top ${G.topN} coins`);G.scanning=false;scan(true)};
$("minacc").onchange=e=>{G.minAcc=+e.target.value;store.set("minacc2",G.minAcc);log("info",`Accuracy target set to ${G.minAcc}%.${G.minAcc>=85?" Expect very few or no signals at this level; that is the filter working.":""}`);rescore(false)};
$("plan").onchange=e=>{G.plan=e.target.value;store.set("plan",G.plan);log("bt",`Plan set to ${PLANS[G.plan].name}. Re-running every backtest…`);for(const s of G.universe)runBacktest(s,false);rescore(true)};
$("auto").setAttribute("aria-pressed",G.auto);
$("auto").onclick=()=>{G.auto=!G.auto;store.set("auto",G.auto);$("auto").setAttribute("aria-pressed",G.auto);G.nextScan=Date.now()+IV[G.iv].scan;log("info",G.auto?"Auto-scan ON":"Auto-scan OFF: scans run only when you press Scan now");chips()};
$("scanNow").onclick=()=>scan(true);
$("alerts").onclick=async()=>{G.alerts=!G.alerts;$("alerts").setAttribute("aria-pressed",G.alerts);
  if(G.alerts){beep(true);try{if(Notification.permission==="default")await Notification.requestPermission()}catch(e){}log("info","Alerts ON: sound and desktop notification for every new signal")}else log("info","Alerts OFF")};

/* ---------- websockets ---------- */
let wws=null;
function openWhaleWS(){
  if(wws){wws.onclose=null;wws.close()}if(!G.universe.length)return;
  wws=new WebSocket(`${WSHOST}/stream?streams=${G.universe.map(s=>s.toLowerCase()+"@aggTrade").join("/")}`);
  wws.onopen=()=>{G.wsOn=true;wsFails=0;log("whale",`Whale tracker live: watching every large spot trade on ${G.universe.length} coins`);chips()};
  wws.onmessage=e=>{const m=JSON.parse(e.data).data;if(!m)return;const p=+m.p,usd=p*+m.q,s=m.s,thr=G.thr[s]||1e5;G.px[s]=p;if(usd<thr)return;
    const side=m.m?"sell":"buy";(G.whales[s]||=[]).push({t:Date.now(),usd,side});
    if(usd>=thr*3)tlog("whale","whale",`Whale ${side==="buy"?"BUY ":"SELL"} ${s.replace("USDT","")} ${money(usd)} @ ${fmtP(p)}`)};
  wws.onclose=()=>{G.wsOn=false;chips();if(++wsFails>=2&&WSHOST.includes("stream.binance.com")){WSHOST="wss://data-stream.binance.vision";log("err","Binance stream unreachable, switching to mirror (data-stream.binance.vision)")}else log("err","Whale stream closed, reconnecting in 4s…");setTimeout(openWhaleWS,4000)};
}
function openLiq(){
  let ws;try{ws=new WebSocket("wss://fstream.binance.com/ws/!forceOrder@arr")}catch(e){return}
  ws.onopen=()=>{G.liqOn=true;log("liq","Liquidation tracker live: watching every Binance futures liquidation");chips()};
  ws.onmessage=e=>{const o=JSON.parse(e.data).o;if(!o)return;const usd=+o.q*+o.ap,side=o.S==="SELL"?"long":"short";(G.liq[o.s]||=[]).push({t:Date.now(),usd,side});
    if(usd>=50000)tlog("liq","liq",`Liquidation: ${o.s.replace("USDT","")} ${side==="long"?"LONG":"SHORT"} ${money(usd)} @ ${fmtP(+o.ap)}`,700)};
  ws.onclose=()=>{G.liqOn=false;chips();setTimeout(openLiq,6000)};
}
let kws=null;
function openKline(){
  if(kws){kws.onclose=null;kws.close();kws=null}if(!G.sel)return;const s=G.sel,iv=G.iv;
  kws=new WebSocket(`${WSHOST}/ws/${s.toLowerCase()}@kline_${iv}`);
  kws.onopen=()=>log("info",`Live chart connected: ${s} ${iv}`);
  kws.onmessage=e=>{const k=JSON.parse(e.data).k;const C=G.coins[s];if(!k||!C||s!==G.sel)return;const row=[k.t,+k.o,+k.h,+k.l,+k.c,+k.v,+k.q,+k.V];G.px[s]=+k.c;
    const last=C.k.at(-1);if(last&&last[0]===k.t)C.k[C.k.length-1]=row;else if(!last||k.t>last[0]){C.k.push(row);if(C.k.length>1200)C.k.shift();C.ind=indicators(C.k)}dirty=true;liveDirty=true};
  kws.onclose=()=>{setTimeout(()=>{if(G.sel===s&&G.iv===iv)openKline()},3000)};
}
let mws=null;
function openMark(){
  if(mws){mws.onclose=null;mws.close();mws=null}if(!G.sel||G.funding[G.sel]==null)return;const s=G.sel;
  mws=new WebSocket(`wss://fstream.binance.com/ws/${s.toLowerCase()}@markPrice@1s`);
  mws.onmessage=e=>{const m=JSON.parse(e.data);if(m.r!=null){G.funding[s]=+m.r;G.nextFund[s]=+m.T;liveDirty=true}};
  mws.onclose=()=>{setTimeout(()=>{if(G.sel===s)openMark()},4000)};
}
function openChain(){
  let ws;try{ws=new WebSocket("wss://ws.blockchain.info/inv")}catch(e){return}
  ws.onopen=()=>{ws.send(JSON.stringify({op:"unconfirmed_sub"}));G.chainOn=true;log("whale",`Bitcoin blockchain live: watching wallet transfers of ${ONCHAIN_BTC}+ BTC`);chips()};
  ws.onmessage=e=>{const m=JSON.parse(e.data);if(m.op!=="utx")return;const btc=m.x.out.reduce((a,o)=>a+(o.value||0),0)/1e8;if(btc<ONCHAIN_BTC)return;
    G.onchain.push({t:Date.now(),btc});tlog("whale","chain",`On-chain transfer: ${btc.toFixed(1)} BTC (tx ${String(m.x.hash).slice(0,10)}…)`)};
  ws.onclose=()=>{G.chainOn=false;chips();setTimeout(openChain,6000)};
}

/* ---------- selection + 20-run simulation (button only) ---------- */
const A={paths:[],i:0,t0:0,running:false,stats:null,sym:null};
function select(s,auto){
  if(s===G.sel&&!auto)return;const was=G.sel;G.sel=s;
  if(s&&s!==was){const C=G.coins[s];log("sig",`${auto?"Top signal":"Selected"}: ${s} ${C?.dir||""}${C?.acc!=null?` (backtest ${C.acc.toFixed(0)}%, conviction ${C.conv})`:""}`)}
  for(const b of $("coins").children)if(b.dataset)b.setAttribute("aria-current",b.dataset.s===s);
  if(s!==was){A.paths=[];A.running=false;A.stats=null;$("result").hidden=true;$("runs").textContent="Press to run the market 20 times";openKline();openMark();if(s&&G.coins[s]&&!G.coins[s].book)confirm(s).then(()=>rescore(false))}
  renderAll();
}
$("sim").onclick=()=>{
  const C=G.coins[G.sel];if(!C||A.running)return;const H=IV[G.iv].H,last=C.k.at(-1)[4],sc=C.score||0;
  A.paths=mc(last,C.ind.vol,sc,H,20,C.reg);A.i=0;A.t0=performance.now();A.running=true;A.sym=G.sel;
  const big=mc(last,C.ind.vol,sc,H,1000,C.reg).map(a=>a[H]).sort((a,b)=>a-b);
  A.stats={up:big.filter(x=>x>last).length/10,med:q(big,.5),p20:q(big,.2),p80:q(big,.8),last};
  $("sim").disabled=true;$("sim").textContent="Simulating…";
  log("info",`${G.sel}: running the market 20 times over the ${IV[G.iv].label} (score ${sgn(sc)}, ${C.reg} regime)…`);
};
function finishSim(){
  A.running=false;const up=A.paths.filter(p=>p.at(-1)>p[0]).length,S=A.stats,isUp=S.up>=50;
  log("sig",`${A.sym}: 20 runs done → ${up} up, ${20-up} down · 1000-run check: ${S.up.toFixed(0)}% up`);
  $("sim").disabled=false;$("sim").textContent="↻ Simulate again";$("runs").innerHTML=`<b>20/20</b> runs · ${up} up · ${20-up} down`;
  const R=$("result");R.hidden=false;
  R.innerHTML=[["20 runs",`${up} up / ${20-up} down`],["1000 runs",`${S.up.toFixed(0)}% up`],["Median target",`${fmtP(S.med)} (${pct((S.med/S.last-1)*100)})`],
    [isUp?"Bad case (20th pct)":"Bad case (80th pct)",`${fmtP(isUp?S.p20:S.p80)} (${pct(((isUp?S.p20:S.p80)/S.last-1)*100)})`]].map(([a,b])=>`<div><span>${a}</span><b>${b}</b></div>`).join("");
}

/* ---------- chart ---------- */
const RUN_MS=matchMedia("(prefers-reduced-motion: reduce)").matches?0:420;
const cv=$("cv"),fig=cv.parentElement;let dirty=true,liveDirty=true,mouse=null;new ResizeObserver(()=>{dirty=true}).observe(fig);
cv.addEventListener("mousemove",e=>{const r=cv.getBoundingClientRect();mouse={x:e.clientX-r.left,y:e.clientY-r.top};dirty=true});
cv.addEventListener("mouseleave",()=>{mouse=null;dirty=true});
const tfmt=t=>{const d=new Date(t);return["1h","4h"].includes(G.iv)?d.toLocaleString("en-GB",{day:"2-digit",month:"short",hour:"2-digit",minute:"2-digit"}):d.toLocaleTimeString("en-GB",{hour:"2-digit",minute:"2-digit"})};
function frame(now){
  requestAnimationFrame(frame);
  if(A.running){const cur=RUN_MS?Math.floor((now-A.t0)/RUN_MS):20;if(cur>=20){A.i=20;finishSim()}else A.i=cur;dirty=true}
  if(liveDirty){liveDirty=false;updateLive()}
  if(!dirty)return;dirty=false;
  const C=G.coins[G.sel],W=fig.clientWidth,Hh=fig.clientHeight,dpr=devicePixelRatio||1;
  if(cv.width!==Math.round(W*dpr)||cv.height!==Math.round(Hh*dpr)){cv.width=Math.round(W*dpr);cv.height=Math.round(Hh*dpr)}
  const c=cv.getContext("2d");c.setTransform(dpr,0,0,dpr,0,0);c.clearRect(0,0,W,Hh);
  if(!C||!C.k){c.fillStyle="#8ea4c4";c.font="15px Inter,sans-serif";c.textAlign="center";c.fillText(G.universe.length?"Waiting for a qualified signal…":"Loading market data…",W/2,Hh/2);return}
  const showP=A.sym===G.sel&&A.paths.length?A.paths:[],done=A.running?A.i:showP.length,prog=A.running&&RUN_MS?((now-A.t0)%RUN_MS)/RUN_MS:1;
  if(A.running){const upD=showP.slice(0,done).filter(p=>p.at(-1)>p[0]).length;$("runs").innerHTML=`Run <b>${Math.min(done+1,20)}/20</b> · ${upD} up · ${done-upD} down`}
  const narrow=W<560,N=narrow?50:90,all=C.k.slice(-400),off=Math.max(0,all.length-N),ks=all.slice(off),Hs=IV[G.iv].H;
  const closes=all.map(r=>r[4]),E20=ema(closes,20).slice(off),E50=ema(closes,50).slice(off),VW=vwapArr(all,Math.min(all.length,96)).slice(off),CVD=cvdArr(all).slice(off);
  const L=8,R=narrow?62:80,T=14,B=22,pw=W-L-R,ph=Hh-T-B,pph=ph*.74,gap=10,vTop=T+pph+gap,vH=ph-pph-gap;
  const cw=pw*(narrow?.64:.74),fw=pw-cw,step=cw/ks.length;
  let lo=Infinity,hi=-Infinity;ks.forEach((r,i)=>{lo=Math.min(lo,r[3],E20[i],E50[i]);hi=Math.max(hi,r[2],E20[i],E50[i])});for(const p of showP)for(const v of p){lo=Math.min(lo,v);hi=Math.max(hi,v)}
  const pad=(hi-lo)*.06||hi*.01;lo-=pad;hi+=pad;const Y=v=>T+(1-(v-lo)/(hi-lo))*pph,X=i=>L+i*step+step/2;
  c.font="11px Inter,sans-serif";c.textBaseline="middle";c.textAlign="left";
  for(let i=0;i<=4;i++){const v=lo+(hi-lo)*i/4,y=Y(v);c.strokeStyle="rgba(94,162,255,.08)";c.lineWidth=1;c.beginPath();c.moveTo(L,y);c.lineTo(L+pw,y);c.stroke();c.fillStyle="#6f86a8";c.fillText(fmtP(v),L+pw+8,y)}
  ks.forEach((r,i)=>{const x=X(i),up=r[4]>=r[1];c.strokeStyle=c.fillStyle=up?"#2ee59d":"#ff6b7a";c.lineWidth=1;c.beginPath();c.moveTo(x,Y(r[2]));c.lineTo(x,Y(r[3]));c.stroke();
    const bw=Math.max(1,step*.62),y1=Y(Math.max(r[1],r[4])),y2=Y(Math.min(r[1],r[4]));c.fillRect(x-bw/2,y1,bw,Math.max(1,y2-y1))});
  const line=(arr,col,w,dash)=>{c.strokeStyle=col;c.lineWidth=w;c.setLineDash(dash||[]);c.beginPath();arr.forEach((v,i)=>i?c.lineTo(X(i),Y(v)):c.moveTo(X(i),Y(v)));c.stroke();c.setLineDash([])};
  line(VW,"rgba(34,211,238,.8)",1.2,[4,3]);line(E50,"rgba(167,139,250,.9)",1.4);line(E20,"rgba(94,162,255,.95)",1.4);
  const maxV=Math.max(...ks.map(r=>r[5]))||1;c.fillStyle="#6f86a8";c.textAlign="left";c.fillText("Vol",L+pw+8,vTop+8);
  ks.forEach((r,i)=>{const hgt=r[5]/maxV*(vH-4),buy=2*r[7]-r[5]>=0;c.fillStyle=buy?"rgba(46,229,157,.45)":"rgba(255,107,122,.45)";c.fillRect(X(i)-Math.max(1,step*.62)/2,vTop+vH-hgt,Math.max(1,step*.62),hgt)});
  const cmin=Math.min(...CVD),cmax=Math.max(...CVD),cy=v=>vTop+4+(1-(v-cmin)/((cmax-cmin)||1))*(vH-8);
  c.strokeStyle="rgba(255,255,255,.75)";c.lineWidth=1.2;c.beginPath();CVD.forEach((v,i)=>i?c.lineTo(X(i),cy(v)):c.moveTo(X(i),cy(v)));c.stroke();
  c.fillStyle="#6f86a8";c.fillText("CVD",L+pw+8,vTop+24);c.strokeStyle="rgba(94,162,255,.12)";c.beginPath();c.moveTo(L,vTop-gap/2);c.lineTo(L+pw,vTop-gap/2);c.stroke();
  const x0=L+cw;const gr=c.createLinearGradient(x0,0,x0+fw,0);gr.addColorStop(0,"rgba(47,123,255,.10)");gr.addColorStop(1,"rgba(47,123,255,.02)");c.fillStyle=gr;c.fillRect(x0,T,fw,pph);
  c.setLineDash([3,4]);c.strokeStyle="rgba(94,162,255,.45)";c.beginPath();c.moveTo(x0,T);c.lineTo(x0,T+ph);c.stroke();c.setLineDash([]);
  c.fillStyle="#8ea4c4";c.textAlign="center";c.textBaseline="top";c.fillText(narrow?"Future":"Future · "+IV[G.iv].label,x0+fw/2,T+4);
  c.fillText(tfmt(ks[0][0]),Math.max(L+30,X(0)),Hh-B+6);c.fillText("Now",x0,Hh-B+6);
  if(!showP.length){c.fillStyle="#5ea2ff";c.font="600 13px Inter,sans-serif";c.textBaseline="middle";c.fillText("▶ Press Simulate",x0+fw/2,T+pph/2)}
  const FX=h=>x0+h/Hs*fw;c.save();c.beginPath();c.rect(x0,T,fw+2,pph);c.clip();c.lineJoin="round";
  showP.forEach((p,i)=>{if(i>done||(i===done&&!A.running))return;const active=A.running&&i===done,upP=p.at(-1)>p[0];
    c.strokeStyle=active?"#fff":upP?"rgba(46,229,157,.55)":"rgba(255,107,122,.55)";c.lineWidth=active?2.4:1.4;c.beginPath();c.moveTo(FX(0),Y(p[0]));
    const lim=active?prog*Hs:Hs,f=Math.floor(lim);for(let h=1;h<=f;h++)c.lineTo(FX(h),Y(p[h]));
    if(active&&f<Hs){const t=lim-f,v=p[f]+(p[f+1]-p[f])*t;c.lineTo(FX(f+t),Y(v));c.stroke();c.fillStyle="#fff";c.beginPath();c.arc(FX(f+t),Y(v),3.5,0,7);c.fill()}else c.stroke()});
  if(showP.length&&!A.running&&A.stats){const y=Y(A.stats.med);c.strokeStyle="#5ea2ff";c.lineWidth=2.4;c.beginPath();c.moveTo(FX(0),Y(A.stats.last));c.lineTo(FX(Hs),y);c.stroke();c.fillStyle="#5ea2ff";c.beginPath();c.arc(FX(Hs),y,4,0,7);c.fill()}
  c.restore();
  if(C.pat&&C.pat.list.length){const pi=C.pat.idx-(C.k.length-400>0?C.k.length-400:0)-off;if(pi>=0&&pi<ks.length){const dirs=C.pat.list.filter(x=>x.dir!==0),bullish=dirs.reduce((a,x)=>a+x.dir,0)>=0,x=X(pi),r=ks[pi];c.fillStyle=bullish?"#2ee59d":"#ff6b7a";c.beginPath();if(bullish){const y=Y(r[3])+8;c.moveTo(x,y);c.lineTo(x-5,y+8);c.lineTo(x+5,y+8)}else{const y=Y(r[2])-8;c.moveTo(x,y);c.lineTo(x-5,y-8);c.lineTo(x+5,y-8)}c.fill();c.font="600 10px Inter,sans-serif";c.textAlign="center";c.textBaseline=bullish?"top":"bottom";c.fillText(C.pat.list[0].name,clip(x,L+60,L+cw-60),bullish?Y(r[3])+18:Y(r[2])-18)}}
  const P=C._plan;if(P&&C.dir){for(const [v,col,lb] of [[P.stop,"rgba(255,107,122,.7)","SL"],[P.t1,"rgba(46,229,157,.7)","TP"]]){const y=Y(v);if(y<T||y>T+pph)continue;c.strokeStyle=col;c.setLineDash([6,4]);c.beginPath();c.moveTo(L+cw*.55,y);c.lineTo(L+pw,y);c.stroke();c.setLineDash([]);c.fillStyle=col;c.textAlign="left";c.textBaseline="bottom";c.font="600 10px Inter,sans-serif";c.fillText(lb,L+cw*.55,y-2)}}
  const lp=C.k.at(-1)[4],yp=Y(lp);c.strokeStyle="#ffc857";c.lineWidth=1;c.setLineDash([2,3]);c.beginPath();c.moveTo(L,yp);c.lineTo(L+pw,yp);c.stroke();c.setLineDash([]);
  c.fillStyle="#ffc857";c.fillRect(L+pw+2,yp-9,R-4,18);c.fillStyle="#04060b";c.textAlign="left";c.textBaseline="middle";c.font="600 11px Inter,sans-serif";c.fillText(fmtP(lp),L+pw+6,yp);
  if(mouse&&mouse.x>L&&mouse.x<L+cw&&mouse.y>T&&mouse.y<T+ph){const i=clip(Math.floor((mouse.x-L)/step),0,ks.length-1),r=ks[i],x=X(i);
    c.strokeStyle="rgba(233,241,255,.35)";c.lineWidth=1;c.beginPath();c.moveTo(x,T);c.lineTo(x,T+ph);c.stroke();if(mouse.y<T+pph){c.beginPath();c.moveTo(L,mouse.y);c.lineTo(L+pw,mouse.y);c.stroke();const v=lo+(1-(mouse.y-T)/pph)*(hi-lo);c.fillStyle="#2f7bff";c.fillRect(L+pw+2,mouse.y-9,R-4,18);c.fillStyle="#fff";c.textBaseline="middle";c.fillText(fmtP(v),L+pw+6,mouse.y)}
    const dl=2*r[7]-r[5],txt=[tfmt(r[0]),`O ${fmtP(r[1])}  H ${fmtP(r[2])}`,`L ${fmtP(r[3])}  C ${fmtP(r[4])}`,`Vol ${money(r[6])}  Δ ${pct(dl/(r[5]||1)*100,0)}`];
    c.font="12px Inter,sans-serif";const bw=Math.max(...txt.map(t=>c.measureText(t).width))+16,bx=mouse.x+14+bw>L+pw?mouse.x-14-bw:mouse.x+14;
    c.fillStyle="rgba(10,17,32,.94)";c.strokeStyle="#1a2945";c.fillRect(bx,T+8,bw,txt.length*17+10);c.strokeRect(bx,T+8,bw,txt.length*17+10);c.fillStyle="#e9f1ff";c.textAlign="left";c.textBaseline="top";txt.forEach((t,j)=>c.fillText(t,bx+8,T+14+j*17))}
}
requestAnimationFrame(frame);

/* ---------- start ---------- */
renderHist();renderReport();
if(location.protocol==="file:"){$("banner").style.display="block";log("err","Opened as a file. Run server.py first, then open http://localhost:8000")}
else{
  log("info","Engine starting…");
  loadCPI();loadFG();openChain();openLiq();scan();
  setInterval(()=>{if(G.auto&&Date.now()>=G.nextScan)scan()},3000);
  setInterval(()=>{if(!G.scanning&&G.universe.length)rescore(false)},RESCORE_MS);
  setInterval(()=>{if(G.sel&&!G.scanning)confirm(G.sel).then(()=>{if(G.tab!=="hist")renderAll()})},60000);
  setInterval(loadFG,600000);setInterval(loadCPI,6*3600000);
  setInterval(()=>{trackOutcomes();chips();if(G.tab==="hist")renderHist()},2000);
}
}
